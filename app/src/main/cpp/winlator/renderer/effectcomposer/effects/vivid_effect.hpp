#pragma once

#include "effect.hpp"

class EffectComposer;

class VividEffect : public Effect {
    private:
        struct Constants {
            int srcWidth;
            int srcHeight;
            int dstWidth;
            int dstHeight;
        };
        
        EffectComposer *effectComposer;
    
    public:
        VkResult create() override;
        void apply(VkCommandBuffer, VulkanTexture *, VulkanTexture *, VkDescriptorSet) override;
        Constants constants;
        
        VividEffect(EffectComposer *effectComposer) {
            this->effectComposer = effectComposer;
        }    
        
        ~VividEffect() override; 
};



