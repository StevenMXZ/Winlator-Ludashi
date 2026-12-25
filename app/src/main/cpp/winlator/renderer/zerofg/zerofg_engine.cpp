#include "zerofg_engine.hpp"

#include <android/log.h>
#include <algorithm>
#include <cmath>
#include <time.h>

#define ZFG_LOGI(...) __android_log_print(ANDROID_LOG_INFO, "Winlator_ZeroFG", __VA_ARGS__)
#define ZFG_LOGE(...) __android_log_print(ANDROID_LOG_ERROR, "Winlator_ZeroFG", __VA_ARGS__)

namespace ludashi::zerofg_host {

namespace {
constexpr uint64_t kSceneGapResetNs = 120ull * 1000 * 1000;
constexpr double kMinSourceFps = 14.0;
}  // namespace

uint64_t ZeroFgEngine::MonotonicNowNs() {
    struct timespec ts{};
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return static_cast<uint64_t>(ts.tv_sec) * 1000000000ull + static_cast<uint64_t>(ts.tv_nsec);
}

ZeroFgEngine::ZeroFgEngine(PFN_vkGetInstanceProcAddr gipa,
                           VkInstance instance,
                           VkPhysicalDevice physicalDevice,
                           VkDevice device,
                           const zerofg::Capabilities& capabilities,
                           uint32_t frameContextCount)
    : gipa_(gipa),
      instance_(instance),
      physicalDevice_(physicalDevice),
      device_(device),
      capabilities_(capabilities),
      frameContextCount_(std::clamp(frameContextCount, 2u, 8u)) {}

ZeroFgEngine::~ZeroFgEngine() {
    Shutdown();
}

void ZeroFgEngine::Configure(int multiplier, int targetRate, int flowScalePercent, float refreshRate) {
    multiplier_ = static_cast<uint32_t>(std::clamp(multiplier, 2, 4));
    targetRate_ = targetRate;
    if (std::isfinite(refreshRate) && refreshRate >= 24.0f && refreshRate <= 1000.0f) {
        refreshRate_ = refreshRate;
    }

    // Map existing quality presets to ZeroFG's native speed/quality tiers:
    //   <= 50 (Ultra Performance / Performance): ReallyZero (DenseFlow, lowest GPU cost)
    //   51..85 (Balanced = 70): Zero Light (layered quality, ~40% faster than full Zero)
    //   > 85 (Quality = 100): Full Zero layered (with quarter-base optimization for x4)
    if (flowScalePercent <= 50) {
        desiredMode_ = zerofg::Mode::kReallyZero;
        desiredZeroOptions_ = 0u;
    } else if (flowScalePercent <= 85) {
        desiredMode_ = zerofg::Mode::kZero;
        desiredZeroOptions_ = zerofg::kZeroLight | zerofg::kZeroQuarterBase;
    } else {
        desiredMode_ = zerofg::Mode::kZero;
        desiredZeroOptions_ = zerofg::kZeroQuarterBase;
    }
}

bool ZeroFgEngine::BuildInterpolator(zerofg::Mode mode, uint32_t zeroOptions,
                                     uint32_t width, uint32_t height,
                                     VkFormat inputFormat, VkFormat outputFormat) {
    const zerofg::Backend candidates[] = {zerofg::Backend::kAuto, zerofg::Backend::kCompat};
    const char* names[] = {"Modern", "Compat"};

    for (size_t i = 0; i < 2; ++i) {
        zerofg::CreateInfo info{};
        info.vulkan.instance = instance_;
        info.vulkan.physical_device = physicalDevice_;
        info.vulkan.device = device_;
        info.vulkan.get_instance_proc_addr = gipa_;
        info.mode = mode;
        info.backend = candidates[i];
        info.capabilities = capabilities_;
        info.frame_context_count = frameContextCount_;
        info.zero_options = (mode == zerofg::Mode::kZero) ? zeroOptions : 0u;

        zerofg::Status status = zerofg::Status::kSuccess;
        auto inst = zerofg::Interpolator::Create(info, &status);
        if (!inst) {
            ZFG_LOGE("Interpolator::Create failed backend=%s status=%d", names[i], int(status));
            continue;
        }
        status = inst->Resize(width, height, inputFormat, outputFormat);
        if (status != zerofg::Status::kSuccess) {
            ZFG_LOGE("Interpolator::Resize(%ux%u in=%d out=%d) failed backend=%s status=%d",
                     width, height, int(inputFormat), int(outputFormat), names[i], int(status));
            continue;
        }

        interpolator_ = std::move(inst);
        activeBackendName_ = names[i];
        activeMode_ = mode;
        activeZeroOptions_ = info.zero_options;
        width_ = width;
        height_ = height;
        inputFormat_ = inputFormat;
        outputFormat_ = outputFormat;
        ready_ = true;
        permanentlyFailed_ = false;
        ZFG_LOGI("ZeroFG ready %ux%u mode=%s opts=0x%x backend=%s in=%d out=%d ctx=%u",
                 width, height,
                 mode == zerofg::Mode::kReallyZero ? "ReallyZero" : "Zero",
                 info.zero_options, activeBackendName_,
                 int(inputFormat), int(outputFormat), frameContextCount_);
        return true;
    }

    interpolator_.reset();
    activeBackendName_ = "none";
    ready_ = false;
    permanentlyFailed_ = true;
    return false;
}

bool ZeroFgEngine::EnsureReady(uint32_t width, uint32_t height,
                               VkFormat inputFormat, VkFormat outputFormat) {
    if (width < 64 || height < 64 || width > 16384 || height > 16384) return false;
    if (permanentlyFailed_ && width == width_ && height == height_ &&
        inputFormat == inputFormat_ && outputFormat == outputFormat_ &&
        desiredMode_ == activeMode_ && desiredZeroOptions_ == activeZeroOptions_) {
        return false;
    }

    const uint32_t wantedOpts = (desiredMode_ == zerofg::Mode::kZero) ? desiredZeroOptions_ : 0u;
    const bool modeChanged = !interpolator_ || desiredMode_ != activeMode_ || wantedOpts != activeZeroOptions_;
    const bool sizeChanged = width != width_ || height != height_ ||
                             inputFormat != inputFormat_ || outputFormat != outputFormat_;

    if (ready_ && !modeChanged && !sizeChanged) return true;

    if (!modeChanged && interpolator_) {
        zerofg::Status status = interpolator_->Resize(width, height, inputFormat, outputFormat);
        if (status == zerofg::Status::kSuccess) {
            width_ = width;
            height_ = height;
            inputFormat_ = inputFormat;
            outputFormat_ = outputFormat;
            ready_ = true;
            ResetPacing();
            return true;
        }
        ZFG_LOGE("Interpolator::Resize failed (%d); rebuilding", int(status));
    }

    ResetPacing();
    return BuildInterpolator(desiredMode_, wantedOpts, width, height, inputFormat, outputFormat);
}

void ZeroFgEngine::ResetPacing() {
    std::lock_guard<std::mutex> lock(pacingMutex_);
    pacer_.Reset();
    readiness_.Reset();
    lastPairIssueNs_ = 0;
    emaIntervalNs_ = 0.0;
    warmPairs_ = 0;
}

void ZeroFgEngine::Shutdown() {
    interpolator_.reset();
    activeBackendName_ = "none";
    ready_ = false;
    width_ = 0;
    height_ = 0;
    inputFormat_ = VK_FORMAT_UNDEFINED;
    outputFormat_ = VK_FORMAT_UNDEFINED;
    ResetPacing();
}

ZeroFgPlan ZeroFgEngine::PlanPair(uint64_t nowNs, uint64_t driverPeriodNs, uint32_t freeImages) {
    ZeroFgPlan out{};
    if (!ready_) return out;

    std::lock_guard<std::mutex> lock(pacingMutex_);
    uint64_t fallbackPeriodNs = static_cast<uint64_t>(
        std::llround(1000000000.0 / std::clamp<double>(refreshRate_, 24.0, 1000.0)));
    uint64_t rawPeriod = driverPeriodNs > 0 ? driverPeriodNs : fallbackPeriodNs;
    uint64_t periodNs = refreshMeter_.EffectiveNs(rawPeriod);
    if (periodNs == 0) periodNs = fallbackPeriodNs;
    out.periodNs = periodNs;

    uint64_t anchor = refreshMeter_.LastScanoutNs();
    if (anchor == 0) anchor = nowNs;
    pacer_.ObserveVsync(periodNs, anchor);

    if (lastPairIssueNs_ != 0 && nowNs > lastPairIssueNs_) {
        const uint64_t dt = nowNs - lastPairIssueNs_;
        if (dt > kSceneGapResetNs) {
            pacer_.Reset();
            emaIntervalNs_ = 0.0;
            warmPairs_ = 0;
            out.resetGap = true;
        } else {
            emaIntervalNs_ = (emaIntervalNs_ <= 0.0)
                ? static_cast<double>(dt)
                : (emaIntervalNs_ * 0.85 + static_cast<double>(dt) * 0.15);
            ++warmPairs_;
        }
    }
    lastPairIssueNs_ = nowNs;

    const double displayHz = 1000000000.0 / static_cast<double>(periodNs);
    const double sourceFps = (emaIntervalNs_ > 1.0) ? (1000000000.0 / emaIntervalNs_) : 0.0;

    uint32_t effectiveMult = multiplier_;
    bool allowGeneration = warmPairs_ >= 1 && freeImages >= 2;
    if (allowGeneration && sourceFps > 0.0 && sourceFps < kMinSourceFps) {
        allowGeneration = false;
    }

    if (allowGeneration && targetRate_ != 0) {
        const double targetHz = targetRate_ > 0
            ? std::min(static_cast<double>(targetRate_), displayHz)
            : displayHz;
        if (sourceFps > 0.0) {
            if (sourceFps >= targetHz * 0.96) {
                allowGeneration = false;
            } else {
                const int needed = static_cast<int>(std::ceil(targetHz / sourceFps));
                effectiveMult = static_cast<uint32_t>(std::clamp(needed, 2, 4));
            }
        }
    }

    pacer_.SetMultiplier(effectiveMult);
    const uint64_t readyNs = nowNs + readiness_.MarginNs(periodNs);
    const auto plan = pacer_.PlanPair(nowNs, readyNs, allowGeneration ? freeImages : 1u);

    out.totalOutputs = plan.count;
    out.generatedCount = 0;
    for (uint32_t i = 0; i < plan.count && i < ZeroFgPlan::kMaxOutputs; ++i) {
        out.outputs[i] = plan.outputs[i];
        if (!plan.outputs[i].real) ++out.generatedCount;
    }
    return out;
}

zerofg::Status ZeroFgEngine::Interpolate(VkCommandBuffer cmd,
                                         uint32_t frameContextIndex,
                                         const zerofg::Image& previous,
                                         const zerofg::Image& current,
                                         float phase,
                                         const zerofg::Image& output) {
    if (!ready_ || !interpolator_) return zerofg::Status::kUnsupported;
    return interpolator_->Interpolate(cmd, frameContextIndex, previous, current, phase, output);
}

void ZeroFgEngine::ObserveCompleted(uint64_t issueNs, uint64_t doneNs) {
    std::lock_guard<std::mutex> lock(pacingMutex_);
    readiness_.ObserveCompleted(issueNs, doneNs);
}

void ZeroFgEngine::ObserveScanout(uint64_t actualNs, bool isReal, uint64_t desiredNs) {
    if (actualNs == 0) return;
    std::lock_guard<std::mutex> lock(pacingMutex_);
    refreshMeter_.ObserveScanout(actualNs);
    if (isReal && desiredNs > 0) {
        pacer_.ObserveRealShown(desiredNs, actualNs);
    }
}

}  // namespace ludashi::zerofg_host
