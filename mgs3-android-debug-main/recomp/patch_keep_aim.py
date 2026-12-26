#!/usr/bin/env python3
"""Keep aiming after firing: skip the weapon-state reset in F_02b58844.

libMGS3HD.so (SHIELD, versionCode 19): at 0x02b58eb0 the game branches to the path that
clears the aim step/mode when the fire button is released. Idempotent.
"""
import glob, re, sys

OLD = "if (!fz) { goto L_02b58ef4; } /* 02b58eb0"
NEW = ("if (!fz) { if (mgs3_keep_aim(r4, r2)) goto L_02b58aa0; goto L_02b58ef4; } "
       "/* MGS3_KEEP_AIM 02b58eb0")
# also matches output generated without the address comments
PAT = re.compile(r"if \(!fz\) \{ goto L_02b58ef4; \}")

for path in glob.glob("recomp/saida/f_jogo_*.c"):
    txt = open(path, encoding="utf-8").read()
    m = re.search(r"^void F_02b58844\(CPU \*(?:restrict )?c\) \{$.*?^\}$", txt, re.M | re.S)
    if not m:
        continue
    body = m.group(0)
    if "mgs3_keep_aim" in body:
        print(f"OK (already patched): {path}")
        break
    if len(PAT.findall(body)) != 1 or "L_02b58aa0:" not in body:
        sys.exit(f"{path}: F_02b58844 does not look as expected, not patching")
    body = PAT.sub("if (!fz) { if (mgs3_keep_aim(r4, r2)) goto L_02b58aa0; goto L_02b58ef4; }", body)
    body = "extern int mgs3_keep_aim(uint32_t work, uint32_t pad);\n" + body
    open(path, "w", encoding="utf-8").write(txt[:m.start()] + body + txt[m.end():])
    print(f"OK: F_02b58844 in {path}")
    break
else:
    sys.exit("missing: F_02b58844")
