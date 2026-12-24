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
    // Wide feathered shoreline: displacement and shimmer reach zero at the
    // island, platform, and train hull while alpha eases in over open water.
    float water = smoothstep(0.006, 0.090, shoreDistance);
    if (water == 0.0) discard;

    float depth = clamp((uv.y - 0.54) / 0.46, 0.0, 1.0);
    // Perspective tiling: finer near the horizon/train (4.0x), broader in the
    // open foreground above the dock (3.0x).
    vec2 lutUV = vec2(
        (uv.x - 0.5) * mix(4.0, 3.0, sqrt(depth)),
        pow(max(depth, 0.0001), 0.66) * 3.0);
    // A: primary cohesive downstream drift (+0.095, +0.045) UV/s.
    // B: 1.63x rotated 40 deg, drifting (+0.055, -0.072) UV/s so the two taps
    // never form mirrored, braided interference.
    const vec2 NEUTRAL = vec2(128.0 / 255.0);
    mediump vec2 n1 = texture(water_normal, lutUV + time * vec2(0.095, 0.045)).rg;
    vec2 lutB = mat2(0.766044, 0.642788, -0.642788, 0.766044) * lutUV * 1.63;
    mediump vec2 n2 = texture(water_normal, lutB + time * vec2(0.055, -0.072) + 0.37).rg;
    mediump vec2 gradient = (n1 - NEUTRAL) + (n2 - NEUTRAL);

    // The submerged rails converge under the train. Feather both rail bands
    // widely and hold refraction <= 0.0015 UV along their centerlines.
    float railA = abs(uv.y - (0.675 - 0.117 * uv.x));
    float railB = abs(uv.y - (0.729 - 0.175 * uv.x));
    float rail = (1.0 - smoothstep(0.014, 0.058, min(railA, railB)))
        * (1.0 - smoothstep(0.70, 0.94, uv.x));
    float edge = smoothstep(0.012, 0.075, min(min(uv.x, 1.0 - uv.x), 1.0 - uv.y));

    // Open foreground water refraction up to 0.0075 UV (~8 px), tapering to
    // <= 0.0012 UV on the rail centerlines and 0 at shoreline/frame edges.
    mediump vec2 weighted = gradient * vec2(0.0060, 0.0040);
    weighted *= min(1.0, 0.0075 / max(length(weighted), 0.00001));
    vec2 displacement = weighted
        * mix(0.35, 1.0, depth)
        * mix(1.0, 0.16, rail)
        * water * edge;
    mediump vec3 base = texture(station, clamp(uv + displacement, 0.0, 1.0)).rgb;

    // Broad smooth wave field driven by the rotated normal layers + soft
    // caustics (0.62x scale) scrolling (+0.075, +0.030) UV/s.
    mediump float flow = texture(
        caustics, lutUV * 0.62 + time * vec2(0.075, 0.030)).r;
    mediump float swell = dot(n1 - NEUTRAL, vec2(1.25, 0.75))
        + dot(n2 - NEUTRAL, vec2(0.95, -0.65));
    mediump float wave = clamp(swell * 1.45 + (flow - 0.5) * 1.25, -1.0, 1.0);
    mediump float trough = smoothstep(0.10, 0.85, -wave);
    mediump float crest = smoothstep(0.10, 0.85, wave);

    // Gentle near horizon, livelier in the open foreground above the dock.
    mediump float taper = water * edge * mix(0.55, 1.0, depth);
    // Troughs darken ~8% toward deep cool teal-blue; crests brighten ~10-12%
    // toward soft sunlit sky-aqua, using self-tinted mixes (never white add).
    mediump vec3 deepTeal = base * vec3(0.88, 0.92, 0.98);
    mediump vec3 skyAqua = base * vec3(1.10, 1.12, 1.09)
        + vec3(0.005, 0.013, 0.015) * (1.0 - base);
    mediump vec3 lit = mix(base, deepTeal, trough * taper);
    lit = mix(lit, skyAqua, crest * taper);

    // Smooth headroom roll-off: cap peak luminance below 0.95 with no clipped
    // white bands or pinpoint sparkles.
    mediump float lum = dot(lit, vec3(0.299, 0.587, 0.114));
    const mediump float KNEE = 0.72;
    const mediump float CEIL = 0.94;
    if (lum > KNEE) {
        mediump float rolled = KNEE + (CEIL - KNEE)
            * (1.0 - exp(-(lum - KNEE) / (CEIL - KNEE)));
        lit *= rolled / max(lum, 0.0001);
    }
    color = vec4(clamp(lit, 0.0, 1.0), water);
}
