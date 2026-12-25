#include "native_displayx_effects.h"

#include <android/log.h>
#include <vulkan/vulkan.h>
#include <vulkan/vulkan_android.h>

#include <algorithm>
#include <array>
#include <atomic>
#include <cstring>
#include <mutex>
#include <sstream>
#include <unordered_map>
#include <vector>

#include "anime_spv.h"
#include "copy_rgba_spv.h"
#include "crt_spv.h"
#include "filmic_spv.h"
#include "gameclarity_spv.h"
#include "hdr_spv.h"
#include "postfx_spv.h"
#include "tonemap_spv.h"
#include "upscale_fsr_rcas_spv.h"
#include "upscale_fsr_spv.h"
#include "upscale_lanczos_spv.h"
#include "upscale_lsr_spv.h"
#include "upscale_sgsr_spv.h"
#include "vivid_spv.h"

#define XPP_FX_LOG(...) __android_log_print(ANDROID_LOG_DEBUG, "XppEffectComposer", __VA_ARGS__)

#ifndef HAL_PIXEL_FORMAT_BGRA_8888
#define HAL_PIXEL_FORMAT_BGRA_8888 5
#endif

namespace ludashi::x11 {
namespace {

VkFormat FromAhbFormat(uint32_t format) {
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

uint32_t PickMemoryIndex(VkPhysicalDevice physicalDevice, uint32_t memoryBits) {
    VkPhysicalDeviceMemoryProperties props{};
    vkGetPhysicalDeviceMemoryProperties(physicalDevice, &props);
    for (uint32_t i = 0; i < props.memoryTypeCount; ++i) {
        if (memoryBits & (1u << i)) return i;
    }
    return UINT32_MAX;
}

struct BasicPushConstants {
    int srcWidth;
    int srcHeight;
    int dstWidth;
    int dstHeight;
};

struct PostFXPushConstants {
    int srcWidth;
    int srcHeight;
    int dstWidth;
    int dstHeight;
    int effectId;
    float strength;
};

struct TonemapPushConstants {
    int srcWidth;
    int srcHeight;
    int dstWidth;
    int dstHeight;
    int curve;
    float brightness;
    float exposure;
    float contrast;
    float saturation;
    float gamma;
    float softStretch;
};

struct UpscalePushConstants {
    int srcWidth;
    int srcHeight;
    int dstWidth;
    int dstHeight;
    float sharpness;
    int _pad;
};

struct PipelineObj {
    VkPipelineLayout layout = VK_NULL_HANDLE;
    VkPipeline pipeline = VK_NULL_HANDLE;
    bool isTonemap = false;
    bool isPostFX = false;
    bool isUpscaler = false;
    bool ownsHandles = true;
    int effectId = 0;
    float strength = 0.55f;
};

struct VkTex {
    int width = 0;
    int height = 0;
    AHardwareBuffer *buffer = nullptr;
    bool ownsBuffer = false;
    VkImage image = VK_NULL_HANDLE;
    VkImageView view = VK_NULL_HANDLE;
    VkDeviceMemory memory = VK_NULL_HANDLE;
    VkImageLayout layout = VK_IMAGE_LAYOUT_UNDEFINED;
    VkPipelineStageFlagBits stage = VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT;
    VkAccessFlagBits access = static_cast<VkAccessFlagBits>(0);

    void Transition(VkCommandBuffer cb, VkImageLayout nextLayout,
                    VkPipelineStageFlagBits nextStage, VkAccessFlagBits nextAccess) {
        if (layout == nextLayout && stage == nextStage && access == nextAccess) return;
        VkImageMemoryBarrier barrier{};
        barrier.sType = VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER;
        barrier.srcAccessMask = access;
        barrier.dstAccessMask = nextAccess;
        barrier.oldLayout = layout;
        barrier.newLayout = nextLayout;
        barrier.srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
        barrier.dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
        barrier.image = image;
        barrier.subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
        vkCmdPipelineBarrier(cb, stage, nextStage, 0, 0, nullptr, 0, nullptr, 1, &barrier);
        layout = nextLayout;
        stage = nextStage;
        access = nextAccess;
    }
};

struct Ring {
    uint32_t pos = 0;
    std::array<VkCommandBuffer, 4> cbs{};
    std::array<VkFence, 4> fences{};
    std::array<VkSemaphore, 4> waitSems{};
    VkSemaphore signalSem = VK_NULL_HANDLE;
    bool ok = false;

    bool Init(VkDevice device, VkCommandPool pool) {
        for (auto &f : fences) {
            VkFenceCreateInfo fi{VK_STRUCTURE_TYPE_FENCE_CREATE_INFO};
            fi.flags = VK_FENCE_CREATE_SIGNALED_BIT;
            if (vkCreateFence(device, &fi, nullptr, &f) != VK_SUCCESS) return false;
        }
        VkExportSemaphoreCreateInfo exportInfo{VK_STRUCTURE_TYPE_EXPORT_SEMAPHORE_CREATE_INFO};
        exportInfo.handleTypes = VK_EXTERNAL_SEMAPHORE_HANDLE_TYPE_SYNC_FD_BIT;
        VkSemaphoreCreateInfo si{VK_STRUCTURE_TYPE_SEMAPHORE_CREATE_INFO};
        si.pNext = &exportInfo;
        for (auto &s : waitSems) {
            if (vkCreateSemaphore(device, &si, nullptr, &s) != VK_SUCCESS) return false;
        }
        if (vkCreateSemaphore(device, &si, nullptr, &signalSem) != VK_SUCCESS) return false;

        VkCommandBufferAllocateInfo ai{VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO};
        ai.commandPool = pool;
        ai.level = VK_COMMAND_BUFFER_LEVEL_PRIMARY;
        ai.commandBufferCount = static_cast<uint32_t>(cbs.size());
        if (vkAllocateCommandBuffers(device, &ai, cbs.data()) != VK_SUCCESS) return false;
        ok = true;
        return true;
    }

    void WaitAll(VkDevice device) {
        if (ok) vkWaitForFences(device, static_cast<uint32_t>(fences.size()), fences.data(), VK_TRUE, UINT64_MAX);
    }

    void Destroy(VkDevice device, VkCommandPool pool) {
        if (cbs[0]) vkFreeCommandBuffers(device, pool, static_cast<uint32_t>(cbs.size()), cbs.data());
        cbs.fill(VK_NULL_HANDLE);
        for (auto &f : fences) { if (f) vkDestroyFence(device, f, nullptr); f = VK_NULL_HANDLE; }
        for (auto &s : waitSems) { if (s) vkDestroySemaphore(device, s, nullptr); s = VK_NULL_HANDLE; }
        if (signalSem) { vkDestroySemaphore(device, signalSem, nullptr); signalSem = VK_NULL_HANDLE; }
        ok = false;
    }
};

struct Entry {
    AHardwareBuffer *srcAhb = nullptr;
    int width = 0;
    int height = 0;
    int outWidth = 0;
    int outHeight = 0;
    uint32_t format = 0;
    bool canBlit = false;
    bool blitOnly = false;
    bool isUpscale = false;
    VkDescriptorPool pool = VK_NULL_HANDLE;
    std::unique_ptr<VkTex> base;
    std::array<std::unique_ptr<VkTex>, 2> staging;
    std::array<std::unique_ptr<VkTex>, 2> output;
    std::array<VkDescriptorSet, 4> stagingSets{};
    std::array<VkDescriptorSet, 6> outputSets{};
    std::array<VkDescriptorSet, 6> upscaleOutputSets{};
    bool hasRcas = false;
    std::unique_ptr<VkTex> rcasIntermediate;
    std::array<VkDescriptorSet, 3> rcasInputSets{};
    std::array<VkDescriptorSet, 2> rcasOutputSets{};
    uint32_t curStaging = 0;
    uint32_t curOutput = 0;
    Ring ring;
    std::array<VkCommandBuffer, 4> blitCbs{};

    VkTex *NextStaging() { auto *t = staging[curStaging].get(); curStaging ^= 1; return t; }
    VkDescriptorSet StagingSet(VkTex *src) {
        if (src == base.get()) return stagingSets[curStaging];
        return stagingSets[src == staging[0].get() ? 2 : 3];
    }
    VkTex *NextOutput() { auto *t = output[curOutput].get(); curOutput ^= 1; return t; }
    VkDescriptorSet OutputSet(VkTex *src) {
        if (src == base.get()) return outputSets[curOutput];
        if (src == staging[0].get()) return outputSets[curOutput + 2];
        return outputSets[curOutput + 4];
    }
    VkDescriptorSet UpscaleOutputSet(VkTex *src) {
        if (src == base.get()) return upscaleOutputSets[curOutput];
        if (src == staging[0].get()) return upscaleOutputSets[curOutput + 2];
        return upscaleOutputSets[curOutput + 4];
    }
};

static bool IsUpscalerMode(int mode) {
    return mode == 2 || mode == 3 || mode == 4 || mode == 6;
}

} // namespace

struct DisplayXEffectProcessor::Impl {
    std::mutex mutex;
    std::atomic<bool> fastBypass{true};
    bool initialized = false;
    bool initFailed = false;

