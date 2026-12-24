#include "pacer_state.h"

#include <vulkan/vk_layer.h>

#include <cerrno>
#include <cstdlib>
#include <cstring>
#include <memory>
#include <mutex>
#include <unordered_map>
#include <vector>

#define LAYER_EXPORT extern "C" __attribute__((visibility("default")))

namespace {
using namespace vulkan_pacer;

struct Instance {
    VkInstance handle = VK_NULL_HANDLE;
    PFN_vkGetInstanceProcAddr getProc = nullptr;
    PFN_GetPhysicalDeviceProcAddr getPhysicalProc = nullptr;
};

struct Device {
    VkDevice handle = VK_NULL_HANDLE;
    PFN_vkGetDeviceProcAddr getProc = nullptr;
    PFN_vkDestroyDevice destroy = nullptr;
    PFN_vkQueuePresentKHR present = nullptr;
    PFN_vkDestroySwapchainKHR destroySwapchain = nullptr;
    PFN_vkQueueSubmit submit = nullptr;
    PFN_vkCreateFence createFence = nullptr;
    PFN_vkDestroyFence destroyFence = nullptr;
    PFN_vkWaitForFences waitForFences = nullptr;
    PFN_vkResetFences resetFences = nullptr;
    bool useFence = false;
    VkFence fence = VK_NULL_HANDLE;
    bool pending = false;
    std::mutex fenceMutex;
};

std::mutex dispatchMutex;
std::unordered_map<void*, Instance> instances;
std::unordered_map<void*, std::shared_ptr<Device>> devices;

template <class Handle>
void* DispatchKey(Handle handle) {
    return handle ? *reinterpret_cast<void* const*>(handle) : nullptr;
}

template <class Info>
Info* FindLink(const void* chain, VkStructureType type) {
    for (auto* entry = static_cast<const VkBaseInStructure*>(chain); entry; entry = entry->pNext) {
        if (entry->sType != type) continue;
        auto* info = reinterpret_cast<const Info*>(entry);
        if (info->function == VK_LAYER_LINK_INFO) return const_cast<Info*>(info);
    }
    return nullptr;
}

template <class Handle>
std::shared_ptr<Device> FindDevice(Handle handle) {
    std::lock_guard lock(dispatchMutex);
    auto entry = devices.find(DispatchKey(handle));
    return entry == devices.end() ? nullptr : entry->second;
}

template <class Handle>
Instance FindInstance(Handle handle) {
    std::lock_guard lock(dispatchMutex);
    auto entry = instances.find(DispatchKey(handle));
    return entry == instances.end() ? Instance{} : entry->second;
}

class PresentPacer {
public:
    PresentPacer() { mapping.Open(std::getenv("VULKAN_PACER_STATE")); }

    int64_t Schedule(Device& device, VkQueue queue, const VkPresentInfoKHR& presentInfo) {
        auto* state = mapping.Get();
        if (!state || presentInfo.swapchainCount == 0) return 0;
        if (state->Limit() <= 0 && !activeSwapchain.load(std::memory_order_relaxed)) return 0;

        std::lock_guard lock(mutex);
        const int limit = state->Limit();
        if (limit <= 0) {
            Clear();
            return 0;
        }

        const int64_t now = NowNs();
        if (now - lastPresent >= LeaseMs * NanosecondsPerMillisecond) Clear();
        const auto* end = presentInfo.pSwapchains + presentInfo.swapchainCount;
        if (swapchain && (queue != activeQueue ||
                std::find(presentInfo.pSwapchains, end, swapchain) == end)) return 0;
        if (!state->Claim(pid, now / NanosecondsPerMillisecond)) return 0;

        if (!swapchain) {
            activeDevice = device.handle;
            activeQueue = queue;
            swapchain = presentInfo.pSwapchains[0];
            activeSwapchain.store(true, std::memory_order_relaxed);
        }
        lastPresent = now;

        const int64_t period = NanosecondsPerSecond / limit;
        if (limit != lastLimit) {
            nextFrame = now + period;
        } else {
            nextFrame = std::max(nextFrame + period, now);
        }
        lastLimit = limit;

        // Leave the time-based limiter available on queues that cannot accept submits.
        PaceGpu(device, queue, std::clamp(nextFrame - NowNs(), int64_t{0},
                                         4 * NanosecondsPerMillisecond));
        return nextFrame;
    }

