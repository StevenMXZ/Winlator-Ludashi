#pragma once

#include <array>
#include <memory>
#include <mutex>
#include <unordered_map>
#include <vector>

#include "renderer_jni.hpp"

struct GLTexture {
    int width = 0;
    int height = 0;
    AHardwareBuffer *buffer = nullptr;
    int id = 0;
    bool isDirty = false;
    EGLImageKHR eglImage = EGL_NO_IMAGE_KHR;
    bool sizeChanged = false;
};

struct VulkanTexture {
    int width = 0;
    int height = 0;
    AHardwareBuffer *buffer = nullptr;
    VkImage image = VK_NULL_HANDLE;
    VkImageView imageView = VK_NULL_HANDLE;
    VkDeviceMemory memory = VK_NULL_HANDLE;
    VkImageLayout imageLayout = VK_IMAGE_LAYOUT_UNDEFINED;
    VkPipelineStageFlagBits pipelineStage = VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT;
    VkAccessFlagBits accessFlags = static_cast<VkAccessFlagBits>(0);

    void transition(VkCommandBuffer commandBuffer, VkImageLayout layout, VkPipelineStageFlagBits stage, VkAccessFlagBits access) {
        bool needTransition = (imageLayout != layout) || (pipelineStage != stage) || (accessFlags != access);
        if (needTransition) {
            VkImageMemoryBarrier imageBarrier{};
            imageBarrier.sType = VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER;
            imageBarrier.pNext = nullptr;
            imageBarrier.srcAccessMask = accessFlags;
            imageBarrier.dstAccessMask = access;
            imageBarrier.oldLayout = imageLayout;
            imageBarrier.newLayout = layout;
            imageBarrier.srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
            imageBarrier.dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
            imageBarrier.image = image;
            imageBarrier.subresourceRange.aspectMask = VK_IMAGE_ASPECT_COLOR_BIT;
            imageBarrier.subresourceRange.baseMipLevel = 0;
            imageBarrier.subresourceRange.levelCount = 1;
            imageBarrier.subresourceRange.baseArrayLayer = 0;
            imageBarrier.subresourceRange.layerCount = 1;

            vkCmdPipelineBarrier(commandBuffer, pipelineStage, stage, 0, 0, nullptr, 0, nullptr, 1, &imageBarrier);
        }

        pipelineStage = stage;
        imageLayout = layout;
        accessFlags = access;
    }
};

struct SyncRing {
    uint32_t ringPosition = 0;
    std::array<VkCommandBuffer, 4> commandBuffers{};
    std::array<VkFence, 4> fences{};
    std::array<VkSemaphore, 4> waitSemaphores{};
    VkSemaphore signalSemaphore = VK_NULL_HANDLE;
    bool initialized = false;

    VkCommandBuffer getCommandBuffer() { return commandBuffers[ringPosition]; }
    VkFence getFence() { return fences[ringPosition]; }
    VkSemaphore getWaitSemaphore() { return waitSemaphores[ringPosition]; }
    VkSemaphore getSignalSemaphore() { return signalSemaphore; }
    void next() { ringPosition = (ringPosition + 1) % 4; }

    VkResult waitPending(VkDevice device) {
        if (!initialized) return VK_SUCCESS;
        return vkWaitForFences(device, fences.size(), fences.data(), VK_TRUE, UINT64_MAX);
    }

    VkResult init(VkDevice device, VkCommandPool commandPool) {
        VkResult result;

        for (size_t i = 0; i < fences.size(); i++) {
            VkFenceCreateInfo fenceCreateInfo{};
            fenceCreateInfo.sType = VK_STRUCTURE_TYPE_FENCE_CREATE_INFO;
            fenceCreateInfo.flags = VK_FENCE_CREATE_SIGNALED_BIT;
            result = vkCreateFence(device, &fenceCreateInfo, nullptr, &fences[i]);
            if (result != VK_SUCCESS) return result;
        }

        for (size_t i = 0; i < waitSemaphores.size(); i++) {
            VkExportSemaphoreCreateInfo externalSemaphoreCreateInfo{};
            externalSemaphoreCreateInfo.sType = VK_STRUCTURE_TYPE_EXPORT_SEMAPHORE_CREATE_INFO;
            externalSemaphoreCreateInfo.handleTypes = VK_EXTERNAL_SEMAPHORE_HANDLE_TYPE_SYNC_FD_BIT;

            VkSemaphoreCreateInfo semaphoreCreateInfo{};
            semaphoreCreateInfo.sType = VK_STRUCTURE_TYPE_SEMAPHORE_CREATE_INFO;
            semaphoreCreateInfo.pNext = &externalSemaphoreCreateInfo;
            result = vkCreateSemaphore(device, &semaphoreCreateInfo, nullptr, &waitSemaphores[i]);
            if (result != VK_SUCCESS) return result;
        }

        VkExportSemaphoreCreateInfo externalSemaphoreCreateInfo{};
        externalSemaphoreCreateInfo.sType = VK_STRUCTURE_TYPE_EXPORT_SEMAPHORE_CREATE_INFO;
        externalSemaphoreCreateInfo.handleTypes = VK_EXTERNAL_SEMAPHORE_HANDLE_TYPE_SYNC_FD_BIT;

        VkSemaphoreCreateInfo semaphoreCreateInfo{};
        semaphoreCreateInfo.sType = VK_STRUCTURE_TYPE_SEMAPHORE_CREATE_INFO;
        semaphoreCreateInfo.pNext = &externalSemaphoreCreateInfo;
        result = vkCreateSemaphore(device, &semaphoreCreateInfo, nullptr, &signalSemaphore);
        if (result != VK_SUCCESS) return result;

        VkCommandBufferAllocateInfo allocateInfo{};
        allocateInfo.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO;
        allocateInfo.commandPool = commandPool;
        allocateInfo.level = VK_COMMAND_BUFFER_LEVEL_PRIMARY;
        allocateInfo.commandBufferCount = commandBuffers.size();
        result = vkAllocateCommandBuffers(device, &allocateInfo, commandBuffers.data());
        if (result != VK_SUCCESS) return result;

        initialized = true;
        return VK_SUCCESS;
    }

