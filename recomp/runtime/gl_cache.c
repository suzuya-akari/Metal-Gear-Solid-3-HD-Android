/* Cache em disco de programas GL compilados (glGetProgramBinary / glProgramBinary).
 *
 * O jogo (via a camada D3D9->GL) compila e liga centenas de programas a cada execucao; na Adreno
 * o trabalho caro e o glLinkProgram, e ele aparece como trancos na primeira vez que cada efeito
 * e usado. Aqui, cada link vira:
 *     chave = hash(fontes GLSL ES finais dos shaders anexados + bindings + driver)
 *     acerto: glProgramBinary do arquivo, sem recompilar;  erro: link normal e grava o binario.
 *
 * Seguranca: o binario so e aceito se o driver o liga (GL_LINK_STATUS); senao, link normal.
 * A chave inclui GL_RENDERER + GL_VERSION, entao outro driver/atualizacao nao reaproveita nada.
 * Programas com transform feedback, ou cujo estado nao deu para acompanhar, nao entram no cache.
 *
 * Ajuste (mgs3_ajustes.txt):  shader_cache=0 desliga (padrao 1).
 * Pasta: files/mgs3_progcache/ do app (apagar os dados do app limpa). */
#ifndef _WIN32
#include "gl_ponte.h"
#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include <unistd.h>
#include <sys/stat.h>

int aj_int(const char *chave, int padrao);

#define DIR_CACHE "/data/user/0/jp.konami.mgs3hd.shield/files/mgs3_progcache"
#define N_TAB  16384
#define MAX_SH 8
#define MAX_BIN (6u << 20)

typedef struct { uint32_t id; uint64_t h; } ShEnt;
typedef struct { uint32_t id; uint32_t n; uint32_t sh[MAX_SH]; uint64_t bind; int ruim; } PrEnt;
static ShEnt g_sh[N_TAB];
static PrEnt g_pr[N_TAB];
static pthread_mutex_t g_mx = PTHREAD_MUTEX_INITIALIZER;

static uint64_t fnv(uint64_t h, const void *p, size_t n) {
    const uint8_t *b = p;
    for (size_t i = 0; i < n; i++) { h ^= b[i]; h *= 0x100000001b3ULL; }
    return h;
}
#define FNV0 0xcbf29ce484222325ULL

static int ligado(void) { static int v = -1; if (v < 0) { v = aj_int("shader_cache", 1); rt_log("shader cache: %s", v ? "ligado" : "desligado"); } return v; }
static double agora_ms(void) { struct timespec t; clock_gettime(CLOCK_MONOTONIC, &t); return (double)t.tv_sec * 1e3 + (double)t.tv_nsec / 1e6; }

/* ---- acompanhamento do estado dos programas --------------------------------- */
void gpc_shader_fonte(GLuint sh, const char *es) {
    if (!ligado()) return;
    uint64_t h = fnv(FNV0, es, strlen(es));
    pthread_mutex_lock(&g_mx);
    ShEnt *e = &g_sh[sh % N_TAB]; e->id = sh; e->h = h;
    pthread_mutex_unlock(&g_mx);
}
static PrEnt *pr_acha(GLuint prog, int cria) {   /* chamar com g_mx travado */
    PrEnt *e = &g_pr[prog % N_TAB];
    if (e->id != prog) {
        if (!cria) return NULL;
        memset(e, 0, sizeof *e); e->id = prog;
    }
    return e;
}
void gpc_attach(GLuint prog, GLuint sh) {
    if (!ligado()) return;
    pthread_mutex_lock(&g_mx);
    PrEnt *e = pr_acha(prog, 1);
    int ja = 0; for (uint32_t i = 0; i < e->n; i++) if (e->sh[i] == sh) ja = 1;
    if (!ja) { if (e->n < MAX_SH) e->sh[e->n++] = sh; else e->ruim = 1; }
    pthread_mutex_unlock(&g_mx);
}
void gpc_detach(GLuint prog, GLuint sh) {
    if (!ligado()) return;
    pthread_mutex_lock(&g_mx);
    PrEnt *e = pr_acha(prog, 0);
    if (e) for (uint32_t i = 0; i < e->n; i++) if (e->sh[i] == sh) { e->sh[i] = e->sh[--e->n]; break; }
    pthread_mutex_unlock(&g_mx);
}
static void bind_mix(GLuint prog, uint32_t a, uint32_t b, const char *nome) {
    if (!ligado()) return;
    uint64_t h = fnv(FNV0, &a, 4); h = fnv(h, &b, 4); h = fnv(h, nome, strlen(nome));
    pthread_mutex_lock(&g_mx);
    PrEnt *e = pr_acha(prog, 1);
    e->bind = (e->bind ^ h) * 0x100000001b3ULL;
    pthread_mutex_unlock(&g_mx);
}
void gpc_bind_attr(GLuint prog, GLuint idx, const char *nome) { bind_mix(prog, 1, idx, nome); }
void gpc_bind_frag(GLuint prog, GLuint cor, GLuint indice, const char *nome) { bind_mix(prog, 2 + indice, cor, nome); }
void gpc_tf(GLuint prog) {
    if (!ligado()) return;
    pthread_mutex_lock(&g_mx); PrEnt *e = pr_acha(prog, 1); e->ruim = 1; pthread_mutex_unlock(&g_mx);
}
void gpc_delete_program(GLuint prog) {
    if (!ligado()) return;
    pthread_mutex_lock(&g_mx); PrEnt *e = pr_acha(prog, 0); if (e) memset(e, 0, sizeof *e); pthread_mutex_unlock(&g_mx);
}

