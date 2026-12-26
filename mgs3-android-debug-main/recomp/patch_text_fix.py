#!/usr/bin/env python3
"""MGSHDFix text fixes: hook the string override lookup F_02b9e1e4(hash). Idempotent."""
import glob, sys

OLD = "void F_02b9e1e4(CPU *restrict c) {\n"
NEW = OLD + "    if (mgs3_text_fix(c)) return; /* MGS3_TEXT_FIX */\n"

for path in glob.glob("recomp/saida/f_jogo_*.c"):
    txt = open(path, encoding="utf-8").read()
    if "MGS3_TEXT_FIX" in txt:
        print(f"OK (already patched): {path}")
        break
    if OLD not in txt:
        continue
    txt = txt.replace(OLD, "extern int mgs3_text_fix(CPU *c);\n" + NEW, 1)
    open(path, "w", encoding="utf-8").write(txt)
    print(f"OK: F_02b9e1e4 in {path}")
    break
else:
    sys.exit("missing: F_02b9e1e4")
