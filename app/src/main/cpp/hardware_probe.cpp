#include <jni.h>
#include <dlfcn.h>
#include <unistd.h>
#include <sys/statvfs.h>
#define VK_NO_PROTOTYPES
#include <vulkan/vulkan.h>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <cstdint>
#include <string>
#include <vector>
#include <fstream>
#include <sstream>
#include <algorithm>

#if defined(__aarch64__)
#include <sys/auxv.h>
#include <asm/hwcap.h>
#endif

namespace {

std::string jsonEscape(const std::string& input) {
    std::string out;
    out.reserve(input.size() + 8);
    for (unsigned char c : input) {
        switch (c) {
            case '"':  out += "\\\""; break;
            case '\\': out += "\\\\"; break;
            case '\b': out += "\\b"; break;
            case '\f': out += "\\f"; break;
            case '\n': out += "\\n"; break;
            case '\r': out += "\\r"; break;
            case '\t': out += "\\t"; break;
            default:
                if (c < 0x20) {
                    char buf[8];
                    std::snprintf(buf, sizeof(buf), "\\u%04x", c);
                    out += buf;
                } else {
                    out += static_cast<char>(c);
                }
                break;
        }
    }
    return out;
}

struct CpuInfo {
    std::string arch;
    std::string hardwareName;
    int totalCores = 1;
    int performanceCores = 1;
    int efficiencyCores = 0;
    long maxFreqKHz = 0;
    bool hasNeon = false;
    bool hasFp16 = false;
    bool hasDotProd = false;
    bool hasI8mm = false;
    bool hasSve = false;
    bool hasSve2 = false;
    bool hasBf16 = false;
    bool hasAvx2 = false;
};

CpuInfo probeCpu() {
    CpuInfo info;
#if defined(__aarch64__)
    info.arch = "arm64-v8a";
    unsigned long hwcap = getauxval(AT_HWCAP);
    unsigned long hwcap2 = getauxval(AT_HWCAP2);

    info.hasNeon = (hwcap & HWCAP_ASIMD) != 0;
#ifdef HWCAP_ASIMDHP
    info.hasFp16 = (hwcap & HWCAP_ASIMDHP) != 0;
#endif
#ifdef HWCAP_ASIMDDP
    info.hasDotProd = (hwcap & HWCAP_ASIMDDP) != 0;
#endif
#ifdef HWCAP_SVE
    info.hasSve = (hwcap & HWCAP_SVE) != 0;
#endif
#ifdef HWCAP2_I8MM
    info.hasI8mm = (hwcap2 & HWCAP2_I8MM) != 0;
#endif
#ifdef HWCAP2_SVE2
    info.hasSve2 = (hwcap2 & HWCAP2_SVE2) != 0;
#endif
#ifdef HWCAP2_BF16
    info.hasBf16 = (hwcap2 & HWCAP2_BF16) != 0;
#endif
#elif defined(__x86_64__)
    info.arch = "x86_64";
    info.hasAvx2 = __builtin_cpu_supports("avx2") != 0;
#else
    info.arch = "unknown";
#endif

    long sc = sysconf(_SC_NPROCESSORS_CONF);
    info.totalCores = sc > 0 ? static_cast<int>(sc) : 1;

    std::vector<long> coreFreqs;
    coreFreqs.reserve(info.totalCores);
    long globalMax = 0;
    long globalMin = 0;

    for (int i = 0; i < info.totalCores; ++i) {
        std::string path = "/sys/devices/system/cpu/cpu" + std::to_string(i) + "/cpufreq/cpuinfo_max_freq";
        std::ifstream f(path);
        long freq = 0;
        if (f.is_open() && (f >> freq)) {
            coreFreqs.push_back(freq);
            if (freq > globalMax) globalMax = freq;
            if (globalMin == 0 || freq < globalMin) globalMin = freq;
        }
    }

    info.maxFreqKHz = globalMax;
    if (!coreFreqs.empty() && globalMax > globalMin) {
        // Group cores above 75% of max frequency as performance/prime cores
        long threshold = globalMin + ((globalMax - globalMin) * 45) / 100;
        int perf = 0;
        int eff = 0;
        for (long freq : coreFreqs) {
            if (freq >= threshold) perf++;
            else eff++;
        }
        info.performanceCores = std::max(1, perf);
        info.efficiencyCores = eff;
    } else {
        info.performanceCores = std::max(1, info.totalCores / 2);
        info.efficiencyCores = info.totalCores - info.performanceCores;
    }

    std::ifstream cpuinfo("/proc/cpuinfo");
    std::string line;
    while (std::getline(cpuinfo, line)) {
        if (line.rfind("Hardware", 0) == 0 || line.rfind("model name", 0) == 0) {
            auto pos = line.find(':');
            if (pos != std::string::npos) {
                std::string val = line.substr(pos + 1);
                auto first = val.find_first_not_of(" \t");
                if (first != std::string::npos) {
                    info.hardwareName = val.substr(first);
                    break;
                }
            }
        }
    }

    return info;
}

struct MemInfo {
    uint64_t totalBytes = 0;
    uint64_t availableBytes = 0;
    uint64_t swapTotalBytes = 0;
};

MemInfo probeMemory() {
    MemInfo mem;
    std::ifstream f("/proc/meminfo");
    std::string line;
    while (std::getline(f, line)) {
        uint64_t kb = 0;
        if (std::sscanf(line.c_str(), "MemTotal: %llu kB", reinterpret_cast<unsigned long long*>(&kb)) == 1) {
            mem.totalBytes = kb * 1024ULL;
        } else if (std::sscanf(line.c_str(), "MemAvailable: %llu kB", reinterpret_cast<unsigned long long*>(&kb)) == 1) {
            mem.availableBytes = kb * 1024ULL;
        } else if (std::sscanf(line.c_str(), "SwapTotal: %llu kB", reinterpret_cast<unsigned long long*>(&kb)) == 1) {
            mem.swapTotalBytes = kb * 1024ULL;
        }
    }
    return mem;
}

struct VulkanInfo {
    bool supported = false;
    std::string gpuName;
    uint32_t vendorId = 0;
    std::string apiVersion;
    std::string deviceType;
    uint64_t maxHeapBytes = 0;
};

VulkanInfo probeVulkan() {
    VulkanInfo vk;
    void* lib = dlopen("libvulkan.so", RTLD_NOW | RTLD_LOCAL);
    if (!lib) {
        return vk;
    }

    auto pCreateInstance = reinterpret_cast<PFN_vkCreateInstance>(dlsym(lib, "vkCreateInstance"));
    auto pDestroyInstance = reinterpret_cast<PFN_vkDestroyInstance>(dlsym(lib, "vkDestroyInstance"));
    auto pEnumDevices = reinterpret_cast<PFN_vkEnumeratePhysicalDevices>(dlsym(lib, "vkEnumeratePhysicalDevices"));
    auto pGetProps = reinterpret_cast<PFN_vkGetPhysicalDeviceProperties>(dlsym(lib, "vkGetPhysicalDeviceProperties"));
    auto pGetMemProps = reinterpret_cast<PFN_vkGetPhysicalDeviceMemoryProperties>(dlsym(lib, "vkGetPhysicalDeviceMemoryProperties"));

    if (!pCreateInstance || !pDestroyInstance || !pEnumDevices || !pGetProps || !pGetMemProps) {
        dlclose(lib);
        return vk;
    }

    VkApplicationInfo appInfo{};
    appInfo.sType = VK_STRUCTURE_TYPE_APPLICATION_INFO;
    appInfo.pApplicationName = "Magnitude";
    appInfo.applicationVersion = 1;
    appInfo.pEngineName = "Magnitude";
    appInfo.engineVersion = 1;
    appInfo.apiVersion = VK_API_VERSION_1_1;

    VkInstanceCreateInfo createInfo{};
    createInfo.sType = VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO;
    createInfo.pApplicationInfo = &appInfo;

    VkInstance instance = VK_NULL_HANDLE;
    if (pCreateInstance(&createInfo, nullptr, &instance) != VK_SUCCESS || instance == VK_NULL_HANDLE) {
        dlclose(lib);
        return vk;
    }

    uint32_t deviceCount = 0;
    if (pEnumDevices(instance, &deviceCount, nullptr) == VK_SUCCESS && deviceCount > 0) {
        std::vector<VkPhysicalDevice> devices(deviceCount);
        if (pEnumDevices(instance, &deviceCount, devices.data()) == VK_SUCCESS && !devices.empty()) {
            VkPhysicalDeviceProperties props{};
            pGetProps(devices[0], &props);

            VkPhysicalDeviceMemoryProperties memProps{};
            pGetMemProps(devices[0], &memProps);

            vk.supported = true;
            vk.gpuName = std::string(props.deviceName);
            vk.vendorId = props.vendorID;

            uint32_t major = VK_VERSION_MAJOR(props.apiVersion);
            uint32_t minor = VK_VERSION_MINOR(props.apiVersion);
            uint32_t patch = VK_VERSION_PATCH(props.apiVersion);
            vk.apiVersion = std::to_string(major) + "." + std::to_string(minor) + "." + std::to_string(patch);

            switch (props.deviceType) {
                case VK_PHYSICAL_DEVICE_TYPE_INTEGRATED_GPU: vk.deviceType = "INTEGRATED_GPU"; break;
                case VK_PHYSICAL_DEVICE_TYPE_DISCRETE_GPU: vk.deviceType = "DISCRETE_GPU"; break;
                case VK_PHYSICAL_DEVICE_TYPE_VIRTUAL_GPU: vk.deviceType = "VIRTUAL_GPU"; break;
                case VK_PHYSICAL_DEVICE_TYPE_CPU: vk.deviceType = "CPU"; break;
                default: vk.deviceType = "OTHER"; break;
            }

            uint64_t bestHeap = 0;
            for (uint32_t i = 0; i < memProps.memoryHeapCount && i < VK_MAX_MEMORY_HEAPS; ++i) {
                if (memProps.memoryHeaps[i].size > bestHeap) {
                    bestHeap = memProps.memoryHeaps[i].size;
                }
            }
            vk.maxHeapBytes = bestHeap;
        }
    }

    pDestroyInstance(instance, nullptr);
    dlclose(lib);
    return vk;
}

} // namespace

