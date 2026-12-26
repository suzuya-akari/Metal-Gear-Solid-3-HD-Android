# GPU optimizations (Adreno 6xx / weak GPUs)

Options go in `mgs3_ajustes.txt` (/sdcard/Android/data/jp.konami.mgs3hd.shield/files/):

`dxt_etc2` / `dxt_astc` are managed by the launcher: **Settings -> VIDEO -> Texture Transcoding** (Off / ETC2 / ASTC).
ETC2 writes `dxt_etc2=1`; ASTC writes `dxt_astc=1` and `dxt_etc2=1` (DXT3/5 and RGTC still need ETC2). The launcher
rewrites both keys on every launch from that choice. With no saved choice it adopts whatever is already in the file.

    dxt_etc2=1      # GPU without S3TC/RGTC: transcode DXT/BC4/BC5 -> ETC2/EAC instead of RGBA8 on the CPU (default 0)
    dxt_astc=1      # GPU without S3TC but with ASTC LDR: DXT1 / DXT1+alpha -> ASTC 4x4 (near-lossless, 16 B/block). Wins over dxt_etc2 for those formats (default 0)
    mediump=1       # fragment shaders default to mediump (FP16) instead of highp (default 0)
    shader_cache=0  # turn OFF the compiled-program disk cache (default 1 = on)

Settings file: the app used to rewrite `mgs3_ajustes.txt` on every launch with only the keys it knows,
deleting the options above. `AjustesMGS3.gravaNativo` now keeps any unknown `key=value` lines.

## Shader program cache (runtime/gl_cache.c)
Every `glLinkProgram` becomes: key = hash(final GLSL ES sources of the attached shaders + attrib/frag-data
bindings + GL_RENDERER/GL_VERSION). Hit -> `glProgramBinary` (skips the link); miss -> normal link, then the
binary is saved in `files/mgs3_progcache/`. A binary the driver refuses falls back to a normal link.
Programs using transform feedback are not cached. Clear the app data to wipe the cache.
Log: `shader cache: N links (H do cache X ms, M novos Y ms, S sem cache)`.
Unit test with a mocked driver: `recomp/tools/test_shader_cache_mock.c` (gcc -I<GLES headers> -I recomp/runtime ... -lpthread).

## Log lines
`textura: transcodificacao DXT/RGTC -> ETC2/EAC LIGADA`, `textura comprimida (tipo N) transcodificada para ETC2/EAC`,
`shader: precisao padrao do fragment = mediump`, `shader cache: ligado`.

Notes: DXT1-with-alpha and GL_TEXTURE_3D stay on the RGBA8 path. ETC2 is lossy.
Encoder test (PC): `recomp/tools/test_etc2.py` (pip install texture2ddecoder pillow numpy; needs /tmp/libt.so built from s3tc.c).
None of this has been run on a device.

## DXT1 -> ASTC 4x4 (runtime/s3tc.c: s3tc_para_astc)
A BC1 block (two RGB565 colours + 2-bit weights) maps almost 1:1 onto an ASTC 4x4 block (single partition, 8-bit endpoints,
2-bit weights 0/21/43/64 of 64 vs BC1's 0/1/3/2/3/1): no search, only a bit rewrite. DXT3/DXT5 and RGTC stay on ETC2/EAC.
Measured on PC against a reference ASTC decoder (`tools/test_astc.py`):
- 4-colour blocks (what encoders normally emit): 53 dB, max error 2 levels.
- 3-colour blocks (c0 <= c1, no index 3): 69 dB on natural data. The 1/2 colour has no exact weight, so the best of 4 layouts is picked per block.
- DXT1+alpha blocks with transparent texels: alpha is exact. Transparent texels are (0,0,0,0) like BC1; the opaque texels of that block share ONE colour
  (the average), so colour detail inside alpha-edge blocks is lost (38 dB on a worst-case test where half of all blocks are edge blocks).
- RGB DXT1 blocks that use the black index 3 are approximated (rare).
Log lines: `GPU: ASTC LDR sim/nao`, `textura: transcodificacao DXT1 -> ASTC 4x4 LIGADA`, `textura comprimida (tipo N) transcodificada para ASTC 4x4`.
Not run on a device yet. ASTC 3D textures are not used (GL_TEXTURE_3D keeps the RGBA8 path).
