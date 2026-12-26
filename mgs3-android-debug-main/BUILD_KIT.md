# MGS3 HD ARM64: GitHub Actions build kit

1. Create a **private** GitHub repo and push this folder (game files are git-ignored).
2. Provide your own `base.apk` (the SHIELD MGS3 HD one you have, versionCode 19) in ONE of these ways:
   - Releases > new release, tag `game-files`, attach `base.apk`; or
   - secret `GAME_APK_URL` = private direct link.
3. Optional secret `KEYSTORE_B64` = `base64 -w0 recomp/assinatura.jks` (alias `mgs3`, passwords `mgs3arm64`).
4. Actions > **Build ARM64 APK** > Run workflow (adreno / mali / both).
5. Artifact `MGS3-ARM64` (kept 3 days). OBBs go on the phone only, in `Android/obb/jp.konami.mgs3hd.shield/`.

The workflow refuses public repos and wipes the game files afterwards.
Read `docs/MGS3_PORT_NOTES.md` first: untested, and the NVSI licensing component is missing.
