#include "effect_composer.hpp"

#include <cmath>
#include <cstring>
#include <sstream>

#include "egl.hpp"
#include "window.hpp"

#include "anime_effect.hpp"
#include "color_swap_effect.hpp"
#include "copy_rgba_effect.hpp"
#include "crt_effect.hpp"
#include "filmic_effect.hpp"
#include "gameclarity_effect.hpp"
#include "hdr_effect.hpp"
#include "postfx_effect.hpp"
#include "tonemap_effect.hpp"
#include "upscale_effect.hpp"
#include "vivid_effect.hpp"

static bool isUpscalerMode(int mode) {
    return mode == 2 || mode == 3 || mode == 4 || mode == 6;
}

#define LOG_TAG "EffectComposer"
#define printf(...) __android_log_print(ANDROID_LOG_DEBUG, LOG_TAG, __VA_ARGS__)

static bool enable_validation = false;

static const std::vector<const char *> layerNames = {
    "VK_LAYER_KHRONOS_validation"
};

static const std::vector<const char *> deviceExtensions = {
    VK_KHR_EXTERNAL_SEMAPHORE_EXTENSION_NAME,
    VK_KHR_EXTERNAL_SEMAPHORE_FD_EXTENSION_NAME,
    VK_ANDROID_EXTERNAL_MEMORY_ANDROID_HARDWARE_BUFFER_EXTENSION_NAME,
    VK_EXT_QUEUE_FAMILY_FOREIGN_EXTENSION_NAME
};

static VkFormat from_ahardwarebuffer_format(int format) {
    switch (format) {
        case AHARDWAREBUFFER_FORMAT_R8G8B8A8_UNORM:
        case AHARDWAREBUFFER_FORMAT_R8G8B8X8_UNORM:
            return VK_FORMAT_R8G8B8A8_UNORM;
        case HAL_PIXEL_FORMAT_BGRA_8888:
            return VK_FORMAT_B8G8R8A8_UNORM;
        case AHARDWAREBUFFER_FORMAT_R5G6B5_UNORM:
            return VK_FORMAT_R5G6B5_UNORM_PACK16;
        case AHARDWAREBUFFER_FORMAT_R16G16B16A16_FLOAT:
            return VK_FORMAT_R16G16B16A16_SFLOAT;
        case AHARDWAREBUFFER_FORMAT_R10G10B10A2_UNORM:
            return VK_FORMAT_A2B10G10R10_UNORM_PACK32;
        default:
            return VK_FORMAT_R8G8B8A8_UNORM;
    }
}

static bool areLayersPresent() {
    uint32_t layerCount = 0;
    if (vkEnumerateInstanceLayerProperties(&layerCount, nullptr) != VK_SUCCESS)
        return false;

    std::vector<VkLayerProperties> layerProps(layerCount);
    if (vkEnumerateInstanceLayerProperties(&layerCount, layerProps.data()) != VK_SUCCESS)
        return false;

    for (const auto& name : layerNames) {
        bool layerFound = false;
        for (const auto& layerProp : layerProps) {
            if (!strcmp(layerProp.layerName, name)) {
                layerFound = true;
                break;
            }
        }
        if (!layerFound) {
            printf("Layer %s not found", name);
            return false;
        }
    }
    return true;
}

VkResult EffectComposer::createInstance() {
    VkApplicationInfo appInfo{};
    appInfo.sType = VK_STRUCTURE_TYPE_APPLICATION_INFO;
    appInfo.pApplicationName = "EffectComposer";
    appInfo.applicationVersion = VK_MAKE_VERSION(1, 0, 0);
    appInfo.pEngineName = "EffectComposer";
    appInfo.engineVersion = VK_MAKE_VERSION(1, 0, 0);
    appInfo.apiVersion = VK_API_VERSION_1_1;

    if (enable_validation && !areLayersPresent())
        return VK_ERROR_INITIALIZATION_FAILED;

    VkInstanceCreateInfo createInfo{};
    createInfo.sType = VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO;
    createInfo.pApplicationInfo = &appInfo;
    createInfo.enabledLayerCount = enable_validation ? static_cast<uint32_t>(layerNames.size()) : 0;
    createInfo.ppEnabledLayerNames = enable_validation ? layerNames.data() : nullptr;

    VkResult result = vkCreateInstance(&createInfo, nullptr, &instance);
    if (result != VK_SUCCESS) {
        printf("Failed to create instance, result %d", result);
        return result;
    }
    return VK_SUCCESS;
}

VkResult EffectComposer::pickPhysicalDevice() {
    uint32_t deviceCount = 0;
    VkResult result = vkEnumeratePhysicalDevices(instance, &deviceCount, nullptr);
    if (result != VK_SUCCESS || deviceCount == 0) {
        printf("Failed to enumerate physical devices, result %d", result);
        return result != VK_SUCCESS ? result : VK_ERROR_INITIALIZATION_FAILED;
    }

    std::vector<VkPhysicalDevice> physicalDevices(deviceCount);
    vkEnumeratePhysicalDevices(instance, &deviceCount, physicalDevices.data());
    physicalDevice = physicalDevices[0];
    return VK_SUCCESS;
}

static uint32_t findQueueIndex(VkPhysicalDevice physicalDevice) {
    uint32_t queueFamilyCount = 0;
    vkGetPhysicalDeviceQueueFamilyProperties(physicalDevice, &queueFamilyCount, nullptr);
    if (queueFamilyCount == 0) return UINT32_MAX;

    std::vector<VkQueueFamilyProperties> queueFamilyProps(queueFamilyCount);
    vkGetPhysicalDeviceQueueFamilyProperties(physicalDevice, &queueFamilyCount, queueFamilyProps.data());

    for (uint32_t i = 0; i < queueFamilyCount; i++) {
        if (queueFamilyProps[i].queueFlags & VK_QUEUE_COMPUTE_BIT)
            return i;
    }
    return UINT32_MAX;
}

