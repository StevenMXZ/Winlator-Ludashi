#pragma once

#include <algorithm>
#include <cstdint>
#include <fcntl.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <time.h>
#include <unistd.h>

namespace vulkan_pacer {

inline constexpr int64_t NanosecondsPerSecond = 1000000000;
inline constexpr int64_t NanosecondsPerMillisecond = 1000000;
inline constexpr int64_t LeaseMs = 1500;
inline constexpr uint64_t OwnerMask = 0xffffff;

inline int64_t NowNs() {
    timespec time{};
    clock_gettime(CLOCK_MONOTONIC, &time);
    return time.tv_sec * NanosecondsPerSecond + time.tv_nsec;
}

// One private, file-backed mapping per Wine session. The renderer writes the FPS limit,
// and the guest layer announces successful presents by renewing its process's lease.
struct State {
    alignas(8) uint64_t lease;
    alignas(4) int32_t fps;

    int Limit() const { return __atomic_load_n(&fps, __ATOMIC_ACQUIRE); }

    void SetLimit(int value) {
        __atomic_store_n(&fps, value, __ATOMIC_RELEASE);
        if (value == 0) __atomic_store_n(&lease, 0, __ATOMIC_RELEASE);
    }

    static bool IsFresh(uint64_t value, uint64_t nowMs) {
        const uint64_t renewedAt = value >> 24;
        return value != 0 && (nowMs < renewedAt || nowMs - renewedAt < LeaseMs);
    }

    bool IsActive() const {
        const auto value = __atomic_load_n(&lease, __ATOMIC_ACQUIRE);
        return value != 0 && IsFresh(value, NowNs() / NanosecondsPerMillisecond);
    }

    bool Claim(uint32_t pid, uint64_t nowMs) {
        auto previous = __atomic_load_n(&lease, __ATOMIC_ACQUIRE);
        const uint64_t desired = (nowMs << 24) | pid;
        do {
            if ((previous & OwnerMask) != pid && IsFresh(previous, nowMs)) return false;
        } while (!__atomic_compare_exchange_n(&lease, &previous, desired, true,
                                              __ATOMIC_ACQ_REL, __ATOMIC_ACQUIRE));
        return true;
    }

    void Release(uint32_t pid) {
        auto previous = __atomic_load_n(&lease, __ATOMIC_ACQUIRE);
        while ((previous & OwnerMask) == pid &&
               !__atomic_compare_exchange_n(&lease, &previous, 0, true,
                                            __ATOMIC_ACQ_REL, __ATOMIC_ACQUIRE)) {}
    }
};

static_assert(__atomic_always_lock_free(sizeof(uint64_t), nullptr));
static_assert(__atomic_always_lock_free(sizeof(int32_t), nullptr));

class Mapping {
public:
    Mapping() = default;
    Mapping(const Mapping&) = delete;
    Mapping& operator=(const Mapping&) = delete;

    ~Mapping() {
        if (state_) munmap(state_, sizeof(State));
    }

    bool Open(const char* path, bool initialize = false) {
        if (state_ || !path || !*path) return false;
        const int fd = open(path, O_RDWR | O_CLOEXEC | O_NOFOLLOW);
        if (fd < 0) return false;
        struct stat info{};
        const bool valid = fstat(fd, &info) == 0 && S_ISREG(info.st_mode) &&
                (initialize ? ftruncate(fd, sizeof(State)) == 0 : info.st_size == sizeof(State));
        void* address = valid ? mmap(nullptr, sizeof(State), PROT_READ | PROT_WRITE,
                                    MAP_SHARED, fd, 0) : MAP_FAILED;
        close(fd);
        if (address == MAP_FAILED) return false;
        state_ = static_cast<State*>(address);
        if (initialize) state_->SetLimit(0);
        return true;
    }

    State* Get() const { return state_; }

private:
    State* state_ = nullptr;
};

inline int EffectiveLimit(int requested, int dxvkLimit) {
    requested = std::clamp(requested, 0, 1000);
    if (dxvkLimit <= 0) return requested;
    return requested > 0 ? std::min(requested, dxvkLimit) : dxvkLimit;
}

} // namespace vulkan_pacer
