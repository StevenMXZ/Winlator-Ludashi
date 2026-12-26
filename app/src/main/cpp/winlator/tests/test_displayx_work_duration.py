#!/usr/bin/env python3
"""Run the production present loop with deterministic SurfaceControl/ADPF hooks."""
import pathlib
import subprocess
import tempfile
root = pathlib.Path(__file__).resolve().parents[1]
source = (root / 'renderer/displayx.cpp').read_text()
loop = source[source.index('void DisplayX::windowThreadLoop()'):source.index('void DisplayX::onCompleteCallback(')]
harness = r'''
#include <algorithm>
#include <array>
#include <atomic>
#include <functional>
#include <queue>
#include <cstring>
#include <cassert>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <deque>
#include <memory>
#include <mutex>
#include <vector>
#include <unistd.h>
#include <sys/socket.h>
#include "renderer_metrics.hpp"
#define LOG_TAG "DisplayXTest"
#define ANDROID_LOG_INFO 4
static inline int __android_log_print(int, const char*, const char*, ...) { return 0; }
struct ASurfaceTransaction {};
struct ASurfaceTransactionStats {};
struct ARect { int32_t left, top, right, bottom; };
using AHardwareBuffer = void;
struct AHardwareBuffer_Desc { uint32_t width{}, height{}, layers{}, format{}; uint64_t usage{}; uint32_t stride{}, rfu0{}; uint64_t rfu1{}; };
struct AHdrMetadata_smpte2086 { float data[10]; };
struct AHdrMetadata_cta861_3 { float data[2]; };
static inline void AHardwareBuffer_describe(void *, AHardwareBuffer_Desc *d) { if (d) *d = {}; }
constexpr int ADATASPACE_UNKNOWN=0;
int colorSpaceToADataSpace(uint32_t&) { return 0; }
struct APerformanceHintManager {};
struct APerformanceHintSession {};
struct Composer { void *buffer{}; void *dstBuffer{}; int width{}, height{}; };
struct Drawable { Composer *composerTexture{}; void *ahb{}; bool isDisplayX{}; int width{32}, height{32}; };
struct ControlPtr { void* p{}; void* get() const { return p; } explicit operator bool() const { return p != nullptr; } ControlPtr& operator=(std::nullptr_t) { p = nullptr; return *this; } ControlPtr& operator=(void* v) { p = v; return *this; } };
struct Window { ControlPtr control{}; Window *parent{}; bool enabled{}, backPressureEnabled{};
int x{}, y{}, width{32}, height{32}, displayXSrcW{}, displayXSrcH{};
uint32_t displayXColorSpace{UINT32_MAX}; std::array<float,12> displayXHdr{}; bool displayXHasHdr{}; };
struct Peer { std::mutex outputLock; bool connected{}; int fd{-1}; };
struct Request { Window *window{}; Drawable *drawable{}; std::shared_ptr<Peer> peer{}; int sync_fence{-1}, clientFd{-1}, presentMode{};
uint64_t swapchainId{}, presentId{}; uint32_t imageIndex{};
uint32_t colorSpace{UINT32_MAX}; std::array<float,12> hdr{}; bool hasHdr{}; };
struct WindowManagerStub { Window* getRootWindow() { return nullptr; } };
struct ViewTransformStub { int viewWidth{}, viewHeight{}; };
namespace displayx_wire { static inline bool sendSingleCompletion(int, uint64_t, uint64_t, uint32_t) { return true; } }
namespace ludashi::zerofg_host {
    struct DisplayXZeroFgSubmitParams {
        void* control{}; void* srcBuffer{}; int srcWidth{}, srcHeight{}; uint32_t srcAhbFormat{};
        int acquireFenceFd{-1}; ARect sourceRect{}, destinationRect{}; bool applyGeometry{};
        int upscalerMode{}; float upscalerSharpness{}; int upscaleOutWidth{}, upscaleOutHeight{};
        std::function<void()> onRealFrameComplete;
    };
    struct DisplayXZeroFgSession {
        bool IsActive() const { return false; }
        bool SubmitFrame(DisplayXZeroFgSubmitParams&&) { return false; }
    };
}
struct Queue {
    bool empty() { return true; }
    bool hasFifo() { return false; }
    std::deque<std::unique_ptr<Request>> getLast() { return {}; }
    std::deque<std::unique_ptr<Request>> buildWindowTree() { return {}; }
};
static std::function<void(bool)> onWait;
struct Lock {
    std::mutex mutex;
    void notify() {}
    auto lock() { return std::unique_lock<std::mutex>(mutex); }
    template<class L, class P> void wait(L &, P p) { if (onWait) onWait(p()); assert(p()); }
};
struct JNIEnv {};
constexpr int JNI_VERSION_1_6 = 0;
constexpr int JNI_OK = 0;
struct JavaVMStub { int GetEnv(void **, int) { return -1; } };
struct Cache { JavaVMStub *vm{}; void detachEnv(void *) {} };
struct Server { float refreshRate{60}; };
struct ComposerAPI {
    bool isSuitableForColorSwap(Drawable *) { return false; }
    int getUpscalerMode() { return 0; }
    float getUpscalerSharpness() { return 0.f; }
    std::pair<Composer*, int> apply(Drawable*, int fd, int, int, bool) { return {nullptr, fd}; }
};
struct DisplayX {
    using PresentRequest = Request;
    struct OnCompleteContext { DisplayX *self{}; std::vector<std::unique_ptr<Request>> requests; int64_t submitTimeNs{0}; };
    enum class State { NONE, PAUSE, RESUME, CREATE_SURFACE, CHANGE_SURFACE, DESTROY_SURFACE };
    State state{State::NONE};
    Lock windowLock;
    std::queue<std::function<void()>> windowQueue;
    ASurfaceTransaction transaction, *windowTransaction{&transaction};
    void createRootWindowControl() {} void resizeRootWindow() {} void destroyRootWindowControl() {} void restoreControlState() {}
    Queue presentRequests;
    WindowManagerStub *windowManager{};
    ViewTransformStub viewTransformation{};
    ludashi::zerofg_host::DisplayXZeroFgSession *zeroFgSession{};
    int surfaceWidth{}, surfaceHeight{}, stretchMode{};
    bool fullscreen{};
    bool stopped{}, requestUpdate{true}, presentRR{true}, hasSurface{true}, surfaceChanged{true}, paused{};
    bool perfMode{true}; int eventsPending{}, vsyncId{-1};
    std::atomic<bool> diagnosticsEnabled{false};
    std::atomic<uint64_t> metricCompleteTotalNs{0}, metricCompleteCount{0}, metricCompleteMaxNs{0};
    void *env{};
    Cache cacheValue, *cache{&cacheValue};
    Server server, *xServer{&server};
    ComposerAPI composer, *effectComposer{&composer};
    APerformanceHintManager *performanceHintManager{};
    APerformanceHintSession *performanceHintSession{};
    bool isPerformanceHintAPIAvailable() { return true; }
    std::mutex hintMutex, completeMutex; int pendingCompletions{}; int64_t hintPrevReport{}, hintTarget{};
    int64_t getCurrentTimeNanos() { static int64_t now = 1000000000; return now += 250000; }
    static void onEmptyCompleteCallback(void *, ASurfaceTransactionStats *);
    static void onCompleteCallback(void *, void *) {}
    void windowThreadLoop();
};
constexpr int VK_PRESENT_MODE_FIFO_KHR = 2;
static DisplayX *active;
static int frames{}, created{}, closed{}, deleted{}, reports{}, updated{};
static int64_t target{};
static APerformanceHintManager manager;
static APerformanceHintSession session;
auto pfnASurfaceTransactionCreate = +[] { return new ASurfaceTransaction; };
auto pfnASurfaceTransactionDelete = +[](ASurfaceTransaction *t) { ++deleted; delete t; };
auto pfnASurfaceTransactionSetFrameTimeline = +[](ASurfaceTransaction *, int) {};
auto pfnASurfaceTransactionSetBufferDataSpace = +[](ASurfaceTransaction *, void *, int) {};
auto pfnASurfaceTransactionSetHdrMetadataSmpte2086 = +[](ASurfaceTransaction *, void *, AHdrMetadata_smpte2086*) {};
auto pfnASurfaceTransactionSetHdrMetadataCta8613 = +[](ASurfaceTransaction *, void *, AHdrMetadata_cta861_3*) {};
auto pfnASurfaceTransactionSetGeometry = +[](ASurfaceTransaction *, void *, ARect, ARect, int32_t) {};
auto pfnASurfaceTransactionSetBuffer = +[](ASurfaceTransaction *, void *, void *, int) {};
auto pfnASurfaceTransactionSetEnableBackPressure = +[](ASurfaceTransaction *, void *, bool) {};
auto pfnASurfaceTransactionSetOnComplete = +[](ASurfaceTransaction *, void *, void (*)(void *, void *)) {};
auto pfnAPerformanceHintGetManager = +[] { return &manager; };
auto pfnAPerformanceHintCreateSession = +[](APerformanceHintManager *, const int32_t *ids, size_t n, int64_t t) {
    assert(ids && n == 1 && t == 166666); target = t; ++created; return &session;
};
auto pfnAPerformanceHintUpdateTargetWorkDuration = +[](APerformanceHintSession *, int64_t t) {
    assert(t == 83333); target = t; ++updated; return 0;
};
auto pfnAPerformanceHintCloseSession = +[](APerformanceHintSession *) { ++closed; };
auto pfnAPerformanceHintReportActualWorkDuration = +[](APerformanceHintSession *, int64_t work) {
    assert(work == 250000 && work < target); ++reports; return 0;
};
auto pfnASurfaceTransactionApply = +[](ASurfaceTransaction *) {
    ++frames; active->requestUpdate = true; active->windowQueue.push([] {});
    if (frames == 1) active->perfMode = true; // Enable in-game after starting disabled.
    if (frames == 2) active->server.refreshRate = 120;
    if (frames == 3) active->perfMode = false;
    if (frames == 4) active->stopped = true;
};
'''
main = r'''
int main() {
    DisplayX renderer; active = &renderer; renderer.perfMode = false;
    renderer.windowQueue.push([] {});
    renderer.paused = true;
    bool resumed = false;
    onWait = [&](bool ready) {
        if (!resumed) { assert(!ready); renderer.state = DisplayX::State::RESUME; resumed = true; }
        else assert(ready);
    };
    renderer.windowThreadLoop();
    assert(resumed);
    assert(frames == 4 && created == 1 && closed == 1 && reports == 0 && updated == 1 && deleted == 0);
    puts("PASS: DisplayX ADPF refresh target, live toggle and transaction cleanup");
}
'''
with tempfile.TemporaryDirectory(prefix='displayx-adpf-') as d:
    path = pathlib.Path(d)
    (path / 'test.cpp').write_text(harness + loop + main)
    subprocess.run(['g++', '-std=c++17', '-Wall', '-Wextra', '-I' + str(root / 'renderer'), str(path / 'test.cpp'), '-pthread', '-o', str(path / 'test')], check=True)
    subprocess.run([str(path / 'test')], check=True)
