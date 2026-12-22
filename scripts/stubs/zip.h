#pragma once
#include <stddef.h>

typedef struct zip zip_t;
typedef struct zip_file zip_file;
typedef long long zip_int64_t;
typedef unsigned long long zip_uint64_t;
typedef short zip_uint16_t;
typedef unsigned char zip_uint8_t;

#define ZIP_RDONLY 16
#define ZIP_CREATE 4
#define ZIP_FL_NOCASE 1
#define ZIP_FL_ENC_GUESS 2

zip_t* zip_open(const char* p, int flags, int* err);
void zip_close(zip_t* z);
zip_int64_t zip_get_num_entries(zip_t* z, int flags);
const char* zip_get_name(zip_t* z, zip_uint64_t i, int flags);
zip_int64_t zip_name_locate(zip_t* z, const char* n, int flags);
zip_file* zip_fopen_index(zip_t* z, zip_uint64_t i, int flags);
zip_int64_t zip_fread(zip_file* f, void* buf, zip_uint64_t len);
void zip_fclose(zip_file* f);
