#pragma once

#include <vulkan/vulkan.h>
#include <algorithm>
#include <cstdint>
#include <cstring>
#include <vector>

#include "zerofg/backend_capabilities.h"

namespace ludashi::zerofg_host {

struct ZeroFgFeatureProbe {
    uint32_t effectiveApiVersion = VK_API_VERSION_1_0;
    bool api13Supported = false;
    bool synchronization2Supported = false;
    bool extendedStorageFormatsSupported = false;
    bool float16Supported = false;
    bool maintenance4Supported = false;
    bool subgroupSizeControlSupported = false;
    bool computeFullSubgroupsSupported = false;
    bool filterCubicExtAdvertised = false;
    bool filterCubicImgAdvertised = false;

    uint32_t subgroupSize = 0;
    uint32_t subgroupMinSize = 0;
    uint32_t subgroupMaxSize = 0;
    uint32_t maxComputeWorkgroupSubgroups = 0;
    VkShaderStageFlags subgroupSupportedStages = 0;
    VkSubgroupFeatureFlags subgroupSupportedOperations = 0;
    VkShaderStageFlags requiredSubgroupSizeStages = 0;

    bool meetsMinimumRequirements() const {
        return api13Supported && synchronization2Supported && extendedStorageFormatsSupported;
    }
};

inline ZeroFgFeatureProbe ProbeZeroFgFeatures(
    PFN_vkGetInstanceProcAddr gipa,
    VkInstance instance,
    VkPhysicalDevice physicalDevice,
    uint32_t instanceApiVersion) {
    ZeroFgFeatureProbe out{};
    if (!gipa || !instance || !physicalDevice) return out;

    auto getProps = reinterpret_cast<PFN_vkGetPhysicalDeviceProperties>(
        gipa(instance, "vkGetPhysicalDeviceProperties"));
    auto getProps2 = reinterpret_cast<PFN_vkGetPhysicalDeviceProperties2>(
        gipa(instance, "vkGetPhysicalDeviceProperties2"));
    auto getFeats = reinterpret_cast<PFN_vkGetPhysicalDeviceFeatures>(
        gipa(instance, "vkGetPhysicalDeviceFeatures"));
    auto getFeats2 = reinterpret_cast<PFN_vkGetPhysicalDeviceFeatures2>(
        gipa(instance, "vkGetPhysicalDeviceFeatures2"));
    auto enumExts = reinterpret_cast<PFN_vkEnumerateDeviceExtensionProperties>(
        gipa(instance, "vkEnumerateDeviceExtensionProperties"));

    if (!getProps) return out;

    VkPhysicalDeviceProperties baseProps{};
    getProps(physicalDevice, &baseProps);
    out.effectiveApiVersion = std::min(instanceApiVersion, baseProps.apiVersion);
    out.api13Supported = out.effectiveApiVersion >= VK_API_VERSION_1_3;

    if (out.api13Supported && getFeats2) {
        VkPhysicalDeviceVulkan13Features f13{};
        f13.sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_VULKAN_1_3_FEATURES;
        VkPhysicalDeviceShaderFloat16Int8Features f16{};
        f16.sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_SHADER_FLOAT16_INT8_FEATURES;
        f16.pNext = &f13;
        VkPhysicalDeviceFeatures2 f2{};
        f2.sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_FEATURES_2;
        f2.pNext = &f16;
        getFeats2(physicalDevice, &f2);

        out.extendedStorageFormatsSupported =
            f2.features.shaderStorageImageExtendedFormats == VK_TRUE;
        out.synchronization2Supported = f13.synchronization2 == VK_TRUE;
        out.maintenance4Supported = f13.maintenance4 == VK_TRUE;
        out.subgroupSizeControlSupported = f13.subgroupSizeControl == VK_TRUE;
        out.computeFullSubgroupsSupported = f13.computeFullSubgroups == VK_TRUE;
        out.float16Supported = f16.shaderFloat16 == VK_TRUE;
    } else if (getFeats) {
        VkPhysicalDeviceFeatures f{};
        getFeats(physicalDevice, &f);
        out.extendedStorageFormatsSupported =
            f.shaderStorageImageExtendedFormats == VK_TRUE;
    }

    if (out.api13Supported && getProps2) {
        VkPhysicalDeviceSubgroupSizeControlProperties sscProps{};
        sscProps.sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_SUBGROUP_SIZE_CONTROL_PROPERTIES;
        VkPhysicalDeviceSubgroupProperties sgProps{};
        sgProps.sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_SUBGROUP_PROPERTIES;
        sgProps.pNext = &sscProps;
        VkPhysicalDeviceProperties2 p2{};
        p2.sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_PROPERTIES_2;
        p2.pNext = &sgProps;
        getProps2(physicalDevice, &p2);

        out.subgroupSize = sgProps.subgroupSize;
        out.subgroupSupportedStages = sgProps.supportedStages;
        out.subgroupSupportedOperations = sgProps.supportedOperations;
        out.subgroupMinSize = sscProps.minSubgroupSize;
        out.subgroupMaxSize = sscProps.maxSubgroupSize;
        out.maxComputeWorkgroupSubgroups = sscProps.maxComputeWorkgroupSubgroups;
        out.requiredSubgroupSizeStages = sscProps.requiredSubgroupSizeStages;
    }

    if (enumExts) {
        uint32_t extCount = 0;
        if (enumExts(physicalDevice, nullptr, &extCount, nullptr) == VK_SUCCESS && extCount > 0) {
            std::vector<VkExtensionProperties> exts(extCount);
            if (enumExts(physicalDevice, nullptr, &extCount, exts.data()) == VK_SUCCESS) {
                for (const auto& ext : exts) {
                    if (std::strcmp(ext.extensionName, VK_EXT_FILTER_CUBIC_EXTENSION_NAME) == 0) {
                        out.filterCubicExtAdvertised = true;
                    } else if (std::strcmp(ext.extensionName, VK_IMG_FILTER_CUBIC_EXTENSION_NAME) == 0) {
                        out.filterCubicImgAdvertised = true;
                    }
                }
            }
        }
    }

    return out;
}

inline zerofg::Capabilities BuildZeroFgCapabilities(
    const ZeroFgFeatureProbe& probe,
    bool sync2Enabled,
    bool extStorageEnabled,
    bool float16Enabled,
    bool maintenance4Enabled,
    bool subgroupSizeControlEnabled,
    bool computeFullSubgroupsEnabled,
    bool filterCubicEnabled) {
    zerofg::Capabilities caps{};
    caps.effective_api_version = probe.effectiveApiVersion;
    caps.synchronization2_enabled = sync2Enabled;
    caps.shader_storage_image_extended_formats_enabled = extStorageEnabled;

    caps.shader_float16_supported = probe.float16Supported;
    caps.shader_float16_enabled = float16Enabled;

    caps.subgroup_size = probe.subgroupSize;
    caps.subgroup_min_size = probe.subgroupMinSize;
    caps.subgroup_max_size = probe.subgroupMaxSize;
    caps.max_compute_workgroup_subgroups = probe.maxComputeWorkgroupSubgroups;
    caps.subgroup_supported_stages = probe.subgroupSupportedStages;
    caps.subgroup_supported_operations = probe.subgroupSupportedOperations;
    caps.subgroup_size_control_supported = probe.subgroupSizeControlSupported;
    caps.subgroup_size_control_enabled = subgroupSizeControlEnabled;
    caps.compute_full_subgroups_supported = probe.computeFullSubgroupsSupported;
    caps.compute_full_subgroups_enabled = computeFullSubgroupsEnabled;
    caps.required_subgroup_size_stages = probe.requiredSubgroupSizeStages;

    caps.maintenance4_supported = probe.maintenance4Supported;
    caps.maintenance4_enabled = maintenance4Enabled;

    caps.filter_cubic_supported = probe.filterCubicExtAdvertised || probe.filterCubicImgAdvertised;
    caps.filter_cubic_enabled = filterCubicEnabled;
    return caps;
}

}  // namespace ludashi::zerofg_host
