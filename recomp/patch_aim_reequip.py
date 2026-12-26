#!/usr/bin/env python3
"""No aiming after re-equipping (idea from MGSHDFix's "Aiming After Equip" fix).

libMGS3HD.so (SHIELD, versionCode 19): F_02b58844 keeps the aim state (r6) while no
weapon is equipped (r8 == 0), so it comes back with the next weapon. Clear it there.
Idempotent.
"""
import glob, re, sys

LABEL = "L_02b58a78:;"
HOOK = LABEL + " if (r8 == 0 && mgs3_aim_reequip()) r6 = 0; /* MGS3_AIM_REEQUIP */"

for path in glob.glob("recomp/saida/f_jogo_*.c"):
    txt = open(path, encoding="utf-8").read()
    m = re.search(r"^void F_02b58844\(CPU \*(?:restrict )?c\) \{$.*?^\}$", txt, re.M | re.S)
    if not m:
        continue
    body = m.group(0)
    if "MGS3_AIM_REEQUIP" in body:
        print(f"OK (already patched): {path}")
        break
    if body.count(LABEL) != 1:
        sys.exit(f"{path}: F_02b58844 does not look as expected, not patching")
    body = "extern int mgs3_aim_reequip(void);\n" + body.replace(LABEL, HOOK)
    open(path, "w", encoding="utf-8").write(txt[:m.start()] + body + txt[m.end():])
    print(f"OK: F_02b58844 in {path}")
    break
else:
    sys.exit("missing: F_02b58844")
