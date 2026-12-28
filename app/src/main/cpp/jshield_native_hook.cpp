#include <jni.h>
#include <android/log.h>
#include <cstdio>
#include <cstring>
#include <cstdarg>
#include <cstdint>
#include <unistd.h>
#include <sys/syscall.h>
#include <sys/uio.h>
#include <shadowhook.h>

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

#define DEF_PROXY(ID, NAME) \
static void *g_orig_##ID = nullptr; \
static volatile int g_cnt_##ID = 0; \
extern "C" uint64_t wb_proxy_##ID(uint64_t a0, uint64_t a1, uint64_t a2, uint64_t a3, \
                                  uint64_t a4, uint64_t a5, uint64_t a6, uint64_t a7) { \
    SHADOWHOOK_STACK_SCOPE(); \
    int n = g_cnt_##ID; \
    if (n < 40) { \
        g_cnt_##ID = n + 1; \
        LOGI("%s#%d a0=%llx a1=%llx a2=%llx a3=%llx a4=%llx a5=%llx", NAME, n, \
             (unsigned long long)a0, (unsigned long long)a1, (unsigned long long)a2, \
             (unsigned long long)a3, (unsigned long long)a4, (unsigned long long)a5); \
        dump_mem(NAME "_a0", a0); dump_mem(NAME "_a1", a1); \
        dump_mem(NAME "_a2", a2); dump_mem(NAME "_a4", a4); \
    } \
    uint64_t r = SHADOWHOOK_CALL_PREV(wb_proxy_##ID, a0, a1, a2, a3, a4, a5, a6, a7); \
    if (n < 40) { \
        LOGI("%s#%d ret=%llx", NAME, n, (unsigned long long)r); \
        dump_mem(NAME "_out_a0", a0); dump_mem(NAME "_out_a4", a4); \
    } \
    return r; \
}

DEF_PROXY(0, "P1292b8")
DEF_PROXY(1, "P1edaac")
DEF_PROXY(2, "P1ee608")
DEF_PROXY(3, "P232240")
DEF_PROXY(4, "Pee274")
DEF_PROXY(5, "Pee570")
DEF_PROXY(6, "Pef30c")
DEF_PROXY(7, "Pf1d60")
DEF_PROXY(8, "Pf31ec")
DEF_PROXY(9, "Pf109c")
DEF_PROXY(10, "Pf178c")
DEF_PROXY(11, "Pf6524")

static const uintptr_t kOffsets[] = {
    0x1292b8, 0x1edaac, 0x1ee608, 0x232240, 0xee274, 0xee570,
    0xef30c, 0xf1d60, 0xf31ec, 0xf109c, 0xf178c, 0xf6524
};
typedef uint64_t (*proxy_t)(uint64_t, uint64_t, uint64_t, uint64_t, uint64_t, uint64_t, uint64_t, uint64_t);
static const proxy_t kProxies[] = {
    wb_proxy_0, wb_proxy_1, wb_proxy_2, wb_proxy_3, wb_proxy_4, wb_proxy_5,
    wb_proxy_6, wb_proxy_7, wb_proxy_8, wb_proxy_9, wb_proxy_10, wb_proxy_11
};
static void **kOrigs[] = {
    &g_orig_0, &g_orig_1, &g_orig_2, &g_orig_3, &g_orig_4, &g_orig_5,
    &g_orig_6, &g_orig_7, &g_orig_8, &g_orig_9, &g_orig_10, &g_orig_11
};

extern "C" JNIEXPORT jint JNICALL
Java_io_github_aw1y2z_sesame_hook_JshieldNativeRpc_installInlineDump(
        JNIEnv *env, jclass, jstring libName, jlong) {
    static bool installed = false;
    if (installed) { LOGI("WBHOOK already installed"); return 0; }
    int rc = shadowhook_init(SHADOWHOOK_MODE_SHARED, false);
    if (rc != 0) { LOGI("WBHOOK init failed %d - %s", rc, shadowhook_to_errmsg(rc)); return -2; }
    const char *name = env->GetStringUTFChars(libName, nullptr);
    unsigned long base = 0;
    FILE *fp = fopen("/proc/self/maps", "r");
    if (fp != nullptr) {
        char line[512];
        while (fgets(line, sizeof(line), fp) != nullptr) {
            if (strstr(line, name) != nullptr && strstr(line, "r-xp") != nullptr) {
                unsigned long s = 0;
                if (sscanf(line, "%lx-", &s) == 1) { base = s; break; }
            }
        }
        fclose(fp);
    }
    if (base == 0) { LOGI("WBHOOK base not found %s", name); env->ReleaseStringUTFChars(libName, name); return -4; }
    int ok = 0;
    for (size_t i = 0; i < sizeof(kOffsets) / sizeof(kOffsets[0]); i++) {
        void *target = reinterpret_cast<void *>(base + kOffsets[i]);
        void *stub = shadowhook_hook_func_addr(target, reinterpret_cast<void *>(kProxies[i]), kOrigs[i]);
        LOGI("WBHOOK[%zu] 0x%lx stub=%p orig=%p errno=%d", i,
             (unsigned long)kOffsets[i], stub, *kOrigs[i], shadowhook_get_errno());
        if (stub != nullptr) ok++;
    }
    installed = true;
    LOGI("WBHOOK base=%lx installed=%d", base, ok);
    env->ReleaseStringUTFChars(libName, name);
    return ok > 0 ? 0 : -5;
}
