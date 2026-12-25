#pragma once

#include <android/hardware_buffer.h>
#include <cstdint>
#include <string>
#include <unordered_set>

namespace ludashi::x11 {

struct DisplayXTonemapParams {
    int curve = 0;            // 0=Off, 1=Reinhard, 2=AgX
    float brightness = 0.0f;  // -0.5..+0.5
    float exposure = 0.0f;    // EV (-2.0..+2.0)
    float contrast = 1.0f;
    float saturation = 1.0f;
    float gamma = 1.0f;
    float softStretch = 0.0f; // 0.0=off, >0.0=curved horizontal stretch

    bool IsActive() const {
        return curve != 0 ||
               brightness < -0.001f || brightness > 0.001f ||
               exposure < -0.001f || exposure > 0.001f ||
               contrast < 0.999f || contrast > 1.001f ||
               saturation < 0.999f || saturation > 1.001f ||
               gamma < 0.999f || gamma > 1.001f ||
               softStretch > 0.001f;
    }
};

struct DisplayXEffectResult {
    AHardwareBuffer *buffer = nullptr;
    int fence = -1; // Owned by caller when buffer != nullptr (caller must close or hand to ASurfaceTransaction_setBuffer)
    int width = 0;
    int height = 0;
};

class DisplayXEffectProcessor {
public:
    DisplayXEffectProcessor();
    ~DisplayXEffectProcessor();

    DisplayXEffectProcessor(const DisplayXEffectProcessor&) = delete;
    DisplayXEffectProcessor& operator=(const DisplayXEffectProcessor&) = delete;

    void SetEffects(const std::string& effectsList);
    void SetTonemap(const DisplayXTonemapParams& params);
    void SetSoftStretch(bool enabled);
    void SetUpscaler(int mode, float sharpness);
    int GetUpscalerMode() const;
    float GetUpscalerSharpness() const;

    // Returns {outputBuffer, outputSyncFd, width, height} when an effect/tonemap,
    // upscaler, or BGRA->RGBA conversion ran. Returns {nullptr, -1, 0, 0} on bypass.
    // When returning non-null, input `syncFd` ownership is consumed only if
    // imported; `consumedInputFence` tells the caller whether to close/skip duping.
    DisplayXEffectResult Process(uint64_t drawableId,
                                 AHardwareBuffer *srcBuffer,
                                 int srcWidth,
                                 int srcHeight,
                                 uint32_t cachedFormat,
                                 int syncFd,
                                 bool *consumedInputFence,
                                 bool forceRgbaForBgra = true,
                                 int dstWidth = 0,
                                 int dstHeight = 0,
                                 bool skipUpscale = false);

    void EvictUnused(const std::unordered_set<uint64_t>& liveDrawableIds);
    void Reset();

private:
    struct Impl;
    std::unique_ptr<Impl> impl;
};

} // namespace ludashi::x11
