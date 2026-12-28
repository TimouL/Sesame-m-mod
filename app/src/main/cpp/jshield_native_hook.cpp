#include <jni.h>
#include <android/log.h>
#include <dlfcn.h>
#include <shadowhook.h>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <unistd.h>
#include <sys/syscall.h>
#include <sys/uio.h>
#include <cstdarg>

#define LOG_TAG "SesameNative"
#define LOGI(...) wlog(__VA_ARGS__)
static void wlog(const char *fmt, ...) {
    FILE *fp = fopen("/data/user/999/com.eg.android.AlipayGphone/files/wbhook.log", "a");
    if (fp == nullptr) return;
    va_list ap; va_start(ap, fmt);
    vfprintf(fp, fmt, ap);
    fputc('\n', fp);
    va_end(ap);
    fclose(fp);
}


static void dump_mem(const char *tag, uint64_t addr) {
    if (addr < 0x10000) return;
    unsigned char buf[48];
    struct iovec li = {buf, sizeof(buf)}, ri = {(void *)(uintptr_t)addr, sizeof(buf)};
    ssize_t n = syscall(SYS_process_vm_readv, getpid(), &li, 1, &ri, 1, 0);
    if (n <= 0) return;
    char hex[128]; int p = 0;
    for (ssize_t i = 0; i < n && p < 120; i++) p += snprintf(hex + p, sizeof(hex) - p, "%02x", buf[i]);
    LOGI("%s@%llx %s", tag, (unsigned long long)addr, hex);
}

static void *g_orig = nullptr;
static void *g_stub = nullptr;
static volatile int g_count = 0;

extern "C" uint64_t jshield_proxy(uint64_t a0, uint64_t a1, uint64_t a2, uint64_t a3,
                                  uint64_t a4, uint64_t a5, uint64_t a6, uint64_t a7) {
    SHADOWHOOK_STACK_SCOPE();
    int n = g_count;
    if (n < 120) {
        g_count = n + 1;
        LOGI("WBHOOK in#%d a0=%llx a1=%llx a2=%llx a3=%llx a4=%llx a5=%llx a6=%llx a7=%llx",
             n, (unsigned long long)a0, (unsigned long long)a1, (unsigned long long)a2,
             (unsigned long long)a3, (unsigned long long)a4, (unsigned long long)a5,
             (unsigned long long)a6, (unsigned long long)a7);
        dump_mem("in_a0", a0); dump_mem("in_a1", a1); dump_mem("in_a2", a2);
        dump_mem("in_a3", a3); dump_mem("in_a4", a4); dump_mem("in_a5", a5);
    }
    uint64_t r = SHADOWHOOK_CALL_PREV(jshield_proxy, a0, a1, a2, a3, a4, a5, a6, a7);
    if (n < 120) {
        LOGI("WBHOOK out#%d ret=%llx", n, (unsigned long long)r);
        dump_mem("out_a0", a0); dump_mem("out_a4", a4);
    }
    return r;
}

extern "C" JNIEXPORT jint JNICALL
Java_io_github_aw1y2z_sesame_hook_JshieldNativeRpc_installInlineDump(
        JNIEnv *env, jclass, jstring libName, jlong offset) {
    if (g_stub != nullptr) {
        LOGI("WBHOOK already installed");
        return 0;
    }
    int rc = shadowhook_init(SHADOWHOOK_MODE_SHARED, false);
    if (rc != 0) {
        LOGI("WBHOOK init failed: %d - %s", rc, shadowhook_to_errmsg(rc));
        return -2;
    }
    const char *name = env->GetStringUTFChars(libName, nullptr);
    // 通过 /proc/self/maps 取目标 SO 基址
    unsigned long base = 0;
    FILE *fp = fopen("/proc/self/maps", "r");
    if (fp != nullptr) {
        char line[512];
        while (fgets(line, sizeof(line), fp) != nullptr) {
            if (strstr(line, name) != nullptr && strstr(line, "r-xp") != nullptr) {
                unsigned long start = 0;
                if (sscanf(line, "%lx-", &start) == 1) {
                    base = start;
                    break;
                }
            }
        }
        fclose(fp);
    }
    if (base == 0) {
        LOGI("WBHOOK base not found: %s", name);
        env->ReleaseStringUTFChars(libName, name);
        return -4;
    }
    void *target = reinterpret_cast<void *>(base + static_cast<unsigned long>(offset));
    g_stub = shadowhook_hook_func_addr(target, reinterpret_cast<void *>(&jshield_proxy), &g_orig);
    LOGI("WBHOOK base=%lx target=%p stub=%p orig=%p errno=%d msg=%s",
         base, target, g_stub, g_orig, shadowhook_get_errno(),
         shadowhook_to_errmsg(shadowhook_get_errno()));
    env->ReleaseStringUTFChars(libName, name);
    return g_stub != nullptr ? 0 : -5;
}
