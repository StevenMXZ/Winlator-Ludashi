#pragma once

#include <vulkan/vulkan.h>
#include <cstdint>
#include <memory>
#include <mutex>

#include "zerofg/inline_pacer.h"
#include "zerofg/zerofg.h"

namespace ludashi::zerofg_host {

struct ZeroFgPlan {
    static constexpr uint32_t kMaxOutputs = zerofg::InlinePacer::kMaxOutputs;
    uint32_t generatedCount = 0;
    uint32_t totalOutputs = 0;
    zerofg::InlinePacer::Output outputs[kMaxOutputs] = {};
    uint64_t periodNs = 0;
    bool resetGap = false;
};

class ZeroFgEngine {
public:
    static constexpr uint32_t kDefaultFrameContexts = 6;

    ZeroFgEngine(PFN_vkGetInstanceProcAddr gipa,
                 VkInstance instance,
                 VkPhysicalDevice physicalDevice,
                 VkDevice device,
                 const zerofg::Capabilities& capabilities,
                 uint32_t frameContextCount = kDefaultFrameContexts);
    ~ZeroFgEngine();

    ZeroFgEngine(const ZeroFgEngine&) = delete;
    ZeroFgEngine& operator=(const ZeroFgEngine&) = delete;

    void Configure(int multiplier, int targetRate, int flowScalePercent, float refreshRate);
    bool EnsureReady(uint32_t width, uint32_t height, VkFormat inputFormat, VkFormat outputFormat);
    void ResetPacing();
    void Shutdown();

    ZeroFgPlan PlanPair(uint64_t nowNs, uint64_t driverPeriodNs, uint32_t freeImages,
                        uint64_t sourceFrames = 0);

    zerofg::Status Interpolate(VkCommandBuffer cmd,
                               uint32_t frameContextIndex,
                               const zerofg::Image& previous,
                               const zerofg::Image& current,
                               float phase,
                               const zerofg::Image& output);

    void ObserveCompleted(uint64_t issueNs, uint64_t doneNs);
    void ObserveScanout(uint64_t actualNs, bool isReal, uint64_t desiredNs);

    uint32_t FrameContextCount() const { return frameContextCount_; }
    bool IsReady() const { return ready_ && interpolator_ != nullptr; }
    bool IsFailed() const { return permanentlyFailed_; }
    const char* ActiveBackendName() const { return activeBackendName_; }
    uint32_t NextContextIndex() {
        const uint32_t idx = nextContext_ % frameContextCount_;
        nextContext_ = (idx + 1u) % frameContextCount_;
        return idx;
    }

    static uint64_t MonotonicNowNs();

private:
    bool BuildInterpolator(zerofg::Mode mode, uint32_t zeroOptions,
                           uint32_t width, uint32_t height,
                           VkFormat inputFormat, VkFormat outputFormat);
    void TrackSourceRateLocked(uint64_t nowNs, uint64_t sourceFrames);
    uint32_t HeadroomLimitLocked(double targetHz) const;

    PFN_vkGetInstanceProcAddr gipa_ = nullptr;
    VkInstance instance_ = VK_NULL_HANDLE;
    VkPhysicalDevice physicalDevice_ = VK_NULL_HANDLE;
    VkDevice device_ = VK_NULL_HANDLE;
    zerofg::Capabilities capabilities_{};
    uint32_t frameContextCount_ = kDefaultFrameContexts;

    std::unique_ptr<zerofg::Interpolator> interpolator_;
    const char* activeBackendName_ = "none";
    bool ready_ = false;
    bool permanentlyFailed_ = false;

    uint32_t width_ = 0;
    uint32_t height_ = 0;
    VkFormat inputFormat_ = VK_FORMAT_UNDEFINED;
    VkFormat outputFormat_ = VK_FORMAT_UNDEFINED;
    zerofg::Mode activeMode_ = zerofg::Mode::kReallyZero;
    uint32_t activeZeroOptions_ = 0u;

    zerofg::Mode desiredMode_ = zerofg::Mode::kReallyZero;
    uint32_t desiredZeroOptions_ = 0u;
    uint32_t multiplier_ = 2;
    int targetRate_ = -1;
    float refreshRate_ = 60.0f;
    uint32_t nextContext_ = 0;

    mutable std::mutex pacingMutex_;
    zerofg::RefreshMeter refreshMeter_;
    uint64_t lastPairIssueNs_ = 0;
    uint64_t lastSourceSampleNs_ = 0;
    uint64_t lastSourceFrames_ = 0;
    bool haveSourceSample_ = false;
    double sourceFrameAccum_ = 0.0;
    double sourceTimeAccum_ = 0.0;
    double sourceIntervalS_ = 0.0;
    double loopIntervalS_ = 0.0;
    uint32_t sourceSamples_ = 0;
    uint32_t loopSamples_ = 0;
    uint64_t lastScheduledNs_ = 0;
    double outputCredit_ = 0.0;
    uint32_t warmPairs_ = 0;
};

}  // namespace ludashi::zerofg_host
