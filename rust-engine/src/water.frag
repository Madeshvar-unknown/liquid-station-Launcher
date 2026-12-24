#version 300 es
precision highp float;
in vec2 uv;
uniform sampler2D station;
uniform sampler2D water_normal;
uniform sampler2D caustics;
uniform highp float time;
out vec4 color;

float shorelineY(float x) {
    // Source-art UVs. Follow the island, platform, then the underside of the train.
    float y = mix(0.604, 0.592, smoothstep(0.30, 0.63, x));
    y = mix(y, 0.573, smoothstep(0.74, 0.90, x));
    return mix(y, 0.542, smoothstep(0.90, 0.95, x));
}

void main() {
    float shoreDistance = uv.y - shorelineY(uv.x);
    // Keep displacement and light off the structure even when the normal pushes
    // the sample up or sideways. The mesh starts above this whole transition.
    float water = smoothstep(0.004, 0.036, shoreDistance);
    if (water == 0.0) discard;

    float depth = clamp((uv.y - 0.54) / 0.46, 0.0, 1.0);
    vec2 lutUV = vec2(
        (uv.x - 0.5) * mix(3.5, 2.5, sqrt(depth)),
        pow(max(depth, 0.0001), 0.66) * 3.0);
    // Integer numbers of LUT cycles per 3600 seconds keep the time wrap seamless.
    mediump vec2 n1 = texture(water_normal, lutUV + time * vec2(0.065, -0.045)).rg;
    mediump vec2 n2 = texture(water_normal, lutUV * 0.8 + time * vec2(-0.0475, 0.050) + 0.37).rg;
    mediump vec2 gradient = (n1 - 128.0 / 255.0) + (n2 - 128.0 / 255.0);

    // The submerged rails converge under the train. Retain their edge contrast
    // by reducing both refraction and shimmer around each painted rail.
    float railA = abs(uv.y - (0.675 - 0.117 * uv.x));
    float railB = abs(uv.y - (0.729 - 0.175 * uv.x));
    float rail = (1.0 - smoothstep(0.004, 0.016, min(railA, railB)))
        * (1.0 - smoothstep(0.76, 0.91, uv.x));
    float edge = smoothstep(0.0, 0.008, min(min(uv.x, 1.0 - uv.x), 1.0 - uv.y));
    vec2 displacement = gradient * vec2(0.006, 0.004)
        * mix(0.55, 1.0, depth) * (1.0 - 0.65 * rail) * edge;
    mediump vec3 base = texture(station, uv + displacement).rgb;

    mediump float ridge = texture(caustics, lutUV * 0.8 + time * vec2(0.045, -0.0375)).r;
    mediump float caustic = smoothstep(0.20, 0.85, ridge);
    mediump vec3 normal = normalize(vec3(-gradient * 0.38, 1.0));
    mediump vec3 sun = normalize(vec3(-0.35, -0.58, 0.74));
    mediump float sheen = pow(max(dot(normal, sun), 0.0), 4.0);
    // Screen-style lift with per-channel headroom preserves the painted highlights.
    mediump float gain = (0.09 * caustic + 0.025 * sheen)
        * mix(0.35, 1.0, depth) * (1.0 - 0.5 * rail);
    mediump vec3 lit = base + (1.0 - base) * vec3(0.45, 0.82, 1.0) * gain;
    color = vec4(lit, water);
}
