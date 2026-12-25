#pragma once

#include <vulkan/vulkan.h>
#include <atomic>
#include <cstdint>
#include <mutex>

#include "zerofg/backend_capabilities.h"
#include "../../zerofg/zerofg_engine.hpp"
#include "../../zerofg/zerofg_present_thread.hpp"

struct VkrZeroFg;

VkrZeroFg* vkr_zerofg_create(PFN_vkGetInstanceProcAddr gipa,
                             VkInstance instance,
                             VkPhysicalDevice physicalDevice,
                             VkDevice device,
                             const zerofg::Capabilities& capabilities,
                             std::mutex* queueMutex,
                             bool displayTimingEnabled,
                             std::atomic<uint64_t>* generatedCounter);

void vkr_zerofg_destroy(VkrZeroFg* engine);

void vkr_zerofg_configure(VkrZeroFg* engine,
                          uint32_t multiplier,
                          uint32_t targetRate,
                          uint32_t qualityPercent,
                          float refreshRate);

bool vkr_zerofg_prepare(VkrZeroFg* engine,
                        uint32_t width,
                        uint32_t height,
                        VkFormat swapchainFormat);

uint32_t vkr_zerofg_plan(VkrZeroFg* engine,
                         VkSwapchainKHR swapchain,
                         uint32_t freeImages,
                         uint64_t sourceFrames,
                         float refreshRate,
                         ludashi::zerofg_host::ZeroFgPlan* outPlan,
                         uint64_t* outIssueNs);

bool vkr_zerofg_needs_history(const VkrZeroFg* engine);

void vkr_zerofg_process(VkrZeroFg* engine,
                        VkCommandBuffer cmd,
                        VkImage source,
                        uint32_t width,
                        uint32_t height,
                        uint32_t generations);

bool vkr_zerofg_generate_into(VkrZeroFg* engine,
                              VkCommandBuffer cmd,
                              uint32_t generationIndex,
                              float phase,
                              VkImage target,
                              VkImageView targetView,
                              VkFormat targetFormat,
                              VkImageUsageFlags targetUsage,
                              VkImageLayout targetLayout,
                              uint32_t width,
                              uint32_t height);

bool vkr_zerofg_push_present(VkrZeroFg* engine,
                             const ludashi::zerofg_host::VkPresentJob& job);

uint32_t vkr_zerofg_alloc_present_id(VkrZeroFg* engine, uint64_t desiredNs, bool isReal);

void vkr_zerofg_wait_pending(VkrZeroFg* engine, uint32_t maxPending);
void vkr_zerofg_flush(VkrZeroFg* engine);
void vkr_zerofg_forget_targets(VkrZeroFg* engine);
bool vkr_zerofg_take_swapchain_error(VkrZeroFg* engine);
const char* vkr_zerofg_backend_name(const VkrZeroFg* engine);
