#include "core/perception_selftest.h"

#include <algorithm>
#include <cmath>
#include <cstdarg>
#include <cstdio>
#include <ctime>
#include <string>
#include <vector>

#include "core/frame.h"
#include "event/event_engine.h"
#include "motion/motion_engine.h"
#include "pointmap/point_map.h"

namespace recon {
namespace {

constexpr int kWidth = 320;
constexpr int kHeight = 240;

// High-contrast checkerboard with a small deterministic texture so the corner
// detector has real gradients and LK has a non-degenerate structure tensor.
// shift>0 moves the content right in the image.
void makePattern(std::vector<uint8_t>& img, int shift) {
    img.resize(static_cast<size_t>(kWidth) * kHeight);
    for (int y = 0; y < kHeight; ++y) {
        for (int x = 0; x < kWidth; ++x) {
            const int sx = x - shift;
            int v = (((sx / 16) + (y / 16)) % 2 == 0) ? 215 : 45;
            v += ((sx * 13 + y * 7) % 15) - 7;
            img[static_cast<size_t>(y) * kWidth + x] =
                static_cast<uint8_t>(std::clamp(v, 0, 255));
        }
    }
}

struct Check {
    bool ok;
    std::string line;
};

Check check(const char* name, bool ok, const std::string& detail) {
    Check r;
    r.ok = ok;
    r.line = std::string(name) + std::string(24 - std::min<size_t>(23, std::string(name).size()), ' ') +
             (ok ? "PASS  " : "FAIL  ") + detail;
    return r;
}

std::string fmt(const char* format, ...) {
    char buffer[256];
    va_list args;
    va_start(args, format);
    std::vsnprintf(buffer, sizeof(buffer), format, args);
    va_end(args);
    return std::string(buffer);
}

}  // namespace

std::string runPerceptionSelfTest() {
    std::vector<Check> checks;
    std::string report;

    // ---------------- Event engine ----------------
    {
        nv::EventEngine events;
        std::vector<uint8_t> frame;
        makePattern(frame, 0);
        const int seedEvents =
            events.process(frame.data(), kWidth, kHeight, kWidth, 0);
        const int sameEvents =
            events.process(frame.data(), kWidth, kHeight, kWidth, 33000000LL);
        checks.push_back(check(
            "event_static", seedEvents == 0 && sameEvents == 0,
            fmt("seed=%d identical_frame=%d expected=0", seedEvents, sameEvents)));

        makePattern(frame, 6);
        const int movedEvents =
            events.process(frame.data(), kWidth, kHeight, kWidth, 66000000LL);
        const nv::EventStats moved = events.stats();
        checks.push_back(check(
            "event_motion", movedEvents > 1000,
            fmt("events=%d pos=%d neg=%d", movedEvents, moved.posCount,
                moved.negCount)));
        report += fmt("  event stats: rate=%.0f ev/s density=%.3f mean|dL|=%.2f ms=%.2f\n",
                      moved.eventRate, moved.density, moved.meanMagnitude,
                      moved.processMs);

        // A higher threshold must not produce more events on the same content.
        std::vector<uint8_t> frameA;
        makePattern(frameA, 0);
        events.setThreshold(0.8f);
        events.reset();
        events.process(frameA.data(), kWidth, kHeight, kWidth, 99000000LL);
        std::vector<uint8_t> frameB;
        makePattern(frameB, 6);
        const int highThresholdEvents =
            events.process(frameB.data(), kWidth, kHeight, kWidth, 132000000LL);
        checks.push_back(check(
            "event_threshold", highThresholdEvents <= movedEvents,
            fmt("C=0.8 -> %d, C=0.2 -> %d", highThresholdEvents, movedEvents)));
    }

    // ---------------- Motion engine ----------------
    {
        nv::MotionEngine motion;
        std::vector<uint8_t> a;
        std::vector<uint8_t> b;
        makePattern(a, 0);
        makePattern(b, 4);
        motion.process(a.data(), kWidth, kHeight, kWidth, 0);
        motion.process(b.data(), kWidth, kHeight, kWidth, 33000000LL);
        const nv::MotionStats s = motion.stats();
        checks.push_back(check(
            "motion_right", s.flowDx > 2.f && s.flowDx < 6.f && s.direction == 1 &&
                                s.featureCount >= 20,
            fmt("dx=%.2f dy=%.2f dir=%d features=%d", s.flowDx, s.flowDy,
                s.direction, s.featureCount)));
        report += fmt("  motion right: attempted=%d tracked=%.0f%% speed=%.1f px/s ms=%.2f\n",
                      s.attempted, s.trackedShare * 100.f, s.speedPxPerS,
                      s.processMs);

        std::vector<uint8_t> c;
        // After frame b (shift +4), return to the original pattern: the true
        // frame-to-frame displacement back to `still` is -4 px.
        makePattern(c, 0);
        motion.process(c.data(), kWidth, kHeight, kWidth, 66000000LL);
        const nv::MotionStats l = motion.stats();
        checks.push_back(check(
            "motion_left", l.flowDx < -2.f && l.flowDx > -6.f && l.direction == 2,
            fmt("dx=%.2f dy=%.2f dir=%d", l.flowDx, l.flowDy, l.direction)));

        std::vector<uint8_t> still;
        makePattern(still, 0);
        motion.process(still.data(), kWidth, kHeight, kWidth, 99000000LL);
        motion.process(still.data(), kWidth, kHeight, kWidth, 132000000LL);
        const nv::MotionStats st = motion.stats();
        checks.push_back(check(
            "motion_static",
            std::fabs(st.flowDx) < 1.f && std::fabs(st.flowDy) < 1.f &&
                st.direction == 0,
            fmt("dx=%.2f dy=%.2f dir=%d", st.flowDx, st.flowDy, st.direction)));
    }

    // ---------------- Point map (synthetic test input only) ----------------
    {
        constexpr int kCamW = 640, kCamH = 480, kDw = 160, kDh = 120;
        auto makeFrame = [&](int64_t ts, float tx) {
            FrameInput f;
            f.width = kCamW;
            f.height = kCamH;
            f.y.assign(static_cast<size_t>(kCamW) * kCamH, 120);
            f.u.assign(static_cast<size_t>(kCamW / 2) * (kCamH / 2), 128);
            f.v.assign(static_cast<size_t>(kCamW / 2) * (kCamH / 2), 128);
            f.timestampNs = ts;
            f.depthTimestampNs = ts;
            f.tx = tx;
            f.tracking = true;
            f.depthWidth = kDw;
            f.depthHeight = kDh;
            f.depthMm.assign(static_cast<size_t>(kDw) * kDh, 1000);  // wall at 1 m
            for (int y = 40; y < 80; ++y)
                for (int x = 60; x < 100; ++x) f.depthMm[static_cast<size_t>(y) * kDw + x] = 600;
            f.depthMm[static_cast<size_t>(20) * kDw + 20] = 2000;  // isolated flyer
            f.Kdepth.fx = 120.f; f.Kdepth.fy = 120.f;
            f.Kdepth.cx = 80.f;  f.Kdepth.cy = 60.f;
            f.Kdepth.width = kDw; f.Kdepth.height = kDh;
            return f;
        };
        std::vector<int8_t> ev(static_cast<size_t>(kWidth) * kHeight, 0);
        for (int y = 0; y < kHeight; ++y)
            for (int x = 0; x < kWidth / 2; ++x) ev[static_cast<size_t>(y) * kWidth + x] = 1;

        PointMap map;
        int64_t ts = 1000000000LL;
        for (int i = 0; i < 3; ++i, ts += 33000000LL) map.integrate(makeFrame(ts, 0.f), ev.data(), kWidth, kHeight);
        map.integrate(makeFrame(ts, 0.f), ev.data(), kWidth, kHeight);
        ts += 33000000LL;
        const auto once = map.snapshot();
        // Force a publish of the single-observation state.
        PointMap::Stats s1 = map.stats();
        (void)s1;
        map.integrate(makeFrame(ts, 0.001f), ev.data(), kWidth, kHeight);
        ts += 33000000LL;
        // Another frame after the publish interval makes the snapshot current.
        struct timespec pause{0, 260000000};
        nanosleep(&pause, nullptr);
        map.integrate(makeFrame(ts, 0.002f), ev.data(), kWidth, kHeight);
        ts += 33000000LL;
        const auto snap = map.snapshot();
        const PointMap::Stats s = map.stats();
        float zmin = 0.f, zmax = -10.f;
        int far = 0;
        for (const auto& v : snap->vertices) {
            zmin = std::min(zmin, v.pz);
            zmax = std::max(zmax, v.pz);
            if (v.pz < -1.5f) ++far;
        }
        checks.push_back(check(
            "pmap_accumulate", s.visiblePoints > 1000 && zmin > -1.05f && zmax < -0.55f,
            fmt("visible=%d cells=%d z=[%.3f,%.3f]", s.visiblePoints, s.cells, zmin, zmax)));
        checks.push_back(check("pmap_flyer_rejected", far == 0, fmt("far_points=%d", far)));
        checks.push_back(check(
            "pmap_contour_share",
            s.edgePoints > 0 && s.edgePoints < s.visiblePoints,
            fmt("contour=%d of %d (left half fired)", s.edgePoints, s.visiblePoints)));
        report += fmt("  point map: first_publish=%zu integrate=%.2f ms traj=%d\n",
                      once ? once->vertices.size() : 0, s.integrateMs, s.trajectoryPoints);

        // A one-metre pose jump between frames is a relocalisation: new map.
        map.integrate(makeFrame(ts, 1.5f), ev.data(), kWidth, kHeight);
        const PointMap::Stats after = map.stats();
        checks.push_back(check("pmap_relocalise_reset", after.cells == 0,
                               fmt("cells_after_jump=%d", after.cells)));
    }

    int passed = 0;
    for (const auto& c : checks) {
        if (c.ok) ++passed;
    }
    report += fmt("perception_selftest=%s checks=%d/%d\n",
                  passed == static_cast<int>(checks.size()) ? "pass" : "fail",
                  passed, static_cast<int>(checks.size()));
    for (const auto& c : checks) {
        report += c.line;
        report += "\n";
    }
    return report;
}

}  // namespace recon