    void SleepUntil(int64_t deadline) const {
        if (deadline <= 0) return;
        auto* state = mapping.Get();
        if (!state) return;
        const int limit = state->Limit();
        if (limit <= 0) return;
        constexpr int64_t SpinMarginNs = 500'000; // 0.5 ms spin tail avoids kernel timer oversleep jitter
        for (int64_t now = NowNs(); now < deadline && state->Limit() == limit; now = NowNs()) {
            const int64_t remaining = deadline - now;
            if (remaining > SpinMarginNs) {
                const int64_t sleepTarget = std::min(deadline - SpinMarginNs, now + 50 * NanosecondsPerMillisecond);
                const timespec time{static_cast<time_t>(sleepTarget / NanosecondsPerSecond),
                                    static_cast<long>(sleepTarget % NanosecondsPerSecond)};
                const int result = clock_nanosleep(CLOCK_MONOTONIC, TIMER_ABSTIME, &time, nullptr);
                if (result != 0 && result != EINTR) break;
            } else {
#if defined(__aarch64__)
                asm volatile("yield" ::: "memory");
#elif defined(__x86_64__) || defined(__i386__)
                asm volatile("pause" ::: "memory");
#endif
            }
        }
    }

    void ReleaseSwapchain(VkDevice device, VkSwapchainKHR destroyed) {
        std::lock_guard lock(mutex);
        if (activeDevice == device && swapchain == destroyed) Clear();
    }

    void DestroyDevice(Device& device) {
        {
            std::lock_guard lock(mutex);
            if (activeDevice == device.handle) Clear();
        }
        std::lock_guard fenceLock(device.fenceMutex);
        if (!device.fence) return;
        if (device.pending) {
            device.waitForFences(device.handle, 1, &device.fence, VK_TRUE, UINT64_MAX);
            device.pending = false;
        }
        device.destroyFence(device.handle, device.fence, nullptr);
        device.fence = VK_NULL_HANDLE;
    }

private:
    void Clear() {
        if (swapchain && mapping.Get()) mapping.Get()->Release(pid);
        activeDevice = VK_NULL_HANDLE;
        activeQueue = VK_NULL_HANDLE;
        swapchain = VK_NULL_HANDLE;
        activeSwapchain.store(false, std::memory_order_relaxed);
        lastLimit = 0;
    }

    static void PaceGpu(Device& device, VkQueue queue, uint64_t timeout) {
        std::lock_guard fenceLock(device.fenceMutex);
        if (!device.useFence) return;
        if (!device.fence) {
            const VkFenceCreateInfo info{VK_STRUCTURE_TYPE_FENCE_CREATE_INFO, nullptr, 0};
            VkFence fence = VK_NULL_HANDLE;
            if (device.createFence(device.handle, &info, nullptr, &fence) != VK_SUCCESS) {
                device.useFence = false;
                return;
            }
            device.fence = fence;
        }
        if (device.pending) {
            const VkResult status = device.waitForFences(device.handle, 1, &device.fence, VK_TRUE, timeout);
            if (status == VK_TIMEOUT) return;
            if (status != VK_SUCCESS) {
                device.useFence = false;
                return;
            }
            device.pending = false;
            if (device.resetFences(device.handle, 1, &device.fence) != VK_SUCCESS) {
                device.useFence = false;
                return;
            }
        }
        device.pending = device.submit(queue, 0, nullptr, device.fence) == VK_SUCCESS;
        if (!device.pending) device.useFence = false;
    }

