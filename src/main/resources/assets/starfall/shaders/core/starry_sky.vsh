#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

layout(location = 0) in vec3 Position;

layout(location = 0) out vec3 skyDir;

void main() {
    // The dome is a real 3D mesh around the camera. ModelViewMat carries the camera rotation,
    // so the painted sky is world-anchored and turns correctly as the player looks around.
    skyDir = Position;
    gl_Position = ProjMat * ModelViewMat * vec4(Position * 4.0, 1.0);
}
