#include "vkr_zerofg.h"

#include <android/log.h>
#include <algorithm>
#include <array>
#include <cstring>
#include <new>

#define VKR_ZFG_LOGI(...) __android_log_print(ANDROID_LOG_INFO, "Winlator_ZeroFG", __VA_ARGS__)
#define VKR_ZFG_LOGE(...) __android_log_print(ANDROID_LOG_ERROR, "Winlator_ZeroFG", __VA_ARGS__)

namespace {

struct HistoryImage {
    VkImage image = VK_NULL_HANDLE;
    VkDeviceMemory memory = VK_NULL_HANDLE;
    VkImageView view = VK_NULL_HANDLE;
    VkFormat format = VK_FORMAT_UNDEFINED;
    uint32_t width = 0;
    uint32_t height = 0;
    uint64_t sequence = 0;
    bool initialized = false;
};

struct PresentTimingRecord {
    uint32_t presentId = 0;
    uint64_t desiredNs = 0;
    bool isReal = true;
};

struct VkrZeroFgDispatch {
    PFN_vkGetPhysicalDeviceMemoryProperties GetPhysicalDeviceMemoryProperties = nullptr;
    PFN_vkGetPhysicalDeviceFormatProperties GetPhysicalDeviceFormatProperties = nullptr;
    PFN_vkGetDeviceProcAddr GetDeviceProcAddr = nullptr;
    PFN_vkCreateImage CreateImage = nullptr;
    PFN_vkDestroyImage DestroyImage = nullptr;
    PFN_vkGetImageMemoryRequirements GetImageMemoryRequirements = nullptr;
    PFN_vkAllocateMemory AllocateMemory = nullptr;
    PFN_vkFreeMemory FreeMemory = nullptr;
    PFN_vkBindImageMemory BindImageMemory = nullptr;
    PFN_vkCreateImageView CreateImageView = nullptr;
    PFN_vkDestroyImageView DestroyImageView = nullptr;
    PFN_vkCmdPipelineBarrier CmdPipelineBarrier = nullptr;
    PFN_vkCmdCopyImage CmdCopyImage = nullptr;
    PFN_vkCmdBlitImage CmdBlitImage = nullptr;
    PFN_vkWaitForFences WaitForFences = nullptr;
    PFN_vkQueuePresentKHR QueuePresentKHR = nullptr;
    PFN_vkGetRefreshCycleDurationGOOGLE GetRefreshCycleDurationGOOGLE = nullptr;
    PFN_vkGetPastPresentationTimingGOOGLE GetPastPresentationTimingGOOGLE = nullptr;

