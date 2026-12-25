#include "displayx_zerofg.hpp"
#include "zerofg_caps.hpp"
#include "zerofg_displayx_pacer.hpp"
#include "zerofg_engine.hpp"

#include "../vulkan/VulkanDriver.h"
#include "upscale_fsr_rcas_spv.h"
#include "upscale_fsr_spv.h"
#include "upscale_lanczos_spv.h"
#include "upscale_lsr_spv.h"
#include "upscale_sgsr_spv.h"

#include <android/log.h>
#include <dlfcn.h>
#include <poll.h>
#include <unistd.h>
#include <vulkan/vulkan.h>
#include <vulkan/vulkan_android.h>

#include <algorithm>
#include <array>
#include <cmath>
#include <cstring>
#include <mutex>
#include <vector>

#define DX_ZFG_LOGI(...) __android_log_print(ANDROID_LOG_INFO, "DisplayX_ZeroFG", __VA_ARGS__)
#define DX_ZFG_LOGW(...) __android_log_print(ANDROID_LOG_WARN, "DisplayX_ZeroFG", __VA_ARGS__)
#define DX_ZFG_LOGE(...) __android_log_print(ANDROID_LOG_ERROR, "DisplayX_ZeroFG", __VA_ARGS__)

namespace ludashi::zerofg_host {

namespace {

constexpr uint32_t kHistorySlots = 3;
constexpr uint32_t kOutputPoolSize = 8;
constexpr uint32_t kBatchSlots = 3;
constexpr uint32_t kMaxCachedImports = 8;
constexpr uint32_t kMaxUpscaleGenDispatches = 4;
constexpr uint32_t kMaxUpscaleDispatches = (kMaxUpscaleGenDispatches + 1) * 2;  // 1 real + up to 4 gen, up to 2 passes each
constexpr uint64_t kFenceWaitTimeoutNs = 250ull * 1000 * 1000;

struct UpscalePushConstants {
    int srcWidth;
    int srcHeight;
    int dstWidth;
    int dstHeight;
    float sharpness;
    int _pad;
};

bool isUpscalerMode(int mode) {
    return mode == 2 || mode == 3 || mode == 4 || mode == 6;
}

struct DxVk {
    PFN_vkGetInstanceProcAddr gipa = nullptr;
    PFN_vkCreateInstance CreateInstance = nullptr;
    PFN_vkDestroyInstance DestroyInstance = nullptr;
    PFN_vkEnumeratePhysicalDevices EnumeratePhysicalDevices = nullptr;
    PFN_vkGetPhysicalDeviceProperties GetPhysicalDeviceProperties = nullptr;
    PFN_vkGetPhysicalDeviceMemoryProperties GetPhysicalDeviceMemoryProperties = nullptr;
    PFN_vkGetPhysicalDeviceFormatProperties GetPhysicalDeviceFormatProperties = nullptr;
    PFN_vkGetPhysicalDeviceQueueFamilyProperties GetPhysicalDeviceQueueFamilyProperties = nullptr;
    PFN_vkEnumerateDeviceExtensionProperties EnumerateDeviceExtensionProperties = nullptr;
    PFN_vkCreateDevice CreateDevice = nullptr;
    PFN_vkGetDeviceProcAddr GetDeviceProcAddr = nullptr;

    PFN_vkDestroyDevice DestroyDevice = nullptr;
    PFN_vkGetDeviceQueue GetDeviceQueue = nullptr;
    PFN_vkDeviceWaitIdle DeviceWaitIdle = nullptr;
    PFN_vkCreateCommandPool CreateCommandPool = nullptr;
    PFN_vkDestroyCommandPool DestroyCommandPool = nullptr;
    PFN_vkAllocateCommandBuffers AllocateCommandBuffers = nullptr;
    PFN_vkResetCommandBuffer ResetCommandBuffer = nullptr;
    PFN_vkBeginCommandBuffer BeginCommandBuffer = nullptr;
    PFN_vkEndCommandBuffer EndCommandBuffer = nullptr;
    PFN_vkCreateImage CreateImage = nullptr;
    PFN_vkDestroyImage DestroyImage = nullptr;
    PFN_vkGetImageMemoryRequirements GetImageMemoryRequirements = nullptr;
    PFN_vkAllocateMemory AllocateMemory = nullptr;
    PFN_vkFreeMemory FreeMemory = nullptr;
    PFN_vkBindImageMemory BindImageMemory = nullptr;
    PFN_vkCreateImageView CreateImageView = nullptr;
    PFN_vkDestroyImageView DestroyImageView = nullptr;
    PFN_vkCreateFence CreateFence = nullptr;
    PFN_vkDestroyFence DestroyFence = nullptr;
    PFN_vkWaitForFences WaitForFences = nullptr;
    PFN_vkResetFences ResetFences = nullptr;
    PFN_vkGetFenceStatus GetFenceStatus = nullptr;
    PFN_vkCreateSemaphore CreateSemaphore = nullptr;
    PFN_vkDestroySemaphore DestroySemaphore = nullptr;
    PFN_vkImportSemaphoreFdKHR ImportSemaphoreFdKHR = nullptr;
    PFN_vkQueueSubmit QueueSubmit = nullptr;
    PFN_vkCmdPipelineBarrier CmdPipelineBarrier = nullptr;
    PFN_vkCmdCopyImage CmdCopyImage = nullptr;
    PFN_vkCmdBlitImage CmdBlitImage = nullptr;
    PFN_vkGetAndroidHardwareBufferPropertiesANDROID GetAndroidHardwareBufferPropertiesANDROID = nullptr;

    // Optional compute upscaler dispatch (loaded lazily via the same device)
    PFN_vkCreateSampler CreateSampler = nullptr;
    PFN_vkDestroySampler DestroySampler = nullptr;
    PFN_vkCreateDescriptorSetLayout CreateDescriptorSetLayout = nullptr;
    PFN_vkDestroyDescriptorSetLayout DestroyDescriptorSetLayout = nullptr;
    PFN_vkCreateDescriptorPool CreateDescriptorPool = nullptr;
    PFN_vkDestroyDescriptorPool DestroyDescriptorPool = nullptr;
    PFN_vkAllocateDescriptorSets AllocateDescriptorSets = nullptr;
    PFN_vkUpdateDescriptorSets UpdateDescriptorSets = nullptr;
    PFN_vkCreatePipelineLayout CreatePipelineLayout = nullptr;
    PFN_vkDestroyPipelineLayout DestroyPipelineLayout = nullptr;
    PFN_vkCreateShaderModule CreateShaderModule = nullptr;
    PFN_vkDestroyShaderModule DestroyShaderModule = nullptr;
    PFN_vkCreateComputePipelines CreateComputePipelines = nullptr;
    PFN_vkDestroyPipeline DestroyPipeline = nullptr;
    PFN_vkCmdBindPipeline CmdBindPipeline = nullptr;
    PFN_vkCmdBindDescriptorSets CmdBindDescriptorSets = nullptr;
    PFN_vkCmdPushConstants CmdPushConstants = nullptr;
    PFN_vkCmdDispatch CmdDispatch = nullptr;

    bool hasUpscaleCompute() const {
        return CreateSampler && DestroySampler && CreateDescriptorSetLayout &&
               DestroyDescriptorSetLayout && CreateDescriptorPool && DestroyDescriptorPool &&
               AllocateDescriptorSets && UpdateDescriptorSets && CreatePipelineLayout &&
               DestroyPipelineLayout && CreateShaderModule && DestroyShaderModule &&
               CreateComputePipelines && DestroyPipeline && CmdBindPipeline &&
               CmdBindDescriptorSets && CmdPushConstants && CmdDispatch;
    }

    bool loadInstance(PFN_vkGetInstanceProcAddr proc, VkInstance instance) {
        gipa = proc;
        auto i = [&](const char* name) { return gipa(instance, name); };
        DestroyInstance = reinterpret_cast<PFN_vkDestroyInstance>(i("vkDestroyInstance"));
        EnumeratePhysicalDevices = reinterpret_cast<PFN_vkEnumeratePhysicalDevices>(i("vkEnumeratePhysicalDevices"));
        GetPhysicalDeviceProperties = reinterpret_cast<PFN_vkGetPhysicalDeviceProperties>(i("vkGetPhysicalDeviceProperties"));
        GetPhysicalDeviceMemoryProperties = reinterpret_cast<PFN_vkGetPhysicalDeviceMemoryProperties>(i("vkGetPhysicalDeviceMemoryProperties"));
        GetPhysicalDeviceFormatProperties = reinterpret_cast<PFN_vkGetPhysicalDeviceFormatProperties>(i("vkGetPhysicalDeviceFormatProperties"));
        GetPhysicalDeviceQueueFamilyProperties = reinterpret_cast<PFN_vkGetPhysicalDeviceQueueFamilyProperties>(i("vkGetPhysicalDeviceQueueFamilyProperties"));
        EnumerateDeviceExtensionProperties = reinterpret_cast<PFN_vkEnumerateDeviceExtensionProperties>(i("vkEnumerateDeviceExtensionProperties"));
        CreateDevice = reinterpret_cast<PFN_vkCreateDevice>(i("vkCreateDevice"));
        GetDeviceProcAddr = reinterpret_cast<PFN_vkGetDeviceProcAddr>(i("vkGetDeviceProcAddr"));
        return DestroyInstance && EnumeratePhysicalDevices && GetPhysicalDeviceProperties &&
               GetPhysicalDeviceMemoryProperties && GetPhysicalDeviceFormatProperties &&
               GetPhysicalDeviceQueueFamilyProperties && EnumerateDeviceExtensionProperties &&
               CreateDevice && GetDeviceProcAddr;
    }

