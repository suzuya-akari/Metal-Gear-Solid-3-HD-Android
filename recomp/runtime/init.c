/* Carregador: poe as imagens no espaco do jogo, prepara os dados importados
 * e roda os construtores das duas bibliotecas. */
#include "runtime.h"
#include "loc_strings.h"
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#ifdef __ANDROID__
#include <android/log.h>
#endif

extern const Importacao g_exportados_jogo[];
extern const uint32_t g_n_exportados_jogo;
extern const uint32_t g_exidx_gnu[2], g_exidx_jogo[2];
uint32_t g_exidx[2][2];
void libc_inicia(uint32_t sF, uint32_t stdout_var, uint32_t stderr_var);
void sles_inicia_iids(uint32_t engine, uint32_t bq, uint32_t play, uint32_t vol);

const char *g_dir_dados = ".";   /* onde estao os .img (o app define) */

/* ---- log ----------------------------------------------------------------- */
#ifdef __ANDROID__
/* Copia do log em arquivo (files/mgs3_log.txt, aberto pelo android.c): o logcat e um buffer
 * em memoria que some em minutos, e quem nao tem PC com adb nao tinha como mandar log. O
 * rodizio para mgs3_log_anterior.txt e do Java (LogArquivo), na abertura do app. */
#include <time.h>
#include <unistd.h>
static FILE *arq_log;
static long tam_log;
#define TETO_LOG (8L << 20)            /* 8 MB: um laco de log nao enche o armazenamento */
void rt_log_arquivo(FILE *f) { arq_log = f; if (f) { fseek(f, 0, SEEK_END); tam_log = ftell(f); } }
static void no_arquivo(int prio, const char *tag, const char *msg) {
    FILE *f = arq_log;
    if (!f || tam_log > TETO_LOG) return;
    struct timespec ts; clock_gettime(CLOCK_REALTIME, &ts);
    struct tm t; localtime_r(&ts.tv_sec, &t);
    char l[1200];
    int n = snprintf(l, sizeof l, "%02d:%02d:%02d.%03ld %5d %c %s: %s\n", t.tm_hour, t.tm_min, t.tm_sec,
                     ts.tv_nsec / 1000000, gettid(), "  VDIWEF"[prio & 7], tag, msg);
    if (n <= 0) return;
    if (n >= (int)sizeof l) n = sizeof l - 1;
    long tam = __atomic_add_fetch(&tam_log, n, __ATOMIC_RELAXED);
    if (tam > TETO_LOG) { fputs("... log cortado em 8 MB\n", f); fflush(f); return; }
    fwrite(l, 1, (size_t)n, f);        /* o FILE tem trava propria: a linha sai inteira */
    fflush(f);                         /* sem buffer: o que vem antes de um crash fica gravado */
}
#endif
void rt_log_prio(int prio, const char *tag, const char *msg) {
#ifdef __ANDROID__
    __android_log_write(prio, tag, msg);
    no_arquivo(prio, tag, msg);
#else
    (void)prio;
    fprintf(stderr, "[%s] %s\n", tag, msg);
    fflush(stderr);
#endif
}
void rt_log(const char *fmt, ...) {
    char b[1024]; va_list ap; va_start(ap, fmt); vsnprintf(b, sizeof b, fmt, ap); va_end(ap);
    rt_log_prio(4, "MGS3-RT", b);
}
#ifdef RASTRO
__thread const char *t_rastro[64];
__thread unsigned t_rastro_i;
#endif
void (*g_depura)(void);
#include <setjmp.h>
jmp_buf *g_fatal_jmp;          /* teste: volta ao chamador em vez de abortar */
void rt_fatal(const char *fmt, ...) {
    char b[1024]; va_list ap; va_start(ap, fmt); vsnprintf(b, sizeof b, fmt, ap); va_end(ap);
    if (g_fatal_jmp) { if (getenv("RT_FALA")) rt_log_prio(7, "MGS3-RT", b); longjmp(*g_fatal_jmp, 1); }
    rt_log_prio(7, "MGS3-RT", b);
    if (g_depura) g_depura();
#ifdef RASTRO
    for (unsigned k = 0; k < 64; k++) { const char *f = t_rastro[(t_rastro_i + k) & 63]; if (f) rt_log_prio(7, "MGS3-RT", f); }
#endif
    abort();
}

