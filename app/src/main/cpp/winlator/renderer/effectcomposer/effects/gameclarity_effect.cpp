#include "gameclarity_effect.hpp"

#include "effect_composer.hpp"
#include "gameclarity_spv.h"


VkResult GameClarityEffect::create() {
    VkShaderModule module;
    VkResult result;
    
    VkDevice device = effectComposer->device;
    
    VkShaderModuleCreateInfo shaderInfo = {
        .sType = VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO,
        .pNext = nullptr,
        .flags = 0,
        .codeSize = sizeof(gameclarity_spv),
        .pCode = gameclarity_spv
    };
    
    result = vkCreateShaderModule(device, &shaderInfo, nullptr, &module);
    if (result != VK_SUCCESS) {
        printf("Failed to create shader module, result %d", result);
        return result;
    }
    
    VkPipelineShaderStageCreateInfo shaderStageInfos[] = {
        {
            .sType = VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO,
            .pNext = nullptr,
            .flags = 0,
            .stage = VK_SHADER_STAGE_COMPUTE_BIT,
            .module = module,
            .pName = "main",
            .pSpecializationInfo = nullptr
        }
    }; 
    
    VkPushConstantRange pushConstants = {
        .stageFlags = VK_SHADER_STAGE_COMPUTE_BIT,
        .offset = 0,
        .size = sizeof(struct Constants)
    };

    VkPipelineLayoutCreateInfo layoutCreateInfo = {
        .sType = VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO,
        .pNext = nullptr,
        .flags = 0,
        .setLayoutCount = 1,
        .pSetLayouts = &effectComposer->descriptorSetLayout,
        .pushConstantRangeCount = 1,
        .pPushConstantRanges = &pushConstants
    };

    result = vkCreatePipelineLayout(device, &layoutCreateInfo, nullptr, &pipelineLayout);
    if (result != VK_SUCCESS) {
        printf("Failed to create pipeline layout, result %d", result);
        return result;
    }
    
    VkComputePipelineCreateInfo pipelineCreateInfos[] = {
        {
            .sType = VK_STRUCTURE_TYPE_COMPUTE_PIPELINE_CREATE_INFO,
            .pNext = nullptr,
            .flags = 0,
            .stage = shaderStageInfos[0],
            .layout = pipelineLayout,
            .basePipelineHandle = VK_NULL_HANDLE,
            .basePipelineIndex = -1
        }
    };
    
    VkPipeline pipelines[1];

    result = vkCreateComputePipelines(device, VK_NULL_HANDLE, 1, pipelineCreateInfos, nullptr, pipelines);
    if (result != VK_SUCCESS) {
        printf("Failed to create compute pipelines, result %d", result);
        return result;
    }

    pipeline = pipelines[0];

    vkDestroyShaderModule(device, module, nullptr);
    return VK_SUCCESS;
}

void GameClarityEffect::apply(VkCommandBuffer commandBuffer, VulkanTexture *srcTexture, VulkanTexture *dstTexture, VkDescriptorSet descriptorSet) {
    vkCmdBindPipeline(commandBuffer, VK_PIPELINE_BIND_POINT_COMPUTE, pipeline);
    
    Constants constants{};
    constants.srcWidth = srcTexture->width;
    constants.srcHeight = srcTexture->height;
    constants.dstWidth = dstTexture->width;
    constants.dstHeight = dstTexture->height;
    
    vkCmdPushConstants(commandBuffer, pipelineLayout, VK_SHADER_STAGE_COMPUTE_BIT, 0, sizeof(constants), &constants);
    vkCmdBindDescriptorSets(commandBuffer, VK_PIPELINE_BIND_POINT_COMPUTE, pipelineLayout, 0, 1, &descriptorSet, 0, nullptr);
    vkCmdDispatch(commandBuffer, (srcTexture->width + 15) / 16, (srcTexture->height + 15) / 16, 1);
}

GameClarityEffect::~GameClarityEffect() {
    if (!effectComposer->device) 
        return;
                
    if (pipeline)
        vkDestroyPipeline(effectComposer->device, pipeline, nullptr);
    
    if (pipelineLayout) 
        vkDestroyPipelineLayout(effectComposer->device, pipelineLayout, nullptr);
}    