#define GPC_TESTE 1
#include <stdio.h>
#include <stdarg.h>
#include "../runtime/gl_cache.c"
/* --- mocks --- */
void rt_log(const char *f, ...) { va_list a; va_start(a,f); printf("  [log] "); vprintf(f,a); printf("\n"); va_end(a); }
int aj_int(const char *k, int d) { return d; }
static int links, binloads, fail_next_binary, bin_ok[100];
static char fakebin[64]; static GLenum fakefmt = 0x1234;
const GLubyte *glGetString(GLenum n) { return (const GLubyte*)"Adreno (TM) 618"; }
void glLinkProgram(GLuint p) { links++; bin_ok[p]=1; }
void glProgramParameteri(GLuint p, GLenum n, GLint v) {}
void glGetProgramiv(GLuint p, GLenum n, GLint *o) { if(n==GL_LINK_STATUS) *o = bin_ok[p]; else if(n==GL_PROGRAM_BINARY_LENGTH) *o = 40; }
void glGetProgramBinary(GLuint p, GLsizei b, GLsizei *l, GLenum *f, void *d) { memset(d, 0xAB, 40); *l=40; *f=fakefmt; }
void glProgramBinary(GLuint p, GLenum f, const void *d, GLsizei l) { binloads++; bin_ok[p] = !fail_next_binary && f==fakefmt && l==40; }
GLenum glGetError(void) { return GL_NO_ERROR; }
int main(void) {
    system("rm -rf " DIR_CACHE " 2>/dev/null; mkdir -p /data/user/0/jp.konami.mgs3hd.shield/files");
    /* sessao 1: programa 5 = shaders 1,2 */
    gpc_shader_fonte(1,"vs A"); gpc_shader_fonte(2,"fs B");
    gpc_attach(5,1); gpc_attach(5,2); gpc_bind_attr(5,0,"pos"); 
    gpc_link(5); printf("s1 link#1: links=%d binloads=%d\n",links,binloads);
    /* mesmo conteudo em outros ids (nova execucao) -> acerto */
    gpc_delete_program(5); memset(bin_ok,0,sizeof bin_ok);
    gpc_shader_fonte(11,"vs A"); gpc_shader_fonte(12,"fs B");
    gpc_attach(7,12); gpc_attach(7,11); gpc_bind_attr(7,0,"pos");   /* ordem de attach diferente */
    gpc_link(7); printf("s2 same content: links=%d binloads=%d (esperado links=1 binloads=1)\n",links,binloads);
    /* binding diferente -> chave diferente -> miss */
    gpc_attach(8,11); gpc_attach(8,12); gpc_bind_attr(8,1,"pos");
    gpc_link(8); printf("diff bind: links=%d binloads=%d (esperado links=2 binloads=1)\n",links,binloads);
    /* fonte diferente -> miss */
    gpc_shader_fonte(13,"fs C"); gpc_attach(9,11); gpc_attach(9,13); gpc_bind_attr(9,0,"pos");
    gpc_link(9); printf("diff src: links=%d (esperado 3)\n",links);
    /* binario recusado -> cai para link normal e remove o arquivo */
    fail_next_binary=1; gpc_attach(10,11); gpc_attach(10,12); gpc_bind_attr(10,0,"pos");
    gpc_link(10); printf("rejected: links=%d binloads=%d (esperado links=4 binloads=2)\n",links,binloads);
    fail_next_binary=0; gpc_attach(14,11); gpc_attach(14,12); gpc_bind_attr(14,0,"pos"); gpc_link(14);
    printf("re-saved then hit: links=%d binloads=%d (esperado links=4 binloads=3)\n",links,binloads);
    /* transform feedback -> sem cache; colisao de ids -> sem cache */
    gpc_attach(20,11); gpc_attach(20,12); gpc_tf(20); gpc_link(20); printf("tf: links=%d (esperado 5) binloads=%d\n",links,binloads);
    gpc_attach(21,11); gpc_attach(21,12); gpc_attach(21+N_TAB,11); gpc_link(21); printf("collision: links=%d (esperado 6)\n",links);
    /* driver diferente nao reaproveita */
    return 0;
}
