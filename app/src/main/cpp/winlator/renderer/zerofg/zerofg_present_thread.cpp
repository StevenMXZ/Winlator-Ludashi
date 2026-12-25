#include "zerofg_present_thread.hpp"
#include "zerofg_engine.hpp"

namespace ludashi::zerofg_host {

namespace {
constexpr uint64_t kFenceTimeoutNs = 250ull * 1000 * 1000;
}  // namespace

bool VkPresentThread::Start(const VkPresentThreadConfig& config) {
    if (thread_.joinable()) return true;
    if (!config.device || !config.waitForFences || !config.queuePresent || !config.queueMutex) {
        return false;
    }
    config_ = config;
    {
        std::lock_guard<std::mutex> lock(mutex_);
        stop_ = false;
        pending_ = 0;
        jobs_.clear();
    }
    thread_ = std::thread(&VkPresentThread::Loop, this);
    return true;
}

void VkPresentThread::Stop() {
    if (!thread_.joinable()) return;
    {
        std::lock_guard<std::mutex> lock(mutex_);
        stop_ = true;
    }
    workCv_.notify_all();
    thread_.join();
}

void VkPresentThread::Push(const VkPresentJob& job) {
    {
        std::lock_guard<std::mutex> lock(mutex_);
        jobs_.push_back(job);
        ++pending_;
    }
    workCv_.notify_one();
}

void VkPresentThread::WaitPending(uint32_t maxPending) {
    if (!thread_.joinable()) return;
    std::unique_lock<std::mutex> lock(mutex_);
    doneCv_.wait(lock, [this, maxPending] { return pending_ <= maxPending; });
}

uint64_t VkPresentThread::Now() const {
    return config_.nowNs ? config_.nowNs() : ZeroFgEngine::MonotonicNowNs();
}

void VkPresentThread::Loop() {
    for (;;) {
        VkPresentJob job{};
        {
            std::unique_lock<std::mutex> lock(mutex_);
            workCv_.wait(lock, [this] { return stop_ || !jobs_.empty(); });
            if (jobs_.empty()) return;
            job = jobs_.front();
            jobs_.pop_front();
        }

        if (job.fence != VK_NULL_HANDLE) {
            config_.waitForFences(config_.device, 1, &job.fence, VK_TRUE, kFenceTimeoutNs);
            if (config_.onCompleted) {
                config_.onCompleted(job.issueNs, Now());
            }
        }

        for (uint32_t i = 0; i < job.count && i < VkPresentJob::kMaxOutputs; ++i) {
            const VkPresentOutput& o = job.outputs[i];
            VkPresentTimeGOOGLE time{};
            time.presentID = o.presentId;
            time.desiredPresentTime = o.desiredNs;

            VkPresentTimesInfoGOOGLE times{};
            times.sType = VK_STRUCTURE_TYPE_PRESENT_TIMES_INFO_GOOGLE;
            times.swapchainCount = 1;
            times.pTimes = &time;

            VkPresentInfoKHR present{};
            present.sType = VK_STRUCTURE_TYPE_PRESENT_INFO_KHR;
            present.pNext = config_.displayTiming ? &times : nullptr;
            present.waitSemaphoreCount = o.waitSemaphore != VK_NULL_HANDLE ? 1u : 0u;
            present.pWaitSemaphores = o.waitSemaphore != VK_NULL_HANDLE ? &o.waitSemaphore : nullptr;
            present.swapchainCount = 1;
            present.pSwapchains = &job.swapchain;
            present.pImageIndices = &o.imageIndex;

            VkResult result = VK_SUCCESS;
            {
                std::lock_guard<std::mutex> qlock(*config_.queueMutex);
                result = config_.queuePresent(job.queue, &present);
            }
            if (config_.onPresented) {
                config_.onPresented(job, i, result);
            }
        }

        {
            std::lock_guard<std::mutex> lock(mutex_);
            if (pending_ > 0) --pending_;
        }
        doneCv_.notify_all();
    }
}

}  // namespace ludashi::zerofg_host
