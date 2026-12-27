/* Ajustes do usuario (tela de ajustes em Java, java_tela/): um arquivo chave=valor
 * na pasta externa do app, lido pelo runtime.
 *
 *   /sdcard/Android/data/jp.konami.mgs3hd.shield/files/mgs3_ajustes.txt
 *     fps=60            limite de quadros (30, 60; 0 = sem limite)
 *     resolucao=1280x720  resolucao de desenho do jogo ([droiddrv] SupportedResolutions)
 *
 * A resolucao entra no config da Forge: quando o jogo abre .../preferences/config
 * para ler, entregamos uma copia com a chave aplicada (o arquivo interno so e
 * copiado do APK na primeira execucao, e nao da para mexer nele de fora). */
#ifndef _WIN32
#include "runtime.h"
#include <math.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include <pthread.h>

#define ARQ_AJUSTES "/storage/emulated/0/Android/data/jp.konami.mgs3hd.shield/files/mgs3_ajustes.txt"

static char g_txt[4096];
static pthread_once_t uma = PTHREAD_ONCE_INIT;

static void carrega(void) {
    FILE *f = fopen(ARQ_AJUSTES, "rb");
    if (!f) { rt_log("ajustes: %s nao existe, valores padrao", ARQ_AJUSTES); return; }
    size_t n = fread(g_txt, 1, sizeof g_txt - 1, f);
    g_txt[n] = 0;
    fclose(f);
    rt_log("ajustes: %s", g_txt);
}

/* valor da chave (copia em buf) ou NULL */
const char *aj_valor(const char *chave, char *buf, size_t tam) {
    pthread_once(&uma, carrega);
    size_t lc = strlen(chave);
    for (const char *p = g_txt; *p; ) {
        const char *e = strchr(p, '\n'); size_t n = e ? (size_t)(e - p) : strlen(p);
        if (n > lc && !strncmp(p, chave, lc) && p[lc] == '=') {
            size_t m = n - lc - 1; while (m && (p[lc + 1 + m - 1] == '\r' || p[lc + 1 + m - 1] == ' ')) m--;
            if (m >= tam) m = tam - 1;
            memcpy(buf, p + lc + 1, m); buf[m] = 0;
            return buf;
        }
        p += n + (e ? 1 : 0);
    }
    return NULL;
}
int aj_int(const char *chave, int padrao) {
    char b[32]; const char *v = aj_valor(chave, b, sizeof b);
    return v && *v ? atoi(v) : padrao;
}

/* ---- config da Forge com os ajustes aplicados ----------------------------- */
static int termina_com(const char *s, const char *fim) {
    size_t a = strlen(s), b = strlen(fim);
    return a >= b && !strcmp(s + a - b, fim);
}

FILE *aj_abre_config(const char *caminho, const char *modo) {
    if (!termina_com(caminho, "/preferences/config") || modo[0] != 'r') return NULL;
    char res[32];
    if (!aj_valor("resolucao", res, sizeof res) || !strchr(res, 'x')) return NULL;
    FILE *f = fopen(caminho, "rb");
    if (!f) return NULL;
    fseek(f, 0, SEEK_END); long n = ftell(f); fseek(f, 0, SEEK_SET);
    char *orig = malloc((size_t)n + 1); n = (long)fread(orig, 1, (size_t)n, f); orig[n] = 0; fclose(f);
    /* tira qualquer "SupportedResolutions" existente e poe a nossa na secao [droiddrv] */
    size_t cap = (size_t)n + 256; char *novo = malloc(cap); size_t k = 0;
    char linha[96]; snprintf(linha, sizeof linha, "\"SupportedResolutions\" = \"1280x720\"\n");
    int pos_sec = 0;
    for (const char *p = orig; *p; ) {
        const char *e = strchr(p, '\n'); size_t m = e ? (size_t)(e - p) + 1 : strlen(p);
        if (!(m > 22 && strstr(p, "\"SupportedResolutions\"") && strstr(p, "\"SupportedResolutions\"") < p + m)) {
            memcpy(novo + k, p, m); k += m;
            if (!pos_sec && m >= 10 && !strncmp(p, "[droiddrv]", 10)) { memcpy(novo + k, linha, strlen(linha)); k += strlen(linha); pos_sec = 1; }
        }
        p += m;
    }
    if (!pos_sec) { k += (size_t)snprintf(novo + k, cap - k, "\n[droiddrv]\n%s", linha); }
    free(orig);
    rt_log("ajustes: config da Forge com [droiddrv] SupportedResolutions = %s", res);
    const char *tmp = "/storage/emulated/0/Android/data/jp.konami.mgs3hd.shield/files/mgs3_config_tmp"; FILE *tf = fopen(tmp, "wb"); if (tf) { fwrite(novo, 1, k, tf); fclose(tf); free(novo); return fopen(tmp, "rb"); } return fmemopen(novo, k, "rb");   /* 'novo' fica vivo enquanto o arquivo existir (vaza pouco, uma vez) */
}

