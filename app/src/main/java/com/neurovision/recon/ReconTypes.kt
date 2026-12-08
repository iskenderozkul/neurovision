package com.neurovision.recon

import android.graphics.Bitmap

/**
 * Render modes handed to the native overlay shader.
 * [nativeId] must stay in sync with GLRenderer::render in gl/renderer.cpp.
 *
 * 0 AR overlay, 1 wireframe, 2 normals, 3 depth heatmap, 7 camera only.
 * The 3D world screen is drawn by NativeRecon.renderWorld instead.
 */
enum class RenderMode(val title: String, val nativeId: Int) {
    AR_OVERLAY("Mesh", 0),
    WIREFRAME("Tel", 1),
    NORMALS("Normal", 2),
    DEPTH_HEATMAP("Uzaklık", 3),
    CAMERA_ONLY("Kamera", 7);

    fun next(): RenderMode = values()[(ordinal + 1) % values().size]
}

/** Layer bits for NativeRecon.renderWorld; must match GLRenderer::kWorld*. */
object WorldLayers {
    const val MESH = 1
    const val POINTS = 2
    const val EDGES_ONLY = 4
    const val TRAJECTORY = 8
    const val GRID = 16
    const val FRUSTUM = 32
    const val VIEW_LOADED = 64
    const val DEFAULT = MESH or POINTS or TRAJECTORY or GRID or FRUSTUM
}

/** Accumulated world model numbers (point map + trajectory). */
data class WorldMetrics(
    val visiblePoints: Int = 0,
    val cells: Int = 0,
    val contourPoints: Int = 0,
    val trajectoryPoints: Int = 0,
    val trajectoryLengthM: Float = 0f,
    val framesIntegrated: Int = 0,
    val integrateMs: Float = 0f,
    val perceptionFps: Float = 0f,
    val mapFull: Boolean = false,
    val loadedVertices: Int = 0,
    val loadedTriangles: Int = 0,
    val viewingLoaded: Boolean = false
)

/** World-locked AR anchor as exposed to the UI. */
data class ReconAnchor(
    val id: Long,
    val label: String,
    val x: Float,
    val y: Float,
    val z: Float
)

/** Bottom navigation of the app. */
enum class NeuroScreen(val title: String) {
    LIVE("Canlı"),
    EVENTS("Event"),
    DEPTH("Derinlik"),
    WORLD("3D"),
    DIAG("Tanı")
}

/**
 * Stage 1/2 perception snapshot. Every number is measured on the native
 * worker: event counts and rate from the software DVS, flow from pyramidal
 * Lucas-Kanade on the camera luma. Nothing here is synthesised.
 */
data class NeuroMetrics(
    val eventRate: Float = 0f,
    val eventDensity: Float = 0f,
    val positiveShare: Float = 0.5f,
    val meanMagnitude: Float = 0f,
    val eventThreshold: Float = 0.2f,
    val eventProcessMs: Float = 0f,
    val posCount: Int = 0,
    val negCount: Int = 0,
    // 0 static, 1 right, 2 left, 3 down, 4 up (image space).
    val motionDirection: Int = 0,
    val flowDx: Float = 0f,
    val flowDy: Float = 0f,
    val flowSpeedPxPerS: Float = 0f,
    val sceneChange: Float = 0f,
    val featureCount: Int = 0,
    val trackedShare: Float = 0f,
    val motionProcessMs: Float = 0f,
    val eventPreview: Bitmap? = null,
    // Quadruples (x0,y0,x1,y1) in the 320x240 event/flow grid.
    val motionTracks: List<Float> = emptyList(),
    // 320x240 grid -> screen NDC affine measured by ARCore, or null.
    val trackToNdc: FloatArray? = null
) {
    val directionLabel: String
        get() = when (motionDirection) {
            1 -> "RIGHT"
            2 -> "LEFT"
            3 -> "DOWN"
            4 -> "UP"
            else -> "STATIC"
        }
}

/**
 * Live pipeline numbers pulled from the native engine. Everything here is
 * measured: frame rate and processing time from the worker thread, geometry
 * counts from the incremental Marching Cubes snapshot, previews from the actual
 * stereo depth and confidence maps.
 */
data class ReconMetrics(
    val fps: Float = 0f,
    val processMs: Float = 0f,
    val triangles: Int = 0,
    val vertices: Int = 0,
    val keyframes: Int = 0,
    val blocks: Int = 0,
    // 0 = none yet, 1 = ARCore Depth API, 2 = native MVS fallback.
    val depthSource: Int = 0,
    // Frames the worker has processed; a value that stops advancing while
    // tracking is on identifies a stalled native stage together with [phase].
    val framesProcessed: Int = 0,
    // 0 idle, 1 prepare, 2 fuse, 3 feed, 4 integrate, 5 mesh, 6 remesh.
    val phase: Int = 0,
    // Share of the native depth grid that carried a valid sample, 0..1.
    val depthValidShare: Float = 0f,
    val tracking: Boolean = false,
    val scanning: Boolean = false,
    val depthPreview: Bitmap? = null,
    val confidencePreview: Bitmap? = null,
    val neuro: NeuroMetrics = NeuroMetrics(),
    val world: WorldMetrics = WorldMetrics(),
    val depthApiSupported: Boolean = false
) {
    val depthSourceLabel: String
        get() = when (depthSource) {
            1 -> "ARCore Depth"
            2 -> "MVS Depth"
            else -> "No depth"
        }
}
