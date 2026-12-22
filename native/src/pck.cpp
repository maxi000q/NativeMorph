
#include "nm_api.hpp"

#include <zip.h>

#include <algorithm>
#include <cmath>
#include <cstdio>
#include <cstring>
#include <fcntl.h>
#include <fstream>
#include <memory>
#include <sstream>
#include <stdexcept>
#include <string>
#include <sys/mman.h>
#include <sys/stat.h>
#include <unistd.h>
#include <vector>

namespace nm {

PackData::~PackData() {
  if (map_) ::munmap(map_, size_);
  if (fd_ >= 0) ::close(fd_);
}

PackData::PackData(PackData&& other) noexcept
    : fd_(other.fd_), map_(other.map_), size_(other.size_),
      view_(other.view_), path_(std::move(other.path_)) {
  other.fd_ = -1;
  other.map_ = nullptr;
  other.size_ = 0;
  other.view_ = nullptr;
}

PackData& PackData::operator=(PackData&& other) noexcept {
  if (this != &other) {
    this->~PackData();
    new (this) PackData(std::move(other));
  }
  return *this;
}

PackView PackData::open(const std::string& path) {
  int fd = ::open(path.c_str(), O_RDONLY | O_CLOEXEC);
  if (fd < 0) throw std::runtime_error("cannot open pack: " + path);
  struct stat st {};
  if (::fstat(fd, &st) != 0 || st.st_size <= 0) {
    ::close(fd);
    throw std::runtime_error("cannot size pack: " + path);
  }
  size_t sz = size_t(st.st_size);
  void* m = ::mmap(nullptr, sz, PROT_READ, MAP_PRIVATE, fd, 0);
  if (m == MAP_FAILED) {
    ::close(fd);
    throw std::runtime_error("cannot map pack: " + path);
  }
  PackData d;
  d.fd_ = fd;
  d.map_ = m;
  d.size_ = sz;
  d.view_ = static_cast<const uint8_t*>(m);
  d.path_ = path;
  return PackView(new PackData(std::move(d)));
}

namespace {
uint32_t rd_le32(const uint8_t* p) {
  return uint32_t(p[0]) | (uint32_t(p[1]) << 8) |
         (uint32_t(p[2]) << 16) | (uint32_t(p[3]) << 24);
}
uint64_t rd_le64(const uint8_t* p) {
  return uint64_t(rd_le32(p)) | (uint64_t(rd_le32(p + 4)) << 32);
}
void wr_le32(std::vector<uint8_t>& out, uint32_t v) {
  out.push_back(uint8_t(v)); out.push_back(uint8_t(v >> 8));
  out.push_back(uint8_t(v >> 16)); out.push_back(uint8_t(v >> 24));
}
void wr_le64(std::vector<uint8_t>& out, uint64_t v) {
  wr_le32(out, uint32_t(v));
  wr_le32(out, uint32_t(v >> 32));
}

std::vector<uint8_t> read_file(const std::string& path) {
  std::ifstream f(path, std::ios::binary);
  if (!f) throw std::runtime_error("cannot open: " + path);
  f.seekg(0, std::ios::end);
  std::streamoff n = f.tellg();
  if (n < 0) throw std::runtime_error("cannot size: " + path);
  f.seekg(0, std::ios::beg);
  std::vector<uint8_t> buf;
  buf.resize(size_t(n));
  if (n > 0) f.read(reinterpret_cast<char*>(buf.data()), n);
  return buf;
}

struct MD5 {
  uint32_t a = 0x67452301u, b = 0xefcdab89u, c = 0x98badcfeu, d = 0x10325476u;
  static uint32_t rotl(uint32_t x, int s) { return (x << s) | (x >> (32 - s)); }
  void block(const uint8_t* p) {
    static uint32_t K[64], S[64];
    static const uint32_t S0[4] = {7, 12, 17, 22};
    static const uint32_t S1[4] = {5, 9, 14, 20};
    static const uint32_t S2[4] = {4, 11, 16, 23};
    static const uint32_t S3[4] = {6, 10, 15, 21};
    static bool init = false;
    if (!init) {
      for (int i = 0; i < 64; i++) {
        K[i] = uint32_t(4294967296.0 * std::fabs(std::sin(double(i + 1))));
        S[i] = (i / 16 == 0) ? S0[i % 4]
              : (i / 16 == 1) ? S1[i % 4]
              : (i / 16 == 2) ? S2[i % 4]
                              : S3[i % 4];
      }
      init = true;
    }
    uint32_t M[16];
    for (int i = 0; i < 16; i++)
      M[i] = uint32_t(p[i * 4]) | (uint32_t(p[i * 4 + 1]) << 8) |
             (uint32_t(p[i * 4 + 2]) << 16) | (uint32_t(p[i * 4 + 3]) << 24);
    uint32_t A = a, B = b, C = c, D = d;
    for (int i = 0; i < 64; i++) {
      uint32_t F; int g;
      if (i < 16)      { F = (B & C) | (~B & D);      g = i; }
      else if (i < 32) { F = (D & B) | (~D & C);      g = (5 * i + 1) % 16; }
      else if (i < 48) { F = B ^ C ^ D;               g = (3 * i + 5) % 16; }
      else             { F = C ^ (B | ~D);            g = (7 * i) % 16; }
      F = F + A + K[i] + M[g];
      A = D; D = C; C = B;
      B = B + rotl(F, int(S[i]));
    }
    a += A; b += B; c += C; d += D;
  }
  std::vector<uint8_t> finish(const uint8_t* data, size_t len) {
    std::vector<uint8_t> msg(data, data + len);
    uint64_t bits = uint64_t(len) * 8;
    msg.push_back(0x80);
    while (msg.size() % 64 != 56) msg.push_back(0x00);
    for (int i = 0; i < 8; i++) msg.push_back(uint8_t(bits >> (8 * i)));
    for (size_t off = 0; off < msg.size(); off += 64) block(msg.data() + off);
    std::vector<uint8_t> out(16);
    for (int i = 0; i < 4; i++) {
      out[0 + i] = uint8_t(a >> (8 * i));
      out[4 + i] = uint8_t(b >> (8 * i));
      out[8 + i] = uint8_t(c >> (8 * i));
      out[12 + i] = uint8_t(d >> (8 * i));
    }
    return out;
  }
};

void md5_of(const uint8_t* data, size_t len, uint8_t out[16]) {
  auto digest = MD5().finish(data, len);
  std::memcpy(out, digest.data(), 16);
}

bool has_suffix_ci(const std::string& s, const std::string& suf) {
  if (s.size() < suf.size()) return false;
  auto eq = [](char a, char b) {
    return std::tolower(uint8_t(a)) == std::tolower(uint8_t(b));
  };
  return std::equal(suf.rbegin(), suf.rend(), s.rbegin() + 0, eq);
}

bool is_zip(const std::vector<uint8_t>& buf) {
  return buf.size() >= 4 && buf[0] == 'P' && buf[1] == 'K' &&
         ((buf[2] == 3 && buf[3] == 4) || (buf[2] == 5 && buf[3] == 6) ||
          (buf[2] == 7 && buf[3] == 8));
}

std::string extract_from_zip(const std::string& zip_path) {
  int err = 0;
  zip_t* z = zip_open(zip_path.c_str(), ZIP_RDONLY, &err);
  if (!z) throw std::runtime_error("cannot open zip: " + zip_path);
  std::string best;
  zip_int64_t total = zip_get_num_entries(z, 0);
  for (zip_int64_t i = 0; i < total; i++) {
    const char* name = zip_get_name(z, zip_uint64_t(i), ZIP_FL_ENC_GUESS);
    if (!name) continue;
    std::string nm(name);
    const std::string leaf = nm.substr(nm.find_last_of('/') + 1);
    if (!has_suffix_ci(leaf, ".pck")) continue;

    const size_t depth = std::count(nm.begin(), nm.end(), '/');
    if (best.empty() || depth < 2) {
      if (best.empty() || nm.size() > best.size()) best = nm;
    }
  }
  if (best.empty()) {
    zip_close(z);
    throw std::runtime_error("no .pck found inside the zip bundle");
  }
  zip_int64_t idx = zip_name_locate(z, best.c_str(), ZIP_FL_NOCASE);
  zip_file* f = zip_fopen_index(z, zip_uint64_t(idx), 0);
  if (!f) { zip_close(z); throw std::runtime_error("cannot read pack entry " + best); }
  std::string tmp = zip_path + ".extracted.pck";
  std::ofstream out(tmp, std::ios::binary);
  std::vector<char> chunk(1 << 16);
  zip_int64_t r;
  while ((r = zip_fread(f, chunk.data(), chunk.size())) > 0)
    out.write(chunk.data(), r);
  zip_fclose(f); zip_close(z);
  return tmp;
}

struct Embedded { uint64_t start = 0; bool found = false; };
Embedded find_embedded_pck(const std::vector<uint8_t>& buf) {
  Embedded e;
  const size_t n = buf.size();
  if (n < 4 + 8 + 4) return e;
  const uint8_t* tail = buf.data() + n - 4;
  if (std::memcmp(tail, "GDPC", 4) != 0) return e;
  uint64_t sz = rd_le64(buf.data() + n - 12);
  if (sz > n - 12) return e;
  uint64_t st = uint64_t(n) - 12 - sz;
  if (rd_le32(buf.data() + st) == PCK_MAGIC) {
    e.start = st; e.found = true;
  }
  return e;
}

std::string clean_path(const char* p, size_t n) {
  size_t len = n;
  while (len > 0 && p[len - 1] == 0) len--;
  std::string s(p, len);
  if (s.rfind("res://", 0) == 0) s = s.substr(6);
  return s;
}

}

namespace {

struct PackSource {
  const uint8_t* data = nullptr;
  size_t size = 0;
};

bool looks_like_zip(const PackSource& s) {
  return s.size >= 4 && s.data[0] == 'P' && s.data[1] == 'K' &&
         ((s.data[2] == 3 && s.data[3] == 4) ||
          (s.data[2] == 5 && s.data[3] == 6) ||
          (s.data[2] == 7 && s.data[3] == 8));
}

Embedded find_embedded(const PackSource& s) {
  Embedded e;
  if (s.size < 4 + 8 + 4) return e;
  const size_t n = s.size;
  const uint8_t* base = s.data;
  if (std::memcmp(base + n - 4, "GDPC", 4) != 0) return e;
  uint64_t sz = rd_le64(base + n - 12);
  if (sz > n - 12) return e;
  uint64_t st = uint64_t(n) - 12 - sz;
  if (rd_le32(base + st) == PCK_MAGIC) {
    e.start = st;
    e.found = true;
  }
  return e;
}

void parse_directory(PckFile& p, const PackSource& s, uint64_t base,
                     uint64_t dir_off) {
  const uint8_t* h = s.data + base;
  const size_t bsize = s.size - size_t(base);
  if (bsize < 20) throw std::runtime_error("truncated pack header");
  if (rd_le32(h + 0) != PCK_MAGIC)
    throw std::runtime_error("bad magic (expected GDPC)");
  p.format = rd_le32(h + 4);
  if (p.format < 1 || p.format > 4)
    throw std::runtime_error("unsupported PCK format " + std::to_string(p.format) +
                             " (" + format_label(p.format) + ")");
  p.ver_major = rd_le32(h + 8);
  p.ver_minor = rd_le32(h + 12);
  p.ver_patch = rd_le32(h + 16);

  if (p.format == 1) {
    if (bsize < 84) throw std::runtime_error("truncated v1 header");
    p.pack_flags = 0;
    p.file_base = 0;
    dir_off = base + 84;
  } else {
    if (bsize < 104) throw std::runtime_error("truncated v2+ header");
    p.pack_flags = rd_le32(h + 20);
    const uint64_t stored_file_base = rd_le64(h + 24);
    if (p.pack_flags & packflag::DIR_ENCRYPTED)
      throw std::runtime_error(
          "the pack directory is AES-encrypted (exported with a script "
          "encryption key); this input cannot be imported");
    if (p.pack_flags & packflag::SPARSE_BUNDLE)
      throw std::runtime_error(
          "sparse bundle packs (DLC-style) are not supported for import");

    p.file_base = (p.format >= 3 || (p.pack_flags & packflag::REL_FILEBASE))
                      ? base + stored_file_base
                      : stored_file_base;
    if (p.format >= 3) {
      dir_off = base + rd_le64(h + 32);
    } else {
      dir_off = base + 96;
    }
  }

  if (dir_off + 4 > s.size)
    throw std::runtime_error("directory offset points past EOF");
  uint32_t count = rd_le32(s.data + dir_off);
  if (count == 0 || count > 5'000'000)
    throw std::runtime_error("implausible file_count " + std::to_string(count));

  size_t off = dir_off + 4;
  p.entries.reserve(count);
  for (uint32_t i = 0; i < count; i++) {
    if (off + 4 > s.size) throw std::runtime_error("directory truncated");
    uint32_t plen = rd_le32(s.data + off); off += 4;
    if (plen == 0 || plen > 4096 || off + plen + 32 > s.size)
      throw std::runtime_error("implausible path length at entry " + std::to_string(i));
    PckEntry e;
    {
      const char* rp = reinterpret_cast<const char*>(s.data + off);

      for (uint32_t k = 0; k < plen; k++) {
        const uint8_t ch = uint8_t(rp[k]);
        if ((ch < 0x20 && ch != 0) || ch == 0x7f)
          throw std::runtime_error("non-printable path in directory");
      }
      e.path = clean_path(rp, plen);
      if (e.path.empty()) throw std::runtime_error("empty path in directory");
    }
    off += plen;
    const uint64_t rel = rd_le64(s.data + off); off += 8;
    e.size = rd_le64(s.data + off); off += 8;
    std::memcpy(e.md5, s.data + off, 16); off += 16;
    if (p.format >= 2) {
      e.flags = rd_le32(s.data + off); off += 4;
    }
    e.offset = p.file_base + rel;
    if (e.flags & pckflag::REMOVAL) continue;
    if (e.offset + e.size > uint64_t(s.size))
      throw std::runtime_error("entry '" + e.path + "' spans past EOF");
    p.entries.push_back(std::move(e));
  }
}

PckFile parse_view(const PackSource& s, const std::string& input_path,
                   const std::string& mapped_path) {
  PckFile p;
  p.source_path = input_path;
  p.mapped_path = mapped_path;
  uint64_t base = 0;
  if (rd_le32(s.data) != PCK_MAGIC) {
    Embedded e = find_embedded(s);
    if (!e.found) {
      if (has_suffix_ci(input_path, ".exe"))
        throw std::runtime_error(
            "this .exe does not contain the game data (no embedded pack). "
            "It is just the Windows launcher: pick the .pck file that sits "
            "next to it in the game folder instead");
      throw std::runtime_error(
          "not a Godot game pack (no GDPC container found). Supported inputs: "
          ".pck / self-contained .exe / .zip bundle / Godot .apk export");
    }
    base = e.start;
  }
  parse_directory(p, s, base, 0);
  return p;
}

}

PckFile load_pck_view(PackView& view, const std::string& input_path) {
  PackData::open(input_path).swap(view);
  PackSource s{view->data(), view->size()};
  if (looks_like_zip(s)) {
    std::string inner = extract_from_zip(view->path());
    view.reset();
    PackData::open(inner).swap(view);
    s = PackSource{view->data(), view->size()};
    PckFile p = parse_view(s, input_path, view->path());
    std::remove(inner.c_str());
    return p;
  }
  return parse_view(s, input_path, view->path());
}

void load_pck(PckFile& p, const std::string& input_path) {
  p.entries.clear();
  std::string mapped = input_path;
  {
    PackView probe;
    try {
      PackData::open(mapped).swap(probe);
    } catch (const std::exception&) {
      probe.reset();
    }
    PackSource s{probe ? probe->data() : nullptr, probe ? probe->size() : 0};
    if (!s.data) {
      std::vector<uint8_t> buf = read_file(mapped);
      s = PackSource{buf.data(), buf.size()};
    }
    if (looks_like_zip(s)) {
      mapped = extract_from_zip(mapped);
      probe.reset();
    }
  }
  PackView view;
  try {
    PackData::open(mapped).swap(view);
  } catch (const std::exception&) {
    view.reset();
  }
  PackSource s{view ? view->data() : nullptr, view ? view->size() : 0};
  if (!s.data) {
    std::vector<uint8_t> buf = read_file(mapped);
    s = PackSource{buf.data(), buf.size()};
    p = parse_view(s, input_path, mapped);
    return;
  }
  p = parse_view(s, input_path, mapped);
}
std::vector<uint8_t> read_entry(const std::vector<uint8_t>& pack_bytes,
                                const PckFile& p, const PckEntry& e) {
  (void)p;
  const uint8_t* src = pack_bytes.data() + e.offset;
  return std::vector<uint8_t>(src, src + e.size);
}

std::vector<uint8_t> read_entry_raw(const uint8_t* src, uint64_t size) {
  return std::vector<uint8_t>(src, src + size);
}

std::vector<uint8_t> read_entry(const PackData& pack, const PckFile& p,
                                const PckEntry& e) {
  (void)p;
  if (e.offset + e.size > pack.size())
    throw std::runtime_error("entry '" + e.path + "' spans past EOF");
  const uint8_t* src = pack.data() + e.offset;
  return std::vector<uint8_t>(src, src + e.size);
}

namespace {
void write_entry_v2plus(std::vector<uint8_t>& out, const std::string& path,
                        uint64_t rel_offset, uint64_t size, const uint8_t* md5,
                        uint32_t flags) {
  const uint32_t pad = (4 - (path.size() % 4)) % 4;
  wr_le32(out, uint32_t(path.size() + pad));
  out.insert(out.end(), path.begin(), path.end());
  out.insert(out.end(), size_t(pad), 0);
  wr_le64(out, rel_offset);
  wr_le64(out, size);
  out.insert(out.end(), md5, md5 + 16);
  wr_le32(out, flags);
}

void write_entry_v1(std::vector<uint8_t>& out, const std::string& path,
                    uint64_t abs_offset, uint64_t size, const uint8_t* md5) {
  const uint32_t pad = (4 - (path.size() % 4)) % 4;
  wr_le32(out, uint32_t(path.size() + pad));
  out.insert(out.end(), path.begin(), path.end());
  out.insert(out.end(), size_t(pad), 0);
  wr_le64(out, abs_offset);
  wr_le64(out, size);
  out.insert(out.end(), md5, md5 + 16);
}

}

namespace {

size_t padded_entry_size(const PckFile& p, uint64_t raw) {
  if (p.format >= 3) return size_t((raw + 15) & ~uint64_t(15));
  return size_t(raw);
}

void stream_write(std::ofstream& f, const uint8_t* data, size_t size) {
  const size_t kChunk = size_t(8) << 20;
  size_t done = 0;
  while (done < size) {
    size_t take = std::min(kChunk, size - done);
    f.write(reinterpret_cast<const char*>(data + done), std::streamsize(take));
    if (!f.good()) throw std::runtime_error("write failed");
    done += take;
  }
}

void stream_pad(std::ofstream& f, size_t n) {
  static const char zeros[16] = {};
  while (n) {
    size_t take = std::min(n, sizeof zeros);
    f.write(zeros, std::streamsize(take));
    if (!f.good()) throw std::runtime_error("write failed");
    n -= take;
  }
}

}

void repack_stream(const uint8_t* pack_data, size_t pack_size, const PckFile& p,
                   const std::vector<uint8_t>& replacement_settings,
                   const std::string& remove_path,
                   const std::vector<AddedFile>& added_files,
                   const std::string& out_path) {
  const bool replacing = !replacement_settings.empty();

  struct Out {
    const PckEntry* src;
    const AddedFile* add;
    bool replaced;
    const std::string& path() const { return add ? add->path : src->path; }
  };
  auto raw_size = [&](const Out& o) -> uint64_t {
    if (o.replaced) return uint64_t(replacement_settings.size());
    if (o.add != nullptr) return uint64_t(o.add->bytes.size());
    return o.src->size;
  };
  std::vector<Out> outs;
  bool have_settings_entry = false;
  for (const PckEntry& e : p.entries) {
    if (!remove_path.empty() && e.path == remove_path) continue;
    bool rep = replacing && e.path == "project.godot";
    if (e.path == "project.godot") have_settings_entry = true;
    outs.push_back({&e, nullptr, rep});
  }
  for (const AddedFile& a : added_files) {
    bool rep = replacing && a.path == "project.godot";
    outs.push_back({nullptr, &a, rep});
  }
  const bool append_settings = replacing && !have_settings_entry;
  const size_t n = outs.size() + (append_settings ? 1 : 0);

  std::vector<uint8_t> head;
  head.reserve(1 << 16);
  const uint32_t out_flags =
      p.format >= 2 ? (p.pack_flags | packflag::REL_FILEBASE) : 0;

  wr_le32(head, PCK_MAGIC);
  wr_le32(head, p.format);
  wr_le32(head, p.ver_major);
  wr_le32(head, p.ver_minor);
  wr_le32(head, p.ver_patch);
  if (p.format == 1) {
    for (int i = 0; i < 16; i++) wr_le32(head, 0);
  } else if (p.format == 2) {
    wr_le32(head, out_flags);
    wr_le64(head, 0);
    for (int i = 0; i < 16; i++) wr_le32(head, 0);
  } else {
    wr_le32(head, out_flags);
    wr_le64(head, 0);
    wr_le64(head, 0);
    for (int i = 0; i < 16; i++) wr_le32(head, 0);
    while (head.size() % 16) head.push_back(0);
  }
  if (p.format <= 2)
    wr_le32(head, uint32_t(n));

  size_t dir_size = 0;
  if (p.format <= 2) {
    auto dir_entry_size = [&](const std::string& path) {
      const size_t plen = path.size() + (p.format == 1 ? 6 : 0);
      const size_t padded = (plen + 3) & ~size_t(3);
      return 4 + padded + 8 + 8 + 16 + (p.format == 1 ? 0 : 4);
    };
    for (const Out& o : outs) dir_size += dir_entry_size(o.path());
    if (append_settings) dir_size += dir_entry_size("project.godot");
  } else {
    dir_size = 4;
  }

  const uint64_t payload_base =
      p.format <= 2 ? uint64_t(head.size() + dir_size) : uint64_t(head.size());

  std::vector<uint64_t> abs_off(n, 0);
  uint64_t body_len = 0;
  {
    size_t i = 0;
    auto account = [&](bool replaced, const AddedFile* add, uint64_t raw) {
      (void)replaced;
      (void)add;
      abs_off[i] = payload_base + body_len;
      body_len += padded_entry_size(p, raw);
      i++;
    };
    for (const Out& o : outs) account(o.replaced, o.add, raw_size(o));
    if (append_settings) account(true, nullptr, replacement_settings.size());
  }

  if (p.format == 2) {
    for (int b = 0; b < 8; b++)
      head[24 + b] = uint8_t(payload_base >> (8 * b));
  } else if (p.format >= 3) {
    const uint64_t dir_offset = uint64_t(head.size()) + body_len;
    for (int b = 0; b < 8; b++)
      head[24 + b] = uint8_t(payload_base >> (8 * b));
    for (int b = 0; b < 8; b++)
      head[32 + b] = uint8_t(dir_offset >> (8 * b));
  }

  std::vector<uint8_t> dir;
  dir.reserve(1 << 18);
  if (p.format >= 3) wr_le32(dir, uint32_t(n));
  uint8_t fresh[16];
  if (replacing)
    md5_of(replacement_settings.data(), replacement_settings.size(), fresh);
  std::vector<std::vector<uint8_t>> added_md5(added_files.size());
  for (size_t k = 0; k < added_files.size(); k++) {
    added_md5[k].resize(16);
    md5_of(added_files[k].bytes.data(), added_files[k].bytes.size(),
           added_md5[k].data());
  }
  {
    size_t i = 0;
    auto write_dir = [&](const std::string& path, uint64_t sz,
                         const uint8_t* md5, uint32_t eflags) {
      if (p.format == 1) {
        write_entry_v1(dir, "res://" + path, abs_off[i], sz, md5);
      } else {
        write_entry_v2plus(dir, path, abs_off[i] - payload_base, sz, md5,
                           eflags);
      }
      i++;
    };
    size_t add_idx = 0;
    for (const Out& o : outs) {
      if (o.add != nullptr) {
        write_dir(o.path(), uint64_t(o.add->bytes.size()),
                  added_md5[add_idx].data(), 0);
        add_idx++;
      } else {
        const uint64_t sz = o.replaced
                                ? uint64_t(replacement_settings.size())
                                : o.src->size;
        write_dir(o.path(), sz, o.replaced ? fresh : o.src->md5,
                  o.replaced ? 0 : o.src->flags);
      }
    }
    if (append_settings)
      write_dir("project.godot", uint64_t(replacement_settings.size()),
                fresh, 0);
  }

  std::ofstream f(out_path, std::ios::binary | std::ios::trunc);
  if (!f) throw std::runtime_error("cannot write " + out_path);
  stream_write(f, head.data(), head.size());
  if (p.format <= 2) {
    stream_write(f, dir.data(), dir.size());
    size_t i = 0;
    auto emit = [&](bool replaced, const AddedFile* add) {
      if (replaced) {
        stream_write(f, replacement_settings.data(), replacement_settings.size());
      } else if (add != nullptr) {
        stream_write(f, add->bytes.data(), add->bytes.size());
      } else {
        const PckEntry& e = *outs[i].src;
        if (e.offset + e.size > pack_size)
          throw std::runtime_error("entry '" + e.path + "' spans past EOF");
        stream_write(f, pack_data + e.offset, size_t(e.size));
      }
      i++;
    };
    for (size_t k = 0; k < outs.size(); k++)
      emit(outs[k].replaced, outs[k].add);
    if (append_settings) emit(true, nullptr);
  } else {
    size_t i = 0;
    auto emit = [&](bool replaced, const AddedFile* add) {
      if (replaced) {
        stream_write(f, replacement_settings.data(), replacement_settings.size());
        const size_t stored = padded_entry_size(p, uint64_t(replacement_settings.size()));
        if (stored > replacement_settings.size())
          stream_pad(f, stored - replacement_settings.size());
      } else if (add != nullptr) {
        stream_write(f, add->bytes.data(), add->bytes.size());
        const size_t stored = padded_entry_size(p, uint64_t(add->bytes.size()));
        if (stored > add->bytes.size()) stream_pad(f, stored - add->bytes.size());
      } else {
        const PckEntry& e = *outs[i].src;
        if (e.offset + e.size > pack_size)
          throw std::runtime_error("entry '" + e.path + "' spans past EOF");
        stream_write(f, pack_data + e.offset, size_t(e.size));
        const size_t stored = padded_entry_size(p, e.size);
        if (stored > e.size) stream_pad(f, stored - e.size);
      }
      i++;
    };
    for (size_t k = 0; k < outs.size(); k++)
      emit(outs[k].replaced, outs[k].add);
    if (append_settings) emit(true, nullptr);
    stream_write(f, dir.data(), dir.size());
  }
  f.close();
  if (!f.good()) throw std::runtime_error("write failed for " + out_path);
}

void repack(const std::vector<uint8_t>& pack_bytes, const PckFile& p,
            const std::vector<uint8_t>& replacement_settings,
            const std::string& remove_path,
            const std::vector<AddedFile>& added_files,
            const std::string& out_path) {
  repack_stream(pack_bytes.data(), pack_bytes.size(), p, replacement_settings,
                remove_path, added_files, out_path);
}

void repack_mapped(const PackData& pack, const PckFile& p,
                   const std::vector<uint8_t>& replacement_settings,
                   const std::string& remove_path,
                   const std::vector<AddedFile>& added_files,
                   const std::string& out_path) {
  repack_stream(pack.data(), pack.size(), p, replacement_settings,
                remove_path, added_files, out_path);
}

namespace {

PortabilityReport inspect_impl(const uint8_t* pack_data, size_t pack_size,
                               const PckFile& p) {
  struct Mapped {
    const uint8_t* data_ = nullptr;
    size_t size_ = 0;
  } pack{pack_data, pack_size};
  PortabilityReport r;
  r.engine = EngineKind::GodotNative;
  r.engine_version = std::to_string(p.ver_major) + "." +
                     std::to_string(p.ver_minor) + "." +
                     std::to_string(p.ver_patch);
  r.files_total = p.entries.size();
  r.native_loadable = true;

  bool has_project = false;
  bool encrypted_entries = false, delta_entries = false;
  std::string project_godot;

  for (const PckEntry& e : p.entries) {
    const std::string& pth = e.path;

    if (pth == "globalgamemanagers" || pth == "globalgamemanagers.assets" ||
        pth.find("il2cpp_data") != std::string::npos ||
        pth == "data.unity3d") {
      r.engine = EngineKind::UnityDetected;
      r.native_loadable = false;
      r.notes.push_back({"UNITY_X86_64",
                         "Unity PC build detected (engine code is compiled "
                         "x86-64 and cannot run natively on ARM; native "
                         "morphing does not exist for this input). Use the "
                         "translation tier (tier 2) instead.", true});
      return r;
    }

    if (e.flags & pckflag::ENCRYPTED) encrypted_entries = true;
    if (e.flags & pckflag::DELTA) delta_entries = true;

    if (pth.size() > 12 && pth.substr(pth.size() - 12) == ".gdextension") {
      if (e.offset + e.size > pack.size_) continue;
      const auto text = read_entry_raw(pack.data_ + e.offset, e.size);
      const std::string head(text.begin(),
                             text.begin() + std::min<size_t>(text.size(), 256));
      if (head.find("windows") != std::string::npos ||
          head.find("linux") != std::string::npos ||
          head.find("x86_64") != std::string::npos ||
          head.find("win64") != std::string::npos) {
        r.native_loadable = false;
        r.notes.push_back({"GDEXT_X86_64",
                           e.path + " ships desktop native extension "
                           "libraries. Native code must be rebuilt for "
                           "android/arm64 by the vendor; data-side "
                           "repackaging cannot retarget it.", true});
      }
    }
    const std::string leaf = pth.substr(pth.find_last_of('/') + 1);
    const bool desktop_lib =
        leaf.size() > 4 &&
        (leaf.substr(leaf.size() - 4) == ".dll" ||
         leaf.substr(leaf.size() - 6) == ".dylib" ||
         (leaf.substr(leaf.size() - 3) == ".so" &&
          pth.find("android") == std::string::npos &&
          pth.find("libgodot") == std::string::npos));
    if (desktop_lib) {
      r.native_loadable = false;
      r.notes.push_back({"NATIVE_LIB_DESKTOP",
                         "desktop shared library in pack: " + e.path, true});
    }

    if (leaf.size() > 5 && leaf.substr(leaf.size() - 5) == ".ctex") {
      r.textures.ctex_total++;
      r.textures.ctex_vram++;
    } else if (leaf.size() > 4 && leaf.substr(leaf.size() - 4) == ".png") r.textures.loose_png++;
    else if (leaf.size() > 4 && leaf.substr(leaf.size() - 4) == ".jpg") r.textures.loose_jpg++;
    else if (leaf.size() > 4 && leaf.substr(leaf.size() - 4) == ".jpeg") r.textures.loose_jpg++;
    else if (leaf.size() > 6 && leaf.substr(leaf.size() - 6) == ".basis") r.textures.basis++;
    else if (leaf.size() > 7 && leaf.substr(leaf.size() - 7) == ".basisu") r.textures.basis++;
    if (pth == "project.godot" || pth == "project.binary")
      has_project = true;
  }

  if (encrypted_entries) {
    r.native_loadable = false;
    r.notes.push_back({"ENCRYPTED_FILES",
                       "some entries are AES-encrypted (script encryption "
                       "key); this input cannot run without the key", true});
  }
  if (delta_entries) {
    r.native_loadable = false;
    r.notes.push_back({"DELTA_PACK",
                       "delta/patch packs need their base pack and are not "
                       "supported for import", true});
  }
  if (!has_project) {
    r.notes.push_back({"NO_PROJECT_SETTINGS",
                       "no project.godot / project.binary entry; resource or "
                       "DLC pack, not a runnable game", false});
  }

  if (r.native_loadable) {
    char buf[64];
    std::snprintf(buf, sizeof buf, "%s pack: runs on the embedded %s runtime",
                  format_label(p.format), p.runtime_flavor() == 3 ? "3.6.2" : "4.7.2");
    r.notes.push_back({"NATIVE_OK", buf, false});
  }
  return r;
}

}

PortabilityReport inspect(const std::vector<uint8_t>& pack_bytes,
                          const PckFile& p) {
  return inspect_impl(pack_bytes.data(), pack_bytes.size(), p);
}

PortabilityReport inspect(const PackData& pack, const PckFile& p) {
  return inspect_impl(pack.data(), pack.size(), p);
}

}
