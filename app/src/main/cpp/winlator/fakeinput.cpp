#include <cstring>
#include <string>
#include <vector>
#include <iostream>
#include <unordered_map>
#include <memory>
#include <fstream>
#include <algorithm>
#include <mutex>
#include <atomic>
#include "fakeinput_wait.h"

#include <fcntl.h>
#include <dirent.h>
#include <stdio.h>
#include <sys/resource.h>
#include <sys/types.h>
#include <unistd.h>
#include <dlfcn.h>
#include <poll.h>
#include <stdarg.h>
#include <string.h>
#include <stdbool.h>
#include <signal.h>
#include <sys/ioctl.h>
#include <sys/socket.h>
#include <sys/un.h>
#include <sys/uio.h>
#include <sys/types.h>
#include <sys/stat.h>
#include <sys/inotify.h>
#include <sys/syscall.h>
#include <sys/sysmacros.h>
#include <linux/input.h>

#define EXPORT extern "C" __attribute__((visibility("default")))

static std::mutex controller_mutex;
static std::atomic<size_t> controller_count{0};
static constexpr int CONTROLLER_BITSET_MAX_FD = 4096;
static std::atomic<uint64_t> controller_fd_bits[CONTROLLER_BITSET_MAX_FD / 64];
static std::atomic<size_t> controller_high_count{0};
static std::unordered_map<int, std::shared_ptr<const std::string>> controller_map;
static inline bool controller_maybe_tracked(int fd) {
    if (fd < 0 || !controller_count.load(std::memory_order_acquire)) return false;
    if (fd < CONTROLLER_BITSET_MAX_FD) {
        return (controller_fd_bits[fd >> 6].load(std::memory_order_acquire) & (1ULL << (fd & 63))) != 0;
    }
    return controller_high_count.load(std::memory_order_acquire) != 0;
}
static std::shared_ptr<const std::string> controller_event(int fd) {
    if (!controller_maybe_tracked(fd)) return nullptr;
    std::lock_guard<std::mutex> lock(controller_mutex);
    auto it = controller_map.find(fd);
    return it == controller_map.end() ? nullptr : it->second;
}
static bool controller_tracked(int fd) {
    if (!controller_maybe_tracked(fd)) return false;
    std::lock_guard<std::mutex> lock(controller_mutex);
    return controller_map.find(fd) != controller_map.end();
}
static void controller_add(int fd, const char* name) {
    if (fd < 0) return;
    auto event = std::make_shared<const std::string>(name);
    std::lock_guard<std::mutex> lock(controller_mutex);
    auto [it, inserted] = controller_map.insert_or_assign(fd, std::move(event));
    if (inserted) {
        if (fd < CONTROLLER_BITSET_MAX_FD) {
            controller_fd_bits[fd >> 6].fetch_or(1ULL << (fd & 63), std::memory_order_release);
        } else {
            controller_high_count.fetch_add(1, std::memory_order_release);
        }
    }
    controller_count.store(controller_map.size(), std::memory_order_release);
}
static const char *hook_dir = nullptr;
static bool vibration_enabled = true;

static int (*my_open)(const char *, int, ...) = nullptr;
static int (*my_openat)(int, const char *, int, ...) = nullptr;
static int (*my_stat)(const char *, struct stat *) = nullptr;
static int (*my_fstat)(int fd, struct stat *buf) = nullptr;
static int (*my_scandir)(const char *, struct dirent***, int(*)(const struct dirent *), int(*)(const struct dirent**, const struct dirent**));
static int (*my_inotify_add_watch)(int, const char *, uint32_t);
static int (*my_close)(int);
static ssize_t (*my_write)(int, const void *, size_t) = nullptr;

namespace Logger {
	int log_enabled;

	void init() {
		log_enabled = getenv("FAKE_EVDEV_LOG") && atoi(getenv("FAKE_EVDEV_LOG"));
	}

	void log(const char *message, ...) {
		if (!log_enabled)
			return;

		va_list args;
		va_start(args, message);
		vfprintf(stderr, message, args);
		va_end(args);

		std::cerr.flush();
	}
}

static std::mutex ff_mutex;
static std::unordered_map<int, struct ff_effect> ff_effects;
static int next_ff_id = 0;

