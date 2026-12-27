#include "native_screen.h"
#include "VulkanRendererContext.h"
#include "native_magnifier.h"
#include <type_traits>
#include <cmath>
#include <poll.h>
#include <cerrno>
#ifdef __ANDROID__
#include "VulkanDriver.h"
#endif



namespace ludashi::x11 {
#ifdef __ANDROID__
std::unique_ptr<NativeRenderer> CreateNativeEGLRenderer(u16, u16, const NativeRendererConfig&);
std::unique_ptr<NativeRenderer> CreateNativeDisplayXRenderer(u16, u16, const NativeRendererConfig&);
#endif
class LudashiRenderer final : public NativeRenderer {
public:
    LudashiRenderer(u16 w, u16 h, bool validate, const NativeRendererConfig& config)
        : width(w), height(h), validation(validate), rendererConfig(config) {}
    ~LudashiRenderer() override { if (context) context->detachSurface(); context.reset(); }
    void Surface(ANativeWindow* window) override {
        if (!window) { if (context) context->detachSurface(); return; }
        if (!context) {
            void* driver = nullptr;
#ifdef __ANDROID__
            if (!rendererConfig.driverPath.empty()) {
                driver = openAdrenotoolsDriver(rendererConfig.driverPath.c_str(),
                        rendererConfig.libraryName.c_str(), rendererConfig.nativeLibDir.c_str());
                if (!driver) {
                    ANativeWindow_release(window);
                    throw std::runtime_error("Cannot load the selected X++ Vulkan driver");
                }
            }
#endif
            try {
                context = std::make_unique<VulkanRendererContext>(window, width, height, driver, validation,
                    rendererConfig.pipelineDirectory.c_str());
                context->frameHistory = rendererConfig.frameHistory.get();
                context->setVerboseLog(false);
            } catch (...) {
                ANativeWindow_release(window);
#ifdef __ANDROID__
                if (driver && !context) dlclose(driver);
#endif
                throw;
            }
            context->setPresentMode(static_cast<VkPresentModeKHR>(rendererConfig.presentMode));
            context->setSwapRB(rendererConfig.swapRB);
        } else {
            if (!context->surfaceDetached.load()) context->detachSurface();
            bool attached = context->reattachSurface(window);
            if (!attached) throw std::runtime_error("Cannot attach native Vulkan surface");
        }
        context->onSurfaceResized(ANativeWindow_getWidth(context->window), ANativeWindow_getHeight(context->window));
        UpdateTransform();
    }
    void Options(bool fs, bool visible, int limit, float rate, float newZoom) override {
        fullscreen = fs; cursor = visible; refresh = rate;
        if (zoom != newZoom) magnifierPan.Reset();
        zoom = newZoom;
        if (context) {
            context->setCursorVisible(visible);
            // Keep all zoom inside the existing Vulkan scene; no surface resize
            // or virtual RandR mode switch is needed.
            UpdateTransform();
        }
    }
    void VisualOptions(const NativeVisualOptions& options) override {
        const bool nextInteger = options.stretch == 2;
        const bool changed = integerScaling != nextInteger;
        integerScaling = nextInteger;
        if (!context) return;
        context->setFilterMode(integerScaling ? 1 : options.filter);
        context->setPostFXMode(integerScaling ? 0 : options.postFX);
        context->setStretchMode(options.stretch == 1 ? 1 : 0);
        if (changed) UpdateTransform();
        context->setSharpness(options.sharpness);
        wfgSelected = options.frameGenEngine == 1 || options.frameGenEngine == 2;
        context->setFrameGenerationEngine(options.frameGenEngine);
        const int target = options.targetRate == -1 ? int(std::round(options.refresh)) : options.targetRate;
        context->configureFrameGeneration(options.frameGen && context->isFrameGenerationSupported(), options.frameGenCache.c_str(),
            options.multiplier, target, options.flowScale, options.refresh);
    }
    NativeVisualState VisualState() const override {
        if (!context || context->surfaceDetached.load()) return {};
        return {true, context->isFrameGenerationSupported(), context->isFrameGenerationEnabled(),
            context->getGeneratedFrameCount()};
    }
    size_t PollCompleted(size_t maxReady) override {
        std::lock_guard lock(pendingMutex);
        return PollLocked(maxReady);
    }
    size_t WaitCompleted(size_t maxReady) override {
        Submission submission;
        {
            std::lock_guard lock(pendingMutex);
            if (!maxReady || pending.empty()) return 0;
            submission = pending.front();
        }
        // ReadyToDraw keeps this slot from being reset until retirement removes
        // it. NativeScreen serializes this wait with Drain/surface destruction.
        // Never hold pendingMutex while waiting: Draw may publish another slot.
        const auto result = submission.wait(submission.device, 1, &submission.fence,
                                            VK_TRUE, 10000000); // bounded shutdown/error latency
        if (result == VK_TIMEOUT) return 0;
        if (result != VK_SUCCESS) throw std::runtime_error("Native Vulkan fence wait failed");
        // NativeScreen serializes WaitCompleted, PollCompleted and Drain.
        // Since the wait succeeded, the head is ready without another driver call.
        std::lock_guard lock(pendingMutex);
        RetireFront();
        return 1 + PollLocked(maxReady - 1);
    }
    size_t PollLocked(size_t maxReady) {
        size_t ready = 0;
        while (ready < maxReady && !pending.empty()) {
            const auto& submission = pending.front();
            const VkResult status = submission.getStatus
                ? submission.getStatus(submission.device, submission.fence)
                : submission.wait(submission.device, 1, &submission.fence, VK_TRUE, 0);
            if (status == VK_NOT_READY || status == VK_TIMEOUT) break;
            if (status != VK_SUCCESS) throw std::runtime_error("Native Vulkan fence status failed");
            RetireFront();
            ++ready;
        }
        return ready;
    }
    size_t Drain() override {
        std::lock_guard lock(pendingMutex);
        size_t ready = PollLocked(SIZE_MAX);
        while (!pending.empty()) {
            const auto& submission = pending.front();
            if (submission.wait(submission.device, 1, &submission.fence, VK_TRUE, UINT64_MAX) != VK_SUCCESS)
                throw std::runtime_error("Native Vulkan surface drain failed");
            RetireFront();
            ++ready;
        }
        return ready;
    }
    bool ReadyToDraw() const override {
        if (!context || context->surfaceDetached.load()) return true;
        return (pendingSlots.load(std::memory_order_acquire) & SlotMask(context->currentFrame)) == 0;
    }
    NativeAHBMetrics TakeAHBMetrics() override {
        NativeAHBMetrics snapshot = ahbMetrics;
        snapshot.cacheEntries = context ? context->ahbImportCache.size() : 0;
        ahbMetrics = {};
        return snapshot;
    }
    bool Draw(NativeFrame& frame, const NativeFrameLatch& latch) override {
        if (!context || context->surfaceDetached.load()) return false;
        context->setNativeDiagnostics(frame.diagnostics);
        context->nativeCommandCacheEnabled = frame.commandCacheEnabled;
        // Never enter renderFrame's slot wait while the prior submission is still
        // running. Let the producer continue and retain the last valid scene.
        if (!ReadyToDraw()) return false;
        const bool generating = context->isFrameGenerationEnabled();
        if (generating)
            context->setFrameGenerationSourceCount(frame.frameGenSourceFrames);
        const uint32_t slot = context->currentFrame;
        struct Binding {
            LudashiRenderer* renderer;
            NativeFrame* frame;
            const NativeFrameLatch* latch;
        } binding{this, &frame, &latch};
        context->nativeFrameReadyData = &binding;
        context->nativeFrameReady = [](void* value) {
            auto& b = *static_cast<Binding*>(value);
            if (*b.latch) (*b.latch)(*b.frame);
            b.renderer->UpdateScene(*b.frame);
            if (b.renderer->wfgSelected && b.renderer->context->isFrameGenerationEnabled())
                b.renderer->context->setFrameGenerationSourceCount(b.frame->frameGenSourceFrames);
        };
        struct ClearBinding {
            VulkanRendererContext* context;
            ~ClearBinding() { context->nativeFrameReady = nullptr; context->nativeFrameReadyData = nullptr; }
        } clearBinding{context.get()};
        const u64 serial = context->slotSerial[slot];
        // A slot removed from pending has a completed fence. If a prior Draw
        // failed after submission and before registration, ask the driver.
        context->renderFrame(serial == registeredSerials[slot]);
        if (context->slotSerial[slot] == serial) return false;
        // Retain precisely the scene sampled after acquire, through its GPU fence.
        {
            std::lock_guard lock(pendingMutex);
            pending.push_back({slot, context->device, context->inFlightFences[slot],
                               context->vk_.GetFenceStatus, context->vk_.WaitForFences});
            registeredSerials[slot] = context->slotSerial[slot];
            pendingSlots.store(pendingSlots.load(std::memory_order_relaxed) | SlotMask(slot),
                               std::memory_order_release);
        }
        return true;
    }
private:
    bool wfgSelected{};
    void UpdateScene(const NativeFrame& frame) {
        sceneDirty |= scene.size() != frame.entries.size();
        scene.resize(frame.entries.size());
        ++sceneSerial;
        size_t visibleBindings = 0;
        for (size_t index = 0; index < scene.size(); ++index) {
            const auto& entry = frame.entries[index];
            // Java-compatible IDLE does not invalidate scene content. Resource
            // references remain retained independently until this GPU work retires.
            auto& d = *entry.drawable;
            const u64 id = d.ID();
            auto& binding = registry.try_emplace(id, entry.drawable).first->second;
            if (binding.lastVisible != sceneSerial) {
                binding.lastVisible = sceneSerial;
                ++visibleBindings;
            }
            if (AHardwareBuffer* ahb = d.HardwareBuffer()) {
                if (entry.ticket && entry.ticket->acquireFence >= 0 &&
                    binding.lastWaitedTicket.lock() != entry.ticket) {
                    struct pollfd pfd{entry.ticket->acquireFence, POLLIN, 0};
                    while (poll(&pfd, 1, 500) < 0 && errno == EINTR) {}
                    binding.lastWaitedTicket = entry.ticket;
                }
                // NativeDrawable owns one immutable AHB for the lifetime of its ID.
                if (!binding.revision) {
                    // Optional diagnostics: no cache probe or clock read when disabled.
                    const bool trace = frame.diagnostics;
                    const bool cached = trace && context->ahbImportCache.contains(ahb);
                    const auto start = trace && !cached
                        ? std::chrono::steady_clock::now() : std::chrono::steady_clock::time_point{};
                    context->updateWindowContentAHB(id, ahb, d.GetWidth(), d.GetHeight(), entry.x, entry.y);
                    const auto updated = context->texMap.find(id);
                    if (updated == context->texMap.end() || !updated->second.isAHB ||
                        updated->second.ahb != ahb)
                        throw std::runtime_error("Native AHB import failed");
                    binding.revision = 1;
                    if (trace) {
                        if (cached) {
                            ++ahbMetrics.cacheHits;
                        } else {
                            ++ahbMetrics.vkImports;
                            const auto ns = static_cast<u64>(std::chrono::duration_cast<std::chrono::nanoseconds>(
                                std::chrono::steady_clock::now() - start).count());
                            ahbMetrics.importNs += ns;
                            ahbMetrics.maxImportNs = std::max(ahbMetrics.maxImportNs, ns);
#ifdef LUDASHI_NATIVE_X11
                            if (importLogCount++ < 8)
                                __android_log_print(ANDROID_LOG_DEBUG, "Winlator_Renderer",
                                    "updateWindowContentAHB: imported new AHB %p img=%p for id=%llu (%dx%d)",
                                    (void*)ahb, (void*)updated->second.img,
                                    static_cast<unsigned long long>(id), updated->second.w, updated->second.h);
#endif
                        }
                    }
                } else if (frame.diagnostics) {
                    ++ahbMetrics.unchangedDrawables;
                }
            } else if (binding.revision != entry.revision) {
                const auto& pixels = *entry.pixels;
                // X11's native little-endian 0xAARRGGBB is already BGRA in memory.
                // VulkanRendererContext's CPU texture is VK_FORMAT_B8G8R8A8_UNORM.
                // The upload copies these bytes without modifying the source.
                context->updateWindowContent(id, const_cast<u8*>(pixels.data()),
                                             d.GetWidth(), d.GetHeight(), d.GetWidth(),
                                             entry.x, entry.y);
                if (context->texMap.find(id) != context->texMap.end()) binding.revision = entry.revision;
            }
            auto& row = scene[index];
            if (row.id != static_cast<int64_t>(id) || row.x != entry.x || row.y != entry.y) {
                row = {static_cast<int64_t>(id), entry.x, entry.y};
                sceneDirty = true;
            }
        }
        // Every selected drawable is retained by the frame. Only scan weak
        // references when at least one registered drawable is off screen.
        if (visibleBindings < registry.size()) {
            for (auto i = registry.begin(); i != registry.end();) {
                if (i->second.drawable.expired()) {
                    context->removeWindow(i->first);
                    i = registry.erase(i);
                } else ++i;
            }
        }
        if (frame.cursor && frame.cursorPixels && cursorID != frame.cursor->ID()) {
            const auto& d = *frame.cursor;
            // PointerSprite pixels share the same BGRA byte order as desktop uploads.
            context->updateCursorImage(const_cast<u8*>(frame.cursorPixels->data()),
                                       d.GetWidth(), d.GetHeight(), d.GetWidth(), 0, 0);
            cursorID = d.ID();
        }
        context->setExternalScene(sceneDirty ? &scene : nullptr, frame.cursorX, frame.cursorY,
                                  cursor && bool(frame.cursor));
        sceneDirty = false;
        if (zoom > 1.f && (frame.cursorX != lastCursorX || frame.cursorY != lastCursorY)) {
            lastCursorX = frame.cursorX;
            lastCursorY = frame.cursorY;
            UpdateTransform();
        } else {
            lastCursorX = frame.cursorX;
            lastCursorY = frame.cursorY;
        }
    }
    void UpdateTransform() {
        if (!context || context->surfaceWidth <= 0 || context->surfaceHeight <= 0) return;
        const int outW = context->surfaceWidth, outH = context->surfaceHeight;
        float aspect = std::min(float(outW) / width, float(outH) / height);
        const int integerFactor = std::min(outW / width, outH / height);
        const bool pixelAligned = integerScaling && integerFactor >= 1;
        if (pixelAligned) aspect = float(integerFactor);
        const bool stretch = fullscreen && !integerScaling;
        const float baseSx = stretch ? 1.f : width * aspect / outW;
        const float baseSy = stretch ? 1.f : height * aspect / outH;
        const float baseX = pixelAligned ? float((outW - width * integerFactor) / 2) * width / outW
                                         : width * (1.f - baseSx) * .5f;
        const float baseY = pixelAligned ? float((outH - height * integerFactor) / 2) * height / outH
                                         : height * (1.f - baseSy) * .5f;
        magnifierPan.Update(lastCursorX, lastCursorY, width, height, zoom);
        context->setTransform(baseX - magnifierPan.x * baseSx,
                              baseY - magnifierPan.y * baseSy,
                              baseSx * zoom, baseSy * zoom);
    }
    // The completion worker reads only immutable submission handles, never
    // mutable context state. ReadyToDraw prevents resetting a tracked slot;
    // removing its signaled fence under this mutex permits safe reuse.
    struct Submission {
        uint32_t slot;
        VkDevice device;
        VkFence fence;
        PFN_vkGetFenceStatus getStatus;
        PFN_vkWaitForFences wait;
    };
    mutable std::mutex pendingMutex;
    std::deque<Submission> pending;
    static_assert(std::extent_v<decltype(VulkanRendererContext::slotSerial)> <= 32);
    static uint32_t SlotMask(uint32_t slot) { return uint32_t{1} << slot; }
    std::atomic<uint32_t> pendingSlots{0};
    // All mask writes are serialized with the queue. Readiness can be checked
    // under the scene lock without also contending for the retirement lock.
    void RetireFront() {
        const uint32_t mask = SlotMask(pending.front().slot);
        pending.pop_front();
        pendingSlots.store(pendingSlots.load(std::memory_order_relaxed) & ~mask,
                           std::memory_order_release);
    }
    u64 registeredSerials[std::extent_v<decltype(VulkanRendererContext::slotSerial)>]{};
    int width, height;
    const bool validation;
    const NativeRendererConfig rendererConfig;
    bool fullscreen{}, cursor{true}, integerScaling{};
    float refresh{60}, zoom{1.f};
    int lastCursorX{}, lastCursorY{};
    NativeMagnifierPan magnifierPan{};
    u64 cursorID{};
    NativeAHBMetrics ahbMetrics{};
    u32 importLogCount{};
    std::unique_ptr<VulkanRendererContext> context;
    struct BindingState {
        explicit BindingState(const sp<NativeDrawable>& image) : drawable(image) {}
        std::weak_ptr<NativeDrawable> drawable;
        std::weak_ptr<PresentTicket> lastWaitedTicket;
        u64 revision{}, lastVisible{};
    };
    std::unordered_map<u64, BindingState> registry;
    bool sceneDirty{true};
    u64 sceneSerial{};
    std::vector<VulkanRendererContext::RenderEntry> scene;
};
std::unique_ptr<NativeRenderer> CreateNativeRenderer(u16 w, u16 h, bool validation, const NativeRendererConfig& config) {
#ifdef __ANDROID__
    if (config.backend == NativeRendererConfig::Backend::EGL) return CreateNativeEGLRenderer(w, h, config);
    if (config.backend == NativeRendererConfig::Backend::DisplayX) return CreateNativeDisplayXRenderer(w, h, config);
#endif
    return std::make_unique<LudashiRenderer>(w, h, validation, config);
}
}