/* ---- cheats (desligados por padrao): cheat_health, cheat_stamina,
 * cheat_battery, cheat_ammo (=1) ------
 * Ponteiro global 0x02f1f408 -> estado da partida (o mesmo que o HUD le):
 * +0x684 vida, +0x686 vida maxima, +0xA4A stamina (cheia = 30000),
 * +0xA4E bateria, +0xA50 bateria maxima. */
int mgs3_inf_ammo(void) {   /* usado por patch_ammo.py */
    static int v = -1;
    if (v < 0) v = aj_int("cheat_ammo", 0) == 1;
    return v;
}
void mgs3_cheats_quadro(void) {
    static int vida = -1, stam = 0, bat = 0;
    if (vida < 0) {
        vida = aj_int("cheat_health", 0) == 1;
        stam = aj_int("cheat_stamina", 0) == 1;
        bat  = aj_int("cheat_battery", 0) == 1;
        if (vida || stam || bat) rt_log("cheats: health=%d stamina=%d battery=%d", vida, stam, bat);
    }
    if (!(vida || stam || bat) || !g_mem) return;
    uint32_t p; memcpy(&p, g_mem + 0x02f1f408u, 4);
    if (!p || (p & 1)) return;
    int16_t v, max, s;
    memcpy(&v, g_mem + p + 0x684, 2); memcpy(&max, g_mem + p + 0x686, 2);
    if (v <= 0 || max <= 0 || v > max) return;     /* titulo, morte ou dados estranhos */
    if (vida && v < max) memcpy(g_mem + p + 0x684, &max, 2);
    if (bat) {
        int16_t b, bm;
        memcpy(&b, g_mem + p + 0xA4E, 2); memcpy(&bm, g_mem + p + 0xA50, 2);
        if (bm > 0 && b >= 0 && b < bm) memcpy(g_mem + p + 0xA4E, &bm, 2);
    }
    if (stam) {
        memcpy(&s, g_mem + p + 0xA4A, 2);
        if (s >= 0 && s < 30000) { s = 30000; memcpy(g_mem + p + 0xA4A, &s, 2); }
    }
}

/* ---- limite de quadros (chamado a cada eglSwapBuffers) --------------------- */
static int passos(void);
static int em_cutscene(void);
static void timebase_quadro(void);
static void log_flags(void);
void aj_ritmo(void) {
    static int fps = -1;
    static struct timespec prox;
    if (fps < 0) {
        fps = aj_int("fps", 60);
        rt_log("ajustes: limite de quadros %d", fps);
    }
    log_flags();
    if (fps <= 0) return;
    long passo = 1000000000L / fps;
    if (passos() != 60) {
        timebase_quadro();
        if (em_cutscene()) passo = 1000000000L / 60;   /* cutscenes andam a 60 */
    }
    struct timespec agora; clock_gettime(CLOCK_MONOTONIC, &agora);
    if (!prox.tv_sec) prox = agora;
    long long a = (long long)agora.tv_sec * 1000000000LL + agora.tv_nsec;
    long long p = (long long)prox.tv_sec * 1000000000LL + prox.tv_nsec;
    if (a < p) {
        struct timespec ts = { (time_t)(p / 1000000000LL), (long)(p % 1000000000LL) };
        clock_nanosleep(CLOCK_MONOTONIC, TIMER_ABSTIME, &ts, NULL);
        a = p;
    } else if (a - p > 4 * passo) {
        p = a;   /* atrasou demais (carregamento): nao tenta recuperar correndo */
    }
    p += passo;
    prox.tv_sec = (time_t)(p / 1000000000LL); prox.tv_nsec = (long)(p % 1000000000LL);
}
#endif