    Mapping mapping;
    const uint32_t pid = static_cast<uint32_t>(getpid());
    std::mutex mutex;
    VkDevice activeDevice = VK_NULL_HANDLE;
    VkQueue activeQueue = VK_NULL_HANDLE;
    VkSwapchainKHR swapchain = VK_NULL_HANDLE;
    std::atomic<bool> activeSwapchain{false};
    int64_t lastPresent = 0;
    int64_t nextFrame = 0;
    int lastLimit = 0;
};

PresentPacer& Pacer() {
    static PresentPacer pacer;
    return pacer;
}

VKAPI_ATTR VkResult VKAPI_CALL CreateInstance(const VkInstanceCreateInfo* info,
        const VkAllocationCallbacks* allocator, VkInstance* instance) {
    auto* chain = FindLink<VkLayerInstanceCreateInfo>(info->pNext, VK_STRUCTURE_TYPE_LOADER_INSTANCE_CREATE_INFO);
    if (!chain || !chain->u.pLayerInfo) return VK_ERROR_INITIALIZATION_FAILED;
    const auto* link = chain->u.pLayerInfo;
    const auto getProc = link->pfnNextGetInstanceProcAddr;
    const auto getPhysicalProc = link->pfnNextGetPhysicalDeviceProcAddr;
    const auto create = reinterpret_cast<PFN_vkCreateInstance>(getProc(VK_NULL_HANDLE, "vkCreateInstance"));
    if (!create) return VK_ERROR_INITIALIZATION_FAILED;
    chain->u.pLayerInfo = link->pNext;

    const VkResult result = create(info, allocator, instance);
    if (result == VK_SUCCESS) {
        std::lock_guard lock(dispatchMutex);
        instances.emplace(DispatchKey(*instance), Instance{*instance, getProc, getPhysicalProc});
    }
    return result;
}

VKAPI_ATTR void VKAPI_CALL DestroyInstance(VkInstance instance, const VkAllocationCallbacks* allocator) {
    const auto context = FindInstance(instance);
    if (!context.handle) return;
    {
        std::lock_guard lock(dispatchMutex);
        instances.erase(DispatchKey(instance));
    }
    const auto destroy = reinterpret_cast<PFN_vkDestroyInstance>(context.getProc(instance, "vkDestroyInstance"));
    if (destroy) destroy(instance, allocator);
}

bool QueuesCanSubmit(const Instance& instance, VkPhysicalDevice physicalDevice,
                     const VkDeviceCreateInfo& info) {
    const auto getProperties = reinterpret_cast<PFN_vkGetPhysicalDeviceQueueFamilyProperties>(
            instance.getProc(instance.handle, "vkGetPhysicalDeviceQueueFamilyProperties"));
    if (!getProperties) return false;
    uint32_t count = 0;
    getProperties(physicalDevice, &count, nullptr);
    std::vector<VkQueueFamilyProperties> families(count);
    getProperties(physicalDevice, &count, families.data());
    for (uint32_t i = 0; i < info.queueCreateInfoCount; ++i) {
        const auto& queue = info.pQueueCreateInfos[i];
        if (queue.queueFamilyIndex >= count || (queue.flags & VK_DEVICE_QUEUE_CREATE_PROTECTED_BIT) ||
            !(families[queue.queueFamilyIndex].queueFlags &
              (VK_QUEUE_GRAPHICS_BIT | VK_QUEUE_COMPUTE_BIT | VK_QUEUE_TRANSFER_BIT))) return false;
    }
    return true;
}

VKAPI_ATTR VkResult VKAPI_CALL CreateDevice(VkPhysicalDevice physicalDevice, const VkDeviceCreateInfo* info,
        const VkAllocationCallbacks* allocator, VkDevice* device) {
    const auto instance = FindInstance(physicalDevice);
    auto* chain = FindLink<VkLayerDeviceCreateInfo>(info->pNext, VK_STRUCTURE_TYPE_LOADER_DEVICE_CREATE_INFO);
    if (!instance.handle || !chain || !chain->u.pLayerInfo) return VK_ERROR_INITIALIZATION_FAILED;
    const auto* link = chain->u.pLayerInfo;
    const auto getProc = link->pfnNextGetDeviceProcAddr;
    const auto create = reinterpret_cast<PFN_vkCreateDevice>(
            link->pfnNextGetInstanceProcAddr(instance.handle, "vkCreateDevice"));
    if (!create) return VK_ERROR_INITIALIZATION_FAILED;
    chain->u.pLayerInfo = link->pNext;

    const VkResult result = create(physicalDevice, info, allocator, device);
    if (result != VK_SUCCESS) return result;

    auto context = std::make_shared<Device>();
    context->handle = *device;
    context->getProc = getProc;
#define DEVICE_PROC(name) reinterpret_cast<PFN_vk##name>(getProc(*device, "vk" #name))
    context->destroy = DEVICE_PROC(DestroyDevice);
    context->present = DEVICE_PROC(QueuePresentKHR);
    context->destroySwapchain = DEVICE_PROC(DestroySwapchainKHR);
    context->submit = DEVICE_PROC(QueueSubmit);
    context->createFence = DEVICE_PROC(CreateFence);
    context->destroyFence = DEVICE_PROC(DestroyFence);
    context->waitForFences = DEVICE_PROC(WaitForFences);
    context->resetFences = DEVICE_PROC(ResetFences);
#undef DEVICE_PROC
    context->useFence = context->present && context->submit && context->createFence && context->destroyFence &&
                        context->waitForFences && context->resetFences && QueuesCanSubmit(instance, physicalDevice, *info);

    std::lock_guard lock(dispatchMutex);
    devices.emplace(DispatchKey(*device), std::move(context));
    return result;
}

VKAPI_ATTR void VKAPI_CALL DestroyDevice(VkDevice device, const VkAllocationCallbacks* allocator) {
    std::shared_ptr<Device> context;
    {
        std::lock_guard lock(dispatchMutex);
        auto it = devices.find(DispatchKey(device));
        if (it == devices.end()) return;
        context = std::move(it->second);
        devices.erase(it);
    }
    Pacer().DestroyDevice(*context);
    if (context->destroy) context->destroy(device, allocator);
}

VKAPI_ATTR void VKAPI_CALL DestroySwapchain(VkDevice device, VkSwapchainKHR swapchain,
                                            const VkAllocationCallbacks* allocator) {
    auto context = FindDevice(device);
    if (!context || !context->destroySwapchain) return;
    Pacer().ReleaseSwapchain(device, swapchain);
    context->destroySwapchain(device, swapchain, allocator);
}

VKAPI_ATTR VkResult VKAPI_CALL QueuePresent(VkQueue queue, const VkPresentInfoKHR* info) {
    auto context = FindDevice(queue);
    if (!context || !context->present) return VK_ERROR_INITIALIZATION_FAILED;
    const VkResult result = context->present(queue, info);
    if (result == VK_SUCCESS || result == VK_SUBOPTIMAL_KHR) {
        auto& pacer = Pacer();
        pacer.SleepUntil(pacer.Schedule(*context, queue, *info));
    }
    return result;
}

VKAPI_ATTR PFN_vkVoidFunction VKAPI_CALL GetPhysicalDeviceProc(VkInstance instance, const char* name) {
    const auto context = FindInstance(instance);
    return context.getPhysicalProc ? context.getPhysicalProc(instance, name) : nullptr;
}
constexpr const char* kLayerName = "VK_LAYER_VULKAN_pacer";
constexpr const char* kLayerDescription = "Vulkan Pacer";

VkResult FillLayerProperties(uint32_t* pPropertyCount, VkLayerProperties* pProperties) {
    if (!pPropertyCount) return VK_ERROR_INITIALIZATION_FAILED;
    if (!pProperties) {
        *pPropertyCount = 1;
        return VK_SUCCESS;
    }
    if (*pPropertyCount == 0) return VK_INCOMPLETE;
    VkLayerProperties props{};
    std::strncpy(props.layerName, kLayerName, VK_MAX_EXTENSION_NAME_SIZE - 1);
    props.specVersion = VK_MAKE_VERSION(1, 3, 0);
    props.implementationVersion = 1;
    std::strncpy(props.description, kLayerDescription, VK_MAX_DESCRIPTION_SIZE - 1);
    pProperties[0] = props;
    *pPropertyCount = 1;
    return VK_SUCCESS;
}
} // namespace

