#pragma once

#include "pck.hpp"

#include <cstdint>
#include <string>
#include <vector>

namespace nm {
void load_pck(PckFile& p, const std::string& input_path);

std::vector<uint8_t> read_entry(const std::vector<uint8_t>& pack_bytes,
                                const PckFile& p, const PckEntry& e);

struct AddedFile {
  std::string path;
  std::vector<uint8_t> bytes;
};

void repack(const std::vector<uint8_t>& pack_bytes, const PckFile& p,
            const std::vector<uint8_t>& replacement_settings,
            const std::string& remove_path,
            const std::vector<AddedFile>& added_files,
            const std::string& out_path);

inline void repack(const std::vector<uint8_t>& pack_bytes, const PckFile& p,
            const std::vector<uint8_t>& replacement_settings,
            const std::string& remove_path, const std::string& out_path) {
  repack(pack_bytes, p, replacement_settings, remove_path, {}, out_path);
}

inline void repack(const std::vector<uint8_t>& pack_bytes, const PckFile& p,
                   const std::string& out_path) {
  repack(pack_bytes, p, {}, "", {}, out_path);
}

PortabilityReport inspect(const std::vector<uint8_t>& pack_bytes,
                          const PckFile& p);

bool patch_project_godot(std::string text, const PatchOptions& opts,
                         std::string& project_name_out,
                         std::string& patched_out);

enum class EcfgStatus { Ok, Partial, Failed };

struct EcfgEntry {
  std::string key;
  std::string text;
};

struct EcfgDoc {
  std::vector<EcfgEntry> entries;
  std::string name;
  std::string icon;
};

EcfgStatus decode_ecfg(const uint8_t* data, size_t len, int engine_major,
                       EcfgDoc& out, std::string& err);

std::string ecfg_to_text(const EcfgDoc& doc, int engine_major);

struct SettingsResult {
  bool found = false;
  bool binary = false;
  bool converted = false;
  bool remove_binary = false;
  std::string text;

  std::string name;
  std::string icon;
  std::string kept_reason;
};

SettingsResult acquire_settings(const std::vector<uint8_t>& pack_bytes,
                                const PckFile& p);

struct VerifyIssue {
  std::string code;
  std::string message;
  bool fixed = false;
};

struct VerifyResult {
  size_t scripts_checked = 0;
  size_t resources_checked = 0;
  std::vector<VerifyIssue> issues;
  bool clean() const {
    for (const auto& i : issues) if (!i.fixed) return false;
    return true;
  }
};

VerifyResult verify_pack(const std::vector<uint8_t>& pack_bytes,
                         const PckFile& p,
                         const std::string& settings_text,
                         int engine_major,
                         std::string& fixed_settings_out);

struct CameraScan {
  bool camera_code = false;
  bool touch_camera = false;
  bool mouse_camera = false;
  bool joypad_camera = false;
  size_t scripts_scanned = 0;
};

CameraScan scan_camera(const std::vector<uint8_t>& pack_bytes,
                       const PckFile& p);

std::string camera_compat_script(int engine_major);

bool add_autoload(std::string& settings_text, const std::string& name,
                  const std::string& res_path);

bool mouse_emulation_disabled(const std::string& settings_text);

}
