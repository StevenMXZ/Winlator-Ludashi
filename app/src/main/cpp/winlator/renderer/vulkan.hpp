#pragma once

#include <renderer_jni.hpp>

struct VulkanTable {
    PFN_vkGetFenceFdKHR GetFenceFdKHR = nullptr;
    PFN_vkGetSemaphoreFdKHR GetSemaphoreFdKHR = nullptr;
    PFN_vkImportSemaphoreFdKHR ImportSemaphoreFdKHR = nullptr;
};