    bool load(PFN_vkGetInstanceProcAddr gipa, VkInstance instance, VkDevice device) {
        if (!gipa || !instance || !device) return false;
        auto i = [&](const char* name) { return gipa(instance, name); };
        GetPhysicalDeviceMemoryProperties = reinterpret_cast<PFN_vkGetPhysicalDeviceMemoryProperties>(
            i("vkGetPhysicalDeviceMemoryProperties"));
        GetPhysicalDeviceFormatProperties = reinterpret_cast<PFN_vkGetPhysicalDeviceFormatProperties>(
            i("vkGetPhysicalDeviceFormatProperties"));
        GetDeviceProcAddr = reinterpret_cast<PFN_vkGetDeviceProcAddr>(i("vkGetDeviceProcAddr"));
        if (!GetDeviceProcAddr) return false;
        auto d = [&](const char* name) { return GetDeviceProcAddr(device, name); };
        CreateImage = reinterpret_cast<PFN_vkCreateImage>(d("vkCreateImage"));
        DestroyImage = reinterpret_cast<PFN_vkDestroyImage>(d("vkDestroyImage"));
        GetImageMemoryRequirements = reinterpret_cast<PFN_vkGetImageMemoryRequirements>(d("vkGetImageMemoryRequirements"));
        AllocateMemory = reinterpret_cast<PFN_vkAllocateMemory>(d("vkAllocateMemory"));
        FreeMemory = reinterpret_cast<PFN_vkFreeMemory>(d("vkFreeMemory"));
        BindImageMemory = reinterpret_cast<PFN_vkBindImageMemory>(d("vkBindImageMemory"));
        CreateImageView = reinterpret_cast<PFN_vkCreateImageView>(d("vkCreateImageView"));
        DestroyImageView = reinterpret_cast<PFN_vkDestroyImageView>(d("vkDestroyImageView"));
        CmdPipelineBarrier = reinterpret_cast<PFN_vkCmdPipelineBarrier>(d("vkCmdPipelineBarrier"));
        CmdCopyImage = reinterpret_cast<PFN_vkCmdCopyImage>(d("vkCmdCopyImage"));
        CmdBlitImage = reinterpret_cast<PFN_vkCmdBlitImage>(d("vkCmdBlitImage"));
        WaitForFences = reinterpret_cast<PFN_vkWaitForFences>(d("vkWaitForFences"));
        QueuePresentKHR = reinterpret_cast<PFN_vkQueuePresentKHR>(d("vkQueuePresentKHR"));
        GetRefreshCycleDurationGOOGLE = reinterpret_cast<PFN_vkGetRefreshCycleDurationGOOGLE>(
            d("vkGetRefreshCycleDurationGOOGLE"));
        GetPastPresentationTimingGOOGLE = reinterpret_cast<PFN_vkGetPastPresentationTimingGOOGLE>(
            d("vkGetPastPresentationTimingGOOGLE"));
        return GetPhysicalDeviceMemoryProperties && GetPhysicalDeviceFormatProperties &&
               CreateImage && DestroyImage && GetImageMemoryRequirements && AllocateMemory &&
               FreeMemory && BindImageMemory && CreateImageView && DestroyImageView &&
               CmdPipelineBarrier && CmdCopyImage && CmdBlitImage && WaitForFences && QueuePresentKHR;
    }
};

uint32_t findMemType(const VkPhysicalDeviceMemoryProperties& memProps,
                     uint32_t filter, VkMemoryPropertyFlags props) {
    for (uint32_t i = 0; i < memProps.memoryTypeCount; ++i) {
        if ((filter & (1u << i)) && (memProps.memoryTypes[i].propertyFlags & props) == props) {
            return i;
        }
    }
    return UINT32_MAX;
}

void barrierImage(const VkrZeroFgDispatch& vk, VkCommandBuffer cmd, VkImage img,
                  VkImageLayout oldL, VkImageLayout newL,
                  VkAccessFlags srcA, VkAccessFlags dstA,
                  VkPipelineStageFlags srcS, VkPipelineStageFlags dstS) {
    VkImageMemoryBarrier b{};
    b.sType = VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER;
    b.oldLayout = oldL;
    b.newLayout = newL;
    b.srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
    b.dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
    b.image = img;
    b.subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
    b.srcAccessMask = srcA;
    b.dstAccessMask = dstA;
    vk.CmdPipelineBarrier(cmd, srcS, dstS, 0, 0, nullptr, 0, nullptr, 1, &b);
}

}  // namespace

struct VkrZeroFg {
    static constexpr uint32_t kHistorySlots = 3;
    static constexpr size_t kTimingRingSize = 64;

    VkInstance instance = VK_NULL_HANDLE;
    VkPhysicalDevice physicalDevice = VK_NULL_HANDLE;
    VkDevice device = VK_NULL_HANDLE;
    VkrZeroFgDispatch vk{};
    VkPhysicalDeviceMemoryProperties memProps{};
    std::mutex* queueMutex = nullptr;
    bool displayTimingEnabled = false;
    std::atomic<uint64_t>* generatedCounter = nullptr;

    std::shared_ptr<ludashi::zerofg_host::ZeroFgEngine> engine;
    ludashi::zerofg_host::VkPresentThread presentThread;

    std::array<HistoryImage, kHistorySlots> history{};
    HistoryImage workOut{};
    VkFormat historyFormat = VK_FORMAT_UNDEFINED;
    VkFormat swapchainFormat = VK_FORMAT_UNDEFINED;
    uint32_t width = 0;
    uint32_t height = 0;
    uint32_t workWidth = 0;
    uint32_t workHeight = 0;
    uint32_t qualityPercent = 70;
    uint32_t writeSlot = 0;
    uint32_t prevSlot = 0;
    uint32_t currSlot = 0;
    bool hasPrev = false;
    bool hasCurr = false;

