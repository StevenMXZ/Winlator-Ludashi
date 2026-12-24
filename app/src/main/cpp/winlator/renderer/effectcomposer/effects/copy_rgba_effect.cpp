#include "copy_rgba_effect.hpp"

#include "effect_composer.hpp"
#include "copy_rgba_spv.h"

#define LOG_TAG "CopyRGBAEffect"
#define printf(...) __android_log_print(ANDROID_LOG_DEBUG, LOG_TAG, __VA_ARGS__)

VkResult CopyRGBAEffect::create() {
    VkShaderModule module = VK_NULL_HANDLE;
    VkDevice device = effectComposer->device;

    VkShaderModuleCreateInfo shaderInfo = {
        .sType = VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO,
        .pNext = nullptr,
        .flags = 0,
        .codeSize = sizeof(copy_rgba_spv),
        .pCode = copy_rgba_spv
    };

    VkResult result = vkCreateShaderModule(device, &shaderInfo, nullptr, &module);
    if (result != VK_SUCCESS) {
        printf("Failed to create copy_rgba shader module, result %d", result);
        return result;
    }

    VkPipelineShaderStageCreateInfo shaderStageInfo = {
        .sType = VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO,
        .pNext = nullptr,
        .flags = 0,
        .stage = VK_SHADER_STAGE_COMPUTE_BIT,
        .module = module,
        .pName = "main",
        .pSpecializationInfo = nullptr
    };

    VkPushConstantRange pushConstants = {
        .stageFlags = VK_SHADER_STAGE_COMPUTE_BIT,
        .offset = 0,
        .size = sizeof(Constants)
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
        printf("Failed to create copy_rgba pipeline layout, result %d", result);
        vkDestroyShaderModule(device, module, nullptr);
        return result;
    }

    VkComputePipelineCreateInfo pipelineCreateInfo = {
        .sType = VK_STRUCTURE_TYPE_COMPUTE_PIPELINE_CREATE_INFO,
        .pNext = nullptr,
        .flags = 0,
        .stage = shaderStageInfo,
        .layout = pipelineLayout,
        .basePipelineHandle = VK_NULL_HANDLE,
        .basePipelineIndex = -1
    };

    result = vkCreateComputePipelines(device, VK_NULL_HANDLE, 1, &pipelineCreateInfo, nullptr, &pipeline);
    vkDestroyShaderModule(device, module, nullptr);
    if (result != VK_SUCCESS) {
        printf("Failed to create copy_rgba compute pipeline, result %d", result);
        return result;
    }

    return VK_SUCCESS;
}

void CopyRGBAEffect::apply(VkCommandBuffer commandBuffer, VulkanTexture *srcTexture, VulkanTexture *dstTexture, VkDescriptorSet descriptorSet) {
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

CopyRGBAEffect::~CopyRGBAEffect() {
    if (!effectComposer || !effectComposer->device)
        return;

    if (pipeline)
        vkDestroyPipeline(effectComposer->device, pipeline, nullptr);

    if (pipelineLayout)
        vkDestroyPipelineLayout(effectComposer->device, pipelineLayout, nullptr);
}