VkResult EffectComposer::createDevice() {
    uint32_t queueIndex = findQueueIndex(physicalDevice);
    if (queueIndex == UINT32_MAX) {
        printf("Failed to find suitable queue index");
        return VK_ERROR_INITIALIZATION_FAILED;
    }

    float queuePriority = 1.0f;
    VkDeviceQueueCreateInfo queueCreateInfo{};
    queueCreateInfo.sType = VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO;
    queueCreateInfo.queueFamilyIndex = queueIndex;
    queueCreateInfo.queueCount = 1;
    queueCreateInfo.pQueuePriorities = &queuePriority;

    VkPhysicalDeviceFeatures supportedFeatures{};
    vkGetPhysicalDeviceFeatures(physicalDevice, &supportedFeatures);

    VkPhysicalDeviceFeatures enabledFeatures{};
    if (supportedFeatures.shaderStorageImageWriteWithoutFormat)
        enabledFeatures.shaderStorageImageWriteWithoutFormat = VK_TRUE;

    VkDeviceCreateInfo createInfo{};
    createInfo.sType = VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO;
    createInfo.queueCreateInfoCount = 1;
    createInfo.pQueueCreateInfos = &queueCreateInfo;
    createInfo.enabledExtensionCount = static_cast<uint32_t>(deviceExtensions.size());
    createInfo.ppEnabledExtensionNames = deviceExtensions.data();
    createInfo.pEnabledFeatures = &enabledFeatures;

    VkResult result = vkCreateDevice(physicalDevice, &createInfo, nullptr, &device);
    if (result != VK_SUCCESS) {
        printf("Failed to create device, result %d", result);
        return result;
    }

    dispatchTable.GetFenceFdKHR = (PFN_vkGetFenceFdKHR)vkGetDeviceProcAddr(device, "vkGetFenceFdKHR");
    dispatchTable.GetSemaphoreFdKHR = (PFN_vkGetSemaphoreFdKHR)vkGetDeviceProcAddr(device, "vkGetSemaphoreFdKHR");
    dispatchTable.ImportSemaphoreFdKHR = (PFN_vkImportSemaphoreFdKHR)vkGetDeviceProcAddr(device, "vkImportSemaphoreFdKHR");

    vkGetDeviceQueue(device, queueIndex, 0, &queue);

    VkCommandPoolCreateInfo poolCreateInfo{};
    poolCreateInfo.sType = VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO;
    poolCreateInfo.flags = VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT;
    poolCreateInfo.queueFamilyIndex = queueIndex;

    result = vkCreateCommandPool(device, &poolCreateInfo, nullptr, &commandPool);
    if (result != VK_SUCCESS) {
        printf("Failed to create command pool, result %d", result);
        return result;
    }

    VkDescriptorSetLayoutBinding bindings[] = {
        {
            .binding = 0,
            .descriptorType = VK_DESCRIPTOR_TYPE_SAMPLED_IMAGE,
            .descriptorCount = 1,
            .stageFlags = VK_SHADER_STAGE_COMPUTE_BIT,
            .pImmutableSamplers = nullptr
        },
        {
            .binding = 1,
            .descriptorType = VK_DESCRIPTOR_TYPE_STORAGE_IMAGE,
            .descriptorCount = 1,
            .stageFlags = VK_SHADER_STAGE_COMPUTE_BIT,
            .pImmutableSamplers = nullptr
        }
    };

    VkDescriptorSetLayoutCreateInfo descriptorSetCreateInfo{};
    descriptorSetCreateInfo.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO;
    descriptorSetCreateInfo.bindingCount = 2;
    descriptorSetCreateInfo.pBindings = bindings;

    result = vkCreateDescriptorSetLayout(device, &descriptorSetCreateInfo, nullptr, &descriptorSetLayout);
    if (result != VK_SUCCESS) {
        printf("Failed to create descriptor set layout, result %d", result);
        return result;
    }

    VkSamplerCreateInfo samplerInfo{};
    samplerInfo.sType = VK_STRUCTURE_TYPE_SAMPLER_CREATE_INFO;
    samplerInfo.magFilter = VK_FILTER_LINEAR;
    samplerInfo.minFilter = VK_FILTER_LINEAR;
    samplerInfo.mipmapMode = VK_SAMPLER_MIPMAP_MODE_NEAREST;
    samplerInfo.addressModeU = VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE;
    samplerInfo.addressModeV = VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE;
    samplerInfo.addressModeW = VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE;
    samplerInfo.maxLod = 0.0f;
    result = vkCreateSampler(device, &samplerInfo, nullptr, &upscaleSampler);
    if (result != VK_SUCCESS) {
        printf("Failed to create upscale sampler, result %d", result);
        return result;
    }

    VkDescriptorSetLayoutBinding upscaleBindings[2] = {
        {0, VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, 1, VK_SHADER_STAGE_COMPUTE_BIT, &upscaleSampler},
        {1, VK_DESCRIPTOR_TYPE_STORAGE_IMAGE, 1, VK_SHADER_STAGE_COMPUTE_BIT, nullptr}
    };
    VkDescriptorSetLayoutCreateInfo upscaleLayoutInfo{};
    upscaleLayoutInfo.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO;
    upscaleLayoutInfo.bindingCount = 2;
    upscaleLayoutInfo.pBindings = upscaleBindings;
    result = vkCreateDescriptorSetLayout(device, &upscaleLayoutInfo, nullptr, &upscaleDescriptorSetLayout);
    if (result != VK_SUCCESS) {
        printf("Failed to create upscale descriptor set layout, result %d", result);
        return result;
    }

    return VK_SUCCESS;
}

static uint32_t pick_memory_index(VkPhysicalDevice physicalDevice, uint32_t memoryBits) {
    VkPhysicalDeviceMemoryProperties memoryProps{};
    vkGetPhysicalDeviceMemoryProperties(physicalDevice, &memoryProps);
    for (uint32_t idx = 0; idx < memoryProps.memoryTypeCount; idx++) {
        if (memoryBits & (1u << idx))
            return idx;
    }
    return UINT32_MAX;
}

int EffectComposer::pickStorageAhbFormat(int srcAhbFormat, bool forceRgba) const {
    if (forceRgba)
        return AHARDWAREBUFFER_FORMAT_R8G8B8A8_UNORM;

    VkFormat vkFmt = from_ahardwarebuffer_format(srcAhbFormat);
    VkFormatProperties props{};
    vkGetPhysicalDeviceFormatProperties(physicalDevice, vkFmt, &props);
    if ((props.optimalTilingFeatures & VK_FORMAT_FEATURE_STORAGE_IMAGE_BIT) != 0)
        return srcAhbFormat;

    // BGRA (and some 10-bit/packed formats) often lack STORAGE_IMAGE support on mobile GPUs.
    // Sampling the BGRA source via texelFetch() automatically swizzles channels to RGBA in hardware,
    // so writing into R8G8B8A8_UNORM avoids storage-format errors with zero extra passes.
    return AHARDWAREBUFFER_FORMAT_R8G8B8A8_UNORM;
}

