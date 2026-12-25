#pragma once

#include <array>
#include <atomic>
#include <memory>
#include <mutex>
#include <string>
#include <unordered_map>
#include <unordered_set>
#include <utility>
#include <vector>

#include <android/hardware_buffer.h>
#include <android/log.h>

#include "drawable.hpp"
#include "effect.hpp"
#include "effect_composer_pool.hpp"
#include "renderer_jni.hpp"
#include "vulkan.hpp"

class EGLRenderer;
class WindowManager;

struct TonemapParams {
    int curve = 0;            // 0=Off, 1=Reinhard, 2=AgX (bit 0x100 = invert colors)
    float brightness = 0.0f;  // -0.5..+0.5
    float exposure = 0.0f;    // EV (-2.0..+2.0)
    float contrast = 1.0f;
    float saturation = 1.0f;
    float gamma = 1.0f;
    float softStretch = 0.0f; // 0.0=off, >0.0=curved horizontal stretch

    bool isActive() const {
        return curve != 0 ||
               brightness < -0.001f || brightness > 0.001f ||
               exposure < -0.001f || exposure > 0.001f ||
               contrast < 0.999f || contrast > 1.001f ||
               saturation < 0.999f || saturation > 1.001f ||
               gamma < 0.999f || gamma > 1.001f ||
               softStretch > 0.001f;
    }
};

class EffectComposer {
    private:
        JNIXServer *xserver = nullptr;
        WindowManager *windowManager = nullptr;

        VkInstance instance = VK_NULL_HANDLE;
        VkPhysicalDevice physicalDevice = VK_NULL_HANDLE;
        VkQueue queue = VK_NULL_HANDLE;
        VkCommandPool commandPool = VK_NULL_HANDLE;
        VulkanTable dispatchTable{};
        DescriptorPoolBuffer poolsBuffer;

        bool initialized = false;
        bool colorSwapEnabled = false;
        std::atomic<bool> fastBypass{true};
        mutable std::mutex effectMutex;

        std::vector<std::unique_ptr<Effect>> effects;
        std::unique_ptr<Effect> copyRgbaEffect;
        std::unique_ptr<Effect> tonemapEffect;
        std::unique_ptr<Effect> upscaleSgsrEffect;
        std::unique_ptr<Effect> upscaleFsrEffect;
        std::unique_ptr<Effect> upscaleFsrRcasEffect;
        std::unique_ptr<Effect> upscaleLanczosEffect;
        std::unique_ptr<Effect> upscaleLsrEffect;
        TonemapParams tonemapParams{};
        int upscalerMode = 0;
        float upscalerSharpness = 0.5f;
        VkSampler upscaleSampler = VK_NULL_HANDLE;

        bool isAnyEffectEnabledLocked() const;
        bool isSuitableForColorSwapLocked(Drawable *drawable) const;
        void updateFastBypassLocked();
        Effect *getUpscaleEffectLocked(int mode);

        void initializeEffectsLocked(const std::vector<std::string>& names);
        static std::vector<std::string> parseScreenEffects(const std::string& effectsList);

        VkResult createInstance();
        VkResult pickPhysicalDevice();
        VkResult createDevice();

        int pickStorageAhbFormat(int srcAhbFormat, bool forceRgba) const;
        std::unique_ptr<VulkanTexture> createVulkanTexture(AHardwareBuffer *buffer, int width, int height, int format, VkImageUsageFlags usage);
        void destroyVulkanTexture(std::unique_ptr<VulkanTexture> texture, bool release);

    public:
        VkDevice device = VK_NULL_HANDLE;
        VkDescriptorSetLayout descriptorSetLayout = VK_NULL_HANDLE;
        VkDescriptorSetLayout upscaleDescriptorSetLayout = VK_NULL_HANDLE;

        std::unique_ptr<ComposerTexture> createComposerTexture(AHardwareBuffer *buffer, int width, int height, bool forceRgbaOutput = false, bool wantBlitOnly = false, int outWidth = 0, int outHeight = 0, bool wantUpscaleSets = false, bool wantRcas = false);
        std::unique_ptr<ComposerTexture> createComposerTexture(AHardwareBuffer *buffer, int width, int height, EGLRenderer *renderer);

        void destroyComposerTexture(std::unique_ptr<ComposerTexture> composerTexture);
        void destroyComposerTexture(std::unique_ptr<ComposerTexture> composerTexture, EGLRenderer *renderer);

        std::pair<VulkanTexture *, int> apply(Drawable *drawable, int syncFd, int dstWidth = 0, int dstHeight = 0, bool skipUpscale = false);
        std::pair<GLTexture *, int> apply(Drawable *drawable, EGLRenderer *renderer);

        void init(JNIXServer *xServer, WindowManager *wm);
        void shutdown();
        void setColorSwapEnabled(bool enabled);
        void setEffects(const std::string& effectsList);
        void setTonemap(int curve, float brightness, float exposure, float contrast, float saturation, float gamma);
        void setSoftStretch(bool enabled);
        void setUpscaler(int mode, float sharpness);
        int getUpscalerMode() const;
        float getUpscalerSharpness() const;
        const TonemapParams& getTonemapParams() const { return tonemapParams; }

        bool isSuitableForColorSwap(Drawable *drawable);
        bool isAnyEffectEnabled();

        EffectComposer() = default;
        ~EffectComposer();
};
