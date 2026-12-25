#pragma once

#include <android/hardware_buffer.h>
#include <android/rect.h>
#include <android/surface_control.h>

#include <atomic>
#include <cstdint>
#include <functional>
#include <memory>
#include <string>

namespace ludashi::zerofg_host {

struct DisplayXZeroFgConfig {
    bool enabled = false;
    int multiplier = 2;
    int targetRate = -1;     // -1 = automatic (display), 0 = fixed, >0 = adaptive target FPS
    int flowScale = 70;      // 40/50 = ReallyZero, 70 = Zero Light, 100 = Full Zero
    float refreshRate = 60.0f;
};

struct DisplayXZeroFgSubmitParams {
    ASurfaceControl* control = nullptr;
    AHardwareBuffer* srcBuffer = nullptr;
    int srcWidth = 0;
    int srcHeight = 0;
    uint32_t srcAhbFormat = 0;
    int acquireFenceFd = -1;  // consumed on success (when Submit returns true)
    ARect sourceRect{};
    ARect destinationRect{};
    bool applyGeometry = false;
    int upscalerMode = 0;     // 0=off, 2=SGSR, 3=FSR, 4=Lanczos2, 6=LSR
    float upscalerSharpness = 0.5f;
    int upscaleOutWidth = 0;
    int upscaleOutHeight = 0;
    std::function<void()> onRealFrameComplete;
};

class DisplayXZeroFgSession {
public:
    DisplayXZeroFgSession();
    ~DisplayXZeroFgSession();

    DisplayXZeroFgSession(const DisplayXZeroFgSession&) = delete;
    DisplayXZeroFgSession& operator=(const DisplayXZeroFgSession&) = delete;

    void SetDriverInfo(const std::string& driverPath,
                       const std::string& libraryName,
                       const std::string& nativeLibDir);

    void Configure(const DisplayXZeroFgConfig& config);

    bool IsRequested() const;
    bool IsSupported() const;
    bool IsActive() const;
    uint64_t GetGeneratedFrameCount() const;
    const char* GetBackendName() const;

    // Attempts to process and asynchronously pace [gen_0..gen_k, real] for this frame.
    // Returns true if this session took ownership of presentation (and acquireFenceFd +
    // onRealFrameComplete). Returns false if caller should fall back to normal direct present.
    bool SubmitFrame(DisplayXZeroFgSubmitParams&& params);

    // Must be called before destroying/detaching ASurfaceControl layers or changing surface.
    void Flush();
    void Reset();

private:
    struct Impl;
    std::unique_ptr<Impl> impl_;
};

}  // namespace ludashi::zerofg_host