std::unique_ptr<VulkanTexture> EffectComposer::createVulkanTexture(AHardwareBuffer *buffer, int width, int height, int format, VkImageUsageFlags usage) {
    VkResult result;
    VkComponentMapping componentsMapping{
        VK_COMPONENT_SWIZZLE_IDENTITY,
        VK_COMPONENT_SWIZZLE_IDENTITY,
        VK_COMPONENT_SWIZZLE_IDENTITY,
        VK_COMPONENT_SWIZZLE_IDENTITY
    };
    VkImageSubresourceRange subresourceRange{VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};

    auto texture = std::make_unique<VulkanTexture>();
    VkAndroidHardwareBufferPropertiesANDROID ahbProps{};
    ahbProps.sType = VK_STRUCTURE_TYPE_ANDROID_HARDWARE_BUFFER_PROPERTIES_ANDROID;

    if (buffer) {
        result = vkGetAndroidHardwareBufferPropertiesANDROID(device, buffer, &ahbProps);
        if (result != VK_SUCCESS) {
            printf("Failed to query AHardwareBuffer properties, result %d", result);
            return nullptr;
        }
    }

    VkExternalMemoryImageCreateInfo externalCreateInfo{};
    externalCreateInfo.sType = VK_STRUCTURE_TYPE_EXTERNAL_MEMORY_IMAGE_CREATE_INFO;
    externalCreateInfo.handleTypes = VK_EXTERNAL_MEMORY_HANDLE_TYPE_ANDROID_HARDWARE_BUFFER_BIT_ANDROID;

    VkFormat vkFormat = from_ahardwarebuffer_format(format);
    VkImageCreateInfo imageCreateInfo{};
    imageCreateInfo.sType = VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO;
    imageCreateInfo.pNext = buffer ? &externalCreateInfo : nullptr;
    imageCreateInfo.imageType = VK_IMAGE_TYPE_2D;
    imageCreateInfo.format = vkFormat;
    imageCreateInfo.extent = { static_cast<uint32_t>(width), static_cast<uint32_t>(height), 1 };
    imageCreateInfo.mipLevels = 1;
    imageCreateInfo.arrayLayers = 1;
    imageCreateInfo.samples = VK_SAMPLE_COUNT_1_BIT;
    imageCreateInfo.tiling = VK_IMAGE_TILING_OPTIMAL;
    imageCreateInfo.usage = usage;
    imageCreateInfo.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
    imageCreateInfo.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;

    result = vkCreateImage(device, &imageCreateInfo, nullptr, &texture->image);
    if (result != VK_SUCCESS) {
        printf("Failed to create texture image (fmt=%d usage=0x%x), result %d", vkFormat, usage, result);
        return nullptr;
    }

    VkMemoryRequirements imageMemoryReqs{};
    VkImportAndroidHardwareBufferInfoANDROID importAHB{};
    importAHB.sType = VK_STRUCTURE_TYPE_IMPORT_ANDROID_HARDWARE_BUFFER_INFO_ANDROID;
    importAHB.buffer = buffer;

    VkMemoryDedicatedAllocateInfo dedicatedInfo{};
    dedicatedInfo.sType = VK_STRUCTURE_TYPE_MEMORY_DEDICATED_ALLOCATE_INFO;
    dedicatedInfo.pNext = buffer ? &importAHB : nullptr;
    dedicatedInfo.image = texture->image;

    if (!buffer)
        vkGetImageMemoryRequirements(device, texture->image, &imageMemoryReqs);

    VkMemoryAllocateInfo allocateInfo{};
    allocateInfo.sType = VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO;
    allocateInfo.pNext = &dedicatedInfo;
    allocateInfo.allocationSize = buffer ? ahbProps.allocationSize : imageMemoryReqs.size;
    allocateInfo.memoryTypeIndex = pick_memory_index(physicalDevice, buffer ? ahbProps.memoryTypeBits : imageMemoryReqs.memoryTypeBits);
    if (allocateInfo.memoryTypeIndex == UINT32_MAX) {
        vkDestroyImage(device, texture->image, nullptr);
        return nullptr;
    }

    result = vkAllocateMemory(device, &allocateInfo, nullptr, &texture->memory);
    if (result != VK_SUCCESS) {
        printf("Failed to allocate texture memory, result %d", result);
        vkDestroyImage(device, texture->image, nullptr);
        return nullptr;
    }

    result = vkBindImageMemory(device, texture->image, texture->memory, 0);
    if (result != VK_SUCCESS) {
        printf("Failed to bind texture memory, result %d", result);
        vkFreeMemory(device, texture->memory, nullptr);
        vkDestroyImage(device, texture->image, nullptr);
        return nullptr;
    }

    if (usage & (VK_IMAGE_USAGE_SAMPLED_BIT | VK_IMAGE_USAGE_STORAGE_BIT | VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT)) {
        VkImageViewCreateInfo imageViewCreateInfo{};
        imageViewCreateInfo.sType = VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO;
        imageViewCreateInfo.image = texture->image;
        imageViewCreateInfo.viewType = VK_IMAGE_VIEW_TYPE_2D;
        imageViewCreateInfo.format = vkFormat;
        imageViewCreateInfo.components = componentsMapping;
        imageViewCreateInfo.subresourceRange = subresourceRange;

        result = vkCreateImageView(device, &imageViewCreateInfo, nullptr, &texture->imageView);
        if (result != VK_SUCCESS) {
            printf("Failed to create texture image view, result %d", result);
            vkFreeMemory(device, texture->memory, nullptr);
            vkDestroyImage(device, texture->image, nullptr);
            return nullptr;
        }
    }

    texture->imageLayout = VK_IMAGE_LAYOUT_UNDEFINED;
    texture->pipelineStage = VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT;
    texture->accessFlags = static_cast<VkAccessFlagBits>(0);
    texture->buffer = buffer;
    texture->width = width;
    texture->height = height;
    return texture;
}

void EffectComposer::destroyVulkanTexture(std::unique_ptr<VulkanTexture> texture, bool release) {
    if (!texture) return;

    if (texture->imageView != VK_NULL_HANDLE)
        vkDestroyImageView(device, texture->imageView, nullptr);
    if (texture->image != VK_NULL_HANDLE)
        vkDestroyImage(device, texture->image, nullptr);
    if (texture->memory != VK_NULL_HANDLE)
        vkFreeMemory(device, texture->memory, nullptr);
    if (texture->buffer && release)
        AHardwareBuffer_release(texture->buffer);
}

