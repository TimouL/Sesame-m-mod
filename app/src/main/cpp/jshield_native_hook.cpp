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


static unsigned long g_lib_base = 0;
static volatile int g_dumped = 0;
static void dump_region(const char *path, uint64_t addr, size_t len) {
    if (addr < 0x10000) return;
    FILE *fp = fopen(path, "wb");
    if (!fp) return;
    unsigned char buf[4096];
    for (size_t off = 0; off < len; off += sizeof(buf)) {
        size_t n = len - off; if (n > sizeof(buf)) n = sizeof(buf);
        struct iovec li = {buf, n}, ri = {(void *)(uintptr_t)(addr + off), n};
        ssize_t r = syscall(SYS_process_vm_readv, getpid(), &li, 1, &ri, 1, 0);
        if (r <= 0) break;
        fwrite(buf, 1, (size_t)r, fp);
    }
    fclose(fp);
    LOGI("DUMP %s addr=0x%llx len=%zu", path, (unsigned long long)addr, len);
}

static unsigned long g_tab_lo = 0, g_tab_hi = 0;
static unsigned long g_pending_page = 0;
static int g_pending_seen = 0;
static uintptr_t g_pcs[64];
static volatile int g_npc = 0;
static struct sigaction g_old_sa;

static void segv_handler(int sig, siginfo_t *info, void *uc) {
    ucontext_t *ctx = (ucontext_t *)uc;
    uintptr_t pc = (uintptr_t)ctx->uc_mcontext.pc;
    uintptr_t fault = (uintptr_t)(info ? info->si_addr : 0);
    uintptr_t page = fault & ~0xffful;
    if (g_tab_lo && page >= g_tab_lo && page < g_tab_hi) {
        int n = g_npc;
        if (g_pending_page == page && g_pending_seen) {
            g_pending_seen = 0;
            g_pending_page = 0;
            mprotect((void *)page, 0x1000, PROT_READ | PROT_EXEC);
            return;
        }
        int seen = 0;
        for (int i = 0; i < n && i < 64; i++) if (g_pcs[i] == pc) { seen = 1; break; }
        if (!seen && n < 64) { g_pcs[n] = pc; g_npc = n + 1; }
        LOGI("TAB_FAULT#%d page=0x%lx new=%d pc=0x%lx fault=0x%lx lr=0x%lx",
             n, (unsigned long)page, seen ? 0 : 1, (unsigned long)pc,
             (unsigned long)fault, (unsigned long)ctx->uc_mcontext.regs[30]);
        g_pending_page = page;
        g_pending_seen = 1;
        mprotect((void *)page, 0x1000, PROT_READ | PROT_EXEC);
        mprotect((void *)page, 0x1000, PROT_NONE);
        return;
    }
    if (g_old_sa.sa_flags & SA_SIGINFO) {
        if (g_old_sa.sa_sigaction) g_old_sa.sa_sigaction(sig, info, uc);
    } else if (g_old_sa.sa_handler) {
        g_old_sa.sa_handler(sig);
    }
}


