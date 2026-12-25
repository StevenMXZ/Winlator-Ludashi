#pragma once

#include <android/hardware_buffer.h>
#include <android/rect.h>
#include <android/surface_control.h>

#include <atomic>
#include <condition_variable>
#include <cstdint>
#include <deque>
#include <functional>
#include <memory>
#include <mutex>
#include <thread>
#include <vector>

namespace ludashi::zerofg_host {

struct DisplayXPacedFrame {
    ASurfaceControl* control = nullptr;
    AHardwareBuffer* buffer = nullptr;
    int fenceFd = -1;
    ARect source{};
    ARect destination{};
    bool applyGeometry = false;
    uint64_t desiredPresentNs = 0;
    bool isReal = true;
    std::function<void()> onComplete;
};

struct DisplayXPacedBatch {
    uint64_t issueNs = 0;
    uint64_t periodNs = 0;
    std::function<void()> waitGpu;
    std::function<void(uint64_t issueNs, uint64_t doneNs)> onGpuCompleted;
    std::function<void(uint64_t latchNs, bool isReal, uint64_t desiredNs)> onScanout;
    std::function<void()> onGeneratedShown;
    std::vector<DisplayXPacedFrame> frames;
};

class DisplayXZeroFGPacer {
public:
    DisplayXZeroFGPacer();
    ~DisplayXZeroFGPacer();

    DisplayXZeroFGPacer(const DisplayXZeroFGPacer&) = delete;
    DisplayXZeroFGPacer& operator=(const DisplayXZeroFGPacer&) = delete;

    bool Start();
    void Stop();
    void Flush();
    bool IsRunning() const { return running_.load(std::memory_order_acquire); }

    // Takes ownership of fenceFds and acquires a reference to each frame's AHardwareBuffer.
    void Push(DisplayXPacedBatch&& batch);

private:
    struct Api;
    struct TxCallbackState {
        AHardwareBuffer* buffer = nullptr;
        uint64_t desiredNs = 0;
        bool isReal = true;
        int64_t (*getLatchTime)(ASurfaceTransactionStats*) = nullptr;
        std::function<void(uint64_t, bool, uint64_t)> onScanout;
        std::function<void()> onComplete;
    };

    static void OnTxComplete(void* context, ASurfaceTransactionStats* stats);
    static void ReleaseFrame(DisplayXPacedFrame& frame);
    void Loop();

    std::unique_ptr<Api> api_;
    std::mutex mutex_;
    std::condition_variable workCv_;
    std::condition_variable doneCv_;
    std::deque<DisplayXPacedBatch> queue_;
    uint32_t pendingBatches_ = 0;
    bool stop_ = false;
    bool flushing_ = false;
    std::atomic<bool> running_{false};
    std::thread thread_;
};

}  // namespace ludashi::zerofg_host
