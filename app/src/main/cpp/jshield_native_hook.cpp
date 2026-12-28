#include <jni.h>
#include <android/log.h>
#include <cstdio>
#include <cstring>
#include <cstdarg>
#include <cstdint>
#include <unistd.h>
#include <signal.h>
#include <ucontext.h>
#include <sys/mman.h>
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

static unsigned long g_tab_page = 0;
static volatile int g_trapped = 0;
static struct sigaction g_old_sa;

static void segv_handler(int sig, siginfo_t *info, void *uc) {
    ucontext_t *ctx = (ucontext_t *)uc;
    uintptr_t pc = (uintptr_t)ctx->uc_mcontext.pc;
    uintptr_t fault = (uintptr_t)(info ? info->si_addr : 0);
    if (g_tab_page && (fault & ~0xffful) == g_tab_page && !g_trapped) {
        g_trapped = 1;
        LOGI("TAB_FAULT pc=0x%lx fault=0x%lx off=0x%lx lr=0x%lx",
             (unsigned long)pc, (unsigned long)fault,
             (unsigned long)(fault - (g_tab_page + 0x1000 /* base unknown */)),
             (unsigned long)ctx->uc_mcontext.regs[30]);
        mprotect((void *)g_tab_page, 0x1000, PROT_READ | PROT_EXEC);
        return;
    }
    if (g_old_sa.sa_flags & SA_SIGINFO) {
        if (g_old_sa.sa_sigaction) g_old_sa.sa_sigaction(sig, info, uc);
    } else if (g_old_sa.sa_handler) {
        g_old_sa.sa_handler(sig);
    }
}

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
    g_tab_page = base + 0x81000;
    struct sigaction sa{};
    sa.sa_sigaction = segv_handler;
    sa.sa_flags = SA_SIGINFO;
    sigemptyset(&sa.sa_mask);
    sigaction(SIGSEGV, &sa, &g_old_sa);
    int pr = mprotect((void *)g_tab_page, 0x1000, PROT_NONE);
    LOGI("WBHOOK base=%lx tab_page=%lx mprotect=%d", base, g_tab_page, pr);
    installed = true;
    env->ReleaseStringUTFChars(libName, name);
    return pr == 0 ? 0 : -6;
}
