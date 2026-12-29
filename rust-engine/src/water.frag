uniform sampler2D water_normal;
uniform sampler2D caustics;

float shorelineY(float x) {
    // Source-art UVs (0.0 = top sky, 1.0 = bottom pebbles).
    // Hug the grassy island edge, concrete platform wall, train skirt, and open bay.
    float y = mix(0.596, 0.584, smoothstep(0.25, 0.40, x));
    y -= 0.012 * (1.0 - smoothstep(0.025, 0.075, x));
    y = mix(y, 0.592, smoothstep(0.42, 0.49, x));
    y = mix(y, 0.579, smoothstep(0.49, 0.65, x));
    y -= 0.024 * clamp((x - 0.765) / 0.135, 0.0, 1.0);
    return mix(y, 0.542, smoothstep(0.90, 0.94, x));
}

mediump vec3 waterColor(vec2 uv) {
    float shoreY = shorelineY(uv.x);
    float shoreDistance = uv.y - shoreY;
    // Softly feather below the contact line so island, platform, and train hull stay crisp.
    float water = smoothstep(0.0, 0.012, shoreDistance);
    if (water == 0.0) return texture(station, uv).rgb;

    // Continuous horizon reference (0.542) prevents any vertical step seam at x = 0.90.
    float depth = clamp((uv.y - 0.542) / 0.458, 0.0, 1.0);
    float edge = smoothstep(0.0, 0.018, min(min(uv.x, 1.0 - uv.x), 1.0 - uv.y));
    float mask = water * edge;

    // Uniform horizontal UV coordinate so every water feature translates rigidly right-to-left
    // (train side -> cherry blossom tree side) with zero fanning or drift toward the station.
    const vec2 NEUTRAL = vec2(128.0 / 255.0);
    vec2 waveUV = vec2(
        uv.x * 2.6,
        pow(max(depth, 0.0001), 0.62) * 3.6
    );
    const float FLOW_A = 0.22; // ~0.085 screen-widths/sec right -> left
    const float FLOW_B = 0.25; // slight organic ripple overtake, still strictly right -> left

    mediump vec2 n1 = texture(water_normal, waveUV + vec2(time * FLOW_A, 0.0)).rg - NEUTRAL;
    vec2 fineUV = waveUV * vec2(1.9, 2.2) + vec2(0.37, 0.19) + vec2(time * FLOW_B * 1.9, 0.0);
    mediump vec2 n2 = texture(water_normal, fineUV).rg - NEUTRAL;
    mediump vec2 grad = n1 * 0.65 + n2 * 0.35;

    // Protect the converging steel rails and keep solid foreground pebbles from wobbling like jelly.
    float railA = abs(uv.y - (0.675 - 0.144 * uv.x));
    float railB = abs(uv.y - (0.729 - 0.200 * uv.x));
    float clearance = min(railA, railB) + 0.04 * smoothstep(0.73, 0.81, uv.x);
    float rail = 1.0 - smoothstep(0.006, 0.024, clearance);

    float refScale = mix(0.42, 1.0, sqrt(depth)) * mix(1.0, 0.20, rail);
    float pebbleCalm = mix(1.0, 0.42, smoothstep(0.74, 0.96, uv.y));
    vec2 disp = grad * vec2(0.015, 0.0075) * refScale * pebbleCalm * mask;
    vec2 waterUV = vec2(
        clamp(uv.x + disp.x, 0.0, 1.0),
        clamp(max(uv.y + disp.y, shoreY + 0.001), 0.0, 1.0)
    );
    mediump vec3 base = texture(station, waterUV).rgb;

    // Cohesive caustics locked to the exact same right-to-left current (zero vertical drift).
    mediump float c1 = texture(caustics, waveUV * 0.85 + vec2(time * FLOW_A * 0.85, 0.0) + grad * 0.10).r;
    mediump float c2 = texture(caustics, waveUV * 1.65 + vec2(0.41, 0.27) + vec2(time * FLOW_B * 1.65, 0.0) + n1 * 0.08).r;
    mediump float causticNet = smoothstep(0.45, 0.80, c1 * 0.62 + c2 * 0.38);

    // Minimal, softly blended wave lines gliding strictly right-to-left across the bay.
    float wavePhase = uv.x * 11.0 + depth * 1.1 + time * 1.65 + n1.x * 0.85;
    float crestShape = smoothstep(0.64, 0.98, sin(wavePhase));
    float midBay = 1.0 - smoothstep(0.64, 0.93, uv.y);
    float shallow = smoothstep(0.18, 0.88, depth);
    float waterLine = crestShape * smoothstep(0.34, 0.78, c1) * (1.0 - smoothstep(0.78, 0.95, uv.y));

    // Gentle 3D slope shading from the upper-left sun behind the cherry blossom tree.
    vec3 normal = normalize(vec3(-grad.x * 1.45, -grad.y * 1.35, 1.0));
    const vec3 SUN_DIR = vec3(-0.378, -0.517, 0.768);
    mediump float slopeLight = dot(normal, SUN_DIR);
    mediump float facet = clamp((slopeLight - 0.768) * 2.2, -1.0, 1.0);
    mediump float glint = smoothstep(0.81, 0.96, slopeLight) * mix(0.45, 1.0, c1);

    mediump vec3 lit = base * (1.0 + mask * facet * 0.08);
    lit += vec3(0.30, 0.90, 0.98) * (causticNet * mask * mix(0.04, 0.14, shallow));
    // Self-tinted soft sky-aqua wave crest so water lines blend naturally into the water body.
    mediump vec3 crestTint = mix(lit * 1.10, vec3(0.74, 0.94, 0.99), 0.30);
    lit = mix(lit, crestTint, waterLine * mask * mix(0.05, 0.18, midBay));
    lit = mix(lit, vec3(0.84, 0.96, 1.0), glint * mask * (0.04 + 0.15 * midBay));

    // Soft luminance headroom roll-off so sunlit pebbles and water lines never clip flat white.
    mediump float lum = dot(lit, vec3(0.299, 0.587, 0.114));
    const mediump float KNEE = 0.78;
    const mediump float CEIL = 0.95;
    if (lum > KNEE) {
        mediump float rolled = KNEE + (CEIL - KNEE)
            * (1.0 - exp(-(lum - KNEE) / (CEIL - KNEE)));
        lit *= rolled / max(lum, 0.0001);
    }
    return clamp(lit, 0.0, 1.0);
}
