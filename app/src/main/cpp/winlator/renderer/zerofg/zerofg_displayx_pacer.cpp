#include "zerofg_displayx_pacer.hpp"
#include "zerofg_engine.hpp"

#include <dlfcn.h>
#include <unistd.h>
#include <algorithm>
#include <chrono>

namespace ludashi::zerofg_host {

struct DisplayXZeroFGPacer::Api {
    void* lib = nullptr;
    ASurfaceTransaction* (*txCreate)() = nullptr;
    void (*txDelete)(ASurfaceTransaction*) = nullptr;
    void (*txApply)(ASurfaceTransaction*) = nullptr;
    void (*txSetBuffer)(ASurfaceTransaction*, ASurfaceControl*, AHardwareBuffer*, int) = nullptr;
    void (*txSetGeometry)(ASurfaceTransaction*, ASurfaceControl*, const ARect&, const ARect&, int32_t) = nullptr;
    void (*txSetOnComplete)(ASurfaceTransaction*, void*, void (*)(void*, ASurfaceTransactionStats*)) = nullptr;
    void (*txSetDesiredPresentTime)(ASurfaceTransaction*, int64_t) = nullptr;
    int64_t (*statsGetLatchTime)(ASurfaceTransactionStats*) = nullptr;

    Api() {
        lib = dlopen("libandroid.so", RTLD_NOW | RTLD_LOCAL);
        if (!lib) return;
        txCreate = reinterpret_cast<decltype(txCreate)>(dlsym(lib, "ASurfaceTransaction_create"));
        txDelete = reinterpret_cast<decltype(txDelete)>(dlsym(lib, "ASurfaceTransaction_delete"));
        txApply = reinterpret_cast<decltype(txApply)>(dlsym(lib, "ASurfaceTransaction_apply"));
        txSetBuffer = reinterpret_cast<decltype(txSetBuffer)>(dlsym(lib, "ASurfaceTransaction_setBuffer"));
        txSetGeometry = reinterpret_cast<decltype(txSetGeometry)>(dlsym(lib, "ASurfaceTransaction_setGeometry"));
        txSetOnComplete = reinterpret_cast<decltype(txSetOnComplete)>(dlsym(lib, "ASurfaceTransaction_setOnComplete"));
        txSetDesiredPresentTime = reinterpret_cast<decltype(txSetDesiredPresentTime)>(
            dlsym(lib, "ASurfaceTransaction_setDesiredPresentTime"));
        statsGetLatchTime = reinterpret_cast<decltype(statsGetLatchTime)>(
            dlsym(lib, "ASurfaceTransactionStats_getLatchTime"));
    }

    ~Api() {
        if (lib) dlclose(lib);
    }

