/* libnvsi.so (ARM64) para MGS3 HD: substituto minimo da camada NVSI da NVIDIA.
 * - Java: System.loadLibrary("nvsi") + metodos nativos de com.nvidia.nvsi.NvSecureInterfaceUtil.
 * - Nativo: nvsi* que o jogo importa (pontes I_nvsi* do runtime chamam estas).
 * Tudo devolve 0 (sucesso). nvsiRunSnippet NAO executa nada: so registra cada id de
 * trecho pedido (tag MGS3-NVSI) para ver o que o MGS3 realmente usa. */
#include <stdint.h>
#include <jni.h>

int __android_log_print(int prio, const char *tag, const char *fmt, ...);
#define TAG "MGS3-NVSI"
#define LOG(...) __android_log_print(4, TAG, __VA_ARGS__)

#define EXP __attribute__((visibility("default")))

static uint8_t g_seg[4096] __attribute__((aligned(16)));
static int g_visto[64];

/* ---- funcoes nativas ---- */
#define ZERO(n) EXP int n(void) { return 0; }
ZERO(nvsiInitJNI) ZERO(nvsiInitJNINative) ZERO(nvsiInit) ZERO(nvsiInitEx)
ZERO(nvsiCheckStatus) ZERO(nvsiForceRecheck) ZERO(nvsiForceRecheckEx)
ZERO(nvsiPause) ZERO(nvsiResume) ZERO(nvsiClose)
ZERO(nvsiGetGlobalData) ZERO(nvsiSetGlobalData)
EXP void nvsiLock(void) {}
EXP void nvsiUnlock(void) {}

EXP int nvsiGetSharedSegment(void **out) { if (out) *out = g_seg; return 0; }

EXP int nvsiRunSnippet(int id) {
    if (id >= 0 && id < 64) { if (!g_visto[id]++) LOG("trecho %d pedido (primeira vez; ignorado)", id); }
    else LOG("trecho %d pedido (fora de faixa; ignorado)", id);
    return 0;
}

/* ---- JNI (com.nvidia.nvsi.NvSecureInterfaceUtil) ---- */
#define J(ret, nome, ...) EXP ret Java_com_nvidia_nvsi_NvSecureInterfaceUtil_##nome(JNIEnv *e, jobject o, ##__VA_ARGS__)
J(void, native_1nvsiCancelVerification) { (void)e; (void)o; }
J(void, native_1nvsiContextLoaded)      { (void)e; (void)o; }
J(jint, nvsiCheckStatus)   { (void)e; (void)o; return 0; }
J(jint, nvsiClose)         { (void)e; (void)o; return 0; }
J(jint, nvsiForceRecheck)  { (void)e; (void)o; return 0; }
J(jint, nvsiForceRecheckEx){ (void)e; (void)o; return 0; }
J(jint, nvsiInit)          { (void)e; (void)o; return 0; }
J(jint, nvsiInitEx)        { (void)e; (void)o; return 0; }
J(void, nvsiLock)          { (void)e; (void)o; }
J(void, nvsiUnlock)        { (void)e; (void)o; }
J(jint, nvsiPause)         { (void)e; (void)o; return 0; }
J(jint, nvsiResume)        { (void)e; (void)o; return 0; }
