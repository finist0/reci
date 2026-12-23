#include <sqlite3.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>

int anki_inflate(const uint8_t *src, size_t length, uint8_t *dst, size_t size);
int anki_deflate(const uint8_t *src, size_t length, uint8_t **dst, size_t *size);
int anki_extract(const uint8_t *src, size_t length, int deflated, size_t size, uint32_t crc, const char *path);
uint32_t anki_crc(const uint8_t *src, size_t length);
int anki_zstd(const uint8_t *src, size_t length, size_t limit, uint8_t **dst, size_t *size);
