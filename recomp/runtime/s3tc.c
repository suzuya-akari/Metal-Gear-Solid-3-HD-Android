/* Descompressao de DXT1/DXT3/DXT5 (BC1-3) e BC4/BC5 (RGTC) para RGBA8 / R8 / RG8.
 *
 * Para GPUs sem GL_EXT_texture_compression_s3tc / _rgtc no GLES (Mali, PowerVR):
 * as texturas do MGS3 sao DXT. Sem isto o glCompressedTexImage2D falha e a camada
 * fica sem textura. Validado contra o decodificador "bcn" do Pillow (s3tc_teste.py).
 *
 * Sem dependencia de GL: compila no PC para o teste. */
#include <stdint.h>
#include <string.h>

static void cor565(uint16_t c, uint8_t *o) {
    uint32_t r = (c >> 11) & 31, g = (c >> 5) & 63, b = c & 31;
    o[0] = (uint8_t)((r << 3) | (r >> 2));
    o[1] = (uint8_t)((g << 2) | (g >> 4));
    o[2] = (uint8_t)((b << 3) | (b >> 2));
}

/* bloco de cor (8 bytes) -> 16 pixels RGBA. dxt1: com o modo de 3 cores + transparente */
static void bloco_cor(const uint8_t *b, uint8_t px[16][4], int dxt1) {
    uint16_t c0 = (uint16_t)(b[0] | b[1] << 8), c1 = (uint16_t)(b[2] | b[3] << 8);
    uint8_t p[4][4];
    cor565(c0, p[0]); cor565(c1, p[1]);
    p[0][3] = p[1][3] = 255;
    if (c0 > c1 || !dxt1) {
        for (int k = 0; k < 3; k++) {
            p[2][k] = (uint8_t)(((2 * p[0][k] + p[1][k]) * 21846) >> 16);
            p[3][k] = (uint8_t)(((p[0][k] + 2 * p[1][k]) * 21846) >> 16);
        }
        p[2][3] = p[3][3] = 255;
    } else {
        for (int k = 0; k < 3; k++) { p[2][k] = (uint8_t)((p[0][k] + p[1][k]) / 2); p[3][k] = 0; }
        p[2][3] = 255; p[3][3] = 0;
    }
    uint32_t idx = (uint32_t)b[4] | (uint32_t)b[5] << 8 | (uint32_t)b[6] << 16 | (uint32_t)b[7] << 24;
    uint32_t p32[4], *px32 = (uint32_t *)px; memcpy(p32, p, 16); for (int i = 0; i < 16; i++) px32[i] = p32[(idx >> (2 * i)) & 3];
}

/* bloco de canal unico BC4/alfa do DXT5 (8 bytes) -> 16 valores */
static void bloco_canal(const uint8_t *b, uint8_t v[16]) {
    uint32_t a0 = b[0], a1 = b[1];
    uint8_t t[8];
    t[0] = (uint8_t)a0; t[1] = (uint8_t)a1;
    if (a0 > a1) {
        for (int k = 1; k <= 6; k++) t[k + 1] = (uint8_t)((((7 - k) * a0 + k * a1) * 37450) >> 18);
    } else {
        for (int k = 1; k <= 4; k++) t[k + 1] = (uint8_t)((((5 - k) * a0 + k * a1) * 52429) >> 18);
        t[6] = 0; t[7] = 255;
    }
    uint64_t idx = 0;
    for (int k = 0; k < 6; k++) idx |= (uint64_t)b[2 + k] << (8 * k);
    for (int i = 0; i < 16; i++) v[i] = t[(idx >> (3 * i)) & 7];
}

/* formato GL -> codigo: 1 DXT1 rgb, 2 DXT1 rgba, 3 DXT3, 4 DXT5, 5 BC4, 6 BC5 (0 = nao e) */
int s3tc_tipo(uint32_t fmt) {
    switch (fmt) {
    case 0x83F0: case 0x8C4C: return 1;      /* COMPRESSED_RGB_S3TC_DXT1 (e sRGB) */
    case 0x83F1: case 0x8C4D: return 2;      /* RGBA_DXT1 */
    case 0x83F2: case 0x8C4E: return 3;      /* DXT3 */
    case 0x83F3: case 0x8C4F: return 4;      /* DXT5 */
    case 0x8DBB: return 5;                   /* RED_RGTC1 (BC4 unorm) */
    case 0x8DBD: return 6;                   /* RG_RGTC2 (BC5 unorm) */
    }
    return 0;
}
int s3tc_srgb(uint32_t fmt) { return fmt >= 0x8C4C && fmt <= 0x8C4F; }
/* bytes por pixel da saida: 4 (RGBA8), 1 (R8) ou 2 (RG8) */
int s3tc_bpp_saida(int tipo) { return tipo == 5 ? 1 : tipo == 6 ? 2 : 4; }
/* tamanho dos dados comprimidos de uma imagem w x h */
uint32_t s3tc_tamanho(int tipo, int w, int h) {
    uint32_t bw = (uint32_t)(w + 3) / 4, bh = (uint32_t)(h + 3) / 4;
    return bw * bh * ((tipo == 1 || tipo == 2 || tipo == 5) ? 8u : 16u);
}