#ifdef _WIN32   /* no Android: caminho.c (sem diferenciar maiusculas) */
const char *rt_caminho(const char *p, char *buf, size_t n) { (void)buf; (void)n; return p; }
#endif

/* ---- tabela _ctype_ do bionic (BSD): 1 + 256 entradas ------------------- */
static void ctype_bionic(uint8_t *t) {
    enum { U = 1, L = 2, N = 4, S = 8, P = 0x10, C = 0x20, X = 0x40, B = 0x80 };
    t[0] = 0;                                  /* EOF */
    for (int ch = 0; ch < 256; ch++) {
        uint8_t v = 0;
        if (ch < 0x20 || ch == 0x7f) v |= C;
        if (ch == ' ') v |= S | B;
        if (ch >= 9 && ch <= 13) v |= S;
        if (ch >= '0' && ch <= '9') v |= N;
        if (ch >= 'A' && ch <= 'Z') v |= U;
        if (ch >= 'a' && ch <= 'z') v |= L;
        if ((ch >= 'A' && ch <= 'F') || (ch >= 'a' && ch <= 'f')) v |= X;
        if (ch > 0x20 && ch < 0x7f && !(v & (U | L | N))) v |= P;
        t[1 + ch] = v;
    }
}

static uint32_t dado(const char *nome) {
    for (uint32_t k = 0; k < g_n_dados_importados; k++)
        if (!strcmp(g_dados_importados[k].nome, nome)) return g_dados_importados[k].ad;
    return 0;
}

uint32_t rt_exportado(const char *nome) {
    for (uint32_t k = 0; k < g_n_exportados_jogo; k++)
        if (!strcmp(g_exportados_jogo[k].nome, nome)) return g_exportados_jogo[k].ad;
    return 0;
}


#ifndef _WIN32
static void loc_patch_rw_ui_strings(uint8_t *img, uint32_t base, uint32_t tam) {
    if (!loc_strings_active()) return;
    const uint32_t rw_start = 0x00ebb000u;
    const uint32_t rw_end   = (tam < 0x00f36000u) ? (tam & ~3u) : 0x00f36000u;
    const uint32_t ro_start = base + 0x00e20000u;
    const uint32_t ro_end   = base + 0x00eb7c20u;
    if (rw_end <= rw_start) return;

    enum { CAP = 8192 };
    uint32_t *keys = (uint32_t *)calloc(CAP, sizeof(uint32_t));
    uint32_t *vals = (uint32_t *)calloc(CAP, sizeof(uint32_t));
    if (!keys || !vals) { free(keys); free(vals); return; }

    uint32_t patched_slots = 0, unique_allocs = 0;
    for (uint32_t off = rw_start; off + 4 <= rw_end; off += 4) {
        /* F_02b9e1e4 Shield CRC32 override table (1525 x 8-byte {crc32, str_va}):
         * F_02bf0c3c already hooks right after F_02b9e1e4, so patching str_va here
         * feeds Arabic strings back into loc_hook_text_ptr as fake MISSes. */
        if (off >= 0x00ec4f60u && off < 0x00ec7f08u) continue;
        uint32_t ptr = 0;
        memcpy(&ptr, img + off, 4);
        if (ptr < ro_start || ptr >= ro_end) continue;

        uint32_t h = (ptr * 2654435761u) & (CAP - 1);
        uint32_t cached = 0;
        int found = 0;
        for (uint32_t probe = 0; probe < CAP; probe++) {
            uint32_t k = keys[(h + probe) & (CAP - 1)];
            if (k == 0) break;
            if (k == ptr) { cached = vals[(h + probe) & (CAP - 1)]; found = 1; break; }
        }
        if (found) {
            if (cached) { memcpy(img + off, &cached, 4); patched_slots++; }
            continue;
        }

        const uint8_t *s = g_mem + ptr;
        size_t len = 0;
        int ok = 1;
        while (len < 256) {
            uint8_t c = s[len];
            if (c == 0) break;
            if (!((c >= 32 && c < 127) || c == '\n' || c == '\t')) { ok = 0; break; }
            len++;
        }
        if (!ok || len == 0 || len >= 256) continue;

        const char *tr = loc_translate_utf8((const char *)s);
        uint32_t nv = 0;
        if (tr && tr != (const char *)s && strcmp(tr, (const char *)s) != 0) {
            size_t tlen = strlen(tr);
            nv = heap_malloc((uint32_t)(tlen + 1));
            if (nv) {
                memcpy(g_mem + nv, tr, tlen + 1);
                memcpy(img + off, &nv, 4);
                patched_slots++;
                unique_allocs++;
            }
        }
        for (uint32_t probe = 0; probe < CAP; probe++) {
            uint32_t idx = (h + probe) & (CAP - 1);
            if (keys[idx] == 0) { keys[idx] = ptr; vals[idx] = nv; break; }
        }
    }
    free(keys);
    free(vals);
    rt_log("LOC_STR: patched %u UI pointer slots (%u unique strings)", patched_slots, unique_allocs);
}
#endif