void send_vibration(int strong, int weak, uint16_t duration_ms, uint16_t slot) {
  if (!vibration_enabled)
    return;

  int sock = socket(AF_UNIX, SOCK_STREAM, 0);
  if (sock < 0)
    return;

  struct sockaddr_un addr;
  memset(&addr, 0, sizeof(addr));
  addr.sun_family = AF_UNIX;
  const char *name = "winlator_vibration";
  memcpy(addr.sun_path + 1, name, strlen(name));
  socklen_t addrlen = offsetof(struct sockaddr_un, sun_path) + 1 + strlen(name);

  if (connect(sock, (struct sockaddr *)&addr, addrlen) < 0) {
    syscall(SYS_close, sock);
    return;
  }

  uint16_t data[4];
  data[0] = (uint16_t)strong;
  data[1] = (uint16_t)weak;
  data[2] = duration_ms;
  data[3] = slot;
  send(sock, data, sizeof(data), MSG_NOSIGNAL);
  syscall(SYS_close, sock);
}

__attribute__((constructor))
static void library_init() {
	if (!hook_dir)
		hook_dir = getenv("FAKE_EVDEV_DIR") ? getenv("FAKE_EVDEV_DIR") : "/data/data/com.termux/files/home/fake-input";

	vibration_enabled = getenv("FAKE_EVDEV_VIBRATION") && atoi(getenv("FAKE_EVDEV_VIBRATION"));
	Logger::init();
}
  
__attribute__((visibility("hidden"))) 
char *from_real_to_fake_path(const char *pathname) {
	const char *event = strrchr(pathname, '/') + 1;
	char *fake_path;
	if (asprintf(&fake_path, "%s/%s", hook_dir, event) < 0)
		return nullptr;
	return fake_path;
}

__attribute__((visibility("hidden")))
const char *get_event(const char *pathname) {
	const char *event = strrchr(pathname, '/') + 1;
	return event;
}

__attribute__((visibility("hidden")))
int get_event_number(const char *event) {
    int event_number = atoi(event + strlen(event) - 1);
    return event_number;
}

EXPORT int open(const char *pathname, int flags, ...) {
    va_list va;
    mode_t mode;
    int fd;
    bool hasMode;
    bool isFromInput;

    va_start(va, flags);

    hasMode = flags & O_CREAT;
    isFromInput = false;
    
    if (hasMode) {
        mode = va_arg(va, mode_t);
    }
    
    va_end(va);

	if (!my_open)
    	*(void **)&my_open = dlsym(RTLD_NEXT, "open");

	char *allocated = nullptr;
	if (pathname) {
		if (strstr(pathname, "/dev/input/event")) {
		    allocated = from_real_to_fake_path(pathname);
		    if (allocated) {
		        pathname = allocated;
		        isFromInput = true;
		    }
		}
		else if (!strcmp(pathname, "/dev/input")) {
			pathname = hook_dir;
		}
	}
	    
	if (hasMode)
	    fd = my_open(pathname, flags, mode);
	else
	    fd = my_open(pathname, flags);

	if (isFromInput) {
		Logger::log("Adding controller, fd %d event %s\n", fd, get_event(pathname));
		controller_add(fd, get_event(pathname));
        free(allocated);
    }
	    
	return fd;
}

EXPORT int openat(int dirfd, const char *pathname, int flags, ...) {
    va_list va;
    mode_t mode;
    int fd;
    bool hasMode;
    bool isFromInput;
    
    va_start(va, flags);

    isFromInput = false;
    hasMode = flags & O_CREAT;
    
    if (hasMode) {
        mode = va_arg(va, mode_t);
    }
    
    va_end(va);

    if (!my_openat)
    	*(void **)&my_openat = dlsym(RTLD_NEXT, "openat");
    
    char *allocated = nullptr;
    if (pathname) {
        if (strstr(pathname, "/dev/input/event")) {
            allocated = from_real_to_fake_path(pathname);
            if (allocated) {
                pathname = allocated;
                isFromInput = true;
            }
        }
        else if (!strcmp(pathname, "/dev/input")) {                                    
            pathname = hook_dir;             
        }
    }
    
    if (hasMode)
        fd = my_openat(dirfd, pathname, flags, mode);
    else
        fd = my_openat(dirfd, pathname, flags);

    if (isFromInput) {
        Logger::log("Adding controller, fd %d event %s\n", fd, get_event(pathname));
        controller_add(fd, get_event(pathname));
        free(allocated);
    }

    return fd;
}