/* ---- Ultrawide: aspect ratio real para o struct de exibicao do jogo -------- */
#include <EGL/egl.h>
#include <stdint.h>
uint32_t mgs3_uw_aspect(uint32_t orig) {
    /* com a correcao no vertex shader (gl_shader.c, padrao) o aspecto do jogo fica em 16:9: as duas juntas corrigiriam duas vezes */
    if (!aj_int("ultrawide", 0) || aj_int("uw_vs", 1)) return orig;
    EGLDisplay dp = eglGetCurrentDisplay();
    EGLSurface sf = eglGetCurrentSurface(EGL_DRAW);
    EGLint sw = aj_int("display_w", 0), sh = aj_int("display_h", 0);
    if ((sw <= 0 || sh <= 0) && dp != EGL_NO_DISPLAY && sf != EGL_NO_SURFACE) {
        eglQuerySurface(dp, sf, EGL_WIDTH, &sw);
        eglQuerySurface(dp, sf, EGL_HEIGHT, &sh);
    }
    if (sw < sh) { EGLint t = sw; sw = sh; sh = t; }
    if (sw <= 0 || sh <= 0) { rt_log("ultrawide aspect patch: skipped (no EGL surface yet, sw=%d sh=%d)", sw, sh); return orig; }
    float aspect = (float)sw / (float)sh;
    if (aspect <= 1.80f) return orig;
    uint32_t bits;
    memcpy(&bits, &aspect, 4);
    static int logged;
    if (!logged) { logged = 1; rt_log("ultrawide aspect patch: %dx%d -> %.4f (0x%08x)", sw, sh, aspect, bits); }
    return bits;
}

/* ---- Ultrawide: o teste de visibilidade do jogo (F_023e1ed8) ------------
 * O jogo descarta objetos fora de um quadro 16:9. O vertex shader estreita a cena por k, entao
 * o visivel vai ate |x| <= w/k: durante o teste, o x de recorte (linha 0 da matriz em +0x60) e
 * multiplicado por k e depois restaurado. Em 16:9 (ou sem Ultrawide) nada muda. */
