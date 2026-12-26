#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:globals.glsl>
#include <minecraft:dynamictransforms.glsl>

uniform sampler2D Sampler0;

layout(location = 0) in vec3 skyDir;

layout(location = 0) out vec4 fragColor;

// The dome texture is an equirectangular collage of real brushwork cut from Van Gogh's
// Starry Night (swirls, ringed stars, crescent moon, hills, village, cypresses), wrapped around
// the whole celestial sphere. Every feature lives at a fixed world direction, so turning the
// camera reveals the other side of the painting just like looking around a real sky.

vec3 dirAzEl(float azDeg, float elDeg) {
    float a = radians(azDeg);
    float e = radians(elDeg);
    return vec3(cos(e) * sin(a), sin(e), cos(e) * cos(a));
}

// Rotates the sampling direction around a world-anchored axis, fading out smoothly towards
// the radius so neighbouring paint is never torn.
vec3 spinAround(vec3 d, float azDeg, float elDeg, float angle, float radius) {
    vec3 axis = normalize(dirAzEl(azDeg, elDeg));
    float dist = acos(clamp(dot(d, axis), -1.0, 1.0));
    float w = smoothstep(radius, radius * 0.30, dist);
    if (w <= 0.0001) {
        return d;
    }
    float a = angle * w;
    float c = cos(a);
    float s = sin(a);
    return normalize(d * c + cross(axis, d) * s + axis * dot(axis, d) * (1.0 - c));
}

// Soft golden pulse on one of the painted stars.
float twinkle(vec3 d, float azDeg, float elDeg, float seed, float t) {
    float ang = acos(clamp(dot(d, normalize(dirAzEl(azDeg, elDeg))), -1.0, 1.0));
    float core = exp(-pow(ang / 0.032, 2.0));
    float halo = exp(-pow(ang / 0.085, 2.0)) * 0.38;
    float pulse = 0.5 + 0.5 * sin(t * 1.8 + seed * 2.4);
    return (core + halo) * (0.035 + 0.115 * pulse);
}

void main() {
    vec3 d = normalize(skyDir);
    float ticks = GameTime * 24000.0;
    float t = ticks * 0.022;

    // 1. Living swirls: the painted spirals slowly twist back and forth (roughly +-15 degrees)
    //    around their fixed world axes, like a painting that breathes.
    vec3 dir = d;
    dir = spinAround(dir,   0.0, 37.0, radians(17.0) * sin(t * 0.62),        radians(21.0));
    dir = spinAround(dir,  22.0, 29.0, radians(14.0) * sin(t * 0.74 + 1.3),  radians(11.0));
    dir = spinAround(dir, 100.0, 41.0, radians(17.0) * sin(t * 0.58 + 2.1),  radians(21.0));
    dir = spinAround(dir,-105.0, 39.0, radians(17.0) * sin(t * 0.66 + 3.4),  radians(20.0));
    dir = spinAround(dir, 172.0, 41.0, radians(17.0) * sin(t * 0.60 + 4.7),  radians(22.0));
    dir = spinAround(dir,-150.0, 34.0, radians(14.0) * sin(t * 0.72 + 5.2),  radians(11.0));
    dir = spinAround(dir,  62.0, 30.0, radians(13.0) * sin(t * 0.78 + 0.9),  radians(10.0));
    dir = spinAround(dir, 137.0, 27.0, radians(13.0) * sin(t * 0.70 + 2.7),  radians(10.0));

    // Tiny whole-sky sway so the brushwork feels alive while staying world-anchored.
    float sway = 0.008 * sin(t * 0.37 + d.y * 2.0);
    float cs = cos(sway);
    float ss = sin(sway);
    dir = normalize(vec3(dir.x * cs + dir.z * ss, dir.y, -dir.x * ss + dir.z * cs));

    // 2. Equirectangular sampling of the painted dome.
    float az = atan(dir.x, dir.z);
    float el = asin(clamp(dir.y, -1.0, 1.0));
    vec2 uv = vec2(0.5 + az / 6.28318530718, 0.5 - el / 3.14159265359);
    vec3 col = texture(Sampler0, uv).rgb;

    // 3. Blur the equirect pinch a little right at the zenith / nadir.
    float polar = smoothstep(0.90, 0.995, abs(dir.y));
    if (polar > 0.001) {
        vec3 acc = col * 2.0;
        acc += texture(Sampler0, uv + vec2( 0.0025, 0.0)).rgb;
        acc += texture(Sampler0, uv + vec2(-0.0025, 0.0)).rgb;
        acc += texture(Sampler0, uv + vec2( 0.0075, 0.0)).rgb;
        acc += texture(Sampler0, uv + vec2(-0.0075, 0.0)).rgb;
        col = mix(col, acc / 6.0, polar);
    }

    // 4. Twinkling ringed stars (anchored to the same directions where the star crops were placed).
    float tw = 0.0;
    tw += twinkle(d,  -17.0, 20.0, 0.3, t);
    tw += twinkle(d,  -27.0, 56.0, 1.1, t);
    tw += twinkle(d,   12.0, 51.0, 2.4, t);
    tw += twinkle(d,  -50.0, 62.0, 3.2, t);
    tw += twinkle(d,  -41.0, 41.0, 4.0, t);
    tw += twinkle(d,   41.0, 38.0, 5.3, t);
    tw += twinkle(d,  104.0, 30.0, 6.1, t);
    tw += twinkle(d,  152.0, 42.0, 7.7, t);
    tw += twinkle(d,  -95.0, 52.0, 8.4, t);
    tw += twinkle(d, -166.0, 23.0, 9.2, t);
    tw += twinkle(d,   76.0, 52.0, 10.6, t);
    col += vec3(1.0, 0.86, 0.46) * tw;

    // 5. The crescent moon breathes a faint golden aura.
    float moonAng = acos(clamp(dot(d, normalize(dirAzEl(31.0, 41.0))), -1.0, 1.0));
    float moonGlow = exp(-pow(moonAng / 0.17, 2.0));
    col += vec3(1.0, 0.72, 0.28) * moonGlow * (0.025 + 0.035 * (0.5 + 0.5 * sin(t * 1.05)));

    // 6. Lift saturation and brightness a touch so the cobalt brushwork glows like the painting.
    col = clamp(col * 1.06, 0.0, 1.0);
    float lum = dot(col, vec3(0.299, 0.587, 0.114));
    col = clamp(mix(vec3(lum), col, 1.13), 0.0, 1.0);

    // 7. Gentle breathing of the whole canvas.
    col *= 0.975 + 0.025 * sin(t * 0.85 + d.x * 3.0);

    fragColor = vec4(clamp(col, 0.0, 1.0), ColorModulator.a);
}
