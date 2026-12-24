#pragma once

#include <android/log.h>
#include "effect.hpp"

class EffectComposer;

class TonemapEffect : public Effect {
    private:
        struct Constants {
            int srcWidth;
            int srcHeight;
            int dstWidth;
            int dstHeight;
            int curve;
            float brightness;
            float exposure;
            float contrast;
            float saturation;
            float gamma;
            float softStretch;
        };

        EffectComposer *effectComposer;

    public:
        void apply(VkCommandBuffer commandBuffer, VulkanTexture *srcTexture, VulkanTexture *dstTexture, VkDescriptorSet descriptorSet) override;
        VkResult create() override;

        TonemapEffect(EffectComposer *effectComposer) : effectComposer(effectComposer) {
            pipeline = VK_NULL_HANDLE;
            pipelineLayout = VK_NULL_HANDLE;
        }
        ~TonemapEffect() override;
};