/* ---- arquivo -------------------------------------------------------------- */
typedef struct { char magia[4]; uint32_t formato, tam; uint64_t driver; } Cab;

static uint64_t id_driver(void) {
    static uint64_t d;
    if (!d) {
        const char *r = (const char *)glGetString(GL_RENDERER), *v = (const char *)glGetString(GL_VERSION);
        d = fnv(FNV0, r ? r : "?", r ? strlen(r) : 1); d = fnv(d, v ? v : "?", v ? strlen(v) : 1);
        d = fnv(d, "mgs3pc1", 7);   /* versao do formato do cache: mude para invalidar tudo */
        if (!d) d = 1;
    }
    return d;
}
static int le_binario(const char *caminho, GLuint prog, uint64_t drv) {
    FILE *f = fopen(caminho, "rb"); if (!f) return 0;
    Cab cab; uint8_t *dado = NULL; int ok = 0;
    if (fread(&cab, sizeof cab, 1, f) == 1 && !memcmp(cab.magia, "MGPC", 4) && cab.driver == drv && cab.tam && cab.tam <= MAX_BIN) {
        dado = malloc(cab.tam);
        if (dado && fread(dado, 1, cab.tam, f) == cab.tam) {
            fgetc(f);
            if (feof(f)) {
                glProgramBinary(prog, cab.formato, dado, (GLsizei)cab.tam);
                GLint st = 0; glGetProgramiv(prog, GL_LINK_STATUS, &st); ok = st == GL_TRUE;
            }
        }
    }
    free(dado); fclose(f);
    while (glGetError() != GL_NO_ERROR) {}   /* um binario recusado nao pode virar erro para o jogo */
    if (!ok) unlink(caminho);
    return ok;
}
static void grava_binario(const char *caminho, GLuint prog, uint64_t drv) {
    GLint len = 0; glGetProgramiv(prog, GL_PROGRAM_BINARY_LENGTH, &len);
    if (len <= 0 || (uint32_t)len > MAX_BIN) { while (glGetError() != GL_NO_ERROR) {} return; }
    uint8_t *dado = malloc((size_t)len); if (!dado) return;
    GLsizei got = 0; GLenum fmt = 0;
    glGetProgramBinary(prog, len, &got, &fmt, dado);
    if (glGetError() == GL_NO_ERROR && got > 0) {
        char tmp[256]; snprintf(tmp, sizeof tmp, "%s.tmp%d", caminho, (int)getpid());
        FILE *f = fopen(tmp, "wb");
        if (f) {
            Cab cab = { {'M', 'G', 'P', 'C'}, fmt, (uint32_t)got, drv };
            int ok = fwrite(&cab, sizeof cab, 1, f) == 1 && fwrite(dado, 1, (size_t)got, f) == (size_t)got;
            ok = fclose(f) == 0 && ok;
            if (ok) rename(tmp, caminho); else unlink(tmp);
        }
    }
    while (glGetError() != GL_NO_ERROR) {}
    free(dado);
}

/* ---- o link ----------------------------------------------------------------- */
static int g_acertos, g_erros, g_sem; static double g_ms_acerto, g_ms_erro;
static void resumo(void) {
    int t = g_acertos + g_erros + g_sem;
    if (t == 1 || t % 25 == 0)
        rt_log("shader cache: %d links (%d do cache %.0f ms, %d novos %.0f ms, %d sem cache)", t, g_acertos, g_ms_acerto, g_erros, g_ms_erro, g_sem);
}
void gpc_link(GLuint prog) {
    if (!ligado()) { glLinkProgram(prog); return; }
    uint64_t hs[MAX_SH]; uint32_t n = 0; uint64_t bind = 0; int ok = 0;
    pthread_mutex_lock(&g_mx);
    PrEnt *e = pr_acha(prog, 0);
    if (e && !e->ruim && e->n >= 2 && e->n <= MAX_SH) {
        ok = 1; n = e->n; bind = e->bind;
        for (uint32_t i = 0; i < n && ok; i++) {
            ShEnt *s = &g_sh[e->sh[i] % N_TAB];
            if (s->id != e->sh[i]) ok = 0; else hs[i] = s->h;
        }
    }
    pthread_mutex_unlock(&g_mx);
    if (!ok) { glLinkProgram(prog); g_sem++; resumo(); return; }
    for (uint32_t i = 1; i < n; i++) { uint64_t v = hs[i]; uint32_t j = i; while (j && hs[j - 1] > v) { hs[j] = hs[j - 1]; j--; } hs[j] = v; }
    uint64_t drv = id_driver();
    uint64_t chave = fnv(FNV0, hs, n * sizeof hs[0]); chave = fnv(chave, &bind, 8); chave = fnv(chave, &drv, 8);
    static int mk; if (!mk) { mk = 1; mkdir(DIR_CACHE, 0700); }
    char caminho[256]; snprintf(caminho, sizeof caminho, DIR_CACHE "/%016llx.bin", (unsigned long long)chave);
    double t0 = agora_ms();
    if (le_binario(caminho, prog, drv)) { g_acertos++; g_ms_acerto += agora_ms() - t0; resumo(); return; }
    glProgramParameteri(prog, GL_PROGRAM_BINARY_RETRIEVABLE_HINT, GL_TRUE);
    glLinkProgram(prog);
    GLint st = 0; glGetProgramiv(prog, GL_LINK_STATUS, &st);
    if (st == GL_TRUE) grava_binario(caminho, prog, drv);
    g_erros++; g_ms_erro += agora_ms() - t0; resumo();
}

