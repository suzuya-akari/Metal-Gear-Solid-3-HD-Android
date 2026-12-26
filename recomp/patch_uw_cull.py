#!/usr/bin/env python3
"""Ultrawide: wrap the game's bounding-box visibility test so it uses the wide view.

libMGS3HD.so (SHIELD, versionCode 19): 0x3e1ed8 transforms the 8 corners of a box and
clip-tests them. The wrapper (mgs3_uw_cull, runtime/ajustes.c) does nothing on 16:9. Idempotent.
"""
import glob, sys

OLD = "void F_023e1ed8(CPU *restrict c) {\n"
NEW = ("extern void mgs3_uw_cull(CPU *c, void (*teste)(CPU *));\n"
       "static void F_023e1ed8_orig(CPU *c);\n"
       "void F_023e1ed8(CPU *restrict c) { mgs3_uw_cull(c, F_023e1ed8_orig); }\n"
       "static void F_023e1ed8_orig(CPU *c) {\n")
for path in glob.glob("recomp/saida/f_jogo_*.c"):
    txt = open(path, encoding="utf-8").read()
    if "F_023e1ed8_orig" in txt:
        print(f"OK: F_023e1ed8 already patched in {path}")
        break
    if "\n" + OLD in txt:
        open(path, "w", encoding="utf-8").write(txt.replace("\n" + OLD, "\n" + NEW, 1))
        print(f"OK: F_023e1ed8 in {path}")
        break
else:
    sys.exit("missing: F_023e1ed8")
