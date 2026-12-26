/* Keep aiming after firing (MGS3), ported from the idea in MGSHDFix / Zenf's Keep Aiming.
 * Hooked into F_02b58844 by recomp/patch_keep_aim.py.
 * mgs3_ajustes.txt:  keep_aim=0 off | 1 always (default) | 2 only while L1 or R1 is held */
#ifndef _WIN32
#include "runtime.h"
#include <string.h>

int aj_int(const char *chave, int padrao);

static uint32_t rd32(uint32_t a) { uint32_t v; memcpy(&v, g_mem + a, 4); return v; }

int mgs3_keep_aim(uint32_t work, uint32_t pad) {
    static int logs;
    int modo = aj_int("keep_aim", 1);
    if (!modo) return 0;
    uint32_t wp = rd32(work + 0x608);
    if (!wp) return 0;
    unsigned arma = g_mem[wp + 0x14];
    if (arma < 0x05 || arma > 0x0e) return 0;          /* Mk22 .. M37 */
    uint32_t held = rd32(pad + 4);
    int segura = modo == 1 || (held & 0x0c00u) != 0;   /* PS2 bits L1=0x400 R1=0x800 */
    if (logs < 40) {
        logs++;
        rt_log("keep_aim: weapon=%u held=%08x mode=%d keep=%d", arma, held, modo, segura);
    }
    return segura;
}

/* No aiming after re-equipping. Hooked by recomp/patch_aim_reequip.py.
 * mgs3_ajustes.txt:  aim_reequip=1 fix on (default) | 0 original behaviour */
int mgs3_aim_reequip(void) { return aj_int("aim_reequip", 1) != 0; }
#else
int mgs3_aim_reequip(void) { return 1; }
#endif
