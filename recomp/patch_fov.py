#!/usr/bin/env python3
"""FOV slider (fov=70..150 in mgs3_ajustes.txt, 100 = original).

F_02139278 builds the projection; the focal value kept at view+0x338 is passed in r1 to
F_025ca638 (twice). Only that argument is scaled: the stored value stays original, since
other code reads it back and feeds it to F_02139278 again. Idempotent.
"""
import glob, sys

HEAD = "void F_02139278(CPU *restrict c) {\n"
CALL = "F_025ca638(c); CARREGA_ABI;"
for path in glob.glob("recomp/saida/f_jogo_*.c"):
    txt = open(path, encoding="utf-8").read()
    i = txt.find("\n" + HEAD)
    if i < 0:
        continue
    if "mgs3_fov" in txt:
        print(f"OK: FOV already patched in {path}")
        break
    fim = txt.find("\nvoid F_", i + 1 + len(HEAD))
    fim = len(txt) if fim < 0 else fim
    linhas = txt[i:fim].split("\n")
    n = 0
    for k, l in enumerate(linhas):
        if CALL in l:
            linhas[k] = l.replace("lr = ", "r1 = mgs3_fov(r1); lr = ", 1)
            n += "mgs3_fov" in linhas[k]
    if n != 2:
        sys.exit(f"FOV: expected 2 calls, found {n}")
    txt = txt[:i] + "\nextern uint32_t mgs3_fov(uint32_t bits);" + "\n".join(linhas) + txt[fim:]
    open(path, "w", encoding="utf-8").write(txt)
    print(f"OK: FOV in {path}")
    break
else:
    sys.exit("missing: F_02139278")