/* descomprime w x h de 'src' para 'dst' (linhas contiguas, s3tc_bpp_saida bytes/pixel).
 * Devolve 0 se 'n' (bytes disponiveis) nao bastar. */
int s3tc_descomprime(int tipo, int w, int h, const uint8_t *src, uint32_t n, uint8_t *dst) {
    if (!tipo || n < s3tc_tamanho(tipo, w, h)) return 0;
    int bpp = s3tc_bpp_saida(tipo);
    uint32_t passo = (tipo == 1 || tipo == 2 || tipo == 5) ? 8 : 16;
    const uint8_t *b = src;
    for (int by = 0; by < h; by += 4)
        for (int bx = 0; bx < w; bx += 4, b += passo) {
            uint8_t px[16][4];
            if (tipo <= 2) {
                bloco_cor(b, px, 1);
            } else if (tipo == 3) {
                bloco_cor(b + 8, px, 0);
                for (int i = 0; i < 16; i++) { uint32_t a = (b[i / 2] >> (4 * (i & 1))) & 15; px[i][3] = (uint8_t)(a * 17); }
            } else if (tipo == 4) {
                uint8_t a[16];
                bloco_cor(b + 8, px, 0);
                bloco_canal(b, a);
                for (int i = 0; i < 16; i++) px[i][3] = a[i];
            } else if (tipo == 5) {
                uint8_t r[16]; bloco_canal(b, r);
                for (int i = 0; i < 16; i++) px[i][0] = r[i];
            } else {
                uint8_t r[16], g[16]; bloco_canal(b, r); bloco_canal(b + 8, g);
                for (int i = 0; i < 16; i++) { px[i][0] = r[i]; px[i][1] = g[i]; }
            }
            if (bpp == 4 && bx + 4 <= w && by + 4 <= h) {
                size_t stride = (size_t)w * 4;
                uint8_t *d = dst + (size_t)by * stride + (size_t)bx * 4;
                memcpy(d, px[0], 16); memcpy(d + stride, px[4], 16);
                memcpy(d + stride * 2, px[8], 16); memcpy(d + stride * 3, px[12], 16);
            } else {
                for (int y = 0; y < 4 && by + y < h; y++)
                    for (int x = 0; x < 4 && bx + x < w; x++)
                        memcpy(dst + ((size_t)(by + y) * (size_t)w + (size_t)(bx + x)) * (size_t)bpp, px[y * 4 + x], (size_t)bpp);
            }
        }
    return 1;
}

/* ======================================================================== *
 * DXT/RGTC -> ETC2/EAC (transcodificacao no processador)                   *
 *                                                                          *
 * Para GPUs sem S3TC/RGTC mas com ETC2/EAC (todo GLES 3.x: Adreno 6xx etc.) *
 * No lugar de RGBA8 (4x a 8x mais memoria e banda), sobe 4 ou 8 bits/pixel: *
 *   DXT1 (RGB)    -> COMPRESSED_RGB8_ETC2          (8 bytes/bloco)        *
 *   DXT3 / DXT5   -> COMPRESSED_RGBA8_ETC2_EAC     (16 bytes/bloco)       *
 *   BC4 (RGTC1)   -> COMPRESSED_R11_EAC            (8 bytes/bloco)        *
 *   BC5 (RGTC2)   -> COMPRESSED_RG11_EAC           (16 bytes/bloco)       *
 * Mesma contagem e ordem de blocos 4x4 da origem, entao o tamanho nao muda.*
 *   DXT1 + alfa   -> COMPRESSED_RGB8_PUNCHTHROUGH_ALPHA1_ETC2 (8 bytes/bloco)*
 * Com perdas: o codificador de cor e ETC1 rapido (2 sub-blocos, 8 tabelas).*
 * ======================================================================== */

static const int etc1_mod[8][4] = {
    {  2,   8,  -2,   -8 }, {  5,  17,  -5,  -17 }, {  9,  29,  -9,  -29 }, { 13,  42, -13,  -42 },
    { 18,  60, -18,  -60 }, { 24,  80, -24,  -80 }, { 33, 106, -33, -106 }, { 47, 183, -47, -183 } };

