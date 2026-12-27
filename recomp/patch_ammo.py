#!/usr/bin/env python3
"""Infinite ammo (cheat_ammo=1 in mgs3_ajustes.txt).

F_02403fd8 is the game's "use one round": def+0x1c rounds in the magazine (when def+0x1e,
the magazine size, is > 0) and def+0x18 total rounds (only when r1 != 0). With the cheat
on, neither is decremented. Idempotent.
"""
import glob, sys

HEAD = "void F_02403fd8(CPU *restrict c) {\n"
LABEL = "    L_02403fd8:;\n"
DEC = "    r3 = r3 - 0x00000001u;\n"
for path in glob.glob("recomp/saida/f_jogo_*.c"):
    txt = open(path, encoding="utf-8").read()
    i = txt.find("\n" + HEAD)
    if i < 0:
        continue
    if "mgs3_inf_ammo" in txt:
        print(f"OK: ammo already patched in {path}")
        break
    fim = txt.find("\nvoid F_", i + 1 + len(HEAD))
    fim = len(txt) if fim < 0 else fim
    f = txt[i:fim]
    if f.count(LABEL) != 1 or f.count(DEC) < 1:
        sys.exit("ammo: unexpected code in F_02403fd8")
    f = f.replace(LABEL, LABEL + "    if (mgs3_inf_ammo()) r1 = 0;   /* MGS3_INF_AMMO: total untouched */\n", 1)
    f = f.replace(DEC, "    r3 = r3 - (mgs3_inf_ammo() ? 0u : 1u);\n", 1)   # first one: magazine
    txt = txt[:i] + "\nextern int mgs3_inf_ammo(void);" + f + txt[fim:]
    open(path, "w", encoding="utf-8").write(txt)
    print(f"OK: ammo in {path}")
    break
else:
    sys.exit("missing: F_02403fd8")