    void destroy(VkDevice device, VkCommandPool commandPool) {
        if (commandBuffers[0] != VK_NULL_HANDLE)
            vkFreeCommandBuffers(device, commandPool, commandBuffers.size(), commandBuffers.data());
        commandBuffers.fill(VK_NULL_HANDLE);

        for (size_t i = 0; i < fences.size(); i++) {
            if (fences[i] != VK_NULL_HANDLE) vkDestroyFence(device, fences[i], nullptr);
            fences[i] = VK_NULL_HANDLE;
        }

        for (size_t i = 0; i < waitSemaphores.size(); i++) {
            if (waitSemaphores[i] != VK_NULL_HANDLE) vkDestroySemaphore(device, waitSemaphores[i], nullptr);
            waitSemaphores[i] = VK_NULL_HANDLE;
        }

        if (signalSemaphore != VK_NULL_HANDLE) {
            vkDestroySemaphore(device, signalSemaphore, nullptr);
            signalSemaphore = VK_NULL_HANDLE;
        }
        initialized = false;
    }
};

struct ComposerTexture {
    bool sizeChanged = false;
    bool canBlit = false;
    bool blitOnly = false;
    bool isUpscale = false;
    int outWidth = 0;
    int outHeight = 0;
    std::unique_ptr<VulkanTexture> base;

    uint32_t currentStaging = 0;
    std::array<std::unique_ptr<VulkanTexture>, 2> staging;
    std::array<VkDescriptorSet, 4> stagingSets{};

    uint32_t currentOutput = 0;
    std::array<std::unique_ptr<VulkanTexture>, 2> output;
    std::array<VkDescriptorSet, 6> outputSets{};
    VkDescriptorPool upscalePool = VK_NULL_HANDLE;
    std::array<VkDescriptorSet, 6> upscaleOutputSets{};
    bool hasRcas = false;
    std::unique_ptr<VulkanTexture> rcasIntermediate;
    std::array<VkDescriptorSet, 3> rcasInputSets{};   // [base, staging[0], staging[1]] -> rcasIntermediate
    std::array<VkDescriptorSet, 2> rcasOutputSets{};  // rcasIntermediate -> output[0..1]

    std::unordered_map<VulkanTexture *, std::unique_ptr<GLTexture>> glTextureMap;

    VulkanTexture* getStaging() {
        auto *texture = staging[currentStaging].get();
        currentStaging ^= 1;
        return texture;
    }

    VkDescriptorSet getStagingSet(VulkanTexture *src) {
        if (src == base.get())
            return stagingSets[currentStaging];
        else if (src == staging[0].get())
            return stagingSets[2];
        else
            return stagingSets[3];
    }

    VulkanTexture* getOutput() {
        auto *texture = output[currentOutput].get();
        currentOutput ^= 1;
        return texture;
    }

    VkDescriptorSet getOutputSet(VulkanTexture *src) {
        if (src == base.get())
            return outputSets[currentOutput];
        else if (src == staging[0].get())
            return outputSets[currentOutput + 2];
        else
            return outputSets[currentOutput + 4];
    }

    VkDescriptorSet getUpscaleOutputSet(VulkanTexture *src) {
        if (src == base.get())
            return upscaleOutputSets[currentOutput];
        else if (src == staging[0].get())
            return upscaleOutputSets[currentOutput + 2];
        else
            return upscaleOutputSets[currentOutput + 4];
    }

    SyncRing ring;
};

struct Drawable {
    int id = -1;
    int width = 0;
    int format = 0;
    int height = 0;
    int stride = 0;
    std::unique_ptr<GLTexture> glTexture;
    std::unique_ptr<ComposerTexture> composerTexture;
    bool isDirectContent = false;
    bool isDisplayX = false;
    void *data = nullptr;
    jobject drawableObj = nullptr;
    AHardwareBuffer *ahb = nullptr;
    bool ownsAhb{false};
    int sync_fence = -1;

    void setAHB(AHardwareBuffer *newAhb) {
        if (newAhb == ahb && ownsAhb) return;
        if (newAhb) AHardwareBuffer_acquire(newAhb);
        if (ownsAhb && ahb) AHardwareBuffer_release(ahb);
        ahb = newAhb;
        ownsAhb = (newAhb != nullptr);
    }

    ~Drawable() {
        if (ownsAhb && ahb) {
            AHardwareBuffer_release(ahb);
            ahb = nullptr;
            ownsAhb = false;
        }
    }
};