static const int8_t eac_mod[16][8] = {
    { -3, -6,  -9, -15, 2, 5, 8, 14 }, { -3, -7, -10, -13, 2, 6, 9, 12 },
    { -2, -5,  -8, -13, 1, 4, 7, 12 }, { -2, -4,  -6, -13, 1, 3, 5, 12 },
    { -3, -6,  -8, -12, 2, 5, 7, 11 }, { -3, -7,  -9, -11, 2, 6, 8, 10 },
    { -4, -7,  -8, -11, 3, 6, 7, 10 }, { -3, -5,  -8, -11, 2, 4, 7, 10 },
    { -2, -6,  -8, -10, 1, 5, 7,  9 }, { -2, -5,  -8, -10, 1, 4, 7,  9 },
    { -2, -4,  -8, -10, 1, 3, 7,  9 }, { -2, -5,  -7, -10, 1, 4, 6,  9 },
    { -3, -4,  -7, -10, 2, 3, 6,  9 }, { -1, -2,  -3, -10, 0, 1, 2,  9 },
    { -4, -6,  -8,  -9, 3, 5, 7,  8 }, { -3, -5,  -7,  -9, 2, 4, 6,  8 } };

static inline int c255(int v) { return v < 0 ? 0 : v > 255 ? 255 : v; }

/* um grupo de 8 pixels (ids no formato da DXT: y*4+x) com a cor base 'base' (8 bits):
 * escolhe a tabela e o indice de cada pixel; devolve o erro quadratico */
static uint32_t etc_grupo(const uint8_t px[16][4], const uint8_t ids[8], const int base[3], int *tab, uint8_t idx[16]) {
    uint32_t melhor = 0xFFFFFFFFu;
    for (int t = 0; t < 8; t++) {
        uint32_t err = 0; uint8_t li[8];
        int lim[4][3];
        for (int m = 0; m < 4; m++) for (int c = 0; c < 3; c++) lim[m][c] = c255(base[c] + etc1_mod[t][m]);
        for (int i = 0; i < 8; i++) {
            const uint8_t *p = px[ids[i]]; uint32_t be = 0xFFFFFFFFu; int bm = 0;
            for (int m = 0; m < 4; m++) {
                int dr = lim[m][0] - p[0], dg = lim[m][1] - p[1], db = lim[m][2] - p[2];
                uint32_t e = (uint32_t)(dr * dr + dg * dg + db * db);
                if (e < be) { be = e; bm = m; }
            }
            li[i] = (uint8_t)bm; err += be;
            if (err >= melhor) break;
        }
        if (err < melhor) { melhor = err; *tab = t; for (int i = 0; i < 8; i++) idx[ids[i]] = li[i]; }
    }
    return melhor;
}

/* modo planar do ETC2 (degrades): cor em O (0,0), H (4,0) e V (0,4), RGB 6-7-6.
 * So troca 'out' se o erro for menor que o do ETC1. */
static void etc_planar(const uint8_t px[16][4], uint8_t *out, uint32_t melhor_err) {
    uint32_t q[3][3], err = 0;                     /* q[O,H,V][canal] */
    for (int c = 0; c < 3; c++) {
        int s = 0, sx = 0, sy = 0;                 /* minimos quadrados: plano sobre o bloco 4x4 */
        for (int y = 0; y < 4; y++) for (int x = 0; x < 4; x++) {
            int v = px[y * 4 + x][c];
            s += v; sx += (2 * x - 3) * v; sy += (2 * y - 3) * v;
        }
        float dx = sx / 40.0f, dy = sy / 40.0f, o = s / 16.0f - 1.5f * dx - 1.5f * dy;
        float ponto[3] = { o, o + 4 * dx, o + 4 * dy };
        int bits = c == 1 ? 7 : 6, max = (1 << bits) - 1, e[3];
        for (int k = 0; k < 3; k++) {
            int v = (int)(ponto[k] * max / 255.0f + 0.5f);
            v = v < 0 ? 0 : v > max ? max : v;
            q[k][c] = (uint32_t)v;
            e[k] = (v << (8 - bits)) | (v >> (2 * bits - 8));
        }
        for (int y = 0; y < 4; y++) for (int x = 0; x < 4; x++) {
            int d = c255((x * (e[1] - e[0]) + y * (e[2] - e[0]) + 4 * e[0] + 2) >> 2) - px[y * 4 + x][c];
            err += (uint32_t)(d * d);
        }
    }
    if (err >= melhor_err) return;
    uint32_t ro = q[0][0], go = q[0][1], bo = q[0][2], rh = q[1][0];
    uint64_t b = (uint64_t)ro << 57 | (uint64_t)(go >> 6) << 56 | (uint64_t)(go & 63) << 49 |
                 (uint64_t)(bo >> 5) << 48 | (uint64_t)((bo >> 3) & 3) << 43 | (uint64_t)(bo & 7) << 39 |
                 (uint64_t)(rh >> 1) << 34 | 1ull << 33 | (uint64_t)(rh & 1) << 32 |
                 (uint64_t)q[1][1] << 25 | (uint64_t)q[1][2] << 19 |
                 (uint64_t)q[2][0] << 13 | (uint64_t)q[2][1] << 6 | q[2][2];
    /* bits livres: R e G nao podem estourar no modo diferencial, B tem de estourar */
    static const int livre[6] = { 63, 55, 47, 46, 45, 42 };
    for (int m = 0; m < 64; m++) {
        uint64_t t = b;
        for (int k = 0; k < 6; k++) if ((m >> k) & 1) t |= 1ull << livre[k];
        int ok = 1;
        for (int c = 0; c < 3; c++) {
            int byte = (int)(t >> (56 - 8 * c)) & 255;
            int soma = (byte >> 3) + (((byte & 7) ^ 4) - 4);
            if ((soma < 0 || soma > 31) != (c == 2)) ok = 0;
        }
        if (ok) { for (int i = 0; i < 8; i++) out[i] = (uint8_t)(t >> (56 - 8 * i)); return; }
    }
}

