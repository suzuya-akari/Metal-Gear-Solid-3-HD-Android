"""Monta o APK do MGS3 recompilado para ARM64.

Parte do base.apk do SHIELD (Java da Forge, recursos, assets) e:
  - tira lib/armeabi-v7a/* e a assinatura antiga (META-INF);
  - poe lib/arm64-v8a/* de build/android/libs;
  - assets/config: PersistentVBO = N (o mapa persistente de buffer nao cabe
    na sombra de memoria do jogo);
  - zipalign + assinatura com chave propria (assinatura.jks).

    python empacotar.py        ->  build/MGS3-ARM64.apk
"""
import os, re, subprocess, sys, zipfile

AQUI = os.path.dirname(os.path.abspath(__file__))
import caminhos
APK_ORIG = caminhos.APK_ORIGINAL                 # o base.apk do SEU jogo (jogo/base.apk)
if not os.path.exists(APK_ORIG):                 # ou uma copia reconstruida (reconstruir_base.py)
    APK_ORIG = os.path.join(AQUI, 'base_shield.apk')
BT = caminhos.BUILD_TOOLS
JDK = caminhos.JDK_BIN
# sabor (ver construir_android.py): adreno -> MGS3-ARM64.apk, mali -> MGS3-ARM64-Mali.apk
SABOR = os.environ.get('MGS3_SABOR', 'adreno')
DEPURA = os.environ.get('MGS3_DEPURA') == '1'
NOME = SABOR + ('_dep' if DEPURA else '')
LIBS = os.path.join(AQUI, 'build', 'android', 'libs_' + NOME)
CRU = os.path.join(AQUI, 'build', f'MGS3-{NOME}-cru.apk')
ALI = os.path.join(AQUI, 'build', f'MGS3-{NOME}-alinhado.apk')
FINAL = os.path.join(AQUI, 'build', 'MGS3-ARM64' + ('-Mali' if SABOR == 'mali' else '') + ('-depuracao' if DEPURA else '') + '.apk')
CHAVE = os.path.join(AQUI, 'assinatura.jks')


def config_novo(txt):
    txt, n = re.subn(r'"PersistentVBO"\s*=\s*"Y"', '"PersistentVBO" = "N"', txt)
    print(f'  assets/config: PersistentVBO -> N ({n} troca)')
    # diagnostico: canais de log da camada da TransGaming (derivada do Wine).
    # So na depuracao (MGS3_DEPURA=1); MGS3_DEBUGMSG sobrepoe.
    dm = os.environ.get('MGS3_DEBUGMSG', 'err+all,warn+all' if DEPURA else '-all')
    txt, n = re.subn(r'"DebugMsg"\s*=\s*"[^"]*"', f'"DebugMsg" = "{dm}"', txt)
    print(f'  assets/config: DebugMsg -> {dm} ({n} troca)')
    # resolucao de desenho do jogo: chave da Forge [droiddrv] SupportedResolutions
    res = os.environ.get('MGS3_RES')
    if res:
        txt = txt.rstrip() + f'\n\n[droiddrv]\n"SupportedResolutions" = "{res}"\n'
        print(f'  assets/config: [droiddrv] SupportedResolutions = {res}')
    return txt


def patch_classes_dex(dados):
    """Impede MainActivity.onPause() de chamar finish() ou rearmar mExitOnPause."""
    import hashlib, struct, zlib
    b = bytearray(dados)
    base = 0x1f5f44 + 16  # MainActivity.onPause() insns
    alvos = [
        (base + 0x16, bytes.fromhex('6e10447f0300'), bytes(6)),
        (base + 0x58, bytes.fromhex('6e10447f0300'), bytes(6)),
        (base + 0x60, bytes.fromhex('1212'), bytes.fromhex('1202')),
    ]
    if any(bytes(b[off:off+len(ant)]) != ant for off, ant, _ in alvos):
        print('  classes.dex: assinatura de onPause diferente; sem patch')
        return dados
    for off, _, novo in alvos:
        b[off:off+len(novo)] = novo
    b[12:32] = hashlib.sha1(b[32:]).digest()
    b[8:12] = struct.pack('<I', zlib.adler32(b[12:]) & 0xffffffff)
    print('  classes.dex: MainActivity.onPause() patched (sem finish, mExitOnPause=false)')
    return bytes(b)