static void carrega_imagem(const ImagemLib *l) {
    char cam[1024];
    char nome[128];
    snprintf(nome, sizeof nome, "%s", l->nome);
    char *p = strstr(nome, ".so"); if (p) strcpy(p, ".img");
    snprintf(cam, sizeof cam, "%s/%s", g_dir_dados, nome);
    FILE *f = fopen(cam, "rb");
    if (!f) {
        /* no APK: jniLibs/arm64-v8a/libmgs3img_{gnustl,jogo}.so */
        snprintf(cam, sizeof cam, "%s/libmgs3img_%s.so", g_dir_dados, strstr(l->nome, "gnustl") ? "gnustl" : "jogo");
        f = fopen(cam, "rb");
    }
    if (!f) rt_fatal("nao abri %s", cam);
    size_t n = fread(g_mem + l->base, 1, l->tam, f);
    fclose(f);
    if (n != l->tam) rt_fatal("%s: li %zu de %u bytes", cam, n, l->tam);
    rt_log("%s em %08x (%u bytes)", l->nome, l->base, l->tam);
#ifndef _WIN32
    if (strstr(l->nome, "jogo") || strstr(l->nome, "MGS3HD")) {
        const uint32_t FONT_DATA_OFF = 0xf3e660u;
        const uint32_t FONT_SIZE_OFF = 0xf3e658u;
        const uint32_t FONT_MAX_SZ   = 0x000e7e94u; /* 949,908 bytes */
        if (l->tam > FONT_DATA_OFF + FONT_MAX_SZ) {
            uint8_t *img = g_mem + l->base;
            uint32_t cur_sz = 0;
            memcpy(&cur_sz, img + FONT_SIZE_OFF, 4);
            if (cur_sz == FONT_MAX_SZ && img[FONT_DATA_OFF] == 0x1f && img[FONT_DATA_OFF + 1] == 0x8b) {
                FILE *af = fopen("/storage/emulated/0/Android/data/jp.konami.mgs3hd.shield/files/mgs3_ajustes.txt", "r");
                char lang[32] = {0};
                if (af) {
                    char line[256];
                    while (fgets(line, sizeof line, af)) {
                        if (!strncmp(line, "loc_lang=", 9)) {
                            char *v = line + 9;
                            size_t len = strcspn(v, "\r\n \t");
                            if (len > 0 && len < sizeof lang &&
                                !(len == 3 && !strncmp(v, "off", 3)) &&
                                !(len == 7 && !strncmp(v, "default", 7)) &&
                                !memchr(v, '/', len) && !memchr(v, '\\', len) && !strstr(v, "..")) {
                                memcpy(lang, v, len);
                                lang[len] = 0;
                            }
                            break;
                        }
                    }
                    fclose(af);
                }
                if (lang[0]) {
                    char fpath[512];
                    snprintf(fpath, sizeof fpath,
                        "/storage/emulated/0/Android/data/jp.konami.mgs3hd.shield/files/loc/%s/font/MGS_Font.raw.gz", lang);
                    FILE *ff = fopen(fpath, "rb");
                    if (ff) {
                        fseek(ff, 0, SEEK_END);
                        long fsz = ftell(ff);
                        fseek(ff, 0, SEEK_SET);
                        if (fsz > 16 && (uint32_t)fsz <= FONT_MAX_SZ) {
                            uint8_t *tmp = (uint8_t *)malloc((size_t)fsz);
                            if (tmp && fread(tmp, 1, (size_t)fsz, ff) == (size_t)fsz && tmp[0] == 0x1f && tmp[1] == 0x8b) {
                                memcpy(img + FONT_DATA_OFF, tmp, (size_t)fsz);
                                uint32_t nsz = (uint32_t)fsz;
                                memcpy(img + FONT_SIZE_OFF, &nsz, 4);
                                rt_log("LOC_FONT: loaded '%s' MGS_Font.raw.gz (%ld / %u bytes)", lang, fsz, FONT_MAX_SZ);
                            } else {
                                rt_log("LOC_FONT: invalid gzip header in %s", fpath);
                            }
                            free(tmp);
                        } else {
                            rt_log("LOC_FONT: size %ld out of bounds (max %u) for %s", fsz, FONT_MAX_SZ, fpath);
                        }
                        fclose(ff);
                    }
                }
            } else {
                rt_log("LOC_FONT: offset mismatch (sz=0x%x magic=%02x%02x), skipping",
                       cur_sz, img[FONT_DATA_OFF], img[FONT_DATA_OFF + 1]);
            }
        }
        loc_patch_rw_ui_strings(g_mem + l->base, l->base, l->tam);
    }
#endif
}

