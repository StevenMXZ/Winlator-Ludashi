#pragma once

#include "effect.hpp"

class EffectComposer;

class UpscaleEffect : public Effect {
    public:
        struct Constants {
            int srcWidth;
            int srcHeight;
            int dstWidth;
            int dstHeight;
            float sharpness;
            int pad;
        };

        UpscaleEffect(EffectComposer *composer, int mode)
            : effectComposer(composer), upscalerMode(mode) {}
        ~UpscaleEffect() override;

        VkResult create() override;
        void apply(VkCommandBuffer commandBuffer, VulkanTexture *srcTexture, VulkanTexture *dstTexture, VkDescriptorSet descriptorSet) override;
        void setSharpness(float s) { sharpness = s; }
        int getMode() const { return upscalerMode; }

    private:
        EffectComposer *effectComposer = nullptr;
        int upscalerMode = 0;
        float sharpness = 0.5f;
};