    bool valid() const {
        return txCreate && txDelete && txApply && txSetBuffer && txSetOnComplete;
    }
};

DisplayXZeroFGPacer::DisplayXZeroFGPacer() = default;

DisplayXZeroFGPacer::~DisplayXZeroFGPacer() {
    Stop();
}

void DisplayXZeroFGPacer::ReleaseFrame(DisplayXPacedFrame& frame) {
    if (frame.fenceFd >= 0) {
        close(frame.fenceFd);
        frame.fenceFd = -1;
    }
    if (frame.buffer) {
        AHardwareBuffer_release(frame.buffer);
        frame.buffer = nullptr;
    }
    if (frame.onComplete) {
        auto cb = std::move(frame.onComplete);
        cb();
    }
}

void DisplayXZeroFGPacer::OnTxComplete(void* context, ASurfaceTransactionStats* stats) {
    std::unique_ptr<TxCallbackState> state(static_cast<TxCallbackState*>(context));
    if (stats && state->getLatchTime && state->onScanout) {
        const int64_t latch = state->getLatchTime(stats);
        if (latch > 0) {
            state->onScanout(static_cast<uint64_t>(latch), state->isReal, state->desiredNs);
        }
    }
    if (state->buffer) {
        AHardwareBuffer_release(state->buffer);
        state->buffer = nullptr;
    }
    if (state->onComplete) {
        state->onComplete();
    }
}

bool DisplayXZeroFGPacer::Start() {
    if (thread_.joinable()) return true;
    if (!api_) api_ = std::make_unique<Api>();
    if (!api_->valid()) return false;
    {
        std::lock_guard<std::mutex> lock(mutex_);
        stop_ = false;
        flushing_ = false;
        pendingBatches_ = 0;
        queue_.clear();
    }
    running_.store(true, std::memory_order_release);
    thread_ = std::thread(&DisplayXZeroFGPacer::Loop, this);
    return true;
}

void DisplayXZeroFGPacer::Stop() {
    if (!thread_.joinable()) return;
    {
        std::lock_guard<std::mutex> lock(mutex_);
        stop_ = true;
        flushing_ = true;
    }
    workCv_.notify_all();
    thread_.join();
    running_.store(false, std::memory_order_release);
}

void DisplayXZeroFGPacer::Flush() {
    if (!thread_.joinable()) return;
    std::unique_lock<std::mutex> lock(mutex_);
    flushing_ = true;
    workCv_.notify_all();
    doneCv_.wait(lock, [this] { return pendingBatches_ == 0; });
    flushing_ = false;
}

void DisplayXZeroFGPacer::Push(DisplayXPacedBatch&& batch) {
    for (auto& f : batch.frames) {
        if (f.buffer) AHardwareBuffer_acquire(f.buffer);
    }
    if (!thread_.joinable() && !Start()) {
        for (auto& f : batch.frames) ReleaseFrame(f);
        return;
    }
    {
        std::lock_guard<std::mutex> lock(mutex_);
        // Never allow unbounded queue growth: if >= 2 batches are already backed up,
        // drop intermediate generated frames from queued batches so latency stays low.
        if (queue_.size() >= 2) {
            for (auto& queued : queue_) {
                for (auto& f : queued.frames) {
                    if (!f.isReal) ReleaseFrame(f);
                }
            }
        }
        queue_.push_back(std::move(batch));
        ++pendingBatches_;
    }
    workCv_.notify_one();
}

void DisplayXZeroFGPacer::Loop() {
    for (;;) {
        DisplayXPacedBatch batch;
        {
            std::unique_lock<std::mutex> lock(mutex_);
            workCv_.wait(lock, [this] { return stop_ || !queue_.empty(); });
            if (queue_.empty()) return;
            batch = std::move(queue_.front());
            queue_.pop_front();
        }

        if (batch.waitGpu) {
            batch.waitGpu();
            if (batch.onGpuCompleted) {
                batch.onGpuCompleted(batch.issueNs, ZeroFgEngine::MonotonicNowNs());
            }
        }

        const uint64_t leadNs = std::clamp<uint64_t>(
            batch.periodNs > 0 ? batch.periodNs : 8333333ull,
            4000000ull, 12000000ull);

        for (auto& frame : batch.frames) {
            if (!frame.control || !frame.buffer) {
                ReleaseFrame(frame);
                continue;
            }

            // Check if multiple newer batches arrived or we are shutting down/flushing:
            // drop generated frames only when falling behind so latency stays bounded.
            bool skipGenerated = false;
            if (!frame.isReal) {
                std::unique_lock<std::mutex> lock(mutex_);
                if (stop_ || flushing_ || queue_.size() >= 2) {
                    skipGenerated = true;
                } else if (frame.desiredPresentNs > leadNs) {
                    const uint64_t wakeNs = frame.desiredPresentNs - leadNs;
                    const uint64_t nowNs = ZeroFgEngine::MonotonicNowNs();
                    if (wakeNs > nowNs) {
                        const uint64_t waitNs = std::min<uint64_t>(wakeNs - nowNs, 40000000ull);
                        workCv_.wait_for(lock, std::chrono::nanoseconds(waitNs), [this] {
                            return stop_ || flushing_ || queue_.size() >= 2;
                        });
                        if (stop_ || flushing_ || queue_.size() >= 2) {
                            skipGenerated = true;
                        }
                    }
                }
            } else {
                // Real frame: wait briefly until its paced slot if we're not flushing/stopping
                // and no newer batch is already waiting behind it.
                std::unique_lock<std::mutex> lock(mutex_);
                if (!stop_ && !flushing_ && queue_.empty() && frame.desiredPresentNs > leadNs) {
                    const uint64_t wakeNs = frame.desiredPresentNs - leadNs;
                    const uint64_t nowNs = ZeroFgEngine::MonotonicNowNs();
                    if (wakeNs > nowNs) {
                        const uint64_t waitNs = std::min<uint64_t>(wakeNs - nowNs, 40000000ull);
                        workCv_.wait_for(lock, std::chrono::nanoseconds(waitNs), [this] {
                            return stop_ || flushing_ || !queue_.empty();
                        });
                    }
                }
            }

            if (skipGenerated) {
                ReleaseFrame(frame);
                continue;
            }

            ASurfaceTransaction* tx = api_->txCreate();
            if (!tx) {
                ReleaseFrame(frame);
                continue;
            }

            auto* cbState = new TxCallbackState();
            cbState->buffer = frame.buffer;
            frame.buffer = nullptr;  // ownership transferred to OnTxComplete
            cbState->desiredNs = frame.desiredPresentNs;
            cbState->isReal = frame.isReal;
            cbState->getLatchTime = api_->statsGetLatchTime;
            cbState->onScanout = batch.onScanout;
            cbState->onComplete = std::move(frame.onComplete);

            int fenceToPass = frame.fenceFd;
            frame.fenceFd = -1;
            api_->txSetBuffer(tx, frame.control, cbState->buffer, fenceToPass);
            if (frame.applyGeometry && api_->txSetGeometry) {
                api_->txSetGeometry(tx, frame.control, frame.source, frame.destination, 0);
            }
            if (frame.desiredPresentNs > 0 && api_->txSetDesiredPresentTime) {
                api_->txSetDesiredPresentTime(tx, static_cast<int64_t>(frame.desiredPresentNs));
            }
            api_->txSetOnComplete(tx, cbState, &DisplayXZeroFGPacer::OnTxComplete);
            api_->txApply(tx);
            api_->txDelete(tx);

            if (!frame.isReal && batch.onGeneratedShown) {
                batch.onGeneratedShown();
            }
        }

        {
            std::lock_guard<std::mutex> lock(mutex_);
            if (pendingBatches_ > 0) --pendingBatches_;
        }
        doneCv_.notify_all();
    }
}

}  // namespace ludashi::zerofg_host