#ifndef _WIN32
/* Pula os logos Konami/Kojima/Bluepoint: zera os tempos (entrada, espera, saida) da tabela de splash.
 * Tabela em lib+0x228fad8, entradas de 0x24 bytes, caminho do .ctxr em +0xc. */
static void pula_logos(void) {
    int aj_int(const char *chave, int padrao);
    static const uint32_t ent[] = { 0x90, 0xb4, 0xd8, 0xfc, 0x120, 0x144 };
    const uint32_t tab = 0x02000000u + 0x228fad8u;
    int n = 0;
    if (!aj_int("pula_logos", 1)) return;
    for (unsigned i = 0; i < sizeof ent / sizeof *ent; i++) {
        uint32_t cam; memcpy(&cam, g_mem + tab + ent[i] + 0xc, 4);
        if (cam < 0x02000000u || cam >= 0x03000000u || !strstr((const char *)g_mem + cam, "_720.ctxr")) continue;
        memset(g_mem + tab + ent[i], 0, 12);
        n++;
    }
    rt_log("pula_logos: %d logos pulados", n);
}
#endif

void rt_inicia(void) {
    mem_inicia();
    heap_inicia();
    for (int k = 0; k < 2; k++) carrega_imagem(&g_libs[k]);
    memcpy(g_exidx[0], g_exidx_gnu, 8);
    memcpy(g_exidx[1], g_exidx_jogo, 8);

    /* dados importados */
    uint32_t sF = dado("__sF");
    libc_inicia(sF, dado("stdout"), dado("stderr"));
    uint32_t ct = dado("_ctype_");
    if (ct) {
        uint32_t tab = heap_malloc(260);
        ctype_bionic(g_mem + tab);
        memcpy(g_mem + ct, &tab, 4);
    }
    sles_inicia_iids(dado("SL_IID_ENGINE"), dado("SL_IID_BUFFERQUEUE"), dado("SL_IID_PLAY"), dado("SL_IID_VOLUME"));

    /* construtores: gnustl primeiro (o jogo depende dela) */
    for (int k = 0; k < 2; k++) {
        const ImagemLib *l = &g_libs[k];
        rt_log("construtores de %s: %u", l->nome, l->n_init);
        for (uint32_t i = 0; i < l->n_init; i++) {
            uint32_t fn; memcpy(&fn, g_mem + l->init_array + 4 * i, 4);
            if (fn == 0 || fn == 0xffffffffu) continue;
            rt_log("  construtor %u: %08x", i, fn);
            jogo_chama(fn, 0);
        }
    }
#ifndef _WIN32
    pula_logos();
#endif
    rt_log("runtime pronto; heap usado: %u KB", heap_topo_atual() / 1024);
}