/* 16 pixels RGB(A) -> bloco ETC2 RGB8 (so os modos individual/diferencial do ETC1) */
static void etc_cor(const uint8_t px[16][4], uint8_t *out) {
    /* bloco de cor unica: caminho rapido */
    int igual = 1;
    for (int i = 1; i < 16 && igual; i++) igual = !memcmp(px[i], px[0], 3);
    uint32_t melhor_err = 0xFFFFFFFFu;
    uint8_t melhor[8];
    for (int flip = 0; flip < 2; flip++) {
        uint8_t ids[2][8]; int n[2] = { 0, 0 };
        for (int y = 0; y < 4; y++) for (int x = 0; x < 4; x++) {
            int g = flip ? (y >> 1) : (x >> 1);
            ids[g][n[g]++] = (uint8_t)(y * 4 + x);
        }
        int avg[2][3], q5[2][3], q4[2][3], e5[2][3], e4[2][3];
        for (int g = 0; g < 2; g++) for (int c = 0; c < 3; c++) {
            int s = 0; for (int i = 0; i < 8; i++) s += px[ids[g][i]][c];
            avg[g][c] = (s + 4) / 8;
            q5[g][c] = (avg[g][c] * 31 + 127) / 255; e5[g][c] = (q5[g][c] << 3) | (q5[g][c] >> 2);
            q4[g][c] = (avg[g][c] + 8) / 17;         e4[g][c] = q4[g][c] * 17;
        }
        int diff = 1;
        for (int c = 0; c < 3; c++) { int d = q5[1][c] - q5[0][c]; if (d < -4 || d > 3) diff = 0; }
        int (*be)[3] = diff ? e5 : e4;
        int tab[2]; uint8_t idx[16];
        uint32_t err = etc_grupo(px, ids[0], be[0], &tab[0], idx) + etc_grupo(px, ids[1], be[1], &tab[1], idx);
        if (err < melhor_err) {
            melhor_err = err;
            uint8_t *o = melhor;
            for (int c = 0; c < 3; c++)
                o[c] = diff ? (uint8_t)((q5[0][c] << 3) | ((q5[1][c] - q5[0][c]) & 7)) : (uint8_t)((q4[0][c] << 4) | q4[1][c]);
            o[3] = (uint8_t)((tab[0] << 5) | (tab[1] << 2) | (diff << 1) | flip);
            uint32_t msb = 0, lsb = 0;
            for (int y = 0; y < 4; y++) for (int x = 0; x < 4; x++) {
                int k = x * 4 + y, m = idx[y * 4 + x];
                msb |= (uint32_t)(m >> 1) << k; lsb |= (uint32_t)(m & 1) << k;
            }
            o[4] = (uint8_t)(msb >> 8); o[5] = (uint8_t)msb; o[6] = (uint8_t)(lsb >> 8); o[7] = (uint8_t)lsb;
        }
        if (igual) break;   /* a cor e a mesma nos dois sub-blocos: um flip basta */
    }
    memcpy(out, melhor, 8);
    etc_planar(px, out, melhor_err);
}

/* ---- DXT1 com alfa (tipo 2) -> ETC2 RGB8 + punchthrough alpha1 ------------------
 * Alfa do DXT1 e 0 ou 255. No ETC2 o bit 33 vira "opaco": 1 = bloco opaco, 0 = pode ter
 * pixels transparentes (indice 2 = RGBA 0,0,0,0) e a tabela de modificadores fica
 * {0, +b, 0(transparente), -b}. Este formato SEMPRE usa o modo diferencial (deltas -4..3),
 * entao o codificador aqui nunca emite o modo individual. */
