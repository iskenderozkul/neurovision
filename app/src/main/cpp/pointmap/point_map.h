#pragma once

#include <atomic>
#include <cstdint>
#include <memory>
#include <mutex>
#include <string>
#include <unordered_map>
#include <vector>

#include "core/frame.h"
#include "mesh/mesher.h"

namespace recon {

// Persistent, world-anchored point map.
//
// Every accepted frame unprojects *measured* ARCore depth samples into ARCore
// world space and accumulates them in a sparse voxel grid (1.5 cm cells). Each
// cell keeps a running mean of its position and colour plus how many frames
// observed it and how many of those observations sat on a software-DVS event
// (a moving contour / edge). A cell becomes visible only after it was observed
// in at least two independent frames, so single-frame noise and flyers do not
// show up as geometry. Nothing is interpolated: a pixel without a measured,
// confident depth contributes nothing.
//
// The map replaces the old per-frame "event cloud", which was rebuilt from the
// last frame only and therefore never grew into a model of the room.
class PointMap {
public:
    static constexpr float kCellSize = 0.015f;
    static constexpr size_t kMaxCells = 320000;
    static constexpr size_t kMaxTrajectory = 60000;

    struct Stats {
        int visiblePoints = 0;
        int cells = 0;
        int edgePoints = 0;
        int trajectoryPoints = 0;
        float trajectoryLengthM = 0.f;
        float integrateMs = 0.f;
        int framesIntegrated = 0;
        int framesSkipped = 0;
        bool full = false;
    };

    PointMap();

    // Drops every cell and the trajectory. Thread-safe.
    void reset();

    // Integrates one tracked frame. `events` is the 320x240 (+1/-1/0) event grid
    // of the same frame, or nullptr. Must be called from a single thread.
    // Returns true when depth samples were fused.
    bool integrate(const FrameInput& frame, const int8_t* events, int eventW, int eventH);

    // Records the camera position (also when not scanning), so the user sees
    // where the phone has been. Must be called from the integrate() thread.
    void recordPose(const FrameInput& frame);

    // Visible points as a vertex-only MeshData (a = 255 for contour points,
    // a = 150 for surface points). Republished a few times per second.
    std::shared_ptr<const MeshData> snapshot() const;

    // Camera path, xyz triples in ARCore world metres.
    std::shared_ptr<const std::vector<float>> trajectory() const;

    // Last camera pose: column-major 4x4 camera-to-world (ARCore GL camera).
    bool cameraPose(float out[16]) const;

    // Axis-aligned bounds of the visible points; false while empty.
    bool bounds(float out[6]) const;

    Stats stats() const;

    // Binary little-endian PLY (x y z float, red green blue uchar).
    bool exportPly(const std::string& path) const;
    // CSV: index,x,y,z (ARCore world metres).
    bool exportTrajectoryCsv(const std::string& path) const;

private:
    struct Cell {
        float x, y, z;       // running mean position
        uint8_t r, g, b;     // running mean colour
        uint8_t pad;
        uint16_t hits;       // frames that observed this cell (saturating)
        uint16_t edgeHits;   // of which on an event pixel
        uint32_t lastFrame;  // frame id of the last observation
    };

    void addSample(float x, float y, float z, uint8_t r, uint8_t g, uint8_t b,
                   bool edge);
    void publish(bool force);
    void sampleColour(const FrameInput& frame, float nx, float ny,
                      uint8_t& r, uint8_t& g, uint8_t& b) const;

    std::unordered_map<uint64_t, uint32_t> index_;
    std::vector<Cell> cells_;
    uint32_t frameId_ = 0;

    // Frame-to-frame continuity (own copy, independent of the TSDF worker).
    bool hasPrev_ = false;
    float prevT_[3] = {0.f, 0.f, 0.f};
    int64_t prevTs_ = 0;
    int settleFrames_ = 0;
    int64_t lastDepthTs_ = 0;

    // Trajectory under its own lock (GL thread reads it).
    std::vector<float> traj_;
    float trajLength_ = 0.f;

    double lastPublish_ = 0.0;
    int framesIntegrated_ = 0;
    int framesSkipped_ = 0;
    float integrateMs_ = 0.f;

    mutable std::mutex snapMutex_;
    std::shared_ptr<const MeshData> snapshot_;
    std::shared_ptr<const std::vector<float>> trajSnapshot_;
    float bounds_[6] = {0.f, 0.f, 0.f, 0.f, 0.f, 0.f};
    bool hasBounds_ = false;
    float pose_[16] = {1.f, 0.f, 0.f, 0.f, 0.f, 1.f, 0.f, 0.f,
                       0.f, 0.f, 1.f, 0.f, 0.f, 0.f, 0.f, 1.f};
    bool hasPose_ = false;
    Stats stats_;
    uint32_t version_ = 1u << 30;  // distinct from mesh versions
};

}  // namespace recon