    uint64_t lastSourceFrames = 0;
    uint64_t pendingSourceFrames = 0;
    bool seenSource = false;
    bool newFrame = false;
    uint64_t nextSequence = 1;
    bool prepared = false;

    std::mutex timingMutex;
    std::array<PresentTimingRecord, kTimingRingSize> timingRing{};
    uint32_t nextPresentId = 1;
    std::atomic<bool> swapchainOutOfDate{false};
    uint64_t cachedRefreshPeriodNs = 0;
    VkSwapchainKHR cachedRefreshSwapchain = VK_NULL_HANDLE;

    void destroyWorkOut() {
        if (workOut.view != VK_NULL_HANDLE) vk.DestroyImageView(device, workOut.view, nullptr);
        if (workOut.image != VK_NULL_HANDLE) vk.DestroyImage(device, workOut.image, nullptr);
        if (workOut.memory != VK_NULL_HANDLE) vk.FreeMemory(device, workOut.memory, nullptr);
        workOut = {};
    }

    void destroyHistory() {
        destroyWorkOut();
        for (auto& h : history) {
            if (h.view != VK_NULL_HANDLE) vk.DestroyImageView(device, h.view, nullptr);
            if (h.image != VK_NULL_HANDLE) vk.DestroyImage(device, h.image, nullptr);
            if (h.memory != VK_NULL_HANDLE) vk.FreeMemory(device, h.memory, nullptr);
            h = {};
        }
        writeSlot = prevSlot = currSlot = 0;
        hasPrev = hasCurr = false;
    }