std::unique_ptr<ComposerTexture> EffectComposer::createComposerTexture(AHardwareBuffer *buffer, int width, int height, bool forceRgbaOutput, bool wantBlitOnly, int outWidth, int outHeight, bool wantUpscaleSets, bool wantRcas) {
    if (!initialized || !buffer || width <= 0 || height <= 0)
        return nullptr;

    if (outWidth <= 0 || outHeight <= 0) {
        outWidth = width;
        outHeight = height;
    }

    auto texture = std::make_unique<ComposerTexture>();
    texture->outWidth = outWidth;
    texture->outHeight = outHeight;
    texture->isUpscale = (outWidth != width || outHeight != height) || wantUpscaleSets;
    texture->hasRcas = wantRcas && texture->isUpscale;

    AHardwareBuffer_Desc srcDesc{};
    AHardwareBuffer_describe(buffer, &srcDesc);

    const int storageFormat = pickStorageAhbFormat(srcDesc.format, forceRgbaOutput);
    VkFormatProperties srcProps{}, dstProps{};
    vkGetPhysicalDeviceFormatProperties(physicalDevice, from_ahardwarebuffer_format(srcDesc.format), &srcProps);
    vkGetPhysicalDeviceFormatProperties(physicalDevice, from_ahardwarebuffer_format(storageFormat), &dstProps);
    texture->canBlit = (srcProps.optimalTilingFeatures & VK_FORMAT_FEATURE_BLIT_SRC_BIT) &&
                       (dstProps.optimalTilingFeatures & VK_FORMAT_FEATURE_BLIT_DST_BIT);
    texture->blitOnly = wantBlitOnly && texture->canBlit && !texture->isUpscale;

    const VkImageUsageFlags baseUsage = texture->blitOnly
        ? VK_IMAGE_USAGE_TRANSFER_SRC_BIT
        : (VK_IMAGE_USAGE_SAMPLED_BIT | (texture->canBlit ? VK_IMAGE_USAGE_TRANSFER_SRC_BIT : 0));
    texture->base = createVulkanTexture(buffer, width, height, srcDesc.format, baseUsage);
    if (!texture->base)
        return nullptr;

    AHardwareBuffer_Desc outDesc = srcDesc;
    outDesc.width = static_cast<uint32_t>(outWidth);
    outDesc.height = static_cast<uint32_t>(outHeight);
    outDesc.stride = 0;
    outDesc.format = storageFormat;
    outDesc.usage &= ~(AHARDWAREBUFFER_USAGE_CPU_READ_MASK | AHARDWAREBUFFER_USAGE_CPU_WRITE_MASK);
    outDesc.usage |= AHARDWAREBUFFER_USAGE_GPU_SAMPLED_IMAGE | AHARDWAREBUFFER_USAGE_GPU_COLOR_OUTPUT;

    const VkImageUsageFlags outUsage = texture->blitOnly
        ? VK_IMAGE_USAGE_TRANSFER_DST_BIT
        : (VK_IMAGE_USAGE_STORAGE_BIT | (texture->canBlit ? VK_IMAGE_USAGE_TRANSFER_DST_BIT : 0));
    for (size_t i = 0; i < texture->output.size(); i++) {
        AHardwareBuffer *hardwareBuffer = nullptr;
        int res = AHardwareBuffer_allocate(&outDesc, &hardwareBuffer);
        if (res != 0 || !hardwareBuffer) {
            AHardwareBuffer_Desc fallbackDesc = outDesc;
            fallbackDesc.usage = (srcDesc.usage & ~(AHARDWAREBUFFER_USAGE_CPU_READ_MASK | AHARDWAREBUFFER_USAGE_CPU_WRITE_MASK))
                | AHARDWAREBUFFER_USAGE_GPU_SAMPLED_IMAGE | AHARDWAREBUFFER_USAGE_GPU_COLOR_OUTPUT;
            fallbackDesc.stride = 0;
            res = AHardwareBuffer_allocate(&fallbackDesc, &hardwareBuffer);
            if (res != 0 || !hardwareBuffer) {
                printf("Failed to allocate destination AHardwareBuffer, result %d", res);
                destroyComposerTexture(std::move(texture));
                return nullptr;
            }
        }

        texture->output[i] = createVulkanTexture(hardwareBuffer, outWidth, outHeight, storageFormat, outUsage);
        if (!texture->output[i]) {
            AHardwareBuffer_release(hardwareBuffer);
            destroyComposerTexture(std::move(texture));
            return nullptr;
        }
    }

    if (!texture->blitOnly) {
        for (size_t i = 0; i < texture->staging.size(); i++) {
            texture->staging[i] = createVulkanTexture(nullptr, width, height, storageFormat, VK_IMAGE_USAGE_SAMPLED_BIT | VK_IMAGE_USAGE_STORAGE_BIT);
            if (!texture->staging[i]) {
                destroyComposerTexture(std::move(texture));
                return nullptr;
            }
        }

        for (size_t i = 0; i < texture->stagingSets.size(); i++) {
            auto *descriptorPool = poolsBuffer.findFreePool(device);
            VkDescriptorSetAllocateInfo allocInfo{};
            allocInfo.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO;
            allocInfo.descriptorPool = descriptorPool->handle;
            allocInfo.descriptorSetCount = 1;
            allocInfo.pSetLayouts = &descriptorSetLayout;

            if (vkAllocateDescriptorSets(device, &allocInfo, &texture->stagingSets[i]) != VK_SUCCESS) {
                destroyComposerTexture(std::move(texture));
                return nullptr;
            }
            poolsBuffer.addDescriptorBinding(texture->stagingSets[i], descriptorPool);
        }

        for (size_t i = 0; i < texture->outputSets.size(); i++) {
            auto *descriptorPool = poolsBuffer.findFreePool(device);
            VkDescriptorSetAllocateInfo allocInfo{};
            allocInfo.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO;
            allocInfo.descriptorPool = descriptorPool->handle;
            allocInfo.descriptorSetCount = 1;
            allocInfo.pSetLayouts = &descriptorSetLayout;

            if (vkAllocateDescriptorSets(device, &allocInfo, &texture->outputSets[i]) != VK_SUCCESS) {
                destroyComposerTexture(std::move(texture));
                return nullptr;
            }
            poolsBuffer.addDescriptorBinding(texture->outputSets[i], descriptorPool);
        }

        std::array<std::pair<VulkanTexture *, VulkanTexture *>, 4> stagingPairs = {{
            {texture->base.get(), texture->staging[0].get()},
            {texture->base.get(), texture->staging[1].get()},
            {texture->staging[0].get(), texture->staging[1].get()},
            {texture->staging[1].get(), texture->staging[0].get()}
        }};

        for (size_t index = 0; index < stagingPairs.size(); index++) {
            auto *src = stagingPairs[index].first;
            auto *dst = stagingPairs[index].second;
            VkDescriptorSet descriptorSet = texture->stagingSets[index];

            VkDescriptorImageInfo srcImageInfo{};
            srcImageInfo.imageView = src->imageView;
            srcImageInfo.imageLayout = src == texture->base.get() ? VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL : VK_IMAGE_LAYOUT_GENERAL;

            VkDescriptorImageInfo dstImageInfo{};
            dstImageInfo.imageView = dst->imageView;
            dstImageInfo.imageLayout = VK_IMAGE_LAYOUT_GENERAL;

            VkWriteDescriptorSet descWrites[2]{};
            descWrites[0].sType = VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET;
            descWrites[0].dstSet = descriptorSet;
            descWrites[0].dstBinding = 0;
            descWrites[0].descriptorCount = 1;
            descWrites[0].descriptorType = VK_DESCRIPTOR_TYPE_SAMPLED_IMAGE;
            descWrites[0].pImageInfo = &srcImageInfo;

            descWrites[1].sType = VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET;
            descWrites[1].dstSet = descriptorSet;
            descWrites[1].dstBinding = 1;
            descWrites[1].descriptorCount = 1;
            descWrites[1].descriptorType = VK_DESCRIPTOR_TYPE_STORAGE_IMAGE;
            descWrites[1].pImageInfo = &dstImageInfo;

            vkUpdateDescriptorSets(device, 2, descWrites, 0, nullptr);
            auto *pool = poolsBuffer.getPoolForSet(descriptorSet);
            pool->addImageBind(descriptorSet, src->image);
            pool->addImageBind(descriptorSet, dst->image);
        }

        std::array<std::pair<VulkanTexture *, VulkanTexture *>, 6> outputPairs = {{
            {texture->base.get(), texture->output[0].get()},
            {texture->base.get(), texture->output[1].get()},
            {texture->staging[0].get(), texture->output[0].get()},
            {texture->staging[0].get(), texture->output[1].get()},
            {texture->staging[1].get(), texture->output[0].get()},
            {texture->staging[1].get(), texture->output[1].get()}
        }};

        for (size_t index = 0; index < outputPairs.size(); index++) {
            auto *src = outputPairs[index].first;
            auto *dst = outputPairs[index].second;
            VkDescriptorSet descriptorSet = texture->outputSets[index];

            VkDescriptorImageInfo srcImageInfo{};
            srcImageInfo.imageView = src->imageView;
            srcImageInfo.imageLayout = src == texture->base.get() ? VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL : VK_IMAGE_LAYOUT_GENERAL;

            VkDescriptorImageInfo dstImageInfo{};
            dstImageInfo.imageView = dst->imageView;
            dstImageInfo.imageLayout = VK_IMAGE_LAYOUT_GENERAL;

            VkWriteDescriptorSet descWrites[2]{};
            descWrites[0].sType = VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET;
            descWrites[0].dstSet = descriptorSet;
            descWrites[0].dstBinding = 0;
            descWrites[0].descriptorCount = 1;
            descWrites[0].descriptorType = VK_DESCRIPTOR_TYPE_SAMPLED_IMAGE;
            descWrites[0].pImageInfo = &srcImageInfo;

            descWrites[1].sType = VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET;
            descWrites[1].dstSet = descriptorSet;
            descWrites[1].dstBinding = 1;
            descWrites[1].descriptorCount = 1;
            descWrites[1].descriptorType = VK_DESCRIPTOR_TYPE_STORAGE_IMAGE;
            descWrites[1].pImageInfo = &dstImageInfo;

            vkUpdateDescriptorSets(device, 2, descWrites, 0, nullptr);
            auto *pool = poolsBuffer.getPoolForSet(descriptorSet);
            pool->addImageBind(descriptorSet, src->image);
            pool->addImageBind(descriptorSet, dst->image);
        }

        if (texture->isUpscale && upscaleDescriptorSetLayout != VK_NULL_HANDLE) {
            if (texture->hasRcas) {
                texture->rcasIntermediate = createVulkanTexture(
                    nullptr, outWidth, outHeight, storageFormat,
                    VK_IMAGE_USAGE_SAMPLED_BIT | VK_IMAGE_USAGE_STORAGE_BIT);
                if (!texture->rcasIntermediate) {
                    destroyComposerTexture(std::move(texture));
                    return nullptr;
                }
            }
            const uint32_t totalSets = texture->hasRcas ? 11u : 6u;
            VkDescriptorPoolSize poolSizes[2]{
                {VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, totalSets},
                {VK_DESCRIPTOR_TYPE_STORAGE_IMAGE, totalSets}
            };
            VkDescriptorPoolCreateInfo poolInfo{};
            poolInfo.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO;
            poolInfo.maxSets = totalSets;
            poolInfo.poolSizeCount = 2;
            poolInfo.pPoolSizes = poolSizes;
            if (vkCreateDescriptorPool(device, &poolInfo, nullptr, &texture->upscalePool) != VK_SUCCESS) {
                destroyComposerTexture(std::move(texture));
                return nullptr;
            }
            auto writePair = [&](VkDescriptorSet &outSet, VulkanTexture *src, VulkanTexture *dst) -> bool {
                VkDescriptorSetAllocateInfo allocInfo{};
                allocInfo.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO;
                allocInfo.descriptorPool = texture->upscalePool;
                allocInfo.descriptorSetCount = 1;
                allocInfo.pSetLayouts = &upscaleDescriptorSetLayout;
                if (vkAllocateDescriptorSets(device, &allocInfo, &outSet) != VK_SUCCESS) {
                    return false;
                }
                VkDescriptorImageInfo srcInfo{upscaleSampler, src->imageView,
                    src == texture->base.get() ? VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL : VK_IMAGE_LAYOUT_GENERAL};
                VkDescriptorImageInfo dstInfo{VK_NULL_HANDLE, dst->imageView, VK_IMAGE_LAYOUT_GENERAL};
                VkWriteDescriptorSet writes[2]{};
                writes[0].sType = VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET;
                writes[0].dstSet = outSet;
                writes[0].dstBinding = 0;
                writes[0].descriptorCount = 1;
                writes[0].descriptorType = VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER;
                writes[0].pImageInfo = &srcInfo;
                writes[1].sType = VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET;
                writes[1].dstSet = outSet;
                writes[1].dstBinding = 1;
                writes[1].descriptorCount = 1;
                writes[1].descriptorType = VK_DESCRIPTOR_TYPE_STORAGE_IMAGE;
                writes[1].pImageInfo = &dstInfo;
                vkUpdateDescriptorSets(device, 2, writes, 0, nullptr);
                return true;
            };
            for (size_t index = 0; index < outputPairs.size(); index++) {
                if (!writePair(texture->upscaleOutputSets[index], outputPairs[index].first, outputPairs[index].second)) {
                    destroyComposerTexture(std::move(texture));
                    return nullptr;
                }
            }
            if (texture->hasRcas) {
                VulkanTexture *srcs[3] = {
                    texture->base.get(), texture->staging[0].get(), texture->staging[1].get()
                };
                for (size_t i = 0; i < 3; i++) {
                    if (!writePair(texture->rcasInputSets[i], srcs[i], texture->rcasIntermediate.get())) {
                        destroyComposerTexture(std::move(texture));
                        return nullptr;
                    }
                }
                for (size_t i = 0; i < 2; i++) {
                    if (!writePair(texture->rcasOutputSets[i], texture->rcasIntermediate.get(), texture->output[i].get())) {
                        destroyComposerTexture(std::move(texture));
                        return nullptr;
                    }
                }
            }
        }
    }

    if (texture->ring.init(device, commandPool) != VK_SUCCESS) {
        destroyComposerTexture(std::move(texture));
        return nullptr;
    }

    return texture;
}

