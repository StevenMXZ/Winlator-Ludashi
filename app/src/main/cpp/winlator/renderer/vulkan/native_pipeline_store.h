#pragma once

#include <vulkan/vulkan.h>
#include <cstdio>
#include <cerrno>
#include <cstring>
#include <ctime>
#include <fcntl.h>
#include <memory>
#include <string>
#include <sys/file.h>
#include <sys/stat.h>
#include <unistd.h>
#include <vector>

// Only the session holding the lock reads or publishes a disk cache. Consume
// the old file before handing bytes to the driver so a crash gets a cold retry.
class NativePipelineStore {
public:
    static constexpr size_t maxBytes = 8 * 1024 * 1024;
    ~NativePipelineStore() { if (lockFd >= 0) close(lockFd); }
    bool Open(const char* directory, uint32_t rendererBuild, int64_t now = std::time(nullptr)) {
        build = rendererBuild;
        opened = created = now;
        if (!directory || !*directory) return false;
        path = std::string(directory) + "/xpp-vulkan";
        lockFd = open((path + ".lock").c_str(), O_CREAT | O_RDWR | O_CLOEXEC, 0600);
        if (lockFd < 0 || flock(lockFd, LOCK_EX | LOCK_NB) != 0) return false;
        unlink((path + ".tmp").c_str());
        const auto reset = path + ".reset";
        if (access(reset.c_str(), F_OK) == 0) {
            if (unlink(path.c_str()) != 0 && errno != ENOENT) return false;
            unlink(reset.c_str());
        }
        return true;
    }
    std::vector<uint8_t> Load(const VkPhysicalDeviceProperties& props) {
        File file(fopen(path.c_str(), "rb"));
        if (!file || unlink(path.c_str()) != 0) return {};
        struct stat info{};
        Header h{};
        if (fstat(fileno(file.get()), &info) || fread(&h, sizeof(h), 1, file.get()) != 1 ||
            h.created <= 0 || h.created > opened || opened - h.created >= 30 * 86400 ||
            h.build != build || h.driver != props.driverVersion ||
            h.size < sizeof(VkPipelineCacheHeaderVersionOne) || h.size > maxBytes ||
            info.st_size != static_cast<off_t>(sizeof(h) + h.size)) return {};
        std::vector<uint8_t> data(h.size);
        if (fread(data.data(), 1, data.size(), file.get()) != data.size() ||
            Checksum(data) != h.checksum) return {};
        VkPipelineCacheHeaderVersionOne vk{};
        memcpy(&vk, data.data(), sizeof(vk));
        if (vk.headerSize != sizeof(vk) || vk.headerVersion != VK_PIPELINE_CACHE_HEADER_VERSION_ONE ||
            vk.vendorID != props.vendorID || vk.deviceID != props.deviceID ||
            memcmp(vk.pipelineCacheUUID, props.pipelineCacheUUID, VK_UUID_SIZE)) return {};
        created = h.created; // Rewriting a warm cache must not extend its lifetime.
        return data;
    }
    void Save(const std::vector<uint8_t>& data, uint32_t driver) const {
        if (data.size() < sizeof(VkPipelineCacheHeaderVersionOne) || data.size() > maxBytes) return;
        auto tmp = path + ".tmp";
        File file(fopen(tmp.c_str(), "wb"));
        if (!file) return;
        Header h{created, build, driver, static_cast<uint32_t>(data.size()), Checksum(data)};
        if (fwrite(&h, sizeof(h), 1, file.get()) == 1 &&
            fwrite(data.data(), 1, data.size(), file.get()) == data.size() &&
            fflush(file.get()) == 0 && fsync(fileno(file.get())) == 0 &&
            fclose(file.release()) == 0) rename(tmp.c_str(), path.c_str());
        unlink(tmp.c_str());
    }
private:
    struct CloseFile { void operator()(FILE* file) const { fclose(file); } };
    using File = std::unique_ptr<FILE, CloseFile>;
    uint32_t build{};
    int64_t opened{}, created{};
    struct Header { int64_t created; uint32_t build, driver, size, checksum; };
    static uint32_t Checksum(const std::vector<uint8_t>& data) {
        uint32_t hash = 2166136261u;
        for (auto byte : data) hash = (hash ^ byte) * 16777619u;
        return hash;
    }
    std::string path;
    int lockFd{-1};
};
