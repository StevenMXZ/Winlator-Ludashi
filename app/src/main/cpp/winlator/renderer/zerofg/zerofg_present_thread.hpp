#pragma once

#include <vulkan/vulkan.h>
#include <condition_variable>
#include <cstdint>
#include <deque>
#include <functional>
#include <mutex>
#include <thread>

namespace ludashi::zerofg_host {

struct VkPresentOutput {
    uint32_t imageIndex = 0;
    VkSemaphore waitSemaphore = VK_NULL_HANDLE;
    uint64_t desiredNs = 0;
    uint32_t presentId = 0;
    bool isReal = true;
};

struct VkPresentJob {
    static constexpr uint32_t kMaxOutputs = 4;
    VkQueue queue = VK_NULL_HANDLE;
    VkSwapchainKHR swapchain = VK_NULL_HANDLE;
    VkFence fence = VK_NULL_HANDLE;
    uint64_t issueNs = 0;
    uint32_t count = 0;
    VkPresentOutput outputs[kMaxOutputs] = {};
};

struct VkPresentThreadConfig {
    VkDevice device = VK_NULL_HANDLE;
    PFN_vkWaitForFences waitForFences = nullptr;
    PFN_vkQueuePresentKHR queuePresent = nullptr;
    std::mutex* queueMutex = nullptr;
    bool displayTiming = false;
    uint64_t (*nowNs)() = nullptr;
    std::function<void(uint64_t issueNs, uint64_t doneNs)> onCompleted;
    std::function<void(const VkPresentJob& job, uint32_t index, VkResult result)> onPresented;
};

class VkPresentThread {
public:
    VkPresentThread() = default;
    VkPresentThread(const VkPresentThread&) = delete;
    VkPresentThread& operator=(const VkPresentThread&) = delete;
    ~VkPresentThread() { Stop(); }

    bool Start(const VkPresentThreadConfig& config);
    void Stop();
    bool IsRunning() const { return thread_.joinable(); }

    void Push(const VkPresentJob& job);
    void WaitPending(uint32_t maxPending);
    void Flush() { WaitPending(0); }

private:
    void Loop();
    uint64_t Now() const;

    VkPresentThreadConfig config_{};
    std::mutex mutex_;
    std::condition_variable workCv_;
    std::condition_variable doneCv_;
    std::deque<VkPresentJob> jobs_;
    uint32_t pending_ = 0;
    bool stop_ = false;
    std::thread thread_;
};

}  // namespace ludashi::zerofg_host