    bool loadDevice(VkDevice device) {
        auto d = [&](const char* name) { return GetDeviceProcAddr(device, name); };
        DestroyDevice = reinterpret_cast<PFN_vkDestroyDevice>(d("vkDestroyDevice"));
        GetDeviceQueue = reinterpret_cast<PFN_vkGetDeviceQueue>(d("vkGetDeviceQueue"));
        DeviceWaitIdle = reinterpret_cast<PFN_vkDeviceWaitIdle>(d("vkDeviceWaitIdle"));
        CreateCommandPool = reinterpret_cast<PFN_vkCreateCommandPool>(d("vkCreateCommandPool"));
        DestroyCommandPool = reinterpret_cast<PFN_vkDestroyCommandPool>(d("vkDestroyCommandPool"));
        AllocateCommandBuffers = reinterpret_cast<PFN_vkAllocateCommandBuffers>(d("vkAllocateCommandBuffers"));
        ResetCommandBuffer = reinterpret_cast<PFN_vkResetCommandBuffer>(d("vkResetCommandBuffer"));
        BeginCommandBuffer = reinterpret_cast<PFN_vkBeginCommandBuffer>(d("vkBeginCommandBuffer"));
        EndCommandBuffer = reinterpret_cast<PFN_vkEndCommandBuffer>(d("vkEndCommandBuffer"));
        CreateImage = reinterpret_cast<PFN_vkCreateImage>(d("vkCreateImage"));
        DestroyImage = reinterpret_cast<PFN_vkDestroyImage>(d("vkDestroyImage"));
        GetImageMemoryRequirements = reinterpret_cast<PFN_vkGetImageMemoryRequirements>(d("vkGetImageMemoryRequirements"));
        AllocateMemory = reinterpret_cast<PFN_vkAllocateMemory>(d("vkAllocateMemory"));
        FreeMemory = reinterpret_cast<PFN_vkFreeMemory>(d("vkFreeMemory"));
        BindImageMemory = reinterpret_cast<PFN_vkBindImageMemory>(d("vkBindImageMemory"));
        CreateImageView = reinterpret_cast<PFN_vkCreateImageView>(d("vkCreateImageView"));
        DestroyImageView = reinterpret_cast<PFN_vkDestroyImageView>(d("vkDestroyImageView"));
        CreateFence = reinterpret_cast<PFN_vkCreateFence>(d("vkCreateFence"));
        DestroyFence = reinterpret_cast<PFN_vkDestroyFence>(d("vkDestroyFence"));
        WaitForFences = reinterpret_cast<PFN_vkWaitForFences>(d("vkWaitForFences"));
        ResetFences = reinterpret_cast<PFN_vkResetFences>(d("vkResetFences"));
        GetFenceStatus = reinterpret_cast<PFN_vkGetFenceStatus>(d("vkGetFenceStatus"));
        CreateSemaphore = reinterpret_cast<PFN_vkCreateSemaphore>(d("vkCreateSemaphore"));
        DestroySemaphore = reinterpret_cast<PFN_vkDestroySemaphore>(d("vkDestroySemaphore"));
        ImportSemaphoreFdKHR = reinterpret_cast<PFN_vkImportSemaphoreFdKHR>(d("vkImportSemaphoreFdKHR"));
        QueueSubmit = reinterpret_cast<PFN_vkQueueSubmit>(d("vkQueueSubmit"));
        CmdPipelineBarrier = reinterpret_cast<PFN_vkCmdPipelineBarrier>(d("vkCmdPipelineBarrier"));
        CmdCopyImage = reinterpret_cast<PFN_vkCmdCopyImage>(d("vkCmdCopyImage"));
        CmdBlitImage = reinterpret_cast<PFN_vkCmdBlitImage>(d("vkCmdBlitImage"));
        GetAndroidHardwareBufferPropertiesANDROID =
            reinterpret_cast<PFN_vkGetAndroidHardwareBufferPropertiesANDROID>(
                d("vkGetAndroidHardwareBufferPropertiesANDROID"));

        CreateSampler = reinterpret_cast<PFN_vkCreateSampler>(d("vkCreateSampler"));
        DestroySampler = reinterpret_cast<PFN_vkDestroySampler>(d("vkDestroySampler"));
        CreateDescriptorSetLayout = reinterpret_cast<PFN_vkCreateDescriptorSetLayout>(d("vkCreateDescriptorSetLayout"));
        DestroyDescriptorSetLayout = reinterpret_cast<PFN_vkDestroyDescriptorSetLayout>(d("vkDestroyDescriptorSetLayout"));
        CreateDescriptorPool = reinterpret_cast<PFN_vkCreateDescriptorPool>(d("vkCreateDescriptorPool"));
        DestroyDescriptorPool = reinterpret_cast<PFN_vkDestroyDescriptorPool>(d("vkDestroyDescriptorPool"));
        AllocateDescriptorSets = reinterpret_cast<PFN_vkAllocateDescriptorSets>(d("vkAllocateDescriptorSets"));
        UpdateDescriptorSets = reinterpret_cast<PFN_vkUpdateDescriptorSets>(d("vkUpdateDescriptorSets"));
        CreatePipelineLayout = reinterpret_cast<PFN_vkCreatePipelineLayout>(d("vkCreatePipelineLayout"));
        DestroyPipelineLayout = reinterpret_cast<PFN_vkDestroyPipelineLayout>(d("vkDestroyPipelineLayout"));
        CreateShaderModule = reinterpret_cast<PFN_vkCreateShaderModule>(d("vkCreateShaderModule"));
        DestroyShaderModule = reinterpret_cast<PFN_vkDestroyShaderModule>(d("vkDestroyShaderModule"));
        CreateComputePipelines = reinterpret_cast<PFN_vkCreateComputePipelines>(d("vkCreateComputePipelines"));
        DestroyPipeline = reinterpret_cast<PFN_vkDestroyPipeline>(d("vkDestroyPipeline"));
        CmdBindPipeline = reinterpret_cast<PFN_vkCmdBindPipeline>(d("vkCmdBindPipeline"));
        CmdBindDescriptorSets = reinterpret_cast<PFN_vkCmdBindDescriptorSets>(d("vkCmdBindDescriptorSets"));
        CmdPushConstants = reinterpret_cast<PFN_vkCmdPushConstants>(d("vkCmdPushConstants"));
        CmdDispatch = reinterpret_cast<PFN_vkCmdDispatch>(d("vkCmdDispatch"));

        return DestroyDevice && GetDeviceQueue && DeviceWaitIdle && CreateCommandPool &&
               DestroyCommandPool && AllocateCommandBuffers && ResetCommandBuffer &&
               BeginCommandBuffer && EndCommandBuffer && CreateImage && DestroyImage &&
               GetImageMemoryRequirements && AllocateMemory && FreeMemory && BindImageMemory &&
               CreateImageView && DestroyImageView && CreateFence && DestroyFence &&
               WaitForFences && ResetFences && CreateSemaphore && DestroySemaphore &&
               QueueSubmit && CmdPipelineBarrier && CmdCopyImage && CmdBlitImage &&
               GetAndroidHardwareBufferPropertiesANDROID;
    }
};

uint32_t findMemType(const VkPhysicalDeviceMemoryProperties& props,
                     uint32_t filter, VkMemoryPropertyFlags flags) {
    for (uint32_t i = 0; i < props.memoryTypeCount; ++i) {
        if ((filter & (1u << i)) && (props.memoryTypes[i].propertyFlags & flags) == flags) {
            return i;
        }
    }
    return UINT32_MAX;
}

void imgBarrier(const DxVk& vk, VkCommandBuffer cmd, VkImage image,
                VkImageLayout oldL, VkImageLayout newL,
                VkAccessFlags srcA, VkAccessFlags dstA,
                VkPipelineStageFlags srcS, VkPipelineStageFlags dstS,
                uint32_t srcQueue = VK_QUEUE_FAMILY_IGNORED,
                uint32_t dstQueue = VK_QUEUE_FAMILY_IGNORED) {
    VkImageMemoryBarrier b{};
    b.sType = VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER;
    b.oldLayout = oldL;
    b.newLayout = newL;
    b.srcQueueFamilyIndex = srcQueue;
    b.dstQueueFamilyIndex = dstQueue;
    b.image = image;
    b.subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
    b.srcAccessMask = srcA;
    b.dstAccessMask = dstA;
    vk.CmdPipelineBarrier(cmd, srcS, dstS, 0, 0, nullptr, 0, nullptr, 1, &b);
}

VkFormat ahbFormatToVk(uint32_t ahbFmt) {
    switch (ahbFmt) {
        case AHARDWAREBUFFER_FORMAT_R8G8B8A8_UNORM:
        case AHARDWAREBUFFER_FORMAT_R8G8B8X8_UNORM:
            return VK_FORMAT_R8G8B8A8_UNORM;
        case 5:  // HAL_PIXEL_FORMAT_BGRA_8888
            return VK_FORMAT_B8G8R8A8_UNORM;
        case AHARDWAREBUFFER_FORMAT_R10G10B10A2_UNORM:
            return VK_FORMAT_A2B10G10R10_UNORM_PACK32;
        case AHARDWAREBUFFER_FORMAT_R16G16B16A16_FLOAT:
            return VK_FORMAT_R16G16B16A16_SFLOAT;
        default:
            return VK_FORMAT_R8G8B8A8_UNORM;
    }
}

void waitSyncFdCpu(int fd) {
    if (fd < 0) return;
    struct pollfd pfd{};
    pfd.fd = fd;
    pfd.events = POLLIN;
    poll(&pfd, 1, 200);
}

struct HistorySlot {
    VkImage image = VK_NULL_HANDLE;
    VkDeviceMemory memory = VK_NULL_HANDLE;
    VkImageView view = VK_NULL_HANDLE;
    VkFormat format = VK_FORMAT_UNDEFINED;
    uint32_t width = 0;
    uint32_t height = 0;
    uint64_t sequence = 0;
};

struct OutputAhbSlot {
    AHardwareBuffer* ahb = nullptr;
    VkImage image = VK_NULL_HANDLE;
    VkDeviceMemory memory = VK_NULL_HANDLE;
    VkImageView view = VK_NULL_HANDLE;
    VkFormat format = VK_FORMAT_R8G8B8A8_UNORM;
    VkImageUsageFlags usage = 0;
    uint32_t width = 0;
    uint32_t height = 0;
    std::shared_ptr<std::atomic<int>> inUse = std::make_shared<std::atomic<int>>(0);
};

struct CachedImport {
    AHardwareBuffer* ahb = nullptr;
    VkImage image = VK_NULL_HANDLE;
    VkDeviceMemory memory = VK_NULL_HANDLE;
    VkImageView view = VK_NULL_HANDLE;
    VkFormat format = VK_FORMAT_UNDEFINED;
    uint32_t width = 0;
    uint32_t height = 0;
    uint64_t lastUsed = 0;
};

struct BatchSlot {
    VkCommandBuffer cmd = VK_NULL_HANDLE;
    VkFence fence = VK_NULL_HANDLE;
    VkSemaphore acquireSem = VK_NULL_HANDLE;
};

}  // namespace

struct DisplayXZeroFgSession::Impl {
    mutable std::mutex mutex;
    DisplayXZeroFgConfig config{};
    std::string driverPath;
    std::string libraryName;
    std::string nativeLibDir;

    void* driverHandle = nullptr;
    bool driverIsCustom = false;
    bool initAttempted = false;
    bool initialized = false;
    bool supported = false;
    bool overlayUsageOk = true;
    bool hasForeignQueue = false;
    bool hasExternalSemFd = false;

    DxVk vk{};
    VkInstance instance = VK_NULL_HANDLE;
    VkPhysicalDevice physicalDevice = VK_NULL_HANDLE;
    VkDevice device = VK_NULL_HANDLE;
    VkQueue queue = VK_NULL_HANDLE;
    uint32_t queueFamilyIndex = 0;
    VkPhysicalDeviceMemoryProperties memProps{};
    zerofg::Capabilities zfgCaps{};
    VkCommandPool cmdPool = VK_NULL_HANDLE;

    std::shared_ptr<ZeroFgEngine> engine;
    DisplayXZeroFGPacer pacer;

    std::array<HistorySlot, kHistorySlots> history{};
    std::array<OutputAhbSlot, kOutputPoolSize> outputPool{};
    std::array<BatchSlot, kBatchSlots> batches{};
    std::vector<CachedImport> importCache;
    uint64_t importTick = 0;

    VkFormat historyFormat = VK_FORMAT_UNDEFINED;
    uint32_t activeWidth = 0;
    uint32_t activeHeight = 0;
    uint32_t activeOutWidth = 0;
    uint32_t activeOutHeight = 0;
    bool activeOutUpscale = false;
    bool activeOutRcas = false;
    uint32_t historyWriteSlot = 0;
    uint32_t prevSlot = 0;
    uint32_t currSlot = 0;
    bool hasPrev = false;
    bool hasCurr = false;
    uint64_t nextSequence = 1;
    uint32_t nextBatch = 0;
    int32_t lastSubmittedBatch = -1;
    uint32_t nextOutput = 0;

    // Lazy post-ZeroFG compute upscaler resources (only created when upscaling dst > src)
    HistorySlot workOut{};
    HistorySlot rcasIntermediate{};
    VkSampler upscaleSampler = VK_NULL_HANDLE;
    VkDescriptorSetLayout upscaleSetLayout = VK_NULL_HANDLE;
    VkPipelineLayout upscalePipeLayout = VK_NULL_HANDLE;
    VkDescriptorPool upscaleDescPool = VK_NULL_HANDLE;
    std::array<VkDescriptorSet, kMaxUpscaleDispatches> upscaleSets{};
    VkPipeline upscaleSgsrPipe = VK_NULL_HANDLE;
    VkPipeline upscaleFsrPipe = VK_NULL_HANDLE;
    VkPipeline upscaleFsrRcasPipe = VK_NULL_HANDLE;
    VkPipeline upscaleLanczosPipe = VK_NULL_HANDLE;
    VkPipeline upscaleLsrPipe = VK_NULL_HANDLE;
    int lastLoggedUpscaleMode = -1;
    uint32_t lastLoggedUpscaleSrcW = 0, lastLoggedUpscaleSrcH = 0;
    uint32_t lastLoggedUpscaleDstW = 0, lastLoggedUpscaleDstH = 0;
    float lastLoggedUpscaleSharp = -1.0f;

    std::atomic<uint64_t> generatedCount{0};
    std::atomic<bool> activeFlag{false};
    std::atomic<bool> supportedFlag{false};
    std::atomic<bool> requestedFlag{false};

    ~Impl() {
        ShutdownLocked();
    }

