
#ifdef NATIVEMORPH_WITH_ASTC

#define STB_IMAGE_IMPLEMENTATION
#include <stb_image.h>

#include <astcenc.h>

#include <algorithm>
#include <cstdio>
#include <fstream>
#include <string>
#include <thread>
#include <vector>

#ifdef _WIN32
#include <windows.h>
#else
#include <pthread.h>
#include <sched.h>
#endif

namespace nm {
namespace {
struct Topology {
  std::vector<unsigned> encode_cores;
  std::vector<unsigned> io_cores;
};

Topology detect_topology() {
  Topology t;
  unsigned n = std::thread::hardware_concurrency();
  n = std::max(1u, n);
  std::vector<std::pair<unsigned long, unsigned>> freq;
  for (unsigned c = 0; c < n; c++) {
    std::string sysfs = "/sys/devices/system/cpu/cpu" + std::to_string(c) +
                        "/cpufreq/cpuinfo_max_freq";
    std::ifstream f(sysfs);
    unsigned long hz = 0;
    if (f >> hz) freq.emplace_back(hz, c);
  }
  if (freq.empty()) {
    for (unsigned c = 0; c < n; c++)
      (c < n / 2 ? t.encode_cores : t.io_cores).push_back(c);
    return t;
  }
  unsigned long top = 0;
  for (auto& [hz, c] : freq) top = std::max(top, hz);
  for (auto& [hz, c] : freq) {
    if (hz >= top - top / 10) t.encode_cores.push_back(c);
    else t.io_cores.push_back(c);
  }
  if (t.encode_cores.empty()) t.encode_cores.push_back(freq.back().second);
  return t;
}

void pin_thread(const std::vector<unsigned>& cpus) {
#ifdef _WIN32
  (void)cpus;
#else
  cpu_set_t set;
  CPU_ZERO(&set);
  for (unsigned c : cpus) CPU_SET(c, &set);
  pthread_setaffinity_np(pthread_self(), sizeof(set), &set);
#endif
}

struct AstcImage {
  int w = 0, h = 0;
  std::vector<uint8_t> rgba;
};

bool load_rgba(const std::string& path, AstcImage& img) {
  int n = 0;
  stbi_uc* px = stbi_load(path.c_str(), &img.w, &img.h, &n, 4);
  if (!px) return false;
  img.rgba.assign(px, px + size_t(img.w) * img.h * 4);
  stbi_image_free(px);
  return true;
}

bool astc_encode_file(const std::string& in, const std::string& out,
                      unsigned block_x, unsigned block_y, bool verbose) {
  Topology topo = detect_topology();
  if (verbose) {
    std::fprintf(stderr, "[topology] encode cores:");
    for (unsigned c : topo.encode_cores) std::fprintf(stderr, " %u", c);
    std::fprintf(stderr, " | io cores:");
    for (unsigned c : topo.io_cores) std::fprintf(stderr, " %u", c);
    std::fprintf(stderr, "\n");
  }

  AstcImage img;
  if (!load_rgba(in, img)) {
    std::fprintf(stderr, "tex: cannot decode %s\n", in.c_str());
    return false;
  }

  astcenc_config cfg{};
  if (astcenc_config_init(ASTCENC_PRF_L_FAST, block_x, block_y, 0, 0.0f,
                          &cfg) != ASTCENC_SUCCESS) {
    std::fprintf(stderr, "tex: astcenc config init failed\n");
    return false;
  }

  astcenc_context* ctx = nullptr;
  unsigned threads = std::max<unsigned>(1, unsigned(topo.encode_cores.size()));
  if (astcenc_context_alloc(&cfg, int(threads), &ctx) != ASTCENC_SUCCESS) {
    std::fprintf(stderr, "tex: astcenc context alloc failed\n");
    return false;
  }

  astcenc_image image{};
  image.dim_x = uint32_t(img.w);
  image.dim_y = uint32_t(img.h);
  image.dim_z = 1;
  image.data_type = ASTCENC_TYPE_U8;
  void* slices[1] = {img.rgba.data()};
  image.data = slices;

  astcenc_swizzle swz{ASTCENC_SWZ_R, ASTCENC_SWZ_G, ASTCENC_SWZ_B,
                      ASTCENC_SWZ_A};

  const size_t blocks_x = (size_t(img.w) + block_x - 1) / block_x;
  const size_t blocks_y = (size_t(img.h) + block_y - 1) / block_y;
  const size_t out_size = blocks_x * blocks_y * 16;
  std::vector<uint8_t> enc(out_size);

  pin_thread(topo.encode_cores);
  astcenc_error err =
      astcenc_compress_image(ctx, &image, &swz, enc.data(), out_size, 0);
  astcenc_context_free(ctx, ASTCENC_CONTEXT_FREE_DEFAULT);
  if (err != ASTCENC_SUCCESS) {
    std::fprintf(stderr, "tex: compress error %d (%s)\n", int(err),
                 astcenc_get_error_string(err));
    return false;
  }

  std::ofstream f(out, std::ios::binary | std::ios::trunc);
  if (!f) return false;

  uint8_t hdr[16];
  hdr[0] = 0x13; hdr[1] = 0xAB; hdr[2] = 0xA4; hdr[3] = 0x5C;
  hdr[4] = uint8_t(block_x); hdr[5] = uint8_t(block_y); hdr[6] = 1;
  hdr[7] = uint8_t(img.w);  hdr[8]  = uint8_t(uint32_t(img.w) >> 8);
  hdr[9] = uint8_t(img.h);  hdr[10] = uint8_t(uint32_t(img.h) >> 8);
  for (int i = 11; i < 16; i++) hdr[i] = 1;
  f.write(reinterpret_cast<const char*>(hdr), 16);
  f.write(reinterpret_cast<const char*>(enc.data()), std::streamsize(out_size));
  if (verbose)
    std::fprintf(stderr, "[astc] %dx%d -> %zu bytes (%zux%zu blocks)\n",
                 img.w, img.h, out_size + 16, blocks_x, blocks_y);
  return true;
}

}

int run_tex_verb(int argc, char** argv) {
  std::string in, out = "out.astc";
  unsigned bx = 6, by = 6;
  bool verbose = false;
  for (int i = 2; i < argc; i++) {
    std::string a = argv[i];
    if (a == "-o" && i + 1 < argc) out = argv[++i];
    else if (a == "--block" && i + 2 < argc) {
      bx = unsigned(std::stoi(argv[++i]));
      by = unsigned(std::stoi(argv[++i]));
    } else if (a == "-v") verbose = true;
    else if (in.empty()) in = a;
  }
  if (in.empty()) {
    std::fprintf(stderr,
                  "usage: nativemorph tex <image.png|jpg> -o out.astc "
                  "[--block 6 6] [-v]\n");
    return 2;
  }
  return astc_encode_file(in, out, bx, by, verbose) ? 0 : 1;
}

}

#else

#include <cstdio>

namespace nm {
int run_tex_verb(int argc, char** argv) {
  (void)argc; (void)argv;
  std::fprintf(stderr,
                "tex: not built (configure with -DNATIVEMORPH_WITH_ASTC=ON)\n");
  return 2;
}
}

#endif
