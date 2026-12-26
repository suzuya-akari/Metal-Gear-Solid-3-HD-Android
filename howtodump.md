# Dumping MGS3 game files from an NVIDIA Shield

This guide copies the OBB data of your own installed copy of *Metal Gear Solid 3* from a Shield to a PC. Root is not needed.

> **Note:** Dump only a copy you own, for personal use. Do not upload the APK, OBB or any extracted game assets to GitHub or anywhere else.

## Requirements

- An NVIDIA Shield with MGS3 installed and its data fully downloaded
- A PC with [Android SDK Platform-Tools](https://developer.android.com/tools/releases/platform-tools) (`adb`)
- A USB data cable, or the PC and Shield on the same network
- Enough free space for the game files

## 1. Enable debugging

1. Open **Settings > About** (Shield TV: **Settings > Device Preferences > About**).
2. Tap **Build number** 7 times to unlock Developer options.
3. In **Developer options**, enable **USB debugging** (Shield TV: **Network debugging**).

## 2. Connect

Over USB:

```sh
adb devices
```

Over the network:

```sh
adb connect SHIELD_IP:5555
adb devices
```

Accept the debugging prompt on the Shield. The device should be listed as `device`, not `unauthorized`.

## 3. Check the OBB folder

The package name is `jp.konami.mgs3hd.shield`. Confirm the files are there:

```sh
adb shell ls /sdcard/Android/obb/jp.konami.mgs3hd.shield/
```

## 4. Pull the OBB files

```sh
adb pull /sdcard/Android/obb/jp.konami.mgs3hd.shield ./mgs3_dump/obb
```

## 5. Verify the dump

List the sizes on the Shield:

```sh
adb shell ls -l /sdcard/Android/obb/jp.konami.mgs3hd.shield
```

They should match the files in `mgs3_dump/obb` exactly. Keep an untouched backup of the whole `mgs3_dump` folder.

## Troubleshooting

| Problem | What to try |
| --- | --- |
| `unauthorized` | Accept the prompt on the Shield, or run `adb kill-server` and reconnect. |
| No device found | Use a data-capable cable, or check the IP address and network debugging. |
| `obb` folder is empty | Check `/sdcard/Android/data/jp.konami.mgs3hd.shield/`. |
| Game is on external or adopted storage | Run `adb shell ls /storage/` and look for `Android/obb` on that drive. |
| `adb` is not recognized | Run it from the Platform-Tools folder. In PowerShell, use `.\adb`. |