    bool TryInitWithDriverLocked(void* handle, bool isCustom) {
        auto proc = reinterpret_cast<PFN_vkGetInstanceProcAddr>(
            dlsym(handle, "vkGetInstanceProcAddr"));
        if (!proc) return false;

        auto createInst = reinterpret_cast<PFN_vkCreateInstance>(proc(nullptr, "vkCreateInstance"));
        if (!createInst) return false;

        auto enumVer = reinterpret_cast<PFN_vkEnumerateInstanceVersion>(
            proc(nullptr, "vkEnumerateInstanceVersion"));
        uint32_t instApi = VK_API_VERSION_1_0;
        if (enumVer && enumVer(&instApi) == VK_SUCCESS) {
            instApi = std::min(instApi, static_cast<uint32_t>(VK_API_VERSION_1_3));
        } else {
            instApi = VK_API_VERSION_1_1;
        }
        if (instApi < VK_API_VERSION_1_3) {
            DX_ZFG_LOGW("Driver (%s) instance API 0x%x < Vulkan 1.3",
                        isCustom ? "custom" : "system", instApi);
            return false;
        }

        VkApplicationInfo appInfo{};
        appInfo.sType = VK_STRUCTURE_TYPE_APPLICATION_INFO;
        appInfo.pApplicationName = "DisplayXZeroFG";
        appInfo.apiVersion = instApi;

        VkInstanceCreateInfo ici{};
        ici.sType = VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO;
        ici.pApplicationInfo = &appInfo;
        if (createInst(&ici, nullptr, &instance) != VK_SUCCESS) {
            instance = VK_NULL_HANDLE;
            return false;
        }

        if (!vk.loadInstance(proc, instance)) {
            CleanupVulkanLocked();
            return false;
        }

        uint32_t devCount = 0;
        if (vk.EnumeratePhysicalDevices(instance, &devCount, nullptr) != VK_SUCCESS || devCount == 0) {
            CleanupVulkanLocked();
            return false;
        }
        std::vector<VkPhysicalDevice> devs(devCount);
        vk.EnumeratePhysicalDevices(instance, &devCount, devs.data());
        physicalDevice = devs[0];

        const auto probe = ProbeZeroFgFeatures(proc, instance, physicalDevice, instApi);
        if (!probe.meetsMinimumRequirements()) {
            DX_ZFG_LOGW("Driver (%s) lacks Vulkan 1.3 ZeroFG requirements (api13=%d sync2=%d extFmt=%d)",
                        isCustom ? "custom" : "system",
                        int(probe.api13Supported), int(probe.synchronization2Supported),
                        int(probe.extendedStorageFormatsSupported));
            CleanupVulkanLocked();
            return false;
        }

        uint32_t qCount = 0;
        vk.GetPhysicalDeviceQueueFamilyProperties(physicalDevice, &qCount, nullptr);
        std::vector<VkQueueFamilyProperties> qProps(qCount);
        vk.GetPhysicalDeviceQueueFamilyProperties(physicalDevice, &qCount, qProps.data());
        queueFamilyIndex = UINT32_MAX;
        for (uint32_t i = 0; i < qCount; ++i) {
            if ((qProps[i].queueFlags & (VK_QUEUE_COMPUTE_BIT | VK_QUEUE_GRAPHICS_BIT)) ==
                (VK_QUEUE_COMPUTE_BIT | VK_QUEUE_GRAPHICS_BIT)) {
                queueFamilyIndex = i;
                break;
            }
        }
        if (queueFamilyIndex == UINT32_MAX) {
            for (uint32_t i = 0; i < qCount; ++i) {
                if (qProps[i].queueFlags & VK_QUEUE_COMPUTE_BIT) {
                    queueFamilyIndex = i;
                    break;
                }
            }
        }
        if (queueFamilyIndex == UINT32_MAX) {
            CleanupVulkanLocked();
            return false;
        }

        uint32_t extCount = 0;
        vk.EnumerateDeviceExtensionProperties(physicalDevice, nullptr, &extCount, nullptr);
        std::vector<VkExtensionProperties> availExts(extCount);
        if (extCount > 0) {
            vk.EnumerateDeviceExtensionProperties(physicalDevice, nullptr, &extCount, availExts.data());
        }
        auto hasExt = [&](const char* name) {
            for (const auto& e : availExts) {
                if (std::strcmp(e.extensionName, name) == 0) return true;
            }
            return false;
        };

        if (!hasExt(VK_ANDROID_EXTERNAL_MEMORY_ANDROID_HARDWARE_BUFFER_EXTENSION_NAME)) {
            DX_ZFG_LOGW("Driver lacks AHB external memory extension");
            CleanupVulkanLocked();
            return false;
        }

        std::vector<const char*> exts = {
            VK_ANDROID_EXTERNAL_MEMORY_ANDROID_HARDWARE_BUFFER_EXTENSION_NAME,
        };
        hasForeignQueue = hasExt(VK_EXT_QUEUE_FAMILY_FOREIGN_EXTENSION_NAME);
        if (hasForeignQueue) exts.push_back(VK_EXT_QUEUE_FAMILY_FOREIGN_EXTENSION_NAME);
        hasExternalSemFd = hasExt(VK_KHR_EXTERNAL_SEMAPHORE_FD_EXTENSION_NAME);
        if (hasExternalSemFd) exts.push_back(VK_KHR_EXTERNAL_SEMAPHORE_FD_EXTENSION_NAME);
        if (hasExt(VK_KHR_SAMPLER_YCBCR_CONVERSION_EXTENSION_NAME))
            exts.push_back(VK_KHR_SAMPLER_YCBCR_CONVERSION_EXTENSION_NAME);
        if (hasExt(VK_KHR_EXTERNAL_MEMORY_EXTENSION_NAME))
            exts.push_back(VK_KHR_EXTERNAL_MEMORY_EXTENSION_NAME);
        if (hasExt(VK_KHR_DEDICATED_ALLOCATION_EXTENSION_NAME))
            exts.push_back(VK_KHR_DEDICATED_ALLOCATION_EXTENSION_NAME);
        if (hasExt(VK_KHR_GET_MEMORY_REQUIREMENTS_2_EXTENSION_NAME))
            exts.push_back(VK_KHR_GET_MEMORY_REQUIREMENTS_2_EXTENSION_NAME);

        bool filterCubicEnabled = false;
        if (probe.filterCubicExtAdvertised) {
            exts.push_back(VK_EXT_FILTER_CUBIC_EXTENSION_NAME);
            filterCubicEnabled = true;
        } else if (probe.filterCubicImgAdvertised) {
            exts.push_back(VK_IMG_FILTER_CUBIC_EXTENSION_NAME);
            filterCubicEnabled = true;
        }

        // Keep normal queue priority (1.0f) — never raise KGSL priority on Turnip Adreno 8xx.
        float priority = 1.0f;
        VkDeviceQueueCreateInfo qci{};
        qci.sType = VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO;
        qci.queueFamilyIndex = queueFamilyIndex;
        qci.queueCount = 1;
        qci.pQueuePriorities = &priority;

        VkPhysicalDeviceFeatures enabledFeatures{};
        enabledFeatures.shaderStorageImageExtendedFormats = VK_TRUE;

        VkPhysicalDeviceVulkan13Features vk13{};
        vk13.sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_VULKAN_1_3_FEATURES;
        vk13.synchronization2 = VK_TRUE;
        vk13.maintenance4 = probe.maintenance4Supported ? VK_TRUE : VK_FALSE;
        vk13.subgroupSizeControl = probe.subgroupSizeControlSupported ? VK_TRUE : VK_FALSE;
        vk13.computeFullSubgroups = probe.computeFullSubgroupsSupported ? VK_TRUE : VK_FALSE;

        VkPhysicalDeviceShaderFloat16Int8Features f16{};
        f16.sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_SHADER_FLOAT16_INT8_FEATURES;
        f16.shaderFloat16 = probe.float16Supported ? VK_TRUE : VK_FALSE;

        void* chain = &vk13;
        if (probe.float16Supported) {
            vk13.pNext = &f16;
        }

        VkDeviceCreateInfo dci{};
        dci.sType = VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO;
        dci.pNext = chain;
        dci.queueCreateInfoCount = 1;
        dci.pQueueCreateInfos = &qci;
        dci.enabledExtensionCount = static_cast<uint32_t>(exts.size());
        dci.ppEnabledExtensionNames = exts.data();
        dci.pEnabledFeatures = &enabledFeatures;

        if (vk.CreateDevice(physicalDevice, &dci, nullptr, &device) != VK_SUCCESS) {
            DX_ZFG_LOGE("vkCreateDevice failed (%s)", isCustom ? "custom" : "system");
            CleanupVulkanLocked();
            return false;
        }
        if (!vk.loadDevice(device)) {
            CleanupVulkanLocked();
            return false;
        }

        vk.GetDeviceQueue(device, queueFamilyIndex, 0, &queue);
        vk.GetPhysicalDeviceMemoryProperties(physicalDevice, &memProps);

        VkCommandPoolCreateInfo cpci{};
        cpci.sType = VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO;
        cpci.flags = VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT;
        cpci.queueFamilyIndex = queueFamilyIndex;
        if (vk.CreateCommandPool(device, &cpci, nullptr, &cmdPool) != VK_SUCCESS) {
            CleanupVulkanLocked();
            return false;
        }

        VkCommandBufferAllocateInfo cbai{};
        cbai.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO;
        cbai.commandPool = cmdPool;
        cbai.level = VK_COMMAND_BUFFER_LEVEL_PRIMARY;
        cbai.commandBufferCount = kBatchSlots;
        VkCommandBuffer cbs[kBatchSlots]{};
        if (vk.AllocateCommandBuffers(device, &cbai, cbs) != VK_SUCCESS) {
            CleanupVulkanLocked();
            return false;
        }
        VkFenceCreateInfo fci{};
        fci.sType = VK_STRUCTURE_TYPE_FENCE_CREATE_INFO;
        fci.flags = VK_FENCE_CREATE_SIGNALED_BIT;
        VkSemaphoreCreateInfo sci{};
        sci.sType = VK_STRUCTURE_TYPE_SEMAPHORE_CREATE_INFO;
        for (uint32_t i = 0; i < kBatchSlots; ++i) {
            batches[i].cmd = cbs[i];
            if (vk.CreateFence(device, &fci, nullptr, &batches[i].fence) != VK_SUCCESS ||
                vk.CreateSemaphore(device, &sci, nullptr, &batches[i].acquireSem) != VK_SUCCESS) {
                CleanupVulkanLocked();
                return false;
            }
        }

        zfgCaps = BuildZeroFgCapabilities(
            probe,
            true,
            true,
            probe.float16Supported,
            probe.maintenance4Supported,
            probe.subgroupSizeControlSupported,
            probe.computeFullSubgroupsSupported,
            filterCubicEnabled);

        engine = std::make_shared<ZeroFgEngine>(
            proc, instance, physicalDevice, device, zfgCaps, ZeroFgEngine::kDefaultFrameContexts);
        engine->Configure(config.multiplier, config.targetRate, config.flowScale, config.refreshRate);

        DX_ZFG_LOGI("DisplayX ZeroFG initialized (%s driver, api=0x%x, fp16=%d, cubic=%d, foreignQ=%d)",
                    isCustom ? "adrenotools" : "system", probe.effectiveApiVersion,
                    int(probe.float16Supported), int(filterCubicEnabled), int(hasForeignQueue));
        return true;
    }

    bool EnsureInitializedLocked() {
        if (initialized) return true;
        if (initAttempted) return false;
        initAttempted = true;

        // 1. Try user-selected adrenotools driver first if configured.
        if (!driverPath.empty() && !libraryName.empty() && !nativeLibDir.empty()) {
            void* custom = openAdrenotoolsDriver(driverPath.c_str(), libraryName.c_str(), nativeLibDir.c_str());
            if (custom) {
                if (TryInitWithDriverLocked(custom, true)) {
                    driverHandle = custom;
                    driverIsCustom = true;
                    initialized = true;
                    supported = true;
                    supportedFlag.store(true, std::memory_order_release);
                    return true;
                }
                dlclose(custom);
                DX_ZFG_LOGW("Adrenotools driver unavailable for DisplayX ZeroFG; falling back to system libvulkan");
            }
        }

        // 2. Fallback to system libvulkan.so.
        void* sys = dlopen("libvulkan.so", RTLD_NOW | RTLD_LOCAL);
        if (sys) {
            if (TryInitWithDriverLocked(sys, false)) {
                driverHandle = sys;
                driverIsCustom = false;
                initialized = true;
                supported = true;
                supportedFlag.store(true, std::memory_order_release);
                return true;
            }
            dlclose(sys);
        }

        supported = false;
        supportedFlag.store(false, std::memory_order_release);
        return false;
    }

