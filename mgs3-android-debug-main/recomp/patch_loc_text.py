#!/usr/bin/env python3
"""Hook subtitle/text engine entry points to translate strings at runtime."""
import glob, re, sys

HOOKS = {
    # Single funnel for all display strings from F_02bf4584 (codec g_lcgb,
    # global LCGB *(0x02ed57cc), F_025a6834/F_02bf44d4, and PACB cutscene
    # L_026fab94 in f_jogo_042.c:3429). Runs AFTER F_02078c48/F_02b9e1e4 CRC32
    # override lookup so Arabic UTF-8 never enters the CRC32 table.
    "F_02bf0c3c": (
        "if (fz) { r0 = r4; }",
        "if (fz) { r0 = r4; } r0 = loc_hook_text_ptr(r0);",
    ),
    # Bypass callers of F_02bf4490 (0x221cd7c, 0x221d08c, 0x221d344, 0x221d51c,
    # 0x240add0, 0x2526fa0, 0x270a6fc) pass raw sec2[idx] straight in r2 to
    # F_022a0e74 (SetText: strlen + strcmp) skipping F_02bf4584/F_02bf0c3c.
    "F_022a0e74": (
        "void F_022a0e74(CPU *restrict c) {",
        "void F_022a0e74(CPU *restrict c) { if (c->r[2]) c->r[2] = loc_hook_text_ptr(c->r[2]);",
    ),
}
done = set()
for path in glob.glob("recomp/saida/f_jogo_*.c"):
    txt = open(path, encoding="utf-8").read()
    changed = False
    for fn, (old, new) in HOOKS.items():
        m = re.search(r"^void %s\(CPU \*restrict c\) \{$.*?^\}$" % fn, txt, re.M | re.S)
        if not m:
            continue
        body = m.group(0)
        if new not in body:
            cnt = body.count(old)
            if cnt != 1:
                sys.exit(f"{path}: {fn}: expected 1 '{old}', found {cnt}")
            body = "extern uint32_t loc_hook_text_ptr(uint32_t);\n" + body.replace(old, new, 1)
            txt = txt[:m.start()] + body + txt[m.end():]
            changed = True
        done.add(fn)
        print(f"OK: {fn} in {path}")
    if changed:
        open(path, "w", encoding="utf-8").write(txt)
if done != set(HOOKS):
    sys.exit(f"missing: {sorted(set(HOOKS) - done)}")
