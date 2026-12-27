#include "runtime.h"
#include <math.h>
#include <string.h>

#define NVSI_ZERO(nome) void I_##nome(CPU *c) { RT_PRIMEIRA(#nome); ret32(c, 0); }
NVSI_ZERO(nvsiInitJNI)
NVSI_ZERO(nvsiInitJNINative)
NVSI_ZERO(nvsiInit)
NVSI_ZERO(nvsiInitEx)
NVSI_ZERO(nvsiCheckStatus)
NVSI_ZERO(nvsiForceRecheck)
NVSI_ZERO(nvsiForceRecheckEx)
NVSI_ZERO(nvsiPause)
NVSI_ZERO(nvsiResume)
NVSI_ZERO(nvsiClose)
NVSI_ZERO(nvsiLock)
NVSI_ZERO(nvsiUnlock)
NVSI_ZERO(nvsiGetGlobalData)
NVSI_ZERO(nvsiSetGlobalData)

#define NVSI_SEG_TAM 4096
static uint32_t nvsi_seg;
#define NVSI_MATRIZ 0xC00   /* 64 bytes de rascunho, depois dos 0x214 que o jogo usa */
extern void F_021d1900(CPU *c);

void I_nvsiGetSharedSegment(CPU *c) { RT_PRIMEIRA("nvsiGetSharedSegment");
    Args a = args_de(c);
    uint32_t out = arg32(&a);
    if (!nvsi_seg) {
        nvsi_seg = heap_malloc(NVSI_SEG_TAM);
        memset(G2H(nvsi_seg), 0, NVSI_SEG_TAM);
    }
    if (out) memcpy(G2H(out), &nvsi_seg, 4);
    ret32(c, 0);
}

void I_nvsiRunSnippet(CPU *c) {
    if (!nvsi_seg) { ret32(c, 0); return; }
    float *f = (float *)G2H(nvsi_seg);
    float ex = f[0], ey = f[1], ez = f[2];
    float tx = f[4], ty = f[5], tz = f[6];
    float saved_r3[4] = { f[13], f[14], f[15], f[16] };
    /* lidos antes de sobrescrever: angulos (+0x20, 4 x s16) e roll (+0x30, s16; 65536 = 360 graus) */
    uint8_t angulos[8]; memcpy(angulos, (const uint8_t *)f + 0x20, 8);
    int16_t roll; memcpy(&roll, (const uint8_t *)f + 0x30, 2);

    /* cam_log=1 em mgs3_ajustes.txt: registra as entradas da camera (teste do pulo no codec) */
    {
        extern int aj_int(const char *chave, int padrao);
        static int ligado = -1; static unsigned n, linhas; static float ant[6];
        if (ligado < 0) ligado = aj_int("cam_log", 0);
        if (ligado) {
            float v[6] = { ex, ey, ez, tx, ty, tz }, salto = 0;
            for (int i = 0; i < 6; i++) { float d = fabsf(v[i] - ant[i]); if (d > salto) salto = d; ant[i] = v[i]; }
            uint32_t ang[3]; memcpy(ang, &f[8], sizeof ang);
            n++;
            if ((salto > 50.0f || n % 120 == 0) && linhas < 2000) {
                linhas++;
                rt_log("cam #%u salto=%.1f eye=%.1f,%.1f,%.1f tgt=%.1f,%.1f,%.1f ang=%08x,%08x,%08x r3=%.3f,%.3f,%.3f,%.3f",
                       n, salto, ex, ey, ez, tx, ty, tz, ang[0], ang[1], ang[2],
                       saved_r3[0], saved_r3[1], saved_r3[2], saved_r3[3]);
            }
        }
    }

    float rx = 1.0f, ry = 0.0f, rz = 0.0f;
    float ux = 0.0f, uy = 1.0f, uz = 0.0f;
    float fx = 0.0f, fy = 0.0f, fz = 1.0f;

    /* Base da camera pela funcao do proprio jogo (lib 0x1d1900, o "look at" usado no outro ramo
     * da camera): entrada olho/alvo, saida matriz com direita, cima e frente. Roda numa copia dos
     * registradores e escreve num trecho livre do segmento. O caso de olhar reto para cima/baixo
     * usa a mesma "ultima direita" global do jogo. */
    if (isfinite(ex) && isfinite(ey) && isfinite(ez) &&
        isfinite(tx) && isfinite(ty) && isfinite(tz)) {
        CPU t = *c;
        t.r[0] = nvsi_seg + NVSI_MATRIZ;
        t.r[1] = nvsi_seg;          /* olho, +0x00 */
        t.r[2] = nvsi_seg + 0x10;   /* alvo, +0x10 */
        F_021d1900(&t);
        const float *m = (const float *)G2H(nvsi_seg + NVSI_MATRIZ);
        rx = m[0]; ry = m[1]; rz = m[2];
        ux = m[4]; uy = m[5]; uz = m[6];
        fx = m[8]; fy = m[9]; fz = m[10];
    }

    /* roll: a mesma rotacao que o jogo aplica a sua propria base (0x150368-0x15040c) */
    if (roll) {
        float a = (float)roll * 9.58738019107841e-05f, sn = sinf(a), cs = cosf(a);
        float nrx = cs*rx + sn*ux, nry = cs*ry + sn*uy, nrz = cs*rz + sn*uz;
        ux = cs*ux - sn*rx; uy = cs*uy - sn*ry; uz = cs*uz - sn*rz;
        rx = nrx; ry = nry; rz = nrz;
    }
    /* o jogo le +0x00..+0x07 de volta para os angulos da camera (0x1506b4-0x1506d4) */
    memcpy(f, angulos, 8);

    for (int i = 0; i < 4; i++) {
        f[3 + i] = isfinite(saved_r3[i]) ? saved_r3[i] : (i == 2 ? 1.0f : 0.0f);
    }
    f[7]  = rx; f[8]  = ry; f[9]  = rz; f[10] = 0.0f;
    f[11] = ux; f[12] = uy; f[13] = uz; f[14] = 0.0f;
    f[15] = fx; f[16] = fy; f[17] = fz; f[18] = 0.0f;

    ret32(c, 0);
}
