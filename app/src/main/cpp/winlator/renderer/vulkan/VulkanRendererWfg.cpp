#include "VulkanRendererContext.h"
#include "lsfg/vkr_lsfg.h"
#include "wfg/vkr_wfg.h"
#include "zerofg/vkr_zerofg.h"

void VulkanRendererContext::setFrameGenerationEngine(int engine) {
    std::unique_lock<std::shared_mutex> frameLock(frameMutex);
    std::lock_guard<std::mutex> renderLock(renderMutex);
    // No engine switch while running. Container/shortcut selection is applied
    // before configureFrameGeneration, including after surface reattachment.
    if (!frameGenRequested) frameGenEngine = (engine == 1 || engine == 2) ? engine : 0;
}

void VulkanRendererContext::processFrameGeneration(VkCommandBuffer cb, VkImage source,
                                                    uint32_t generatedCount) {
    if (frameGenEngine == 2)
        vkr_zerofg_process(zeroFg, cb, source, swapchainExt.width, swapchainExt.height, generatedCount);
    else if (frameGenEngine == 1)
        vkr_wfg_process(wfg, cb, source, swapchainExt.width, swapchainExt.height, generatedCount);
    else
        vkr_lsfg_process(frameGen, cb, source, swapchainExt.width, swapchainExt.height, generatedCount);
}

void VulkanRendererContext::generateFrameGeneration(VkCommandBuffer cb, uint32_t generation,
                                                     uint32_t targetIndex, VkImage image,
                                                     VkImageView view) {
    if (frameGenEngine == 2) {
        const float phase = generation < zeroFgActivePlan.generatedCount
            ? zeroFgActivePlan.outputs[generation].phase : 0.5f;
        const VkImageUsageFlags usage = VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT |
            VK_IMAGE_USAGE_TRANSFER_DST_BIT |
            (frameGenSwapchainStorage ? VK_IMAGE_USAGE_STORAGE_BIT : 0u);
        if (!vkr_zerofg_generate_into(zeroFg, cb, generation, phase, image, view,
                                      swapchainFmt, usage, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
                                      swapchainExt.width, swapchainExt.height)) {
            VkImageCopy copy{};
            copy.srcSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1};
            copy.dstSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1};
            copy.extent = {swapchainExt.width, swapchainExt.height, 1};
            vk_.CmdCopyImage(cb, frameGenTargets[currentFrame].image, VK_IMAGE_LAYOUT_GENERAL,
                             image, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, 1, &copy);
        }
    } else if (frameGenEngine == 1)
        vkr_wfg_generate_into(wfg, cb, generation, image, view, swapchainExt.width, swapchainExt.height);
    else
        vkr_lsfg_generate_into(frameGen, cb, generation, targetIndex, image, view,
                               swapchainExt.width, swapchainExt.height);
}