static float uw_cull_k(void) {
    static float k;
    if (k > 0) return k;
    if (!aj_int("ultrawide", 0) || !aj_int("uw_vs", 1)) return k = 1.0f;
    int sw = aj_int("display_w", 0), sh = aj_int("display_h", 0);
    if (sw <= 0 || sh <= 0) {
        EGLDisplay dp = eglGetCurrentDisplay();
        EGLSurface sf = eglGetCurrentSurface(EGL_DRAW);
        EGLint w = 0, h = 0;
        if (dp != EGL_NO_DISPLAY && sf != EGL_NO_SURFACE) {
            eglQuerySurface(dp, sf, EGL_WIDTH, &w);
            eglQuerySurface(dp, sf, EGL_HEIGHT, &h);
        }
        sw = w; sh = h;
    }
    if (sw < sh) { int t = sw; sw = sh; sh = t; }
    if (sw <= 0 || sh <= 0) return 1.0f;   /* sem superficie ainda: tenta de novo depois */
    float aspect = (float)sw / (float)sh;
    k = aspect <= 1.80f ? 1.0f : (16.0f / 9.0f) / aspect;
    rt_log("ultrawide cull: %dx%d k=%.4f", sw, sh, k);
    return k;
}
/* ---- FOV: fov=100 original, 120 = 20% mais aberto (70..150). Cutscenes ficam originais. */
static float fov_k(void) {
    static float k;
    if (k <= 0) {
        int v = aj_int("fov", 100);
        v = v < 70 ? 70 : v > 150 ? 150 : v;
        k = 100.0f / (float)v;
        if (v != 100) rt_log("fov: %d%%", v);
    }
    return g_mem && g_mem[0x0306d8b4u] == 1 ? 1.0f : k;
}
uint32_t mgs3_fov(uint32_t bits) {
    float k = fov_k(), v;
    if (k == 1.0f) return bits;
    memcpy(&v, &bits, 4); v *= k; memcpy(&bits, &v, 4);
    return bits;
}
/* mira do NVG e indicador de angulo (NVG/termico), como o MGSHDFix; hud_fix=0 desliga */
int mgs3_hud_fix(void) {
    static int v = -1;
    if (v < 0) v = aj_int("hud_fix", 1) != 0;
    return v;
}
void mgs3_uw_cull(CPU *c, void (*teste)(CPU *)) {
    float ky = fov_k() < 1.0f ? fov_k() : 1.0f;   /* so alarga; zoom nao precisa */
    float kx = uw_cull_k() * ky;
    uint32_t dados = 0;
    if (kx < 1.0f) memcpy(&dados, &g_mem[0x02ed4abcu], 4);   /* ponteiro para os dados do teste */
    if (!dados) { teste(c); return; }
    float antes[8];
    for (int i = 0; i < 8; i++) {                  /* 0..3 linha x da matriz, 4..7 linha y */
        uint8_t *p = &g_mem[dados + 0x60u + 16u * (i & 3) + (i > 3 ? 4u : 0u)];
        memcpy(&antes[i], p, 4);
        float v = antes[i] * (i > 3 ? ky : kx);
        memcpy(p, &v, 4);
    }
    teste(c);
    for (int i = 0; i < 8; i++)
        memcpy(&g_mem[dados + 0x60u + 16u * (i & 3) + (i > 3 ? 4u : 0u)], &antes[i], 4);
}

/* ---- logica a 20, 30 ou 40 passos por segundo ------------------------------
 * 20, 40 e 120: sempre; 30: so com a velocidade constante desligada.
 * timebase = unidades de 1/300 s por passo: 60 q/s = 5, 30 = 10, 20 = 15.
 * 40 q/s daria 7.5 e 120 daria 2.5: alternam 7/8 e 2/3 a cada quadro. Cutscenes ficam em 60. */
static int passos(void) {
    static int v = -1;   /* lido uma vez: o getter da timebase roda milhares de vezes por quadro */
    if (v < 0) {
        int f = aj_int("fps", 60);
        v = f == 20 || f == 40 || f == 120 || (f == 30 && !aj_int("pulo", 1)) ? f : 60;
        if (v != 60) rt_log("true%d: logica a %d passos por segundo", v, v);
    }
    return v;
}
extern uint8_t *g_mem;
/* So a flag de cutscene muda o ritmo para 60 (como o MGSFPSUnlock). As de menu/codec (as mesmas
 * do HUD dinamico) acendem no meio de lutas e fases e faziam o jogo pular entre 60 e 30.
 * menu_60=1 no mgs3_ajustes.txt volta a passar menu e codec a 60, depois de MENU_MS seguidos
 * (menu_ms fixo em MENU_MS). Atualizado uma vez por quadro. */
#define MENU_MS 750
/* Janela de armas (R2) / itens (L2): anima um passo por quadro, feita para 60. Com o jogo a 30
 * abre em camera lenta; o jogo esta pausado nela, entao volta a 60 enquanto aberta. So vale com a
 * flag de menu E L2/R2 apertados (a flag sozinha pisca em lutas). menu_window_60=0 desliga. */
