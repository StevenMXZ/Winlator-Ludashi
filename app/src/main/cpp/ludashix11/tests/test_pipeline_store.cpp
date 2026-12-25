#include "native_pipeline_store.h"

#include <cassert>
#include <filesystem>
#include <fstream>

int main(int argc, char** argv) {
    assert(argc == 2);
    const char* dir = argv[1]; // Private temporary directory supplied by the caller.
    const auto path = std::filesystem::path(dir) / "xpp-vulkan";
    VkPhysicalDeviceProperties gpu{};
    gpu.vendorID = 14;
    gpu.deviceID = 42;
    gpu.driverVersion = 7;
    gpu.pipelineCacheUUID[0] = 19;
    VkPipelineCacheHeaderVersionOne header{sizeof(header), VK_PIPELINE_CACHE_HEADER_VERSION_ONE,
        gpu.vendorID, gpu.deviceID, {}};
    memcpy(header.pipelineCacheUUID, gpu.pipelineCacheUUID, VK_UUID_SIZE);
    std::vector<uint8_t> data(256, 0xff);
    memcpy(data.data(), &header, sizeof(header));
    constexpr int64_t day = 86400;
    auto save = [&] {
        NativePipelineStore first, concurrent;
        assert(first.Open(dir, 1, day));
        assert(!concurrent.Open(dir, 1, day));
        first.Save(data, gpu.driverVersion);
    };
    save();
    {
        NativePipelineStore warm;
        assert(warm.Open(dir, 1, 27 * day));
        assert(warm.Load(gpu) == data);
        assert(!std::filesystem::exists(path)); // Process death before Save recovers cold.
        warm.Save(data, gpu.driverVersion);
    }
    {
        NativePipelineStore expired;
        assert(expired.Open(dir, 1, 32 * day));
        assert(expired.Load(gpu).empty());
    }
    for (int failure = 0; failure < 8; ++failure) {
        save();
        auto device = gpu;
        switch (failure) {
        case 0: std::filesystem::resize_file(path, 4); break;
        case 1: std::fstream(path, std::ios::in | std::ios::out | std::ios::binary).seekp(-1, std::ios::end).put(0); break;
        case 2: device.driverVersion++; break;
        case 3: device.pipelineCacheUUID[0]++; break;
        case 4: std::ofstream(path.string() + ".reset").put('1'); break;
        case 5: std::filesystem::resize_file(path, NativePipelineStore::maxBytes + 4096); break;
        case 6: device.deviceID++; break;
        }
        NativePipelineStore next;
        assert(next.Open(dir, failure == 7 ? 2 : 1, day));
        assert(next.Load(device).empty() && !std::filesystem::exists(path));
    }

}
