#!/usr/bin/env bash
# Recompile the Vulkan shaders to SPIR-V (needs glslangValidator from the Vulkan SDK).
# vkpath.comp includes the lighting shared with the OpenGL tracer from the main shaders folder.
set -euo pipefail
cd "$(dirname "$0")/.."
GLSLANG=$(command -v glslangValidator || command -v glslang || echo "/c/MinecraftBetaRaytracing/glslang-16.6.0/bin/glslang.exe")
SH=src/main/resources/assets/betapt/shaders
"$GLSLANG" -V --target-env vulkan1.2 -I"$SH" src/vk/glsl/vkpath.comp -o src/vk/resources/vkpath.spv
"$GLSLANG" -V --target-env vulkan1.2 -I"$SH" src/vk/glsl/vkpath_ser.rgen -o src/vk/resources/vkpath_ser.spv
