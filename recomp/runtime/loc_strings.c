#include "loc_strings.h"
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <pthread.h>

extern void rt_log(const char *fmt, ...);

static pthread_once_t g_once = PTHREAD_ONCE_INIT;
static uint8_t *g_buf = NULL;
static size_t g_buf_sz = 0;
static uint32_t g_count = 0;
static uint32_t g_mask = 0;
static const uint32_t *g_slots = NULL;
static const uint8_t *g_pool = NULL;
static size_t g_pool_sz = 0;
static int g_active = 0;

static uint32_t crc32_bytes(const uint8_t *data, size_t len) {
    uint32_t crc = 0xffffffffu;
    for (size_t i = 0; i < len; i++) {
        crc ^= data[i];
        for (int b = 0; b < 8; b++) {
            uint32_t mask = -(crc & 1u);
            crc = (crc >> 1) ^ (0xedb88320u & mask);
        }
    }
    return ~crc;
}

static int read_loc_lang(char *out, size_t n) {
    FILE *f = fopen("/storage/emulated/0/Android/data/jp.konami.mgs3hd.shield/files/mgs3_ajustes.txt", "r");
    if (!f) return 0;
    char line[256];
    int ok = 0;
    while (fgets(line, sizeof line, f)) {
        if (!strncmp(line, "loc_lang=", 9)) {
            char *v = line + 9;
            size_t l = strlen(v);
            while (l > 0 && (v[l - 1] == '\n' || v[l - 1] == '\r' || v[l - 1] == ' ' || v[l - 1] == '\t')) v[--l] = 0;
            if (l > 0 && l < n && strcmp(v, "off") != 0 && strcmp(v, "en") != 0 && strcmp(v, "default") != 0) {
                memcpy(out, v, l + 1);
                ok = 1;
            }
            break;
        }
    }
    fclose(f);
    return ok;
}

static void loc_init_impl(void) {
    char lang[32];
    if (!read_loc_lang(lang, sizeof lang)) return;
    char path[256];
    snprintf(path, sizeof path,
        "/storage/emulated/0/Android/data/jp.konami.mgs3hd.shield/files/loc/%s/strings.bin", lang);
    FILE *f = fopen(path, "rb");
    if (!f) {
        rt_log("LOC_STR: no strings.bin for '%s'", lang);
        return;
    }
    fseek(f, 0, SEEK_END);
    long sz = ftell(f);
    fseek(f, 0, SEEK_SET);
    if (sz < 16 || sz > 64 * 1024 * 1024) {
        fclose(f);
        rt_log("LOC_STR: bad size %ld for %s", sz, path);
        return;
    }
    uint8_t *buf = (uint8_t *)malloc((size_t)sz);
    if (!buf) { fclose(f); return; }
    if (fread(buf, 1, (size_t)sz, f) != (size_t)sz) {
        free(buf); fclose(f); return;
    }
    fclose(f);

    if (memcmp(buf, "MLOC", 4) != 0) {
        free(buf);
        rt_log("LOC_STR: bad magic in %s", path);
        return;
    }
    uint32_t ver = 0, cnt = 0, pow2 = 0;
    memcpy(&ver, buf + 4, 4);
    memcpy(&cnt, buf + 8, 4);
    memcpy(&pow2, buf + 12, 4);
    size_t tbl_bytes = (size_t)pow2 * 8u;
    if (ver != 1 || pow2 == 0 || (pow2 & (pow2 - 1)) != 0 || 16u + tbl_bytes >= (size_t)sz) {
        free(buf);
        rt_log("LOC_STR: bad header ver=%u cnt=%u pow2=%u", ver, cnt, pow2);
        return;
    }

    g_buf = buf;
    g_buf_sz = (size_t)sz;
    g_count = cnt;
    g_mask = pow2 - 1u;
    g_slots = (const uint32_t *)(buf + 16);
    g_pool = buf + 16 + tbl_bytes;
    g_pool_sz = (size_t)sz - (16u + tbl_bytes);
    g_active = 1;
    rt_log("LOC_STR: loaded '%s' strings.bin (%u entries, %zu bytes)", lang, cnt, g_buf_sz);
}

int loc_strings_active(void) {
    pthread_once(&g_once, loc_init_impl);
    return g_active;
}

static const char *loc_lookup_crc(const char *src, size_t len, uint32_t crc, size_t *out_len) {
    uint32_t i = crc & g_mask;
    for (uint32_t probe = 0; probe <= g_mask; probe++) {
        uint32_t slot_crc = g_slots[i * 2];
        uint32_t off = g_slots[i * 2 + 1];
        if (off == 0) return src;
        if (slot_crc == crc && off + 4 <= g_pool_sz) {
            uint16_t elen = 0, tlen = 0;
            memcpy(&elen, g_pool + off, 2);
            memcpy(&tlen, g_pool + off + 2, 2);
            if (elen == len && off + 4u + elen + 1u + tlen + 1u <= g_pool_sz) {
                if (memcmp(g_pool + off + 4, src, len) == 0) {
                    if (out_len) *out_len = tlen;
                    return (const char *)(g_pool + off + 4 + elen + 1);
                }
            }
        }
        i = (i + 1u) & g_mask;
    }
    return src;
}

const char *loc_translate_utf8_len(const char *src, size_t len, size_t *out_len) {
    if (!src || len == 0) return src;
    pthread_once(&g_once, loc_init_impl);
    if (!g_active || len > 65530) return src;
    uint32_t crc = crc32_bytes((const uint8_t *)src, len);
    return loc_lookup_crc(src, len, crc, out_len);
}

const char *loc_translate_utf8(const char *src) {
    if (!src) return NULL;
    return loc_translate_utf8_len(src, strlen(src), NULL);
}

