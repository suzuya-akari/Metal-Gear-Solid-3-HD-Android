# MGS3 HD retarget: what was changed, checked, and not done

Source repo: the MGS2 HD recompilation. Target: `jp.konami.mgs3hd.shield` v19.19.726.GM (versionCode 19).
Nothing here has been compiled or run: the sandbox had no network, no NDK, no capstone/unicorn.

## Changed
- Blanket rename mgs2 -> mgs3 (package, `libMGS3HD.so`, `libmgs3img_*`, Java classes `ArranqueTelaCheiaMGS3HD`, `ControleMGS3`, `AjustesMGS3`, env vars `MGS3_SABOR` etc.) and UI/README titles.
- OBB names `main.15.*` / `patch.6.*`, confirmed from a screenshot of your files (main 1.98 GB, patch 1.99 GB, dated 13/11/2021). These are NOT the APK versionCode (19). The on-device Java extractor accepts any `main.N`/`patch.N` numbers, so a different pairing still works.
- **Heap moved** `HEAP_INI 0x04000000 -> 0x05000000` (`runtime/tabela.h`). MGS3's loaded image is 0x238bcb4 bytes (35 MB, mostly BSS), so it ends at 0x0438bcb4 and would have overlapped the old heap start.
- `nativos.json`: `nativeMainCreate` now takes two Strings in MGS3; 9 natives MGS3 exports that MGS2 lacked were added (`InputSystem.onFocus`, `DeviceInfo.getMapRemoteToDevice0/getRemoteBackButtonMapping/getRemoteCenterButtonMapping`, and 5 `AlteredDataSource` media-player natives). Signatures were read from the MGS3 dex; the same parser reproduced 45 of the 46 existing entries exactly.
- `runtime/jni_auto.c` deleted: it embeds MGS2 function addresses. The workflow regenerates it (`gerar_jni.py`) after the recompile step.
- New bridges in `libc_manual.c`: `mktime`, `wcscpy`, `recv`, `send` (mktime and wcscpy were test-run in isolation on a PC; recv/send only compile-checked by eye).
- `empacotar.py`: removed `shell=True` (apksigner failed on Linux).

## Verified against your files
- 379 imports of libMGS3HD.so: all bridged except the 4 libc ones above and the `nvsi*` family. All 118 libgnustl imports are covered.
- ELF layout matches what `elf32.py` expects (same sections, ARM EABI5, VFPv3/NEON, 50 JNI exports). `preparar.py` and the ELF reader run on the real libs.
- MGS3's manifest still has `ForgeDownloaderActivity`, so the launcher rename trick applies (same string length).

## OBB layout (verified from the central directories of your two OBBs)
- main.15: 40,309 files, patch.6: 15,373 files (55,682 total), about 8.5 GB once extracted (needs about 13 GB free with the OBBs).
- Plain zips, no ZIP64, no encryption, no data descriptors; deflate (55,440 files) or store (242). Real names are in the central directory, 0 empty names.
- No name overlap between main and patch, no case-insensitive duplicates, no unsafe paths. So the extractor's assumptions hold.
- Layout: `assets/...`, `textures/...`, `enginesupport/shaders/` in main; per-language folders (`us/ fr/ gr/ it/ sp/`) in both. Cutscenes are `.mkv` (largest 161 MB), played through the MediaPlayer data-source natives.

## Not verified / open risks
- **NVSI (stub added, untested).** `nvsi/libnvsi.c` (Java/JNI side, no-op) and `recomp/runtime/nvsi_ponte.c` (`I_nvsi*` bridges, no-op; `nvsiRunSnippet` only logs the id) now exist. Real NVSI snippet logic is NOT emulated. Original note:  The game imports 11 `nvsi*` functions from NVIDIA's device-tied licensing layer. The repo author does not publish the replacement (`nvsi/libnvsi.c`), and none is included here. Without one the generated library will most likely not load.
- The recompiler itself (analysis of a 17 MB library, Thumb/ARM mixing) has never been run on MGS3; expect new failures in `recompilar.py`.
- Java shell: stub classes and overridden Splash behavior were written against MGS2's dex; MGS3's `classes.dex` may differ. Not compiled here.
- The 5 `AlteredDataSource` natives (movie playback through a custom data source) are wired through the generic wrapper generator only.
- Adreno/Mali workarounds tuned for MGS2, screenshots in `docs/capturas` are MGS2.
