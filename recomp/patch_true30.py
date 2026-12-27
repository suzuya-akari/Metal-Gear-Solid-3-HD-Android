#!/usr/bin/env python3
"""True 30 FPS: hook the game's timebase and target-fps functions in recomp/saida.

libMGS3HD.so (SHIELD, versionCode 19):
  0x8024ec  target fps        returns 60
  0x802490  timebase getter   returns 5 (1/300 s per logic step)
  0x8024f4  timebase reset    stores 5 in the timebase global
With ajuste fps=30 and pulo=0 they become 30 / 10 / 10. Idempotent.
"""
import glob, re, sys

HOOKS = {
    "F_02802490": ("r0 = 0x00000005u;", "r0 = mgs3_timebase(0x00000005u);", "mgs3_timebase"),
    "F_028024f4": ("r2 = 0x00000005u;", "r2 = mgs3_timebase(0x00000005u);", "mgs3_timebase"),
    "F_028024ec": ("r0 = 0x0000003cu;", "r0 = mgs3_game_fps(0x0000003cu);", "mgs3_game_fps"),
}
done = set()
for path in glob.glob("recomp/saida/f_jogo_*.c"):
    txt = open(path, encoding="utf-8").read()
    changed = False
    for fn, (old, new, helper) in HOOKS.items():
        m = re.search(r"^void %s\(CPU \*restrict c\) \{$.*?^\}$" % fn, txt, re.M | re.S)
        if not m:
            continue
        body = m.group(0)
        if new not in body:
            if body.count(old) != 1:
                sys.exit(f"{path}: {fn}: expected 1 match of '{old}', got {body.count(old)}")
            body = f"extern uint32_t {helper}(uint32_t);\n" + body.replace(old, new)
            txt = txt[:m.start()] + body + txt[m.end():]
            changed = True
        done.add(fn)
        print(f"OK: {fn} in {path}")
    if changed:
        open(path, "w", encoding="utf-8").write(txt)
if done != set(HOOKS):
    sys.exit(f"missing: {sorted(set(HOOKS) - done)}")

# Tick converters (MGSFPSUnlock AdjustTick*/ConvertFrom60/To60): empty stubs in the SHIELD build.
TICKS = {
    "F_02802498": "mgs3_tk_div", "F_0280249c": "mgs3_tk_mul",
    "F_028024a0": "mgs3_tk_fmul", "F_028024a8": "mgs3_tk_fdiv",
    "F_0280250c": "mgs3_tk_mul", "F_02802510": "mgs3_tk_from60",
}
ticked = set()
for path in glob.glob("recomp/saida/f_jogo_*.c"):
    txt = open(path, encoding="utf-8").read()
    changed = False
    for fn, helper in TICKS.items():
        m = re.search(r"^void %s\(CPU \*restrict c\) \{$.*?^\}$" % fn, txt, re.M | re.S)
        if not m:
            continue
        body = m.group(0)
        line = f"    c->r[0] = {helper}(c->r[0]);\n"
        if line not in body:
            if body.count("    ENTRA;\n") != 1:
                sys.exit(f"{path}: {fn}: unexpected body")
            body = f"extern uint32_t {helper}(uint32_t);\n" + body.replace("    ENTRA;\n", line + "    ENTRA;\n")
            txt = txt[:m.start()] + body + txt[m.end():]
            changed = True
        ticked.add(fn)
        print(f"OK: {fn} in {path}")
    if changed:
        open(path, "w", encoding="utf-8").write(txt)
if ticked != set(TICKS):
    sys.exit(f"missing: {sorted(set(TICKS) - ticked)}")

