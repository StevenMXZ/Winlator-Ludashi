#include "base/diagnostics.h"
#include "native_screen.h"
#include "native_backend_geometry.h"
#include "../../winlator/renderer/renderer_metrics.hpp"
#include <android/surface_control.h>
#include <android/performance_hint.h>
#include <android/data_space.h>
#include <android/hdr_metadata.h>
#include <sys/syscall.h>
#include <dlfcn.h>
#if defined(__aarch64__)
#include <arm_neon.h>
#endif
#ifdef __ANDROID__
#include "native_displayx_effects.h"
#include "zerofg/displayx_zerofg.hpp"
#endif

namespace ludashi::x11 {
namespace {
struct SurfaceAPI {
    struct Library {
        void *handle = dlopen("libandroid.so", RTLD_NOW | RTLD_LOCAL);
        ~Library() {
            if (handle)
                dlclose(handle);
        }
        operator void *() const {
            return handle;
        }
    } library;
    template <class T> T Load(const char *name) {
        auto function = reinterpret_cast<T>(library ? dlsym(library, name) : nullptr);
        if (!function)
            throw std::runtime_error("X++ DisplayX requires Android 10 SurfaceControl support");
        return function;
    }
    ASurfaceControl *(*root)(ANativeWindow *,
                             const char *) = Load<decltype(root)>("ASurfaceControl_createFromWindow");
    ASurfaceControl *(*child)(ASurfaceControl *,
                              const char *) = Load<decltype(child)>("ASurfaceControl_create");
    void (*release)(ASurfaceControl *) = Load<decltype(release)>("ASurfaceControl_release");
    ASurfaceTransaction *(*transaction)() = Load<decltype(transaction)>("ASurfaceTransaction_create");
    void (*destroy)(ASurfaceTransaction *) = Load<decltype(destroy)>("ASurfaceTransaction_delete");
    void (*apply)(ASurfaceTransaction *) = Load<decltype(apply)>("ASurfaceTransaction_apply");
    void (*buffer)(ASurfaceTransaction *, ASurfaceControl *, AHardwareBuffer *,
                   int) = Load<decltype(buffer)>("ASurfaceTransaction_setBuffer");
    void (*geometry)(ASurfaceTransaction *, ASurfaceControl *, const ARect &, const ARect &,
                     int32_t) = Load<decltype(geometry)>("ASurfaceTransaction_setGeometry");
    void (*order)(ASurfaceTransaction *, ASurfaceControl *,
                  int32_t) = Load<decltype(order)>("ASurfaceTransaction_setZOrder");
    void (*visibility)(ASurfaceTransaction *, ASurfaceControl *, ASurfaceTransactionVisibility) =
        Load<decltype(visibility)>("ASurfaceTransaction_setVisibility");
    void (*transparency)(ASurfaceTransaction *, ASurfaceControl *, ASurfaceTransactionTransparency) =
        Load<decltype(transparency)>("ASurfaceTransaction_setBufferTransparency");
    void (*complete)(ASurfaceTransaction *, void *, void (*)(void *, ASurfaceTransactionStats *)) =
        Load<decltype(complete)>("ASurfaceTransaction_setOnComplete");
    void (*reparent)(ASurfaceTransaction *, ASurfaceControl *,
                     ASurfaceControl *) = Load<decltype(reparent)>("ASurfaceTransaction_reparent");
    void (*dataSpace)(ASurfaceTransaction*, ASurfaceControl*, ADataSpace) =
        reinterpret_cast<decltype(dataSpace)>(dlsym(library, "ASurfaceTransaction_setBufferDataSpace"));
    void (*smpte)(ASurfaceTransaction*, ASurfaceControl*, AHdrMetadata_smpte2086*) =
        reinterpret_cast<decltype(smpte)>(dlsym(library, "ASurfaceTransaction_setHdrMetadata_smpte2086"));
    void (*cta)(ASurfaceTransaction*, ASurfaceControl*, AHdrMetadata_cta861_3*) =
        reinterpret_cast<decltype(cta)>(dlsym(library, "ASurfaceTransaction_setHdrMetadata_cta861_3"));
    using BackPressure = void (*)(ASurfaceTransaction *, ASurfaceControl *, bool);
    BackPressure backPressure =
        reinterpret_cast<BackPressure>(dlsym(library, "ASurfaceTransaction_setEnableBackPressure"));
    using GetHintManager = APerformanceHintManager *(*)();
    using CreateHintSession = APerformanceHintSession *(*)(APerformanceHintManager *, const int32_t *, size_t,
                                                           int64_t);
    using UpdateHint = int (*)(APerformanceHintSession *, int64_t);
    using CloseHint = void (*)(APerformanceHintSession *);
    GetHintManager hintManager =
        reinterpret_cast<GetHintManager>(dlsym(library, "APerformanceHint_getManager"));
    CreateHintSession createHint =
        reinterpret_cast<CreateHintSession>(dlsym(library, "APerformanceHint_createSession"));
    UpdateHint hintTarget =
        reinterpret_cast<UpdateHint>(dlsym(library, "APerformanceHint_updateTargetWorkDuration"));
    UpdateHint hintWork =
        reinterpret_cast<UpdateHint>(dlsym(library, "APerformanceHint_reportActualWorkDuration"));
    CloseHint closeHint = reinterpret_cast<CloseHint>(dlsym(library, "APerformanceHint_closeSession"));
    void (*frameTimeline)(ASurfaceTransaction*, int64_t) =
        reinterpret_cast<decltype(frameTimeline)>(dlsym(library, "ASurfaceTransaction_setFrameTimeline"));
    void (*presentTime)(ASurfaceTransaction *, int64_t) =
        reinterpret_cast<decltype(presentTime)>(dlsym(library, "ASurfaceTransaction_setDesiredPresentTime"));
};
struct HardwareBuffer {
    AHardwareBuffer *value{};
    explicit HardwareBuffer(AHardwareBuffer *buffer) : value(buffer) {
        if (value)
            AHardwareBuffer_acquire(value);
    }
    ~HardwareBuffer() {
        if (value)
            AHardwareBuffer_release(value);
    }
};
class DisplayXNativeRenderer final : public NativeRenderer {
    struct Layer {
        ASurfaceControl *control{};
        sp<HardwareBuffer> image;
        u64 drawable{}, revision{}, seen{};
        std::weak_ptr<NativeExternalFrame> presentation;
        std::weak_ptr<PresentTicket> ticket;
        bool attached{}, stateValid{}, visible{}, opaque{}, backPressure{};
        ARect source{}, destination{};
        u64 layoutRevision{};
        std::array<int, 6> layout{};
        int order{};
        u32 colorSpace{UINT32_MAX};
        std::array<float, 12> hdr{};
        bool hasHdr{};
#ifdef __ANDROID__
        u64 effectRevision{};
#endif
    };
    struct Submission {
        bool completed{};
        std::chrono::steady_clock::time_point submitTime{};
        std::vector<sp<NativeExternalFrame>> external;
    };
    struct Queue {
        std::mutex mutex;
        std::condition_variable cv;
        std::deque<sp<Submission>> pending;
        APerformanceHintSession *hint{};
        SurfaceAPI::UpdateHint hintWork{};
        std::chrono::steady_clock::time_point hintPrev{};
        std::atomic<uint64_t> completeTotalNs{0};
        std::atomic<uint64_t> completeMaxNs{0};
        std::atomic<uint64_t> completeCount{0};
    };
    struct Callback {
        sp<Queue> queue;
        sp<Submission> submission;
    };
    std::unique_ptr<SurfaceAPI> apiOwner;
    SurfaceAPI *api{};
    ASurfaceTransaction *reusableTransaction{};
    u64 sceneSerial{};
    u64 cursorImage{}, cursorRevision{};
    bool cursorHasPixels{};
    NativeRendererConfig config;
    int width, height;
    ANativeWindow *window{};
    ASurfaceControl *root{};
    APerformanceHintSession *hint{};
#ifdef __ANDROID__
    DisplayXEffectProcessor effectProcessor;
    ludashi::zerofg_host::DisplayXZeroFgSession zeroFgSession;
    u64 effectRevision{1};
#endif
    std::unordered_map<u64, Layer> layers;
    sp<Queue> queue = std::make_shared<Queue>();
    bool fullscreen{}, cursorVisible{true};
    int stretchMode{}; // 0=normal (fit/stretch), 1=soft stretch, 2=integer scaling
    bool overlayBuffers[2]{true, true};
    float zoom{1}, refresh{60};
    NativeMagnifierPan pan;
    NativeBackendGeometry geometry;
    u64 layoutRevision{};
    int64_t lastFrameTimeline{-1};
    std::chrono::steady_clock::time_point target{};
    metrics::Clock::time_point metricWindow{};
    uint64_t mFrames{}, mLayers{}, mExternal{}, mEffectRuns{}, mZeroFgFrames{}, mGeomUpdates{};
    metrics::TimingStat mEffect{}, mZeroFg{}, mTxApply{};
    metrics::FrameGapTracker mGap{};
    bool mTraceActive{};
    static void OnComplete(void *value, ASurfaceTransactionStats *) {
        std::unique_ptr<Callback> callback(static_cast<Callback *>(value));
        const auto submitTime = callback->submission->submitTime;
        if (submitTime.time_since_epoch().count() != 0) {
            const uint64_t delayNs = metrics::elapsedNs(submitTime);
            callback->queue->completeTotalNs.fetch_add(delayNs, std::memory_order_relaxed);
            callback->queue->completeCount.fetch_add(1, std::memory_order_relaxed);
            uint64_t prevMax = callback->queue->completeMaxNs.load(std::memory_order_relaxed);
            while (delayNs > prevMax && !callback->queue->completeMaxNs.compare_exchange_weak(
                       prevMax, delayNs, std::memory_order_relaxed)) {}
        }
        for (const auto &frame : callback->submission->external)
            frame->Complete();
        {
            std::lock_guard lock(callback->queue->mutex);
            if (callback->queue->hint && callback->queue->hintWork) {
                const auto now = std::chrono::steady_clock::now();
                if (callback->queue->hintPrev.time_since_epoch().count()) {
                    const int64_t elapsed = std::max<int64_t>(
                        1, std::chrono::duration_cast<std::chrono::nanoseconds>(
                               now - callback->queue->hintPrev).count());
                    callback->queue->hintWork(callback->queue->hint, elapsed);
                }
                callback->queue->hintPrev = now;
            }
            callback->submission->completed = true;
        }
        callback->queue->cv.notify_all();
    }
    size_t PollLocked(size_t limit) {
        size_t count{};
        while (count < limit && !queue->pending.empty() && queue->pending.front()->completed) {
            queue->pending.pop_front();
            ++count;
        }
        return count;
    }
    sp<HardwareBuffer> Image(const sp<NativeDrawable> &drawable, const sp<const std::vector<u8>> &pixels, bool opaque) {
        if (auto *buffer = drawable->HardwareBuffer())
            return std::make_shared<HardwareBuffer>(buffer);
        if (!pixels)
            throw std::runtime_error("Missing X++ DisplayX pixel snapshot");
        AHardwareBuffer_Desc description{};
        description.width = drawable->GetWidth();
        description.height = drawable->GetHeight();
        description.layers = 1;
        description.format = AHARDWAREBUFFER_FORMAT_R8G8B8A8_UNORM;
        description.usage = AHARDWAREBUFFER_USAGE_CPU_WRITE_OFTEN | AHARDWAREBUFFER_USAGE_GPU_SAMPLED_IMAGE;
        AHardwareBuffer *buffer{};
        if (overlayBuffers[opaque]) description.usage |= AHARDWAREBUFFER_USAGE_COMPOSER_OVERLAY;
        if (AHardwareBuffer_allocate(&description, &buffer)) {
            overlayBuffers[opaque] = false;
            description.usage &= ~AHARDWAREBUFFER_USAGE_COMPOSER_OVERLAY;
            if (AHardwareBuffer_allocate(&description, &buffer))
                throw std::runtime_error("Cannot allocate X++ DisplayX backing buffer");
        }
        auto result = std::make_shared<HardwareBuffer>(buffer);
        AHardwareBuffer_release(buffer);
        AHardwareBuffer_describe(buffer, &description);
        void *address{};
        if (AHardwareBuffer_lock(buffer, AHARDWAREBUFFER_USAGE_CPU_WRITE_OFTEN, -1, nullptr, &address))
            throw std::runtime_error("Cannot update X++ DisplayX backing buffer");
        for (u32 y = 0; y < drawable->GetHeight(); ++y) {
            const auto *source =
                reinterpret_cast<const u32 *>(pixels->data() + size_t(y) * drawable->GetStride());
            auto *destination = static_cast<u32 *>(address) + size_t(y) * description.stride;
            u32 x = 0;
#if defined(__aarch64__)
            for (const u32 width = drawable->GetWidth(); x + 16 <= width; x += 16) {
                uint8x16x4_t px = vld4q_u8(reinterpret_cast<const uint8_t *>(source + x));
                const uint8x16_t tmp = px.val[0];
                px.val[0] = px.val[2];
                px.val[2] = tmp;
                vst4q_u8(reinterpret_cast<uint8_t *>(destination + x), px);
            }
#endif
            for (; x < drawable->GetWidth(); ++x) {
                const u32 pixel = source[x];
                destination[x] = (pixel & 0xff00ff00u) | ((pixel & 0xffu) << 16) | ((pixel >> 16) & 0xffu);
            }
        }
        AHardwareBuffer_unlock(buffer, nullptr);
        return result;
    }
    bool SetLayer(ASurfaceTransaction *transaction, u64 key, const sp<NativeDrawable> &drawable,
                  const sp<const std::vector<u8>> &pixels, u64 revision, int x, int y, int w, int h,
                  int order, bool opaque, bool cursor, const sp<NativeExternalFrame> &external = {},
                  const sp<PresentTicket> &ticket = {}) {
        bool deferredExternal = false;
        auto &layer = layers[key];
        layer.seen = sceneSerial;
        if (!layer.control) {
            layer.control = api->child(root, cursor ? "X++ cursor" : "X++ window");
            if (!layer.control)
                throw std::runtime_error("Cannot create X++ DisplayX layer");
        }
        const int imageWidth = drawable->GetWidth(), imageHeight = drawable->GetHeight();
        const std::array layout{x, y, w, h, imageWidth, imageHeight};
        const bool layoutChanged = !layer.stateValid || !layer.visible ||
            layer.layoutRevision != layoutRevision || layer.layout != layout;
        ARect destination = layer.destination, source = layer.source;
        bool visible = layer.visible;
        if (layoutChanged) {
            const float left = geometry.ox + x * geometry.sx, top = geometry.oy + y * geometry.sy;
            const float right = left + w * geometry.sx, bottom = top + h * geometry.sy;
            destination = {std::max(geometry.left, int(std::floor(left))),
                           std::max(geometry.top, int(std::floor(top))),
                           std::min(geometry.right, int(std::ceil(right))),
                           std::min(geometry.bottom, int(std::ceil(bottom)))};
            visible = destination.left < destination.right && destination.top < destination.bottom;
            if (visible) {
                source = {
                    std::clamp(int(std::floor((destination.left - left) * imageWidth / (right - left))), 0, imageWidth),
                    std::clamp(int(std::floor((destination.top - top) * imageHeight / (bottom - top))), 0, imageHeight),
                    std::clamp(int(std::ceil((destination.right - left) * imageWidth / (right - left))), 0, imageWidth),
                    std::clamp(int(std::ceil((destination.bottom - top) * imageHeight / (bottom - top))), 0, imageHeight)};
            }
        }
        if (!layer.stateValid || layer.visible != visible)
            api->visibility(transaction, layer.control,
                            visible ? ASURFACE_TRANSACTION_VISIBILITY_SHOW
                                    : ASURFACE_TRANSACTION_VISIBILITY_HIDE);
        layer.visible = visible;
        if (!visible) {
            // Release a previously visible buffer instead of retaining a hidden
            // scanout candidate. Do not allocate/copy offscreen pixel snapshots.
            if (layer.attached) api->buffer(transaction, layer.control, nullptr, -1);
            layer.attached = false;
            return false;
        }
        const bool ticketChanged = ticket && layer.ticket.lock() != ticket;
        const bool changed = layer.drawable != drawable->ID() || layer.revision != revision ||
                             layer.opaque != opaque || (ticketChanged && !drawable->HardwareBuffer());
        if (changed) {
            // Imported AHBs are already retained by the selected NativeFrame and
            // by SurfaceControl after apply. Avoid a shared wrapper allocation
            // and acquire/release pair on every swapchain image change.
            layer.image = drawable->HardwareBuffer() ? nullptr : Image(drawable, pixels, opaque);
            layer.drawable = drawable->ID();
            layer.revision = revision;
        }
#ifdef __ANDROID__
        const bool fxChanged = !cursor && (layer.effectRevision != effectRevision || layoutChanged);
        if (changed || fxChanged || !layer.attached || (external && layer.presentation.lock() != external) || ticketChanged) {
            int fence = external && external->fence >= 0
                            ? dup(external->fence)
                            : (ticket && ticket->acquireFence >= 0 ? dup(ticket->acquireFence) : -1);
            AHardwareBuffer *targetBuffer = drawable->HardwareBuffer()
                                                ? drawable->HardwareBuffer()
                                                : layer.image->value;
            int targetW = imageWidth;
            int targetH = imageHeight;
            uint32_t cachedFormat = drawable->HardwareBuffer()
                                                ? drawable->HardwareBufferFormat()
                                                : AHARDWAREBUFFER_FORMAT_R8G8B8A8_UNORM;
            const int dstW = std::max(0, destination.right - destination.left);
            const int dstH = std::max(0, destination.bottom - destination.top);
            const bool zeroFgActive = !cursor && targetBuffer && zeroFgSession.IsActive();
            const int zfgUpscaleMode = zeroFgActive ? effectProcessor.GetUpscalerMode() : 0;
            const bool deferUpscaleToZeroFg = zeroFgActive && zfgUpscaleMode != 0 &&
                                              dstW >= imageWidth && dstH >= imageHeight &&
                                              (dstW > imageWidth || dstH > imageHeight);
            if (!cursor && targetBuffer) {
                bool consumed = false;
                const auto fxStart = mTraceActive ? metrics::Clock::now() : metrics::Clock::time_point{};
                auto fx = effectProcessor.Process(drawable->ID(), targetBuffer, imageWidth, imageHeight,
                                                  cachedFormat, fence, &consumed, true, dstW, dstH,
                                                  deferUpscaleToZeroFg);
                if (fx.buffer) {
                    if (mTraceActive) {
                        mEffect.addSince(fxStart);
                        ++mEffectRuns;
                    }
                    if (fence >= 0 && !consumed) close(fence);
                    targetBuffer = fx.buffer;
                    fence = fx.fence;
                    cachedFormat = AHARDWAREBUFFER_FORMAT_R8G8B8A8_UNORM;
                    if (fx.width > 0 && fx.height > 0) {
                        targetW = fx.width;
                        targetH = fx.height;
                    }
                    if (fx.width > 0 && fx.height > 0 && (fx.width != imageWidth || fx.height != imageHeight)) {
                        const float sx = float(fx.width) / float(std::max(1, imageWidth));
                        const float sy = float(fx.height) / float(std::max(1, imageHeight));
                        source = {
                            std::clamp(int(std::floor(source.left * sx)), 0, fx.width),
                            std::clamp(int(std::floor(source.top * sy)), 0, fx.height),
                            std::clamp(int(std::ceil(source.right * sx)), 0, fx.width),
                            std::clamp(int(std::ceil(source.bottom * sy)), 0, fx.height)};
                    }
                }
            }
            bool handledByZeroFg = false;
            if (zeroFgActive) {
                ludashi::zerofg_host::DisplayXZeroFgSubmitParams zparams{};
                zparams.control = layer.control;
                zparams.srcBuffer = targetBuffer;
                zparams.srcWidth = targetW;
                zparams.srcHeight = targetH;
                zparams.srcAhbFormat = cachedFormat;
                zparams.acquireFenceFd = fence;
                zparams.sourceRect = source;
                zparams.destinationRect = destination;
                zparams.applyGeometry = true;
                if (deferUpscaleToZeroFg && targetW == imageWidth && targetH == imageHeight) {
                    zparams.upscalerMode = zfgUpscaleMode;
                    zparams.upscalerSharpness = effectProcessor.GetUpscalerSharpness();
                    zparams.upscaleOutWidth = dstW;
                    zparams.upscaleOutHeight = dstH;
                }
                if (external) {
                    auto extRef = external;
                    zparams.onRealFrameComplete = [extRef]() { extRef->Complete(); };
                }
                const auto zfgStart = mTraceActive ? metrics::Clock::now() : metrics::Clock::time_point{};
                handledByZeroFg = zeroFgSession.SubmitFrame(std::move(zparams));
                if (handledByZeroFg) {
                    if (mTraceActive) {
                        mZeroFg.addSince(zfgStart);
                        ++mZeroFgFrames;
                    }
                    deferredExternal = (external != nullptr);
                }
            }
            if (!handledByZeroFg) {
                api->buffer(transaction, layer.control, targetBuffer, fence);
            }
            layer.presentation = external;
            layer.ticket = ticket;
            layer.effectRevision = effectRevision;
            layer.attached = true;
        }
#else
        if (changed || !layer.attached || (external && layer.presentation.lock() != external) || ticketChanged) {
            int fence = external && external->fence >= 0 ? dup(external->fence) : -1;
            api->buffer(transaction, layer.control, drawable->HardwareBuffer()
                            ? drawable->HardwareBuffer() : layer.image->value, fence);
            layer.presentation = external;
            layer.ticket = ticket;
            layer.attached = true;
        }
#endif
        auto sameRect = [](const ARect &a, const ARect &b) {
            return a.left == b.left && a.top == b.top && a.right == b.right && a.bottom == b.bottom;
        };
        const bool needGeom = layoutChanged
#ifdef __ANDROID__
            || fxChanged
#endif
            ;
        if (needGeom && (!layer.stateValid || !sameRect(layer.source, source) ||
            !sameRect(layer.destination, destination))) {
            api->geometry(transaction, layer.control, source, destination, 0);
            if (mTraceActive) ++mGeomUpdates;
        }
        if (!layer.stateValid || layer.order != order)
            api->order(transaction, layer.control, order);
        if (!layer.stateValid || layer.opaque != opaque)
            api->transparency(transaction, layer.control,
                              opaque ? ASURFACE_TRANSACTION_TRANSPARENCY_OPAQUE
                                     : ASURFACE_TRANSACTION_TRANSPARENCY_TRANSLUCENT);
        const u32 colorSpace = external ? external->colorSpace : UINT32_MAX;
        if (api->dataSpace && (!layer.stateValid || layer.colorSpace != colorSpace)) {
            const ADataSpace space = colorSpace == 0 ? ADATASPACE_SRGB
                : colorSpace == 1000104008 ? ADATASPACE_BT2020_PQ
                : colorSpace == 1000104002 ? ADATASPACE_SCRGB_LINEAR : ADATASPACE_UNKNOWN;
            api->dataSpace(transaction, layer.control, space);
            layer.colorSpace = colorSpace;
        }
        if (external && external->hasHdr && (!layer.hasHdr || layer.hdr != external->hdr || !layer.stateValid)) {
            AHdrMetadata_smpte2086 smpte{}; AHdrMetadata_cta861_3 cta{};
            static_assert(sizeof(smpte) == 10 * sizeof(float) && sizeof(cta) == 2 * sizeof(float));
            memcpy(&smpte, external->hdr.data(), sizeof(smpte));
            memcpy(&cta, external->hdr.data() + 10, sizeof(cta));
            if (api->smpte) api->smpte(transaction, layer.control, &smpte);
            if (api->cta) api->cta(transaction, layer.control, &cta);
            layer.hdr = external->hdr; layer.hasHdr = true;
        }
        const bool backPressure = !cursor && external && external->presentMode == 2;
        if (api->backPressure && (!layer.stateValid || layer.backPressure != backPressure))
            api->backPressure(transaction, layer.control, backPressure);
        layer.source = source;
        layer.destination = destination;
        layer.layoutRevision = layoutRevision;
        layer.layout = layout;
        layer.order = order;
        layer.opaque = opaque;
        layer.backPressure = backPressure;
        layer.stateValid = true;
        return deferredExternal;
    }

