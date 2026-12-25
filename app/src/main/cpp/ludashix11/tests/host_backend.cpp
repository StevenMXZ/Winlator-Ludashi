#include <cassert>
#include "native_screen.h"
#include "native_displayx_bridge.h"
#include "core/display_runtime.h"
#include "core/client_session.h"
#include "core/pointer_sprite.h"
#include "core/paint_state.h"
#include "core/request_error.h"
#include "core/window_node.h"
#include "core/window_tree.h"
#include "core/atom_catalog.h"
#include "core/pointer_input.h"
#include "core/key_state.h"
#include <sys/socket.h>
#include <csignal>
#include <cstdlib>
#include <iostream>
#include <sstream>
#include <poll.h>

namespace ludashi::x11 {
class HostRenderer final : public NativeRenderer {
public:
    HostRenderer() {
        if (std::getenv("LUDASHI_HOST_DISPLAYX")) pendingLimit = 3;
        if (const char* value = std::getenv("LUDASHI_HOST_FENCE_DELAY_MS")) fenceDelay = std::atoi(value);
        if (const char* value = std::getenv("LUDASHI_HOST_BLOCK_DRAW_MS")) blockDelay = std::atoi(value);
        if (const char* value = std::getenv("LUDASHI_HOST_BLOCK_ACQUIRE_MS")) acquireDelay = std::atoi(value);
        traceScene = std::getenv("LUDASHI_HOST_TRACE_SCENE") != nullptr;
        if (const char* value = std::getenv("LUDASHI_HOST_FAIL_DRAW_SERIAL")) failSerial = std::strtoul(value, nullptr, 10);
    }
    ~HostRenderer() override { if (surface) ANativeWindow_release(surface); }
    void Surface(ANativeWindow* w) override { if (surface) ANativeWindow_release(surface); surface = w; }
    void Options(bool, bool, int, float, float) override {}
    bool ReadyToDraw() const override { std::lock_guard lock(pendingMutex); return pending.size() < pendingLimit; }
    size_t PollCompleted(size_t maxReady) override {
        std::lock_guard lock(pendingMutex);
        size_t ready{};
        while (ready < maxReady && !pending.empty() && pending.front().deadline <= std::chrono::steady_clock::now()) {
            for (const auto& frame : pending.front().external) frame->Complete();
            pending.pop_front(); ++ready;
        }
        return ready;
    }
    size_t WaitCompleted(size_t maxReady) override {
        std::chrono::steady_clock::time_point deadline;
        {
            std::lock_guard lock(pendingMutex);
            if (!maxReady || pending.empty()) return 0;
            deadline = pending.front().deadline;
        }
        std::this_thread::sleep_until(std::min(deadline,
            std::chrono::steady_clock::now() + std::chrono::milliseconds(10)));
        return PollCompleted(maxReady);
    }
    size_t Drain() override {
        size_t ready{};
        for (;;) {
            ready += PollCompleted(SIZE_MAX);
            { std::lock_guard lock(pendingMutex); if (pending.empty()) return ready; }
            std::this_thread::sleep_for(std::chrono::milliseconds(1));
        }
    }
    bool Draw(NativeFrame& frame, const NativeFrameLatch& latch) override {
        const u32 initialSerial = frame.requests.empty() ? 0 : frame.requests.front()->serial;
        if (acquireDelay && std::ranges::any_of(frame.requests, [](const auto& t) { return t->serial == 41; })) {
            std::cout << "blocked-acquire" << std::endl;
            std::this_thread::sleep_for(std::chrono::milliseconds(acquireDelay));
        }
        if (latch) latch(frame);
        std::erase_if(frame.entries, [](const auto& entry) { return entry.external && !entry.external->TryClaim(); });
        if (traceScene && initialSerial == 41) {
            u32 selectedSerial{};
            for (const auto& entry : frame.entries) if (entry.ticket) selectedSerial = entry.ticket->serial;
            std::cerr << "HostLatch initial_serial=" << initialSerial << " selected_serial=" << selectedSerial
                      << " entries=" << frame.entries.size() << '\n';
        }
        std::vector<sp<PresentTicket>> sampled;
        for (auto& entry : frame.entries) {
            if (entry.ticket) sampled.push_back(entry.ticket);
        }
        if (std::ranges::any_of(frame.requests, [&](const auto& t) { return t->serial == failSerial; })) {
            std::cout << "failed-draw" << std::endl;
            throw std::runtime_error("Simulated host Draw failure");
        }
        std::this_thread::sleep_for(std::chrono::milliseconds(2));
        if (traceScene) for (const auto& entry : frame.entries) if (entry.ticket) {
            std::ostringstream trace;
            trace << "HostScene serial=" << entry.ticket->serial << " entries=" << frame.entries.size()
                      << " pixmap=" << entry.ticket->pixmap << " x=" << entry.x << " y=" << entry.y
                      << " w=" << entry.drawable->GetWidth() << " h=" << entry.drawable->GetHeight()
                      << " cursor=" << (frame.cursor ? frame.cursor->ID() : 0)
                      << " cursor_x=" << frame.cursorX << " cursor_y=" << frame.cursorY << '\n';
            std::cerr << trace.str();
        }
        if (traceScene) for (const auto& entry : frame.entries) if (entry.pixels && entry.pixels->size() >= 4) {
            u32 first{}; memcpy(&first, entry.pixels->data(), sizeof(first));
            std::cerr << "HostCpu x=" << entry.x << " y=" << entry.y << " first=" << first << '\n';
        }
        if (traceScene && frame.cursor && frame.cursorPixels) {
            const auto& pixels = *frame.cursorPixels;
            const size_t row = size_t(frame.cursor->GetWidth()) * 4;
            u32 first{}, next{}, last{};
            if (pixels.size() >= 4) {
                memcpy(&first, pixels.data(), 4); memcpy(&last, pixels.data() + pixels.size() - 4, 4);
                memcpy(&next, pixels.data() + (pixels.size() > row ? row : 0), 4);
            }
            std::cerr << "HostCursor w=" << frame.cursor->GetWidth() << " h=" << frame.cursor->GetHeight()
                      << " first=" << first << " row1=" << next << " last=" << last
                      << " cursor_x=" << frame.cursorX << " cursor_y=" << frame.cursorY << '\n';
        }
        {
            std::lock_guard lock(pendingMutex);
            std::vector<sp<NativeExternalFrame>> external;
            for (const auto& entry : frame.entries) if (entry.external) external.push_back(entry.external);
            const bool busy = !sampled.empty() || !external.empty();
            pending.push_back({std::chrono::steady_clock::now() +
                             std::chrono::milliseconds(busy ? fenceDelay : 0), std::move(external)});
        }
        // Model a GPU fence followed by blocking FIFO presentation. Producer
        // notifications must already have been sent independently of both.
        if (blockDelay && std::ranges::any_of(frame.requests, [](const auto& t) { return t->serial == 11; })) {
            std::cout << "blocked-draw" << std::endl;
            std::this_thread::sleep_for(std::chrono::milliseconds(blockDelay));
            for (auto& ticket : sampled)
                if (!ticket->drawable || (!ticket->drawable->Pixels() && !ticket->drawable->HardwareBuffer())) std::abort();
        }
        return true;
    }
    ANativeWindow* surface{};
    mutable std::mutex pendingMutex;
    size_t pendingLimit{2};
    struct Pending { std::chrono::steady_clock::time_point deadline; std::vector<sp<NativeExternalFrame>> external; };
    std::deque<Pending> pending;
    int fenceDelay{}, blockDelay{}, acquireDelay{};
    bool traceScene{};
    u32 failSerial{UINT32_MAX};
};
std::unique_ptr<NativeRenderer> CreateNativeRenderer(u16, u16, bool, const NativeRendererConfig&) { return std::make_unique<HostRenderer>(); }
}
using ludashi::x11::s16;
using ludashi::x11::sp;
using ludashi::x11::u8;
using ludashi::x11::u16;
using ludashi::x11::u32;
using ludashi::x11::u64;

