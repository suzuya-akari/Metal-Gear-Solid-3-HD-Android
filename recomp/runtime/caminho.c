/* Caminhos do jogo sem diferenciar maiusculas de minusculas.
 *
 * O MGS3 foi feito para o SHIELD, cujo armazenamento nao diferencia maiusculas: ele pede
 * "$/enginesupport/fonts/console.cfon" e o arquivo extraido da OBB e
 * "EngineSupport/Fonts/console.cfon". No S25+ o /sdcard tambem nao diferencia e funciona;
 * no Redmi 13C (Helio G85, Android 15) diferencia, e o fopen devolvia NULL -> o jogo usava o
 * ponteiro nulo e caia (SIGSEGV no endereco 0 da memoria do jogo).
 *
 * rt_caminho: se o caminho pedido existe, devolve ele mesmo (caso comum: um access()).
 * Senao resolve componente a componente procurando o nome no diretorio com strcasecmp;
 * o que nao existir fica como foi pedido (criar arquivo novo continua funcionando).
 * Resultados (achados e nao achados) vao para um cache, revalidado antes de usar. */
#ifndef _WIN32
#include "runtime.h"
#include <ctype.h>
#include <dirent.h>
#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <strings.h>
#include <sys/stat.h>
#include <unistd.h>

#define CACHE 4096
static struct { char *pedido, *achado; int inteiro; } cache[CACHE];
static pthread_mutex_t trava_cache = PTHREAD_MUTEX_INITIALIZER;
static unsigned n_resolvidos;

static unsigned hash(const char *s) { unsigned h = 2166136261u; while (*s) h = (h ^ (unsigned char)*s++) * 16777619u; return h; }
static unsigned hash_min(const char *s, size_t n) {
    unsigned h = 2166136261u;
    for (size_t i = 0; i < n; i++) h = (h ^ (unsigned char)tolower((unsigned char)s[i])) * 16777619u;
    return h;
}

static int existe(const char *p) { struct stat st; return lstat(p, &st) == 0; }

/* ---- listagem de pasta em cache ---------------------------------------------
 * O jogo procura cada arquivo primeiro em .../_bp/ (substituicoes da Bluepoint) e quase
 * nunca acha. Antes, cada nome diferente que faltava relia a pasta inteira pelo FUSE do
 * /sdcard: textures/flatlist/_win tem 15.246 arquivos, us/vox 2.141 (as vozes do codec),
 * dezenas de ms por busca no meio do jogo. Agora cada pasta e lida uma vez e vira uma
 * tabela (nome sem caixa -> nome real). Quando o jogo cria/renomeia/apaga algo
 * (rt_caminho_mudou: saves), as listagens ficam velhas e sao relidas so se uma busca falhar. */
typedef struct { char *cam; unsigned ger; int n; char **nomes; int *tab; unsigned mascara; } Pasta;
#define PASTAS 2048
static Pasta *pastas[PASTAS];
static unsigned ger_atual = 1;
extern volatile long long g_est[12];   /* [10]: pastas lidas (gl_manual.c) */

/* Falhas de abertura que valem log: ignora o ruido esperado (_bp = substituicoes da Bluepoint que quase
 * nunca existem; forge_bc = cache de shader do primeiro uso) e deixa 300 vagas. Antes o limite era 40
 * falhas no total e o cache de shader gastava todas no arranque, escondendo os arquivos de jogo. */
int rt_falha_vale(const char *p) {
    static int n;
    if (!p || strstr(p, "/_bp/") || strstr(p, "forge_bc") || strstr(p, "mgs3_progcache")) return 0;
    return __atomic_fetch_add(&n, 1, __ATOMIC_RELAXED) < 300;
}

void rt_caminho_mudou(void) { __atomic_add_fetch(&ger_atual, 1, __ATOMIC_RELAXED); }

