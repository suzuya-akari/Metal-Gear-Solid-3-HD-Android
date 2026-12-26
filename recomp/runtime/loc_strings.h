#ifndef MGS3_LOC_STRINGS_H
#define MGS3_LOC_STRINGS_H
#include <stddef.h>
#include <stdint.h>

int loc_strings_active(void);
const char *loc_translate_utf8(const char *src);
const char *loc_translate_utf8_len(const char *src, size_t len, size_t *out_len);

uint32_t loc_hook_text_ptr(uint32_t guest_ptr);

#endif