LAYER_EXPORT VKAPI_ATTR VkResult VKAPI_CALL vkEnumerateInstanceLayerProperties(
        uint32_t* pPropertyCount, VkLayerProperties* pProperties) {
    return FillLayerProperties(pPropertyCount, pProperties);
}

LAYER_EXPORT VKAPI_ATTR VkResult VKAPI_CALL vkEnumerateDeviceLayerProperties(
        VkPhysicalDevice /*physicalDevice*/, uint32_t* pPropertyCount, VkLayerProperties* pProperties) {
    return FillLayerProperties(pPropertyCount, pProperties);
}

LAYER_EXPORT VKAPI_ATTR VkResult VKAPI_CALL vkEnumerateInstanceExtensionProperties(
        const char* pLayerName, uint32_t* pPropertyCount, VkExtensionProperties* /*pProperties*/) {
    if (pLayerName && std::strcmp(pLayerName, kLayerName) == 0) {
        if (pPropertyCount) *pPropertyCount = 0;
        return VK_SUCCESS;
    }
    return VK_ERROR_LAYER_NOT_PRESENT;
}

LAYER_EXPORT VKAPI_ATTR VkResult VKAPI_CALL vkEnumerateDeviceExtensionProperties(
        VkPhysicalDevice physicalDevice, const char* pLayerName,
        uint32_t* pPropertyCount, VkExtensionProperties* pProperties) {
    if (pLayerName) {
        if (std::strcmp(pLayerName, kLayerName) == 0) {
            if (pPropertyCount) *pPropertyCount = 0;
            return VK_SUCCESS;
        }
        return VK_ERROR_LAYER_NOT_PRESENT;
    }
    const auto context = FindInstance(physicalDevice);
    if (context.handle && context.getProc) {
        const auto next = reinterpret_cast<PFN_vkEnumerateDeviceExtensionProperties>(
                context.getProc(context.handle, "vkEnumerateDeviceExtensionProperties"));
        if (next) return next(physicalDevice, nullptr, pPropertyCount, pProperties);
    }
    if (pPropertyCount) *pPropertyCount = 0;
    return VK_SUCCESS;
}

