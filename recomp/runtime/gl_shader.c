/* GLSL de desktop (o que a camada D3D9->GL da TransGaming gera: "#version 450",
 * ou 1xx/3xx) -> GLSL ES 3.20 da Adreno. Reescrita de texto:
 *   - #version N [core|compatibility]  ->  #version 320 es + precisoes
 *   - #extension de desktop: removidas (as do GLES que a Adreno tem ficam)
 *   - texture2D/texture2DLod/shadow2D/... -> texture/textureLod/...
 *   - gl_FragColor / gl_FragData[n] (compatibilidade) -> saidas declaradas
 *   - noperspective -> removido (so com extensao NV no GLES)
 * Os fontes originais e traduzidos das primeiras N compilacoes com erro vao
 * para o log e para /sdcard/Android/data/<pacote>/files/ (medicao). */
#ifndef _WIN32
#include "gl_ponte.h"
#include <EGL/egl.h>

#include <string.h>
#include <stdlib.h>
#include <stdio.h>
#include <ctype.h>

typedef struct { char *p; size_t n, cap; } Buf;
static void bput(Buf *b, const char *s, size_t n) {
    if (b->n + n + 1 > b->cap) { b->cap = (b->n + n + 1) * 2; b->p = realloc(b->p, b->cap); }
    memcpy(b->p + b->n, s, n); b->n += n; b->p[b->n] = 0;
}
static void bputs(Buf *b, const char *s) { bput(b, s, strlen(s)); }

static int eh_id(char ch) { return isalnum((unsigned char)ch) || ch == '_'; }

/* troca identificadores inteiros (nao pedaco de outro nome) */
static char *troca_ids(const char *src, const char *const (*pares)[2], int np) {
    Buf b = {0};
    const char *s = src;
    while (*s) {
        if (eh_id(*s) && (s == src || !eh_id(s[-1]))) {
            const char *e = s; while (eh_id(*e)) e++;
            size_t n = (size_t)(e - s);
            int achou = 0;
            for (int k = 0; k < np; k++)
                if (strlen(pares[k][0]) == n && !memcmp(s, pares[k][0], n)) { bputs(&b, pares[k][1]); achou = 1; break; }
            if (!achou) bput(&b, s, n);
            s = e;
        } else { bput(&b, s, 1); s++; }
    }
    if (!b.p) { b.p = malloc(1); b.p[0] = 0; }
    return b.p;
}

static const char *const IDS[][2] = {
    { "texture2D", "texture" }, { "texture2DLod", "textureLod" }, { "texture2DProj", "textureProj" },
    { "texture2DProjLod", "textureProjLod" }, { "texture2DGrad", "textureGrad" }, { "texture2DGradARB", "textureGrad" },
    { "texture2DLodARB", "textureLod" }, { "texture2DProjLodARB", "textureProjLod" },
    { "texture3D", "texture" }, { "texture3DLod", "textureLod" }, { "texture3DProj", "textureProj" },
    { "textureCube", "texture" }, { "textureCubeLod", "textureLod" }, { "textureCubeLodARB", "textureLod" },
    { "textureCubeGradARB", "textureGrad" },
    { "shadow2D", "texture" }, { "shadow2DProj", "textureProj" }, { "shadow2DLod", "textureLod" },
    { "noperspective", "" },
    { "gl_FragColor", "tg_FragColor" }, { "gl_FragData", "tg_FragData" },
};

/* a linha [s, s+n) ja apareceu inteira (como linha) em ja? */
static int linha_repetida(const char *ja, const char *s, size_t n) {
    const char *t = s, *fim = s + n;
    while (t < fim && (*t == ' ' || *t == '\t')) t++;
    while (fim > t && (fim[-1] == '\n' || fim[-1] == '\r' || fim[-1] == ' ' || fim[-1] == '\t')) fim--;
    size_t m = (size_t)(fim - t);
    if (!m) return 0;
    for (const char *p = ja; p; p = strchr(p, '\n')) {
        if (*p == '\n') p++;
        const char *q = p; while (*q == ' ' || *q == '\t') q++;
        if (!strncmp(q, t, m) && (q[m] == '\n' || q[m] == '\r' || q[m] == 0)) return 1;
    }
    return 0;
}

