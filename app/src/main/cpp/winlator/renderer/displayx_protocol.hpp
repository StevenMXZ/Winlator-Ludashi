#pragma once
#include <array>
#include <vector>
#include <map>
#include <algorithm>
#include <cstdint>
#include <cstring>
#include <cerrno>
#include <unistd.h>
#include <sys/socket.h>

namespace displayx_wire {
enum : uint32_t { Create = 1, Destroy = 2, Present = 3, Complete = 4, Reset = 5, Hdr = 6, DestroyComplete = 7 };
struct Packet {
    std::array<uint8_t, 64> bytes{};
    size_t size{};
    int fence{-1};
    Packet() = default;
    Packet(const Packet&) = delete;
    ~Packet() { if (fence >= 0) close(fence); }
    template<class T> T get(size_t offset) const {
        T value{};
        if (offset <= size && sizeof(T) <= size - offset) memcpy(&value, bytes.data() + offset, sizeof(T));
        return value;
    }
    int takeFence() { int value = fence; fence = -1; return value; }
};
inline bool receive(int fd, Packet& packet) {
    iovec data{packet.bytes.data(), packet.bytes.size()};
    alignas(cmsghdr) char control[CMSG_SPACE(8 * sizeof(int))]{};
    msghdr message{};
    message.msg_iov = &data; message.msg_iovlen = 1;
    message.msg_control = control; message.msg_controllen = sizeof(control);
    ssize_t count;
    do { count = recvmsg(fd, &message, MSG_CMSG_CLOEXEC); } while (count < 0 && errno == EINTR);
    bool valid = count >= 4 && !(message.msg_flags & (MSG_TRUNC | MSG_CTRUNC));
    unsigned descriptors = 0;
    for (auto *h = CMSG_FIRSTHDR(&message); h; h = CMSG_NXTHDR(&message, h)) {
        if (h->cmsg_level != SOL_SOCKET || h->cmsg_type != SCM_RIGHTS || h->cmsg_len < CMSG_LEN(0)) { valid = false; continue; }
        size_t n = (h->cmsg_len - CMSG_LEN(0)) / sizeof(int);
        for (size_t i = 0; i < n; ++i) {
            int value; memcpy(&value, CMSG_DATA(h) + i * sizeof(int), sizeof(value));
            if (descriptors++ == 0) packet.fence = value; else close(value);
        }
    }
    packet.size = count > 0 ? size_t(count) : 0;
    if (descriptors > 1) valid = false;
    if (!valid && packet.fence >= 0) { close(packet.fence); packet.fence = -1; }
    return valid;
}
template<class T> inline void append(std::vector<uint8_t>& packet, const T& value) {
    const auto *p = reinterpret_cast<const uint8_t*>(&value);
    packet.insert(packet.end(), p, p + sizeof(T));
}
struct Completion { uint8_t id; uint64_t present; uint32_t index; };
// One SEQPACKET message can carry several independent swapchain groups.
inline std::vector<uint8_t> completion(const std::vector<Completion>& values) {
    if (values.size() == 1) {
        std::vector<uint8_t> packet;
        packet.reserve(25);
        append(packet, uint32_t(Complete)); append(packet, uint32_t(1));
        append(packet, values[0].id); append(packet, values[0].present);
        append(packet, uint32_t(1)); append(packet, values[0].index);
        return packet;
    }
    std::map<uint8_t, std::vector<Completion>> groups;
    for (const auto& v : values) groups[v.id].push_back(v);
    std::vector<uint8_t> packet;
    append(packet, uint32_t(Complete)); append(packet, uint32_t(groups.size()));
    for (const auto& [id, group] : groups) {
        uint64_t present = UINT64_MAX;
        for (const auto& v : group) if (v.present != UINT64_MAX)
            present = present == UINT64_MAX ? v.present : std::max(present, v.present);
        append(packet, id); append(packet, present);
        append(packet, uint32_t(group.size()));
        for (const auto& v : group) append(packet, v.index);
    }
    return packet;
}
inline bool sendSingleCompletion(int fd, uint8_t id, uint64_t present, uint32_t index) {
    std::array<uint8_t, 25> bytes{};
    const uint32_t op = Complete;
    const uint32_t count = 1;
    memcpy(bytes.data(), &op, sizeof(op));
    memcpy(bytes.data() + 4, &count, sizeof(count));
    bytes[8] = id;
    memcpy(bytes.data() + 9, &present, sizeof(present));
    memcpy(bytes.data() + 17, &count, sizeof(count));
    memcpy(bytes.data() + 21, &index, sizeof(index));
    ssize_t sent;
    do { sent = send(fd, bytes.data(), bytes.size(), MSG_NOSIGNAL | MSG_DONTWAIT); }
    while (sent < 0 && errno == EINTR);
    return sent == ssize_t(bytes.size());
}
inline bool sendDestroyComplete(int fd, uint8_t id) {
    std::array<uint8_t, 5> bytes{};
    const uint32_t op = DestroyComplete;
    memcpy(bytes.data(), &op, sizeof(op));
    bytes[4] = id;
    ssize_t sent;
    do { sent = send(fd, bytes.data(), bytes.size(), MSG_NOSIGNAL | MSG_DONTWAIT); }
    while (sent < 0 && errno == EINTR);
    return sent == ssize_t(bytes.size());
}
inline bool sendPacket(int fd, const std::vector<uint8_t>& packet) {
    ssize_t sent;
    do { sent = send(fd, packet.data(), packet.size(), MSG_NOSIGNAL | MSG_DONTWAIT); }
    while (sent < 0 && errno == EINTR);
    return sent == ssize_t(packet.size());
}
}
