#include "CAnki.h"
#define ZSTD_STATIC_LINKING_ONLY
#include "zstd.h"
#include <zlib.h>

int anki_inflate(const uint8_t *src, size_t length, uint8_t *dst, size_t size) {
    z_stream stream = {0};
    stream.next_in = (Bytef *)src;
    stream.avail_in = (uInt)length;
    /* zlib needs an output pointer even for a valid empty member. */
    uint8_t empty;
    stream.next_out = size ? dst : &empty;
    stream.avail_out = size ? (uInt)size : 1;
    if (inflateInit2(&stream, -MAX_WBITS) != Z_OK) return 0;
    int ok = inflate(&stream, Z_FINISH) == Z_STREAM_END &&
             stream.total_out == size && stream.total_in == length;
    inflateEnd(&stream);
    return ok;
}

uint32_t anki_crc(const uint8_t *src, size_t length) {
    return (uint32_t)crc32(0, src, (uInt)length);
}

// Streaming also handles frames exported without a declared content size.
int anki_zstd(const uint8_t *src, size_t length, size_t limit, uint8_t **dst, size_t *size) {
    ZSTD_frameHeader header;
    if (ZSTD_getFrameHeader(&header, src, length) != 0 ||
        header.frameType != ZSTD_frame || header.dictID != 0) return 0;
    if (header.windowSize > limit || (header.frameContentSize != ZSTD_CONTENTSIZE_UNKNOWN &&
                                     header.frameContentSize > limit)) return -1;
    ZSTD_DCtx *ctx = ZSTD_createDCtx();
    if (!ctx) return 0;
    ZSTD_inBuffer in = {src, length, 0};
    uint8_t *out = NULL;
    size_t capacity = 0, used = 0;
    int result = 0;
    if (ZSTD_isError(ZSTD_DCtx_setParameter(ctx, ZSTD_d_windowLogMax, 27))) goto done;
    do {
        if (used == capacity) {
            capacity = capacity ? capacity * 2 : 131072;
            if (capacity > limit) capacity = limit + 1;
            uint8_t *next = realloc(out, capacity);
            if (!next) goto done;
            out = next;
        }
        ZSTD_outBuffer buffer = {out, capacity, used};
        size_t before = in.pos;
        size_t remaining = ZSTD_decompressStream(ctx, &buffer, &in);
        if (ZSTD_isError(remaining)) goto done;
        if (buffer.pos > limit) { result = -1; goto done; }
        if (!remaining && in.pos == length) {
            *dst = out;
            *size = buffer.pos;
            out = NULL;
            result = 1;
            goto done;
        }
        if (!remaining || (buffer.pos == used && in.pos == before)) goto done;
        used = buffer.pos;
    } while (1);
done:
    free(out);
    ZSTD_freeDCtx(ctx);
    return result;
}