char *glsl_para_es(const char *src, GLenum tipo) {
    Buf cab = {0}, corpo = {0};
    bputs(&cab, "#version 320 es\n");
    /* a camada costuma definir as proprias saidas (#define gl_FragData TG_fragData) */
    int usa_fragcolor = strstr(src, "gl_FragColor") != NULL && !strstr(src, "#define gl_FragColor");
    int usa_fragdata = strstr(src, "gl_FragData") != NULL && !strstr(src, "#define gl_FragData");
    /* linha a linha: #version e #extension */
    const char *s = src;
    while (*s) {
        const char *e = strchr(s, '\n'); size_t n = e ? (size_t)(e - s) + 1 : strlen(s);
        const char *t = s; while (*t == ' ' || *t == '\t') t++;
        if (!strncmp(t, "#version", 8)) { /* descartada */ }
        else if (!strncmp(t, "#extension", 10)) {
            if ((strstr(t, "GL_EXT_") || strstr(t, "GL_OES_") || strstr(t, "GL_KHR_")) && !strstr(t, "GL_EXT_draw_buffers"))
                if (strstr(t, "GL_OES_EGL_image_external") && !strstr(t, "_essl3")) bputs(&cab, "#extension GL_OES_EGL_image_external_essl3 : enable\n"); else bput(&cab, s, n);   /* draw_buffers e nucleo no ES 3 */
        } else if ((!strncmp(t, "in ", 3) || !strncmp(t, "out ", 4) || !strncmp(t, "uniform ", 8)) &&
                   corpo.p && strstr(corpo.p, "\n") && n > 1 && linha_repetida(corpo.p, s, n)) {
            /* a camada as vezes declara a mesma entrada duas vezes ("in vec4 gen0;");
             * o compilador da NVIDIA aceita, o da Adreno nao */
        } else bput(&corpo, s, n);
        s += n;
    }
    /* mediump=1 em mgs3_ajustes.txt: o fragment shader usa FP16 por padrao (ALU ate ~2x mais
     * rapida na Adreno 6xx). Sem o ajuste, tudo em highp como antes. Vertex fica sempre em highp
     * (posicao/skinning). Entradas/saidas e samplers continuam highp (declarados abaixo). */
    {
        extern int aj_int(const char *chave, int padrao);
        static int mp = -1;
        if (mp < 0) { mp = aj_int("mediump", 0); rt_log("shader: precisao padrao do fragment = %s", mp ? "mediump" : "highp"); }
        if (tipo == GL_FRAGMENT_SHADER && mp) bputs(&cab, "precision mediump float;\nprecision mediump int;\n");
        else bputs(&cab, "precision highp float;\nprecision highp int;\n");
    }
    bputs(&cab, "precision highp sampler2D;\nprecision highp samplerCube;\nprecision highp sampler3D;\n"
                "precision highp sampler2DShadow;\nprecision highp sampler2DArray;\nprecision highp samplerCubeShadow;\n"
                "precision highp isampler2D;\nprecision highp usampler2D;\n");
    if (tipo == GL_FRAGMENT_SHADER) {
        if (usa_fragcolor) bputs(&cab, "layout(location = 0) out highp vec4 tg_FragColor;\n");
        if (usa_fragdata) bputs(&cab, "layout(location = 0) out highp vec4 tg_FragData[4];\n");
    }
    char *c2 = troca_ids(corpo.p ? corpo.p : "", IDS, (int)(sizeof IDS / sizeof IDS[0]));
    if (tipo == GL_VERTEX_SHADER) {
        /* A camada supoe vertex_attribN no local N (o compilador da NVIDIA atribui
         * assim); a Adreno atribui em outra ordem e a posicao trocava de lugar com
         * a coordenada de textura. Local explicito: "in vec4 vertex_attribN;" ->
         * "layout(location = N) in vec4 vertex_attribN;" */
        Buf b2 = {0};
        const char *p = c2;
        while (*p) {
            const char *e = strchr(p, '\n'); size_t n = e ? (size_t)(e - p) + 1 : strlen(p);
            const char *t = p; while (*t == ' ' || *t == '\t') t++;
            const char *v = strstr(t, "vertex_attrib");
            int num = -1;
            if (!strncmp(t, "in ", 3) && v && v < p + n && isdigit((unsigned char)v[13])) num = atoi(v + 13);
            extern int aj_int(const char *chave, int padrao);
            if (num >= 0 && !strstr(t, "layout") && aj_int("attrib_loc", 1)) {
                char pre[40]; snprintf(pre, sizeof pre, "layout(location = %d) ", num);
                bputs(&b2, pre);
            }
            bput(&b2, p, n);
            p += n;
        }
        free(c2);
        c2 = b2.p ? b2.p : calloc(1, 1);
    }
    bputs(&cab, c2);
    free(c2); free(corpo.p);
    return cab.p;
}

