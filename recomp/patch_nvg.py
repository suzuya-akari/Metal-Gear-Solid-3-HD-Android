#!/usr/bin/env python3
"""NVG crosshair and NVG/thermal angle indicator position (MGSHDFix, mgs3_hud_fixes.cpp).

The SHIELD lib has two copies of this overlay code. F_022243f8 places the crosshair at
(x+256, y+200); F_0291e0e8 already uses the corrected (2x+480, y+360), the same values
MGSHDFix writes. Both draw the angle number at x=416, which MGSHDFix moves to 377.
hud_fix=0 in mgs3_ajustes.txt turns it off. Idempotent.
"""
import glob, sys

ADD = ("    c->v.f32[14] = c->v.f32[14] + c->v.f32[12];\n"
       "    c->v.f32[15] = c->v.f32[15] + c->v.f32[13];\n")
FIX = ("    if (mgs3_hud_fix()) {   /* MGS3_NVG_CROSS */\n"
       "        c->v.f32[14] = (c->v.f32[14] - 256.0f) * 2.0f + 480.0f;\n"
       "        c->v.f32[15] += 160.0f;\n"
       "    }\n")
ALVOS = {"F_022243f8": ("0222451c", "02224d1c"), "F_0291e0e8": ("0291e20c", "0291ea0c")}

for nome, lrs in ALVOS.items():
    head = f"void {nome}(CPU *restrict c) {{\n"
    for path in glob.glob("recomp/saida/f_jogo_*.c"):
        txt = open(path, encoding="utf-8").read()
        i = txt.find("\n" + head)
        if i < 0:
            continue
        fim = txt.find("\nvoid F_", i + 1 + len(head))
        fim = len(txt) if fim < 0 else fim
        f = txt[i:fim]
        if "mgs3_hud_fix" in f:
            print(f"OK: {nome} already patched in {path}")
            break
        for lr in lrs:
            old = f"lr = 0x{lr}u; SALVA_W; F_02503304(c);"
            if f.count(old) != 1:
                sys.exit(f"NVG: call {lr} not found once")
            f = f.replace(old, "if (mgs3_hud_fix()) r2 = 0x00000179u; " + old)
        if nome == "F_022243f8":
            if f.count(ADD) != 1:
                sys.exit("NVG: crosshair math not found once")
            f = f.replace(ADD, ADD + FIX)
        txt = txt[:i] + "\nextern int mgs3_hud_fix(void);" + f + txt[fim:]
        open(path, "w", encoding="utf-8").write(txt)
        print(f"OK: {nome} in {path}")
        break
    else:
        sys.exit(f"missing: {nome}")
