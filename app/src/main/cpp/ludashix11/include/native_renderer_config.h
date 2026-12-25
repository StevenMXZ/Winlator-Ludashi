#pragma once
#include <string>
#include <memory>
#include "../../winlator/renderer/vulkan/frame_history.h"

namespace ludashi::x11 {
// Immutable startup options, initialized before the screen worker is created.
struct NativeRendererConfig {
    enum class Backend { Vulkan, EGL, DisplayX };
    Backend backend = Backend::Vulkan;
    bool trueDisplayX{}, performanceMode{true}, presentAtRefreshRate{true}, precisePresentation{};
    std::shared_ptr<FrameHistory> frameHistory = std::make_shared<FrameHistory>();
    std::string pipelineDirectory;
    std::string driverPath, libraryName, nativeLibDir;
    bool swapRB = false;
    int presentMode = 2; // VK_PRESENT_MODE_FIFO_KHR
};
}