static uint32_t etc_grupo_pt(const uint8_t px[16][4], const uint8_t ids[8], const int base[3], int tem_t, int *tab, uint8_t idx[16]) {
    uint32_t melhor = 0xFFFFFFFFu;
    for (int t = 0; t < 8; t++) {
        uint32_t err = 0; uint8_t li[8];
        int lim[4][3];
        for (int m = 0; m < 4; m++) {
            int mod = etc1_mod[t][m];
            if (tem_t) mod = (m == 1 || m == 3) ? mod : 0;        /* {0, +b, 0, -b} */
            for (int c = 0; c < 3; c++) lim[m][c] = c255(base[c] + mod);
        }
        for (int i = 0; i < 8; i++) {
            const uint8_t *p = px[ids[i]];
            if (tem_t && p[3] < 128) { li[i] = 2; continue; }       /* transparente */
            uint32_t be = 0xFFFFFFFFu; int bm = 0;
            for (int m = 0; m < 4; m++) {
                if (tem_t && m == 2) continue;                       /* indice 2 e so o transparente */
                int dr = lim[m][0] - p[0], dg = lim[m][1] - p[1], db = lim[m][2] - p[2];
                uint32_t e = (uint32_t)(dr * dr + dg * dg + db * db);
                if (e < be) { be = e; bm = m; }
            }
            li[i] = (uint8_t)bm; err += be;
            if (err >= melhor) break;
        }
        if (err < melhor) { melhor = err; *tab = t; for (int i = 0; i < 8; i++) idx[ids[i]] = li[i]; }
    }
    return melhor;
}

static void etc_cor_pt(const uint8_t px[16][4], uint8_t *out) {
    int tem_t = 0;
    for (int i = 0; i < 16; i++) if (px[i][3] < 128) tem_t = 1;
    uint32_t melhor_err = 0xFFFFFFFFu;
    uint8_t melhor[8];
    for (int flip = 0; flip < 2; flip++) {
        uint8_t ids[2][8]; int n[2] = { 0, 0 };
        for (int y = 0; y < 4; y++) for (int x = 0; x < 4; x++) {
            int g = flip ? (y >> 1) : (x >> 1);
            ids[g][n[g]++] = (uint8_t)(y * 4 + x);
        }
        int q5[2][3], e5[2][3];
        for (int g = 0; g < 2; g++) for (int c = 0; c < 3; c++) {
            int s = 0, k = 0;
            for (int i = 0; i < 8; i++) { const uint8_t *p = px[ids[g][i]]; if (!tem_t || p[3] >= 128) { s += p[c]; k++; } }
            int avg = k ? (s + k / 2) / k : 0;
            q5[g][c] = (avg * 31 + 127) / 255;
        }
        for (int c = 0; c < 3; c++) {                 /* delta do grupo 1 em -4..3 (e dentro de 0..31) */
            if (q5[1][c] < q5[0][c] - 4) q5[1][c] = q5[0][c] - 4;
            if (q5[1][c] > q5[0][c] + 3) q5[1][c] = q5[0][c] + 3;
        }
        for (int g = 0; g < 2; g++) for (int c = 0; c < 3; c++) e5[g][c] = (q5[g][c] << 3) | (q5[g][c] >> 2);
        int tab[2]; uint8_t idx[16];
        uint32_t err = etc_grupo_pt(px, ids[0], e5[0], tem_t, &tab[0], idx) + etc_grupo_pt(px, ids[1], e5[1], tem_t, &tab[1], idx);
        if (err < melhor_err) {
            melhor_err = err;
            uint8_t *o = melhor;
            for (int c = 0; c < 3; c++) o[c] = (uint8_t)((q5[0][c] << 3) | ((q5[1][c] - q5[0][c]) & 7));
            o[3] = (uint8_t)((tab[0] << 5) | (tab[1] << 2) | ((tem_t ? 0 : 1) << 1) | flip);
            uint32_t msb = 0, lsb = 0;
            for (int y = 0; y < 4; y++) for (int x = 0; x < 4; x++) {
                int k = x * 4 + y, m = idx[y * 4 + x];
                msb |= (uint32_t)(m >> 1) << k; lsb |= (uint32_t)(m & 1) << k;
            }
            o[4] = (uint8_t)(msb >> 8); o[5] = (uint8_t)msb; o[6] = (uint8_t)(lsb >> 8); o[7] = (uint8_t)lsb;
        }
    }
    memcpy(out, melhor, 8);
}

/* 16 valores de 8 bits -> bloco EAC (8 bytes). Serve para o alfa do ETC2_EAC e para o R11/RG11:
 * o R11 reconstroi (base*8+4 + mod*mult*8)/2047, igual a (base + mod*mult)/255 a menos de ~0,15% */