    void DestroyImportCacheLocked() {
        for (auto& c : importCache) {
            if (c.view != VK_NULL_HANDLE) vk.DestroyImageView(device, c.view, nullptr);
            if (c.image != VK_NULL_HANDLE) vk.DestroyImage(device, c.image, nullptr);
            if (c.memory != VK_NULL_HANDLE) vk.FreeMemory(device, c.memory, nullptr);
            if (c.ahb) AHardwareBuffer_release(c.ahb);
        }
        importCache.clear();
    }

    void DestroyWorkOutLocked() {
        auto destroySlot = [&](HistorySlot& s) {
            if (s.view != VK_NULL_HANDLE) vk.DestroyImageView(device, s.view, nullptr);
            if (s.image != VK_NULL_HANDLE) vk.DestroyImage(device, s.image, nullptr);
            if (s.memory != VK_NULL_HANDLE) vk.FreeMemory(device, s.memory, nullptr);
            s = {};
        };
        destroySlot(workOut);
        destroySlot(rcasIntermediate);
    }

    void DestroyUpscalerLocked() {
        if (device == VK_NULL_HANDLE) return;
        auto destroyPipe = [&](VkPipeline& p) {
            if (p != VK_NULL_HANDLE && vk.DestroyPipeline) {
                vk.DestroyPipeline(device, p, nullptr);
                p = VK_NULL_HANDLE;
            }
        };
        destroyPipe(upscaleSgsrPipe);
        destroyPipe(upscaleFsrPipe);
        destroyPipe(upscaleFsrRcasPipe);
        destroyPipe(upscaleLanczosPipe);
        destroyPipe(upscaleLsrPipe);
        if (upscaleDescPool != VK_NULL_HANDLE && vk.DestroyDescriptorPool) {
            vk.DestroyDescriptorPool(device, upscaleDescPool, nullptr);
            upscaleDescPool = VK_NULL_HANDLE;
        }
        upscaleSets.fill(VK_NULL_HANDLE);
        if (upscalePipeLayout != VK_NULL_HANDLE && vk.DestroyPipelineLayout) {
            vk.DestroyPipelineLayout(device, upscalePipeLayout, nullptr);
            upscalePipeLayout = VK_NULL_HANDLE;
        }
        if (upscaleSetLayout != VK_NULL_HANDLE && vk.DestroyDescriptorSetLayout) {
            vk.DestroyDescriptorSetLayout(device, upscaleSetLayout, nullptr);
            upscaleSetLayout = VK_NULL_HANDLE;
        }
        if (upscaleSampler != VK_NULL_HANDLE && vk.DestroySampler) {
            vk.DestroySampler(device, upscaleSampler, nullptr);
            upscaleSampler = VK_NULL_HANDLE;
        }
    }

    bool EnsureUpscalerCommonLocked() {
        if (!vk.hasUpscaleCompute()) return false;
        if (upscalePipeLayout != VK_NULL_HANDLE && upscaleDescPool != VK_NULL_HANDLE &&
            upscaleSets[0] != VK_NULL_HANDLE) {
            return true;
        }

        VkSamplerCreateInfo sci{};
        sci.sType = VK_STRUCTURE_TYPE_SAMPLER_CREATE_INFO;
        sci.magFilter = VK_FILTER_LINEAR;
        sci.minFilter = VK_FILTER_LINEAR;
        sci.mipmapMode = VK_SAMPLER_MIPMAP_MODE_NEAREST;
        sci.addressModeU = VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE;
        sci.addressModeV = VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE;
        sci.addressModeW = VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE;
        sci.maxLod = 1.0f;
        if (vk.CreateSampler(device, &sci, nullptr, &upscaleSampler) != VK_SUCCESS) {
            DestroyUpscalerLocked();
            return false;
        }

        VkDescriptorSetLayoutBinding bindings[2]{
            {0, VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, 1, VK_SHADER_STAGE_COMPUTE_BIT, &upscaleSampler},
            {1, VK_DESCRIPTOR_TYPE_STORAGE_IMAGE, 1, VK_SHADER_STAGE_COMPUTE_BIT, nullptr},
        };
        VkDescriptorSetLayoutCreateInfo dslci{};
        dslci.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO;
        dslci.bindingCount = 2;
        dslci.pBindings = bindings;
        if (vk.CreateDescriptorSetLayout(device, &dslci, nullptr, &upscaleSetLayout) != VK_SUCCESS) {
            DestroyUpscalerLocked();
            return false;
        }

        VkPushConstantRange pcr{};
        pcr.stageFlags = VK_SHADER_STAGE_COMPUTE_BIT;
        pcr.offset = 0;
        pcr.size = sizeof(UpscalePushConstants);
        VkPipelineLayoutCreateInfo plci{};
        plci.sType = VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO;
        plci.setLayoutCount = 1;
        plci.pSetLayouts = &upscaleSetLayout;
        plci.pushConstantRangeCount = 1;
        plci.pPushConstantRanges = &pcr;
        if (vk.CreatePipelineLayout(device, &plci, nullptr, &upscalePipeLayout) != VK_SUCCESS) {
            DestroyUpscalerLocked();
            return false;
        }

        VkDescriptorPoolSize poolSizes[2]{
            {VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, kMaxUpscaleDispatches},
            {VK_DESCRIPTOR_TYPE_STORAGE_IMAGE, kMaxUpscaleDispatches},
        };
        VkDescriptorPoolCreateInfo dpci{};
        dpci.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO;
        dpci.maxSets = kMaxUpscaleDispatches;
        dpci.poolSizeCount = 2;
        dpci.pPoolSizes = poolSizes;
        if (vk.CreateDescriptorPool(device, &dpci, nullptr, &upscaleDescPool) != VK_SUCCESS) {
            DestroyUpscalerLocked();
            return false;
        }

        std::array<VkDescriptorSetLayout, kMaxUpscaleDispatches> layouts{};
        layouts.fill(upscaleSetLayout);
        VkDescriptorSetAllocateInfo dsai{};
        dsai.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO;
        dsai.descriptorPool = upscaleDescPool;
        dsai.descriptorSetCount = kMaxUpscaleDispatches;
        dsai.pSetLayouts = layouts.data();
        if (vk.AllocateDescriptorSets(device, &dsai, upscaleSets.data()) != VK_SUCCESS) {
            DestroyUpscalerLocked();
            return false;
        }
        return true;
    }

    VkPipeline GetUpscalerPipelineLocked(int mode) {
        if ((!isUpscalerMode(mode) && mode != 100) || !EnsureUpscalerCommonLocked()) return VK_NULL_HANDLE;
        VkPipeline* slot = nullptr;
        const uint32_t* code = nullptr;
        size_t codeSize = 0;
        if (mode == 2) { slot = &upscaleSgsrPipe; code = upscale_sgsr_spv; codeSize = sizeof(upscale_sgsr_spv); }
        else if (mode == 3) { slot = &upscaleFsrPipe; code = upscale_fsr_spv; codeSize = sizeof(upscale_fsr_spv); }
        else if (mode == 4) { slot = &upscaleLanczosPipe; code = upscale_lanczos_spv; codeSize = sizeof(upscale_lanczos_spv); }
        else if (mode == 6) { slot = &upscaleLsrPipe; code = upscale_lsr_spv; codeSize = sizeof(upscale_lsr_spv); }
        else if (mode == 100) { slot = &upscaleFsrRcasPipe; code = upscale_fsr_rcas_spv; codeSize = sizeof(upscale_fsr_rcas_spv); }
        if (!slot || !code || codeSize == 0) return VK_NULL_HANDLE;
        if (*slot != VK_NULL_HANDLE) return *slot;

        VkShaderModuleCreateInfo smci{};
        smci.sType = VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO;
        smci.codeSize = codeSize;
        smci.pCode = code;
        VkShaderModule mod = VK_NULL_HANDLE;
        if (vk.CreateShaderModule(device, &smci, nullptr, &mod) != VK_SUCCESS) {
            return VK_NULL_HANDLE;
        }
        VkComputePipelineCreateInfo cpci{};
        cpci.sType = VK_STRUCTURE_TYPE_COMPUTE_PIPELINE_CREATE_INFO;
        cpci.stage.sType = VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO;
        cpci.stage.stage = VK_SHADER_STAGE_COMPUTE_BIT;
        cpci.stage.module = mod;
        cpci.stage.pName = "main";
        cpci.layout = upscalePipeLayout;
        const VkResult res = vk.CreateComputePipelines(device, VK_NULL_HANDLE, 1, &cpci, nullptr, slot);
        vk.DestroyShaderModule(device, mod, nullptr);
        if (res != VK_SUCCESS) {
            *slot = VK_NULL_HANDLE;
            return VK_NULL_HANDLE;
        }
        return *slot;
    }

    // Caller must ensure lastSubmittedBatch has completed before calling this, so
    // upscaleSets[setIdx] is not referenced by any in-flight command buffer.
    void RecordUpscaleDispatchLocked(VkCommandBuffer cmd, uint32_t setIdx, VkPipeline pipe,
                                     VkImageView srcView, VkImageView dstView,
                                     uint32_t srcW, uint32_t srcH,
                                     uint32_t dstW, uint32_t dstH, float sharpness) {
        VkDescriptorSet set = upscaleSets[setIdx];
        VkDescriptorImageInfo srcInfo{upscaleSampler, srcView, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL};
        VkDescriptorImageInfo dstInfo{VK_NULL_HANDLE, dstView, VK_IMAGE_LAYOUT_GENERAL};
        VkWriteDescriptorSet writes[2]{};
        writes[0].sType = VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET;
        writes[0].dstSet = set;
        writes[0].dstBinding = 0;
        writes[0].descriptorCount = 1;
        writes[0].descriptorType = VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER;
        writes[0].pImageInfo = &srcInfo;
        writes[1].sType = VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET;
        writes[1].dstSet = set;
        writes[1].dstBinding = 1;
        writes[1].descriptorCount = 1;
        writes[1].descriptorType = VK_DESCRIPTOR_TYPE_STORAGE_IMAGE;
        writes[1].pImageInfo = &dstInfo;
        vk.UpdateDescriptorSets(device, 2, writes, 0, nullptr);

        UpscalePushConstants pc{static_cast<int>(srcW), static_cast<int>(srcH),
                                static_cast<int>(dstW), static_cast<int>(dstH),
                                std::clamp(sharpness, 0.0f, 1.0f), 0};
        vk.CmdBindPipeline(cmd, VK_PIPELINE_BIND_POINT_COMPUTE, pipe);
        vk.CmdPushConstants(cmd, upscalePipeLayout, VK_SHADER_STAGE_COMPUTE_BIT, 0, sizeof(pc), &pc);
        vk.CmdBindDescriptorSets(cmd, VK_PIPELINE_BIND_POINT_COMPUTE, upscalePipeLayout, 0, 1, &set, 0, nullptr);
        vk.CmdDispatch(cmd, (dstW + 15u) / 16u, (dstH + 15u) / 16u, 1u);
    }

    void DestroyHistoryLocked() {
        DestroyWorkOutLocked();
        for (auto& h : history) {
            if (h.view != VK_NULL_HANDLE) vk.DestroyImageView(device, h.view, nullptr);
            if (h.image != VK_NULL_HANDLE) vk.DestroyImage(device, h.image, nullptr);
            if (h.memory != VK_NULL_HANDLE) vk.FreeMemory(device, h.memory, nullptr);
            h = {};
        }
        historyWriteSlot = prevSlot = currSlot = 0;
        hasPrev = hasCurr = false;
    }

    void DestroyOutputPoolLocked() {
        for (auto& s : outputPool) {
            if (s.view != VK_NULL_HANDLE) vk.DestroyImageView(device, s.view, nullptr);
            if (s.image != VK_NULL_HANDLE) vk.DestroyImage(device, s.image, nullptr);
            if (s.memory != VK_NULL_HANDLE) vk.FreeMemory(device, s.memory, nullptr);
            if (s.ahb) AHardwareBuffer_release(s.ahb);
            s.ahb = nullptr;
            s.image = VK_NULL_HANDLE;
            s.memory = VK_NULL_HANDLE;
            s.view = VK_NULL_HANDLE;
            s.width = s.height = 0;
            s.inUse = std::make_shared<std::atomic<int>>(0);
        }
    }

