#!/usr/bin/env python3
"""MGSHDFix cutscene framing: adjust screen offset Y inside the projection builder F_02139278.
Idempotent."""
import glob, sys

OLD = ("lr = 0x0213930cu; SALVA_W; F_023a8388(c); CARREGA_ABI;\n"
       "    c->v.u32[15] = r0;\n")
NEW = OLD + "    c->v.u32[15] = mgs3_cutscene_y(c->v.u32[15]); /* MGS3_CUT_Y */\n"
HEAD = "void F_02139278(CPU *restrict c) {\n"

WATER = "lr = 0x028c6c7cu; SALVA_W; F_02139278(c); CARREGA_ABI;"
WATER_NEW = "mgs3_sem_cut_y++; " + WATER + " mgs3_sem_cut_y--; /* MGS3_CUT_WATER */"


def patch(marker, old, new, decl_before, decl):
    for path in glob.glob("recomp/saida/f_jogo_*.c"):
        txt = open(path, encoding="utf-8").read()
        if marker in txt:
            print(f"OK (already patched): {path}")
            return
        if decl_before not in txt:
            continue
        if txt.count(old) != 1:
            sys.exit(f"missing: {marker} site")
        txt = txt.replace(decl_before, decl + decl_before, 1)
        open(path, "w", encoding="utf-8").write(txt.replace(old, new, 1))
        print(f"OK: {marker} in {path}")
        return
    sys.exit(f"missing: {marker} function")


patch("MGS3_CUT_Y", OLD, NEW, HEAD, "extern uint32_t mgs3_cutscene_y(uint32_t bits);\n")
patch("MGS3_CUT_WATER", WATER, WATER_NEW, "void F_028c6ae4(CPU *restrict c) {\n",
      "extern __thread int mgs3_sem_cut_y;\n")