static void eac_bloco(const uint8_t v[16], uint8_t *out) {
    int mn = 255, mx = 0;
    for (int i = 0; i < 16; i++) { if (v[i] < mn) mn = v[i]; if (v[i] > mx) mx = v[i]; }
    uint64_t bits = 0; int base, mult, tab;
    if (mn == mx) {
        base = mn; mult = 1; tab = 13;          /* tabela 13, indice 4 = modificador 0 */
        for (int k = 0; k < 16; k++) bits |= (uint64_t)4 << (45 - 3 * k);
    } else {
        uint32_t melhor = 0xFFFFFFFFu; base = mn; mult = 1; tab = 0;
        for (int t = 0; t < 16; t++) {
            int lo = 0, hi = 0;
            for (int m = 0; m < 8; m++) { if (eac_mod[t][m] < lo) lo = eac_mod[t][m]; if (eac_mod[t][m] > hi) hi = eac_mod[t][m]; }
            int span = hi - lo, mu = (mx - mn + span - 1) / span; if (mu < 1) mu = 1; if (mu > 15) mu = 15;
            int b = c255((2 * (mn + mx) - 2 * mu * (hi + lo) + 2) / 4);
            int lv[8]; for (int m = 0; m < 8; m++) lv[m] = c255(b + eac_mod[t][m] * mu);
            uint32_t err = 0; uint64_t bt = 0;
            for (int y = 0; y < 4; y++) for (int x = 0; x < 4; x++) {
                int val = v[y * 4 + x], bm = 0, bd = 1 << 30;
                for (int m = 0; m < 8; m++) { int d = lv[m] - val; d = d < 0 ? -d : d; if (d < bd) { bd = d; bm = m; } }
                err += (uint32_t)(bd * bd); bt |= (uint64_t)bm << (45 - 3 * (x * 4 + y));
            }
            if (err < melhor) { melhor = err; base = b; mult = mu; tab = t; bits = bt; }
        }
    }
    out[0] = (uint8_t)base; out[1] = (uint8_t)((mult << 4) | tab);
    for (int i = 0; i < 6; i++) out[2 + i] = (uint8_t)(bits >> (40 - 8 * i));
}

/* GL: formato ETC2/EAC que faz as vezes do formato DXT/RGTC 'fmt' (0 = nao se aplica) */
uint32_t s3tc_etc2_formato(uint32_t fmt) {
    switch (fmt) {
    case 0x83F0: return 0x9274;   /* RGB_DXT1  -> COMPRESSED_RGB8_ETC2 */
    case 0x8C4C: return 0x9275;   /* sRGB_DXT1 -> COMPRESSED_SRGB8_ETC2 */
    case 0x83F1: return 0x9276;   /* RGBA_DXT1 -> COMPRESSED_RGB8_PUNCHTHROUGH_ALPHA1_ETC2 */
    case 0x8C4D: return 0x9277;   /* sRGB_ALPHA_DXT1 -> COMPRESSED_SRGB8_PUNCHTHROUGH_ALPHA1_ETC2 */
    case 0x83F2: case 0x83F3: return 0x9278;   /* DXT3/5 -> COMPRESSED_RGBA8_ETC2_EAC */
    case 0x8C4E: case 0x8C4F: return 0x9279;   /* sRGB DXT3/5 -> COMPRESSED_SRGB8_ALPHA8_ETC2_EAC */
    case 0x8DBB: return 0x9270;   /* RED_RGTC1 -> COMPRESSED_R11_EAC */
    case 0x8DBD: return 0x9272;   /* RG_RGTC2  -> COMPRESSED_RG11_EAC */
    }
    return 0;
}

/* transcodifica w x h de 'src' (DXT/RGTC, 'tipo' de s3tc_tipo: 1 a 6) para blocos ETC2/EAC
 * em 'dst' (mesmo tamanho de s3tc_tamanho). Devolve 0 se 'n' nao bastar ou o tipo nao serve. */
int s3tc_para_etc2(int tipo, int w, int h, const uint8_t *src, uint32_t n, uint8_t *dst) {
    if (tipo < 1 || tipo > 6 || n < s3tc_tamanho(tipo, w, h)) return 0;
    uint32_t passo = (tipo == 1 || tipo == 2 || tipo == 5) ? 8 : 16;
    const uint8_t *b = src; uint8_t *o = dst;
    for (int by = 0; by < h; by += 4)
        for (int bx = 0; bx < w; bx += 4, b += passo, o += passo) {
            uint8_t px[16][4], v[16];
            if (tipo == 1) {
                bloco_cor(b, px, 1); etc_cor(px, o);
            } else if (tipo == 2) {
                bloco_cor(b, px, 1); etc_cor_pt(px, o);
            } else if (tipo == 3) {
                bloco_cor(b + 8, px, 0);
                for (int i = 0; i < 16; i++) v[i] = (uint8_t)(((b[i / 2] >> (4 * (i & 1))) & 15) * 17);
                eac_bloco(v, o); etc_cor(px, o + 8);
            } else if (tipo == 4) {
                bloco_cor(b + 8, px, 0); bloco_canal(b, v);
                eac_bloco(v, o); etc_cor(px, o + 8);
            } else if (tipo == 5) {
                bloco_canal(b, v); eac_bloco(v, o);
            } else {
                bloco_canal(b, v); eac_bloco(v, o);
                bloco_canal(b + 8, v); eac_bloco(v, o + 8);
            }
        }
    return 1;
}