    void CleanupVulkanLocked() {
        if (device != VK_NULL_HANDLE && vk.DeviceWaitIdle) {
            vk.DeviceWaitIdle(device);
        }
        if (engine) {
            engine->Shutdown();
            engine.reset();
        }
        DestroyImportCacheLocked();
        DestroyHistoryLocked();
        DestroyOutputPoolLocked();
        DestroyUpscalerLocked();
        for (auto& b : batches) {
            if (b.fence != VK_NULL_HANDLE && vk.DestroyFence) vk.DestroyFence(device, b.fence, nullptr);
            if (b.acquireSem != VK_NULL_HANDLE && vk.DestroySemaphore) vk.DestroySemaphore(device, b.acquireSem, nullptr);
            b = {};
        }
        if (cmdPool != VK_NULL_HANDLE && vk.DestroyCommandPool) {
            vk.DestroyCommandPool(device, cmdPool, nullptr);
            cmdPool = VK_NULL_HANDLE;
        }
        if (device != VK_NULL_HANDLE && vk.DestroyDevice) {
            vk.DestroyDevice(device, nullptr);
            device = VK_NULL_HANDLE;
        }
        if (instance != VK_NULL_HANDLE && vk.DestroyInstance) {
            vk.DestroyInstance(instance, nullptr);
            instance = VK_NULL_HANDLE;
        }
        physicalDevice = VK_NULL_HANDLE;
        queue = VK_NULL_HANDLE;
        activeWidth = activeHeight = 0;
        activeOutWidth = activeOutHeight = 0;
        activeOutUpscale = false;
        activeOutRcas = false;
        activeFlag.store(false, std::memory_order_release);
    }

    void ShutdownLocked() {
        pacer.Stop();
        lastSubmittedBatch = -1;
        CleanupVulkanLocked();
        if (driverHandle) {
            dlclose(driverHandle);
            driverHandle = nullptr;
        }
        initAttempted = false;
        initialized = false;
        supported = false;
        supportedFlag.store(false, std::memory_order_release);
        activeFlag.store(false, std::memory_order_release);
    }