LAYER_EXPORT VKAPI_ATTR PFN_vkVoidFunction VKAPI_CALL vkGetDeviceProcAddr(VkDevice device, const char* name) {
    if (!name) return nullptr;
    const auto context = FindDevice(device);
    if (!context) return nullptr;
    if (std::strcmp(name, "vkGetDeviceProcAddr") == 0) return reinterpret_cast<PFN_vkVoidFunction>(vkGetDeviceProcAddr);
    if (std::strcmp(name, "vkDestroyDevice") == 0) return reinterpret_cast<PFN_vkVoidFunction>(DestroyDevice);
    if (std::strcmp(name, "vkQueuePresentKHR") == 0 && context->present)
        return reinterpret_cast<PFN_vkVoidFunction>(QueuePresent);
    if (std::strcmp(name, "vkDestroySwapchainKHR") == 0 && context->destroySwapchain)
        return reinterpret_cast<PFN_vkVoidFunction>(DestroySwapchain);
    return context->getProc(device, name);
}

LAYER_EXPORT VKAPI_ATTR PFN_vkVoidFunction VKAPI_CALL vkGetInstanceProcAddr(VkInstance instance, const char* name) {
    if (!name) return nullptr;
    if (std::strcmp(name, "vkGetInstanceProcAddr") == 0) return reinterpret_cast<PFN_vkVoidFunction>(vkGetInstanceProcAddr);
    if (std::strcmp(name, "vkCreateInstance") == 0) return reinterpret_cast<PFN_vkVoidFunction>(CreateInstance);
    if (std::strcmp(name, "vkEnumerateInstanceLayerProperties") == 0)
        return reinterpret_cast<PFN_vkVoidFunction>(vkEnumerateInstanceLayerProperties);
    if (std::strcmp(name, "vkEnumerateInstanceExtensionProperties") == 0)
        return reinterpret_cast<PFN_vkVoidFunction>(vkEnumerateInstanceExtensionProperties);
    if (!instance) return nullptr;
    if (std::strcmp(name, "vkEnumerateDeviceLayerProperties") == 0)
        return reinterpret_cast<PFN_vkVoidFunction>(vkEnumerateDeviceLayerProperties);
    if (std::strcmp(name, "vkEnumerateDeviceExtensionProperties") == 0)
        return reinterpret_cast<PFN_vkVoidFunction>(vkEnumerateDeviceExtensionProperties);
    if (std::strcmp(name, "vkGetDeviceProcAddr") == 0) return reinterpret_cast<PFN_vkVoidFunction>(vkGetDeviceProcAddr);
    if (std::strcmp(name, "vkDestroyInstance") == 0) return reinterpret_cast<PFN_vkVoidFunction>(DestroyInstance);
    if (std::strcmp(name, "vkCreateDevice") == 0) return reinterpret_cast<PFN_vkVoidFunction>(CreateDevice);
    if (std::strcmp(name, "vkDestroyDevice") == 0) return reinterpret_cast<PFN_vkVoidFunction>(DestroyDevice);
    const auto context = FindInstance(instance);
    if (!context.getProc) return nullptr;
    const auto next = context.getProc(instance, name);
    if (next && std::strcmp(name, "vkQueuePresentKHR") == 0) return reinterpret_cast<PFN_vkVoidFunction>(QueuePresent);
    if (next && std::strcmp(name, "vkDestroySwapchainKHR") == 0) return reinterpret_cast<PFN_vkVoidFunction>(DestroySwapchain);
    return next;
}

LAYER_EXPORT VKAPI_ATTR VkResult VKAPI_CALL vkNegotiateLoaderLayerInterfaceVersion(
        VkNegotiateLayerInterface* info) {
    if (!info || info->sType != LAYER_NEGOTIATE_INTERFACE_STRUCT ||
        info->loaderLayerInterfaceVersion < 2) return VK_ERROR_INITIALIZATION_FAILED;
    info->loaderLayerInterfaceVersion = 2;
    info->pfnGetInstanceProcAddr = vkGetInstanceProcAddr;
    info->pfnGetDeviceProcAddr = vkGetDeviceProcAddr;
    info->pfnGetPhysicalDeviceProcAddr = GetPhysicalDeviceProc;
    return VK_SUCCESS;
}