std::unique_ptr<ComposerTexture> EffectComposer::createComposerTexture(AHardwareBuffer *buffer, int width, int height, EGLRenderer *renderer) {
    auto composerTexture = createComposerTexture(buffer, width, height);
    if (!composerTexture)
        return nullptr;

    for (size_t i = 0; i < composerTexture->output.size(); i++) {
        auto *vulkanTexture = composerTexture->output[i].get();
        auto glTexture = renderer->allocateTextureDirect(vulkanTexture->buffer);
        if (!glTexture) {
            destroyComposerTexture(std::move(composerTexture), renderer);
            return nullptr;
        }
        composerTexture->glTextureMap[vulkanTexture] = std::move(glTexture);
    }

    return composerTexture;
}

void EffectComposer::destroyComposerTexture(std::unique_ptr<ComposerTexture> composerTexture) {
    if (!composerTexture || !initialized)
        return;

    composerTexture->ring.waitPending(device);

    if (composerTexture->upscalePool != VK_NULL_HANDLE) {
        vkDestroyDescriptorPool(device, composerTexture->upscalePool, nullptr);
        composerTexture->upscalePool = VK_NULL_HANDLE;
        composerTexture->upscaleOutputSets.fill(VK_NULL_HANDLE);
        composerTexture->rcasInputSets.fill(VK_NULL_HANDLE);
        composerTexture->rcasOutputSets.fill(VK_NULL_HANDLE);
    }
    if (composerTexture->rcasIntermediate) {
        destroyVulkanTexture(std::move(composerTexture->rcasIntermediate), false);
    }

    for (size_t i = 0; i < composerTexture->outputSets.size(); i++) {
        VkDescriptorSet descriptorSet = composerTexture->outputSets[i];
        if (!descriptorSet) continue;
        if (auto *descriptorPool = poolsBuffer.getPoolForSet(descriptorSet)) {
            descriptorPool->removeBindings(descriptorSet);
            poolsBuffer.removeDescriptorBinding(descriptorSet);
            vkFreeDescriptorSets(device, descriptorPool->handle, 1, &descriptorSet);
        }
    }

    for (size_t i = 0; i < composerTexture->output.size(); i++)
        destroyVulkanTexture(std::move(composerTexture->output[i]), true);

    for (size_t i = 0; i < composerTexture->stagingSets.size(); i++) {
        VkDescriptorSet descriptorSet = composerTexture->stagingSets[i];
        if (!descriptorSet) continue;
        if (auto *descriptorPool = poolsBuffer.getPoolForSet(descriptorSet)) {
            descriptorPool->removeBindings(descriptorSet);
            poolsBuffer.removeDescriptorBinding(descriptorSet);
            vkFreeDescriptorSets(device, descriptorPool->handle, 1, &descriptorSet);
        }
    }

    for (size_t i = 0; i < composerTexture->staging.size(); i++)
        destroyVulkanTexture(std::move(composerTexture->staging[i]), false);

    destroyVulkanTexture(std::move(composerTexture->base), false);
    composerTexture->ring.destroy(device, commandPool);
}

void EffectComposer::destroyComposerTexture(std::unique_ptr<ComposerTexture> composerTexture, EGLRenderer *renderer) {
    if (!composerTexture) return;
    for (size_t i = 0; i < composerTexture->output.size(); i++) {
        auto *vulkanTexture = composerTexture->output[i].get();
        auto it = composerTexture->glTextureMap.find(vulkanTexture);
        if (it == composerTexture->glTextureMap.end()) continue;
        renderer->destroyTexture(std::move(it->second));
    }
    composerTexture->glTextureMap.clear();
    destroyComposerTexture(std::move(composerTexture));
}

bool EffectComposer::isSuitableForColorSwapLocked(Drawable *drawable) const {
    if (!initialized || !drawable) return false;
    if (!xserver || !xserver->isDisplayX()) return false;
    const int rootFormat = (windowManager && windowManager->getRootWindow() && windowManager->getRootWindow()->drawable)
        ? windowManager->getRootWindow()->drawable->format
        : AHARDWAREBUFFER_FORMAT_R8G8B8A8_UNORM;
    return (colorSwapEnabled && !drawable->isDirectContent && !drawable->isDisplayX) ||
           (drawable->format != 0 && rootFormat != drawable->format && !drawable->isDisplayX);
}

bool EffectComposer::isAnyEffectEnabledLocked() const {
    if (!initialized) return false;
    return effects.size() > 1 || (tonemapEffect && tonemapParams.isActive()) || isUpscalerMode(upscalerMode);
}

bool EffectComposer::isSuitableForColorSwap(Drawable *drawable) {
    std::lock_guard<std::mutex> lock(effectMutex);
    return isSuitableForColorSwapLocked(drawable);
}

bool EffectComposer::isAnyEffectEnabled() {
    std::lock_guard<std::mutex> lock(effectMutex);
    return isAnyEffectEnabledLocked();
}

