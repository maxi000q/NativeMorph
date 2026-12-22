
#include <algorithm>
#include <cstring>
#include <string>
#include <vector>

#include "nm_api.hpp"

namespace nm {
namespace {

constexpr size_t kMaxScripts = 4000;
constexpr size_t kMaxEntryRead = 8u * 1024 * 1024;

bool ends_with_ci(const std::string& s, const char* suf) {
  const size_t n = std::strlen(suf);
  if (s.size() < n) return false;
  for (size_t i = 0; i < n; i++) {
    char a = s[s.size() - n + i];
    if (a >= 'A' && a <= 'Z') a = char(a - 'A' + 'a');
    if (a != suf[i]) return false;
  }
  return true;
}

bool contains_any(const std::string& s, const char* const* needles,
                  size_t n) {
  for (size_t i = 0; i < n; i++)
    if (s.find(needles[i]) != std::string::npos) return true;
  return false;
}

const char* const kRotate[] = {
    "rotate_y", "rotate_x", "rotation.x", "rotation.y",
    "rotation_degrees", "global_transform", "look_at(", "transform.basis",
    "set_rotation",
};

const char* const kMouse[] = {
    "InputEventMouseMotion", "InputEventMouseButton", "MOUSE_MODE_CAPTURED",
    "set_mouse_mode", "get_last_mouse_speed",
};

const char* const kJoypad[] = {
    "InputEventJoypadMotion", "get_joy_axis", "Input.get_joy",
    "InputEventJoypadButton",
};

const char* const kTouch[] = {
    "InputEventScreenDrag", "InputEventScreenTouch", "\"touch_",
    "touchscreen",
};

bool has_code(const std::string& src, const char* const* list, size_t n) {
  std::string clean;
  clean.reserve(src.size());
  size_t i = 0;
  while (i < src.size()) {
    if (src[i] == '#') {
      while (i < src.size() && src[i] != '\n') i++;
      continue;
    }
    if (src[i] == '"') {
      i++;
      while (i < src.size() && src[i] != '"') {
        if (src[i] == '\\' && i + 1 < src.size()) i++;
        i++;
      }
      i++;
      continue;
    }
    clean += src[i];
    i++;
  }
  return contains_any(clean, list, n);
}

}

namespace {

CameraScan scan_camera_impl(const uint8_t* data, size_t total,
                            const PckFile& p) {
  CameraScan out;
  for (const auto& e : p.entries) {
    if (!ends_with_ci(e.path, ".gd")) continue;
    if (out.scripts_scanned >= kMaxScripts) break;
    if (e.size == 0 || e.size > kMaxEntryRead) continue;
    std::vector<uint8_t> bytes;
    try {
      if (e.offset + e.size > total) continue;
      bytes = std::vector<uint8_t>(data + e.offset, data + e.offset + e.size);
    } catch (...) {
      continue;
    }
    if (bytes.empty()) continue;
    const std::string src(bytes.begin(), bytes.end());
    if (src.find('\0') != std::string::npos) continue;
    out.scripts_scanned++;

    if (!has_code(src, kRotate,
                  sizeof(kRotate) / sizeof(kRotate[0])))
      continue;
    out.camera_code = true;
    if (has_code(src, kTouch, sizeof(kTouch) / sizeof(kTouch[0])))
      out.touch_camera = true;
    if (has_code(src, kMouse, sizeof(kMouse) / sizeof(kMouse[0])))
      out.mouse_camera = true;
    if (has_code(src, kJoypad, sizeof(kJoypad) / sizeof(kJoypad[0])))
      out.joypad_camera = true;
  }
  return out;
}

}

CameraScan scan_camera(const std::vector<uint8_t>& pack_bytes,
                       const PckFile& p) {
  return scan_camera_impl(pack_bytes.data(), pack_bytes.size(), p);
}

CameraScan scan_camera(const PackData& pack, const PckFile& p) {
  return scan_camera_impl(pack.data(), pack.size(), p);
}

std::string camera_compat_script(int engine_major) {
  if (engine_major == 3) {
    return
        "extends Node\n"
        "\n"
        "var drag_id = -1\n"
        "const SENS = 0.0035\n"
        "\n"
        "func _unhandled_input(event):\n"
        "\tif event is InputEventScreenTouch:\n"
        "\t\tif event.pressed:\n"
        "\t\t\tdrag_id = event.index\n"
        "\t\telif event.index == drag_id:\n"
        "\t\t\tdrag_id = -1\n"
        "\telif event is InputEventScreenDrag and event.index == drag_id:\n"
        "\t\tvar vp = get_viewport()\n"
        "\t\tif vp == null:\n"
        "\t\t\treturn\n"
        "\t\tvar cam = vp.get_camera()\n"
        "\t\tif cam == null:\n"
        "\t\t\treturn\n"
        "\t\tcam.rotate_y(-event.relative.x * SENS)\n"
        "\t\tcam.rotate_x(-event.relative.y * SENS)\n"
        "\t\tvar r = cam.rotation\n"
        "\t\tcam.rotation = Vector3(clamp(r.x, -1.53, 1.53), r.y, 0.0)\n";
  }
  return
      "extends Node\n"
      "\n"
      "var drag_id = -1\n"
      "const SENS = 0.0035\n"
      "\n"
      "func _unhandled_input(event):\n"
      "\tif event is InputEventScreenTouch:\n"
      "\t\tif event.pressed:\n"
      "\t\t\tdrag_id = event.index\n"
      "\t\telif event.index == drag_id:\n"
      "\t\t\tdrag_id = -1\n"
      "\telif event is InputEventScreenDrag and event.index == drag_id:\n"
      "\t\tvar vp = get_viewport()\n"
      "\t\tif vp == null:\n"
      "\t\t\treturn\n"
      "\t\tvar c3 = vp.get_camera_3d()\n"
      "\t\tif c3 != null:\n"
      "\t\t\tc3.rotate_y(-event.relative.x * SENS)\n"
      "\t\t\tc3.rotate_x(-event.relative.y * SENS)\n"
      "\t\t\tc3.rotation.x = clampf(c3.rotation.x, -1.53, 1.53)\n"
      "\t\t\treturn\n"
      "\t\tvar c2 = vp.get_camera_2d()\n"
      "\t\tif c2 != null:\n"
      "\t\t\tc2.position -= event.relative\n";
}

bool add_autoload(std::string& settings_text, const std::string& name,
                  const std::string& res_path) {
  const std::string wanted = name + "=\"*res://" + res_path + "\"";
  std::vector<std::string> lines;
  {
    bool in_str = false;
    char q = 0;
    std::string cur;
    for (size_t i = 0; i < settings_text.size(); i++) {
      const char c = settings_text[i];
      if (in_str) {
        cur += c;
        if (c == '\\' && i + 1 < settings_text.size()) {
          cur += settings_text[++i];
        } else if (c == q) {
          in_str = false;
        }
        continue;
      }
      if (c == '"' || c == '\'') {
        in_str = true;
        q = c;
        cur += c;
        continue;
      }
      if (c == '\n') {
        lines.push_back(cur);
        cur.clear();
      } else {
        cur += c;
      }
    }
    lines.push_back(cur);
    if (!settings_text.empty() && settings_text.back() != '\n')
      lines.push_back("");
  }

  size_t autoload_header = std::string::npos;
  size_t insert_at = lines.size();
  std::string cur;
  for (size_t i = 0; i < lines.size(); i++) {
    const std::string& ln = lines[i];
    const size_t a = ln.find('[');
    const size_t b = ln.find(']', a == std::string::npos ? 0 : a);
    if (a != std::string::npos && b != std::string::npos) {
      const std::string sec = ln.substr(a + 1, b - a - 1);
      if (sec == "autoload") {
        autoload_header = i;
        insert_at = i + 1;
      } else if (autoload_header != std::string::npos &&
                 insert_at == lines.size()) {
        insert_at = i;
      }
      cur = sec;
      continue;
    }
    if (cur == "autoload" &&
        ln.find(name + "=") != std::string::npos &&
        ln.find(name + "=") < ln.find('=')) {
      lines[i] = wanted;
      std::string out;
      for (size_t k = 0; k < lines.size(); k++) {
        out += lines[k];
        if (k + 1 < lines.size()) out += "\n";
      }
      settings_text = out;
      return true;
    }
  }

  if (autoload_header == std::string::npos) {
    lines.push_back("");
    lines.push_back("[autoload]");
    insert_at = lines.size();
  }
  lines.insert(lines.begin() + long(insert_at), wanted);
  std::string out;
  for (size_t k = 0; k < lines.size(); k++) {
    out += lines[k];
    if (k + 1 < lines.size()) out += "\n";
  }
  settings_text = out;
  return true;
}

bool mouse_emulation_disabled(const std::string& settings_text) {
  size_t pos = 0;
  while (true) {
    pos = settings_text.find("emulate_mouse_from_touch", pos);
    if (pos == std::string::npos) return false;
    const size_t eq = settings_text.find('=', pos);
    const size_t eol = settings_text.find('\n', pos);
    if (eq != std::string::npos && (eol == std::string::npos || eq < eol)) {
      const std::string val = settings_text.substr(
          eq + 1, eol == std::string::npos ? std::string::npos : eol - eq - 1);
      if (val.find("false") != std::string::npos ||
          val.find("False") != std::string::npos)
        return true;
    }
    pos += 24;
  }
}

}