extern uint8_t *g_mem;
extern uint32_t heap_malloc(uint32_t n);

#define LOC_RING_SIZE (512u * 1024u)

static pthread_mutex_t g_ring_mu = PTHREAD_MUTEX_INITIALIZER;
static uint32_t g_ring_base = 0;
static uint32_t g_ring_pos = 0;
static uint32_t g_ring_wraps = 0;
static uint32_t g_seen_crc[128];
static uint32_t g_seen_n = 0;
static uint32_t g_miss_crc[128];
static uint32_t g_miss_n = 0;
static uint32_t g_loc_calls = 0;
static uint32_t g_loc_hits = 0;
static uint32_t g_loc_misses = 0;

uint32_t loc_hook_text_ptr(uint32_t guest_ptr) {
    if (!g_mem || guest_ptr < 0x10000u || guest_ptr > 0xfffff000u) return guest_ptr;
    pthread_once(&g_once, loc_init_impl);
    if (!g_active) return guest_ptr;

    const char *src = (const char *)(g_mem + guest_ptr);
    size_t len = 0;
    while (len < 2047 && src[len] != '\0') len++;
    if (len == 0 || len >= 2047) return guest_ptr;

    uint32_t crc = crc32_bytes((const uint8_t *)src, len);
    size_t tlen = 0;
    const char *tr = loc_lookup_crc(src, len, crc, &tlen);
    int hit = (tr && tr != src && tlen > 0 && tlen < 4096);

    uint32_t out_ptr = guest_ptr;
    pthread_mutex_lock(&g_ring_mu);
    g_loc_calls++;
    if (hit) g_loc_hits++; else g_loc_misses++;
    uint32_t calls = g_loc_calls, hits = g_loc_hits, misses = g_loc_misses;

    if (hit && g_seen_n < 128) {
        int dup = 0;
        for (uint32_t i = 0; i < g_seen_n; i++) {
            if (g_seen_crc[i] == crc) { dup = 1; break; }
        }
        if (!dup) {
            g_seen_crc[g_seen_n++] = crc;
            char prev[112];
            size_t po = 0;
            for (size_t i = 0; i < len && po + 2 < sizeof(prev); i++) {
                unsigned char ch = (unsigned char)src[i];
                if (ch == '\n') { prev[po++] = '\\'; prev[po++] = 'n'; }
                else if (ch == '\r') { prev[po++] = '\\'; prev[po++] = 'r'; }
                else if (ch == '\t') { prev[po++] = '\\'; prev[po++] = 't'; }
                else prev[po++] = (ch >= 32 && ch < 127) ? (char)ch : '.';
            }
            prev[po] = '\0';
            rt_log("LOC_TEXT[%u] HIT: ptr=%08x crc=%08x len=%zu tlen=%zu '%s'",
                   g_seen_n - 1, guest_ptr, crc, len, tlen, prev);
        }
    }

    if (!hit && g_miss_n < 128) {
        int dup = 0;
        for (uint32_t i = 0; i < g_miss_n; i++) {
            if (g_miss_crc[i] == crc) { dup = 1; break; }
        }
        if (!dup) {
            g_miss_crc[g_miss_n++] = crc;
            char prev[112];
            size_t po = 0;
            for (size_t i = 0; i < len && po + 2 < sizeof(prev); i++) {
                unsigned char ch = (unsigned char)src[i];
                if (ch == '\n') { prev[po++] = '\\'; prev[po++] = 'n'; }
                else if (ch == '\r') { prev[po++] = '\\'; prev[po++] = 'r'; }
                else if (ch == '\t') { prev[po++] = '\\'; prev[po++] = 't'; }
                else prev[po++] = (ch >= 32 && ch < 127) ? (char)ch : '.';
            }
            prev[po] = '\0';
            char hex[52];
            size_t ho = 0;
            size_t hn = len < 16 ? len : 16;
            for (size_t i = 0; i < hn && ho + 3 < sizeof(hex); i++) {
                ho += (size_t)snprintf(hex + ho, sizeof(hex) - ho, "%s%02x",
                                       i ? " " : "", (unsigned char)src[i]);
            }
            hex[ho] = '\0';
            rt_log("LOC_MISS[%u]: ptr=%08x crc=%08x len=%zu hex=[%s] '%s'",
                   g_miss_n - 1, guest_ptr, crc, len, hex, prev);
        }
    }

    if (hit) {
        if (!g_ring_base) {
            g_ring_base = heap_malloc(LOC_RING_SIZE);
            g_ring_pos = 0;
        }
        if (g_ring_base) {
            uint32_t need = ((uint32_t)tlen + 1u + 3u) & ~3u;
            if (g_ring_pos + need > LOC_RING_SIZE) {
                g_ring_pos = 0;
                g_ring_wraps++;
                if (g_ring_wraps <= 8u) {
                    rt_log("LOC_STR: ring wrap #%u (calls=%u hits=%u)", g_ring_wraps, calls, hits);
                }
            }
            uint32_t off = g_ring_pos;
            g_ring_pos += need;
            memcpy(g_mem + g_ring_base + off, tr, tlen);
            g_mem[g_ring_base + off + tlen] = 0;
            out_ptr = g_ring_base + off;
        }
    }

    if (calls == 1u || (calls & (calls - 1u)) == 0u || (calls % 256u) == 0u) {
        if (calls <= 256u || (calls % 256u) == 0u) {
            rt_log("LOC_TEXT_STATS: calls=%u hits=%u misses=%u seen=%u miss_seen=%u wraps=%u",
                   calls, hits, misses, g_seen_n, g_miss_n, g_ring_wraps);
        }
    }
    pthread_mutex_unlock(&g_ring_mu);
    return out_ptr;
}