/* ======================================================================== *
 * DXT1 / DXT1+alfa -> ASTC 4x4 LDR (quase sem perda)                       *
 *                                                                          *
 * Um bloco BC1 e dois pontos de cor + 16 pesos de 2 bits; o ASTC 4x4 com um *
 * so grupo, pontos 8 bits (CEM 8 = RGB direto, CEM 12 = RGBA direto) e     *
 * pesos de 2 bits (0, 21, 43, 64 de 64) guarda isso quase igual: BC1 usa   *
 * 0, 1/3, 2/3, 1. Sem busca, so reescrita de bits. Erro maximo ~1,3 nivel. *
 *   bloco opaco (c0 > c1)        -> copia direta (pesos 0,3,1,2)            *
 *   modo 3 cores sem indice 3    -> pontos extrapolados para o meio cair no *
 *                                   peso 21/43 (erro <= ~3 niveis)          *
 *   indice 3 (transparente)      -> RGBA: transparente = (0,0,0,0) no peso 0, *
 *                                   opacos = cor media no peso 64 (so nas   *
 *                                   bordas do alfa; perde o degrade interno) *
 * Saida: 16 bytes por bloco 4x4 (o dobro do DXT1). Modo de bloco 0x42 achado *
 * por busca contra um decodificador de referencia.                          *
 * ======================================================================== */
static void astc_poe(uint8_t *b, int pos, uint32_t v, int n) {
    for (int i = 0; i < n; i++) if ((v >> i) & 1) b[(pos + i) >> 3] |= (uint8_t)(1 << ((pos + i) & 7));
}
/* monta o bloco: cem 8 (6 valores) ou 12 (8 valores), valores de 8 bits, pesos brutos 0..3 */
static void astc_monta(uint8_t *o, int cem, const int *v, int nv, const uint8_t w[16]) {
    memset(o, 0, 16);
    astc_poe(o, 0, 0x42, 11);            /* grade 4x4, pesos de 2 bits, plano unico */
    astc_poe(o, 11, 0, 2);               /* 1 particao */
    astc_poe(o, 13, (uint32_t)cem, 4);
    for (int i = 0; i < nv; i++) astc_poe(o, 17 + 8 * i, (uint32_t)v[i], 8);
    for (int i = 0; i < 16; i++)         /* pesos: fluxo invertido a partir do bit 127 */
        for (int j = 0; j < 2; j++)
            if ((w[i] >> j) & 1) { int k = 127 - (2 * i + j); o[k >> 3] |= (uint8_t)(1 << (k & 7)); }
}
/* RGB direto exige soma(e1) >= soma(e0); senao troca os pontos e inverte os pesos */
static void astc_rgb(uint8_t *o, const int e0[3], const int e1[3], const uint8_t w0[16]) {
    uint8_t w[16]; const int *a = e0, *b = e1;
    if (e1[0] + e1[1] + e1[2] < e0[0] + e0[1] + e0[2]) { a = e1; b = e0; for (int i = 0; i < 16; i++) w[i] = (uint8_t)(3 - w0[i]); }
    else memcpy(w, w0, 16);
    int v[6] = { a[0], b[0], a[1], b[1], a[2], b[2] };
    astc_monta(o, 8, v, 6, w);
}
static int astc_extrapola(int p0, int p1, int num, int den) {   /* p0 + (p1-p0)*num/den, arredondado */
    int d = (p1 - p0) * num;
    return p0 + (d >= 0 ? (d + den / 2) / den : -((-d + den / 2) / den));
}
static void astc_de_bc1(const uint8_t *b, int rgba, uint8_t *o) {
    uint16_t c0 = (uint16_t)(b[0] | b[1] << 8), c1 = (uint16_t)(b[2] | b[3] << 8);
    uint8_t p0[4], p1[4];
    cor565(c0, p0); cor565(c1, p1);
    uint32_t idx = (uint32_t)b[4] | (uint32_t)b[5] << 8 | (uint32_t)b[6] << 16 | (uint32_t)b[7] << 24;
    int e0[3] = { p0[0], p0[1], p0[2] }, e1[3] = { p1[0], p1[1], p1[2] };
    uint8_t w[16];
    if (c0 > c1) {                                   /* 4 cores, todas opacas */
        static const uint8_t m[4] = { 0, 3, 1, 2 };
        for (int i = 0; i < 16; i++) w[i] = m[(idx >> (2 * i)) & 3];
        astc_rgb(o, e0, e1, w); return;
    }
    int usa3 = 0;
    for (int i = 0; i < 16; i++) if (((idx >> (2 * i)) & 3) == 3) usa3 = 1;
    if (!usa3) {                                     /* 3 cores: c0, c1 e o meio (indice 2) */
        /* o meio (1/2) nao existe nos pesos 0/21/43/64; testa 4 arranjos e fica com o de menor erro:
         * A: c0 em 0, meio em 21, c1 em 43 (ponto 1 extrapolado)   B: c0 em 21, meio em 43, c1 em 64
         * C: c0 em 0, c1 em 64, meio no peso 21 ou 43 (sem extrapolar, erro = 17% do contraste) */
        static const int un[4] = { 0, 21, 43, 64 };
        int cont[3] = { 0, 0, 0 };
        for (int i = 0; i < 16; i++) { int k = (int)((idx >> (2 * i)) & 3); if (k < 3) cont[k]++; }
        int pal[3][3];
        for (int c = 0; c < 3; c++) { pal[0][c] = e0[c]; pal[1][c] = e1[c]; pal[2][c] = (e0[c] + e1[c]) / 2; }
        int cand[4][2][3]; uint8_t cm[4][3] = { { 0, 2, 1 }, { 1, 3, 2 }, { 0, 3, 1 }, { 0, 3, 2 } };
        for (int c = 0; c < 3; c++) {
            int a = astc_extrapola(e0[c], e1[c], 64, 43), bb = astc_extrapola(e0[c], e1[c], -21, 43);
            cand[0][0][c] = e0[c]; cand[0][1][c] = a < 0 ? 0 : a > 255 ? 255 : a;
            cand[1][0][c] = bb < 0 ? 0 : bb > 255 ? 255 : bb; cand[1][1][c] = e1[c];
            for (int t = 2; t < 4; t++) { cand[t][0][c] = e0[c]; cand[t][1][c] = e1[c]; }
        }
        int melhor = 0; long melhor_err = -1;
        for (int t = 0; t < 4; t++) {
            long err = 0;
            for (int k = 0; k < 3; k++) for (int c = 0; c < 3; c++) {
                int wv = un[cm[t][k]], v = (cand[t][0][c] * (64 - wv) + cand[t][1][c] * wv + 32) >> 6, d = v - pal[k][c];
                err += (long)cont[k] * d * d;
            }
            if (melhor_err < 0 || err < melhor_err) { melhor_err = err; melhor = t; }
        }
        static const uint8_t ix[4] = { 0, 1, 2, 0 };
        for (int i = 0; i < 16; i++) w[i] = cm[melhor][ix[(idx >> (2 * i)) & 3]];
        astc_rgb(o, cand[melhor][0], cand[melhor][1], w);
        return;
    }
    if (rgba) {                                      /* indice 3 = transparente (0,0,0,0) */
        int soma[3] = { 0, 0, 0 }, n = 0;
        for (int i = 0; i < 16; i++) {
            int k = (int)((idx >> (2 * i)) & 3);
            if (k == 3) { w[i] = 0; continue; }
            w[i] = 3; n++;
            for (int c = 0; c < 3; c++) soma[c] += k == 0 ? p0[c] : k == 1 ? p1[c] : (p0[c] + p1[c]) / 2;
        }
        int v[8] = { 0, n ? (soma[0] + n / 2) / n : 0, 0, n ? (soma[1] + n / 2) / n : 0, 0, n ? (soma[2] + n / 2) / n : 0, 0, 255 };
        astc_monta(o, 12, v, 8, w);
        return;
    }
    /* RGB com indice 3 = preto: nao cabe numa reta; aproxima (raro: os codificadores usam 4 cores) */
    {
        int claro0 = e0[0] + e0[1] + e0[2] >= e1[0] + e1[1] + e1[2];
        for (int i = 0; i < 16; i++) {
            int k = (int)((idx >> (2 * i)) & 3);
            w[i] = k == 0 ? 0 : k == 1 ? 3 : k == 2 ? 1 : (uint8_t)(claro0 ? 3 : 0);
        }
        astc_rgb(o, e0, e1, w);
    }
}