    bool createHistory(uint32_t w, uint32_t h, VkFormat fmt) {
        destroyHistory();
        for (auto& slot : history) {
            VkImageCreateInfo ici{};
            ici.sType = VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO;
            ici.imageType = VK_IMAGE_TYPE_2D;
            ici.format = fmt;
            ici.extent = {w, h, 1};
            ici.mipLevels = 1;
            ici.arrayLayers = 1;
            ici.samples = VK_SAMPLE_COUNT_1_BIT;
            ici.tiling = VK_IMAGE_TILING_OPTIMAL;
            ici.usage = VK_IMAGE_USAGE_SAMPLED_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT;
            ici.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
            ici.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;
            if (vk.CreateImage(device, &ici, nullptr, &slot.image) != VK_SUCCESS) {
                destroyHistory();
                return false;
            }

            VkMemoryRequirements req{};
            vk.GetImageMemoryRequirements(device, slot.image, &req);
            uint32_t memIdx = findMemType(memProps, req.memoryTypeBits, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
            if (memIdx == UINT32_MAX) {
                destroyHistory();
                return false;
            }
            VkMemoryAllocateInfo mai{};
            mai.sType = VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO;
            mai.allocationSize = req.size;
            mai.memoryTypeIndex = memIdx;
            if (vk.AllocateMemory(device, &mai, nullptr, &slot.memory) != VK_SUCCESS ||
                vk.BindImageMemory(device, slot.image, slot.memory, 0) != VK_SUCCESS) {
                destroyHistory();
                return false;
            }

            VkImageViewCreateInfo ivci{};
            ivci.sType = VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO;
            ivci.image = slot.image;
            ivci.viewType = VK_IMAGE_VIEW_TYPE_2D;
            ivci.format = fmt;
            ivci.subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
            if (vk.CreateImageView(device, &ivci, nullptr, &slot.view) != VK_SUCCESS) {
                destroyHistory();
                return false;
            }
            slot.format = fmt;
            slot.width = w;
            slot.height = h;
        }
        return true;
    }

    bool createWorkOut(uint32_t w, uint32_t h, VkFormat fmt) {
        destroyWorkOut();
        VkImageCreateInfo ici{};
        ici.sType = VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO;
        ici.imageType = VK_IMAGE_TYPE_2D;
        ici.format = fmt;
        ici.extent = {w, h, 1};
        ici.mipLevels = 1;
        ici.arrayLayers = 1;
        ici.samples = VK_SAMPLE_COUNT_1_BIT;
        ici.tiling = VK_IMAGE_TILING_OPTIMAL;
        ici.usage = VK_IMAGE_USAGE_STORAGE_BIT | VK_IMAGE_USAGE_TRANSFER_SRC_BIT |
                    VK_IMAGE_USAGE_TRANSFER_DST_BIT;
        ici.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
        ici.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;
        if (vk.CreateImage(device, &ici, nullptr, &workOut.image) != VK_SUCCESS) {
            destroyWorkOut();
            return false;
        }
        VkMemoryRequirements req{};
        vk.GetImageMemoryRequirements(device, workOut.image, &req);
        uint32_t memIdx = findMemType(memProps, req.memoryTypeBits, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
        if (memIdx == UINT32_MAX) {
            destroyWorkOut();
            return false;
        }
        VkMemoryAllocateInfo mai{};
        mai.sType = VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO;
        mai.allocationSize = req.size;
        mai.memoryTypeIndex = memIdx;
        if (vk.AllocateMemory(device, &mai, nullptr, &workOut.memory) != VK_SUCCESS ||
            vk.BindImageMemory(device, workOut.image, workOut.memory, 0) != VK_SUCCESS) {
            destroyWorkOut();
            return false;
        }
        VkImageViewCreateInfo ivci{};
        ivci.sType = VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO;
        ivci.image = workOut.image;
        ivci.viewType = VK_IMAGE_VIEW_TYPE_2D;
        ivci.format = fmt;
        ivci.subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
        if (vk.CreateImageView(device, &ivci, nullptr, &workOut.view) != VK_SUCCESS) {
            destroyWorkOut();
            return false;
        }
        workOut.format = fmt;
        workOut.width = w;
        workOut.height = h;
        return true;
    }

    void pollPastPresentationTiming(VkSwapchainKHR swapchain) {
        if (!displayTimingEnabled || !vk.GetPastPresentationTimingGOOGLE || swapchain == VK_NULL_HANDLE) {
            return;
        }
        uint32_t count = 0;
        if (vk.GetPastPresentationTimingGOOGLE(device, swapchain, &count, nullptr) != VK_SUCCESS || count == 0) {
            return;
        }
        std::array<VkPastPresentationTimingGOOGLE, 16> timings{};
        count = std::min<uint32_t>(count, static_cast<uint32_t>(timings.size()));
        if (vk.GetPastPresentationTimingGOOGLE(device, swapchain, &count, timings.data()) != VK_SUCCESS) {
            return;
        }
        for (uint32_t i = 0; i < count; ++i) {
            const auto& t = timings[i];
            if (t.actualPresentTime == 0) continue;
            uint64_t desiredNs = t.desiredPresentTime;
            bool isReal = false;
            {
                std::lock_guard<std::mutex> lk(timingMutex);
                for (const auto& rec : timingRing) {
                    if (rec.presentId == t.presentID && rec.presentId != 0) {
                        desiredNs = rec.desiredNs;
                        isReal = rec.isReal;
                        break;
                    }
                }
            }
            engine->ObserveScanout(t.actualPresentTime, isReal, desiredNs);
        }
    }

    uint64_t queryDriverRefreshNs(VkSwapchainKHR swapchain) {
        if (!displayTimingEnabled || !vk.GetRefreshCycleDurationGOOGLE || swapchain == VK_NULL_HANDLE) {
            return 0;
        }
        if (cachedRefreshSwapchain == swapchain && cachedRefreshPeriodNs > 0) {
            return cachedRefreshPeriodNs;
        }
        VkRefreshCycleDurationGOOGLE dur{};
        if (vk.GetRefreshCycleDurationGOOGLE(device, swapchain, &dur) == VK_SUCCESS && dur.refreshDuration > 0) {
            cachedRefreshSwapchain = swapchain;
            cachedRefreshPeriodNs = dur.refreshDuration;
            return dur.refreshDuration;
        }
        return 0;
    }
};

VkrZeroFg* vkr_zerofg_create(PFN_vkGetInstanceProcAddr gipa,
                             VkInstance instance,
                             VkPhysicalDevice physicalDevice,
                             VkDevice device,
                             const zerofg::Capabilities& capabilities,
                             std::mutex* queueMutex,
                             bool displayTimingEnabled,
                             std::atomic<uint64_t>* generatedCounter) {
    auto* z = new (std::nothrow) VkrZeroFg();
    if (!z) return nullptr;
    z->instance = instance;
    z->physicalDevice = physicalDevice;
    z->device = device;
    z->queueMutex = queueMutex;
    z->displayTimingEnabled = displayTimingEnabled;
    z->generatedCounter = generatedCounter;

    if (!z->vk.load(gipa, instance, device)) {
        VKR_ZFG_LOGE("vkr_zerofg_create: failed to load Vulkan dispatch");
        delete z;
        return nullptr;
    }
    z->vk.GetPhysicalDeviceMemoryProperties(physicalDevice, &z->memProps);

    z->engine = std::make_shared<ludashi::zerofg_host::ZeroFgEngine>(
        gipa, instance, physicalDevice, device, capabilities,
        ludashi::zerofg_host::ZeroFgEngine::kDefaultFrameContexts);

    ludashi::zerofg_host::VkPresentThreadConfig pcfg{};
    pcfg.device = device;
    pcfg.waitForFences = z->vk.WaitForFences;
    pcfg.queuePresent = z->vk.QueuePresentKHR;
    pcfg.queueMutex = queueMutex;
    pcfg.displayTiming = displayTimingEnabled;
    pcfg.nowNs = &ludashi::zerofg_host::ZeroFgEngine::MonotonicNowNs;
    std::weak_ptr<ludashi::zerofg_host::ZeroFgEngine> weakEngine = z->engine;
    pcfg.onCompleted = [weakEngine](uint64_t issueNs, uint64_t doneNs) {
        if (auto eng = weakEngine.lock()) eng->ObserveCompleted(issueNs, doneNs);
    };
    pcfg.onPresented = [z](const ludashi::zerofg_host::VkPresentJob& job, uint32_t index, VkResult res) {
        if (res == VK_ERROR_OUT_OF_DATE_KHR || res == VK_ERROR_SURFACE_LOST_KHR || res == VK_SUBOPTIMAL_KHR) {
            z->swapchainOutOfDate.store(true, std::memory_order_release);
        }
        if ((res == VK_SUCCESS || res == VK_SUBOPTIMAL_KHR) && index < job.count) {
            if (!job.outputs[index].isReal && z->generatedCounter) {
                z->generatedCounter->fetch_add(1, std::memory_order_relaxed);
            }
            if (job.outputs[index].isReal) {
                z->pollPastPresentationTiming(job.swapchain);
            }
        }
    };
    if (!z->presentThread.Start(pcfg)) {
        VKR_ZFG_LOGE("vkr_zerofg_create: failed to start present thread");
        delete z;
        return nullptr;
    }

    return z;
}

void vkr_zerofg_destroy(VkrZeroFg* z) {
    if (!z) return;
    z->presentThread.Stop();
    z->destroyHistory();
    if (z->engine) z->engine->Shutdown();
    delete z;
}

void vkr_zerofg_configure(VkrZeroFg* z, uint32_t multiplier, uint32_t targetRate,
                          uint32_t qualityPercent, float refreshRate) {
    if (!z || !z->engine) return;
    z->qualityPercent = std::clamp<uint32_t>(qualityPercent, 25u, 100u);
    z->engine->Configure(static_cast<int>(multiplier), static_cast<int>(targetRate),
                         static_cast<int>(z->qualityPercent), refreshRate);
}

bool vkr_zerofg_prepare(VkrZeroFg* z, uint32_t width, uint32_t height, VkFormat swapchainFormat) {
    if (!z || !z->engine || width < 64 || height < 64) return false;

    // Prefer A2B10G10R10_UNORM_PACK32 for history images so ZeroFG uses its fastest Modern path.
    VkFormat chosenHistoryFmt = swapchainFormat;
    VkFormatProperties fp{};
    z->vk.GetPhysicalDeviceFormatProperties(z->physicalDevice, VK_FORMAT_A2B10G10R10_UNORM_PACK32, &fp);
    const VkFormatFeatureFlags needed =
        VK_FORMAT_FEATURE_SAMPLED_IMAGE_BIT |
        VK_FORMAT_FEATURE_SAMPLED_IMAGE_FILTER_LINEAR_BIT |
        VK_FORMAT_FEATURE_STORAGE_IMAGE_BIT |
        VK_FORMAT_FEATURE_BLIT_SRC_BIT |
        VK_FORMAT_FEATURE_BLIT_DST_BIT |
        VK_FORMAT_FEATURE_TRANSFER_SRC_BIT |
        VK_FORMAT_FEATURE_TRANSFER_DST_BIT;
    if ((fp.optimalTilingFeatures & needed) == needed) {
        chosenHistoryFmt = VK_FORMAT_A2B10G10R10_UNORM_PACK32;
    }

    // Scale internal ZeroFG working resolution per UI preset so mobile swapchains
    // (e.g. 720x1600, 1080x2400) keep flat, predictable GPU cost across all modes:
    //   40 (Ultra Perf): 540  | 50 (Perf): 640 | 70 (Balanced): 800 | 100 (Quality): 960
    const uint32_t maxDim = z->qualityPercent <= 40u ? 540u
                          : z->qualityPercent <= 50u ? 640u
                          : z->qualityPercent <= 85u ? 800u
                          : 960u;
    const uint32_t longest = std::max(width, height);
    uint32_t workW = width;
    uint32_t workH = height;
    if (longest > maxDim) {
        const double scale = static_cast<double>(maxDim) / static_cast<double>(longest);
        workW = std::max<uint32_t>(64u, static_cast<uint32_t>(std::lround(width * scale)) & ~1u);
        workH = std::max<uint32_t>(64u, static_cast<uint32_t>(std::lround(height * scale)) & ~1u);
    }

    const bool useWorkOut = (workW != width || workH != height);
    const bool geomChanged = (z->width != width || z->height != height ||
                              z->workWidth != workW || z->workHeight != workH ||
                              z->historyFormat != chosenHistoryFmt ||
                              z->swapchainFormat != swapchainFormat ||
                              z->history[0].image == VK_NULL_HANDLE ||
                              (useWorkOut && z->workOut.image == VK_NULL_HANDLE));
    if (geomChanged) {
        if (!z->createHistory(workW, workH, chosenHistoryFmt)) {
            VKR_ZFG_LOGE("vkr_zerofg_prepare: failed to allocate history images %ux%u", workW, workH);
            z->prepared = false;
            return false;
        }
        if (useWorkOut && !z->createWorkOut(workW, workH, chosenHistoryFmt)) {
            VKR_ZFG_LOGE("vkr_zerofg_prepare: failed to allocate workOut image %ux%u", workW, workH);
            z->destroyHistory();
            z->prepared = false;
            return false;
        }
        z->width = width;
        z->height = height;
        z->workWidth = workW;
        z->workHeight = workH;
        z->historyFormat = chosenHistoryFmt;
        z->swapchainFormat = swapchainFormat;
        z->seenSource = false;
        z->newFrame = false;
    }

    const VkFormat engineOutFmt = useWorkOut ? chosenHistoryFmt : swapchainFormat;
    z->prepared = z->engine->EnsureReady(workW, workH, chosenHistoryFmt, engineOutFmt);
    return z->prepared;
}

uint32_t vkr_zerofg_plan(VkrZeroFg* z, VkSwapchainKHR swapchain, uint32_t freeImages,
                         uint64_t sourceFrames, float refreshRate,
                         ludashi::zerofg_host::ZeroFgPlan* outPlan, uint64_t* outIssueNs) {
    if (outPlan) *outPlan = {};
    if (outIssueNs) *outIssueNs = 0;
    if (!z || !z->prepared || !z->engine) return 0;

    z->newFrame = !z->seenSource || z->lastSourceFrames != sourceFrames;
    if (!z->newFrame) return 0;
    z->pendingSourceFrames = sourceFrames;

    z->pollPastPresentationTiming(swapchain);
    uint64_t driverPeriod = z->queryDriverRefreshNs(swapchain);
    if (refreshRate >= 24.0f && refreshRate <= 1000.0f) {
        const uint64_t appPeriod = static_cast<uint64_t>(1000000000.0 / static_cast<double>(refreshRate));
        driverPeriod = driverPeriod > 0 ? std::max(driverPeriod, appPeriod) : appPeriod;
    }
    const uint64_t nowNs = ludashi::zerofg_host::ZeroFgEngine::MonotonicNowNs();
    if (outIssueNs) *outIssueNs = nowNs;

    // Only allow generation once we already have at least 1 real frame in history (so curr + prev exist after process).
    const uint32_t effectiveFree = z->hasCurr ? freeImages : 1u;
    const auto plan = z->engine->PlanPair(nowNs, driverPeriod, effectiveFree, sourceFrames);
    if (plan.resetGap) {
        z->hasPrev = false;
    }
    if (outPlan) *outPlan = plan;
    return z->hasCurr ? plan.generatedCount : 0u;
}

bool vkr_zerofg_needs_history(const VkrZeroFg* z) {
    return z && z->prepared && z->newFrame;
}

void vkr_zerofg_process(VkrZeroFg* z, VkCommandBuffer cmd, VkImage source,
                        uint32_t width, uint32_t height, uint32_t /*generations*/) {
    if (!z || !z->prepared || !z->newFrame || width != z->width || height != z->height) return;

    z->newFrame = false;
    z->seenSource = true;
    z->lastSourceFrames = z->pendingSourceFrames;

    const uint32_t dstSlot = z->writeSlot;
    z->writeSlot = (z->writeSlot + 1u) % VkrZeroFg::kHistorySlots;
    HistoryImage& dst = z->history[dstSlot];

    // Source comes out of frameGenRenderPass in VK_IMAGE_LAYOUT_GENERAL.
    barrierImage(z->vk, cmd, source,
                 VK_IMAGE_LAYOUT_GENERAL, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                 VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT | VK_ACCESS_SHADER_WRITE_BIT,
                 VK_ACCESS_TRANSFER_READ_BIT,
                 VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT | VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT,
                 VK_PIPELINE_STAGE_TRANSFER_BIT);
    barrierImage(z->vk, cmd, dst.image,
                 VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
                 0, VK_ACCESS_TRANSFER_WRITE_BIT,
                 VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT);

    if (z->historyFormat == z->swapchainFormat &&
        width == z->workWidth && height == z->workHeight) {
        VkImageCopy copy{};
        copy.srcSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1};
        copy.dstSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1};
        copy.extent = {width, height, 1};
        z->vk.CmdCopyImage(cmd, source, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                           dst.image, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, 1, &copy);
    } else {
        VkImageBlit blit{};
        blit.srcSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1};
        blit.srcOffsets[1] = {static_cast<int32_t>(width), static_cast<int32_t>(height), 1};
        blit.dstSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1};
        blit.dstOffsets[1] = {static_cast<int32_t>(z->workWidth), static_cast<int32_t>(z->workHeight), 1};
        const VkFilter filter = (width != z->workWidth || height != z->workHeight)
            ? VK_FILTER_LINEAR : VK_FILTER_NEAREST;
        z->vk.CmdBlitImage(cmd, source, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                           dst.image, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, 1, &blit, filter);
    }

    barrierImage(z->vk, cmd, dst.image,
                 VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL,
                 VK_ACCESS_TRANSFER_WRITE_BIT, VK_ACCESS_SHADER_READ_BIT,
                 VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT);
    barrierImage(z->vk, cmd, source,
                 VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, VK_IMAGE_LAYOUT_GENERAL,
                 VK_ACCESS_TRANSFER_READ_BIT, VK_ACCESS_TRANSFER_READ_BIT | VK_ACCESS_SHADER_READ_BIT,
                 VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT | VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT);

    dst.sequence = z->nextSequence++;
    dst.initialized = true;
    if (z->hasCurr) {
        z->prevSlot = z->currSlot;
        z->hasPrev = true;
    }
    z->currSlot = dstSlot;
    z->hasCurr = true;
}

