#pragma once

#include <vulkan/vulkan.h>

#include "drawable.hpp"

class Effect {
    public:
        virtual void apply(VkCommandBuffer, VulkanTexture *, VulkanTexture *, VkDescriptorSet) = 0;
        virtual VkResult create() = 0;
        
        virtual ~Effect() = default;
        
    protected: 
        VkPipeline pipeline;
        VkPipelineLayout pipelineLayout;
};