    VkInstance instance = VK_NULL_HANDLE;
    VkPhysicalDevice physicalDevice = VK_NULL_HANDLE;
    VkDevice device = VK_NULL_HANDLE;
    VkQueue queue = VK_NULL_HANDLE;
    VkCommandPool commandPool = VK_NULL_HANDLE;
    VkDescriptorSetLayout setLayout = VK_NULL_HANDLE;
    VkSampler upscaleSampler = VK_NULL_HANDLE;
    VkDescriptorSetLayout upscaleSetLayout = VK_NULL_HANDLE;
    PFN_vkGetSemaphoreFdKHR pfnGetSemaphoreFdKHR = nullptr;
    PFN_vkImportSemaphoreFdKHR pfnImportSemaphoreFdKHR = nullptr;

    std::vector<std::string> requestedEffects;
    std::vector<PipelineObj> effectPipelines;
    PipelineObj copyRgbaPipeline;
    PipelineObj tonemapPipeline;
    PipelineObj upscaleSgsrPipeline;
    PipelineObj upscaleFsrPipeline;
    PipelineObj upscaleFsrRcasPipeline;
    PipelineObj upscaleLanczosPipeline;
    PipelineObj upscaleLsrPipeline;
    DisplayXTonemapParams tonemapParams{};
    int upscalerMode = 0;
    float upscalerSharpness = 0.5f;
    int lastLoggedUpscalerMode = -1;
    int lastLoggedSrcW = 0, lastLoggedSrcH = 0;
    int lastLoggedDstW = 0, lastLoggedDstH = 0;
    float lastLoggedUpscalerSharp = -1.0f;
    bool effectsDirty = false;

    std::unordered_map<uint64_t, std::unique_ptr<Entry>> cache;

    void UpdateFastBypassLocked() {
        fastBypass.store(requestedEffects.empty() && !tonemapParams.IsActive() && !IsUpscalerMode(upscalerMode),
                         std::memory_order_release);
    }

    void DestroyPipelineObj(PipelineObj &p) {
        if (device && p.ownsHandles) {
            if (p.pipeline) vkDestroyPipeline(device, p.pipeline, nullptr);
            if (p.layout) vkDestroyPipelineLayout(device, p.layout, nullptr);
        }
        p = {};
    }

    bool CreatePipeline(const uint32_t *code, size_t codeBytes, size_t pushSize, bool isTonemap, PipelineObj &out,
                        const VkSpecializationInfo *specInfo = nullptr, VkDescriptorSetLayout customLayout = VK_NULL_HANDLE) {
        VkShaderModuleCreateInfo smci{VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO};
        smci.codeSize = codeBytes;
        smci.pCode = code;
        VkShaderModule mod = VK_NULL_HANDLE;
        if (vkCreateShaderModule(device, &smci, nullptr, &mod) != VK_SUCCESS) return false;

        VkDescriptorSetLayout activeLayout = customLayout ? customLayout : setLayout;
        VkPushConstantRange pcr{VK_SHADER_STAGE_COMPUTE_BIT, 0, static_cast<uint32_t>(pushSize)};
        VkPipelineLayoutCreateInfo plci{VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO};
        plci.setLayoutCount = 1;
        plci.pSetLayouts = &activeLayout;
        plci.pushConstantRangeCount = 1;
        plci.pPushConstantRanges = &pcr;
        if (vkCreatePipelineLayout(device, &plci, nullptr, &out.layout) != VK_SUCCESS) {
            vkDestroyShaderModule(device, mod, nullptr);
            return false;
        }

        VkComputePipelineCreateInfo cpci{VK_STRUCTURE_TYPE_COMPUTE_PIPELINE_CREATE_INFO};
        cpci.stage = {VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO, nullptr, 0, VK_SHADER_STAGE_COMPUTE_BIT, mod, "main", specInfo};
        cpci.layout = out.layout;
        const VkResult res = vkCreateComputePipelines(device, VK_NULL_HANDLE, 1, &cpci, nullptr, &out.pipeline);
        vkDestroyShaderModule(device, mod, nullptr);
        if (res != VK_SUCCESS) {
            vkDestroyPipelineLayout(device, out.layout, nullptr);
            out = {};
            return false;
        }
        out.isTonemap = isTonemap;
        return true;
    }