bool vkr_zerofg_generate_into(VkrZeroFg* z, VkCommandBuffer cmd, uint32_t /*generationIndex*/,
                              float phase, VkImage target, VkImageView targetView,
                              VkFormat targetFormat, VkImageUsageFlags targetUsage,
                              VkImageLayout targetLayout, uint32_t width, uint32_t height) {
    if (!z || !z->prepared || !z->engine || !z->hasPrev || !z->hasCurr) return false;

    const HistoryImage& prevH = z->history[z->prevSlot];
    const HistoryImage& currH = z->history[z->currSlot];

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

    const bool useWorkOut = (z->workOut.image != VK_NULL_HANDLE &&
                             (width != z->workWidth || height != z->workHeight));

    if (useWorkOut) {
        barrierImage(z->vk, cmd, z->workOut.image,
                     VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_GENERAL,
                     0, VK_ACCESS_SHADER_WRITE_BIT | VK_ACCESS_TRANSFER_WRITE_BIT,
                     VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT,
                     VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT | VK_PIPELINE_STAGE_TRANSFER_BIT);
    }

    zerofg::Image outImg{};
    if (useWorkOut) {
        outImg.image = z->workOut.image;
        outImg.view = z->workOut.view;
        outImg.layout = VK_IMAGE_LAYOUT_GENERAL;
        outImg.format = z->workOut.format;
        outImg.width = z->workOut.width;
        outImg.height = z->workOut.height;
        outImg.usage = VK_IMAGE_USAGE_STORAGE_BIT | VK_IMAGE_USAGE_TRANSFER_SRC_BIT |
                       VK_IMAGE_USAGE_TRANSFER_DST_BIT;
    } else {
        outImg.image = target;
        outImg.view = targetView;
        outImg.layout = targetLayout;
        outImg.format = targetFormat;
        outImg.width = width;
        outImg.height = height;
        outImg.usage = targetUsage;
    }
    outImg.tiling = VK_IMAGE_TILING_OPTIMAL;
    outImg.creation_facts_known = true;

    const uint32_t ctxIdx = z->engine->NextContextIndex();
    const auto status = z->engine->Interpolate(cmd, ctxIdx, prevImg, currImg, phase, outImg);
    if (status != zerofg::Status::kSuccess) {
        VKR_ZFG_LOGE("ZeroFG Interpolate failed status=%d phase=%.3f", int(status), phase);
        return false;
    }

    if (useWorkOut) {
        barrierImage(z->vk, cmd, z->workOut.image,
                     VK_IMAGE_LAYOUT_GENERAL, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                     VK_ACCESS_SHADER_WRITE_BIT | VK_ACCESS_TRANSFER_WRITE_BIT,
                     VK_ACCESS_TRANSFER_READ_BIT,
                     VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT | VK_PIPELINE_STAGE_TRANSFER_BIT,
                     VK_PIPELINE_STAGE_TRANSFER_BIT);
        VkImageBlit blit{};
        blit.srcSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1};
        blit.srcOffsets[1] = {static_cast<int32_t>(z->workOut.width), static_cast<int32_t>(z->workOut.height), 1};
        blit.dstSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1};
        blit.dstOffsets[1] = {static_cast<int32_t>(width), static_cast<int32_t>(height), 1};
        z->vk.CmdBlitImage(cmd, z->workOut.image, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                           target, targetLayout, 1, &blit, VK_FILTER_LINEAR);
    }
    return true;
}

