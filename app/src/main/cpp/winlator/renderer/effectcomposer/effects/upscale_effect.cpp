#include "upscale_effect.hpp"

#include <algorithm>
#include "effect_composer.hpp"
#include "upscale_fsr_rcas_spv.h"
#include "upscale_fsr_spv.h"
#include "upscale_lanczos_spv.h"
#include "upscale_lsr_spv.h"
#include "upscale_sgsr_spv.h"

#define LOG_TAG "UpscaleEffect"
#define printf(...) __android_log_print(ANDROID_LOG_DEBUG, LOG_TAG, __VA_ARGS__)

VkResult UpscaleEffect::create() {
    const uint32_t *code = nullptr;
    size_t codeSize = 0;
    if (upscalerMode == 2) { code = upscale_sgsr_spv; codeSize = sizeof(upscale_sgsr_spv); }
    else if (upscalerMode == 3) { code = upscale_fsr_spv; codeSize = sizeof(upscale_fsr_spv); }
    else if (upscalerMode == 4) { code = upscale_lanczos_spv; codeSize = sizeof(upscale_lanczos_spv); }
    else if (upscalerMode == 6) { code = upscale_lsr_spv; codeSize = sizeof(upscale_lsr_spv); }
    else if (upscalerMode == 100) { code = upscale_fsr_rcas_spv; codeSize = sizeof(upscale_fsr_rcas_spv); }
    else return VK_ERROR_FEATURE_NOT_PRESENT;

    VkDevice device = effectComposer->device;
    VkShaderModule module = VK_NULL_HANDLE;
    VkShaderModuleCreateInfo shaderInfo{};
    shaderInfo.sType = VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO;
    shaderInfo.codeSize = codeSize;
    shaderInfo.pCode = code;

    VkResult result = vkCreateShaderModule(device, &shaderInfo, nullptr, &module);
    if (result != VK_SUCCESS) {
        printf("Failed to create upscale shader module (mode=%d), result %d", upscalerMode, result);
        return result;
    }

    VkPushConstantRange pushConstants{};
    pushConstants.stageFlags = VK_SHADER_STAGE_COMPUTE_BIT;
    pushConstants.offset = 0;
    pushConstants.size = sizeof(Constants);

    VkPipelineLayoutCreateInfo layoutInfo{};
    layoutInfo.sType = VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO;
    layoutInfo.setLayoutCount = 1;
    layoutInfo.pSetLayouts = &effectComposer->upscaleDescriptorSetLayout;
    layoutInfo.pushConstantRangeCount = 1;
    layoutInfo.pPushConstantRanges = &pushConstants;

    result = vkCreatePipelineLayout(device, &layoutInfo, nullptr, &pipelineLayout);
    if (result != VK_SUCCESS) {
        vkDestroyShaderModule(device, module, nullptr);
        return result;
    }

    VkComputePipelineCreateInfo pipeInfo{};
    pipeInfo.sType = VK_STRUCTURE_TYPE_COMPUTE_PIPELINE_CREATE_INFO;
    pipeInfo.stage.sType = VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO;
    pipeInfo.stage.stage = VK_SHADER_STAGE_COMPUTE_BIT;
    pipeInfo.stage.module = module;
    pipeInfo.stage.pName = "main";
    pipeInfo.layout = pipelineLayout;
    pipeInfo.basePipelineIndex = -1;

    result = vkCreateComputePipelines(device, VK_NULL_HANDLE, 1, &pipeInfo, nullptr, &pipeline);
    vkDestroyShaderModule(device, module, nullptr);
    if (result != VK_SUCCESS) {
        vkDestroyPipelineLayout(device, pipelineLayout, nullptr);
        pipelineLayout = VK_NULL_HANDLE;
        return result;
    }
    return VK_SUCCESS;
}

void UpscaleEffect::apply(VkCommandBuffer commandBuffer, VulkanTexture *srcTexture, VulkanTexture *dstTexture, VkDescriptorSet descriptorSet) {
    vkCmdBindPipeline(commandBuffer, VK_PIPELINE_BIND_POINT_COMPUTE, pipeline);
    Constants constants{};
    constants.srcWidth = srcTexture->width;
    constants.srcHeight = srcTexture->height;
    constants.dstWidth = dstTexture->width;
    constants.dstHeight = dstTexture->height;
    constants.sharpness = std::clamp(sharpness, 0.0f, 1.0f);

    vkCmdPushConstants(commandBuffer, pipelineLayout, VK_SHADER_STAGE_COMPUTE_BIT, 0, sizeof(constants), &constants);
    vkCmdBindDescriptorSets(commandBuffer, VK_PIPELINE_BIND_POINT_COMPUTE, pipelineLayout, 0, 1, &descriptorSet, 0, nullptr);
    vkCmdDispatch(commandBuffer, (dstTexture->width + 15) / 16, (dstTexture->height + 15) / 16, 1);
}

UpscaleEffect::~UpscaleEffect() {
    if (!effectComposer || !effectComposer->device) return;
    if (pipeline != VK_NULL_HANDLE)
        vkDestroyPipeline(effectComposer->device, pipeline, nullptr);
    if (pipelineLayout != VK_NULL_HANDLE)
        vkDestroyPipelineLayout(effectComposer->device, pipelineLayout, nullptr);
}
