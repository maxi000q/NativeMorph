#pragma once

#include <cstdint>
#include <string>
#include <vector>

namespace nm {
enum class EngineKind { GodotNative, UnityDetected, Unknown };

struct PatchOptions {
  std::string renderer = "keep";
  double scale = 1.0;
  bool fsr = false;
  int msaa = -1;
  int shadows = -1;
  std::string layout = "gamepad";
  int engine_major = 4;
  int max_fps = -1;
};

inline bool valid_layout(const std::string& s) {
  return s == "gamepad" || s == "minimal" || s == "retro";
}
inline bool valid_renderer(const std::string& s) {
  return s == "keep" || s == "mobile" || s == "gl_compatibility";
}

enum class Stage {
  Inspect, Patch, Repack, Package, Sign, Done, Error
};

inline const char* stage_name(Stage s) {
  switch (s) {
    case Stage::Inspect: return "inspect";
    case Stage::Patch:   return "patch";
    case Stage::Repack:  return "repack";
    case Stage::Package: return "package";
    case Stage::Sign:    return "sign";
    case Stage::Done:    return "done";
    case Stage::Error:   return "error";
  }
  return "?";
}

namespace packflag {
constexpr uint32_t DIR_ENCRYPTED  = 1u << 0;
constexpr uint32_t REL_FILEBASE   = 1u << 1;
constexpr uint32_t SPARSE_BUNDLE  = 1u << 2;
}

namespace pckflag {
constexpr uint32_t ENCRYPTED = 1u << 0;
constexpr uint32_t REMOVAL   = 1u << 1;
constexpr uint32_t DELTA     = 1u << 2;
}

constexpr uint32_t PCK_MAGIC = 0x43504447u;

struct PckEntry {
  std::string path;
  uint64_t offset = 0;
  uint64_t size = 0;
  uint32_t flags = 0;
  uint8_t  md5[16] = {};
};

struct PckFile {
  uint32_t format = 0;
  uint32_t ver_major = 0, ver_minor = 0, ver_patch = 0;
  uint32_t pack_flags = 0;
  uint64_t file_base = 0;
  std::vector<PckEntry> entries;
  std::string source_path;
  std::string mapped_path;

  bool encrypted_dir() const { return (pack_flags & packflag::DIR_ENCRYPTED) != 0; }

  int runtime_flavor() const {
    return format == 1 ? 3 : 4;
  }
};

struct PortabilityNote {
  std::string code;
  std::string message;
  bool blocker = true;
};

struct TextureCensus {
  size_t ctex_total = 0;
  size_t ctex_vram = 0;
  size_t ctex_lossless = 0;
  size_t loose_png = 0, loose_jpg = 0, basis = 0;
  std::string sample_format_magic;
};

struct PortabilityReport {
  EngineKind engine = EngineKind::Unknown;
  std::string engine_version;
  std::string project_name;
  bool native_loadable = false;
  std::vector<PortabilityNote> notes;
  TextureCensus textures;
  size_t files_total = 0;
};

inline const char* format_label(uint32_t fmt) {
  switch (fmt) {
    case 1: return "Godot 3.x (PCK v1)";
    case 2: return "Godot 4.0-4.3 (PCK v2)";
    case 3: return "Godot 4.4+ (PCK v3)";
    case 4: return "Godot 4.7+ (PCK v4)";
    default: return "unknown";
  }
}

}