EXPORT int stat(const char *pathname, struct stat *statbuf) {
	if (!my_stat)
		*(void **)&my_stat = dlsym(RTLD_NEXT, "stat");

    char *allocated = nullptr;
    int event_number = -1;

	if (pathname) {
		if (strstr(pathname, "/dev/input/event")) {
		    allocated = from_real_to_fake_path(pathname);
		    if (allocated) {
		        pathname = allocated;
		        event_number = get_event_number(get_event(pathname));
		    }
		}
		else if (!strcmp(pathname, "/dev/input")) {                                    
		    pathname = hook_dir;             
		}
	}

	int ret = my_stat(pathname, statbuf);
    free(allocated);
    
    if (ret == 0 && statbuf && event_number >= 0) {
		statbuf->st_rdev = makedev(1, event_number);
	}

	return ret;
}

EXPORT int fstat(int fd, struct stat *buf) {
	if (!my_fstat)
    	*(void **)&my_fstat = dlsym(RTLD_NEXT, "fstat");

    int ret = my_fstat(fd, buf);

    if (ret == 0 && buf) {
        auto controller = controller_event(fd);
        if (controller != nullptr) {
            buf->st_rdev = makedev(1, get_event_number(controller->c_str()));
        }
    }

    return ret;
  }

EXPORT int scandir(const char *dirp, struct dirent ***namelist, int(*filter)(const struct dirent *), int(*compar)(const struct dirent **, const struct dirent **)) {
	if (!my_scandir)
		*(void **)&my_scandir = dlsym(RTLD_NEXT, "scandir");
	
	if (dirp) {
	    if (!strcmp(dirp, "/dev/input")) {
	        dirp = hook_dir;
	    }
    }

	return my_scandir(dirp, namelist, filter, compar);
}

EXPORT int inotify_add_watch(int fd, const char *pathname, uint32_t mask) {
	if (!my_inotify_add_watch)
		*(void **)&my_inotify_add_watch = dlsym(RTLD_NEXT, "inotify_add_watch");

    char *allocated = nullptr;
    if (pathname) {
        if (strstr(pathname, "/dev/input/event")) {
            allocated = from_real_to_fake_path(pathname);
            if (allocated) pathname = allocated;
        }
        else if (!strcmp(pathname, "/dev/input")) {
            pathname = hook_dir;
    	}
    }

    int ret = my_inotify_add_watch(fd, pathname, mask);
    free(allocated);
    return ret;
}