bool vkr_zerofg_push_present(VkrZeroFg* z, const ludashi::zerofg_host::VkPresentJob& job) {
    if (!z || !z->presentThread.IsRunning()) return false;
    z->presentThread.Push(job);
    return true;
}

uint32_t vkr_zerofg_alloc_present_id(VkrZeroFg* z, uint64_t desiredNs, bool isReal) {
    if (!z) return 0;
    std::lock_guard<std::mutex> lk(z->timingMutex);
    uint32_t id = z->nextPresentId++;
    if (id == 0) id = z->nextPresentId++;
    z->timingRing[id % VkrZeroFg::kTimingRingSize] = {id, desiredNs, isReal};
    return id;
}

void vkr_zerofg_wait_pending(VkrZeroFg* z, uint32_t maxPending) {
    if (z) z->presentThread.WaitPending(maxPending);
}

void vkr_zerofg_flush(VkrZeroFg* z) {
    if (z) z->presentThread.Flush();
}

void vkr_zerofg_forget_targets(VkrZeroFg* z) {
    if (!z) return;
    z->presentThread.Flush();
    z->hasPrev = z->hasCurr = false;
    z->seenSource = z->newFrame = false;
    z->cachedRefreshSwapchain = VK_NULL_HANDLE;
    z->cachedRefreshPeriodNs = 0;
    z->swapchainOutOfDate.store(false, std::memory_order_relaxed);
    if (z->engine) z->engine->ResetPacing();
}

bool vkr_zerofg_take_swapchain_error(VkrZeroFg* z) {
    if (!z) return false;
    return z->swapchainOutOfDate.exchange(false, std::memory_order_acq_rel);
}

const char* vkr_zerofg_backend_name(const VkrZeroFg* z) {
    return (z && z->engine) ? z->engine->ActiveBackendName() : "none";
}