  public:
    DisplayXNativeRenderer(int w, int h, const NativeRendererConfig &options)
        : config(options), width(w), height(h) {
#ifdef __ANDROID__
        zeroFgSession.SetDriverInfo(config.driverPath, config.libraryName, config.nativeLibDir);
#endif
    }
    ~DisplayXNativeRenderer() override {
        try {
            PrepareSurfaceChange();
            Drain();
            Surface(nullptr);
        } catch (...) {
        }
        if (reusableTransaction) api->destroy(reusableTransaction);
    }
    void PrepareSurfaceChange() override {
#ifdef __ANDROID__
        zeroFgSession.Flush();
#endif
        if (!root)
            return;
        auto *transaction = api->transaction();
        for (auto &[key, layer] : layers) {
            api->buffer(transaction, layer.control, nullptr, -1);
            layer.attached = false;
            layer.stateValid = false;
            api->visibility(transaction, layer.control, ASURFACE_TRANSACTION_VISIBILITY_HIDE);
        }
        api->visibility(transaction, root, ASURFACE_TRANSACTION_VISIBILITY_HIDE);
        api->apply(transaction);
        api->destroy(transaction);
    }
    void Surface(ANativeWindow *next) override {
#ifdef __ANDROID__
        zeroFgSession.Flush();
#endif
        if (root) {
            auto *transaction = api->transaction();
            for (auto &[key, layer] : layers) {
                api->buffer(transaction, layer.control, nullptr, -1);
                api->reparent(transaction, layer.control, nullptr);
                api->release(layer.control);
            }
            layers.clear();
#ifdef __ANDROID__
            effectProcessor.Reset();
            zeroFgSession.Reset();
#endif
            api->visibility(transaction, root, ASURFACE_TRANSACTION_VISIBILITY_HIDE);
            api->reparent(transaction, root, nullptr);
            api->apply(transaction);
            api->destroy(transaction);
            api->release(root);
            root = nullptr;
        }
        if (hint) {
            {
                std::lock_guard lock(queue->mutex);
                queue->hint = nullptr;
                queue->hintWork = nullptr;
                queue->hintPrev = {};
            }
            api->closeHint(hint);
            hint = nullptr;
        }
        if (window)
            ANativeWindow_release(window);
        window = next;
        target = {};
        lastFrameTimeline = -1;
        if (window) {
            if (!api) {
                apiOwner = std::make_unique<SurfaceAPI>();
                api = apiOwner.get();
            }
            // The Java DisplayX path uses this SurfaceView only as a parent
            // for SurfaceControl layers. Do not post a black ANativeWindow
            // buffer here: it adds a full-size BufferQueue layer beneath the
            // game and can consume a hardware plane or require GPU composition.
            if (config.performanceMode && api->hintManager && api->createHint && api->hintWork &&
                api->closeHint) {
                const int32_t tid = syscall(SYS_gettid);
                if (auto *manager = api->hintManager()) {
                    hint = api->createHint(manager, &tid, 1, int64_t(1'000'000'000. / (refresh * 100.)));
                    if (hint) {
                        std::lock_guard lock(queue->mutex);
                        queue->hint = hint;
                        queue->hintWork = api->hintWork;
                        queue->hintPrev = {};
                    }
                }
            }
            root = api->root(window, "X++ DisplayX");
            if (!root)
                throw std::runtime_error("Cannot attach X++ DisplayX surface");
            auto *transaction = api->transaction();
            api->visibility(transaction, root, ASURFACE_TRANSACTION_VISIBILITY_SHOW);
            api->apply(transaction);
            api->destroy(transaction);
        }
    }
    bool Draw(NativeFrame &frame, const NativeFrameLatch &latch) override {
        if (!root)
            return false;
        const bool trace = frame.diagnostics;
        mTraceActive = trace;
        if (latch)
            latch(frame);
        const int outerW = ANativeWindow_getWidth(window), outerH = ANativeWindow_getHeight(window);
        if (outerW <= 0 || outerH <= 0 || (outerW == 1 && outerH == 1)) {
            for (const auto &entry : frame.entries)
                if (entry.external)
                    entry.external->Abandon();
            return false;
        }
        std::erase_if(frame.entries,
                      [](const auto &entry) { return entry.external && !entry.external->TryClaim(); });
        bool published = false;
        struct FailedFrame {
            NativeFrame &frame;
            bool &published;
            ~FailedFrame() {
                if (!published)
                    for (const auto &entry : frame.entries)
                        if (entry.external)
                            entry.external->Abandon();
            }
        } failed{frame, published};
        NativeBackendGeometry adjusted;
        const bool stretchGeo = fullscreen || stretchMode == 1;
        const bool intScaleGeo = (stretchMode == 2);
        adjusted.Update(outerW, outerH, width, height, stretchGeo, zoom, frame.cursorX, frame.cursorY, pan, intScaleGeo);
        if (adjusted != geometry) {
            geometry = adjusted;
            ++layoutRevision;
        }
        auto *transaction = std::exchange(reusableTransaction, nullptr);
        if (!transaction) transaction = api->transaction();
        struct Guard {
            SurfaceAPI *api;
            ASurfaceTransaction *value;
            std::unordered_map<u64, Layer>& layers;
            ~Guard() {
                if (!value) return;
                // A failed upload discards uncommitted layer properties too.
                // Replay them on the next frame rather than trusting the cache.
                for (auto &[key, layer] : layers) {
                    layer.stateValid = false;
                    layer.attached = false;
                }
                api->destroy(value);
            }
        } guard{api, transaction, layers};
        auto submission = std::make_shared<Submission>();
        if (++sceneSerial == 0) {
            for (auto &[key, layer] : layers) layer.seen = 0;
            ++sceneSerial;
        }
        int order{};
        for (const auto &entry : frame.entries) {
            if (trace) {
                ++mLayers;
                if (entry.external) ++mExternal;
            }
            const u64 key = entry.window ? entry.window : entry.drawable->ID();
            const bool deferred = SetLayer(transaction, key, entry.drawable, entry.pixels, entry.revision, entry.x, entry.y,
                     entry.windowWidth ? entry.windowWidth : entry.drawable->GetWidth(),
                     entry.windowHeight ? entry.windowHeight : entry.drawable->GetHeight(), ++order, entry.opaque, false,
                     entry.external, entry.ticket);
            if (entry.external && !deferred)
                submission->external.push_back(entry.external);
        }
        constexpr u64 cursorKey = UINT64_MAX;
        if (frame.cursor && frame.cursorPixels &&
            (cursorImage != frame.cursor->ID() || cursorRevision != frame.cursor->Revision())) {
            cursorImage = frame.cursor->ID();
            cursorRevision = frame.cursor->Revision();
            cursorHasPixels = false;
            for (u32 y = 0; y < frame.cursor->GetHeight() && !cursorHasPixels; ++y)
                for (u32 x = 0; x < frame.cursor->GetWidth(); ++x)
                    if ((*frame.cursorPixels)[size_t(y) * frame.cursor->GetStride() + x * 4 + 3]) {
                        cursorHasPixels = true;
                        break;
                    }
        }
        if (cursorVisible && frame.cursor && frame.cursorPixels && cursorHasPixels) {
            SetLayer(transaction, cursorKey, frame.cursor, frame.cursorPixels, frame.cursor->Revision(),
                     frame.cursorX, frame.cursorY, frame.cursor->GetWidth(), frame.cursor->GetHeight(),
                     INT32_MAX, false, true);
        }
        bool erasedLayer = false;
        for (auto i = layers.begin(); i != layers.end();) {
            if (i->second.seen == sceneSerial) {
                ++i;
                continue;
            }
#ifdef __ANDROID__
            if (!erasedLayer && zeroFgSession.IsActive()) zeroFgSession.Flush();
#endif
            api->buffer(transaction, i->second.control, nullptr, -1);
            api->reparent(transaction, i->second.control, nullptr);
            api->release(i->second.control);
            i = layers.erase(i);
            erasedLayer = true;
        }
#ifdef __ANDROID__
        if (erasedLayer) {
            std::unordered_set<uint64_t> liveIds;
            liveIds.reserve(layers.size());
            for (const auto &[k, l] : layers) {
                if (l.drawable) liveIds.insert(l.drawable);
            }
            effectProcessor.EvictUnused(liveIds);
        }
#else
        (void)erasedLayer;
#endif
        const bool wrapperFifo = std::ranges::any_of(frame.entries, [](const auto& entry) {
            return entry.external && entry.external->presentMode == 2;
        });
        if (api->frameTimeline && frame.frameTimeline >= 0 && frame.frameTimeline != lastFrameTimeline) {
            api->frameTimeline(transaction, frame.frameTimeline);
            lastFrameTimeline = frame.frameTimeline;
        }
        if (api->presentTime && config.presentAtRefreshRate && !wrapperFifo &&
            (!api->frameTimeline || frame.frameTimeline < 0)) {
            const auto now = std::chrono::steady_clock::now();
            target = std::max(target, now);
            if (config.precisePresentation && target == now) {
                const int64_t period = int64_t(1'000'000'000. / (refresh * 100.));
                const auto ns =
                    std::chrono::duration_cast<std::chrono::nanoseconds>(now.time_since_epoch()).count();
                target = std::chrono::steady_clock::time_point(
                    std::chrono::nanoseconds(((ns + period - 1) / period) * period));
            }
            const auto ns =
                std::chrono::duration_cast<std::chrono::nanoseconds>(target.time_since_epoch()).count();
            api->presentTime(transaction, ns);
            target += std::chrono::nanoseconds(int64_t(1'000'000'000. / (refresh * 100.)));
        }
        if (trace) submission->submitTime = metrics::Clock::now();
        auto callback = std::make_unique<Callback>(Callback{queue, submission});
        api->complete(transaction, callback.get(), OnComplete);
        {
            std::lock_guard lock(queue->mutex);
            queue->pending.push_back(submission);
        }
        callback.release();
        const auto txStart = trace ? metrics::Clock::now() : metrics::Clock::time_point{};
        api->apply(transaction);
        if (trace) {
            const auto now = metrics::Clock::now();
            mTxApply.add(metrics::elapsedNs(txStart, now));
            mGap.record(now);
            ++mFrames;
            if (metricWindow.time_since_epoch().count() == 0) metricWindow = now;
            const double seconds = std::chrono::duration<double>(now - metricWindow).count();
            if (seconds >= 1.0) {
                const uint64_t compCount = queue->completeCount.exchange(0, std::memory_order_relaxed);
                const uint64_t compTotal = queue->completeTotalNs.exchange(0, std::memory_order_relaxed);
                const uint64_t compMax = queue->completeMaxNs.exchange(0, std::memory_order_relaxed);
                const double compAvgUs = compCount ? (double(compTotal) / 1000.0 / double(compCount)) : 0.0;
                const double compMaxUs = double(compMax) / 1000.0;
                int upscalerMode = 0;
#ifdef __ANDROID__
                upscalerMode = effectProcessor.GetUpscalerMode();
#endif
                diagnostics::Write(diagnostics::Severity::Info,
                    "X11DisplayXMetrics seconds={:.2f} frames={} fps={:.1f} layers={} external={} "
                    "effect_runs={} effect_us(avg/max)={:.1f}/{:.1f} upscaler={} "
                    "zerofg_frames={} zerofg_us(avg/max)={:.1f}/{:.1f} "
                    "geom_updates={} tx_apply_us(avg/max)={:.1f}/{:.1f} "
                    "complete_delay_us(avg/max)={:.1f}/{:.1f} frame_gap_max_ms={:.2f} p95_ms={}",
                    seconds, mFrames, double(mFrames) / seconds, mLayers, mExternal,
                    mEffectRuns, mEffect.avgUs(), mEffect.maxUs(), upscalerMode,
                    mZeroFgFrames, mZeroFg.avgUs(), mZeroFg.maxUs(),
                    mGeomUpdates, mTxApply.avgUs(), mTxApply.maxUs(),
                    compAvgUs, compMaxUs, mGap.maxMs(), mGap.percentileMs(0.95));
                metricWindow = now;
                mFrames = mLayers = mExternal = mEffectRuns = mZeroFgFrames = mGeomUpdates = 0;
                mEffect.reset(); mZeroFg.reset(); mTxApply.reset();
                mGap.resetWindow();
            }
        }
        reusableTransaction = transaction;
        guard.value = nullptr;
        published = true;
        return true;
    }
    bool ReadyToDraw() const override {
        std::lock_guard lock(queue->mutex);
        const size_t limit = config.performanceMode ? (config.trueDisplayX ? 16u : 3u) : 1u;
        return queue->pending.size() < limit;
    }
    size_t PollCompleted(size_t limit) override {
        std::lock_guard lock(queue->mutex);
        return PollLocked(limit);
    }
    size_t WaitCompleted(size_t limit) override {
        std::unique_lock lock(queue->mutex);
        if (!limit || queue->pending.empty())
            return 0;
        queue->cv.wait_for(lock, std::chrono::milliseconds(10),
                           [&] { return queue->pending.front()->completed; });
        return PollLocked(limit);
    }
    size_t Drain() override {
        size_t count{};
        for (;;) {
            {
                std::lock_guard lock(queue->mutex);
                if (queue->pending.empty())
                    return count;
            }
            count += WaitCompleted(1);
        }
    }
    void Options(bool fs, bool visible, int, float hz, float value) override {
        fullscreen = fs;
        cursorVisible = visible;
        refresh = std::isfinite(hz) ? std::clamp(hz, 24.f, 1000.f) : 60.f;
        if (hint && api->hintTarget)
            api->hintTarget(hint, int64_t(1'000'000'000. / (refresh * 100.)));
        if (zoom != value)
            pan.Reset();
        zoom = value;
    }
    void VisualOptions(const NativeVisualOptions &options) override {
        const int nextStretch = std::clamp(options.stretch, 0, 2);
        if (stretchMode != nextStretch) {
            stretchMode = nextStretch;
#ifdef __ANDROID__
            effectProcessor.SetSoftStretch(stretchMode == 1);
            ++effectRevision;
#endif
            ++layoutRevision;
        }
#ifdef __ANDROID__
        effectProcessor.SetUpscaler(options.filter, options.sharpness);
        ++effectRevision;
        ludashi::zerofg_host::DisplayXZeroFgConfig zcfg{};
        zcfg.enabled = root != nullptr && options.frameGen && options.frameGenEngine == 2;
        zcfg.multiplier = options.multiplier;
        zcfg.targetRate = options.targetRate;
        zcfg.flowScale = options.flowScale;
        zcfg.refreshRate = options.refresh > 0.f ? options.refresh : refresh;
        zeroFgSession.Configure(zcfg);
#endif
    }
#ifdef __ANDROID__
    void SetScreenEffects(const std::string &csv) override {
        effectProcessor.SetEffects(csv);
        ++effectRevision;
    }
    void SetTonemap(int curve, float brightness, float exposure, float contrast, float saturation, float gamma) override {
        effectProcessor.SetTonemap({curve, brightness, exposure, contrast, saturation, gamma});
        ++effectRevision;
    }
#endif
    NativeVisualState VisualState() const override {
#ifdef __ANDROID__
        return {root != nullptr, zeroFgSession.IsSupported(), zeroFgSession.IsActive(),
                zeroFgSession.GetGeneratedFrameCount()};
#else
        return {root != nullptr, false, false, 0};
#endif
    }
};
} // namespace
std::unique_ptr<NativeRenderer> CreateNativeDisplayXRenderer(u16 w, u16 h,
                                                             const NativeRendererConfig &config) {
    return std::make_unique<DisplayXNativeRenderer>(w, h, config);
}
} // namespace ludashi::x11
