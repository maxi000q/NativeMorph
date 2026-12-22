
#include <algorithm>
#include <cstdio>
#include <cstring>
#include <map>
#include <set>
#include <sstream>
#include <string>
#include <vector>

#include "nm_api.hpp"

namespace nm {
namespace {
constexpr size_t kMaxScripts = 4000;
constexpr size_t kMaxResources = 800;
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

std::string lower(const std::string& s) {
  std::string r = s;
  std::transform(r.begin(), r.end(), r.begin(), [](unsigned char c) {
    return c >= 'A' && c <= 'Z' ? char(c - 'A' + 'a') : char(c);
  });
  return r;
}

std::string check_gdscript(const std::string& src) {
  if (src.find('\0') != std::string::npos)
    return "embedded NUL byte (not valid source text)";

  size_t i = 0;
  if (src.size() >= 3 && (unsigned char)src[0] == 0xEF &&
      (unsigned char)src[1] == 0xBB && (unsigned char)src[2] == 0xBF)
    i = 3;

  long paren = 0, bracket = 0, brace = 0;
  bool in_dq = false, in_sq = false;
  bool in_tdq = false, in_tsq = false;

  while (i < src.size()) {
    const char c = src[i];
    if (in_tdq || in_tsq) {
      if (c == '"' && in_tdq && src.compare(i, 3, "\"\"\"") == 0) {
        in_tdq = false; i += 3; continue;
      }
      if (c == '\'' && in_tsq && src.compare(i, 3, "'''") == 0) {
        in_tsq = false; i += 3; continue;
      }
      i++;
      continue;
    }
    if (in_dq || in_sq) {
      if (c == '\\' && i + 1 < src.size()) {
        i += 2;
        continue;
      }
      if (c == '\n') {
        if (i > 0 && src[i - 1] == '\\') { i++; continue; }
        return "unterminated string literal";
      }
      if ((c == '"' && in_dq) || (c == '\'' && in_sq)) {
        in_dq = in_sq = false;
      }
      i++;
      continue;
    }
    switch (c) {
      case '#':

        while (i < src.size() && src[i] != '\n') i++;
        continue;
      case '"':
        if (src.compare(i, 3, "\"\"\"") == 0) { in_tdq = true; i += 3; }
        else { in_dq = true; i++; }
        continue;
      case '\'':
        if (src.compare(i, 3, "'''") == 0) { in_tsq = true; i += 3; }
        else { in_sq = true; i++; }
        continue;
      case '(': paren++; break;
      case ')': paren--; break;
      case '[': bracket++; break;
      case ']': bracket--; break;
      case '{': brace++; break;
      case '}': brace--; break;
      default: break;
    }
    i++;
  }
  if (paren != 0 || bracket != 0 || brace != 0)
    return "unbalanced brackets";
  if (in_dq || in_sq || in_tdq || in_tsq)
    return "unterminated string literal";
  return "";
}

std::string clean_res_path(const std::string& raw) {
  std::string v = raw;

  size_t a = v.find_first_not_of(" \t\"");
  size_t b = v.find_last_not_of(" \t\",");
  if (a == std::string::npos) return "";
  v = v.substr(a, b - a + 1);
  while (!v.empty() && (v[0] == '*' || v[0] == '&')) v = v.substr(1);
  if (v.rfind("res://", 0) == 0) v = v.substr(6);
  return v;
}

}

namespace {

VerifyResult verify_pack_impl(const uint8_t* data, size_t total,
                              const PckFile& p,
                              const std::string& settings_text,
                              int engine_major,
                              std::string& fixed_settings_out) {
  VerifyResult res;
  fixed_settings_out = settings_text;

  std::set<std::string> paths;
  std::map<std::string, std::string> lower_to_actual;
  for (const auto& e : p.entries) {
    if (e.path.empty()) continue;
    paths.insert(e.path);
    lower_to_actual[lower(e.path)] = e.path;
  }
  auto has_path = [&](const std::string& rel) -> std::string {
    if (rel.empty()) return "";
    if (paths.count(rel)) return rel;
    auto it = lower_to_actual.find(lower(rel));
    return it == lower_to_actual.end() ? "" : it->second;
  };

  size_t scripts = 0, resources = 0;
  for (const auto& e : p.entries) {
    const bool is_gd = ends_with_ci(e.path, ".gd");
    const bool is_gdc = ends_with_ci(e.path, ".gdc");
    const bool is_text_res = ends_with_ci(e.path, ".tscn") ||
                             ends_with_ci(e.path, ".tres") ||
                             ends_with_ci(e.path, ".escn");
    if (!is_gd && !is_gdc && !is_text_res) continue;

    if ((is_gd && scripts >= kMaxScripts) ||
        (is_text_res && resources >= kMaxResources))
      continue;

    std::vector<uint8_t> bytes;
    try {
      if (e.size == 0 || e.size > kMaxEntryRead) continue;
      if (e.offset + e.size > total) continue;
      bytes = std::vector<uint8_t>(data + e.offset, data + e.offset + e.size);
    } catch (...) {
      continue;
    }
    if (bytes.empty()) continue;
    const std::string src(bytes.begin(), bytes.end());

    if (is_gd) {
      scripts++;
      const std::string err = check_gdscript(src);
      if (!err.empty())
        res.issues.push_back({"SCRIPT_CORRUPT",
                              e.path + ": " + err, false});
    } else if (is_gdc) {
      scripts++;
      if (bytes.size() < 4 || std::memcmp(bytes.data(), "GDSC", 4) != 0)
        res.issues.push_back({"SCRIPT_CORRUPT",
                              e.path + ": not a compiled GDScript (bad magic)",
                              false});
    } else {
      resources++;

      size_t pos = 0;
      while (true) {
        pos = src.find("path=\"res://", pos);
        if (pos == std::string::npos) break;
        size_t endq = src.find('"', pos + 6);
        if (endq == std::string::npos) break;
        const std::string ref =
            src.substr(pos + 6, endq - pos - 6);
        pos = endq + 1;
        if (ref.find(".remap") != std::string::npos) continue;
        if (ref.find('*') != std::string::npos) continue;
        res.resources_checked++;
        std::string rel = ref;
        if (rel.rfind("res://", 0) == 0) rel = rel.substr(6);
        if (has_path(rel).empty())
          res.issues.push_back({"MISSING_RESOURCE",
                                e.path + " references missing res://" + rel,
                                false});
      }
    }
  }
  res.scripts_checked = scripts;
  if (res.resources_checked == 0) res.resources_checked = resources;

  if (!settings_text.empty()) {
    std::istringstream iss(settings_text);
    std::string line;
    std::vector<std::string> lines;
    while (std::getline(iss, line)) lines.push_back(line);

    std::string section;
    bool changed = false;
    for (auto& ln : lines) {
      if (!ln.empty() && ln[0] == '[') {
        const size_t close = ln.find(']');
        section = (close == std::string::npos)
                      ? ln.substr(1)
                      : ln.substr(1, close - 1);
        continue;
      }
      const size_t eq = ln.find('=');
      if (eq == std::string::npos) continue;
      const std::string key = ln.substr(0, eq);
      const std::string val = ln.substr(eq + 1);

      if (section == "autoload") {
        const std::string rel = clean_res_path(val);
        if (!rel.empty() && has_path(rel).empty()) {
          ln = "; nm-auto-fix: broken autoload disabled (" + rel +
               " is not in the pack)\n;" + ln;
          changed = true;
          res.issues.push_back({"BROKEN_AUTOLOAD",
                                "autoload '" + key + "' pointed at " + rel +
                                    " which is not in the pack - disabled " +
                                    "(the game would crash at boot)",
                                true});
        }
      } else if (section == "application" &&
                 (key == "run/main_scene")) {
        const std::string rel = clean_res_path(val);
        if (!rel.empty() && has_path(rel).empty()) {
          std::string candidate;
          for (const auto& e : p.entries) {
            const bool scene = ends_with_ci(e.path, ".tscn") ||
                               ends_with_ci(e.path, ".escn") ||
                               (engine_major == 3 &&
                                ends_with_ci(e.path, ".scn"));
            if (scene) { candidate = e.path; break; }
          }
          if (!candidate.empty()) {
            const size_t q1 = ln.find('"');
            const size_t q2 = (q1 == std::string::npos)
                                  ? std::string::npos : ln.find('"', q1 + 1);
            if (q1 != std::string::npos && q2 != std::string::npos) {
              ln = ln.substr(0, q1 + 1) + "res://" + candidate +
                   ln.substr(q2);
              changed = true;
              res.issues.push_back({"MISSING_MAIN_SCENE",
                                    "main scene " + rel +
                                        " was not in the pack - repointed " +
                                        "to res://" + candidate,
                                    true});
            }
          } else {
            res.issues.push_back({"MISSING_MAIN_SCENE",
                                  "main scene " + rel +
                                      " is not in the pack and no scene "
                                      "exists to fall back to",
                                  false});
          }
        }
      }
    }
    if (changed) {
      std::ostringstream oss;
      for (size_t i = 0; i < lines.size(); i++) {
        oss << lines[i];
        if (i + 1 < lines.size()) oss << "\n";
      }
      fixed_settings_out = oss.str();
    }
  } else {
    res.issues.push_back({"BINARY_SETTINGS",
                          "settings are stored compiled (project.binary); "
                          "script and resource audit ran, settings-level "
                          "auto-fix is unavailable for this pack", false});
  }

  return res;
}

}

VerifyResult verify_pack(const std::vector<uint8_t>& pack_bytes,
                         const PckFile& p,
                         const std::string& settings_text,
                         int engine_major,
                         std::string& fixed_settings_out) {
  return verify_pack_impl(pack_bytes.data(), pack_bytes.size(), p,
                          settings_text, engine_major, fixed_settings_out);
}

VerifyResult verify_pack(const PackData& pack, const PckFile& p,
                         const std::string& settings_text,
                         int engine_major,
                         std::string& fixed_settings_out) {
  return verify_pack_impl(pack.data(), pack.size(), p,
                          settings_text, engine_major, fixed_settings_out);
}

}