void EffectComposer::updateFastBypassLocked() {
    const bool active = initialized && (colorSwapEnabled || effects.size() > 1 ||
                        (tonemapEffect && tonemapParams.isActive()) || isUpscalerMode(upscalerMode));
    fastBypass.store(!active, std::memory_order_release);
}

Effect *EffectComposer::getUpscaleEffectLocked(int mode) {
    if (!initialized || upscaleDescriptorSetLayout == VK_NULL_HANDLE) return nullptr;
    std::unique_ptr<Effect> *slot = nullptr;
    if (mode == 2) slot = &upscaleSgsrEffect;
    else if (mode == 3) slot = &upscaleFsrEffect;
    else if (mode == 4) slot = &upscaleLanczosEffect;
    else if (mode == 6) slot = &upscaleLsrEffect;
    else if (mode == 100) slot = &upscaleFsrRcasEffect;
    else return nullptr;
    if (!*slot) {
        auto fx = std::make_unique<UpscaleEffect>(this, mode);
        if (fx->create() != VK_SUCCESS) return nullptr;
        *slot = std::move(fx);
    }
    static_cast<UpscaleEffect *>(slot->get())->setSharpness(upscalerSharpness);
    return slot->get();
}

std::pair<VulkanTexture *, int> EffectComposer::apply(Drawable *drawable, int syncFd, int dstWidth, int dstHeight, bool skipUpscale) {
    if (!drawable || !drawable->ahb)
        return {nullptr, -1};
    // Lock-free fast bypass for normal RGBA frames when no effects/tonemap/colorSwap/upscaler are active.
    if (fastBypass.load(std::memory_order_acquire) && drawable->format != HAL_PIXEL_FORMAT_BGRA_8888 &&
        (drawable->format == 0 || drawable->format == AHARDWAREBUFFER_FORMAT_R8G8B8A8_UNORM ||
         drawable->format == AHARDWAREBUFFER_FORMAT_R8G8B8X8_UNORM)) {
        return {nullptr, -1};
    }

    std::lock_guard<std::mutex> lock(effectMutex);
    if (!initialized || !drawable || !drawable->ahb)
        return {nullptr, -1};

    const bool isColorSwap = isSuitableForColorSwapLocked(drawable);
    const bool hasTonemap = tonemapEffect && tonemapParams.isActive();
    const bool isDisplayXBgra = drawable->isDisplayX && drawable->format == HAL_PIXEL_FORMAT_BGRA_8888;
    const bool wantUpscale = !skipUpscale &&
                             isUpscalerMode(upscalerMode) &&
                             dstWidth > 0 && dstHeight > 0 &&
                             dstWidth >= drawable->width && dstHeight >= drawable->height;
    const bool isSameSize = (dstWidth == drawable->width && dstHeight == drawable->height);
    const bool fsrRcasOnly = (wantUpscale && upscalerMode == 3 && isSameSize);
    Effect *upscaler = wantUpscale ? getUpscaleEffectLocked(fsrRcasOnly ? 100 : upscalerMode) : nullptr;
    const bool doUpscale = (upscaler != nullptr);
    Effect *rcasEffect = (doUpscale && upscalerMode == 3 && !fsrRcasOnly) ? getUpscaleEffectLocked(100) : nullptr;
    const bool doTwoPassFsr = (rcasEffect != nullptr);
    const int targetOutW = doUpscale ? dstWidth : drawable->width;
    const int targetOutH = doUpscale ? dstHeight : drawable->height;

    std::array<Effect *, 32> chain{};
    size_t chainCount = 0;
    auto push = [&](Effect *fx) {
        if (fx && chainCount < chain.size()) chain[chainCount++] = fx;
    };
    if (isColorSwap && !effects.empty())
        push(effects[0].get());
    for (size_t i = 1; i < effects.size(); i++)
        push(effects[i].get());
    if (hasTonemap)
        push(tonemapEffect.get());
    if (doUpscale)
        push(upscaler);
    if (doTwoPassFsr)
        push(rcasEffect);

    // Never hand a raw HAL_PIXEL_FORMAT_BGRA_8888 AHardwareBuffer to SurfaceFlinger
    // on DisplayX (avoids Android 16 / GL Sky crashes). When an effect or tonemap is
    // already active, it samples BGRA -> logical RGBA and writes an RGBA8 output AHB
    // with zero extra pass; otherwise run the single copy_rgba compute shader.
    if (isDisplayXBgra && chainCount == 0 && copyRgbaEffect)
        push(copyRgbaEffect.get());

    if (chainCount == 0)
        return {nullptr, -1};

    const bool wantBlitOnly = (chainCount == 1 && chain[0] == copyRgbaEffect.get());

    if (!drawable->composerTexture) {
        drawable->composerTexture = createComposerTexture(drawable->ahb, drawable->width, drawable->height, isDisplayXBgra, wantBlitOnly, targetOutW, targetOutH, doUpscale, doTwoPassFsr);
        if (!drawable->composerTexture) return {nullptr, -1};
        drawable->composerTexture->sizeChanged = false;
    } else {
        const bool modeMismatch = (drawable->composerTexture->blitOnly && !wantBlitOnly) ||
                                  (!drawable->composerTexture->blitOnly && wantBlitOnly && drawable->composerTexture->canBlit) ||
                                  (doUpscale && !drawable->composerTexture->isUpscale) ||
                                  (doTwoPassFsr && !drawable->composerTexture->hasRcas);
        const bool outSizeMismatch = drawable->composerTexture->outWidth != targetOutW ||
                                     drawable->composerTexture->outHeight != targetOutH;
        if (drawable->composerTexture->sizeChanged || modeMismatch || outSizeMismatch) {
            destroyComposerTexture(std::move(drawable->composerTexture));
            drawable->composerTexture = createComposerTexture(drawable->ahb, drawable->width, drawable->height, isDisplayXBgra, wantBlitOnly, targetOutW, targetOutH, doUpscale, doTwoPassFsr);
            if (!drawable->composerTexture) return {nullptr, -1};
            drawable->composerTexture->sizeChanged = false;
        }
    }

    auto &composerTexture = drawable->composerTexture;
    VkFence fence = composerTexture->ring.getFence();
    VkCommandBuffer commandBuffer = composerTexture->ring.getCommandBuffer();
    VkSemaphore waitSemaphore = composerTexture->ring.getWaitSemaphore();
    VkSemaphore signalSemaphore = composerTexture->ring.getSignalSemaphore();

    vkWaitForFences(device, 1, &fence, VK_TRUE, UINT64_MAX);
    vkResetFences(device, 1, &fence);
    vkResetCommandBuffer(commandBuffer, 0);

    VkCommandBufferBeginInfo beginInfo{};
    beginInfo.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO;
    beginInfo.flags = VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT;
    vkBeginCommandBuffer(commandBuffer, &beginInfo);

    VulkanTexture *srcTexture = composerTexture->base.get();
    VulkanTexture *dstTexture = nullptr;

    const bool blitOnly = composerTexture->blitOnly;
    if (blitOnly) {
        dstTexture = composerTexture->getOutput();
        srcTexture->transition(
            commandBuffer,
            VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
            VK_PIPELINE_STAGE_TRANSFER_BIT,
            VK_ACCESS_TRANSFER_READ_BIT);
        dstTexture->transition(
            commandBuffer,
            VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
            VK_PIPELINE_STAGE_TRANSFER_BIT,
            VK_ACCESS_TRANSFER_WRITE_BIT);
        VkImageBlit blit{};
        blit.srcSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1};
        blit.srcOffsets[1] = {srcTexture->width, srcTexture->height, 1};
        blit.dstSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1};
        blit.dstOffsets[1] = {dstTexture->width, dstTexture->height, 1};
        vkCmdBlitImage(commandBuffer,
                       srcTexture->image, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                       dstTexture->image, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
                       1, &blit, VK_FILTER_NEAREST);
    } else {
        for (size_t i = 0; i < chainCount; i++) {
            const bool isLast = (i == chainCount - 1);
            VkDescriptorSet descriptorSet = VK_NULL_HANDLE;
            if (doTwoPassFsr && chain[i] == upscaler) {
                const size_t srcIdx = (srcTexture == composerTexture->base.get()) ? 0u
                                    : (srcTexture == composerTexture->staging[0].get()) ? 1u : 2u;
                descriptorSet = composerTexture->rcasInputSets[srcIdx];
                dstTexture = composerTexture->rcasIntermediate.get();
            } else if (doTwoPassFsr && chain[i] == rcasEffect) {
                const uint32_t outIdx = composerTexture->currentOutput;
                descriptorSet = composerTexture->rcasOutputSets[outIdx];
                dstTexture = composerTexture->getOutput();
            } else {
                descriptorSet = isLast
                    ? (chain[i] == upscaler ? composerTexture->getUpscaleOutputSet(srcTexture)
                                            : composerTexture->getOutputSet(srcTexture))
                    : composerTexture->getStagingSet(srcTexture);
                dstTexture = isLast
                    ? composerTexture->getOutput()
                    : composerTexture->getStaging();
            }

            srcTexture->transition(
                commandBuffer,
                srcTexture == composerTexture->base.get() ? VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL : VK_IMAGE_LAYOUT_GENERAL,
                VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT,
                VK_ACCESS_SHADER_READ_BIT);
            dstTexture->transition(
                commandBuffer,
                VK_IMAGE_LAYOUT_GENERAL,
                VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT,
                VK_ACCESS_SHADER_WRITE_BIT);

            chain[i]->apply(commandBuffer, srcTexture, dstTexture, descriptorSet);
            srcTexture = dstTexture;
        }
    }

    vkEndCommandBuffer(commandBuffer);

    bool importedSync = false;
    if (syncFd > -1 && dispatchTable.ImportSemaphoreFdKHR) {
        VkImportSemaphoreFdInfoKHR importInfo{};
        importInfo.sType = VK_STRUCTURE_TYPE_IMPORT_SEMAPHORE_FD_INFO_KHR;
        importInfo.semaphore = waitSemaphore;
        importInfo.flags = VK_SEMAPHORE_IMPORT_TEMPORARY_BIT;
        importInfo.handleType = VK_EXTERNAL_SEMAPHORE_HANDLE_TYPE_SYNC_FD_BIT;
        importInfo.fd = syncFd;
        importedSync = (dispatchTable.ImportSemaphoreFdKHR(device, &importInfo) == VK_SUCCESS);
    }

    VkPipelineStageFlags waitStage = VK_PIPELINE_STAGE_ALL_COMMANDS_BIT;
    VkSubmitInfo submitInfo{};
    submitInfo.sType = VK_STRUCTURE_TYPE_SUBMIT_INFO;
    submitInfo.waitSemaphoreCount = importedSync ? 1 : 0;
    submitInfo.pWaitSemaphores = importedSync ? &waitSemaphore : nullptr;
    submitInfo.pWaitDstStageMask = importedSync ? &waitStage : nullptr;
    submitInfo.commandBufferCount = 1;
    submitInfo.pCommandBuffers = &commandBuffer;
    submitInfo.signalSemaphoreCount = 1;
    submitInfo.pSignalSemaphores = &signalSemaphore;

    vkQueueSubmit(queue, 1, &submitInfo, fence);

    int outFd = -1;
    if (dispatchTable.GetSemaphoreFdKHR) {
        VkSemaphoreGetFdInfoKHR fdInfo{};
        fdInfo.sType = VK_STRUCTURE_TYPE_SEMAPHORE_GET_FD_INFO_KHR;
        fdInfo.semaphore = signalSemaphore;
        fdInfo.handleType = VK_EXTERNAL_SEMAPHORE_HANDLE_TYPE_SYNC_FD_BIT;
        dispatchTable.GetSemaphoreFdKHR(device, &fdInfo, &outFd);
    }

    composerTexture->ring.next();
    return {dstTexture, outFd};
}