# Rest of MGSFPSUnlock: throw speed, title screen, sleep effect, camera, real-time clock.
def edit(fn, helper, ret, args, repl):
    """repl: list of (regex, replacement, expected count) inside function fn."""
    head = "void %s(CPU *restrict c) {\n" % fn
    for path in glob.glob("recomp/saida/f_jogo_*.c"):
        txt = open(path, encoding="utf-8").read()
        mark = "/* tk:%s */" % fn
        m = re.search(r"^void %s\(CPU \*restrict c\) \{$.*?^\}$" % fn, txt, re.M | re.S)
        if not m and mark not in txt:
            continue
        if mark not in txt:
            body = m.group(0)
            for old, new, count in repl:
                body, n = re.subn(old, new, body)
                if n != count:
                    sys.exit(f"{path}: {fn}: '{old}' matched {n}, expected {count}")
            decl = f"{mark}\nextern {ret} {helper}({args});\n"
            txt = txt[:m.start()] + decl + body + txt[m.end():]
            open(path, "w", encoding="utf-8").write(txt)
        print(f"OK: {fn} in {path}")
        return
    sys.exit(f"missing: {fn}")

ENTRY = r"    ENTRA;\n"
# thrown item speed
edit("F_020e7480", "mgs3_tk_throw", "void", "CPU *", [(ENTRY, "    mgs3_tk_throw(c);\n    ENTRA;\n", 1)])
# title screen playback speed (float in r2) and sleep effect speed (int in r2)
edit("F_023560b8", "mgs3_tk_scale", "uint32_t", "uint32_t",
     [(ENTRY, "    c->r[2] = mgs3_tk_scale(c->r[2]);\n    ENTRA;\n", 1)])
edit("F_0283a0bc", "mgs3_tk_mul", "uint32_t", "uint32_t",
     [(ENTRY, "    c->r[2] = mgs3_tk_mul(c->r[2]);\n    ENTRA;\n", 1)])
# sleep effect scale (the 0.5 factors)
edit("F_0283a210", "mgs3_tk_scale", "uint32_t", "uint32_t", [
    (r"c->v\.u32\[16\] = 0x3f000000u;", "c->v.u32[16] = mgs3_tk_scale(0x3f000000u);", 1),
    (r"\(double\)\(int32_t\)c->v\.u32\[15\] / 2\.0\)",
     "(double)(int32_t)c->v.u32[15] / 2.0 * (double)mgs3_tk_scale(0x3f800000u ) )", 1)])
# title screen layer position: wrap the function
edit("F_02a297f8", "mgs3_tk_layer", "void", "CPU *, void (*)(CPU *)", [
    (r"^void F_02a297f8\(CPU \*restrict c\) \{\n",
     "static void F_02a297f8_orig(CPU *c);\n"
     "void F_02a297f8(CPU *restrict c) { mgs3_tk_layer(c, F_02a297f8_orig); }\n"
     "static void F_02a297f8_orig(CPU *c) {\n", 1)])
# camera: the +-30 stick targets (four copies of the camera code)
for fn in ("F_022243f8", "F_0230fe70", "F_025d4aa8", "F_0291e0e8"):
    edit(fn, "mgs3_tk_scale", "uint32_t", "uint32_t",
         [(r"= (0x(?:41|c1)f00000u);", r"= mgs3_tk_scale(\1);", 6)])
# "30 / rate * x" helpers
for fn in ("F_02bf0908", "F_02bf0950"):
    edit(fn, "mgs3_tk_rate", "uint32_t", "uint32_t",
         [(r"(F_022e7330\(c\); CARREGA_ABI;\n)", r"\1    r0 = mgs3_tk_rate(r0);\n", 1)])
# real-time clock: vsync counter increment
edit("F_02b04ddc", "mgs3_tk_vsync", "uint32_t", "uint32_t",
     [(r"r4 = r2 \+ r4;", "r4 = r2 + mgs3_tk_vsync(r4);", 1)])

# Ultrawide culling: chained here so existing workflows apply it without a new step.
import runpy
runpy.run_path("recomp/patch_uw_cull.py")

# Keep aiming after firing (same chaining).
runpy.run_path("recomp/patch_keep_aim.py")

# No aiming after re-equipping (same chaining).
runpy.run_path("recomp/patch_aim_reequip.py")

# MGSHDFix text fixes (same chaining).
runpy.run_path("recomp/patch_text_fix.py")

# MGSHDFix cutscene framing (same chaining).
runpy.run_path("recomp/patch_cutscene_frame.py")

runpy.run_path("recomp/patch_fov.py")
runpy.run_path("recomp/patch_nvg.py")
runpy.run_path("recomp/patch_ammo.py")