    bool EnsureInitializedLocked() {
        if (initialized) return true;
        if (initFailed) return false;

        VkApplicationInfo appInfo{VK_STRUCTURE_TYPE_APPLICATION_INFO};
        appInfo.pApplicationName = "XppEffectComposer";
        appInfo.apiVersion = VK_API_VERSION_1_1;

        VkInstanceCreateInfo ici{VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO};
        ici.pApplicationInfo = &appInfo;
        if (vkCreateInstance(&ici, nullptr, &instance) != VK_SUCCESS) {
            XPP_FX_LOG("Failed to create Vulkan instance");
            initFailed = true;
            return false;
        }

        uint32_t count = 0;
        if (vkEnumeratePhysicalDevices(instance, &count, nullptr) != VK_SUCCESS || count == 0) {
            initFailed = true;
            ShutdownLocked();
            return false;
        }
        std::vector<VkPhysicalDevice> devices(count);
        vkEnumeratePhysicalDevices(instance, &count, devices.data());
        physicalDevice = devices[0];

        uint32_t qCount = 0;
        vkGetPhysicalDeviceQueueFamilyProperties(physicalDevice, &qCount, nullptr);
        std::vector<VkQueueFamilyProperties> qProps(qCount);
        vkGetPhysicalDeviceQueueFamilyProperties(physicalDevice, &qCount, qProps.data());
        uint32_t qIndex = UINT32_MAX;
        for (uint32_t i = 0; i < qCount; ++i) {
            if (qProps[i].queueFlags & VK_QUEUE_COMPUTE_BIT) { qIndex = i; break; }
        }
        if (qIndex == UINT32_MAX) {
            initFailed = true;
            ShutdownLocked();
            return false;
        }

        float prio = 1.0f;
        VkDeviceQueueCreateInfo qci{VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO};
        qci.queueFamilyIndex = qIndex;
        qci.queueCount = 1;
        qci.pQueuePriorities = &prio;

        VkPhysicalDeviceFeatures supported{};
        vkGetPhysicalDeviceFeatures(physicalDevice, &supported);
        VkPhysicalDeviceFeatures enabled{};
        if (supported.shaderStorageImageWriteWithoutFormat)
            enabled.shaderStorageImageWriteWithoutFormat = VK_TRUE;

        const char *exts[] = {
            VK_KHR_EXTERNAL_SEMAPHORE_EXTENSION_NAME,
            VK_KHR_EXTERNAL_SEMAPHORE_FD_EXTENSION_NAME,
            VK_ANDROID_EXTERNAL_MEMORY_ANDROID_HARDWARE_BUFFER_EXTENSION_NAME,
            VK_EXT_QUEUE_FAMILY_FOREIGN_EXTENSION_NAME
        };

        VkDeviceCreateInfo dci{VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO};
        dci.queueCreateInfoCount = 1;
        dci.pQueueCreateInfos = &qci;
        dci.enabledExtensionCount = 4;
        dci.ppEnabledExtensionNames = exts;
        dci.pEnabledFeatures = &enabled;
        if (vkCreateDevice(physicalDevice, &dci, nullptr, &device) != VK_SUCCESS) {
            XPP_FX_LOG("Failed to create Vulkan device");
            initFailed = true;
            ShutdownLocked();
            return false;
        }

        pfnGetSemaphoreFdKHR = reinterpret_cast<PFN_vkGetSemaphoreFdKHR>(vkGetDeviceProcAddr(device, "vkGetSemaphoreFdKHR"));
        pfnImportSemaphoreFdKHR = reinterpret_cast<PFN_vkImportSemaphoreFdKHR>(vkGetDeviceProcAddr(device, "vkImportSemaphoreFdKHR"));
        vkGetDeviceQueue(device, qIndex, 0, &queue);

        VkCommandPoolCreateInfo cpci{VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO};
        cpci.flags = VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT;
        cpci.queueFamilyIndex = qIndex;
        if (vkCreateCommandPool(device, &cpci, nullptr, &commandPool) != VK_SUCCESS) {
            initFailed = true;
            ShutdownLocked();
            return false;
        }

        VkDescriptorSetLayoutBinding bindings[2]{
            {0, VK_DESCRIPTOR_TYPE_SAMPLED_IMAGE, 1, VK_SHADER_STAGE_COMPUTE_BIT, nullptr},
            {1, VK_DESCRIPTOR_TYPE_STORAGE_IMAGE, 1, VK_SHADER_STAGE_COMPUTE_BIT, nullptr}
        };
        VkDescriptorSetLayoutCreateInfo dslci{VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO};
        dslci.bindingCount = 2;
        dslci.pBindings = bindings;
        if (vkCreateDescriptorSetLayout(device, &dslci, nullptr, &setLayout) != VK_SUCCESS) {
            initFailed = true;
            ShutdownLocked();
            return false;
        }

        VkSamplerCreateInfo sci{VK_STRUCTURE_TYPE_SAMPLER_CREATE_INFO};
        sci.magFilter = VK_FILTER_LINEAR;
        sci.minFilter = VK_FILTER_LINEAR;
        sci.mipmapMode = VK_SAMPLER_MIPMAP_MODE_NEAREST;
        sci.addressModeU = VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE;
        sci.addressModeV = VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE;
        sci.addressModeW = VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE;
        sci.maxLod = 0.0f;
        if (vkCreateSampler(device, &sci, nullptr, &upscaleSampler) != VK_SUCCESS) {
            initFailed = true;
            ShutdownLocked();
            return false;
        }
        VkDescriptorSetLayoutBinding upscaleBindings[2]{
            {0, VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, 1, VK_SHADER_STAGE_COMPUTE_BIT, &upscaleSampler},
            {1, VK_DESCRIPTOR_TYPE_STORAGE_IMAGE, 1, VK_SHADER_STAGE_COMPUTE_BIT, nullptr}
        };
        VkDescriptorSetLayoutCreateInfo udslci{VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO};
        udslci.bindingCount = 2;
        udslci.pBindings = upscaleBindings;
        if (vkCreateDescriptorSetLayout(device, &udslci, nullptr, &upscaleSetLayout) != VK_SUCCESS) {
            initFailed = true;
            ShutdownLocked();
            return false;
        }

        CreatePipeline(copy_rgba_spv, sizeof(copy_rgba_spv), sizeof(BasicPushConstants), false, copyRgbaPipeline);
        CreatePipeline(tonemap_spv, sizeof(tonemap_spv), sizeof(TonemapPushConstants), true, tonemapPipeline);
        initialized = true;
        effectsDirty = true;
        XPP_FX_LOG("Initialized lazy X++ DisplayX EffectComposer");
        return true;
    }

    const PipelineObj *GetUpscalerPipelineLocked(int mode) {
        if (!initialized || !upscaleSetLayout) return nullptr;
        PipelineObj *target = nullptr;
        const uint32_t *code = nullptr;
        size_t codeSize = 0;
        if (mode == 2) { target = &upscaleSgsrPipeline; code = upscale_sgsr_spv; codeSize = sizeof(upscale_sgsr_spv); }
        else if (mode == 3) { target = &upscaleFsrPipeline; code = upscale_fsr_spv; codeSize = sizeof(upscale_fsr_spv); }
        else if (mode == 4) { target = &upscaleLanczosPipeline; code = upscale_lanczos_spv; codeSize = sizeof(upscale_lanczos_spv); }
        else if (mode == 6) { target = &upscaleLsrPipeline; code = upscale_lsr_spv; codeSize = sizeof(upscale_lsr_spv); }
        else if (mode == 100) { target = &upscaleFsrRcasPipeline; code = upscale_fsr_rcas_spv; codeSize = sizeof(upscale_fsr_rcas_spv); }
        else return nullptr;
        if (!target->pipeline) {
            if (!CreatePipeline(code, codeSize, sizeof(UpscalePushConstants), false, *target, nullptr, upscaleSetLayout))
                return nullptr;
            target->isUpscaler = true;
        }
        return target;
    }

