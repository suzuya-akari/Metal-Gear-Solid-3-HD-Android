#include <stdio.h>
#include <stdint.h>

extern int aj_int(const char *chave, int padrao);

static int g_cw_active = 0;
static int g_cw_logs = 0;

int cw_enabled(void) {
    return aj_int("crouch_walk", 0);
}

void cw_clear(void) {
    g_cw_active = 0;
}

int cw_on_crouch_stick(int stick) {
    if (!cw_enabled()) {
        g_cw_active = 0;
        return 0;
    }
    int was = g_cw_active;
    g_cw_active = (stick != 0) ? 1 : 0;
    if (g_cw_active != was && g_cw_logs < 20) {
        g_cw_logs++;
        fprintf(stderr, "CW: stick=%d active=%d\n", stick, g_cw_active);
    }
    return 1; /* block auto-prone */
}

uint32_t cw_filter_anim(uint32_t slot, uint32_t anim_id, uint32_t mtar_count) {
    if (!cw_enabled() || !g_cw_active) return anim_id;
    if (slot == 0 && anim_id == 4 && mtar_count >= 200) {
        if (g_cw_logs < 30) {
            g_cw_logs++;
            fprintf(stderr, "CW: anim 4 -> 0xc7 (mtar_count=%u)\n", mtar_count);
        }
        return 0x000000c7u;
    }
    return anim_id;
}