    bool ImportAhbImageLocked(AHardwareBuffer* ahb, uint32_t width, uint32_t height,
                              VkFormat format, VkImageUsageFlags usage,
                              VkImage& outImg, VkDeviceMemory& outMem, VkImageView& outView) {
        VkAndroidHardwareBufferFormatPropertiesANDROID fmtProps{};
        fmtProps.sType = VK_STRUCTURE_TYPE_ANDROID_HARDWARE_BUFFER_FORMAT_PROPERTIES_ANDROID;
        VkAndroidHardwareBufferPropertiesANDROID bufProps{};
        bufProps.sType = VK_STRUCTURE_TYPE_ANDROID_HARDWARE_BUFFER_PROPERTIES_ANDROID;
        bufProps.pNext = &fmtProps;
        if (vk.GetAndroidHardwareBufferPropertiesANDROID(device, ahb, &bufProps) != VK_SUCCESS) {
            return false;
        }
        const VkFormat actualFmt = fmtProps.format != VK_FORMAT_UNDEFINED ? fmtProps.format : format;

        VkExternalMemoryImageCreateInfo extInfo{};
        extInfo.sType = VK_STRUCTURE_TYPE_EXTERNAL_MEMORY_IMAGE_CREATE_INFO;
        extInfo.handleTypes = VK_EXTERNAL_MEMORY_HANDLE_TYPE_ANDROID_HARDWARE_BUFFER_BIT_ANDROID;

        VkImageCreateInfo ici{};
        ici.sType = VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO;
        ici.pNext = &extInfo;
        ici.imageType = VK_IMAGE_TYPE_2D;
        ici.format = actualFmt;
        ici.extent = {width, height, 1};
        ici.mipLevels = 1;
        ici.arrayLayers = 1;
        ici.samples = VK_SAMPLE_COUNT_1_BIT;
        ici.tiling = VK_IMAGE_TILING_OPTIMAL;
        ici.usage = usage;
        ici.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
        ici.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;
        if (vk.CreateImage(device, &ici, nullptr, &outImg) != VK_SUCCESS) {
            return false;
        }

        uint32_t memIdx = findMemType(memProps, bufProps.memoryTypeBits, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
        if (memIdx == UINT32_MAX) memIdx = findMemType(memProps, bufProps.memoryTypeBits, 0);
        if (memIdx == UINT32_MAX) {
            vk.DestroyImage(device, outImg, nullptr);
            outImg = VK_NULL_HANDLE;
            return false;
        }

        VkImportAndroidHardwareBufferInfoANDROID importInfo{};
        importInfo.sType = VK_STRUCTURE_TYPE_IMPORT_ANDROID_HARDWARE_BUFFER_INFO_ANDROID;
        importInfo.buffer = ahb;

        VkMemoryDedicatedAllocateInfo dedInfo{};
        dedInfo.sType = VK_STRUCTURE_TYPE_MEMORY_DEDICATED_ALLOCATE_INFO;
        dedInfo.pNext = &importInfo;
        dedInfo.image = outImg;

        VkMemoryAllocateInfo mai{};
        mai.sType = VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO;
        mai.pNext = &dedInfo;
        mai.allocationSize = bufProps.allocationSize;
        mai.memoryTypeIndex = memIdx;
        if (vk.AllocateMemory(device, &mai, nullptr, &outMem) != VK_SUCCESS ||
            vk.BindImageMemory(device, outImg, outMem, 0) != VK_SUCCESS) {
            if (outMem != VK_NULL_HANDLE) vk.FreeMemory(device, outMem, nullptr);
            vk.DestroyImage(device, outImg, nullptr);
            outImg = VK_NULL_HANDLE;
            outMem = VK_NULL_HANDLE;
            return false;
        }

        VkImageViewCreateInfo ivci{};
        ivci.sType = VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO;
        ivci.image = outImg;
        ivci.viewType = VK_IMAGE_VIEW_TYPE_2D;
        ivci.format = actualFmt;
        ivci.subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
        if (vk.CreateImageView(device, &ivci, nullptr, &outView) != VK_SUCCESS) {
            vk.FreeMemory(device, outMem, nullptr);
            vk.DestroyImage(device, outImg, nullptr);
            outImg = VK_NULL_HANDLE;
            outMem = VK_NULL_HANDLE;
            outView = VK_NULL_HANDLE;
            return false;
        }
        return true;
    }

    CachedImport* GetOrImportSrcLocked(AHardwareBuffer* ahb, uint32_t w, uint32_t h, uint32_t ahbFmt) {
        ++importTick;
        for (auto& c : importCache) {
            if (c.ahb == ahb && c.width == w && c.height == h) {
                c.lastUsed = importTick;
                return &c;
            }
        }
        if (importCache.size() >= kMaxCachedImports) {
            // Drain GPU before evicting oldest cached import.
            vk.DeviceWaitIdle(device);
            auto oldest = std::min_element(importCache.begin(), importCache.end(),
                                           [](const CachedImport& a, const CachedImport& b) {
                                               return a.lastUsed < b.lastUsed;
                                           });
            if (oldest->view != VK_NULL_HANDLE) vk.DestroyImageView(device, oldest->view, nullptr);
            if (oldest->image != VK_NULL_HANDLE) vk.DestroyImage(device, oldest->image, nullptr);
            if (oldest->memory != VK_NULL_HANDLE) vk.FreeMemory(device, oldest->memory, nullptr);
            if (oldest->ahb) AHardwareBuffer_release(oldest->ahb);
            importCache.erase(oldest);
        }

        CachedImport entry{};
        entry.format = ahbFormatToVk(ahbFmt);
        entry.width = w;
        entry.height = h;
        entry.lastUsed = importTick;
        if (!ImportAhbImageLocked(ahb, w, h, entry.format,
                                  VK_IMAGE_USAGE_TRANSFER_SRC_BIT | VK_IMAGE_USAGE_SAMPLED_BIT,
                                  entry.image, entry.memory, entry.view)) {
            return nullptr;
        }
        AHardwareBuffer_acquire(ahb);
        entry.ahb = ahb;
        importCache.push_back(entry);
        return &importCache.back();
    }

    bool EnsureResourcesForSizeLocked(uint32_t w, uint32_t h, uint32_t outW, uint32_t outH,
                                      bool doUpscale, bool doRcas) {
        if (w < 64 || h < 64 || w > 16384 || h > 16384 ||
            outW < 64 || outH < 64 || outW > 16384 || outH > 16384) return false;
        if (activeWidth == w && activeHeight == h &&
            activeOutWidth == outW && activeOutHeight == outH &&
            activeOutUpscale == doUpscale &&
            activeOutRcas == doRcas &&
            history[0].image != VK_NULL_HANDLE &&
            outputPool[0].ahb != nullptr &&
            (!doUpscale || workOut.image != VK_NULL_HANDLE) &&
            (!doRcas || rcasIntermediate.image != VK_NULL_HANDLE)) {
            return engine->EnsureReady(w, h, historyFormat, VK_FORMAT_R8G8B8A8_UNORM);
        }

        pacer.Flush();
        vk.DeviceWaitIdle(device);
        DestroyImportCacheLocked();
        DestroyHistoryLocked();
        DestroyOutputPoolLocked();

        // Pick A2B10G10R10_UNORM_PACK32 for history when supported (ZeroFG fastest Modern path).
        VkFormat histFmt = VK_FORMAT_R8G8B8A8_UNORM;
        VkFormatProperties fp{};
        vk.GetPhysicalDeviceFormatProperties(physicalDevice, VK_FORMAT_A2B10G10R10_UNORM_PACK32, &fp);
        const VkFormatFeatureFlags histNeeded =
            VK_FORMAT_FEATURE_SAMPLED_IMAGE_BIT |
            VK_FORMAT_FEATURE_SAMPLED_IMAGE_FILTER_LINEAR_BIT |
            VK_FORMAT_FEATURE_BLIT_DST_BIT |
            VK_FORMAT_FEATURE_TRANSFER_DST_BIT;
        if ((fp.optimalTilingFeatures & histNeeded) == histNeeded) {
            histFmt = VK_FORMAT_A2B10G10R10_UNORM_PACK32;
        }
        historyFormat = histFmt;

        for (auto& slot : history) {
            VkImageCreateInfo ici{};
            ici.sType = VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO;
            ici.imageType = VK_IMAGE_TYPE_2D;
            ici.format = histFmt;
            ici.extent = {w, h, 1};
            ici.mipLevels = 1;
            ici.arrayLayers = 1;
            ici.samples = VK_SAMPLE_COUNT_1_BIT;
            ici.tiling = VK_IMAGE_TILING_OPTIMAL;
            ici.usage = VK_IMAGE_USAGE_SAMPLED_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT;
            ici.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
            ici.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;
            if (vk.CreateImage(device, &ici, nullptr, &slot.image) != VK_SUCCESS) {
                DestroyHistoryLocked();
                return false;
            }
            VkMemoryRequirements req{};
            vk.GetImageMemoryRequirements(device, slot.image, &req);
            uint32_t memIdx = findMemType(memProps, req.memoryTypeBits, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
            if (memIdx == UINT32_MAX) {
                DestroyHistoryLocked();
                return false;
            }
            VkMemoryAllocateInfo mai{};
            mai.sType = VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO;
            mai.allocationSize = req.size;
            mai.memoryTypeIndex = memIdx;
            if (vk.AllocateMemory(device, &mai, nullptr, &slot.memory) != VK_SUCCESS ||
                vk.BindImageMemory(device, slot.image, slot.memory, 0) != VK_SUCCESS) {
                DestroyHistoryLocked();
                return false;
            }
            VkImageViewCreateInfo ivci{};
            ivci.sType = VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO;
            ivci.image = slot.image;
            ivci.viewType = VK_IMAGE_VIEW_TYPE_2D;
            ivci.format = histFmt;
            ivci.subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
            if (vk.CreateImageView(device, &ivci, nullptr, &slot.view) != VK_SUCCESS) {
                DestroyHistoryLocked();
                return false;
            }
            slot.format = histFmt;
            slot.width = w;
            slot.height = h;
        }

        if (doUpscale) {
            VkImageCreateInfo ici{};
            ici.sType = VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO;
            ici.imageType = VK_IMAGE_TYPE_2D;
            ici.format = VK_FORMAT_R8G8B8A8_UNORM;
            ici.extent = {w, h, 1};
            ici.mipLevels = 1;
            ici.arrayLayers = 1;
            ici.samples = VK_SAMPLE_COUNT_1_BIT;
            ici.tiling = VK_IMAGE_TILING_OPTIMAL;
            ici.usage = VK_IMAGE_USAGE_STORAGE_BIT | VK_IMAGE_USAGE_SAMPLED_BIT |
                        VK_IMAGE_USAGE_TRANSFER_DST_BIT | VK_IMAGE_USAGE_TRANSFER_SRC_BIT;
            ici.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
            ici.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;
            if (vk.CreateImage(device, &ici, nullptr, &workOut.image) != VK_SUCCESS) {
                DestroyHistoryLocked();
                return false;
            }
            VkMemoryRequirements req{};
            vk.GetImageMemoryRequirements(device, workOut.image, &req);
            uint32_t memIdx = findMemType(memProps, req.memoryTypeBits, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
            if (memIdx == UINT32_MAX) {
                DestroyHistoryLocked();
                return false;
            }
            VkMemoryAllocateInfo mai{};
            mai.sType = VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO;
            mai.allocationSize = req.size;
            mai.memoryTypeIndex = memIdx;
            if (vk.AllocateMemory(device, &mai, nullptr, &workOut.memory) != VK_SUCCESS ||
                vk.BindImageMemory(device, workOut.image, workOut.memory, 0) != VK_SUCCESS) {
                DestroyHistoryLocked();
                return false;
            }
            VkImageViewCreateInfo ivci{};
            ivci.sType = VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO;
            ivci.image = workOut.image;
            ivci.viewType = VK_IMAGE_VIEW_TYPE_2D;
            ivci.format = VK_FORMAT_R8G8B8A8_UNORM;
            ivci.subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
            if (vk.CreateImageView(device, &ivci, nullptr, &workOut.view) != VK_SUCCESS) {
                DestroyHistoryLocked();
                return false;
            }
            workOut.format = VK_FORMAT_R8G8B8A8_UNORM;
            workOut.width = w;
            workOut.height = h;
        }

        if (doRcas) {
            VkImageCreateInfo ici{};
            ici.sType = VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO;
            ici.imageType = VK_IMAGE_TYPE_2D;
            ici.format = VK_FORMAT_R8G8B8A8_UNORM;
            ici.extent = {outW, outH, 1};
            ici.mipLevels = 1;
            ici.arrayLayers = 1;
            ici.samples = VK_SAMPLE_COUNT_1_BIT;
            ici.tiling = VK_IMAGE_TILING_OPTIMAL;
            ici.usage = VK_IMAGE_USAGE_STORAGE_BIT | VK_IMAGE_USAGE_SAMPLED_BIT |
                        VK_IMAGE_USAGE_TRANSFER_DST_BIT | VK_IMAGE_USAGE_TRANSFER_SRC_BIT;
            ici.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
            ici.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;
            if (vk.CreateImage(device, &ici, nullptr, &rcasIntermediate.image) != VK_SUCCESS) {
                DestroyHistoryLocked();
                return false;
            }
            VkMemoryRequirements req{};
            vk.GetImageMemoryRequirements(device, rcasIntermediate.image, &req);
            uint32_t memIdx = findMemType(memProps, req.memoryTypeBits, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
            if (memIdx == UINT32_MAX) {
                DestroyHistoryLocked();
                return false;
            }
            VkMemoryAllocateInfo mai{};
            mai.sType = VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO;
            mai.allocationSize = req.size;
            mai.memoryTypeIndex = memIdx;
            if (vk.AllocateMemory(device, &mai, nullptr, &rcasIntermediate.memory) != VK_SUCCESS ||
                vk.BindImageMemory(device, rcasIntermediate.image, rcasIntermediate.memory, 0) != VK_SUCCESS) {
                DestroyHistoryLocked();
                return false;
            }
            VkImageViewCreateInfo ivci{};
            ivci.sType = VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO;
            ivci.image = rcasIntermediate.image;
            ivci.viewType = VK_IMAGE_VIEW_TYPE_2D;
            ivci.format = VK_FORMAT_R8G8B8A8_UNORM;
            ivci.subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
            if (vk.CreateImageView(device, &ivci, nullptr, &rcasIntermediate.view) != VK_SUCCESS) {
                DestroyHistoryLocked();
                return false;
            }
            rcasIntermediate.format = VK_FORMAT_R8G8B8A8_UNORM;
            rcasIntermediate.width = outW;
            rcasIntermediate.height = outH;
        }

        const VkImageUsageFlags outUsage = doUpscale
            ? (VK_IMAGE_USAGE_STORAGE_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT | VK_IMAGE_USAGE_SAMPLED_BIT)
            : (VK_IMAGE_USAGE_TRANSFER_DST_BIT | VK_IMAGE_USAGE_SAMPLED_BIT);
        for (auto& outSlot : outputPool) {
            AHardwareBuffer_Desc desc{};
            desc.width = outW;
            desc.height = outH;
            desc.layers = 1;
            desc.format = AHARDWAREBUFFER_FORMAT_R8G8B8A8_UNORM;
            desc.usage = AHARDWAREBUFFER_USAGE_GPU_SAMPLED_IMAGE |
                         AHARDWAREBUFFER_USAGE_GPU_FRAMEBUFFER |
                         (overlayUsageOk ? static_cast<uint64_t>(AHARDWAREBUFFER_USAGE_COMPOSER_OVERLAY) : 0ull);
            AHardwareBuffer* ahb = nullptr;
            if (AHardwareBuffer_allocate(&desc, &ahb) != 0) {
                overlayUsageOk = false;
                desc.usage &= ~AHARDWAREBUFFER_USAGE_COMPOSER_OVERLAY;
                if (AHardwareBuffer_allocate(&desc, &ahb) != 0) {
                    DestroyOutputPoolLocked();
                    DestroyHistoryLocked();
                    return false;
                }
            }
            if (!ImportAhbImageLocked(ahb, outW, outH, VK_FORMAT_R8G8B8A8_UNORM, outUsage,
                                      outSlot.image, outSlot.memory, outSlot.view)) {
                AHardwareBuffer_release(ahb);
                DestroyOutputPoolLocked();
                DestroyHistoryLocked();
                return false;
            }
            outSlot.ahb = ahb;
            outSlot.format = VK_FORMAT_R8G8B8A8_UNORM;
            outSlot.usage = outUsage;
            outSlot.width = outW;
            outSlot.height = outH;
            outSlot.inUse = std::make_shared<std::atomic<int>>(0);
        }

        activeWidth = w;
        activeHeight = h;
        activeOutWidth = outW;
        activeOutHeight = outH;
        activeOutUpscale = doUpscale;
        activeOutRcas = doRcas;
        if (!engine->EnsureReady(w, h, histFmt, VK_FORMAT_R8G8B8A8_UNORM)) {
            return false;
        }
        return true;
    }

    OutputAhbSlot* AcquireOutputSlotLocked() {
        for (uint32_t i = 0; i < kOutputPoolSize; ++i) {
            uint32_t idx = (nextOutput + i) % kOutputPoolSize;
            auto& slot = outputPool[idx];
            if (slot.ahb && slot.inUse->load(std::memory_order_acquire) == 0) {
                nextOutput = (idx + 1u) % kOutputPoolSize;
                slot.inUse->fetch_add(1, std::memory_order_acq_rel);
                return &slot;
            }
        }
        return nullptr;
    }
};

DisplayXZeroFgSession::DisplayXZeroFgSession() : impl_(std::make_unique<Impl>()) {}
DisplayXZeroFgSession::~DisplayXZeroFgSession() = default;

void DisplayXZeroFgSession::SetDriverInfo(const std::string& driverPath,
                                          const std::string& libraryName,
                                          const std::string& nativeLibDir) {
    std::lock_guard<std::mutex> lock(impl_->mutex);
    if (impl_->driverPath == driverPath && impl_->libraryName == libraryName &&
        impl_->nativeLibDir == nativeLibDir) {
        return;
    }
    impl_->driverPath = driverPath;
    impl_->libraryName = libraryName;
    impl_->nativeLibDir = nativeLibDir;
    if (impl_->initialized || impl_->initAttempted) {
        impl_->ShutdownLocked();
    }
}

void DisplayXZeroFgSession::Configure(const DisplayXZeroFgConfig& config) {
    std::lock_guard<std::mutex> lock(impl_->mutex);
    const bool wasEnabled = impl_->config.enabled;
    impl_->config = config;
    impl_->requestedFlag.store(config.enabled, std::memory_order_release);

    if (!config.enabled) {
        if (wasEnabled) {
            impl_->pacer.Flush();
            impl_->hasPrev = impl_->hasCurr = false;
            if (impl_->engine) impl_->engine->ResetPacing();
        }
        impl_->activeFlag.store(false, std::memory_order_release);
        return;
    }

    if (!impl_->EnsureInitializedLocked()) {
        impl_->activeFlag.store(false, std::memory_order_release);
        return;
    }
    if (impl_->engine) {
        impl_->engine->Configure(config.multiplier, config.targetRate, config.flowScale, config.refreshRate);
    }
    impl_->activeFlag.store(true, std::memory_order_release);
}

bool DisplayXZeroFgSession::IsRequested() const {
    return impl_->requestedFlag.load(std::memory_order_acquire);
}

bool DisplayXZeroFgSession::IsSupported() const {
    std::lock_guard<std::mutex> lock(impl_->mutex);
    return !impl_->initAttempted || impl_->supported;
}

bool DisplayXZeroFgSession::IsActive() const {
    return impl_->activeFlag.load(std::memory_order_acquire) &&
           impl_->supportedFlag.load(std::memory_order_acquire);
}

uint64_t DisplayXZeroFgSession::GetGeneratedFrameCount() const {
    return impl_->generatedCount.load(std::memory_order_relaxed);
}

const char* DisplayXZeroFgSession::GetBackendName() const {
    std::lock_guard<std::mutex> lock(impl_->mutex);
    return impl_->engine ? impl_->engine->ActiveBackendName() : "none";
}

void DisplayXZeroFgSession::Flush() {
    std::lock_guard<std::mutex> lock(impl_->mutex);
    impl_->pacer.Flush();
    if (impl_->device != VK_NULL_HANDLE && impl_->vk.DeviceWaitIdle) {
        impl_->vk.DeviceWaitIdle(impl_->device);
    }
    impl_->hasPrev = impl_->hasCurr = false;
    if (impl_->engine) impl_->engine->ResetPacing();
}

void DisplayXZeroFgSession::Reset() {
    std::lock_guard<std::mutex> lock(impl_->mutex);
    impl_->ShutdownLocked();
}

bool DisplayXZeroFgSession::SubmitFrame(DisplayXZeroFgSubmitParams&& params) {
    if (!impl_->activeFlag.load(std::memory_order_acquire)) return false;
    if (!params.control || !params.srcBuffer || params.srcWidth < 256 || params.srcHeight < 256) {
        return false;
    }

    std::lock_guard<std::mutex> lock(impl_->mutex);
    if (!impl_->config.enabled || !impl_->EnsureInitializedLocked() || !impl_->engine) {
        impl_->activeFlag.store(false, std::memory_order_release);
        return false;
    }

    const uint32_t w = static_cast<uint32_t>(params.srcWidth);
    const uint32_t h = static_cast<uint32_t>(params.srcHeight);
    const bool wantUpscale = isUpscalerMode(params.upscalerMode) &&
                             params.upscaleOutWidth >= params.srcWidth &&
                             params.upscaleOutHeight >= params.srcHeight &&
                             (params.upscaleOutWidth > params.srcWidth ||
                              params.upscaleOutHeight > params.srcHeight);
    const VkPipeline upscalePipe = wantUpscale
        ? impl_->GetUpscalerPipelineLocked(params.upscalerMode) : VK_NULL_HANDLE;
    const bool doUpscale = (upscalePipe != VK_NULL_HANDLE);
    const VkPipeline rcasPipe = (doUpscale && params.upscalerMode == 3)
        ? impl_->GetUpscalerPipelineLocked(100) : VK_NULL_HANDLE;
    const bool doTwoPassFsr = (rcasPipe != VK_NULL_HANDLE);
    const uint32_t outW = doUpscale ? static_cast<uint32_t>(params.upscaleOutWidth) : w;
    const uint32_t outH = doUpscale ? static_cast<uint32_t>(params.upscaleOutHeight) : h;

    const int logMode = doUpscale ? params.upscalerMode : 0;
    if (logMode != impl_->lastLoggedUpscaleMode ||
        w != impl_->lastLoggedUpscaleSrcW || h != impl_->lastLoggedUpscaleSrcH ||
        outW != impl_->lastLoggedUpscaleDstW || outH != impl_->lastLoggedUpscaleDstH ||
        (doUpscale && params.upscalerSharpness != impl_->lastLoggedUpscaleSharp)) {
        impl_->lastLoggedUpscaleMode = logMode;
        impl_->lastLoggedUpscaleSrcW = w;
        impl_->lastLoggedUpscaleSrcH = h;
        impl_->lastLoggedUpscaleDstW = outW;
        impl_->lastLoggedUpscaleDstH = outH;
        impl_->lastLoggedUpscaleSharp = params.upscalerSharpness;
        DX_ZFG_LOGI("DisplayX ZeroFG post-upscale mode=%d rcas=%d src=%ux%u dst=%ux%u sharp=%.2f",
                    logMode, doTwoPassFsr ? 1 : 0, w, h, outW, outH, params.upscalerSharpness);
    }

    if (!impl_->EnsureResourcesForSizeLocked(w, h, outW, outH, doUpscale, doTwoPassFsr)) {
        impl_->activeFlag.store(false, std::memory_order_release);
        return false;
    }

    CachedImport* srcImport = impl_->GetOrImportSrcLocked(params.srcBuffer, w, h, params.srcAhbFormat);
    if (!srcImport) return false;

    // ZeroFG v1.3.0 shares one internal AlgorithmContext (context_count = 1) for optical flow
    // and pyramid history. Ensure the previous ZeroFG GPU batch has finished before submitting
    // the next one to avoid tearing/races/drops on shared working buffers.
    if (impl_->lastSubmittedBatch >= 0 &&
        impl_->lastSubmittedBatch < static_cast<int32_t>(kBatchSlots)) {
        VkFence prevFence = impl_->batches[impl_->lastSubmittedBatch].fence;
        if (prevFence != VK_NULL_HANDLE) {
            impl_->vk.WaitForFences(impl_->device, 1, &prevFence, VK_TRUE, kFenceWaitTimeoutNs);
        }
    }

    const uint32_t batchIdx = impl_->nextBatch;
    impl_->nextBatch = (impl_->nextBatch + 1u) % kBatchSlots;
    BatchSlot& batchSlot = impl_->batches[batchIdx];

    if (impl_->vk.WaitForFences(impl_->device, 1, &batchSlot.fence, VK_TRUE, kFenceWaitTimeoutNs) != VK_SUCCESS) {
        return false;
    }

    const uint64_t nowNs = ZeroFgEngine::MonotonicNowNs();
    const uint32_t freeSlots = impl_->hasCurr ? 4u : 1u;
    const ZeroFgPlan plan = impl_->engine->PlanPair(nowNs, 0ull, freeSlots, impl_->nextSequence);
    if (plan.resetGap) {
        impl_->hasPrev = false;
    }

    // Reserve output AHB slots for generated frames (and for real frame if src is BGRA or upscaling).
    const bool realNeedsRgbaCopy = (params.srcAhbFormat == 5u) || doUpscale;
    const uint32_t maxGen = doUpscale
        ? std::min(plan.generatedCount, kMaxUpscaleGenDispatches)
        : plan.generatedCount;
    std::vector<OutputAhbSlot*> genSlots;
    genSlots.reserve(maxGen);
    if (impl_->hasCurr) {
        for (uint32_t g = 0; g < maxGen; ++g) {
            OutputAhbSlot* slot = impl_->AcquireOutputSlotLocked();
            if (!slot) break;
            genSlots.push_back(slot);
        }
    }
    OutputAhbSlot* realCopySlot = nullptr;
    if (realNeedsRgbaCopy) {
        realCopySlot = impl_->AcquireOutputSlotLocked();
        if (!realCopySlot) {
            for (auto* s : genSlots) s->inUse->fetch_sub(1, std::memory_order_acq_rel);
            return false;
        }
    }

    auto releaseReserved = [&]() {
        for (auto* s : genSlots) s->inUse->fetch_sub(1, std::memory_order_acq_rel);
        if (realCopySlot) realCopySlot->inUse->fetch_sub(1, std::memory_order_acq_rel);
    };

    impl_->vk.ResetCommandBuffer(batchSlot.cmd, 0);
    VkCommandBufferBeginInfo bi{};
    bi.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO;
    bi.flags = VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT;
    if (impl_->vk.BeginCommandBuffer(batchSlot.cmd, &bi) != VK_SUCCESS) {
        releaseReserved();
        return false;
    }

    // Copy/blit incoming AHB -> history slot.
    const uint32_t dstHistIdx = impl_->historyWriteSlot;
    impl_->historyWriteSlot = (impl_->historyWriteSlot + 1u) % kHistorySlots;
    HistorySlot& dstHist = impl_->history[dstHistIdx];

    imgBarrier(impl_->vk, batchSlot.cmd, srcImport->image,
               VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
               0, VK_ACCESS_TRANSFER_READ_BIT,
               VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT);
    imgBarrier(impl_->vk, batchSlot.cmd, dstHist.image,
               VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
               0, VK_ACCESS_TRANSFER_WRITE_BIT,
               VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT);

    if (srcImport->format == dstHist.format) {
        VkImageCopy cp{};
        cp.srcSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1};
        cp.dstSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1};
        cp.extent = {w, h, 1};
        impl_->vk.CmdCopyImage(batchSlot.cmd, srcImport->image, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                               dstHist.image, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, 1, &cp);
    } else {
        VkImageBlit bl{};
        bl.srcSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1};
        bl.srcOffsets[1] = {static_cast<int32_t>(w), static_cast<int32_t>(h), 1};
        bl.dstSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1};
        bl.dstOffsets[1] = {static_cast<int32_t>(w), static_cast<int32_t>(h), 1};
        impl_->vk.CmdBlitImage(batchSlot.cmd, srcImport->image, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                               dstHist.image, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, 1, &bl, VK_FILTER_NEAREST);
    }