static int janela_armas(long long ms) {
    static int ligado = -1, presa; static long long solto;
    if (ligado < 0) ligado = aj_int("menu_window_60", 1);
    if (!ligado || g_mem[0x0305f478u] != 0) { presa = 0; return 0; }
    uint32_t pad, botoes = 0;
    memcpy(&pad, g_mem + 0x02ed4b0cu, 4);             /* GOT: GV_PadData do jogo */
    if (pad) memcpy(&botoes, g_mem + pad, 4);
    if (botoes & 0x0300u) { presa = 1; solto = -1; return 1; }   /* L2=0x100 R2=0x200 */
    if (!presa) return 0;
    if (solto < 0) solto = ms;
    if (ms - solto >= 400) presa = 0;                  /* tempo da janela fechar */
    return presa;
}
static volatile int g_cut;
static int em_cutscene(void) { return g_cut; }
static int le_cutscene(void) {
    static long long desde = -1;
    if (!g_mem) return 0;
    if (g_mem[0x0306d8b4u] == 1) { desde = -1; return 1; }
    struct timespec agora; clock_gettime(CLOCK_MONOTONIC, &agora);
    if (janela_armas((long long)agora.tv_sec * 1000 + agora.tv_nsec / 1000000)) { desde = -1; return 1; }
    static int menu_60 = -1;
    if (menu_60 < 0) menu_60 = aj_int("menu_60", 0);
    if (!menu_60) return 0;
    if (!(g_mem[0x0305f478u] == 0 || g_mem[0x03235644u] == 1)) { desde = -1; return 0; }
    struct timespec t; clock_gettime(CLOCK_MONOTONIC, &t);
    long long ms = (long long)t.tv_sec * 1000 + t.tv_nsec / 1000000;
    if (desde < 0) desde = ms;
    return ms - desde >= MENU_MS;
}
/* diagnostico: registra cada mudanca das flags de estado, com o HUD dinamico ligado ou nao */
static void log_flags(void) {
    static uint64_t antes = ~0ull;
    static int linhas;
    if (!g_mem || linhas >= 600) return;
    const uint32_t end[] = { 0x0306d8b4u, 0x0305f478u, 0x03235644u, 0x0306c29cu, 0x0306c294u, 0x0306d89cu };
    uint64_t agora = 0;
    for (int i = 0; i < 6; i++) agora = (agora << 8) | g_mem[end[i]];
    if (agora == antes) return;
    antes = agora; linhas++;
    rt_log("flags: cut=%u gp=%u cod2=%u c29c=%u c294=%u fps1=%u", g_mem[end[0]], g_mem[end[1]],
           g_mem[end[2]], g_mem[end[3]], g_mem[end[4]], g_mem[end[5]]);
}
static volatile uint32_t g_tb;   /* timebase do quadro atual; 0 = ainda nao calculada */
static uint32_t timebase_de(int cut, unsigned quadro) {
    if (cut) return 5;
    int p = passos();
    if (p == 40) return 7 + (quadro & 1);
    if (p == 120) return 2 + (quadro & 1);   /* 2.5 em media */
    return 300 / p;
}
uint32_t mgs3_timebase(uint32_t orig) {
    if (passos() == 60) return orig;
    uint32_t t = g_tb;
    return t ? t : timebase_de(em_cutscene(), 0);
}
/* ---- conversores de ticks (MGSFPSUnlock: AdjustTick*, ConvertFrom60/To60) ----
 * Na build do SHIELD (NTSC) eles viraram funcoes vazias (0x802498..0x802510): devolvem a entrada.
 * Aqui seguem a timebase do quadro. Em 60 e em cutscene (timebase 5) nada muda.
 * tick_fix=0 no mgs3_ajustes.txt desliga, para comparar. */
