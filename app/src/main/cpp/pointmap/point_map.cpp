#include "pointmap/point_map.h"

#include <algorithm>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <cstring>

namespace recon {
namespace {

inline double nowSeconds() {
    using namespace std::chrono;
    return duration<double>(steady_clock::now().time_since_epoch()).count();
}

// 21 bits per axis, two's complement offset. +-15.7 km at 1.5 cm cells.
inline uint64_t packKey(int x, int y, int z) {
    constexpr int kOffset = 1 << 20;
    const uint64_t ux = static_cast<uint64_t>((x + kOffset) & 0x1FFFFF);
    const uint64_t uy = static_cast<uint64_t>((y + kOffset) & 0x1FFFFF);
    const uint64_t uz = static_cast<uint64_t>((z + kOffset) & 0x1FFFFF);
    return (ux << 42) | (uy << 21) | uz;
}

inline uint8_t toByte(float v) {
    return static_cast<uint8_t>(std::min(255.f, std::max(0.f, v)));
}

// A cell is only shown after two independent frames saw it.
constexpr uint16_t kMinHits = 2;
// Measured ARCore depth is usable between ~15 cm and ~5 m; beyond that the
// error grows quadratically and the samples are mostly noise.
constexpr float kMinDepthM = 0.15f;
constexpr float kMaxDepthM = 5.0f;
// A raw sample must agree with at least two of its four neighbours within this
// relative tolerance, otherwise it is a flyer on a silhouette.
constexpr float kNeighbourTol = 0.05f;
// Depth map older than this relative to the camera pose is not fused; it would
// be placed at the wrong pose and smear into a ghost layer.
constexpr double kMaxLagMs = 120.0;
// Apparent camera speed above this is a relocalisation, not hand motion.
constexpr float kJumpSpeed = 2.5f;
constexpr float kTeleportM = 0.75f;

}  // namespace

PointMap::PointMap() {
    snapshot_ = std::make_shared<MeshData>();
    trajSnapshot_ = std::make_shared<std::vector<float>>();
    index_.reserve(65536);
    cells_.reserve(65536);
}

void PointMap::reset() {
    index_.clear();
    cells_.clear();
    frameId_ = 0;
    hasPrev_ = false;
    settleFrames_ = 0;
    lastDepthTs_ = 0;
    traj_.clear();
    trajLength_ = 0.f;
    lastPublish_ = 0.0;
    framesIntegrated_ = 0;
    framesSkipped_ = 0;
    integrateMs_ = 0.f;
    auto empty = std::make_shared<MeshData>();
    empty->version = ++version_;
    std::lock_guard<std::mutex> lock(snapMutex_);
    snapshot_ = empty;
    trajSnapshot_ = std::make_shared<std::vector<float>>();
    hasBounds_ = false;
    stats_ = Stats{};
}

void PointMap::recordPose(const FrameInput& frame) {
    const float x = frame.tx, y = frame.ty, z = frame.tz;
    bool append = traj_.empty();
    if (!append) {
        const size_t n = traj_.size();
        const float dx = x - traj_[n - 3], dy = y - traj_[n - 2], dz = z - traj_[n - 1];
        const float d = std::sqrt(dx * dx + dy * dy + dz * dz);
        // A relocalisation jump is not a path the phone travelled.
        if (d >= 0.02f && d < kTeleportM) {
            append = true;
            trajLength_ += d;
        } else if (d >= kTeleportM) {
            append = true;
        }
    }
    if (append && traj_.size() / 3 < kMaxTrajectory) {
        traj_.push_back(x);
        traj_.push_back(y);
        traj_.push_back(z);
    }

    const Mat3 R = matFromQuat(frame.qx, frame.qy, frame.qz, frame.qw);
    std::lock_guard<std::mutex> lock(snapMutex_);
    // Column-major camera-to-world.
    pose_[0] = R.m[0]; pose_[1] = R.m[3]; pose_[2] = R.m[6]; pose_[3] = 0.f;
    pose_[4] = R.m[1]; pose_[5] = R.m[4]; pose_[6] = R.m[7]; pose_[7] = 0.f;
    pose_[8] = R.m[2]; pose_[9] = R.m[5]; pose_[10] = R.m[8]; pose_[11] = 0.f;
    pose_[12] = x; pose_[13] = y; pose_[14] = z; pose_[15] = 1.f;
    hasPose_ = true;
    if (append) {
        trajSnapshot_ = std::make_shared<std::vector<float>>(traj_);
        stats_.trajectoryPoints = static_cast<int>(traj_.size() / 3);
        stats_.trajectoryLengthM = trajLength_;
    }
}

void PointMap::sampleColour(const FrameInput& frame, float nx, float ny,
                            uint8_t& r, uint8_t& g, uint8_t& b) const {
    const int px = std::min(frame.width - 1, std::max(0, static_cast<int>(nx * frame.width)));
    const int py = std::min(frame.height - 1, std::max(0, static_cast<int>(ny * frame.height)));
    const int cw = frame.width / 2;
    const int ch = frame.height / 2;
    const int cx = std::min(cw - 1, px / 2);
    const int cy = std::min(ch - 1, py / 2);
    const float Y = 1.164f * (static_cast<float>(frame.y[static_cast<size_t>(py) * frame.width + px]) - 16.f);
    const float U = static_cast<float>(frame.u[static_cast<size_t>(cy) * cw + cx]) - 128.f;
    const float V = static_cast<float>(frame.v[static_cast<size_t>(cy) * cw + cx]) - 128.f;
    r = toByte(Y + 1.596f * V);
    g = toByte(Y - 0.813f * V - 0.391f * U);
    b = toByte(Y + 2.018f * U);
}

void PointMap::addSample(float x, float y, float z, uint8_t r, uint8_t g, uint8_t b,
                         bool edge) {
    const int ix = static_cast<int>(std::floor(x / kCellSize));
    const int iy = static_cast<int>(std::floor(y / kCellSize));
    const int iz = static_cast<int>(std::floor(z / kCellSize));
    const uint64_t key = packKey(ix, iy, iz);
    auto it = index_.find(key);
    if (it == index_.end()) {
        if (cells_.size() >= kMaxCells) return;
        Cell c{};
        c.x = x; c.y = y; c.z = z;
        c.r = r; c.g = g; c.b = b;
        c.hits = 1;
        c.edgeHits = edge ? 1 : 0;
        c.lastFrame = frameId_;
        index_.emplace(key, static_cast<uint32_t>(cells_.size()));
        cells_.push_back(c);
        return;
    }
    Cell& c = cells_[it->second];
    // Several samples of the same frame land in one cell; they count as one
    // observation so the visibility rule really means "two frames".
    const bool newFrame = c.lastFrame != frameId_;
    const float n = static_cast<float>(std::min<uint16_t>(c.hits, 30)) + 1.f;
    const float w = 1.f / n;
    c.x += (x - c.x) * w;
    c.y += (y - c.y) * w;
    c.z += (z - c.z) * w;
    c.r = toByte(c.r + (static_cast<float>(r) - c.r) * w);
    c.g = toByte(c.g + (static_cast<float>(g) - c.g) * w);
    c.b = toByte(c.b + (static_cast<float>(b) - c.b) * w);
    if (newFrame) {
        if (c.hits < 0xFFFF) ++c.hits;
        if (edge && c.edgeHits < 0xFFFF) ++c.edgeHits;
        c.lastFrame = frameId_;
    }
}

bool PointMap::integrate(const FrameInput& frame, const int8_t* events, int eventW,
                         int eventH) {
    if (!frame.tracking || !frame.valid() || !frame.hasDepth()) return false;
    if (!(frame.Kdepth.fx > 1.f && frame.Kdepth.fy > 1.f)) return false;
    const auto start = std::chrono::steady_clock::now();

    // Continuity gate: a relocalisation moves ARCore's world frame, so the old
    // cells no longer line up with new ones; start a fresh map like the TSDF.
    if (hasPrev_) {
        const double dt = static_cast<double>(frame.timestampNs - prevTs_) * 1e-9;
        const float dx = frame.tx - prevT_[0];
        const float dy = frame.ty - prevT_[1];
        const float dz = frame.tz - prevT_[2];
        const float jump = std::sqrt(dx * dx + dy * dy + dz * dz);
        if (dt > 1e-4 && dt < 0.5 && jump / static_cast<float>(dt) > kJumpSpeed) {
            if (jump >= kTeleportM) {
                index_.clear();
                cells_.clear();
                publish(true);
            }
            settleFrames_ = 0;
        }
    }
    prevT_[0] = frame.tx; prevT_[1] = frame.ty; prevT_[2] = frame.tz;
    prevTs_ = frame.timestampNs;
    hasPrev_ = true;
    if (settleFrames_ < 3) {
        ++settleFrames_;
        ++framesSkipped_;
        return false;
    }

    if (frame.depthTimestampNs > 0) {
        const double lagMs = static_cast<double>(frame.timestampNs - frame.depthTimestampNs) * 1e-6;
        if (lagMs > kMaxLagMs) {
            ++framesSkipped_;
            return false;
        }
        // The same depth map republished: fusing it again at a newer pose
        // stamps one measurement twice.
        if (frame.depthTimestampNs == lastDepthTs_) {
            ++framesSkipped_;
            return false;
        }
        lastDepthTs_ = frame.depthTimestampNs;
    }

    ++frameId_;
    const int dw = frame.depthWidth;
    const int dh = frame.depthHeight;
    const float* m = frame.depthTransform;
    const float kfx = frame.Kdepth.fx, kfy = frame.Kdepth.fy;
    const float kcx = frame.Kdepth.cx, kcy = frame.Kdepth.cy;
    const bool hasConf = frame.hasConfidence();
    const Mat3 R = matFromQuat(frame.qx, frame.qy, frame.qz, frame.qw);
    const Vec3 t{frame.tx, frame.ty, frame.tz};

    // Inverse of the CPU-image -> depth-texture affine, to find the colour and
    // event pixel of each depth sample.
    float det = m[0] * m[4] - m[1] * m[3];
    float i0 = 1.f, i1 = 0.f, i3 = 0.f, i4 = 1.f;
    if (std::fabs(det) > 1e-6f) {
        i0 = m[4] / det;
        i1 = -m[1] / det;
        i3 = -m[3] / det;
        i4 = m[0] / det;
    } else {
        det = 1.f;
    }

    auto depthAt = [&](int x, int y) -> float {
        if (x < 0 || y < 0 || x >= dw || y >= dh) return 0.f;
        const size_t idx = static_cast<size_t>(y) * dw + x;
        if (hasConf && frame.confidence[idx] < 128) return 0.f;
        return static_cast<float>(frame.depthMm[idx]) * 0.001f;
    };

    // Full depth grid on small maps, every second pixel on larger ones; the
    // cell size is the resolution limit anyway.
    const int step = (dw * dh > 20000) ? 2 : 1;
    int fused = 0;
    for (int y = 0; y < dh; y += step) {
        for (int x = 0; x < dw; x += step) {
            const float d = depthAt(x, y);
            if (d < kMinDepthM || d > kMaxDepthM) continue;
            int agree = 0;
            const float tol = d * kNeighbourTol;
            const float n0 = depthAt(x - 1, y), n1 = depthAt(x + 1, y);
            const float n2 = depthAt(x, y - 1), n3 = depthAt(x, y + 1);
            if (n0 > 0.f && std::fabs(n0 - d) < tol) ++agree;
            if (n1 > 0.f && std::fabs(n1 - d) < tol) ++agree;
            if (n2 > 0.f && std::fabs(n2 - d) < tol) ++agree;
            if (n3 > 0.f && std::fabs(n3 - d) < tol) ++agree;
            if (agree < 2) continue;

            // Depth pixel -> normalised CPU image coordinates.
            const float u = (x + 0.5f) / dw - m[2];
            const float v = (y + 0.5f) / dh - m[5];
            const float nx = i0 * u + i1 * v;
            const float ny = i3 * u + i4 * v;
            if (nx < 0.f || nx >= 1.f || ny < 0.f || ny >= 1.f) continue;

            bool edge = false;
            if (events && eventW > 0 && eventH > 0) {
                const int ex = std::min(eventW - 1, static_cast<int>(nx * eventW));
                const int ey = std::min(eventH - 1, static_cast<int>(ny * eventH));
                // The depth pixel covers ~2x2 event pixels at 160x90 -> 320x240.
                for (int oy = 0; oy <= 1 && !edge; ++oy) {
                    for (int ox = 0; ox <= 1 && !edge; ++ox) {
                        const int sx = std::min(eventW - 1, ex + ox);
                        const int sy = std::min(eventH - 1, ey + oy);
                        edge = events[static_cast<size_t>(sy) * eventW + sx] != 0;
                    }
                }
            }

            uint8_t r, g, b;
            sampleColour(frame, nx, ny, r, g, b);

            // CV camera (Y down, Z forward) -> ARCore GL camera -> world.
            const float X = (x + 0.5f - kcx) / kfx * d;
            const float Y = (y + 0.5f - kcy) / kfy * d;
            const Vec3 world = R * Vec3{X, -Y, -d} + t;
            addSample(world.x, world.y, world.z, r, g, b, edge);
            ++fused;
        }
    }

    ++framesIntegrated_;
    const float ms = std::chrono::duration<float, std::milli>(
                         std::chrono::steady_clock::now() - start).count();
    integrateMs_ = integrateMs_ <= 0.f ? ms : integrateMs_ * 0.85f + ms * 0.15f;
    publish(false);
    return fused > 0;
}

void PointMap::publish(bool force) {
    const double now = nowSeconds();
    // Bigger maps are republished less often: copying and uploading 300k
    // points every 200 ms would cost more than the integration itself.
    const double interval = 0.20 + 0.25 * static_cast<double>(cells_.size()) / 100000.0;
    if (!force && now - lastPublish_ < interval) return;
    lastPublish_ = now;

    auto mesh = std::make_shared<MeshData>();
    mesh->vertices.reserve(cells_.size());
    float mn[3] = {1e30f, 1e30f, 1e30f};
    float mx[3] = {-1e30f, -1e30f, -1e30f};
    int edges = 0;
    for (const Cell& c : cells_) {
        if (c.hits < kMinHits) continue;
        MeshVertex v{};
        v.px = c.x; v.py = c.y; v.pz = c.z;
        v.nx = 0.f; v.ny = 1.f; v.nz = 0.f;
        v.r = c.r; v.g = c.g; v.b = c.b;
        // Contour cell: a meaningful share of its observations fired an event.
        const bool edge = c.edgeHits >= 2 && c.edgeHits * 4 >= c.hits;
        v.a = edge ? 255 : 150;
        if (edge) ++edges;
        mesh->vertices.push_back(v);
        mn[0] = std::min(mn[0], c.x); mn[1] = std::min(mn[1], c.y); mn[2] = std::min(mn[2], c.z);
        mx[0] = std::max(mx[0], c.x); mx[1] = std::max(mx[1], c.y); mx[2] = std::max(mx[2], c.z);
    }
    mesh->version = ++version_;
    mesh->triangleCount = 0;

    std::lock_guard<std::mutex> lock(snapMutex_);
    snapshot_ = mesh;
    hasBounds_ = !mesh->vertices.empty();
    if (hasBounds_) {
        bounds_[0] = mn[0]; bounds_[1] = mn[1]; bounds_[2] = mn[2];
        bounds_[3] = mx[0]; bounds_[4] = mx[1]; bounds_[5] = mx[2];
    }
    stats_.visiblePoints = static_cast<int>(mesh->vertices.size());
    stats_.edgePoints = edges;
    stats_.cells = static_cast<int>(cells_.size());
    stats_.integrateMs = integrateMs_;
    stats_.framesIntegrated = framesIntegrated_;
    stats_.framesSkipped = framesSkipped_;
    stats_.full = cells_.size() >= kMaxCells;
}

std::shared_ptr<const MeshData> PointMap::snapshot() const {
    std::lock_guard<std::mutex> lock(snapMutex_);
    return snapshot_;
}

std::shared_ptr<const std::vector<float>> PointMap::trajectory() const {
    std::lock_guard<std::mutex> lock(snapMutex_);
    return trajSnapshot_;
}

bool PointMap::cameraPose(float out[16]) const {
    std::lock_guard<std::mutex> lock(snapMutex_);
    if (!hasPose_) return false;
    std::memcpy(out, pose_, sizeof(pose_));
    return true;
}

bool PointMap::bounds(float out[6]) const {
    std::lock_guard<std::mutex> lock(snapMutex_);
    if (!hasBounds_) return false;
    std::memcpy(out, bounds_, sizeof(bounds_));
    return true;
}

PointMap::Stats PointMap::stats() const {
    std::lock_guard<std::mutex> lock(snapMutex_);
    return stats_;
}

bool PointMap::exportPly(const std::string& path) const {
    const auto snap = snapshot();
    if (!snap || snap->vertices.empty()) return false;
    FILE* f = std::fopen(path.c_str(), "wb");
    if (!f) return false;
    std::fprintf(f,
                 "ply\nformat binary_little_endian 1.0\n"
                 "comment NeuroVision measured point map (ARCore world, metres)\n"
                 "comment cell=%.3f m, min_observations=%d\n"
                 "element vertex %zu\n"
                 "property float x\nproperty float y\nproperty float z\n"
                 "property uchar red\nproperty uchar green\nproperty uchar blue\n"
                 "property uchar alpha\n"
                 "end_header\n",
                 static_cast<double>(kCellSize), static_cast<int>(kMinHits),
                 snap->vertices.size());
    bool ok = true;
    std::vector<uint8_t> buf;
    buf.reserve(16 * 4096);
    for (size_t i = 0; i < snap->vertices.size() && ok; ++i) {
        const MeshVertex& v = snap->vertices[i];
        uint8_t rec[16];
        std::memcpy(rec + 0, &v.px, 4);
        std::memcpy(rec + 4, &v.py, 4);
        std::memcpy(rec + 8, &v.pz, 4);
        rec[12] = v.r; rec[13] = v.g; rec[14] = v.b; rec[15] = v.a;
        buf.insert(buf.end(), rec, rec + 16);
        if (buf.size() >= 16 * 4096) {
            ok = std::fwrite(buf.data(), 1, buf.size(), f) == buf.size();
            buf.clear();
        }
    }
    if (ok && !buf.empty()) ok = std::fwrite(buf.data(), 1, buf.size(), f) == buf.size();
    if (std::fclose(f) != 0) ok = false;
    return ok;
}

bool PointMap::exportTrajectoryCsv(const std::string& path) const {
    const auto traj = trajectory();
    if (!traj || traj->empty()) return false;
    FILE* f = std::fopen(path.c_str(), "w");
    if (!f) return false;
    std::fprintf(f, "index,x,y,z\n");
    for (size_t i = 0; i + 2 < traj->size(); i += 3) {
        std::fprintf(f, "%zu,%.4f,%.4f,%.4f\n", i / 3, static_cast<double>((*traj)[i]),
                     static_cast<double>((*traj)[i + 1]), static_cast<double>((*traj)[i + 2]));
    }
    return std::fclose(f) == 0;
}

}  // namespace recon