    static int PostFXIdForName(const std::string &name) {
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

    void RebuildEffectsLocked() {
        if (!initialized || !effectsDirty) return;
        vkDeviceWaitIdle(device);
        for (auto &p : effectPipelines) DestroyPipelineObj(p);
        effectPipelines.clear();
        for (const auto &name : requestedEffects) {
            PipelineObj p;
            bool ok = false;
            if (name == "crt") ok = CreatePipeline(crt_spv, sizeof(crt_spv), sizeof(BasicPushConstants), false, p);
            else if (name == "anime") ok = CreatePipeline(anime_spv, sizeof(anime_spv), sizeof(BasicPushConstants), false, p);
            else if (name == "hdr") ok = CreatePipeline(hdr_spv, sizeof(hdr_spv), sizeof(BasicPushConstants), false, p);
            else if (name == "vivid") ok = CreatePipeline(vivid_spv, sizeof(vivid_spv), sizeof(BasicPushConstants), false, p);
            else if (name == "filmic") ok = CreatePipeline(filmic_spv, sizeof(filmic_spv), sizeof(BasicPushConstants), false, p);
            else if (name == "gameclarity") ok = CreatePipeline(gameclarity_spv, sizeof(gameclarity_spv), sizeof(BasicPushConstants), false, p);
            else if (const int fxId = PostFXIdForName(name); fxId != 0) {
                VkSpecializationMapEntry entry{0, 0, sizeof(int)};
                VkSpecializationInfo spec{1, &entry, sizeof(int), &fxId};
                ok = CreatePipeline(postfx_spv, sizeof(postfx_spv), sizeof(PostFXPushConstants), false, p, &spec);
                if (ok) {
                    p.isPostFX = true;
                    p.ownsHandles = true;
                    p.effectId = fxId;
                    p.strength = 0.55f;
                }
            }
            if (ok) effectPipelines.push_back(p);
        }
        effectsDirty = false;
    }

    uint32_t PickStorageFormatLocked(uint32_t srcFormat, bool forceRgba) const {
        if (forceRgba) return AHARDWAREBUFFER_FORMAT_R8G8B8A8_UNORM;
        VkFormatProperties props{};
        vkGetPhysicalDeviceFormatProperties(physicalDevice, FromAhbFormat(srcFormat), &props);
        if (props.optimalTilingFeatures & VK_FORMAT_FEATURE_STORAGE_IMAGE_BIT)
            return srcFormat;
        return AHARDWAREBUFFER_FORMAT_R8G8B8A8_UNORM;
    }

    std::unique_ptr<VkTex> CreateTexLocked(AHardwareBuffer *buffer, bool ownsBuffer,
                                           int width, int height, uint32_t ahbFormat, VkImageUsageFlags usage) {
        auto tex = std::make_unique<VkTex>();
        VkAndroidHardwareBufferPropertiesANDROID ahbProps{VK_STRUCTURE_TYPE_ANDROID_HARDWARE_BUFFER_PROPERTIES_ANDROID};
        if (buffer && vkGetAndroidHardwareBufferPropertiesANDROID(device, buffer, &ahbProps) != VK_SUCCESS)
            return nullptr;

        VkExternalMemoryImageCreateInfo extInfo{VK_STRUCTURE_TYPE_EXTERNAL_MEMORY_IMAGE_CREATE_INFO};
        extInfo.handleTypes = VK_EXTERNAL_MEMORY_HANDLE_TYPE_ANDROID_HARDWARE_BUFFER_BIT_ANDROID;

        VkFormat vkFmt = FromAhbFormat(ahbFormat);
        VkImageCreateInfo ici{VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO};
        ici.pNext = buffer ? &extInfo : nullptr;
        ici.imageType = VK_IMAGE_TYPE_2D;
        ici.format = vkFmt;
        ici.extent = {static_cast<uint32_t>(width), static_cast<uint32_t>(height), 1};
        ici.mipLevels = 1;
        ici.arrayLayers = 1;
        ici.samples = VK_SAMPLE_COUNT_1_BIT;
        ici.tiling = VK_IMAGE_TILING_OPTIMAL;
        ici.usage = usage;
        ici.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
        ici.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;
        if (vkCreateImage(device, &ici, nullptr, &tex->image) != VK_SUCCESS) return nullptr;

        VkMemoryRequirements memReqs{};
        VkImportAndroidHardwareBufferInfoANDROID importInfo{VK_STRUCTURE_TYPE_IMPORT_ANDROID_HARDWARE_BUFFER_INFO_ANDROID};
        importInfo.buffer = buffer;
        VkMemoryDedicatedAllocateInfo dedInfo{VK_STRUCTURE_TYPE_MEMORY_DEDICATED_ALLOCATE_INFO};
        dedInfo.pNext = buffer ? &importInfo : nullptr;
        dedInfo.image = tex->image;
        if (!buffer) vkGetImageMemoryRequirements(device, tex->image, &memReqs);

        VkMemoryAllocateInfo mai{VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO};
        mai.pNext = &dedInfo;
        mai.allocationSize = buffer ? ahbProps.allocationSize : memReqs.size;
        mai.memoryTypeIndex = PickMemoryIndex(physicalDevice, buffer ? ahbProps.memoryTypeBits : memReqs.memoryTypeBits);
        if (mai.memoryTypeIndex == UINT32_MAX || vkAllocateMemory(device, &mai, nullptr, &tex->memory) != VK_SUCCESS) {
            vkDestroyImage(device, tex->image, nullptr);
            return nullptr;
        }
        if (vkBindImageMemory(device, tex->image, tex->memory, 0) != VK_SUCCESS) {
            vkFreeMemory(device, tex->memory, nullptr);
            vkDestroyImage(device, tex->image, nullptr);
            return nullptr;
        }

        if (usage & (VK_IMAGE_USAGE_SAMPLED_BIT | VK_IMAGE_USAGE_STORAGE_BIT | VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT)) {
            VkImageViewCreateInfo ivci{VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO};
            ivci.image = tex->image;
            ivci.viewType = VK_IMAGE_VIEW_TYPE_2D;
            ivci.format = vkFmt;
            ivci.components = {VK_COMPONENT_SWIZZLE_IDENTITY, VK_COMPONENT_SWIZZLE_IDENTITY, VK_COMPONENT_SWIZZLE_IDENTITY, VK_COMPONENT_SWIZZLE_IDENTITY};
            ivci.subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
            if (vkCreateImageView(device, &ivci, nullptr, &tex->view) != VK_SUCCESS) {
                vkFreeMemory(device, tex->memory, nullptr);
                vkDestroyImage(device, tex->image, nullptr);
                return nullptr;
            }
        }

        tex->width = width;
        tex->height = height;
        tex->buffer = buffer;
        tex->ownsBuffer = ownsBuffer;
        return tex;
    }

    void DestroyTexLocked(std::unique_ptr<VkTex> &tex) {
        if (!tex) return;
        if (device) {
            if (tex->view) vkDestroyImageView(device, tex->view, nullptr);
            if (tex->image) vkDestroyImage(device, tex->image, nullptr);
            if (tex->memory) vkFreeMemory(device, tex->memory, nullptr);
        }
        if (tex->buffer && tex->ownsBuffer) AHardwareBuffer_release(tex->buffer);
        tex.reset();
    }

    void DestroyEntryLocked(std::unique_ptr<Entry> &e) {
        if (!e) return;
        if (device) {
            e->ring.WaitAll(device);
            if (e->blitCbs[0]) {
                vkFreeCommandBuffers(device, commandPool, static_cast<uint32_t>(e->blitCbs.size()), e->blitCbs.data());
                e->blitCbs.fill(VK_NULL_HANDLE);
            }
            e->ring.Destroy(device, commandPool);
            if (e->pool) vkDestroyDescriptorPool(device, e->pool, nullptr);
        }
        for (auto &t : e->output) DestroyTexLocked(t);
        for (auto &t : e->staging) DestroyTexLocked(t);
        DestroyTexLocked(e->rcasIntermediate);
        DestroyTexLocked(e->base);
        e.reset();
    }

    std::unique_ptr<Entry> CreateEntryLocked(AHardwareBuffer *srcAhb, int width, int height,
                                             int outWidth, int outHeight,
                                             const AHardwareBuffer_Desc &srcDesc, bool forceRgba,
                                             bool wantBlitOnly, bool wantUpscaleSets = false,
                                             bool wantRcas = false) {
        auto e = std::make_unique<Entry>();
        e->srcAhb = srcAhb;
        e->width = width;
        e->height = height;
        e->outWidth = outWidth;
        e->outHeight = outHeight;
        e->format = srcDesc.format;
        e->isUpscale = (outWidth != width || outHeight != height) || wantUpscaleSets;
        e->hasRcas = wantRcas && e->isUpscale;

        const uint32_t storageFmt = PickStorageFormatLocked(srcDesc.format, forceRgba);
        VkFormatProperties srcProps{}, dstProps{};
        vkGetPhysicalDeviceFormatProperties(physicalDevice, FromAhbFormat(srcDesc.format), &srcProps);
        vkGetPhysicalDeviceFormatProperties(physicalDevice, FromAhbFormat(storageFmt), &dstProps);
        e->canBlit = (srcProps.optimalTilingFeatures & VK_FORMAT_FEATURE_BLIT_SRC_BIT) &&
                     (dstProps.optimalTilingFeatures & VK_FORMAT_FEATURE_BLIT_DST_BIT);
        e->blitOnly = wantBlitOnly && e->canBlit && !e->isUpscale;

        const VkImageUsageFlags baseUsage = e->blitOnly
            ? VK_IMAGE_USAGE_TRANSFER_SRC_BIT
            : (VK_IMAGE_USAGE_SAMPLED_BIT | (e->canBlit ? VK_IMAGE_USAGE_TRANSFER_SRC_BIT : 0));
        e->base = CreateTexLocked(srcAhb, false, width, height, srcDesc.format, baseUsage);
        if (!e->base) return nullptr;

        AHardwareBuffer_Desc outDesc = srcDesc;
        outDesc.width = static_cast<uint32_t>(outWidth);
        outDesc.height = static_cast<uint32_t>(outHeight);
        outDesc.stride = 0;
        outDesc.format = storageFmt;
        outDesc.usage &= ~(AHARDWAREBUFFER_USAGE_CPU_READ_MASK | AHARDWAREBUFFER_USAGE_CPU_WRITE_MASK);
        outDesc.usage |= AHARDWAREBUFFER_USAGE_GPU_SAMPLED_IMAGE | AHARDWAREBUFFER_USAGE_GPU_COLOR_OUTPUT;

        const VkImageUsageFlags outUsage = e->blitOnly
            ? VK_IMAGE_USAGE_TRANSFER_DST_BIT
            : (VK_IMAGE_USAGE_STORAGE_BIT | (e->canBlit ? VK_IMAGE_USAGE_TRANSFER_DST_BIT : 0));
        for (auto &out : e->output) {
            AHardwareBuffer *hw = nullptr;
            if (AHardwareBuffer_allocate(&outDesc, &hw) != 0 || !hw) {
                AHardwareBuffer_Desc fallbackDesc = outDesc;
                fallbackDesc.usage = (srcDesc.usage & ~(AHARDWAREBUFFER_USAGE_CPU_READ_MASK | AHARDWAREBUFFER_USAGE_CPU_WRITE_MASK))
                    | AHARDWAREBUFFER_USAGE_GPU_SAMPLED_IMAGE | AHARDWAREBUFFER_USAGE_GPU_COLOR_OUTPUT;
                fallbackDesc.stride = 0;
                if (AHardwareBuffer_allocate(&fallbackDesc, &hw) != 0 || !hw) {
                    DestroyEntryLocked(e);
                    return nullptr;
                }
            }
            out = CreateTexLocked(hw, true, outWidth, outHeight, storageFmt, outUsage);
            if (!out) {
                AHardwareBuffer_release(hw);
                DestroyEntryLocked(e);
                return nullptr;
            }
        }

        if (!e->blitOnly) {
            for (auto &st : e->staging) {
                st = CreateTexLocked(nullptr, false, width, height, storageFmt, VK_IMAGE_USAGE_SAMPLED_BIT | VK_IMAGE_USAGE_STORAGE_BIT);
                if (!st) { DestroyEntryLocked(e); return nullptr; }
            }
            if (e->hasRcas) {
                e->rcasIntermediate = CreateTexLocked(nullptr, false, outWidth, outHeight, storageFmt,
                                                      VK_IMAGE_USAGE_SAMPLED_BIT | VK_IMAGE_USAGE_STORAGE_BIT);
                if (!e->rcasIntermediate) { DestroyEntryLocked(e); return nullptr; }
            }

            const uint32_t upscaleSetsCount = e->isUpscale ? (e->hasRcas ? 11u : 6u) : 0u;
            VkDescriptorPoolSize poolSizes[3]{
                {VK_DESCRIPTOR_TYPE_SAMPLED_IMAGE, 10},
                {VK_DESCRIPTOR_TYPE_STORAGE_IMAGE, 10u + upscaleSetsCount},
                {VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, upscaleSetsCount > 0 ? upscaleSetsCount : 1u}
            };
            VkDescriptorPoolCreateInfo dpci{VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO};
            dpci.maxSets = 10u + upscaleSetsCount;
            dpci.poolSizeCount = e->isUpscale ? 3u : 2u;
            dpci.pPoolSizes = poolSizes;
            if (vkCreateDescriptorPool(device, &dpci, nullptr, &e->pool) != VK_SUCCESS) {
                DestroyEntryLocked(e);
                return nullptr;
            }

            auto allocSet = [&](VkDescriptorSet &set, VkDescriptorSetLayout layout) {
                VkDescriptorSetAllocateInfo ai{VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO};
                ai.descriptorPool = e->pool;
                ai.descriptorSetCount = 1;
                ai.pSetLayouts = &layout;
                return vkAllocateDescriptorSets(device, &ai, &set) == VK_SUCCESS;
            };
            auto writeSet = [&](VkDescriptorSet set, VkTex *src, VkTex *dst, bool combinedSampler) {
                VkDescriptorImageInfo si{combinedSampler ? upscaleSampler : VK_NULL_HANDLE, src->view,
                                         src == e->base.get() ? VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL : VK_IMAGE_LAYOUT_GENERAL};
                VkDescriptorImageInfo di{VK_NULL_HANDLE, dst->view, VK_IMAGE_LAYOUT_GENERAL};
                VkWriteDescriptorSet ws[2]{};
                ws[0] = {VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET, nullptr, set, 0, 0, 1,
                         combinedSampler ? VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER : VK_DESCRIPTOR_TYPE_SAMPLED_IMAGE,
                         &si, nullptr, nullptr};
                ws[1] = {VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET, nullptr, set, 1, 0, 1, VK_DESCRIPTOR_TYPE_STORAGE_IMAGE, &di, nullptr, nullptr};
                vkUpdateDescriptorSets(device, 2, ws, 0, nullptr);
            };

            std::array<std::pair<VkTex*, VkTex*>, 4> stagingPairs{{
                {e->base.get(), e->staging[0].get()},
                {e->base.get(), e->staging[1].get()},
                {e->staging[0].get(), e->staging[1].get()},
                {e->staging[1].get(), e->staging[0].get()}
            }};
            for (size_t i = 0; i < stagingPairs.size(); ++i) {
                if (!allocSet(e->stagingSets[i], setLayout)) { DestroyEntryLocked(e); return nullptr; }
                writeSet(e->stagingSets[i], stagingPairs[i].first, stagingPairs[i].second, false);
            }
            std::array<std::pair<VkTex*, VkTex*>, 6> outputPairs{{
                {e->base.get(), e->output[0].get()},
                {e->base.get(), e->output[1].get()},
                {e->staging[0].get(), e->output[0].get()},
                {e->staging[0].get(), e->output[1].get()},
                {e->staging[1].get(), e->output[0].get()},
                {e->staging[1].get(), e->output[1].get()}
            }};
            for (size_t i = 0; i < outputPairs.size(); ++i) {
                if (!allocSet(e->outputSets[i], setLayout)) { DestroyEntryLocked(e); return nullptr; }
                writeSet(e->outputSets[i], outputPairs[i].first, outputPairs[i].second, false);
            }
            if (e->isUpscale) {
                for (size_t i = 0; i < outputPairs.size(); ++i) {
                    if (!allocSet(e->upscaleOutputSets[i], upscaleSetLayout)) { DestroyEntryLocked(e); return nullptr; }
                    writeSet(e->upscaleOutputSets[i], outputPairs[i].first, outputPairs[i].second, true);
                }
                if (e->hasRcas) {
                    VkTex *srcs[3] = {e->base.get(), e->staging[0].get(), e->staging[1].get()};
                    for (size_t i = 0; i < 3; ++i) {
                        if (!allocSet(e->rcasInputSets[i], upscaleSetLayout)) { DestroyEntryLocked(e); return nullptr; }
                        writeSet(e->rcasInputSets[i], srcs[i], e->rcasIntermediate.get(), true);
                    }
                    for (size_t i = 0; i < 2; ++i) {
                        if (!allocSet(e->rcasOutputSets[i], upscaleSetLayout)) { DestroyEntryLocked(e); return nullptr; }
                        writeSet(e->rcasOutputSets[i], e->rcasIntermediate.get(), e->output[i].get(), true);
                    }
                }
            }
        }

        if (!e->ring.Init(device, commandPool)) {
            DestroyEntryLocked(e);
            return nullptr;
        }
        if (e->blitOnly) {
            VkCommandBufferAllocateInfo cbai{VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO};
            cbai.commandPool = commandPool;
            cbai.level = VK_COMMAND_BUFFER_LEVEL_PRIMARY;
            cbai.commandBufferCount = static_cast<uint32_t>(e->blitCbs.size());
            if (vkAllocateCommandBuffers(device, &cbai, e->blitCbs.data()) != VK_SUCCESS) {
                DestroyEntryLocked(e);
                return nullptr;
            }
            for (size_t s = 0; s < e->blitCbs.size(); ++s) {
                VkCommandBuffer cb = e->blitCbs[s];
                VkTex *src = e->base.get();
                VkTex *dst = e->output[s & 1].get();
                VkCommandBufferBeginInfo bi{VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO};
                if (vkBeginCommandBuffer(cb, &bi) != VK_SUCCESS) {
                    DestroyEntryLocked(e);
                    return nullptr;
                }
                VkImageMemoryBarrier barriers[2]{};
                barriers[0].sType = VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER;
                barriers[0].srcAccessMask = 0;
                barriers[0].dstAccessMask = VK_ACCESS_TRANSFER_READ_BIT;
                barriers[0].oldLayout = VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL;
                barriers[0].newLayout = VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL;
                barriers[0].srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
                barriers[0].dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
                barriers[0].image = src->image;
                barriers[0].subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};

                barriers[1].sType = VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER;
                barriers[1].srcAccessMask = 0;
                barriers[1].dstAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT;
                barriers[1].oldLayout = VK_IMAGE_LAYOUT_UNDEFINED;
                barriers[1].newLayout = VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL;
                barriers[1].srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
                barriers[1].dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
                barriers[1].image = dst->image;
                barriers[1].subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};

                vkCmdPipelineBarrier(cb, VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT,
                                     VK_PIPELINE_STAGE_TRANSFER_BIT, 0,
                                     0, nullptr, 0, nullptr, 2, barriers);

                VkImageBlit blit{};
                blit.srcSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1};
                blit.srcOffsets[1] = {src->width, src->height, 1};
                blit.dstSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1};
                blit.dstOffsets[1] = {dst->width, dst->height, 1};
                vkCmdBlitImage(cb, src->image, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                               dst->image, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
                               1, &blit, VK_FILTER_NEAREST);
                if (vkEndCommandBuffer(cb) != VK_SUCCESS) {
                    DestroyEntryLocked(e);
                    return nullptr;
                }
            }
        }
        return e;
    }

    void ShutdownLocked() {
        if (device) vkDeviceWaitIdle(device);
        for (auto &[id, e] : cache) DestroyEntryLocked(e);
        cache.clear();
        for (auto &p : effectPipelines) DestroyPipelineObj(p);
        effectPipelines.clear();
        DestroyPipelineObj(copyRgbaPipeline);
        DestroyPipelineObj(tonemapPipeline);
        DestroyPipelineObj(upscaleSgsrPipeline);
        DestroyPipelineObj(upscaleFsrPipeline);
        DestroyPipelineObj(upscaleFsrRcasPipeline);
        DestroyPipelineObj(upscaleLanczosPipeline);
        DestroyPipelineObj(upscaleLsrPipeline);
        if (upscaleSetLayout) { vkDestroyDescriptorSetLayout(device, upscaleSetLayout, nullptr); upscaleSetLayout = VK_NULL_HANDLE; }
        if (upscaleSampler) { vkDestroySampler(device, upscaleSampler, nullptr); upscaleSampler = VK_NULL_HANDLE; }
        if (setLayout) { vkDestroyDescriptorSetLayout(device, setLayout, nullptr); setLayout = VK_NULL_HANDLE; }
        if (commandPool) { vkDestroyCommandPool(device, commandPool, nullptr); commandPool = VK_NULL_HANDLE; }
        if (device) { vkDestroyDevice(device, nullptr); device = VK_NULL_HANDLE; }
        if (instance) { vkDestroyInstance(instance, nullptr); instance = VK_NULL_HANDLE; }
        physicalDevice = VK_NULL_HANDLE;
        queue = VK_NULL_HANDLE;
        initialized = false;
    }
};