def main():
    faltam = [f for f in ('libMGS3HD.so', 'libjava_util.so', 'libmgs3img_gnustl.so', 'libmgs3img_jogo.so')
              if not os.path.exists(os.path.join(LIBS, f))]
    if faltam:
        sys.exit(f'faltam em build/android/libs: {faltam} (rode construir_android.py)')
    with zipfile.ZipFile(APK_ORIG) as zi, zipfile.ZipFile(CRU, 'w') as zo:
        for it in zi.infolist():
            n = it.filename
            if n.startswith('lib/') or n.startswith('META-INF/') and n.split('/')[-1].split('.')[-1] in ('RSA', 'SF', 'MF', 'DSA', 'EC'):
                continue
            dados = zi.read(n)
            if n == 'assets/config':
                dados = config_novo(dados.decode('latin-1')).encode('latin-1')
            if n == 'classes.dex':
                dados = patch_classes_dex(dados)
            if n == 'AndroidManifest.xml':
                # O LAUNCHER estava no ForgeDownloaderActivity (downloader Lightspeed,
                # servidor morto da NVIDIA). O nome dele (40 letras) vira o da nossa
                # classe (java_tela/, classes2.dex), subclasse do Splash que poe tudo
                # em tela cheia/imersivo e centraliza o video: icone -> nossa classe
                # (= Splash) -> MainActivity.
                import manifesto
                dados = manifesto.renomeia_string(dados, 'com.nvidia.forge.ForgeDownloaderActivity',
                                                  'com.nvidia.forge.ArranqueTelaCheiaMGS3HD')
                print('  AndroidManifest: LAUNCHER -> ArranqueTelaCheiaMGS3HD')
            # resources.arsc e os demais mantem o metodo original
            zo.writestr(it, dados, compress_type=it.compress_type)
        dex2 = os.path.join(AQUI, 'java_tela', 'classes2.dex')
        if not os.path.exists(dex2):
            sys.exit('falta java_tela/classes2.dex (rode bash java_tela/compilar.sh)')
        zo.write(dex2, 'classes2.dex', compress_type=zipfile.ZIP_DEFLATED)
        print('  + classes2.dex (tela cheia, menu, ajustes, controles na tela)')
        pasta = os.path.join(AQUI, 'java_tela', 'assets')
        for base, _, arqs in os.walk(pasta):
            for a in sorted(arqs):
                f = os.path.join(base, a)
                zo.write(f, 'assets/' + os.path.relpath(f, pasta).replace(os.sep, '/'), compress_type=zipfile.ZIP_STORED)
        print('  + assets/controles/ (imagens dos botoes, as mesmas do MGR)')
        for f in sorted(os.listdir(LIBS)):
            zo.write(os.path.join(LIBS, f), f'lib/arm64-v8a/{f}', compress_type=zipfile.ZIP_DEFLATED)
            print(f'  + lib/arm64-v8a/{f}')
    if not os.path.exists(CHAVE):
        subprocess.run([caminhos.exe(JDK, 'keytool'), '-genkeypair', '-keystore', CHAVE, '-storepass', 'mgs3arm64',
                        '-keypass', 'mgs3arm64', '-alias', 'mgs3', '-keyalg', 'RSA', '-keysize', '2048', '-validity', '10000',
                        '-dname', 'CN=MGS3 ARM64'], check=True)
    subprocess.run([caminhos.exe(BT, 'zipalign'), '-f', '-p', '4', CRU, ALI], check=True)
    subprocess.run([caminhos.exe(BT, 'apksigner'), 'sign', '--ks', CHAVE, '--ks-pass', 'pass:mgs3arm64',
                    '--out', FINAL, ALI], check=True)
    os.remove(CRU); os.remove(ALI)
    print(f'pronto: {FINAL} ({os.path.getsize(FINAL) / 1e6:.0f} MB)')


if __name__ == '__main__':
    main()