static void *g_orig_chain[3] = {};
static volatile int g_cnt_chain0 = 0, g_cnt_chain1 = 0, g_cnt_chain2 = 0;
#define CHAIN_PROXY(ID, NAME) \
extern "C" uint64_t chain_proxy_##ID(uint64_t a0, uint64_t a1, uint64_t a2, uint64_t a3, \
                                     uint64_t a4, uint64_t a5, uint64_t a6, uint64_t a7) { \
    SHADOWHOOK_STACK_SCOPE(); \
    if (!g_dumped && g_lib_base) { \
        g_dumped = 1; \
        uint64_t p_idx = 0, p_t1 = 0, p_t2 = 0; \
        struct iovec li = {&p_idx, 8}, ri = {(void *)(uintptr_t)(g_lib_base + 0x3bb128), 8}; \
        syscall(SYS_process_vm_readv, getpid(), &li, 1, &ri, 1, 0); \
        li.iov_base = &p_t1; ri.iov_base = (void *)(uintptr_t)(g_lib_base + 0x43e100); \
        syscall(SYS_process_vm_readv, getpid(), &li, 1, &ri, 1, 0); \
        li.iov_base = &p_t2; ri.iov_base = (void *)(uintptr_t)(g_lib_base + 0x43e000); \
        syscall(SYS_process_vm_readv, getpid(), &li, 1, &ri, 1, 0); \
        LOGI("PTR p_idx=0x%llx p_t1=0x%llx p_t2=0x%llx", \
             (unsigned long long)p_idx, (unsigned long long)p_t1, (unsigned long long)p_t2); \
        dump_region("/data/user/999/com.eg.android.AlipayGphone/files/wbidx.bin", p_idx, 45056); \
        dump_region("/data/user/999/com.eg.android.AlipayGphone/files/wbtable.bin", g_lib_base + 0x43e128, 45056); \
    } \
    int n = g_cnt_chain##ID; \
    if (n < 40) { \
        g_cnt_chain##ID = n + 1; \
        LOGI("%s#%d a0=%llx a1=%llx a2=%llx a3=%llx a4=%llx a5=%llx", NAME, n, \
             (unsigned long long)a0, (unsigned long long)a1, (unsigned long long)a2, \
             (unsigned long long)a3, (unsigned long long)a4, (unsigned long long)a5); \
        dump_mem(NAME "_a0", a0); dump_mem(NAME "_a1", a1); \
        dump_mem(NAME "_a2", a2); dump_mem(NAME "_x4", a4); \
    } \
    uint64_t r = SHADOWHOOK_CALL_PREV(chain_proxy_##ID, a0, a1, a2, a3, a4, a5, a6, a7); \
    if (n < 40) { \
        LOGI("%s#%d ret=%llx", NAME, n, (unsigned long long)r); \
        dump_mem(NAME "_out_a0", a0); dump_mem(NAME "_out_a1", a1); \
    } \
    return r; \
}
CHAIN_PROXY(0, "C315c00")
CHAIN_PROXY(1, "C315e34")
CHAIN_PROXY(2, "C315d90")


static volatile int g_aes_cnt = 0;
extern "C" uint64_t aes_proxy(uint64_t a0, uint64_t a1, uint64_t a2, uint64_t a3,
                              uint64_t a4, uint64_t a5, uint64_t a6, uint64_t a7) {
    SHADOWHOOK_STACK_SCOPE();
    int n = g_aes_cnt;
    if (n < 120) {
        g_aes_cnt = n + 1;
        LOGI("AES_ENTRY#%d a0=%llx a1=%llx a2=%llx a3=%llx a4=%llx a5=%llx",
             n, (unsigned long long)a0, (unsigned long long)a1, (unsigned long long)a2,
             (unsigned long long)a3, (unsigned long long)a4, (unsigned long long)a5);
        dump_mem("AES_a0", a0); dump_mem("AES_a1", a1); dump_mem("AES_a2", a2);
        uint64_t lr = (uint64_t)SHADOWHOOK_RETURN_ADDRESS();
        LOGI("AES_CALLER lr=0x%llx off=0x%llx", (unsigned long long)lr,
             (unsigned long long)(lr - g_lib_base));
        for (int k = 0; k < 4; k++) {
            uint64_t ptr = 0;
            struct iovec li = {&ptr, 8}, ri = {(void *)(uintptr_t)(a0 + 0x10 + k * 8), 8};
            if (syscall(SYS_process_vm_readv, getpid(), &li, 1, &ri, 1, 0) == 8) {
                char tag[32]; snprintf(tag, sizeof(tag), "AES_s0_%d", k);
                dump_mem(tag, ptr);
            }
        }
    }
    uint64_t r = SHADOWHOOK_CALL_PREV(aes_proxy, a0, a1, a2, a3, a4, a5, a6, a7);
    if (n < 120) {
        LOGI("AES_ENTRY#%d ret=%llx", n, (unsigned long long)r);
        dump_mem("AES_out_a0", a0); dump_mem("AES_out_a1", a1);
    }
    return r;
}


static volatile int g_plain_cnt = 0;
extern "C" uint64_t plain_proxy(uint64_t a0, uint64_t a1, uint64_t a2, uint64_t a3,
                                uint64_t a4, uint64_t a5, uint64_t a6, uint64_t a7) {
    SHADOWHOOK_STACK_SCOPE();
    int n = g_plain_cnt;
    if (n < 5000) {
        g_plain_cnt = n + 1;
        unsigned char buf[16];
        struct iovec li = {buf, 16}, ri = {(void *)(uintptr_t)a1, 16};
        if (syscall(SYS_process_vm_readv, getpid(), &li, 1, &ri, 1, 0) == 16) {
            FILE *fp = fopen("/data/user/999/com.eg.android.AlipayGphone/files/plain_blocks.log", "a");
            if (fp) {
                fprintf(fp, "%04d ", n);
                for (int i = 0; i < 16; i++) fprintf(fp, "%02x", buf[i]);
                fputc('\n', fp);
                fclose(fp);
            }
        }
    }
    return SHADOWHOOK_CALL_PREV(plain_proxy, a0, a1, a2, a3, a4, a5, a6, a7);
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
    g_tab_lo = base + 0x81000;
    g_tab_hi = base + 0x8d000;
    struct sigaction sa{};
    sa.sa_sigaction = segv_handler;
    sa.sa_flags = SA_SIGINFO;
    sigemptyset(&sa.sa_mask);
    sigaction(SIGSEGV, &sa, &g_old_sa);
    int pr = 0;
    for (unsigned long p = g_tab_lo; p < g_tab_hi; p += 0x1000) pr |= mprotect((void *)p, 0x1000, PROT_NONE);
    LOGI("WBHOOK base=%lx tab=[%lx,%lx) mprotect=%d", base, g_tab_lo, g_tab_hi, pr);
    
static const uintptr_t offs[3] = {0x3126c0, 0x30e8c0, 0x30f254};
    typedef uint64_t (*pfn)(uint64_t,uint64_t,uint64_t,uint64_t,uint64_t,uint64_t,uint64_t,uint64_t);
    static const pfn proxies[3] = {chain_proxy_0, chain_proxy_1, chain_proxy_2};
    for (int i = 0; i < 3; i++) {
        void *st = shadowhook_hook_func_addr((void *)(base + offs[i]), (void *)proxies[i], &g_orig_chain[i]);
        LOGI("CHAIN[%d] 0x%lx stub=%p errno=%d", i, (unsigned long)offs[i], st, shadowhook_get_errno());
    }
    {
        void *st = shadowhook_hook_func_addr((void *)(base + 0x329db4),
                                             (void *)aes_proxy, &g_orig_chain[0]);
        LOGI("AES_HOOK 0x329db4 stub=%p errno=%d", st, shadowhook_get_errno());
    }
    g_lib_base = base;
    {
        void *st = shadowhook_hook_func_addr((void *)(base + 0x32a764),
                                             (void *)plain_proxy, nullptr);
        LOGI("PLAIN_HOOK 0x32a764 stub=%p errno=%d", st, shadowhook_get_errno());
    }
    {
        g_plain_cnt = 0;
        FILE *fp = fopen("/data/user/999/com.eg.android.AlipayGphone/files/plain_blocks.log", "w");
        if (fp) fclose(fp);
    }
    installed = true;
    env->ReleaseStringUTFChars(libName, name);
    return pr == 0 ? 0 : -6;
}