DisplayXEffectProcessor::DisplayXEffectProcessor() : impl(std::make_unique<Impl>()) {}
DisplayXEffectProcessor::~DisplayXEffectProcessor() { Reset(); }

void DisplayXEffectProcessor::SetEffects(const std::string &effectsList) {
    std::lock_guard lock(impl->mutex);
    impl->requestedEffects.clear();
    std::stringstream ss(effectsList);
    std::string item;
    while (std::getline(ss, item, ';')) {
        if (!item.empty()) impl->requestedEffects.push_back(item);
    }
    impl->effectsDirty = true;
    impl->UpdateFastBypassLocked();
}

void DisplayXEffectProcessor::SetTonemap(const DisplayXTonemapParams &params) {
    std::lock_guard lock(impl->mutex);
    const float prevSoftStretch = impl->tonemapParams.softStretch;
    impl->tonemapParams = params;
    impl->tonemapParams.softStretch = prevSoftStretch;
    impl->UpdateFastBypassLocked();
}

void DisplayXEffectProcessor::SetSoftStretch(bool enabled) {
    std::lock_guard lock(impl->mutex);
    impl->tonemapParams.softStretch = enabled ? 0.5f : 0.0f;
    impl->UpdateFastBypassLocked();
}

void DisplayXEffectProcessor::SetUpscaler(int mode, float sharpness) {
    std::lock_guard lock(impl->mutex);
    impl->upscalerMode = IsUpscalerMode(mode) ? mode : 0;
    impl->upscalerSharpness = std::clamp(sharpness, 0.0f, 1.0f);
    impl->UpdateFastBypassLocked();
}

