#pragma once

#include <algorithm>
#include <array>
#include <chrono>
#include <cstdint>

#ifdef __ANDROID__
#include <android/log.h>
#endif

namespace ludashi::metrics {

using Clock = std::chrono::steady_clock;

inline uint64_t elapsedNs(Clock::time_point start, Clock::time_point end = Clock::now()) {
    if (end <= start) return 0;
    return static_cast<uint64_t>(std::chrono::duration_cast<std::chrono::nanoseconds>(end - start).count());
}

struct TimingStat {
    uint64_t totalNs{};
    uint64_t maxNs{};
    uint64_t count{};

    void add(uint64_t ns) {
        totalNs += ns;
        if (ns > maxNs) maxNs = ns;
        ++count;
    }

    void addSince(Clock::time_point start) {
        add(elapsedNs(start));
    }

    double avgUs() const {
        return count ? (static_cast<double>(totalNs) / 1000.0 / static_cast<double>(count)) : 0.0;
    }

    double maxUs() const {
        return static_cast<double>(maxNs) / 1000.0;
    }

    void reset() {
        totalNs = 0;
        maxNs = 0;
        count = 0;
    }
};

struct FrameGapTracker {
    static constexpr std::array<uint32_t, 10> kBucketsMs = {8, 12, 16, 20, 25, 33, 50, 67, 100, 1000};
    Clock::time_point prev{};
    uint64_t maxGapNs{};
    uint64_t samples{};
    std::array<uint64_t, kBucketsMs.size()> buckets{};

    void record(Clock::time_point now) {
        if (prev.time_since_epoch().count() != 0 && now > prev) {
            const uint64_t gapNs = elapsedNs(prev, now);
            if (gapNs > maxGapNs) maxGapNs = gapNs;
            const double gapMs = static_cast<double>(gapNs) / 1000000.0;
            size_t idx = kBucketsMs.size() - 1;
            for (size_t i = 0; i < kBucketsMs.size() - 1; ++i) {
                if (gapMs <= static_cast<double>(kBucketsMs[i])) {
                    idx = i;
                    break;
                }
            }
            ++buckets[idx];
            ++samples;
        }
        prev = now;
    }

    double maxMs() const {
        return static_cast<double>(maxGapNs) / 1000000.0;
    }

    uint32_t percentileMs(double p) const {
        if (!samples) return 0;
        const uint64_t target = static_cast<uint64_t>((samples * p) + 0.999999);
        uint64_t seen = 0;
        for (size_t i = 0; i < buckets.size(); ++i) {
            seen += buckets[i];
            if (seen >= target) return kBucketsMs[i];
        }
        return kBucketsMs.back();
    }

    void resetWindow() {
        maxGapNs = 0;
        samples = 0;
        buckets.fill(0);
    }

    void resetAll() {
        prev = {};
        resetWindow();
    }
};

} // namespace ludashi::metrics
