#include "CAnki.h"
#define ZSTD_STATIC_LINKING_ONLY
#include "zstd.h"
#include <zlib.h>
#include <errno.h>
#include <fcntl.h>
#include <unistd.h>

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

/* The raw deflate of src in a buffer of malloc, for the caller to free; 0 when memory ran out or
 * zlib failed. */
int anki_deflate(const uint8_t *src, size_t length, uint8_t **dst, size_t *size) {
    z_stream stream = {0};
    if (deflateInit2(&stream, Z_DEFAULT_COMPRESSION, Z_DEFLATED, -MAX_WBITS, 8, Z_DEFAULT_STRATEGY) != Z_OK) return 0;
    uLong bound = deflateBound(&stream, (uLong)length);
    uint8_t *out = malloc(bound ? bound : 1);
    int ok = 0;
    if (out) {
        stream.next_in = (Bytef *)src;
        stream.avail_in = (uInt)length;
        stream.next_out = out;
        stream.avail_out = (uInt)bound;
        ok = deflate(&stream, Z_FINISH) == Z_STREAM_END;
    }
    deflateEnd(&stream);
    if (!ok) { free(out); return 0; }
    *dst = out;
    *size = stream.total_out;
    return 1;
}

static int write_all(int fd, const uint8_t *p, size_t n) {
    while (n) {
        ssize_t done = write(fd, p, n);
        if (done < 0 && errno == EINTR) continue;
        if (done <= 0) return 0;
        p += done;
        n -= (size_t)done;
    }
    return 1;
}

static int write_error(void) { return errno == ENOSPC ? -2 : -1; }

/* Writes a stored or raw-deflated ZIP member to a new file, a block at a time,
 * so that the collection never sits in memory whole. 1: written and its size
 * and CRC match; 0: the member is broken; -2: the disk is full; -1: the file
 * could not be written or memory ran out. The file is removed unless the
 * result is 1. */
int anki_extract(const uint8_t *src, size_t length, int deflated, size_t size, uint32_t crc, const char *path) {
    enum { BLOCK = 65536 };
    int fd = open(path, O_WRONLY | O_CREAT | O_EXCL, 0600);
    if (fd < 0) return write_error();
    /* Off the stack: a secondary thread may have only 512 KiB of it. */
    uint8_t *block = malloc(BLOCK);
    uLong sum = crc32(0, Z_NULL, 0);
    size_t total = 0;
    int result = 0;
    if (!block) {
        result = -1;
    } else if (!deflated) {
        for (size_t at = 0; at < length; at += BLOCK) {
            size_t n = length - at < BLOCK ? length - at : BLOCK;
            sum = crc32(sum, src + at, (uInt)n);
            if (!write_all(fd, src + at, n)) { result = write_error(); break; }
        }
        total = length;
        if (!result) result = 1;
    } else {
        z_stream stream = {0};
        stream.next_in = (Bytef *)src;
        stream.avail_in = (uInt)length;
        if (inflateInit2(&stream, -MAX_WBITS) == Z_OK) {
            int status;
            do {
                stream.next_out = block;
                stream.avail_out = BLOCK;
                status = inflate(&stream, Z_NO_FLUSH);
                if (status == Z_MEM_ERROR) result = -1;
                if (status != Z_OK && status != Z_STREAM_END) break;
                size_t n = BLOCK - stream.avail_out;
                total += n;
                if (total > size) break;
                sum = crc32(sum, block, (uInt)n);
                if (!write_all(fd, block, n)) { result = write_error(); break; }
            } while (status != Z_STREAM_END);
            if (!result && status == Z_STREAM_END && stream.total_in == length) result = 1;
            inflateEnd(&stream);
        } else {
            result = -1;
        }
    }
    free(block);
    if (result == 1 && (total != size || sum != crc)) result = 0;
    if (close(fd) != 0 && result == 1) result = write_error();
    if (result != 1) unlink(path);
    return result;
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