int DisplayXEffectProcessor::GetUpscalerMode() const {
    std::lock_guard lock(impl->mutex);
    return impl->upscalerMode;
}

float DisplayXEffectProcessor::GetUpscalerSharpness() const {
    std::lock_guard lock(impl->mutex);
    return impl->upscalerSharpness;
}

DisplayXEffectResult DisplayXEffectProcessor::Process(uint64_t drawableId,
                                                      AHardwareBuffer *srcBuffer,
                                                      int srcWidth,
                                                      int srcHeight,
                                                      uint32_t cachedFormat,
                                                      int syncFd,
                                                      bool *consumedInputFence,
                                                      bool forceRgbaForBgra,
                                                      int dstWidth,
                                                      int dstHeight,
                                                      bool skipUpscale) {
    if (consumedInputFence) *consumedInputFence = false;
    if (!srcBuffer || srcWidth <= 0 || srcHeight <= 0) return {};

    // Lock-free zero-overhead bypass: skip mutex and AHardwareBuffer_describe entirely
    // when no effects, tonemap, invert, soft stretch, or upscaler are active.
    const bool bypassActive = impl->fastBypass.load(std::memory_order_acquire);
    if (!forceRgbaForBgra && bypassActive) return {};

    const bool knownRgba = (cachedFormat == AHARDWAREBUFFER_FORMAT_R8G8B8A8_UNORM ||
                            cachedFormat == AHARDWAREBUFFER_FORMAT_R8G8B8X8_UNORM);
    if (knownRgba && bypassActive) return {};

    const bool isBgra = (cachedFormat == HAL_PIXEL_FORMAT_BGRA_8888);
    if (cachedFormat == 0) {
        AHardwareBuffer_Desc desc{};
        AHardwareBuffer_describe(srcBuffer, &desc);
        cachedFormat = desc.format;
        if (cachedFormat != HAL_PIXEL_FORMAT_BGRA_8888 && bypassActive) return {};
    }

    std::lock_guard lock(impl->mutex);
    const bool hasEffects = !impl->requestedEffects.empty();
    const bool hasTonemap = impl->tonemapParams.IsActive();
    const bool wantUpscale = !skipUpscale &&
                             IsUpscalerMode(impl->upscalerMode) &&
                             dstWidth > 0 && dstHeight > 0 &&
                             dstWidth >= srcWidth && dstHeight >= srcHeight;
    const bool effectiveBgra = forceRgbaForBgra && (isBgra || (cachedFormat == HAL_PIXEL_FORMAT_BGRA_8888));
    if (!hasEffects && !hasTonemap && !wantUpscale && !effectiveBgra) return {};

    if (!impl->EnsureInitializedLocked()) return {};
    impl->RebuildEffectsLocked();

    const bool isSameSize = (dstWidth == srcWidth && dstHeight == srcHeight);
    const bool fsrRcasOnly = (wantUpscale && impl->upscalerMode == 3 && isSameSize);
    const PipelineObj *upscalerPipe = wantUpscale
        ? impl->GetUpscalerPipelineLocked(fsrRcasOnly ? 100 : impl->upscalerMode) : nullptr;
    const bool doUpscale = (upscalerPipe != nullptr);
    const PipelineObj *rcasPipe = (doUpscale && impl->upscalerMode == 3 && !fsrRcasOnly)
        ? impl->GetUpscalerPipelineLocked(100) : nullptr;
    const bool doTwoPassFsr = (rcasPipe != nullptr);
    const int targetOutW = doUpscale ? dstWidth : srcWidth;
    const int targetOutH = doUpscale ? dstHeight : srcHeight;
    const int activeLogMode = doUpscale ? impl->upscalerMode : 0;
    if (!skipUpscale &&
        (activeLogMode != impl->lastLoggedUpscalerMode ||
         srcWidth != impl->lastLoggedSrcW || srcHeight != impl->lastLoggedSrcH ||
         targetOutW != impl->lastLoggedDstW || targetOutH != impl->lastLoggedDstH ||
         (doUpscale && impl->upscalerSharpness != impl->lastLoggedUpscalerSharp))) {
        impl->lastLoggedUpscalerMode = activeLogMode;
        impl->lastLoggedSrcW = srcWidth;
        impl->lastLoggedSrcH = srcHeight;
        impl->lastLoggedDstW = targetOutW;
        impl->lastLoggedDstH = targetOutH;
        impl->lastLoggedUpscalerSharp = impl->upscalerSharpness;
        XPP_FX_LOG("upscaler=%d src=%dx%d dst=%dx%d sharp=%.2f",
                   activeLogMode, srcWidth, srcHeight, targetOutW, targetOutH, impl->upscalerSharpness);
    }

    std::array<const PipelineObj *, 32> chain{};
    size_t chainCount = 0;
    auto push = [&](const PipelineObj *p) {
        if (p && chainCount < chain.size()) chain[chainCount++] = p;
    };
    for (const auto &p : impl->effectPipelines) push(&p);
    if (hasTonemap && impl->tonemapPipeline.pipeline) push(&impl->tonemapPipeline);
    if (doUpscale) push(upscalerPipe);
    if (doTwoPassFsr) push(rcasPipe);
    if (effectiveBgra && chainCount == 0 && impl->copyRgbaPipeline.pipeline) push(&impl->copyRgbaPipeline);
    if (chainCount == 0) return {};

    const bool wantBlitOnly = (chainCount == 1 && chain[0] == &impl->copyRgbaPipeline);

    auto it = impl->cache.find(drawableId);
    if (it != impl->cache.end()) {
        auto &e = it->second;
        const bool modeMismatch = (e->blitOnly && !wantBlitOnly) ||
                                  (!e->blitOnly && wantBlitOnly && e->canBlit) ||
                                  (doUpscale && !e->isUpscale) ||
                                  (doTwoPassFsr && !e->hasRcas);
        const bool sizeMismatch = (e->width != srcWidth || e->height != srcHeight ||
                                   e->outWidth != targetOutW || e->outHeight != targetOutH);
        if (e->srcAhb != srcBuffer || sizeMismatch || e->format != cachedFormat || modeMismatch) {
            impl->DestroyEntryLocked(e);
            impl->cache.erase(it);
            it = impl->cache.end();
        }
    }
    if (it == impl->cache.end()) {
        AHardwareBuffer_Desc srcDesc{};
        AHardwareBuffer_describe(srcBuffer, &srcDesc);
        auto created = impl->CreateEntryLocked(srcBuffer, srcWidth, srcHeight, targetOutW, targetOutH,
                                               srcDesc, effectiveBgra, wantBlitOnly, doUpscale, doTwoPassFsr);
        if (!created) return {};
        it = impl->cache.emplace(drawableId, std::move(created)).first;
    }

    auto &entry = *it->second;
    const uint32_t slot = entry.ring.pos;
    VkFence fence = entry.ring.fences[slot];
    VkCommandBuffer cb = entry.ring.cbs[slot];
    VkSemaphore waitSem = entry.ring.waitSems[slot];
    VkSemaphore signalSem = entry.ring.signalSem;

    vkWaitForFences(impl->device, 1, &fence, VK_TRUE, UINT64_MAX);
    vkResetFences(impl->device, 1, &fence);

    VkTex *src = entry.base.get();
    VkTex *dst = nullptr;
    const bool blitOnly = entry.blitOnly;
    if (blitOnly) {
        cb = entry.blitCbs[slot];
        dst = entry.output[slot & 1].get();
    } else {
        vkResetCommandBuffer(cb, 0);
        VkCommandBufferBeginInfo bi{VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO};
        bi.flags = VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT;
        vkBeginCommandBuffer(cb, &bi);

        for (size_t i = 0; i < chainCount; ++i) {
            const auto *p = chain[i];
            const bool isLast = (i == chainCount - 1);
            VkDescriptorSet set = VK_NULL_HANDLE;
            if (doTwoPassFsr && p == upscalerPipe) {
                const size_t srcIdx = (src == entry.base.get()) ? 0u
                                    : (src == entry.staging[0].get()) ? 1u : 2u;
                set = entry.rcasInputSets[srcIdx];
                dst = entry.rcasIntermediate.get();
            } else if (doTwoPassFsr && p == rcasPipe) {
                set = entry.rcasOutputSets[entry.curOutput];
                dst = entry.NextOutput();
            } else {
                set = isLast
                    ? (p->isUpscaler ? entry.UpscaleOutputSet(src) : entry.OutputSet(src))
                    : entry.StagingSet(src);
                dst = isLast ? entry.NextOutput() : entry.NextStaging();
            }

            src->Transition(cb,
                            src == entry.base.get() ? VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL : VK_IMAGE_LAYOUT_GENERAL,
                            VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT, VK_ACCESS_SHADER_READ_BIT);
            dst->Transition(cb, VK_IMAGE_LAYOUT_GENERAL,
                            VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT, VK_ACCESS_SHADER_WRITE_BIT);

            vkCmdBindPipeline(cb, VK_PIPELINE_BIND_POINT_COMPUTE, p->pipeline);
            if (p->isUpscaler) {
                UpscalePushConstants pc{src->width, src->height, dst->width, dst->height,
                                        impl->upscalerSharpness, 0};
                vkCmdPushConstants(cb, p->layout, VK_SHADER_STAGE_COMPUTE_BIT, 0, sizeof(pc), &pc);
            } else if (p->isTonemap) {
                TonemapPushConstants pc{src->width, src->height, dst->width, dst->height,
                                        impl->tonemapParams.curve, impl->tonemapParams.brightness,
                                        impl->tonemapParams.exposure, impl->tonemapParams.contrast,
                                        impl->tonemapParams.saturation, impl->tonemapParams.gamma,
                                        impl->tonemapParams.softStretch};
                vkCmdPushConstants(cb, p->layout, VK_SHADER_STAGE_COMPUTE_BIT, 0, sizeof(pc), &pc);
            } else if (p->isPostFX) {
                PostFXPushConstants pc{src->width, src->height, dst->width, dst->height,
                                       p->effectId, p->strength};
                vkCmdPushConstants(cb, p->layout, VK_SHADER_STAGE_COMPUTE_BIT, 0, sizeof(pc), &pc);
            } else {
                BasicPushConstants pc{src->width, src->height, dst->width, dst->height};
                vkCmdPushConstants(cb, p->layout, VK_SHADER_STAGE_COMPUTE_BIT, 0, sizeof(pc), &pc);
            }
            vkCmdBindDescriptorSets(cb, VK_PIPELINE_BIND_POINT_COMPUTE, p->layout, 0, 1, &set, 0, nullptr);
            if (p == &impl->copyRgbaPipeline)
                vkCmdDispatch(cb, (src->width + 31) / 32, (src->height + 7) / 8, 1);
            else if (p->isUpscaler)
                vkCmdDispatch(cb, (dst->width + 15) / 16, (dst->height + 15) / 16, 1);
            else
                vkCmdDispatch(cb, (src->width + 15) / 16, (src->height + 15) / 16, 1);
            src = dst;
        }

        vkEndCommandBuffer(cb);
    }

    bool imported = false;
    if (syncFd >= 0 && impl->pfnImportSemaphoreFdKHR) {
        VkImportSemaphoreFdInfoKHR ii{VK_STRUCTURE_TYPE_IMPORT_SEMAPHORE_FD_INFO_KHR};
        ii.semaphore = waitSem;
        ii.flags = VK_SEMAPHORE_IMPORT_TEMPORARY_BIT;
        ii.handleType = VK_EXTERNAL_SEMAPHORE_HANDLE_TYPE_SYNC_FD_BIT;
        ii.fd = syncFd;
        imported = (impl->pfnImportSemaphoreFdKHR(impl->device, &ii) == VK_SUCCESS);
        if (imported && consumedInputFence) *consumedInputFence = true;
    }

    VkPipelineStageFlags waitStage = blitOnly ? VK_PIPELINE_STAGE_TRANSFER_BIT : VK_PIPELINE_STAGE_ALL_COMMANDS_BIT;
    VkSubmitInfo si{VK_STRUCTURE_TYPE_SUBMIT_INFO};
    si.waitSemaphoreCount = imported ? 1 : 0;
    si.pWaitSemaphores = imported ? &waitSem : nullptr;
    si.pWaitDstStageMask = imported ? &waitStage : nullptr;
    si.commandBufferCount = 1;
    si.pCommandBuffers = &cb;
    si.signalSemaphoreCount = 1;
    si.pSignalSemaphores = &signalSem;
    if (vkQueueSubmit(impl->queue, 1, &si, fence) != VK_SUCCESS) {
        return {};
    }

    int outFd = -1;
    if (impl->pfnGetSemaphoreFdKHR) {
        VkSemaphoreGetFdInfoKHR gfi{VK_STRUCTURE_TYPE_SEMAPHORE_GET_FD_INFO_KHR};
        gfi.semaphore = signalSem;
        gfi.handleType = VK_EXTERNAL_SEMAPHORE_HANDLE_TYPE_SYNC_FD_BIT;
        impl->pfnGetSemaphoreFdKHR(impl->device, &gfi, &outFd);
    }

    entry.ring.pos = (slot + 1) % 4;
    return {dst->buffer, outFd, dst->width, dst->height};
}

void DisplayXEffectProcessor::EvictUnused(const std::unordered_set<uint64_t> &liveDrawableIds) {
    std::lock_guard lock(impl->mutex);
    if (impl->cache.empty()) return;
    for (auto it = impl->cache.begin(); it != impl->cache.end();) {
        if (!liveDrawableIds.count(it->first)) {
            impl->DestroyEntryLocked(it->second);
            it = impl->cache.erase(it);
        } else {
            ++it;
        }
    }
}

void DisplayXEffectProcessor::Reset() {
    std::lock_guard lock(impl->mutex);
    impl->ShutdownLocked();
    impl->initFailed = false;
}

} // namespace ludashi::x11
