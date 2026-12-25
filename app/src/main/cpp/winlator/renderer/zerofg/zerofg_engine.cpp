#include "zerofg_engine.hpp"

#include <android/log.h>
#include <algorithm>
#include <cmath>
#include <time.h>

#define ZFG_LOGI(...) __android_log_print(ANDROID_LOG_INFO, "Winlator_ZeroFG", __VA_ARGS__)
#define ZFG_LOGE(...) __android_log_print(ANDROID_LOG_ERROR, "Winlator_ZeroFG", __VA_ARGS__)

namespace ludashi::zerofg_host {

namespace {
// Match LSFG's 250 ms discontinuity threshold (allows down to 4 FPS sources).
constexpr uint64_t kSceneGapResetNs = 250ull * 1000 * 1000;
constexpr double kIntervalSmoothing = 0.25;
constexpr double kCreditEpsilon = 1.0e-4;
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
    lastPairIssueNs_ = 0;
    lastScheduledNs_ = 0;
    emaIntervalNs_ = 0.0;
    outputCredit_ = 0.0;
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
    const uint64_t fallbackPeriodNs = static_cast<uint64_t>(
        std::llround(1000000000.0 / std::clamp<double>(refreshRate_, 24.0, 1000.0)));
    const uint64_t rawPeriod = driverPeriodNs > 0 ? driverPeriodNs : fallbackPeriodNs;
    uint64_t periodNs = refreshMeter_.EffectiveNs(rawPeriod);
    if (periodNs == 0) periodNs = fallbackPeriodNs;
    out.periodNs = periodNs;

    if (lastPairIssueNs_ != 0 && nowNs > lastPairIssueNs_) {
        const uint64_t dt = nowNs - lastPairIssueNs_;
        if (dt > kSceneGapResetNs) {
            emaIntervalNs_ = 0.0;
            outputCredit_ = 0.0;
            lastScheduledNs_ = 0;
            warmPairs_ = 0;
            out.resetGap = true;
        } else {
            emaIntervalNs_ = (emaIntervalNs_ <= 0.0)
                ? static_cast<double>(dt)
                : (emaIntervalNs_ + (static_cast<double>(dt) - emaIntervalNs_) * kIntervalSmoothing);
            ++warmPairs_;
        }
    }
    lastPairIssueNs_ = nowNs;

    const double displayHz = 1000000000.0 / static_cast<double>(periodNs);
    const uint32_t maxByImages = freeImages > 1 ? (freeImages - 1u) : 0u;
    const uint32_t maxByMode = (targetRate_ == 0)
        ? (std::clamp<uint32_t>(multiplier_, 2u, ZeroFgPlan::kMaxOutputs) - 1u)
        : (ZeroFgPlan::kMaxOutputs - 1u);
    const uint32_t allowed = std::min(maxByImages, maxByMode);

    uint32_t genCount = 0;
    if (warmPairs_ >= 1 && allowed > 0 && emaIntervalNs_ > 1.0) {
        double targetHz = displayHz;
        if (targetRate_ > 0) {
            targetHz = std::min(static_cast<double>(targetRate_), displayHz);
        }
        const double desiredOutputs = (emaIntervalNs_ / 1000000000.0) * targetHz;
        if (desiredOutputs <= 1.0 + kCreditEpsilon) {
            outputCredit_ = 0.0;
            genCount = 0;
        } else {
            outputCredit_ += desiredOutputs;
            const uint32_t outputs = std::max<uint32_t>(
                1u, static_cast<uint32_t>(std::floor(outputCredit_ + kCreditEpsilon)));
            genCount = std::min<uint32_t>(outputs - 1u, allowed);
            outputCredit_ -= static_cast<double>(genCount + 1u);
            if (outputCredit_ < 0.0) {
                outputCredit_ = 0.0;
            } else if (genCount == allowed && outputCredit_ >= 1.0) {
                outputCredit_ = std::fmod(outputCredit_, 1.0);
            }
        }
    } else {
        outputCredit_ = 0.0;
    }

    const uint32_t total = genCount + 1u;
    out.generatedCount = genCount;
    out.totalOutputs = total;

    // Schedule outputs evenly across the frame interval (at least one refresh step apart).
    const uint64_t intervalStepNs = (emaIntervalNs_ > 1.0 && total > 1u)
        ? static_cast<uint64_t>(std::llround(emaIntervalNs_ / static_cast<double>(total)))
        : periodNs;
    const uint64_t stepNs = std::max(periodNs, intervalStepNs);
    uint64_t baseNs = nowNs;
    if (lastScheduledNs_ > 0 && lastScheduledNs_ + stepNs > baseNs) {
        // Keep monotonic spacing without letting queued latency drift past 2 refreshes.
        baseNs = std::min(lastScheduledNs_ + stepNs, nowNs + periodNs * 2u);
    }

    for (uint32_t k = 0; k < genCount; ++k) {
        out.outputs[k].phase = static_cast<float>(k + 1u) / static_cast<float>(total);
        out.outputs[k].present_ns = baseNs + stepNs * k;
        out.outputs[k].real = false;
    }
    out.outputs[genCount].phase = 1.0f;
    out.outputs[genCount].present_ns = genCount > 0 ? (baseNs + stepNs * genCount) : 0ull;
    out.outputs[genCount].real = true;
    lastScheduledNs_ = genCount > 0 ? out.outputs[genCount].present_ns : nowNs;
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

void ZeroFgEngine::ObserveCompleted(uint64_t /*issueNs*/, uint64_t /*doneNs*/) {}

void ZeroFgEngine::ObserveScanout(uint64_t actualNs, bool /*isReal*/, uint64_t /*desiredNs*/) {
    if (actualNs == 0) return;
    std::lock_guard<std::mutex> lock(pacingMutex_);
    refreshMeter_.ObserveScanout(actualNs);
}

}  // namespace ludashi::zerofg_host