EXPORT int ioctl(int fd, int op, ...) {
	va_list va;
	void *argp;
	
	va_start(va, op);
	argp = va_arg(va, void *);
	va_end(va);

	auto controller = controller_event(fd);
	if (controller == nullptr) {
		return syscall(SYS_ioctl, fd, op, argp);
	}

	int type = (op >> 8 & 0xFF);
	int number = (op >> 0 & 0xFF);
	size_t arg_size = _IOC_SIZE(op);
	const char *event = controller->c_str();
	int event_number = get_event_number(event);

	auto copy_out = [&](const void *src, size_t src_size) -> int {
		if (!argp) return -1;
		size_t n = std::min(src_size, arg_size);
		if (n > 0) memcpy(argp, src, n);
		return 0;
	};

    if (type == 0x45 && number == 0x1) {
        Logger::log("Hooking ioctl EVIOCGVERSION for event %s\n", event);
        int version = 65536;
        return copy_out(&version, sizeof(version));
    }
    else if (type == 0x45 && number == 0x2) {
        Logger::log("Hooking ioctl EVIOCGID for event %s\n", event);
        struct input_id id;
        memset(&id, 0, sizeof(id));
        id.bustype = 0x03;
        id.vendor = 0x1234 + event_number;
        id.product = 0x5678 + event_number;
        id.version = 0x0110;
        return copy_out(&id, sizeof(id));
    }
    else if (type == 0x45 && number == 0x6) {
    	Logger::log("Hooking ioctl EVIOCGNAME for event %s\n", event);
    	if (!argp || arg_size == 0) return -1;
    	char name[64];
    	int len = snprintf(name, sizeof(name), "Generic HID Gamepad %d", event_number);
    	if (len < 0) return -1;
    	size_t copy_len = std::min((size_t)len, arg_size - 1);
    	memcpy(argp, name, copy_len);
    	((char *)argp)[copy_len] = '\0';
    	return (int)(copy_len + 1);
    }
    else if (type == 0x45 && number == 0x9) {
        Logger::log("Hooking ioctl EVIOCGPROP for event %s\n", event);
        return 0;
    }
    else if (type == 0x45 && number == 0x18) {
    	Logger::log("Hooking ioctl EVIOCGKEY(len) for event %s\n", event);
    	char bitmask[KEY_MAX / 8 + 1] = {0};
        return copy_out(bitmask, sizeof(bitmask));
    }
    else if (type == 0x45 && number == 0x20) {
    	Logger::log("Hooking ioctl EVIOCGBIT(0, len) for event %s\n", event);
        char bitmask[EV_MAX / 8 + 1] = {0};
        bitmask[EV_SYN / 8] |= (1 << (EV_SYN % 8));
        bitmask[EV_KEY / 8] |= (1 << (EV_KEY % 8));
        bitmask[EV_ABS / 8] |= (1 << (EV_ABS % 8));
        bitmask[EV_FF / 8] |= (1 << (EV_FF % 8));
    	return copy_out(bitmask, sizeof(bitmask));
    }
    else if (type == 0x45 && number == 0x21) {
        Logger::log("Hooking ioctl EVIOCGBIT(EV_KEY, len) for event %s\n", event);
        char bitmask[KEY_MAX / 8 + 1] = {0};
        for (int i = 0x130; i <= 0x13e; i++) {
            if (i == 0x130)
                bitmask[BTN_A / 8] |= (1 << (BTN_A % 8));
            else if (i == 0x131)
                bitmask[BTN_B / 8] |= (1 << (BTN_B % 8));
            else if (i == 0x132)
                continue;
            else if (i == 0x133)
                bitmask[BTN_X / 8] |= (1 << (BTN_X % 8));
            else if (i == 0x134)
                bitmask[BTN_Y / 8] |= (1 << (BTN_Y % 8));
            else if (i == 0x135)
                continue;
            else
                bitmask[i / 8] |= (1 << (i % 8));
        }
        return copy_out(bitmask, sizeof(bitmask));
    }
    else if (type == 0x45 && number == 0x22) {
    	Logger::log("Hooking ioctl EVIOCGBIT(EV_REL, len) for event %s\n", event);
    	char bitmask[REL_MAX / 8 + 1] = {0};
    	return copy_out(bitmask, sizeof(bitmask));
    }
    else if (type == 0x45 && number == 0x23) {
    	Logger::log("Hooking ioctl EVIOCGBIT(EV_ABS, len) for event %s\n", event);
    	char bitmask[ABS_MAX / 8 + 1] = {0};
    	bitmask[ABS_X / 8] |= (1 << (ABS_X % 8));
    	bitmask[ABS_Y / 8] |= (1 << (ABS_Y % 8));
    	bitmask[ABS_RX / 8] |= (1 << (ABS_RX % 8));
    	bitmask[ABS_RY / 8] |= (1 << (ABS_RY % 8));
    	bitmask[ABS_GAS / 8] |= (1 << (ABS_GAS % 8));
    	bitmask[ABS_BRAKE / 8] |= (1 << (ABS_BRAKE % 8));
    	bitmask[ABS_HAT0X / 8] |= (1 << (ABS_HAT0X % 8));
    	bitmask[ABS_HAT0Y / 8] |= (1 << (ABS_HAT0Y % 8));
    	return copy_out(bitmask, sizeof(bitmask));
    }
    else if (type == 0x45 && number == 0x35) {
        Logger::log("Hooking ioctl EVIOCGBIT(EV_FF, len) for event %s\n", event);
        char bitmask[FF_MAX / 8 + 1] = {0};
        bitmask[FF_RUMBLE / 8] |= (1 << (FF_RUMBLE % 8));
        bitmask[FF_PERIODIC / 8] |= (1 << (FF_PERIODIC % 8));
        return copy_out(bitmask, sizeof(bitmask));
    }
    else if (type == 0x45 && number == 0x80) {
        if (!argp) return -1;
        struct ff_effect effect_copy;
        {
            std::lock_guard<std::mutex> lock(ff_mutex);
            struct ff_effect *effect = (struct ff_effect *)argp;
            if (effect->id == -1) {
                effect->id = next_ff_id++;
            }
            ff_effects[effect->id] = *effect;
            effect_copy = *effect;
        }

        uint16_t duration = effect_copy.replay.length;
        if (effect_copy.type == FF_RUMBLE) {
            send_vibration(effect_copy.u.rumble.strong_magnitude, effect_copy.u.rumble.weak_magnitude, duration, (uint16_t)event_number);
        } else if (effect_copy.type == FF_PERIODIC) {
            send_vibration(effect_copy.u.periodic.magnitude, effect_copy.u.periodic.magnitude, duration, (uint16_t)event_number);
        }
        return 0;
    }
    else if (type == 0x45 && number == 0x81) {
        int id = (int)(intptr_t)argp;
        {
            std::lock_guard<std::mutex> lock(ff_mutex);
            ff_effects.erase(id);
        }
        return 0;
    }
    else if (type == 0x45 && number == 0x84) {
        int max_effects = 16;
        return copy_out(&max_effects, sizeof(max_effects));
    }
    else if (type == 0x45 && number >= 0x40 && number <= 0x51) {
    	Logger::log("Hooking ioctl EVIOCGABS(ABS) for event %s\n", event);
    	struct input_absinfo abs_info;
    	memset(&abs_info, 0, sizeof(abs_info));
    	if (number >= 0x40 && number <= 0x44) {
    		abs_info.value = 0;
    		abs_info.minimum = -32768;
    		abs_info.maximum = 32767;
    	}
    	else if (number >= 0x49 && number <= 0x4A) {
    		abs_info.value = 0;
    		abs_info.minimum = 0;
    		abs_info.maximum = 255;
    	}
    	else if (number >= 0x50 && number <= 0x51) {
    		abs_info.value = 0;
    		abs_info.minimum = -1;
    		abs_info.maximum = 1;
    	}
    	return copy_out(&abs_info, sizeof(abs_info));
    }
    else if (type == 0x45 && number == 0x90) {
    	Logger::log("Hooking ioctl EVIOCGRAB for event %s\n", event);
    	/* Always pretend this succeeds */
    	return 0;
    }
    else if (type == 0x6A && number == 0x13) {
    	Logger::log("Hooking ioctl JSIOCGNAME(len) for event %s\n", event);
    	if (!argp || arg_size == 0) return -1;
    	char name[64];
        int len = snprintf(name, sizeof(name), "Generic HID Gamepad %d", event_number);
        if (len < 0) return -1;
        size_t copy_len = std::min((size_t)len, arg_size - 1);
        memcpy(argp, name, copy_len);
        ((char *)argp)[copy_len] = '\0';
    	return (int)(copy_len + 1);
    }
    else {
    	Logger::log("Unhandled evdev ioctl, type %d number %d\n", type, number);
    	return syscall(SYS_ioctl, fd, op, argp);
    }
}

