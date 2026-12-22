#include <stddef.h>

typedef struct zip zip_t;
typedef struct zip_file zip_file;
typedef long long zip_int64_t;
typedef unsigned long long zip_uint64_t;

zip_t* zip_open(const char* p, int flags, int* err) { (void)p;(void)flags; if(err)*err=0; return NULL; }
void zip_close(zip_t* z) { (void)z; }
zip_int64_t zip_get_num_entries(zip_t* z, int flags) { (void)z;(void)flags; return 0; }
const char* zip_get_name(zip_t* z, zip_uint64_t i, int flags) { (void)z;(void)i;(void)flags; return NULL; }
zip_int64_t zip_name_locate(zip_t* z, const char* n, int flags) { (void)z;(void)n;(void)flags; return -1; }
zip_file* zip_fopen_index(zip_t* z, zip_uint64_t i, int flags) { (void)z;(void)i;(void)flags; return NULL; }
zip_int64_t zip_fread(zip_file* f, void* buf, zip_uint64_t len) { (void)f;(void)buf;(void)len; return -1; }
void zip_fclose(zip_file* f) { (void)f; }
