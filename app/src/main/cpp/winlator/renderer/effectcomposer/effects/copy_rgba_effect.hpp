#pragma once

#include <android/log.h>
#include "effect.hpp"

class EffectComposer;

class CopyRGBAEffect : public Effect {
    private:
        struct Constants {
            int srcWidth;
            int srcHeight;
            int dstWidth;
            int dstHeight;
        };

        EffectComposer *effectComposer;

    public:
        void apply(VkCommandBuffer commandBuffer, VulkanTexture *srcTexture, VulkanTexture *dstTexture, VkDescriptorSet descriptorSet) override;
        VkResult create() override;

        CopyRGBAEffect(EffectComposer *effectComposer) : effectComposer(effectComposer) {
            pipeline = VK_NULL_HANDLE;
            pipelineLayout = VK_NULL_HANDLE;
        }
        ~CopyRGBAEffect() override;
};