static void pasta_solta(Pasta *p) {
    if (!p) return;
    for (int i = 0; i < p->n; i++) free(p->nomes[i]);
    free(p->nomes); free(p->tab); free(p->cam); free(p);
}
static Pasta *pasta_le(const char *cam) {
    DIR *d = opendir(*cam ? cam : "/");
    if (!d) return NULL;
    Pasta *p = calloc(1, sizeof *p);
    p->cam = strdup(cam);
    p->ger = __atomic_load_n(&ger_atual, __ATOMIC_RELAXED);
    int cap = 64;
    p->nomes = malloc(sizeof(char *) * (size_t)cap);
    struct dirent *e;
    while ((e = readdir(d))) {
        if (p->n == cap) { cap *= 2; p->nomes = realloc(p->nomes, sizeof(char *) * (size_t)cap); }
        p->nomes[p->n++] = strdup(e->d_name);
    }
    closedir(d);
    unsigned t = 16; while (t < (unsigned)p->n * 2) t <<= 1;
    p->mascara = t - 1;
    p->tab = malloc(sizeof(int) * t);
    for (unsigned i = 0; i < t; i++) p->tab[i] = -1;
    for (int i = 0; i < p->n; i++) {
        unsigned h = hash_min(p->nomes[i], strlen(p->nomes[i])) & p->mascara;
        while (p->tab[h] >= 0) h = (h + 1) & p->mascara;
        p->tab[h] = i;
    }
    g_est[10]++;
    return p;
}
static const char *pasta_acha(const Pasta *p, const char *nome, size_t n) {
    unsigned h = hash_min(nome, n) & p->mascara;
    for (; p->tab[h] >= 0; h = (h + 1) & p->mascara) {
        const char *s = p->nomes[p->tab[h]];
        if (strlen(s) == n && !strncasecmp(s, nome, n)) return s;
    }
    return NULL;
}
/* nome real de 'comp' dentro da pasta 'cam' (sem diferenciar caixa) em out; 1 = achou */
static pthread_mutex_t trava_pastas = PTHREAD_MUTEX_INITIALIZER;
static int procura_na_pasta(const char *cam, const char *comp, size_t lc, char *out) {
    pthread_mutex_lock(&trava_pastas);
    unsigned h = hash(cam) & (PASTAS - 1), k = h;
    Pasta *p = NULL;
    for (unsigned t = 0; t < PASTAS; t++, k = (k + 1) & (PASTAS - 1)) {
        if (!pastas[k] || !strcmp(pastas[k]->cam, cam)) { p = pastas[k]; break; }
    }
    if (!p) { p = pasta_le(cam); if (p) { if (pastas[k]) pasta_solta(pastas[k]); pastas[k] = p; } }
    const char *s = p ? pasta_acha(p, comp, lc) : NULL;
    if (!s && p && p->ger != __atomic_load_n(&ger_atual, __ATOMIC_RELAXED)) {   /* velha: o jogo criou algo */
        Pasta *q = pasta_le(cam);
        if (q) { pasta_solta(p); pastas[k] = p = q; s = pasta_acha(p, comp, lc); }
    }
    if (s) memcpy(out, s, lc + 1);
    pthread_mutex_unlock(&trava_pastas);
    return s != NULL;
}

/* resolve p em out (tam n); 1 = achou o caminho inteiro (com outra caixa) */
static int resolve(const char *p, char *out, size_t n) {
    size_t lo = 0;
    out[0] = 0;
    const char *s = p;
    int inteiro = 1;
    while (*s) {
        while (*s == '/') s++;
        if (!*s) break;
        const char *fim = strchr(s, '/');
        size_t lc = fim ? (size_t)(fim - s) : strlen(s);
        char comp[256];
        if (lc >= sizeof comp || lo + lc + 2 >= n) return 0;
        memcpy(comp, s, lc); comp[lc] = 0;
        out[lo] = '/'; memcpy(out + lo + 1, comp, lc + 1);
        if (!inteiro || !existe(out)) {
            int achou = 0;
            if (inteiro) {
                out[lo] = 0;
                achou = procura_na_pasta(out, comp, lc, out + lo + 1);
                out[lo] = '/';
                if (!achou) memcpy(out + lo + 1, comp, lc + 1);
            }
            if (!achou) inteiro = 0;          /* o resto fica como foi pedido */
        }
        lo += lc + 1;
        s += lc;
    }
    if (!lo) { out[0] = '/'; out[1] = 0; }
    return inteiro;
}

static int read_loc_lang(char *out, size_t n) {
    FILE *f = fopen("/storage/emulated/0/Android/data/jp.konami.mgs3hd.shield/files/mgs3_ajustes.txt", "r");
    if (!f) return 0;
    char line[256];
    int ok = 0;
    while (fgets(line, sizeof line, f)) {
        if (!strncmp(line, "loc_lang=", 9)) {
            char *v = line + 9;
            size_t len = strcspn(v, "\r\n \t");
            if (len > 0 && len < n &&
                !(len == 3 && !strncmp(v, "off", 3)) &&
                !(len == 7 && !strncmp(v, "default", 7)) &&
                !memchr(v, '/', len) && !memchr(v, '\\', len) && !strstr(v, "..")) {
                memcpy(out, v, len);
                out[len] = 0;
                ok = 1;
            }
            break;
        }
    }
    fclose(f);
    return ok;
}

static const char *try_override(const char *root, const char *rel, char *buf, size_t n, const char *label, int *n_log) {
    char mp[1024], mr[1024];
    int mlen = snprintf(mp, sizeof mp, "%s/%s", root, rel);
    if (mlen <= 0 || (size_t)mlen >= n || (size_t)mlen >= sizeof mp) return NULL;
    if (existe(mp)) {
        strcpy(buf, mp);
        if (*n_log < 30) { (*n_log)++; rt_log("%s: %s", label, rel); }
        return buf;
    }
    if (resolve(mp, mr, sizeof mr) && strlen(mr) < n && existe(mr)) {
        strcpy(buf, mr);
        if (*n_log < 30) { (*n_log)++; rt_log("%s (ci): %s", label, rel); }
        return buf;
    }
    return NULL;
}