extern "C" JNIEXPORT jstring JNICALL
Java_dev_magnitude_android_nativebridge_NativeHardwareProbe_probeHardwareJson(
        JNIEnv* env,
        jobject /* this */) {
    CpuInfo cpu = probeCpu();
    MemInfo mem = probeMemory();
    VulkanInfo vk = probeVulkan();

    std::ostringstream ss;
    ss << "{"
       << "\"arch\":\"" << jsonEscape(cpu.arch) << "\","
       << "\"hardwareName\":\"" << jsonEscape(cpu.hardwareName) << "\","
       << "\"totalCores\":" << cpu.totalCores << ","
       << "\"performanceCores\":" << cpu.performanceCores << ","
       << "\"efficiencyCores\":" << cpu.efficiencyCores << ","
       << "\"maxFreqKHz\":" << cpu.maxFreqKHz << ","
       << "\"hasNeon\":" << (cpu.hasNeon ? "true" : "false") << ","
       << "\"hasFp16\":" << (cpu.hasFp16 ? "true" : "false") << ","
       << "\"hasDotProd\":" << (cpu.hasDotProd ? "true" : "false") << ","
       << "\"hasI8mm\":" << (cpu.hasI8mm ? "true" : "false") << ","
       << "\"hasSve\":" << (cpu.hasSve ? "true" : "false") << ","
       << "\"hasSve2\":" << (cpu.hasSve2 ? "true" : "false") << ","
       << "\"hasBf16\":" << (cpu.hasBf16 ? "true" : "false") << ","
       << "\"hasAvx2\":" << (cpu.hasAvx2 ? "true" : "false") << ","
       << "\"totalRamBytes\":" << mem.totalBytes << ","
       << "\"availableRamBytes\":" << mem.availableBytes << ","
       << "\"swapTotalBytes\":" << mem.swapTotalBytes << ","
       << "\"vulkanSupported\":" << (vk.supported ? "true" : "false") << ","
       << "\"gpuName\":\"" << jsonEscape(vk.gpuName) << "\","
       << "\"gpuVendorId\":" << vk.vendorId << ","
       << "\"vulkanApiVersion\":\"" << jsonEscape(vk.apiVersion) << "\","
       << "\"gpuDeviceType\":\"" << jsonEscape(vk.deviceType) << "\","
       << "\"gpuMaxHeapBytes\":" << vk.maxHeapBytes
       << "}";

    return env->NewStringUTF(ss.str().c_str());
}