/* GL: formato ASTC 4x4 que faz as vezes de DXT1 (0 = nao se aplica; DXT3/5 e RGTC ficam no ETC2) */
uint32_t s3tc_astc_formato(uint32_t fmt) {
    switch (fmt) {
    case 0x83F0: case 0x83F1: return 0x93B0;   /* COMPRESSED_RGBA_ASTC_4x4_KHR */
    case 0x8C4C: case 0x8C4D: return 0x93D0;   /* COMPRESSED_SRGB8_ALPHA8_ASTC_4x4_KHR */
    }
    return 0;
}
uint32_t s3tc_astc_tamanho(int w, int h) { return (uint32_t)((w + 3) / 4) * (uint32_t)((h + 3) / 4) * 16u; }
/* tipo 1 (DXT1 RGB) ou 2 (DXT1 + alfa); saida: s3tc_astc_tamanho bytes */
int s3tc_para_astc(int tipo, int w, int h, const uint8_t *src, uint32_t n, uint8_t *dst) {
    if ((tipo != 1 && tipo != 2) || n < s3tc_tamanho(tipo, w, h)) return 0;
    const uint8_t *b = src; uint8_t *o = dst;
    for (int by = 0; by < h; by += 4)
        for (int bx = 0; bx < w; bx += 4, b += 8, o += 16) astc_de_bc1(b, tipo == 2, o);
    return 1;
}