/* ---- ponte de glShaderSource / diagnostico -------------------------------- */
#ifdef MGS3_DEPURA
static int n_amostra;
#endif
static char *ultrawide_vs(char *src) {
    extern int aj_int(const char *chave, int padrao);
    int t43 = aj_int("tela43", 0);
    if (!t43 && (!aj_int("ultrawide", 0) || !aj_int("uw_vs", 1))) return src;
    EGLDisplay dp = eglGetCurrentDisplay();
    EGLSurface sf = eglGetCurrentSurface(EGL_DRAW);
    EGLint sw = aj_int("display_w", 0), sh = aj_int("display_h", 0);
    if ((sw <= 0 || sh <= 0) && dp != EGL_NO_DISPLAY && sf != EGL_NO_SURFACE) {
        eglQuerySurface(dp, sf, EGL_WIDTH, &sw);
        eglQuerySurface(dp, sf, EGL_HEIGHT, &sh);
    }
    if (sw < sh) { EGLint t = sw; sw = sh; sh = t; }
    if (sw <= 0 || sh <= 0) return src;
    float aspect = (float)sw / (float)sh;
    if (t43) aspect = 4.0f / 3.0f;   /* a imagem 16:9 vai para um retangulo 4:3: alarga o 3D (corta os lados) */
    else if (aspect <= 1.80f) return src;
    float k = (16.0f / 9.0f) / aspect;
    static int logged;
    if (!logged) { logged = 1; rt_log("ultrawide VS: %dx%d aspect=%.3f scale_x=%.4f", sw, sh, aspect, k); }
    /* 3D (w != 1): estreita tudo. HUD/menus (w == 1): estreita so os vertices dentro da tela; os quads de
     * tela cheia (pos-processamento, fades, videos) tem os cantos em |x| = 1 ou um pouco para dentro (0,99375) e ficam como estao. */
    char inj[512];
    snprintf(inj, sizeof inj, " if (gl_Position.w > 0.1 && abs(gl_Position.w - 1.0) > 0.0001) gl_Position.x *= %.5f;"
             " else if (abs(gl_Position.w - 1.0) <= 0.0001 && abs(gl_Position.x) < 0.98) gl_Position.x *= %.5f;"
             /* quads de filtro um pouco para dentro da borda: encosta na borda (sem faixa verde). */
             " else if (abs(gl_Position.w - 1.0) <= 0.0001 && abs(gl_Position.x) < 1.0) gl_Position.x = sign(gl_Position.x);", k, t43 ? 1.0f : k);
    Buf out = {0};
    const char *q = src;
    while (*q) {
        const char *hit = strstr(q, "gl_Position.xzw = ");
        if (!hit) { bputs(&out, q); break; }
        const char *semi = strchr(hit, ';');
        if (!semi) { bputs(&out, q); break; }
        bput(&out, q, (size_t)(semi + 1 - q));
        bputs(&out, inj);
        { static int n; if (n++ < 5) rt_log("ultrawide VS: shader %d corrigido", n); }
        q = semi + 1;
    }
    free(src);
    return out.p ? out.p : calloc(1, 1);
}

void gl_shader_fonte(GLuint sh, GLsizei n, const GLchar *const *v, const GLint *lens) {
    extern int aj_int(const char *chave, int padrao);
    Buf b = {0};
    for (GLsizei i = 0; i < n; i++) {
        if (lens && lens[i] >= 0) bput(&b, v[i], (size_t)lens[i]); else bputs(&b, v[i]);
    }
    if (!b.p) bputs(&b, "");
    GLint tipo = 0; glGetShaderiv(sh, GL_SHADER_TYPE, &tipo);
    char *es = glsl_para_es(b.p, (GLenum)tipo);
    if (aj_int("shader_clamp", 1))   /* teste da camera do codec: 0 = numeros originais */
        for (char *q = es; (q = strstr(q, "10000000.0")); ) { memcpy(q, "    1000.0", 10); q += 10; }
    if (aj_int("shader_clamp", 1))   /* teste da camera do codec: 0 = numeros originais */
        for (char *q = es; (q = strstr(q, "-100000.0")); ) { memcpy(q, "    -16.0", 9); q += 9; }
    if (tipo == GL_VERTEX_SHADER) es = ultrawide_vs(es);
#ifdef MGS3_DEPURA
    int k = __atomic_fetch_add(&n_amostra, 1, __ATOMIC_RELAXED);
    if (k < 30) {
        char nome[160]; snprintf(nome, sizeof nome, "/sdcard/Android/data/jp.konami.mgs3hd.shield/files/shader_%03d_%s.txt", k, tipo == GL_FRAGMENT_SHADER ? "fs" : "vs");
        FILE *f = fopen(nome, "wb");
        if (f) { fputs(b.p, f); fputs("\n/* ======== traduzido ======== */\n", f); fputs(es, f); fclose(f); }
    }
#endif
    { void gpc_shader_fonte(GLuint, const char *); gpc_shader_fonte(sh, es); }   /* chave do cache de programas (gl_cache.c) */
    const GLchar *um = es;
    glShaderSource(sh, 1, &um, NULL);
    free(es); free(b.p);
}
#endif
