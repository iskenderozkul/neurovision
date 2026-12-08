#pragma once

#include <string>

#include "mesh/mesher.h"

namespace recon {

// Reads a model written by this app (or any simple PLY/OBJ) back into a
// MeshData for the in-app viewer. Supports PLY ascii and binary_little_endian
// with float/double/uchar/int vertex properties (x y z, optional nx ny nz,
// red green blue [alpha]) and optional face lists; OBJ "v x y z [r g b]" and
// "f" lines (fan-triangulated). Files without faces load as point clouds.
// Returns false (and leaves `out` empty) on any parse error.
bool loadModel(const std::string& path, MeshData& out, std::string& error);

}  // namespace recon