static volatile sig_atomic_t quit;
int main(int argc, char** argv) {
    if (argc != 2 && argc != 3) return 2;
    signal(SIGTERM, [](int) { quit = 1; }); signal(SIGINT, [](int) { quit = 1; });
    ludashi::x11::NativeRendererConfig config;
    if (std::getenv("LUDASHI_HOST_DISPLAYX") || std::string(argv[1]) == "--displayx-timeline") config.backend = ludashi::x11::NativeRendererConfig::Backend::DisplayX;
    ludashi::x11::DisplayRuntime server(ludashi::x11::DisplayDimensions(1280, 720), false, config);
    std::unique_ptr<ludashi::x11::NativeDisplayXBridge> displayX;
    if (std::getenv("LUDASHI_HOST_DISPLAYX")) displayX = std::make_unique<ludashi::x11::NativeDisplayXBridge>(server);
    if (std::string(argv[1]) == "--destroy-pending-presents") {
        int sockets[2]; assert(socketpair(AF_UNIX, SOCK_STREAM, 0, sockets) == 0);
        ludashi::x11::ClientSession client(server, ludashi::x11::OwnedDescriptor(sockets[0]));
        auto lock = server.Lock();
        auto& wm = server.Windows();
        auto& screen = server.GetScreen();
        auto create = [&](unsigned id) { return wm.CreateWindow(&client, id, wm.GetRootWindow(),
            0, 0, 32, 32, 0, InputOutput, 24, 0, nullptr); };
        auto window = create(0x400001), survivor = create(0x400002);
        auto wait = std::make_shared<ludashi::x11::NativeFence>(0x400003, false);
        auto idle = std::make_shared<ludashi::x11::NativeFence>(0x400004, false);
        server.AddResource(wait); server.AddResource(idle);
        auto pending = std::make_shared<ludashi::x11::PresentTicket>();
        pending->window = window->id; pending->drawable = window->SharedDrawable();
        pending->waitFence = wait->id; pending->idleFence = idle->id;
        screen.Present(pending);
        assert(!pending->complete && !pending->idle && !idle->triggered);
        screen.SetOptions(false, true, 1, 60);
        std::vector<std::shared_ptr<ludashi::x11::PresentTicket>> delayed;
        for (unsigned i = 0; i < 10; ++i) {
            auto ticket = std::make_shared<ludashi::x11::PresentTicket>();
            ticket->window = window->id; ticket->drawable = window->SharedDrawable();
            screen.Present(ticket); delayed.push_back(ticket);
            assert(ticket->complete && !ticket->idle);
        }
        auto other = std::make_shared<ludashi::x11::PresentTicket>();
        other->window = survivor->id; other->drawable = survivor->SharedDrawable();
        screen.Present(other);
        wm.DestroyWindow(window.get(), true);
        assert(pending->complete && pending->idle && idle->triggered);
        for (const auto& ticket : delayed) assert(ticket->idle);
        assert(!other->idle && screen.IdleTimeoutMs() > 0);
        wm.DestroyWindow(survivor.get(), true);
        assert(other->idle && screen.IdleTimeoutMs() == -1);
        server.RemoveResource(wait->id); server.RemoveResource(idle->id);
        close(sockets[1]);
        std::cout << "PASS: destroying a window releases blocked/limited Presents without draining a surviving window\n";
        return 0;
    }
    if (std::string(argv[1]) == "--startup-content") {
        int sockets[2]; assert(socketpair(AF_UNIX, SOCK_STREAM, 0, sockets) == 0);
        ludashi::x11::ClientSession client(server, ludashi::x11::OwnedDescriptor(sockets[0]));
        auto lock = server.Lock();
        auto& wm = server.Windows();
        auto& screen = server.GetScreen();
        auto helper = wm.CreateWindow(&client, 0x400001, wm.GetRootWindow(), 0, 0, 32, 32,
                                      0, InputOutput, 24, 0, nullptr);
        wm.MapWindow(&client, helper.get());
        screen.MutateDrawable(helper->GetDrawable(), [] {});
        screen.HudFrame(helper->id);
        assert(!screen.HasStartupContent()); // A painted helper has no self window_group.
        auto window = wm.CreateWindow(&client, 0x400002, wm.GetRootWindow(), 0, 0, 32, 32,
                                      0, InputOutput, 24, 0, nullptr);
        screen.MutateDrawable(window->GetDrawable(), [] {});
        wm.MapWindow(&client, window.get());
        assert(!screen.HasStartupContent()); // Mapping does not deliver OnDrawListener.
        const auto atom = server.Atoms().Intern("WM_HINTS");
        std::vector<u8> hints(9 * sizeof(u32));
        u32 group = helper->id;
        memcpy(hints.data() + 8 * sizeof(u32), &group, sizeof(group));
        window->ModifyProperty(atom, atom, 32, 0, hints);
        screen.MutateDrawable(window->GetDrawable(), [] {});
        assert(!screen.HasStartupContent()); // Another window's group is not itself.
        group = window->id;
        memcpy(hints.data() + 8 * sizeof(u32), &group, sizeof(group));
        window->ModifyProperty(atom, atom, 32, 0, hints);
        screen.WindowPropertyChanged(window.get(), atom);
        screen.PostInvalidate();
        assert(!screen.HasStartupContent()); // A scene/property update alone is insufficient.
        wm.UnmapWindow(window.get());
        screen.MutateDrawable(window->GetDrawable(), [] {});
        assert(!screen.HasStartupContent()); // Same mapped check as Java.
        wm.MapWindow(&client, window.get());
        wm.DestroyWindow(helper.get(), true); // A splash/launcher can disappear before the game paints.
        assert(!screen.HasStartupContent());
        // No surface, revision change or GPU completion is required: Java fires
        // OnDrawListener even when a drawing command changes no pixels.
        screen.MutateDrawable(window->GetDrawable(), [] {});
        assert(screen.HasStartupContent());
        wm.UnmapWindow(window.get());
        assert(screen.HasStartupContent());
        close(sockets[1]);
        std::cout << "PASS: Java content notification semantics, late hints, two windows, no surface/GPU/timer dependency\n";
        return 0;
    }
    if (std::string(argv[1]) == "--window-map-listener") {
        int sockets[2]; assert(socketpair(AF_UNIX, SOCK_STREAM, 0, sockets) == 0);
        ludashi::x11::ClientSession client(server, ludashi::x11::OwnedDescriptor(sockets[0]));
        auto& wm = server.Windows();
        auto window = wm.CreateWindow(&client, 0x400001, wm.GetRootWindow(), 0, 0, 32, 32,
                                      0, InputOutput, 24, 0, nullptr);
        int mapped = 0;
        wm.onWindowMapped = [&](ludashi::x11::WindowNode* value) { assert(value == window.get()); assert(value->IsMapped()); ++mapped; };
        wm.MapWindow(&client, window.get());
        wm.MapWindow(&client, window.get());
        assert(mapped == 1);
        wm.UnmapWindow(window.get());
        wm.MapWindow(&client, window.get());
        assert(mapped == 2);
        wm.onWindowMapped = {};
        close(sockets[1]);
        std::cout << "PASS: window affinity notification follows map/remap, not duplicate map requests\n";
        return 0;
    }
    if (std::string(argv[1]) == "--displayx-timeline") {
        int sockets[2]; assert(socketpair(AF_UNIX, SOCK_STREAM, 0, sockets) == 0);
        ludashi::x11::ClientSession client(server, ludashi::x11::OwnedDescriptor(sockets[0]));
        auto& wm = server.Windows();
        auto& screen = server.GetScreen();
        auto window = wm.CreateWindow(&client, 0x400001, wm.GetRootWindow(), 0, 0, 32, 32,
                                      0, InputOutput, 24, 0, nullptr);
        auto* initial = window->GetDrawable();
        screen.MutateDrawable(initial, [&] { initial->FillRect(0, 0, 32, 32, 0xff000000); });
        screen.SetFrameTimeline(42);
        wm.MapWindow(&client, window.get());
        screen.UpdateSurface(new ANativeWindow);
        auto await = [&](uint64_t count) {
            const auto until = std::chrono::steady_clock::now() + std::chrono::seconds(2);
            while (screen.presentedCount < count && std::chrono::steady_clock::now() < until)
                std::this_thread::sleep_for(std::chrono::milliseconds(1));
            assert(screen.presentedCount == count);
            screen.WaitIdle();
        };
        await(1);
        auto* image = window->GetDrawable();
        screen.MutateDrawable(image, [&] { image->FillRect(0, 0, 1, 1, 0xff123456); });
        std::this_thread::sleep_for(std::chrono::milliseconds(20));
        assert(screen.presentedCount == 1); // One submission per timeline for paced DRI3/mailbox.
        screen.SetFrameTimeline(43); await(2);
        auto external = std::make_shared<ludashi::x11::NativeExternalFrame>();
        external->drawable = std::make_shared<ludashi::x11::NativeDrawable>(32, 32, 32);
        external->presentMode = 2;
        screen.UpdateExternal(window->id, window->generation, external);
        await(3); // FIFO uses compositor backpressure instead of a second refresh gate.
        screen.RemoveExternal(window->id, window->generation, external);
        screen.MutateDrawable(image, [&] { image->FillRect(0, 0, 1, 1, 0xff654321); });
        screen.SetFrameTimeline(-1); // Older Android uses the existing presentation fallback.
        await(4);
        screen.UpdateSurface(nullptr);
        close(sockets[1]);
        std::cout << "PASS: DisplayX native timeline pacing, FIFO bypass and older-Android fallback\n";
        return 0;
    }
    if (std::string(argv[1]) == "--framegen-options") {
        auto& screen = server.GetScreen();
        ludashi::x11::NativeVisualOptions options;
        options.frameGenEngine = 1;
        options.frameGen = true;
        auto enabled = screen.SetVisualOptions(options);
        options.frameGen = false;
        if (screen.SetVisualOptions(options) == enabled) return 30;
        options.frameGenEngine = 0;
        options.frameGen = true;
        auto missingCache = screen.SetVisualOptions(options);
        options.frameGen = false;
        if (screen.SetVisualOptions(options) != missingCache) return 31;
        options.frameGenCache = "/tmp/test-lsfg-cache";
        options.frameGen = true;
        enabled = screen.SetVisualOptions(options);
        options.frameGen = false;
        if (screen.SetVisualOptions(options) == enabled) return 32;
        std::cout << "PASS: WFG accepts an empty cache; LSFG still requires a cache; both can disable\n";
        return 0;
    }
    if (std::string(argv[1]) == "--pending-cow") {
        int sockets[2]; if (socketpair(AF_UNIX, SOCK_STREAM, 0, sockets)) return 2;
        ludashi::x11::ClientSession client(server, ludashi::x11::OwnedDescriptor(sockets[0]));
        auto& wm = server.Windows();
        auto& screen = server.GetScreen();
        auto window = wm.CreateWindow(&client, 0x400001, wm.GetRootWindow(), 0, 0, 1280, 720,
                                      0, InputOutput, 24, 0, nullptr);
        wm.MapWindow(&client, window.get());
        screen.WaitIdle();
        auto* image = window->GetDrawable();
        int exclusiveWrites = 0;
        for (int n = 0; n < 64; ++n) {
            screen.MutateDrawable(image, [&] {
                // A selected frame may still legitimately own an old snapshot.
                // When none does, removing the pending reference must make this
                // storage writable without a full drawable copy.
                const bool exclusive = image->Pixels().use_count() == 2;
                const auto* original = image->Pixels()->data();
                image->FillRect(0, 0, 1, 1, 0xff123456);
                if (exclusive) {
                    if (image->Pixels()->data() != original) std::abort();
                    ++exclusiveWrites;
                }
            });
        }
        if (!exclusiveWrites) return 3;
        screen.WaitIdle();
        auto retained = image->Pixels();
        screen.MutateDrawable(image, [&] { image->FillRect(0, 0, 1, 1, 0xffabcdef); });
        u32 old{}, next{};
        memcpy(&old, retained->data(), 4); memcpy(&next, image->Pixels()->data(), 4);
        if (old != 0xff123456 || next != 0xffabcdef) return 4;
        // Failed writes must restore a usable pending snapshot too.
        try { screen.MutateDrawable(image, [] { throw std::runtime_error("test"); }); }
        catch (const std::runtime_error&) {}
        screen.MutateDrawable(image, [&] { image->FillRect(1, 0, 1, 1, 0xff334455); });
        screen.WaitIdle();
        close(sockets[1]);
        std::cout << "PASS: pending CPU snapshot avoids COW; retained frame remains immutable; failed write restores snapshot\n";
        return 0;
    }
    if (std::string(argv[1]) == "--cursor-state") {
        auto& screen = server.GetScreen();
        auto expect = [](bool condition) {
            if (!condition) throw std::runtime_error("cursor state regression");
        };
        std::unique_ptr<ludashi::x11::PointerSprite> cursor;
        {
            auto source = screen.CreateDrawable(3, 1, u8(1));
            auto mask = screen.CreateDrawable(3, 1, u8(1));
            const u8 sourceBits[] = {3, 0, 0, 0}, maskBits[] = {5, 0, 0, 0};
            source->WriteBinaryPixels(sourceBits, 3, 1, 1, 0);
            mask->WriteBinaryPixels(maskBits, 3, 1, 1, 0);
            cursor = std::make_unique<ludashi::x11::PointerSprite>(screen, 103, 1, 0, *source, mask.get(), 0x123456, 0xabcdef);
        }
        auto* initial = cursor->Image().get();
        const auto retained = initial->Pixels();
        cursor->Recolor(0xff123456, 0xffabcdef);
        expect(cursor->Image().get() == initial);
        cursor->Recolor(0x102030, 0x908070);
        expect(cursor->Image().get() != initial);
        u32 oldPixel{};
        memcpy(&oldPixel, retained->data(), sizeof(oldPixel));
        expect(oldPixel == 0xff123456);
        u32 pixels[3]{};
        cursor->Image()->ReadPixels(reinterpret_cast<u8*>(pixels), 0, 0, 3, 1, 3);
        expect(pixels[0] == 0xff102030 && pixels[1] == 0 && pixels[2] == 0xff908070);

        for (u32 code = 0; code < 154; ++code) {
            ludashi::x11::PointerSprite mixed(screen, 104, code, 153 - code, 0, 0xffffff);
            expect(mixed.GetHotspotX() >= 0 && mixed.GetHotspotY() >= 0);
            expect(u32(mixed.GetHotspotX()) < mixed.Image()->GetWidth());
            expect(u32(mixed.GetHotspotY()) < mixed.Image()->GetHeight());
        }
        ludashi::x11::PointerSprite noMask(screen, 105, u32(68), u32(65535), 0, 0xffffff, false);
        expect(noMask.Image()->GetWidth() == 8 && noMask.Image()->GetHeight() == 14);
        expect(noMask.GetHotspotX() == 0 && noMask.GetHotspotY() == 0);
        for (u32 code : {154u, 65535u, UINT32_MAX}) {
            bool rejected = false;
            try {
                ludashi::x11::PointerSprite invalid(screen, 106, code, 1, 0, 0xffffff);
            } catch (const ludashi::x11::BadValueError&) {
                rejected = true;
            }
            expect(rejected);
        }

        auto source = screen.CreateDrawable(256, 1, 32);
        std::vector<u32> premultiplied(256);
        for (u32 alpha = 0; alpha < 256; ++alpha) {
            premultiplied[alpha] = (alpha << 24) | (std::min(70u, alpha) << 16) |
                                   (std::min(100u, alpha) << 8) | std::min(200u, alpha);
        }
        premultiplied[0] = 0x00123456;
        source->WritePixels(reinterpret_cast<const u8*>(premultiplied.data()), 0, 0, 0, 0, 256, 1, 256);
        ludashi::x11::PointerSprite argb(screen, 107, u16(0), u16(0), *source);
        std::vector<u32> converted(256);
        argb.Image()->ReadPixels(reinterpret_cast<u8*>(converted.data()), 0, 0, 256, 1, 256);
        expect(converted[0] == 0);
        for (u32 alpha = 1; alpha < 256; ++alpha) {
            u32 expected = alpha << 24;
            for (u32 shift : {0u, 8u, 16u}) {
                const u32 component = (premultiplied[alpha] >> shift) & 255;
                expected |= std::min(255u, (component * 255 + alpha / 2) / alpha) << shift;
            }
            expect(converted[alpha] == expected);
        }
        auto* originalArgb = argb.Image().get();
        argb.Recolor(0, 0xffffff);
        expect(argb.Image().get() == originalArgb);
        ludashi::x11::PointerSprite straight(screen, 108, u16(0), u16(0), *source, false);
        straight.Image()->ReadPixels(reinterpret_cast<u8*>(converted.data()), 0, 0, 256, 1, 256);
        expect(converted == premultiplied);
        std::cout << "PASS: cursor masks, recolor snapshots/no-op, glyph bounds/alignment and all ARGB alpha values" << std::endl;
        return 0;
    }
    if (std::string(argv[1]) == "--cursor-hotpath") {
        auto& screen = server.GetScreen();
        uint64_t checksum = 0;
        const auto start = std::chrono::steady_clock::now();
        for (unsigned iteration = 0; iteration < 100000; ++iteration) {
            ludashi::x11::PointerSprite cursor(screen, 100, u32(68), u32(69), 0, 0xffffff);
            checksum += cursor.Image()->GetWidth() + cursor.GetHotspotX();
        }
        const auto elapsed = std::chrono::steady_clock::now() - start;
        std::cout << std::chrono::duration_cast<std::chrono::nanoseconds>(elapsed).count()
                  << " " << checksum << std::endl;
        return 0;
    }
    if (std::string(argv[1]) == "--gc-pattern-fast") {
        auto& screen = server.GetScreen();
        auto pattern = screen.CreateDrawable(8, 8, 1);
        auto image = screen.CreateDrawable(1920, 1080, 32);
        ludashi::x11::PaintState paint(201, 32);
        u32 style = FillOpaqueStippled;
        paint.UpdateValues(GCFillStyle, &style);
        auto before = image->Revision();
        paint.PaintPatternRectangle(*image, {0, 0, 1920, 1080}, *pattern, 0xff00ff00, 0xff123456);
        assert(image->Revision() == before + 1); // One solid fill, independent of desktop height.
        u32 pixel{};
        image->ReadPixels(reinterpret_cast<u8*>(&pixel), 1919, 1079, 1, 1, 1);
        assert(pixel == 0xff123456);
        style = FillStippled; paint.UpdateValues(GCFillStyle, &style);
        before = image->Revision();
        paint.PaintPatternRectangle(*image, {0, 0, 1920, 1080}, *pattern, 0xff00ff00, 0xff123456);
        assert(image->Revision() == before); // Empty transparent stipple does no writes.
        pattern->FillRect(0, 0, 8, 8, 1);
        paint.PaintPatternRectangle(*image, {0, 0, 1920, 1080}, *pattern, 0xff00ff00, 0xff123456);
        assert(image->Revision() == before + 1);
        std::cout << "PASS: uniform desktop patterns use one solid fill; empty transparent patterns do no writes\n";
        return 0;
    }
    if (std::string(argv[1]) == "--cursor-tint") {
        auto& screen = server.GetScreen();
        screen.SetCursorColors(0x001122, 0x334455);
        ludashi::x11::PointerSprite arrow(screen, 105, u32(68), u32(69), 0xffffff, 0x000000);
        const auto imageId = arrow.Image()->ID();
        arrow.Recolor(0xffffff, 0x000000);
        assert(arrow.Image()->ID() == imageId);
        auto checkPalette = [](auto& cursor, u32 first, u32 second) {
            auto& image = *cursor.Image();
            std::vector<u32> pixels(size_t(image.GetWidth()) * image.GetHeight());
            image.ReadPixels(reinterpret_cast<u8*>(pixels.data()), 0, 0, image.GetWidth(), image.GetHeight(), image.GetWidth());
            bool visible = false;
            for (auto pixel : pixels) if (pixel >> 24) {
                visible = true; assert((pixel & 0xffffff) == first || (pixel & 0xffffff) == second);
            }
            assert(visible);
        };
        checkPalette(arrow, 0x001122, 0x334455);
        arrow.Recolor(0xff0000, 0x0000ff);
        checkPalette(arrow, 0xff0000, 0x0000ff);
        screen.SetCursorColors(0x000000, 0xffffff);
        auto pattern = screen.CreateDrawable(3, 3, 32);
        pattern->FillRect(0, 0, 3, 3, 0xff000000);
        pattern->FillRect(1, 1, 1, 1, 0xffffffff);
        ludashi::x11::PointerSprite argb(screen, 106, u16(0), u16(0), *pattern, false);
        u32 center{};
        argb.Image()->ReadPixels(reinterpret_cast<u8*>(&center), 1, 1, 1, 1, 1);
        assert(center == 0xff000000); // Exact endpoint, including decreasing color channels.
        auto colored = screen.CreateDrawable(1, 1, 32);
        colored->FillRect(0, 0, 1, 1, 0x80ff0000);
        ludashi::x11::PointerSprite gameCursor(screen, 107, u16(0), u16(0), *colored, false);
        gameCursor.Image()->ReadPixels(reinterpret_cast<u8*>(&center), 0, 0, 1, 1, 1);
        assert(center == 0x80ff0000);
        ludashi::x11::DisplayRuntime other(ludashi::x11::DisplayDimensions(1280, 720));
        assert(other.GetScreen().CursorColors()[0] == -1 && other.GetScreen().CursorColors()[1] == -1);
        assert(screen.CursorColors()[0] == 0 && screen.CursorColors()[1] == 0xffffff);
        std::cout << "PASS: scoped cursor colors, unchanged-image reuse, colored cursors, ARGB alpha and exact endpoints\n";
        return 0;
    }
    if (std::string(argv[1]) == "--cursor-font-dump") {
        auto& screen = server.GetScreen();
        for (u32 code = 0; code < 154; code += 2) {
            ludashi::x11::PointerSprite cursor(screen, 100, code, code + 1, 0x123456, 0xabcdef);
            const auto* image = cursor.Image().get();
            const u16 width = image->GetWidth(), height = image->GetHeight();
            std::vector<u32> pixels(size_t(width) * height);
            cursor.Image()->ReadPixels(reinterpret_cast<u8*>(pixels.data()), 0, 0, width, height, width);
            std::cout << code << " " << width << " " << height << " "
                      << cursor.GetHotspotX() << " " << cursor.GetHotspotY();
            for (u32 pixel : pixels) std::cout << " " << pixel;
            std::cout << "\n";
        }
        return 0;
    }
    if (std::string(argv[1]) == "--cursor-hud") {
        auto& screen = server.GetScreen();
        ludashi::x11::PointerSprite arrow(screen, 105, u32(68), u32(69), 0x000000, 0xffffff);
        if (arrow.GetHotspotX() != 1 || arrow.GetHotspotY() != 1) return 20;
        u32 tip{};
        arrow.Image()->ReadPixels(reinterpret_cast<u8*>(&tip), 1, 1, 1, 1, 1);
        if ((tip >> 24) != 255) return 21;
        auto source = screen.CreateDrawable(3, 1, u8(1));
        auto mask = screen.CreateDrawable(3, 1, u8(1));
        const u8 src[] = {3,0,0,0}, msk[] = {5,0,0,0};
        source->WriteBinaryPixels(src, 3, 1, 1, 0);
        mask->WriteBinaryPixels(msk, 3, 1, 1, 0);
        ludashi::x11::PointerSprite cursor(screen, 103, 1, 0, *source, mask.get(), 0x123456, 0xabcdef);
        u32 pixels[3]{};
        cursor.Image()->ReadPixels(reinterpret_cast<u8*>(pixels), 0, 0, 3, 1, 3);
        if (pixels[0] != 0xff123456 || pixels[1] != 0 || pixels[2] != 0xffabcdef || cursor.GetHotspotX() != 1) return 3;
        cursor.Recolor(0x908070, 0x102030);
        cursor.Image()->ReadPixels(reinterpret_cast<u8*>(pixels), 0, 0, 3, 1, 3);
        if (pixels[0] != 0xff908070 || pixels[1] != 0 || pixels[2] != 0xff102030) return 4;
        ludashi::x11::PointerSprite opaque(screen, 104, 0, 0, *source, nullptr, 0x123456, 0xabcdef);
        opaque.Image()->ReadPixels(reinterpret_cast<u8*>(pixels), 0, 0, 3, 1, 3);
        if (pixels[0] != 0xff123456 || pixels[1] != 0xff123456 || pixels[2] != 0xffabcdef) return 5;
        // The HUD counts producer frames, including more than one per compositor draw.
        auto lock = server.Lock();
        auto* root = server.Windows().GetRootWindow();
        auto makeWindow = [&](u32 id, ludashi::x11::WindowNode* parent) {
            const ludashi::x11::WindowNode::Definition initial{
                .parent = parent, .width = 64, .height = 64, .depth = 24,
            };
            auto w = std::make_shared<ludashi::x11::WindowNode>(server.Windows(), id, initial);
            w->SetTestMapping(true); server.AddResource(w); return w;
        };
        auto game = makeWindow(201, root), child = makeWindow(202, game.get()), desktop = makeWindow(203, root);
        auto probe = makeWindow(204, root);
        auto atom = server.Atoms().Intern("_MESA_DRV_ENGINE_NAME");
        const u8 engine[] = {'D', 'X', 'V', 'K'};
        game->ModifyProperty(atom, 31, 8, 0, engine);
        screen.HudFrame(child->id);
        if (screen.HudFrames() || screen.HudWindow()) return 6;
        screen.SetHudEnabled(true);
        probe->ModifyProperty(atom, 31, 8, 0, engine);
        screen.WindowPropertyChanged(probe.get(), atom);
        if (screen.HudWindow() != probe->id || screen.HudFrames()) return 9;
        for (int i = 0; i < 100; ++i) screen.HudFrame(child->id);
        screen.HudFrame(desktop->id);
        if (screen.HudFrames() != 100 || screen.HudWindow() != game->id) return 7;
        // A tagged background window cannot steal a renderer that is active.
        screen.HudFrame(probe->id);
        if (screen.HudFrames() != 100 || screen.HudWindow() != game->id) return 10;
        std::this_thread::sleep_for(std::chrono::milliseconds(1050));
        screen.HudFrame(probe->id);
        if (screen.HudFrames() != 1 || screen.HudWindow() != probe->id) return 11;
        screen.SetHudEnabled(false); screen.HudFrame(child->id);
        if (screen.HudFrames() || screen.HudWindow()) return 8;
        std::cout << "cursor mask/colors/recolor/hotspot and optional producer HUD passed" << std::endl;
        // These standalone resource fixtures are not attached to the managed tree.
        for (const auto& node : {game, child, desktop, probe}) node->SetTestMapping(false);
        return 0;
    }
    if (std::string(argv[1]) == "--disconnected-output") {
        int pair[2];
        if (socketpair(AF_UNIX, SOCK_STREAM, 0, pair) < 0) return 2;
        ludashi::x11::ClientSession client(server, ludashi::x11::OwnedDescriptor(pair[0]));
        close(pair[1]);
        xEvent event{};
        // Input and scene notifications use this same path outside RunLoop's catch.
        client.DeliverEvent(event);
        client.DeliverEvent(event);
        std::cout << "disconnected output survived" << std::endl;
        return 0;
    }
    if (std::string(argv[1]) == "--pointer-drag") {
        int sockets[2]; if (socketpair(AF_UNIX, SOCK_STREAM, 0, sockets)) return 2;
        ludashi::x11::ClientSession client(server, ludashi::x11::OwnedDescriptor(sockets[0]));
        auto& wm = server.Windows();
        const u32 mask = ButtonPressMask | ButtonReleaseMask | PointerMotionMask;
        auto window = wm.CreateWindow(&client, 0x400001, wm.GetRootWindow(), 20, 30, 64, 64,
                                       0, InputOutput, 24, CWEventMask, &mask);
        wm.MapWindow(&client, window.get());
        auto& mouse = server.PointerDevice();
        mouse.MoveTo(24, 34); // Enter first; the next move generates MotionNotify.
        mouse.MoveTo(25, 35);
        auto expect = [&](u8 type, u32 target, s16 x, s16 y) {
            xEvent event{};
            timeval timeout{1, 0}; setsockopt(sockets[1], SOL_SOCKET, SO_RCVTIMEO, &timeout, sizeof(timeout));
            if (recv(sockets[1], &event, sizeof(event), MSG_WAITALL) != sizeof(event) ||
                event.u.u.type != type || event.u.keyButtonPointer.event != target ||
                event.u.keyButtonPointer.rootX != x || event.u.keyButtonPointer.rootY != y) {
                std::cerr << "pointer event expected=" << int(type) << " got=" << int(event.u.u.type)
                          << " window=" << event.u.keyButtonPointer.event << " x=" << event.u.keyButtonPointer.rootX
                          << " y=" << event.u.keyButtonPointer.rootY << std::endl;
                std::abort();
            }
        };
        expect(MotionNotify, window->id, 25, 35);
        mouse.SetButton(1, true); expect(ButtonPress, window->id, 25, 35);
        mouse.MoveTo(300, 350); expect(MotionNotify, window->id, 300, 350);
        mouse.SetButton(1, false); expect(ButtonRelease, window->id, 300, 350);
        mouse.MoveTo(400, 450); // Implicit grab must have ended.
        char byte; if (recv(sockets[1], &byte, 1, MSG_DONTWAIT) >= 0) return 3;
        wm.GrabPointer(&client, window.get(), nullptr, nullptr, 0, mask, true);
        mouse.MoveTo(500, 550); expect(MotionNotify, window->id, 500, 550);
        mouse.SetButton(1, true); expect(ButtonPress, window->id, 500, 550);
        mouse.SetButton(1, false); expect(ButtonRelease, window->id, 500, 550);
        mouse.MoveTo(26, 36); expect(MotionNotify, window->id, 26, 36);
        wm.UngrabPointer(&client, 0);
        close(sockets[1]);
        std::cout << "PASS: implicit drag outside window, release, explicit owner_events fallback and normal routing" << std::endl;
        return 0;
    }
    if (std::string(argv[1]) == "--focus-hotpath") {
        int sockets[2];
        if (socketpair(AF_UNIX, SOCK_STREAM, 0, sockets) != 0) return 2;
        ludashi::x11::ClientSession client(server, ludashi::x11::OwnedDescriptor(sockets[0]));
        auto lock = server.Lock();
        auto& wm = server.Windows();
        auto* root = wm.GetRootWindow();
        auto left = wm.CreateWindow(&client, 0x400001, root, 0, 0, 32, 32, 0, InputOnly, 0, 0, nullptr);
        auto right = wm.CreateWindow(&client, 0x400002, root, 32, 0, 32, 32, 0, InputOnly, 0, 0, nullptr);
        left->SetTestMapping(true);
        right->SetTestMapping(true);
        const auto start = std::chrono::steady_clock::now();
        for (u32 index = 0; index < 500000; ++index) {
            wm.FocusInOutNotify(left.get(), right.get(), root, root, NotifyNormal);
            wm.FocusInOutNotify(right.get(), left.get(), root, root, NotifyNormal);
        }
        const auto elapsed = std::chrono::steady_clock::now() - start;
        close(sockets[1]);
        std::cout << std::chrono::duration_cast<std::chrono::nanoseconds>(elapsed).count() << std::endl;
        return 0;
    }
    if (std::string(argv[1]) == "--window-crossing-hotpath") {
        int sockets[2];
        if (socketpair(AF_UNIX, SOCK_STREAM, 0, sockets) != 0) return 2;
        ludashi::x11::ClientSession client(server, ludashi::x11::OwnedDescriptor(sockets[0]));
        auto lock = server.Lock();
        auto& wm = server.Windows();
        auto left = wm.CreateWindow(&client, 0x400001, wm.GetRootWindow(), 0, 0, 32, 32,
                                    0, InputOnly, 0, 0, nullptr);
        auto right = wm.CreateWindow(&client, 0x400002, wm.GetRootWindow(), 32, 0, 32, 32,
                                     0, InputOnly, 0, 0, nullptr);
        left->SetTestMapping(true);
        right->SetTestMapping(true);
        const auto start = std::chrono::steady_clock::now();
        for (u32 index = 0; index < 500000; ++index) {
            left->LeaveEnterNotify(33, 1, right.get(), NotifyNormal);
            right->LeaveEnterNotify(1, 1, left.get(), NotifyNormal);
        }
        const auto elapsed = std::chrono::steady_clock::now() - start;
        close(sockets[1]);
        std::cout << std::chrono::duration_cast<std::chrono::nanoseconds>(elapsed).count() << std::endl;
        return 0;
    }
    if (std::string(argv[1]) == "--window-stacking-hotpath") {
        int sockets[2];
        if (socketpair(AF_UNIX, SOCK_STREAM, 0, sockets) != 0) return 2;
        ludashi::x11::ClientSession client(server, ludashi::x11::OwnedDescriptor(sockets[0]));
        auto lock = server.Lock();
        auto& wm = server.Windows();
        auto* root = wm.GetRootWindow();
        std::vector<ludashi::x11::WindowNode*> windows;
        for (u32 index = 0; index < 128; ++index) {
            auto window = wm.CreateWindow(&client, 0x400001 + index, root, 0, 0, 1, 1,
                                          0, InputOutput, 24, 0, nullptr);
            window->SetTestMapping(true);
            windows.push_back(window.get());
        }
        u32 checksum = 0;
        const auto start = std::chrono::steady_clock::now();
        for (u32 index = 0; index < 1000000; ++index)
            checksum += root->HasStackOverlap(windows[127], windows[64]);
        const auto elapsed = std::chrono::steady_clock::now() - start;
        close(sockets[1]);
        std::cout << std::chrono::duration_cast<std::chrono::nanoseconds>(elapsed).count()
                  << " " << checksum << std::endl;
        return checksum == 1000000 ? 0 : 1;
    }
    if (std::string(argv[1]) == "--input-hotpath") {
        auto& keyboard = server.Keys();
        const auto start = std::chrono::steady_clock::now();
        for (unsigned iteration = 0; iteration < 1000000; ++iteration) {
            keyboard.SetKeyState(38, true);
            keyboard.SetKeyState(38, false);
        }
        const auto elapsed = std::chrono::steady_clock::now() - start;
        std::cout << std::chrono::duration_cast<std::chrono::nanoseconds>(elapsed).count() << std::endl;
        return keyboard.GetModifiersMask() ? 1 : 0;
    }
    if (std::string(argv[1]) == "--fence-hotpath") {
        auto lock = server.Lock();
        auto& screen = server.GetScreen();
        auto fence = std::make_shared<ludashi::x11::NativeFence>(0x300001, false);
        server.AddResource(fence);
        auto drawable = std::make_shared<ludashi::x11::NativeDrawable>(64, 64, 32);
        const auto start = std::chrono::steady_clock::now();
        for (u32 i = 0; i < 50000; ++i) {
            auto ticket = std::make_shared<ludashi::x11::PresentTicket>();
            ticket->window = server.Windows().GetRootWindow()->id;
            ticket->pixmap = 0x300002; ticket->serial = i;
            ticket->drawable = drawable; ticket->idleFence = fence->id;
            fence->triggered = false;
            screen.Present(ticket);
            if (!ticket->complete || !ticket->idle || !fence->triggered) return 3;
        }
        const auto us = std::chrono::duration_cast<std::chrono::microseconds>(std::chrono::steady_clock::now() - start).count();
        const u64 spurious = server.TakeTestNotifications();
        server.AddSyncWaiter(); screen.FenceSignaled(); server.RemoveSyncWaiter();
        if (server.TakeTestNotifications() != 1) return 4;
        std::cout << "Present hot path: 50000 frames, " << us << " us, " << spurious
                  << " unnecessary eventfd wakes; real waiter wakes immediately" << std::endl;
        return spurious ? 5 : 0;
    }
    server.UpdateSurface(new ANativeWindow);
    if (const char* hidden = std::getenv("LUDASHI_HOST_HIDDEN_WM_CLASS"); hidden && *hidden)
        server.GetScreen().SetUnviewableWMClasses({hidden});
    if (const char* rates = std::getenv("LUDASHI_HOST_RANDR_RATES")) {
        std::vector<u16> values; std::stringstream list(rates); std::string value;
        while (std::getline(list, value, ',')) values.push_back(std::stoi(value));
        server.GetScreen().SetRandrRates(std::move(values));
    }
    if (const char* diagnostics = std::getenv("WINLATOR_X11"))
        server.GetScreen().SetDiagnostics(std::string(diagnostics) == "1");
    if (const char* limit = std::getenv("LUDASHI_HOST_FPS_LIMIT"))
        server.GetScreen().SetOptions(false, true, std::atoi(limit), 60.f);
    if (std::getenv("LUDASHI_HOST_CURSOR_HIDDEN"))
        server.GetScreen().SetOptions(false, false, 0, 60.f);
    server.StartTest(std::stoi(argv[1]), argc == 3 ? std::stoi(argv[2]) : -1);
    std::cout << "ready" << std::endl;
    const bool inputTest = std::getenv("LUDASHI_HOST_INPUT") != nullptr;
    while (!quit) {
        if (!inputTest) { std::this_thread::sleep_for(std::chrono::milliseconds(10)); continue; }
        pollfd input{STDIN_FILENO, POLLIN, 0};
        if (poll(&input, 1, 10) <= 0 || !(input.revents & POLLIN)) continue;
        std::string line, command; int a{}, b{};
        if (!std::getline(std::cin, line)) break;
        std::istringstream parser(line); parser >> command >> a >> b;
        {
            auto lock = server.Lock();
            auto& mouse = server.PointerDevice();
            if (command == "key") server.Keys().SetKeyState(a, b != 0);
            else if (command == "relative") mouse.MoveBy(a, b);
            else if (command == "absolute") mouse.MoveTo(a, b);
            else if (command == "anchor") mouse.AnchorTo(a, b);
            else if (command == "button") mouse.SetButton(a, b != 0);
            else if (command == "raw") mouse.SetRawInputEnabled(a != 0);
            else if (command == "cursor") server.GetScreen().SetOptions(false, a != 0, 0, 60.f);
        }
        std::cout << "input" << std::endl;
    }
}



