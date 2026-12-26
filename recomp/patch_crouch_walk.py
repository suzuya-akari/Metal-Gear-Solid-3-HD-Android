#!/usr/bin/env python3
"""Surgical idempotent patch to hook Crouch Walk into recomp/saida."""
import os, sys

def patch_file(path, marker, decl, old, new):
    if not os.path.exists(path):
        print(f"SKIP (missing): {path}")
        return False
    txt = open(path, "r").read()
    if marker in txt:
        print(f"OK (already patched): {path}")
        return True
    if old not in txt:
        print(f"WARN (pattern not found): {path}")
        return False
    txt = decl + "\n" + txt.replace(old, new, 1)
    open(path, "w").write(txt)
    print(f"PATCHED: {path}")
    return True

# 1) Hook F_0237c584 (crouch state update)
f20 = "recomp/saida/f_jogo_020.c"
decl20 = (
    "/* MGS3_CW_PATCH_020 */\n#include <stdint.h>\n"
    "extern int cw_on_crouch_stick(int stick);\n"
    "extern void cw_clear(void);\n"
)
old20 = (
    "    if (!fz) { goto L_0237c848; }\n"
    "    L_0237c6fc:;"
)
new20 = (
    "    if (!fz) { if (cw_on_crouch_stick((int)(int16_t)L16S(r5 + 0x000006d0u))) goto L_0237c6cc; goto L_0237c848; }\n"
    "    else { cw_clear(); }\n"
    "    L_0237c6fc:;"
)
patch_file(f20, "MGS3_CW_PATCH_020", decl20, old20, new20)

# 2) Clear g_cw_active when leaving crouch (prone/stand)
txt20 = open(f20, "r").read() if os.path.exists(f20) else ""
if txt20 and "cw_clear(); /* leave */" not in txt20:
    old_leave = "    L_0237c72c:;"
    if old_leave in txt20:
        txt20 = txt20.replace(old_leave, "    L_0237c72c:;\n    cw_clear(); /* leave */", 1)
        open(f20, "w").write(txt20)
        print("PATCHED leave hook in f_jogo_020.c")

# 3) Hook F_0242d81c (SetAnim): swap 4 -> 0xc7 when crouch-walking & mtar_count >= 200
f24 = "recomp/saida/f_jogo_024.c"
decl24 = (
    "/* MGS3_CW_PATCH_024 */\n#include <stdint.h>\n"
    "extern uint32_t cw_filter_anim(uint32_t slot, uint32_t anim_id, uint32_t mtar_count);\n"
)
old24 = (
    "    { uint32_t _ea = (r1 + 0x0000001cu); uint32_t _v = L32(_ea); r1 = _v; }\n"
    "    { uint32_t _a = r8, _b = ~(r0); uint64_t _s = (uint64_t)_a + _b + 1;"
)
new24 = (
    "    { uint32_t _ea = (r1 + 0x0000001cu); uint32_t _v = L32(_ea); r1 = _v; }\n"
    "    r8 = cw_filter_anim(r7, r8, r0);\n"
    "    { uint32_t _a = r8, _b = ~(r0); uint64_t _s = (uint64_t)_a + _b + 1;"
)
patch_file(f24, "MGS3_CW_PATCH_024", decl24, old24, new24)