static int tk_tb(void) {
    static int ligado = -1;
    if (ligado < 0) ligado = aj_int("tick_fix", 1);
    return ligado ? (int)mgs3_timebase(5) : 5;
}
static float tk_tbf(void) {   /* 40 e 120 alternam a timebase inteira: aqui vale a media exata */
    return tk_tb() == 5 ? 5.0f : 300.0f / (float)passos();
}
static float tk_float(uint32_t b) { float f; memcpy(&f, &b, 4); return f; }
static uint32_t tk_bits(float f) { uint32_t b; memcpy(&b, &f, 4); return b; }
/* 0x802498: contagem em quadros de 60 -> passos */
uint32_t mgs3_tk_div(uint32_t x) {
    int t = tk_tb(); if (t == 5) return x;
    int64_t n = (int64_t)(int32_t)x * 5;
    return (uint32_t)(int32_t)((n + (n < 0 ? -t / 2 : t / 2)) / t);
}
/* 0x802510: igual, sem arredondar (ConvertFrom60) */
uint32_t mgs3_tk_from60(uint32_t x) {
    int t = tk_tb(); if (t == 5) return x;
    return (uint32_t)(int32_t)((int64_t)(int32_t)x * 5 / t);
}
/* 0x80249c e 0x80250c: o inverso (AdjustTick2, ConvertTo60) */
uint32_t mgs3_tk_mul(uint32_t x) {
    int t = tk_tb(); if (t == 5) return x;
    return (uint32_t)(int32_t)((int64_t)(int32_t)x * t / 5);
}
/* 0x8024a0: valor por passo (AdjustTick3). 8.0 so aparece como divisor da mistura de animacao
 * (diferenca / 8 por passo), que precisa andar para o outro lado: 8 * 5 / timebase. */
uint32_t mgs3_tk_fmul(uint32_t b) {
    if (tk_tb() == 5) return b;
    if (b == 0x41000000u) return tk_bits(8.0f * 5.0f / tk_tbf());
    return tk_bits(tk_float(b) * tk_tbf() / 5.0f);
}
/* 0x8024a8: AdjustTick5 */
uint32_t mgs3_tk_fdiv(uint32_t b) {
    if (tk_tb() == 5) return b;
    return tk_bits(tk_float(b) * 5.0f / tk_tbf());
}
/* ---- resto do MGSFPSUnlock ------------------------------------------------ */
/* valor * timebase / 5: velocidade do item arremessado, tela de titulo, efeito de sono, camera */
uint32_t mgs3_tk_scale(uint32_t b) {
    if (tk_tb() == 5) return b;
    return tk_bits(tk_float(b) * tk_tbf() / 5.0f);
}
void mgs3_tk_throw(CPU *c) {   /* velocidade: float no primeiro argumento de pilha */
    uint32_t v; memcpy(&v, &g_mem[c->r[13]], 4);
    v = mgs3_tk_scale(v); memcpy(&g_mem[c->r[13]], &v, 4);
}
void mgs3_tk_layer(CPU *c, void (*orig)(CPU *)) {   /* posicao da camada do titulo, +0x7c/+0x80 */
    uint32_t obj = c->r[0], x, y, v;
    memcpy(&x, &g_mem[obj + 0x7c], 4); memcpy(&y, &g_mem[obj + 0x80], 4);
    v = mgs3_tk_scale(x); memcpy(&g_mem[obj + 0x7c], &v, 4);
    v = mgs3_tk_scale(y); memcpy(&g_mem[obj + 0x80], &v, 4);
    orig(c);
    memcpy(&g_mem[obj + 0x7c], &x, 4); memcpy(&g_mem[obj + 0x80], &y, 4);
}
/* helpers "30 / taxa * x": a taxa lida do jogo passa a ser a da logica no quadro atual
 * (o campo fica em 20/30/40 tambem nas cutscenes, que andam a 60) */
uint32_t mgs3_tk_rate(uint32_t orig) {
    if (passos() == 60 || !aj_int("tick_fix", 1)) return orig;
    return tk_bits(300.0f / tk_tbf());
}
/* contador de vsync do relogio do jogo: anda na taxa da logica, mas e convertido para segundos
 * como se fosse 60 Hz. O incremento volta para unidades de 60 Hz (com resto, para 40 e 120). */
