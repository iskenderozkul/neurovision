#include "io/model_loader.h"

#include <algorithm>
#include <cctype>
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <vector>

namespace recon {
namespace {

constexpr size_t kMaxVertices = 6000000;
constexpr size_t kMaxFaces = 12000000;

enum class PType { Char, UChar, Short, UShort, Int, UInt, Float, Double, Unknown };

PType parseType(const char* s) {
    if (!std::strcmp(s, "char") || !std::strcmp(s, "int8")) return PType::Char;
    if (!std::strcmp(s, "uchar") || !std::strcmp(s, "uint8")) return PType::UChar;
    if (!std::strcmp(s, "short") || !std::strcmp(s, "int16")) return PType::Short;
    if (!std::strcmp(s, "ushort") || !std::strcmp(s, "uint16")) return PType::UShort;
    if (!std::strcmp(s, "int") || !std::strcmp(s, "int32")) return PType::Int;
    if (!std::strcmp(s, "uint") || !std::strcmp(s, "uint32")) return PType::UInt;
    if (!std::strcmp(s, "float") || !std::strcmp(s, "float32")) return PType::Float;
    if (!std::strcmp(s, "double") || !std::strcmp(s, "float64")) return PType::Double;
    return PType::Unknown;
}

size_t typeSize(PType t) {
    switch (t) {
        case PType::Char: case PType::UChar: return 1;
        case PType::Short: case PType::UShort: return 2;
        case PType::Int: case PType::UInt: case PType::Float: return 4;
        case PType::Double: return 8;
        default: return 0;
    }
}

double readBinary(const uint8_t* p, PType t) {
    switch (t) {
        case PType::Char: return static_cast<int8_t>(*p);
        case PType::UChar: return *p;
        case PType::Short: { int16_t v; std::memcpy(&v, p, 2); return v; }
        case PType::UShort: { uint16_t v; std::memcpy(&v, p, 2); return v; }
        case PType::Int: { int32_t v; std::memcpy(&v, p, 4); return v; }
        case PType::UInt: { uint32_t v; std::memcpy(&v, p, 4); return v; }
        case PType::Float: { float v; std::memcpy(&v, p, 4); return v; }
        case PType::Double: { double v; std::memcpy(&v, p, 8); return v; }
        default: return 0.0;
    }
}

struct Prop {
    char name[32] = {0};
    PType type = PType::Unknown;
    bool isList = false;
    PType countType = PType::Unknown;
};

struct Element {
    char name[32] = {0};
    size_t count = 0;
    std::vector<Prop> props;
};

uint8_t colourByte(double v, bool unitRange) {
    const double s = unitRange ? v * 255.0 : v;
    return static_cast<uint8_t>(std::min(255.0, std::max(0.0, s)));
}

void computeNormals(MeshData& m) {
    for (auto& v : m.vertices) { v.nx = v.ny = v.nz = 0.f; }
    for (size_t i = 0; i + 2 < m.indices.size(); i += 3) {
        MeshVertex& a = m.vertices[m.indices[i]];
        MeshVertex& b = m.vertices[m.indices[i + 1]];
        MeshVertex& c = m.vertices[m.indices[i + 2]];
        const float ux = b.px - a.px, uy = b.py - a.py, uz = b.pz - a.pz;
        const float vx = c.px - a.px, vy = c.py - a.py, vz = c.pz - a.pz;
        const float nx = uy * vz - uz * vy, ny = uz * vx - ux * vz, nz = ux * vy - uy * vx;
        for (MeshVertex* p : {&a, &b, &c}) { p->nx += nx; p->ny += ny; p->nz += nz; }
    }
    for (auto& v : m.vertices) {
        const float l = std::sqrt(v.nx * v.nx + v.ny * v.ny + v.nz * v.nz);
        if (l > 1e-12f) { v.nx /= l; v.ny /= l; v.nz /= l; } else { v.ny = 1.f; }
    }
}

bool loadPly(FILE* f, MeshData& out, std::string& error) {
    char line[512];
    bool binary = false;
    std::vector<Element> elements;
    if (!std::fgets(line, sizeof(line), f) || std::strncmp(line, "ply", 3) != 0) {
        error = "not a PLY file";
        return false;
    }
    bool headerDone = false;
    while (std::fgets(line, sizeof(line), f)) {
        char a[64] = {0}, b[64] = {0}, c[64] = {0}, d[64] = {0}, e[64] = {0};
        const int n = std::sscanf(line, "%63s %63s %63s %63s %63s", a, b, c, d, e);
        if (n <= 0) continue;
        if (!std::strcmp(a, "format")) {
            if (!std::strcmp(b, "binary_little_endian")) binary = true;
            else if (!std::strcmp(b, "ascii")) binary = false;
            else { error = "unsupported PLY format"; return false; }
        } else if (!std::strcmp(a, "element") && n >= 3) {
            Element el;
            std::snprintf(el.name, sizeof(el.name), "%s", b);
            el.count = static_cast<size_t>(std::strtoull(c, nullptr, 10));
            elements.push_back(el);
        } else if (!std::strcmp(a, "property") && !elements.empty()) {
            Prop p;
            if (!std::strcmp(b, "list") && n >= 5) {
                p.isList = true;
                p.countType = parseType(c);
                p.type = parseType(d);
                std::snprintf(p.name, sizeof(p.name), "%s", e);
            } else if (n >= 3) {
                p.type = parseType(b);
                std::snprintf(p.name, sizeof(p.name), "%s", c);
            }
            if (p.type == PType::Unknown || (p.isList && p.countType == PType::Unknown)) {
                error = "unsupported PLY property type";
                return false;
            }
            elements.back().props.push_back(p);
        } else if (!std::strcmp(a, "end_header")) {
            headerDone = true;
            break;
        }
    }
    if (!headerDone) { error = "PLY header incomplete"; return false; }

    for (const Element& el : elements) {
        const bool isVertex = !std::strcmp(el.name, "vertex");
        const bool isFace = !std::strcmp(el.name, "face");
        if (isVertex && el.count > kMaxVertices) { error = "too many vertices"; return false; }
        if (isFace && el.count > kMaxFaces) { error = "too many faces"; return false; }
        int ix = -1, iy = -1, iz = -1, inx = -1, iny = -1, inz = -1, ir = -1, ig = -1, ib = -1;
        bool unitColour = false;
        for (size_t k = 0; k < el.props.size(); ++k) {
            const char* nm = el.props[k].name;
            const int i = static_cast<int>(k);
            if (!std::strcmp(nm, "x")) ix = i;
            else if (!std::strcmp(nm, "y")) iy = i;
            else if (!std::strcmp(nm, "z")) iz = i;
            else if (!std::strcmp(nm, "nx")) inx = i;
            else if (!std::strcmp(nm, "ny")) iny = i;
            else if (!std::strcmp(nm, "nz")) inz = i;
            else if (!std::strcmp(nm, "red") || !std::strcmp(nm, "r")) ir = i;
            else if (!std::strcmp(nm, "green") || !std::strcmp(nm, "g")) ig = i;
            else if (!std::strcmp(nm, "blue") || !std::strcmp(nm, "b")) ib = i;
        }
        if (ir >= 0) {
            const PType t = el.props[ir].type;
            unitColour = (t == PType::Float || t == PType::Double);
        }
        if (isVertex) out.vertices.reserve(el.count);

        std::vector<double> vals(el.props.size());
        std::vector<uint32_t> list;
        for (size_t row = 0; row < el.count; ++row) {
            list.clear();
            for (size_t k = 0; k < el.props.size(); ++k) {
                const Prop& p = el.props[k];
                if (p.isList) {
                    double cnt = 0.0;
                    if (binary) {
                        uint8_t buf[8];
                        const size_t sz = typeSize(p.countType);
                        if (std::fread(buf, 1, sz, f) != sz) { error = "truncated PLY"; return false; }
                        cnt = readBinary(buf, p.countType);
                    } else if (std::fscanf(f, "%lf", &cnt) != 1) {
                        error = "truncated PLY"; return false;
                    }
                    const int count = static_cast<int>(cnt);
                    if (count < 0 || count > 64) { error = "bad face list"; return false; }
                    for (int j = 0; j < count; ++j) {
                        double v = 0.0;
                        if (binary) {
                            uint8_t buf[8];
                            const size_t sz = typeSize(p.type);
                            if (std::fread(buf, 1, sz, f) != sz) { error = "truncated PLY"; return false; }
                            v = readBinary(buf, p.type);
                        } else if (std::fscanf(f, "%lf", &v) != 1) {
                            error = "truncated PLY"; return false;
                        }
                        if (isFace) list.push_back(static_cast<uint32_t>(v));
                    }
                } else {
                    if (binary) {
                        uint8_t buf[8];
                        const size_t sz = typeSize(p.type);
                        if (std::fread(buf, 1, sz, f) != sz) { error = "truncated PLY"; return false; }
                        vals[k] = readBinary(buf, p.type);
                    } else if (std::fscanf(f, "%lf", &vals[k]) != 1) {
                        error = "truncated PLY"; return false;
                    }
                }
            }
            if (isVertex) {
                if (ix < 0 || iy < 0 || iz < 0) { error = "PLY vertex without xyz"; return false; }
                MeshVertex v{};
                v.px = static_cast<float>(vals[ix]);
                v.py = static_cast<float>(vals[iy]);
                v.pz = static_cast<float>(vals[iz]);
                if (inx >= 0 && iny >= 0 && inz >= 0) {
                    v.nx = static_cast<float>(vals[inx]);
                    v.ny = static_cast<float>(vals[iny]);
                    v.nz = static_cast<float>(vals[inz]);
                } else {
                    v.ny = 1.f;
                }
                v.r = ir >= 0 ? colourByte(vals[ir], unitColour) : 200;
                v.g = ig >= 0 ? colourByte(vals[ig], unitColour) : 200;
                v.b = ib >= 0 ? colourByte(vals[ib], unitColour) : 200;
                v.a = 255;
                out.vertices.push_back(v);
            } else if (isFace && list.size() >= 3) {
                for (size_t j = 1; j + 1 < list.size(); ++j) {
                    out.indices.push_back(list[0]);
                    out.indices.push_back(list[j]);
                    out.indices.push_back(list[j + 1]);
                }
            }
        }
    }
    return true;
}

bool loadObj(FILE* f, MeshData& out, std::string& error) {
    char line[512];
    bool anyColourAboveOne = false;
    std::vector<double> rawColour;
    while (std::fgets(line, sizeof(line), f)) {
        if (line[0] == 'v' && line[1] == ' ') {
            double x, y, z, r = -1, g = -1, b = -1;
            const int n = std::sscanf(line + 2, "%lf %lf %lf %lf %lf %lf", &x, &y, &z, &r, &g, &b);
            if (n < 3) continue;
            if (out.vertices.size() >= kMaxVertices) { error = "too many vertices"; return false; }
            MeshVertex v{};
            v.px = static_cast<float>(x);
            v.py = static_cast<float>(y);
            v.pz = static_cast<float>(z);
            v.ny = 1.f;
            v.a = 255;
            if (n >= 6) {
                if (r > 1.0 || g > 1.0 || b > 1.0) anyColourAboveOne = true;
                rawColour.insert(rawColour.end(), {r, g, b});
            } else {
                rawColour.insert(rawColour.end(), {-1.0, -1.0, -1.0});
            }
            out.vertices.push_back(v);
        } else if (line[0] == 'f' && line[1] == ' ') {
            std::vector<uint32_t> idx;
            char* p = line + 2;
            while (*p) {
                while (*p == ' ' || *p == '\t') ++p;
                if (!*p || *p == '\n' || *p == '\r') break;
                char* end = nullptr;
                const long v = std::strtol(p, &end, 10);
                if (end == p) break;
                long resolved = v > 0 ? v - 1 : static_cast<long>(out.vertices.size()) + v;
                if (resolved >= 0) idx.push_back(static_cast<uint32_t>(resolved));
                p = end;
                while (*p && *p != ' ' && *p != '\t' && *p != '\n') ++p;
            }
            for (size_t j = 1; j + 1 < idx.size(); ++j) {
                out.indices.push_back(idx[0]);
                out.indices.push_back(idx[j]);
                out.indices.push_back(idx[j + 1]);
            }
            if (out.indices.size() / 3 > kMaxFaces) { error = "too many faces"; return false; }
        }
    }
    for (size_t i = 0; i < out.vertices.size(); ++i) {
        const double r = rawColour[i * 3], g = rawColour[i * 3 + 1], b = rawColour[i * 3 + 2];
        MeshVertex& v = out.vertices[i];
        if (r < 0.0) { v.r = v.g = v.b = 200; continue; }
        v.r = colourByte(r, !anyColourAboveOne);
        v.g = colourByte(g, !anyColourAboveOne);
        v.b = colourByte(b, !anyColourAboveOne);
    }
    return true;
}

}  // namespace

bool loadModel(const std::string& path, MeshData& out, std::string& error) {
    out.vertices.clear();
    out.indices.clear();
    FILE* f = std::fopen(path.c_str(), "rb");
    if (!f) { error = "cannot open file"; return false; }
    std::string lower = path;
    std::transform(lower.begin(), lower.end(), lower.begin(),
                   [](unsigned char ch) { return static_cast<char>(std::tolower(ch)); });
    const bool isObj = lower.size() > 4 && lower.compare(lower.size() - 4, 4, ".obj") == 0;
    const bool ok = isObj ? loadObj(f, out, error) : loadPly(f, out, error);
    std::fclose(f);
    if (!ok) {
        out.vertices.clear();
        out.indices.clear();
        return false;
    }
    // Drop faces that point past the vertex array instead of crashing the GPU.
    const uint32_t nv = static_cast<uint32_t>(out.vertices.size());
    std::vector<uint32_t> clean;
    clean.reserve(out.indices.size());
    for (size_t i = 0; i + 2 < out.indices.size(); i += 3) {
        if (out.indices[i] < nv && out.indices[i + 1] < nv && out.indices[i + 2] < nv) {
            clean.insert(clean.end(), {out.indices[i], out.indices[i + 1], out.indices[i + 2]});
        }
    }
    out.indices.swap(clean);
    if (out.vertices.empty()) { error = "file has no vertices"; return false; }
    // OBJ from this app stores normals separately; recompute for lighting.
    if (!out.indices.empty()) computeNormals(out);
    out.triangleCount = static_cast<uint32_t>(out.indices.size() / 3);
    return true;
}

}  // namespace recon
