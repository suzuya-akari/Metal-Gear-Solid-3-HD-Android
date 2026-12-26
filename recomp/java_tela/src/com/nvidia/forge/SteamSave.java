package com.nvidia.forge;

import java.util.zip.CRC32;

/** Converts a Master Collection (Steam) MGS3 save into the port's format. Plain Java. */
final class SteamSave {
    static final int MC = 0x4A7C, HD = 0x497C;
    private static final byte[] KEY = "3MetalSolidSnakeEaterGear".getBytes();
    private static final String BASE = "ghijklmn01234567opqrstuvEFGHIJKL89abcdefUVWXYZ";
    private static final String PORT = BASE + "_.wxyzABCDMNOPQRST", STEAM = BASE + "+-wxyzABCDMNOPQRST";

    final String name;
    final byte[] data;
    private SteamSave(String name, byte[] data) { this.name = name; this.data = data; }

    static boolean isIndex(byte[] b) { return decodeName(b) != null; }

    /** null if the index is not a Steam one or does not belong to this data file */
    static SteamSave convert(byte[] mc, byte[] index) {
        byte[] m = decodeName(index);
        if (m == null || mc.length != MC) return null;
        byte[] plain = mc.clone();
        for (int i = plain.length - 1; i > 0; i--) plain[i] -= (byte) (KEY[i % KEY.length] + plain[i - 1]);
        plain[0] -= KEY[0];
        if (crc(plain, MC) != int32(m, 8)) return null;
        int c = crc(plain, HD);
        for (int i = 0; i < 4; i++) m[8 + i] = m[16 + i] = (byte) (c >>> (24 - 8 * i));
        m[20] = 0;
        for (int i = 0; i < 20; i++) m[20] ^= m[i];
        byte[] out = new byte[HD];
        System.arraycopy(plain, 0, out, 0, HD);
        out[0] += KEY[0];
        for (int i = 1; i < HD; i++) out[i] += (byte) (KEY[i % KEY.length] + out[i - 1]);
        StringBuilder s = new StringBuilder("_");
        for (int i = 0; i < 28; i++) {
            int v = 0;
            for (int bit = i * 6; bit < i * 6 + 6; bit++) v = v << 1 | (m[bit / 8] >> (7 - bit % 8) & 1);
            s.append(PORT.charAt((v + 28 * (i / 4) + 7 * (i % 4)) & 63));
        }
        return new SteamSave(s.toString(), out);
    }

    private static byte[] decodeName(byte[] b) {
        if (b.length < 29 || b.length > 31 || b[0] != '_') return null;
        byte[] m = new byte[21];
        for (int i = 0; i < 28; i++) {
            int k = STEAM.indexOf((char) b[i + 1]);
            if (k < 0) return null;
            int v = (k - 28 * (i / 4) - 7 * (i % 4)) & 63;
            for (int j = 0; j < 6; j++) {
                int bit = i * 6 + j;
                m[bit / 8] |= (byte) ((v >> (5 - j) & 1) << (7 - bit % 8));
            }
        }
        return m;
    }

    private static int crc(byte[] d, int n) { CRC32 c = new CRC32(); c.update(d, 0, n); return (int) c.getValue(); }
    private static int int32(byte[] b, int o) {
        return (b[o] & 255) << 24 | (b[o + 1] & 255) << 16 | (b[o + 2] & 255) << 8 | (b[o + 3] & 255);
    }
}
