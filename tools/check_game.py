#!/usr/bin/env python3
"""Sanity-check the base.apk before spending ~20 min on a build.

    python tools/check_game.py jogo/base.apk

Exit 0 only if it is the SHIELD build of MGS3 HD that this kit targets.
"""
import struct, sys, zipfile

WANT_PKG, WANT_LIB, WANT_VERSIONCODE = 'jp.konami.mgs3hd.shield', 'lib/armeabi-v7a/libMGS3HD.so', 19
KNOWN = {'jp.konami.mgs2hd.shield': 'Metal Gear Solid 2 HD', 'jp.konami.mgs3hd.shield': 'Metal Gear Solid 3 HD'}


def version_code(d):
    """versionCode from the binary AndroidManifest (attribute id 0x0101021b)."""
    pos, resids = 8, ()
    while pos < len(d):
        t, _, sz = struct.unpack_from('<HHI', d, pos)
        if t == 0x180:
            resids = struct.unpack_from('<%dI' % ((sz - 8) // 4), d, pos + 8)
        if t == 0x102:
            _, _, _, _, a0, _, n = struct.unpack_from('<IiiiHHH', d, pos + 8)
            for i in range(n):
                _, an, _, _, _, _, data = struct.unpack_from('<iiiHBBI', d, pos + 16 + a0 + i * 20)
                if an < len(resids) and resids[an] == 0x0101021b:
                    return data
            return None
        pos += sz


def main(path):
    with zipfile.ZipFile(path) as z:
        names = z.namelist()
        manifest = z.read('AndroidManifest.xml')
    pkg = next((p for p in KNOWN if p.encode('utf-16le') in manifest), None)
    vc = version_code(manifest)
    libs = [n for n in names if n.startswith('lib/') and n.endswith('.so')]
    print(f'package : {pkg or "unknown"}  ({KNOWN.get(pkg, "?")})   versionCode {vc}')
    print('libs    :', ', '.join(n.split('/', 1)[1] for n in libs))
    if pkg != WANT_PKG or WANT_LIB not in names:
        print(f'\nERROR: this kit builds {WANT_PKG} (needs {WANT_LIB}).')
        return 1
    if vc != WANT_VERSIONCODE:
        print(f'\nWARNING: versionCode {vc}, the kit was prepared against {WANT_VERSIONCODE} (v19.19.726.GM).\n'
              f'         OBB names (main.{WANT_VERSIONCODE}.*) and JNI signatures may differ.')
    print('OK: matches the MGS3 HD SHIELD build.')
    return 0


if __name__ == '__main__':
    sys.exit(main(sys.argv[1] if len(sys.argv) > 1 else 'jogo/base.apk'))