EXPORT int close(int fd) {
    if (!my_close) *(void **)&my_close = dlsym(RTLD_NEXT, "close");
    if (controller_maybe_tracked(fd)) {
        std::lock_guard<std::mutex> lock(controller_mutex);
        if (controller_map.erase(fd) > 0) {
            if (fd < CONTROLLER_BITSET_MAX_FD) {
                controller_fd_bits[fd >> 6].fetch_and(~(1ULL << (fd & 63)), std::memory_order_release);
            } else {
                controller_high_count.fetch_sub(1, std::memory_order_release);
            }
            controller_count.store(controller_map.size(), std::memory_order_release);
        }
    }
    return my_close(fd);
}

EXPORT ssize_t read(int fd, void *buf, size_t count) {
    if (!controller_tracked(fd)) return syscall(SYS_read, fd, buf, count);
    return FakeInputWait::read(fd, buf, count, controller_tracked);
}

EXPORT int poll(struct pollfd* fds, nfds_t count, int timeout) {
    static auto real_poll = reinterpret_cast<int(*)(pollfd*,nfds_t,int)>(dlsym(RTLD_NEXT, "poll"));
    if (!controller_count.load(std::memory_order_relaxed) || !fds) return real_poll(fds, count, timeout);
    if (count > 4096) {
        struct rlimit limit{};
        if (getrlimit(RLIMIT_NOFILE,&limit) == 0 && count > limit.rlim_cur)
            return real_poll(fds,count,timeout);
    }
    bool fake = false;
    for (nfds_t i = 0; i < count; ++i) {
        if (controller_tracked(fds[i].fd)) { fake = true; break; }
    }
    if (!fake) return real_poll(fds, count, timeout);
    timespec wait{timeout / 1000, (timeout % 1000) * 1000000L};
    return FakeInputWait::poll(fds, count, timeout < 0 ? nullptr : &wait, nullptr, controller_tracked);
}