/* "mods_enabled=0" no mgs3_ajustes.txt desliga a pasta files/mods/ inteira */
static int mods_ligados(const char *cfg) {
    FILE *f = fopen(cfg, "r");
    if (!f) return 1;
    char line[256];
    int ligado = 1;
    while (fgets(line, sizeof line, f))
        if (!strncmp(line, "mods_enabled=", 13)) { ligado = line[13] != '0'; break; }
    fclose(f);
    return ligado;
}

/* arquivos do pacote de idioma (files/loc/<lang>/) e dos mods (files/mods/) no lugar dos
 * originais, sem tocar neles: desativar ou apagar o mod volta ao original. Idioma tem prioridade. */
static void inicia_override(char *loc_dir, size_t nl, int *has_loc, int *has_mods, const char *base) {
    char lang[32], cfg[200], mods[200];
    if (read_loc_lang(lang, sizeof lang)) {
        int l = snprintf(loc_dir, nl, "%s/loc/%s", base, lang);
        if (l > 0 && (size_t)l < nl && existe(loc_dir)) { *has_loc = 1; rt_log("LOC: active language pack '%s'", lang); }
    }
    snprintf(cfg, sizeof cfg, "%s/mgs3_ajustes.txt", base);
    snprintf(mods, sizeof mods, "%s/mods", base);
    if (existe(mods) && mods_ligados(cfg)) { *has_mods = 1; rt_log("MOD: overrides de files/mods/ ligados"); }
}

static pthread_once_t uma_override = PTHREAD_ONCE_INIT;
static int tem_loc, tem_mods;
static char dir_loc[160];
#define BASE_ARQ "/storage/emulated/0/Android/data/jp.konami.mgs3hd.shield/files"
static void prepara_override(void) { inicia_override(dir_loc, sizeof dir_loc, &tem_loc, &tem_mods, BASE_ARQ); }

static const char *arquivo_override(const char *p, char *buf, size_t n) {
    static int n_log_loc, n_log_mod;
    pthread_once(&uma_override, prepara_override);
    if (!tem_loc && !tem_mods) return NULL;
    const char *tag = strstr(p, "/jp.konami.mgs3hd.shield/files/");
    if (!tag) return NULL;
    const char *rel = tag + 31;
    if (!*rel || !strncmp(rel, "mods/", 5) || !strncmp(rel, "mods_off/", 9) || !strncmp(rel, "loc/", 4) ||
        !strncmp(rel, "saveData/", 9) || !strncmp(rel, "mgs3_", 5) || !strncmp(rel, "ram_dumps/", 10) ||
        !strncmp(rel, "shader_", 7) || !strncmp(rel, "prog_", 5))
        return NULL;
    if (tem_loc) { const char *m = try_override(dir_loc, rel, buf, n, "LOC", &n_log_loc); if (m) return m; }
    if (tem_mods) return try_override(BASE_ARQ "/mods", rel, buf, n, "MOD", &n_log_mod);
    return NULL;
}

const char *rt_caminho(const char *p, char *buf, size_t n) {
    if (!p || p[0] != '/') return p;
    { const char *m = arquivo_override(p, buf, n); if (m) return m; }
    if (existe(p)) return p;
    unsigned h = hash(p) & (CACHE - 1);
    char r[1024];
    int achou = -1;
    pthread_mutex_lock(&trava_cache);
    if (cache[h].pedido && !strcmp(cache[h].pedido, p) && strlen(cache[h].achado) < sizeof r) {
        strcpy(r, cache[h].achado);
        achou = cache[h].inteiro;
    }
    pthread_mutex_unlock(&trava_cache);
    if (achou == 1 && !existe(r)) achou = -1;          /* sumiu desde entao: resolve de novo */
    if (achou < 0) {
        achou = resolve(p, r, sizeof r);
        pthread_mutex_lock(&trava_cache);
        free(cache[h].pedido); free(cache[h].achado);
        cache[h].pedido = strdup(p); cache[h].achado = strdup(r); cache[h].inteiro = achou;
        if (achou && n_resolvidos++ < 20) rt_log("caminho sem diferenciar maiusculas: %s -> %s", p, r);
        else if (!achou && !existe(r) && rt_falha_vale(p)) rt_log("caminho NAO resolvido: %s (parcial: %s)", p, r);
        pthread_mutex_unlock(&trava_cache);
    }
    /* achado: o caminho real; nao achado: os diretorios que existem com a caixa certa (criar) */
    if (strcmp(r, p) && strlen(r) < n) { strcpy(buf, r); return buf; }
    return p;
}
#endif
