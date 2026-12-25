#pragma once
#include <array>
#include <atomic>
#include <cstdint>
#include <mutex>

// Bounded production timestamps, drained by the HUD at its existing update interval.
// The disabled path performs one relaxed load, with no clock or lock.
// A negative stamp starts a new contiguous segment; its absolute
// value is the real timestamp, not a duration or an estimated missing frame.
struct FrameHistory {
    static constexpr size_t capacity = 512;
    struct Stream {
        std::array<int64_t, capacity> stamps{};
        size_t begin{}, count{};
        bool overflow{};
        void Add(int64_t value) {
            if (count == capacity) { overflow = true; begin = (begin + 1) % capacity; --count; }
            stamps[(begin + count++) % capacity] = value;
        }
    };
    std::atomic<bool> enabled{false};
    std::mutex mutex;
    Stream production;
    void Add(int64_t ns) {
        if (!enabled.load(std::memory_order_relaxed)) return;
        std::lock_guard lock(mutex);
        if (enabled.load(std::memory_order_relaxed)) production.Add(ns);
    }
    void Read(int64_t* output) {
        std::lock_guard lock(mutex);
        output[0] = production.overflow ? -static_cast<int64_t>(production.count) : production.count;
        for (size_t i = 0; i < production.count; ++i)
            output[1+i] = production.stamps[(production.begin+i) % capacity];
        production.begin = production.count = 0;
        production.overflow = false;
    }
    void Enable(bool value) {
        if (enabled.exchange(value, std::memory_order_relaxed) == value || value) return;
        std::lock_guard lock(mutex);
        production.begin = production.count = 0;
        production.overflow = false;
    }
};