std::pair<GLTexture *, int> EffectComposer::apply(Drawable *drawable, EGLRenderer *renderer) {
    if (!drawable || !drawable->ahb || !renderer)
        return {nullptr, -1};
    if (fastBypass.load(std::memory_order_acquire) && drawable->format == 0)
        return {nullptr, -1};

    std::lock_guard<std::mutex> lock(effectMutex);
    if (!initialized || !drawable || !drawable->ahb || !renderer)
        return {nullptr, -1};

    const bool isColorSwap = isSuitableForColorSwapLocked(drawable);
    const bool hasTonemap = tonemapEffect && tonemapParams.isActive();

    std::array<Effect *, 32> chain{};
    size_t chainCount = 0;
    auto push = [&](Effect *fx) {
        if (fx && chainCount < chain.size()) chain[chainCount++] = fx;
    };
    if (isColorSwap && !effects.empty())
        push(effects[0].get());
    for (size_t i = 1; i < effects.size(); i++)
        push(effects[i].get());
    if (hasTonemap)
        push(tonemapEffect.get());

    if (chainCount == 0)
        return {nullptr, -1};

    if (!drawable->composerTexture) {
        drawable->composerTexture = createComposerTexture(drawable->ahb, drawable->width, drawable->height, renderer);
        if (!drawable->composerTexture) return {nullptr, -1};
        drawable->composerTexture->sizeChanged = false;
    } else if (drawable->composerTexture->sizeChanged) {
        destroyComposerTexture(std::move(drawable->composerTexture), renderer);
        drawable->composerTexture = createComposerTexture(drawable->ahb, drawable->width, drawable->height, renderer);
        if (!drawable->composerTexture) return {nullptr, -1};
        drawable->composerTexture->sizeChanged = false;
    }

    auto &composerTexture = drawable->composerTexture;
    VkFence fence = composerTexture->ring.getFence();
    VkCommandBuffer commandBuffer = composerTexture->ring.getCommandBuffer();
    VkSemaphore signalSemaphore = composerTexture->ring.getSignalSemaphore();

    vkWaitForFences(device, 1, &fence, VK_TRUE, UINT64_MAX);
    vkResetFences(device, 1, &fence);
    vkResetCommandBuffer(commandBuffer, 0);

    VkCommandBufferBeginInfo beginInfo{};
    beginInfo.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO;
    beginInfo.flags = VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT;
    vkBeginCommandBuffer(commandBuffer, &beginInfo);

    VulkanTexture *srcTexture = composerTexture->base.get();
    VulkanTexture *dstTexture = nullptr;

    for (size_t i = 0; i < chainCount; i++) {
        const bool isLast = (i == chainCount - 1);
        VkDescriptorSet descriptorSet = isLast
            ? composerTexture->getOutputSet(srcTexture)
            : composerTexture->getStagingSet(srcTexture);
        dstTexture = isLast
            ? composerTexture->getOutput()
            : composerTexture->getStaging();

        srcTexture->transition(
            commandBuffer,
            srcTexture == composerTexture->base.get() ? VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL : VK_IMAGE_LAYOUT_GENERAL,
            VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT,
            VK_ACCESS_SHADER_READ_BIT);
        dstTexture->transition(
            commandBuffer,
            VK_IMAGE_LAYOUT_GENERAL,
            VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT,
            VK_ACCESS_SHADER_WRITE_BIT);

        chain[i]->apply(commandBuffer, srcTexture, dstTexture, descriptorSet);
        srcTexture = dstTexture;
    }

    vkEndCommandBuffer(commandBuffer);

    VkSubmitInfo submitInfo{};
    submitInfo.sType = VK_STRUCTURE_TYPE_SUBMIT_INFO;
    submitInfo.commandBufferCount = 1;
    submitInfo.pCommandBuffers = &commandBuffer;
    submitInfo.signalSemaphoreCount = 1;
    submitInfo.pSignalSemaphores = &signalSemaphore;

    vkQueueSubmit(queue, 1, &submitInfo, fence);

    int outFd = -1;
    if (dispatchTable.GetSemaphoreFdKHR) {
        VkSemaphoreGetFdInfoKHR fdInfo{};
        fdInfo.sType = VK_STRUCTURE_TYPE_SEMAPHORE_GET_FD_INFO_KHR;
        fdInfo.semaphore = signalSemaphore;
        fdInfo.handleType = VK_EXTERNAL_SEMAPHORE_HANDLE_TYPE_SYNC_FD_BIT;
        dispatchTable.GetSemaphoreFdKHR(device, &fdInfo, &outFd);
    }

    composerTexture->ring.next();
    auto it = composerTexture->glTextureMap.find(dstTexture);
    return {it != composerTexture->glTextureMap.end() ? it->second.get() : nullptr, outFd};
}