/* ---- pontes (no lugar das geradas em gl_auto.c) --------------------------------- */
#ifndef GPC_TESTE
void G_glAttachShader(CPU *c) { RT_PRIMEIRA("glAttachShader");
    static void (*p)(GLuint, GLuint); if (!p) p = gl_proc("glAttachShader");
    Args a = args_de(c); (void)a;
    GLuint a0 = (GLuint)arg32(&a);
    GLuint a1 = (GLuint)arg32(&a);
    p(a0, a1); gpc_attach(a0, a1);
}
void G_glDetachShader(CPU *c) { RT_PRIMEIRA("glDetachShader");
    static void (*p)(GLuint, GLuint); if (!p) p = gl_proc("glDetachShader");
    Args a = args_de(c); (void)a;
    GLuint a0 = (GLuint)arg32(&a);
    GLuint a1 = (GLuint)arg32(&a);
    p(a0, a1); gpc_detach(a0, a1);
}
void G_glBindAttribLocation(CPU *c) { RT_PRIMEIRA("glBindAttribLocation");
    static void (*p)(GLuint, GLuint, const GLchar *); if (!p) p = gl_proc("glBindAttribLocation");
    Args a = args_de(c); (void)a;
    GLuint a0 = (GLuint)arg32(&a);
    GLuint a1 = (GLuint)arg32(&a);
    const GLchar * a2 = (const GLchar *)G2H(arg32(&a));
    p(a0, a1, a2); gpc_bind_attr(a0, a1, a2);
}
void G_glBindFragDataLocationEXT(CPU *c) { RT_PRIMEIRA("glBindFragDataLocationEXT");
    static void (*p)(GLuint, GLuint, const GLchar *); if (!p) p = gl_proc("glBindFragDataLocationEXT");
    Args a = args_de(c); (void)a;
    GLuint a0 = (GLuint)arg32(&a);
    GLuint a1 = (GLuint)arg32(&a);
    const GLchar * a2 = (const GLchar *)G2H(arg32(&a));
    p(a0, a1, a2); gpc_bind_frag(a0, a1, 0, a2);
}
void G_glBindFragDataLocationIndexedEXT(CPU *c) { RT_PRIMEIRA("glBindFragDataLocationIndexedEXT");
    static void (*p)(GLuint, GLuint, GLuint, const GLchar *); if (!p) p = gl_proc("glBindFragDataLocationIndexedEXT");
    Args a = args_de(c); (void)a;
    GLuint a0 = (GLuint)arg32(&a);
    GLuint a1 = (GLuint)arg32(&a);
    GLuint a2 = (GLuint)arg32(&a);
    const GLchar * a3 = (const GLchar *)G2H(arg32(&a));
    p(a0, a1, a2, a3); gpc_bind_frag(a0, a1, a2, a3);
}
void G_glDeleteProgram(CPU *c) { RT_PRIMEIRA("glDeleteProgram");
    static void (*p)(GLuint); if (!p) p = gl_proc("glDeleteProgram");
    Args a = args_de(c); (void)a;
    GLuint a0 = (GLuint)arg32(&a);
    p(a0); gpc_delete_program(a0);
}
void G_glLinkProgram(CPU *c) { RT_PRIMEIRA("glLinkProgram");
    Args a = args_de(c); (void)a;
    GLuint a0 = (GLuint)arg32(&a);
    gpc_link(a0);
#ifdef MGS3_DEPURA
    {   /* medicao: erros de link */
        static int n_erros; GLint ok = 1; glGetProgramiv(a0, GL_LINK_STATUS, &ok);
        if (!ok && __atomic_fetch_add(&n_erros, 1, __ATOMIC_RELAXED) < 5) {
            char b[600]; GLsizei l = 0; glGetProgramInfoLog(a0, sizeof b, &l, b); rt_log("glLinkProgram %u falhou: %.500s", a0, b);
        }
    }
#endif
}
#endif /* GPC_TESTE */
#endif