    imgBarrier(impl_->vk, batchSlot.cmd, dstHist.image,
               VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL,
               VK_ACCESS_TRANSFER_WRITE_BIT, VK_ACCESS_SHADER_READ_BIT,
               VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT);

    bool rcasWrittenInBatch = false;
    if (realCopySlot) {
        if (doUpscale) {
            imgBarrier(impl_->vk, batchSlot.cmd, realCopySlot->image,
                       VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_GENERAL,
                       0, VK_ACCESS_SHADER_WRITE_BIT,
                       VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT);
            if (doTwoPassFsr) {
                imgBarrier(impl_->vk, batchSlot.cmd, impl_->rcasIntermediate.image,
                           VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_GENERAL,
                           0, VK_ACCESS_SHADER_WRITE_BIT,
                           VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT);
                impl_->RecordUpscaleDispatchLocked(batchSlot.cmd, 0u, upscalePipe,
                                                   dstHist.view, impl_->rcasIntermediate.view,
                                                   w, h, outW, outH, params.upscalerSharpness);
                imgBarrier(impl_->vk, batchSlot.cmd, impl_->rcasIntermediate.image,
                           VK_IMAGE_LAYOUT_GENERAL, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL,
                           VK_ACCESS_SHADER_WRITE_BIT, VK_ACCESS_SHADER_READ_BIT,
                           VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT);
                impl_->RecordUpscaleDispatchLocked(batchSlot.cmd, 1u, rcasPipe,
                                                   impl_->rcasIntermediate.view, realCopySlot->view,
                                                   outW, outH, outW, outH, params.upscalerSharpness);
                rcasWrittenInBatch = true;
            } else {
                impl_->RecordUpscaleDispatchLocked(batchSlot.cmd, 0u, upscalePipe,
                                                   dstHist.view, realCopySlot->view,
                                                   w, h, outW, outH, params.upscalerSharpness);
            }
            imgBarrier(impl_->vk, batchSlot.cmd, realCopySlot->image,
                       VK_IMAGE_LAYOUT_GENERAL, VK_IMAGE_LAYOUT_GENERAL,
                       VK_ACCESS_SHADER_WRITE_BIT, 0,
                       VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT, VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT,
                       impl_->hasForeignQueue ? impl_->queueFamilyIndex : VK_QUEUE_FAMILY_IGNORED,
                       impl_->hasForeignQueue ? VK_QUEUE_FAMILY_FOREIGN_EXT : VK_QUEUE_FAMILY_IGNORED);
        } else {
            imgBarrier(impl_->vk, batchSlot.cmd, realCopySlot->image,
                       VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
                       0, VK_ACCESS_TRANSFER_WRITE_BIT,
                       VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT);
            VkImageBlit bl{};
            bl.srcSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1};
            bl.srcOffsets[1] = {static_cast<int32_t>(w), static_cast<int32_t>(h), 1};
            bl.dstSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1};
            bl.dstOffsets[1] = {static_cast<int32_t>(w), static_cast<int32_t>(h), 1};
            impl_->vk.CmdBlitImage(batchSlot.cmd, srcImport->image, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                                   realCopySlot->image, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, 1, &bl, VK_FILTER_NEAREST);
            imgBarrier(impl_->vk, batchSlot.cmd, realCopySlot->image,
                       VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, VK_IMAGE_LAYOUT_GENERAL,
                       VK_ACCESS_TRANSFER_WRITE_BIT, 0,
                       VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT,
                       impl_->hasForeignQueue ? impl_->queueFamilyIndex : VK_QUEUE_FAMILY_IGNORED,
                       impl_->hasForeignQueue ? VK_QUEUE_FAMILY_FOREIGN_EXT : VK_QUEUE_FAMILY_IGNORED);
        }
    }

    dstHist.sequence = impl_->nextSequence++;
    if (impl_->hasCurr) {
        impl_->prevSlot = impl_->currSlot;
        impl_->hasPrev = true;
    }
    impl_->currSlot = dstHistIdx;
    impl_->hasCurr = true;

    // Record ZeroFG interpolations for all planned phases in the SAME command buffer!
    uint32_t producedGen = 0;
    if (impl_->hasPrev && !genSlots.empty()) {
        const HistorySlot& prevH = impl_->history[impl_->prevSlot];
        const HistorySlot& currH = impl_->history[impl_->currSlot];

        zerofg::Image prevImg{};
        prevImg.image = prevH.image;
        prevImg.view = prevH.view;
        prevImg.layout = VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL;
        prevImg.format = prevH.format;
        prevImg.width = prevH.width;
        prevImg.height = prevH.height;
        prevImg.usage = VK_IMAGE_USAGE_SAMPLED_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT;
        prevImg.tiling = VK_IMAGE_TILING_OPTIMAL;
        prevImg.creation_facts_known = true;
        prevImg.sequence = prevH.sequence;

        zerofg::Image currImg{};
        currImg.image = currH.image;
        currImg.view = currH.view;
        currImg.layout = VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL;
        currImg.format = currH.format;
        currImg.width = currH.width;
        currImg.height = currH.height;
        currImg.usage = VK_IMAGE_USAGE_SAMPLED_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT;
        currImg.tiling = VK_IMAGE_TILING_OPTIMAL;
        currImg.creation_facts_known = true;
        currImg.sequence = currH.sequence;

        for (uint32_t g = 0; g < genSlots.size(); ++g) {
            OutputAhbSlot* outSlot = genSlots[g];
            const float phase = g < plan.generatedCount ? plan.outputs[g].phase : 0.5f;
            const uint32_t ctxIdx = impl_->engine->NextContextIndex();

            if (doUpscale) {
                imgBarrier(impl_->vk, batchSlot.cmd, impl_->workOut.image,
                           g == 0 ? VK_IMAGE_LAYOUT_UNDEFINED : VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL,
                           VK_IMAGE_LAYOUT_GENERAL,
                           g == 0 ? 0 : VK_ACCESS_SHADER_READ_BIT,
                           VK_ACCESS_SHADER_WRITE_BIT | VK_ACCESS_TRANSFER_WRITE_BIT,
                           g == 0 ? VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT : VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT,
                           VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT | VK_PIPELINE_STAGE_TRANSFER_BIT);

                zerofg::Image workImg{};
                workImg.image = impl_->workOut.image;
                workImg.view = impl_->workOut.view;
                workImg.layout = VK_IMAGE_LAYOUT_GENERAL;
                workImg.format = impl_->workOut.format;
                workImg.width = impl_->workOut.width;
                workImg.height = impl_->workOut.height;
                workImg.usage = VK_IMAGE_USAGE_STORAGE_BIT | VK_IMAGE_USAGE_SAMPLED_BIT |
                                VK_IMAGE_USAGE_TRANSFER_DST_BIT | VK_IMAGE_USAGE_TRANSFER_SRC_BIT;
                workImg.tiling = VK_IMAGE_TILING_OPTIMAL;
                workImg.creation_facts_known = true;

                const auto st = impl_->engine->Interpolate(batchSlot.cmd, ctxIdx, prevImg, currImg, phase, workImg);
                if (st != zerofg::Status::kSuccess) {
                    DX_ZFG_LOGE("DisplayX ZeroFG Interpolate failed status=%d", int(st));
                    break;
                }

                imgBarrier(impl_->vk, batchSlot.cmd, impl_->workOut.image,
                           VK_IMAGE_LAYOUT_GENERAL, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL,
                           VK_ACCESS_SHADER_WRITE_BIT | VK_ACCESS_TRANSFER_WRITE_BIT,
                           VK_ACCESS_SHADER_READ_BIT,
                           VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT | VK_PIPELINE_STAGE_TRANSFER_BIT,
                           VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT);
                imgBarrier(impl_->vk, batchSlot.cmd, outSlot->image,
                           VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_GENERAL,
                           0, VK_ACCESS_SHADER_WRITE_BIT,
                           VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT);

                if (doTwoPassFsr) {
                    imgBarrier(impl_->vk, batchSlot.cmd, impl_->rcasIntermediate.image,
                               rcasWrittenInBatch ? VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL : VK_IMAGE_LAYOUT_UNDEFINED,
                               VK_IMAGE_LAYOUT_GENERAL,
                               rcasWrittenInBatch ? VK_ACCESS_SHADER_READ_BIT : 0,
                               VK_ACCESS_SHADER_WRITE_BIT,
                               rcasWrittenInBatch ? VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT : VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT,
                               VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT);
                    impl_->RecordUpscaleDispatchLocked(batchSlot.cmd, 2u + g * 2u, upscalePipe,
                                                       impl_->workOut.view, impl_->rcasIntermediate.view,
                                                       w, h, outW, outH, params.upscalerSharpness);
                    imgBarrier(impl_->vk, batchSlot.cmd, impl_->rcasIntermediate.image,
                               VK_IMAGE_LAYOUT_GENERAL, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL,
                               VK_ACCESS_SHADER_WRITE_BIT, VK_ACCESS_SHADER_READ_BIT,
                               VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT);
                    impl_->RecordUpscaleDispatchLocked(batchSlot.cmd, 3u + g * 2u, rcasPipe,
                                                       impl_->rcasIntermediate.view, outSlot->view,
                                                       outW, outH, outW, outH, params.upscalerSharpness);
                    rcasWrittenInBatch = true;
                } else {
                    impl_->RecordUpscaleDispatchLocked(batchSlot.cmd, 1u + g, upscalePipe,
                                                       impl_->workOut.view, outSlot->view,
                                                       w, h, outW, outH, params.upscalerSharpness);
                }

                imgBarrier(impl_->vk, batchSlot.cmd, outSlot->image,
                           VK_IMAGE_LAYOUT_GENERAL, VK_IMAGE_LAYOUT_GENERAL,
                           VK_ACCESS_SHADER_WRITE_BIT, 0,
                           VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT, VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT,
                           impl_->hasForeignQueue ? impl_->queueFamilyIndex : VK_QUEUE_FAMILY_IGNORED,
                           impl_->hasForeignQueue ? VK_QUEUE_FAMILY_FOREIGN_EXT : VK_QUEUE_FAMILY_IGNORED);
            } else {
                imgBarrier(impl_->vk, batchSlot.cmd, outSlot->image,
                           VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
                           0, VK_ACCESS_TRANSFER_WRITE_BIT,
                           VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT);

                zerofg::Image outImg{};
                outImg.image = outSlot->image;
                outImg.view = outSlot->view;
                outImg.layout = VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL;
                outImg.format = outSlot->format;
                outImg.width = outSlot->width;
                outImg.height = outSlot->height;
                outImg.usage = outSlot->usage;
                outImg.tiling = VK_IMAGE_TILING_OPTIMAL;
                outImg.creation_facts_known = true;

                const auto st = impl_->engine->Interpolate(batchSlot.cmd, ctxIdx, prevImg, currImg, phase, outImg);
                if (st != zerofg::Status::kSuccess) {
                    DX_ZFG_LOGE("DisplayX ZeroFG Interpolate failed status=%d", int(st));
                    break;
                }
                imgBarrier(impl_->vk, batchSlot.cmd, outSlot->image,
                           VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, VK_IMAGE_LAYOUT_GENERAL,
                           VK_ACCESS_TRANSFER_WRITE_BIT | VK_ACCESS_SHADER_WRITE_BIT, 0,
                           VK_PIPELINE_STAGE_TRANSFER_BIT | VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT,
                           VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT,
                           impl_->hasForeignQueue ? impl_->queueFamilyIndex : VK_QUEUE_FAMILY_IGNORED,
                           impl_->hasForeignQueue ? VK_QUEUE_FAMILY_FOREIGN_EXT : VK_QUEUE_FAMILY_IGNORED);
            }
            ++producedGen;
        }
    }
    // Release any unused genSlots if interpolation aborted early.
    for (uint32_t g = producedGen; g < genSlots.size(); ++g) {
        genSlots[g]->inUse->fetch_sub(1, std::memory_order_acq_rel);
    }
    genSlots.resize(producedGen);

    if (impl_->vk.EndCommandBuffer(batchSlot.cmd) != VK_SUCCESS) {
        releaseReserved();
        return false;
    }

    bool waitImportedSem = false;
    if (params.acquireFenceFd >= 0) {
        if (impl_->hasExternalSemFd && impl_->vk.ImportSemaphoreFdKHR) {
            VkImportSemaphoreFdInfoKHR imp{};
            imp.sType = VK_STRUCTURE_TYPE_IMPORT_SEMAPHORE_FD_INFO_KHR;
            imp.semaphore = batchSlot.acquireSem;
            imp.flags = VK_SEMAPHORE_IMPORT_TEMPORARY_BIT;
            imp.handleType = VK_EXTERNAL_SEMAPHORE_HANDLE_TYPE_SYNC_FD_BIT;
            imp.fd = params.acquireFenceFd;
            if (impl_->vk.ImportSemaphoreFdKHR(impl_->device, &imp) == VK_SUCCESS) {
                params.acquireFenceFd = -1;  // ownership transferred to Vulkan
                waitImportedSem = true;
            }
        }
        if (!waitImportedSem && params.acquireFenceFd >= 0) {
            waitSyncFdCpu(params.acquireFenceFd);
            close(params.acquireFenceFd);
            params.acquireFenceFd = -1;
        }
    }

    impl_->vk.ResetFences(impl_->device, 1, &batchSlot.fence);
    VkPipelineStageFlags waitStage = VK_PIPELINE_STAGE_TRANSFER_BIT;
    VkSubmitInfo si{};
    si.sType = VK_STRUCTURE_TYPE_SUBMIT_INFO;
    si.waitSemaphoreCount = waitImportedSem ? 1u : 0u;
    si.pWaitSemaphores = waitImportedSem ? &batchSlot.acquireSem : nullptr;
    si.pWaitDstStageMask = waitImportedSem ? &waitStage : nullptr;
    si.commandBufferCount = 1;
    si.pCommandBuffers = &batchSlot.cmd;

    if (impl_->vk.QueueSubmit(impl_->queue, 1, &si, batchSlot.fence) != VK_SUCCESS) {
        releaseReserved();
        return false;
    }
    impl_->lastSubmittedBatch = static_cast<int32_t>(batchIdx);

    ARect outSourceRect = params.sourceRect;
    if (doUpscale && w > 0 && h > 0) {
        const float sx = static_cast<float>(outW) / static_cast<float>(w);
        const float sy = static_cast<float>(outH) / static_cast<float>(h);
        outSourceRect = {
            std::clamp(static_cast<int>(std::floor(params.sourceRect.left * sx)), 0, static_cast<int>(outW)),
            std::clamp(static_cast<int>(std::floor(params.sourceRect.top * sy)), 0, static_cast<int>(outH)),
            std::clamp(static_cast<int>(std::ceil(params.sourceRect.right * sx)), 0, static_cast<int>(outW)),
            std::clamp(static_cast<int>(std::ceil(params.sourceRect.bottom * sy)), 0, static_cast<int>(outH)),
        };
    }

    // Build asynchronous paced batch for DisplayXZeroFGPacer!
    DisplayXPacedBatch paced{};
    paced.issueNs = nowNs;
    paced.periodNs = plan.periodNs;

    VkDevice dev = impl_->device;
    VkFence fence = batchSlot.fence;
    PFN_vkWaitForFences waitFn = impl_->vk.WaitForFences;
    paced.waitGpu = [dev, fence, waitFn]() {
        waitFn(dev, 1, &fence, VK_TRUE, kFenceWaitTimeoutNs);
    };
    std::weak_ptr<ZeroFgEngine> weakEngine = impl_->engine;
    paced.onGpuCompleted = [weakEngine](uint64_t issueNs, uint64_t doneNs) {
        if (auto eng = weakEngine.lock()) eng->ObserveCompleted(issueNs, doneNs);
    };
    paced.onScanout = [weakEngine](uint64_t latchNs, bool isReal, uint64_t desiredNs) {
        if (auto eng = weakEngine.lock()) eng->ObserveScanout(latchNs, isReal, desiredNs);
    };
    auto* counterPtr = &impl_->generatedCount;
    paced.onGeneratedShown = [counterPtr]() {
        counterPtr->fetch_add(1, std::memory_order_relaxed);
    };

    paced.frames.reserve(genSlots.size() + 1);
    for (uint32_t g = 0; g < genSlots.size(); ++g) {
        auto inUseToken = genSlots[g]->inUse;
        DisplayXPacedFrame f{};
        f.control = params.control;
        f.buffer = genSlots[g]->ahb;
        f.fenceFd = -1;  // GPU fence already waited by pacer before submitting tx
        f.source = outSourceRect;
        f.destination = params.destinationRect;
        f.applyGeometry = params.applyGeometry;
        f.desiredPresentNs = g < plan.generatedCount ? plan.outputs[g].present_ns : 0ull;
        f.isReal = false;
        f.onComplete = [inUseToken]() {
            inUseToken->fetch_sub(1, std::memory_order_acq_rel);
        };
        paced.frames.push_back(std::move(f));
    }

    {
        DisplayXPacedFrame realF{};
        realF.control = params.control;
        realF.buffer = realCopySlot ? realCopySlot->ahb : params.srcBuffer;
        realF.fenceFd = -1;
        realF.source = outSourceRect;
        realF.destination = params.destinationRect;
        realF.applyGeometry = params.applyGeometry;
        realF.desiredPresentNs = plan.totalOutputs > 0
            ? plan.outputs[plan.totalOutputs - 1].present_ns : 0ull;
        realF.isReal = true;
        auto realDone = std::move(params.onRealFrameComplete);
        if (realCopySlot) {
            auto inUseToken = realCopySlot->inUse;
            realF.onComplete = [inUseToken, realDone = std::move(realDone)]() {
                inUseToken->fetch_sub(1, std::memory_order_acq_rel);
                if (realDone) realDone();
            };
        } else {
            realF.onComplete = std::move(realDone);
        }
        paced.frames.push_back(std::move(realF));
    }

    impl_->pacer.Push(std::move(paced));
    return true;
}

}  // namespace ludashi::zerofg_host