uint32_t mgs3_tk_vsync(uint32_t n) {
    static uint32_t resto;
    int t = tk_tb(); if (t == 5) return n;
    uint32_t a = n * (uint32_t)t + resto;
    resto = a % 5;
    return a / 5;
}
uint32_t mgs3_game_fps(uint32_t orig) {
    if (passos() == 60 || em_cutscene()) return orig;
    return (uint32_t)passos();
}
/* a global da timebase (0x118d224 na lib, base 0x2000000) so e reescrita pelo jogo em
 * alguns pontos: atualizada aqui a cada quadro */
static void timebase_quadro(void) {
    static int antes = -1;
    static unsigned quadro;
    if (!g_mem) return;
    int cut = g_cut = le_cutscene();
    uint32_t t = timebase_de(cut, quadro++);
    g_tb = t;
    *(volatile uint32_t *)(g_mem + 0x0318d224u) = t;
    if (cut != antes) {
        antes = cut;
        rt_log("true%d: %s", passos(), cut ? "cutscene/menu (60)" : "gameplay");
    }
}
/* O jogo gira a camera um tanto fixo por passo: fora de 60 passos, corrige a inclinacao do
 * analogico. A parte acima da zona morta e multiplicada por 60/passos (limite: inclinacao total,
 * entao abaixo de 60 o giro maximo continua mais lento). */
#define ZONA_MORTA 0.24f
static void escala_stick(float *x, float *y, float f) {
    float m = sqrtf(*x * *x + *y * *y);
    if (m <= ZONA_MORTA) return;
    float novo = ZONA_MORTA + (m - ZONA_MORTA) * f;
    if (novo > 1.0f) novo = m > 1.0f ? m : 1.0f;
    *x *= novo / m; *y *= novo / m;
}
/* chamado por DeviceState.setState (toque e controle fisico). O analogico esquerdo so e
 * ajustado mirando em primeira pessoa (flag de MedidorFps.estadoJogo); andando nao muda. */
void mgs3_sticks(float *lx, float *ly, float *rx, float *ry) {
    if (passos() == 60 || em_cutscene()) return;
    float f = 60.0f / (float)passos();
    escala_stick(rx, ry, f);
    if (g_mem && g_mem[0x0306d89cu] == 1) escala_stick(lx, ly, f);
}
uint32_t mgs3_target_fps_bits(uint32_t orig) {
    if (passos() == 60) return orig;
    float f = (float)passos();
    uint32_t bits;
    memcpy(&bits, &f, 4);
    return bits;
}

/* MGSHDFix (mgs3_fix_camera_offset): o calculo de viewport da HD Collection poe a imagem alta
 * demais e corta a parte de baixo das cutscenes. Ajusta o deslocamento Y somente nelas.
 * cutscene_y = milesimos subtraidos (133 = valor do MGSHDFix; 0 desliga). */
/* >0 enquanto a superficie da agua monta a propria projecao: la o deslocamento Y e ZERO, inclusive
 * o do proprio jogo (MGSHDFix, water_reflections.cpp). Sem isso o reflexo quebra nas cutscenes em
 * tela cheia; nas com faixas o deslocamento ja e zero. */
__thread int mgs3_sem_cut_y;
uint32_t mgs3_cutscene_y(uint32_t bits) {
    if (mgs3_sem_cut_y > 0) return 0; /* 0.0f */
    static int v = -1;
    if (v < 0) v = aj_int("cutscene_y", 133);
    if (!v || !g_mem || g_mem[0x0306d8b4u] != 1) return bits;
    float y;
    memcpy(&y, &bits, 4);
    y -= v == 133 ? 0.132548f : v / 1000.0f;
    memcpy(&bits, &y, 4);
    static int avisou;
    if (!avisou) { avisou = 1; rt_log("cutscene_y: enquadramento de cutscene ajustado (%d)", v); }
    return bits;
}