EXPORT int ppoll(struct pollfd* fds, nfds_t count, const timespec* timeout, const sigset_t* mask) {
    static auto real_ppoll = reinterpret_cast<int(*)(pollfd*,nfds_t,const timespec*,const sigset_t*)>(dlsym(RTLD_NEXT, "ppoll"));
    if (!controller_count.load(std::memory_order_relaxed) || !fds) return real_ppoll(fds, count, timeout, mask);
    if (count > 4096) {
        struct rlimit limit{};
        if (getrlimit(RLIMIT_NOFILE,&limit) == 0 && count > limit.rlim_cur)
            return real_ppoll(fds,count,timeout,mask);
    }
    bool fake = false;
    for (nfds_t i = 0; i < count; ++i) {
        if (controller_tracked(fds[i].fd)) { fake = true; break; }
    }
    if (!fake) return real_ppoll(fds, count, timeout, mask);
    return FakeInputWait::poll(fds, count, timeout, mask, controller_tracked);
}

static void check_ff_event(const struct input_event *ev, uint16_t slot) {
  if (ev->type == EV_FF) {
    int id = ev->code;
    int value = ev->value;
    if (value > 0) {
      struct ff_effect effect_copy;
      bool found = false;
      {
        std::lock_guard<std::mutex> lock(ff_mutex);
        auto it = ff_effects.find(id);
        if (it != ff_effects.end()) {
          effect_copy = it->second;
          found = true;
        }
      }
      if (found) {
        uint16_t duration = effect_copy.replay.length;
        if (effect_copy.type == FF_RUMBLE) {
          send_vibration(effect_copy.u.rumble.strong_magnitude,
                         effect_copy.u.rumble.weak_magnitude, duration, slot);
        } else if (effect_copy.type == FF_PERIODIC) {
          send_vibration(effect_copy.u.periodic.magnitude,
                         effect_copy.u.periodic.magnitude, duration, slot);
        }
      }
    } else {
      send_vibration(0, 0, 0, slot);
    }
  }
}

EXPORT ssize_t write(int fd, const void *buf, size_t count) {
  if (!my_write)
    *(void **)&my_write = dlsym(RTLD_NEXT, "write");

  auto controller = controller_event(fd);
  if (controller != nullptr) {
    if (buf && count == sizeof(struct input_event)) {
      const struct input_event *ev = (const struct input_event *)buf;
      uint16_t slot = (uint16_t)get_event_number(controller->c_str());
      check_ff_event(ev, slot);
      // EV_FF events are FF control commands sent by Wine to the fake device.
      // Writing them to the fake evdev file causes Wine to read them back as
      // input events, corrupting controller state and blocking input. Consume
      // them here and return success without writing to the file.
      if (ev->type == EV_FF)
        return (ssize_t)count;
    }
  }
  return my_write(fd, buf, count);
}

EXPORT ssize_t writev(int fd, const struct iovec *iov, int iovcnt) {
  if (iovcnt <= 0 || !iov)
    return syscall(SYS_writev, fd, iov, iovcnt);

  auto controller = controller_event(fd);
  if (controller != nullptr) {
    uint16_t slot = (uint16_t)get_event_number(controller->c_str());
    // Separate FF control events from regular input events.
    // FF events must not be written to the fake evdev file (see write() above).
    std::vector<struct iovec> filtered;
    filtered.reserve((size_t)iovcnt);
    size_t ff_bytes = 0;
    for (int i = 0; i < iovcnt; i++) {
      if (iov[i].iov_base && iov[i].iov_len == sizeof(struct input_event)) {
        const struct input_event *ev = (const struct input_event *)iov[i].iov_base;
        check_ff_event(ev, slot);
        if (ev->type == EV_FF) {
          ff_bytes += iov[i].iov_len;
          continue;
        }
      }
      filtered.push_back(iov[i]);
    }
    if (filtered.empty())
      return (ssize_t)ff_bytes;
    ssize_t written = syscall(SYS_writev, fd, filtered.data(), (int)filtered.size());
    return written < 0 ? written : written + (ssize_t)ff_bytes;
  }
  return syscall(SYS_writev, fd, iov, iovcnt);
}