static int postFXIdForName(const std::string& name) {
    if (name == "dls") return 1;
    if (name == "natural") return 4;
    if (name == "vibrance") return 5;
    if (name == "curves") return 6;
    if (name == "technicolor") return 8;
    if (name == "levels") return 9;
    if (name == "cinematic") return 11;
    if (name == "competitive") return 13;
    if (name == "arcade") return 16;
    return 0;
}

void EffectComposer::initializeEffectsLocked(const std::vector<std::string>& names) {
    for (const auto& name : names) {
        std::unique_ptr<Effect> fx;
        if (name == "crt") fx = std::make_unique<CRTEffect>(this);
        else if (name == "anime") fx = std::make_unique<AnimeEffect>(this);
        else if (name == "hdr") fx = std::make_unique<HDREffect>(this);
        else if (name == "vivid") fx = std::make_unique<VividEffect>(this);
        else if (name == "filmic") fx = std::make_unique<FilmicEffect>(this);
        else if (name == "gameclarity") fx = std::make_unique<GameClarityEffect>(this);
        else if (const int id = postFXIdForName(name); id != 0)
            fx = std::make_unique<PostFXEffect>(this, id, 0.55f);
        if (fx && fx->create() == VK_SUCCESS) {
            printf("Adding %s pipeline", name.c_str());
            effects.push_back(std::move(fx));
        }
    }
}

std::vector<std::string> EffectComposer::parseScreenEffects(const std::string& effectsList) {
    std::vector<std::string> out;
    std::stringstream ss(effectsList);
    std::string item;
    while (std::getline(ss, item, ';')) {
        if (!item.empty()) out.push_back(item);
    }
    return out;
}

void EffectComposer::setColorSwapEnabled(bool enabled) {
    std::lock_guard<std::mutex> lock(effectMutex);
    colorSwapEnabled = enabled;
    updateFastBypassLocked();
}

void EffectComposer::setEffects(const std::string& effectsList) {
    std::lock_guard<std::mutex> lock(effectMutex);
    if (!initialized) return;
    vkDeviceWaitIdle(device);
    if (effects.size() > 1)
        effects.erase(effects.begin() + 1, effects.end());
    initializeEffectsLocked(parseScreenEffects(effectsList));
    updateFastBypassLocked();
}

void EffectComposer::setTonemap(int curve, float brightness, float exposure, float contrast, float saturation, float gamma) {
    std::lock_guard<std::mutex> lock(effectMutex);
    tonemapParams.curve = curve;
    tonemapParams.brightness = brightness;
    tonemapParams.exposure = exposure;
    tonemapParams.contrast = contrast;
    tonemapParams.saturation = saturation;
    tonemapParams.gamma = gamma;
    updateFastBypassLocked();
}

void EffectComposer::setSoftStretch(bool enabled) {
    std::lock_guard<std::mutex> lock(effectMutex);
    tonemapParams.softStretch = enabled ? 0.5f : 0.0f;
    updateFastBypassLocked();
}

void EffectComposer::setUpscaler(int mode, float sharpness) {
    std::lock_guard<std::mutex> lock(effectMutex);
    upscalerMode = isUpscalerMode(mode) ? mode : 0;
    upscalerSharpness = std::clamp(sharpness, 0.0f, 1.0f);
    updateFastBypassLocked();
}

int EffectComposer::getUpscalerMode() const {
    std::lock_guard<std::mutex> lock(effectMutex);
    return upscalerMode;
}

float EffectComposer::getUpscalerSharpness() const {
    std::lock_guard<std::mutex> lock(effectMutex);
    return upscalerSharpness;
}

void EffectComposer::init(JNIXServer *xServer, WindowManager *wm) {
    std::lock_guard<std::mutex> lock(effectMutex);
    if (initialized) return;
    this->xserver = xServer;
    this->windowManager = wm;

    if (createInstance() != VK_SUCCESS) return;
    if (pickPhysicalDevice() != VK_SUCCESS) return;
    if (createDevice() != VK_SUCCESS) return;

    auto colorSwapEffect = std::make_unique<ColorSwapEffect>(this);
    if (colorSwapEffect->create() != VK_SUCCESS) {
        printf("Failed to create ColorSwapEffect pipeline");
        return;
    }
    effects.push_back(std::move(colorSwapEffect));

    auto copyEffect = std::make_unique<CopyRGBAEffect>(this);
    if (copyEffect->create() == VK_SUCCESS) {
        copyRgbaEffect = std::move(copyEffect);
    }

    auto tmEffect = std::make_unique<TonemapEffect>(this);
    if (tmEffect->create() == VK_SUCCESS) {
        tonemapEffect = std::move(tmEffect);
    }

    initialized = true;
    updateFastBypassLocked();
}

void EffectComposer::shutdown() {
    std::lock_guard<std::mutex> lock(effectMutex);
    if (!initialized) return;
    vkDeviceWaitIdle(device);
    upscaleLsrEffect.reset();
    upscaleLanczosEffect.reset();
    upscaleFsrEffect.reset();
    upscaleFsrRcasEffect.reset();
    upscaleSgsrEffect.reset();
    tonemapEffect.reset();
    copyRgbaEffect.reset();
    effects.clear();
    poolsBuffer.clear(device);
    if (upscaleDescriptorSetLayout != VK_NULL_HANDLE) {
        vkDestroyDescriptorSetLayout(device, upscaleDescriptorSetLayout, nullptr);
        upscaleDescriptorSetLayout = VK_NULL_HANDLE;
    }
    if (upscaleSampler != VK_NULL_HANDLE) {
        vkDestroySampler(device, upscaleSampler, nullptr);
        upscaleSampler = VK_NULL_HANDLE;
    }
    if (descriptorSetLayout != VK_NULL_HANDLE) {
        vkDestroyDescriptorSetLayout(device, descriptorSetLayout, nullptr);
        descriptorSetLayout = VK_NULL_HANDLE;
    }
    if (commandPool != VK_NULL_HANDLE) {
        vkDestroyCommandPool(device, commandPool, nullptr);
        commandPool = VK_NULL_HANDLE;
    }
    if (device != VK_NULL_HANDLE) {
        vkDestroyDevice(device, nullptr);
        device = VK_NULL_HANDLE;
    }
    if (instance != VK_NULL_HANDLE) {
        vkDestroyInstance(instance, nullptr);
        instance = VK_NULL_HANDLE;
    }
    initialized = false;
    fastBypass.store(true, std::memory_order_release);
}

EffectComposer::~EffectComposer() {
    shutdown();
}
