#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:globals.glsl>

uniform sampler2D InSampler;

layout(location = 0) in vec2 texCoord;

layout(std140) uniform SamplerInfo {
    vec2 OutSize;
    vec2 InSize;
};

layout(location = 0) out vec4 fragColor;

float hash21(vec2 p) {
    p = fract(p * vec2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

void main() {
    vec2 uv = texCoord;
    float ticks = GameTime * 24000.0;
    float frame = floor(ticks * 2.0);          // ~40 Hz glitch steps
    float frameFast = floor(ticks * 5.0);      // ~100 Hz noise steps

    // Horizontal tearing: thin slices and a few huge displaced bands.
    float band = floor(uv.y * 32.0);
    float n = hash21(vec2(band, frame));
    float shift = 0.0;
    if (n > 0.70) {
        shift = (hash21(vec2(band + 17.0, frame + 3.0)) - 0.5) * 0.16;
    }
    float bigBand = floor(uv.y * 7.0);
    float bn = hash21(vec2(bigBand + 3.1, frame * 0.37 + 11.0));
    float bigShift = 0.0;
    if (bn > 0.64) {
        bigShift = (hash21(vec2(bigBand + 9.0, frame + 5.0)) - 0.5) * 0.34;
    }
    float vertical = step(0.90, hash21(vec2(frame * 0.7 + 2.0, 6.3)));
    vec2 suv = vec2(fract(uv.x + shift + bigShift), uv.y);
    if (vertical > 0.5) {
        suv.y = fract(uv.y + (hash21(vec2(frame, 8.1)) - 0.5) * 0.08);
    }

    // RGB channel separation.
    float split = 0.0022 + 0.0080 * step(0.55, n) + 0.0060 * step(0.70, bn);
    vec3 col;
    col.r = texture(InSampler, clamp(suv + vec2(split, 0.0), vec2(0.001), vec2(0.999))).r;
    col.g = texture(InSampler, clamp(suv, vec2(0.001), vec2(0.999))).g;
    col.b = texture(InSampler, clamp(suv - vec2(split, 0.0), vec2(0.001), vec2(0.999))).b;

    // CRT scanlines + rolling dark bar.
    float scan = 0.88 + 0.12 * sin(uv.y * OutSize.y * 1.35 + ticks * 24.0);
    col *= scan;
    float roll = fract(uv.y * 1.6 + ticks * 0.9);
    col *= 1.0 - 0.22 * smoothstep(0.0, 0.06, roll) * smoothstep(0.18, 0.06, roll);

    // Blocky static noise on selected rows.
    vec2 block = floor(vec2(uv.x * 180.0, uv.y * 104.0));
    float noise = hash21(block + vec2(frameFast * 1.7, frameFast * 0.9));
    float rowMask = step(0.82, hash21(vec2(floor(uv.y * 22.0), frame * 0.8 + 4.0)));
    col = mix(col, vec3(noise), rowMask * 0.62 * step(0.52, noise));

    // Sparse inverted slices.
    float invMask = step(0.93, hash21(vec2(floor(uv.y * 15.0), frame * 0.6 + 2.0)));
    col = mix(col, 1.0 - col, invMask * 0.60);

    // Blood-red error wash on a few frames.
    float redFrame = step(0.86, hash21(vec2(floor(frame * 0.5), 9.1)));
    float luma = dot(col, vec3(0.299, 0.587, 0.114));
    vec3 redWash = vec3(0.85, 0.05, 0.04) * (0.25 + 1.1 * luma);
    col = mix(col, redWash, redFrame * 0.34);

    // Drop to near-black crushed scan bands on rare frames.
    float blackBand = step(0.90, hash21(vec2(floor(uv.y * 11.0), frame * 0.9 + 7.0)));
    col *= 1.0 - blackBand * 0.65;

    // Hard horizontal glitch "tear" line.
    float tearY = hash21(vec2(frame, 21.0));
    float tear = smoothstep(0.012, 0.0, abs(uv.y - tearY));
    col = mix(col, vec3(1.0) * step(0.0, col.r - 0.2) + vec3(0.1, 0.7, 1.0) * 0.35, tear * 0.55);

    fragColor = vec4(clamp(col, 0.0, 1.0), 1.0);
}
