#pragma once

#include <android/log.h>
#include "effect.hpp"

class EffectComposer;

class PostFXEffect : public Effect {
    private:
        struct Constants {
            int srcWidth;
            int srcHeight;
            int dstWidth;
            int dstHeight;
            int effectId;
            float strength;
        };

        EffectComposer *effectComposer;
        int effectId;
        float strength;

    public:
        void apply(VkCommandBuffer commandBuffer, VulkanTexture *srcTexture, VulkanTexture *dstTexture, VkDescriptorSet descriptorSet) override;
        VkResult create() override;

        PostFXEffect(EffectComposer *effectComposer, int effectId, float strength = 0.55f)
            : effectComposer(effectComposer), effectId(effectId), strength(strength) {
            pipeline = VK_NULL_HANDLE;
            pipelineLayout = VK_NULL_HANDLE;
        }
        ~PostFXEffect() override;
};
