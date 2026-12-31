#version 300 es
precision highp float;
in vec2 uv;
uniform sampler2D station;
uniform sampler2D clouds;
uniform highp float time;
out vec4 color;

// Artwork coordinates keep the wire, trunk and roof masks aligned on scroll.
float canopyWeight(vec2 p) {
    float wireA = abs(p.y - (570.0 + 0.669 * p.x));
    float wireB = abs(p.y - (710.0 + 0.510 * p.x));
    float wireMask = smoothstep(7.0, 32.0, min(wireA, wireB));
    // Trace the outside of the hanging sprays at the platform end.
    float tip = 474.0 + 124.0 * smoothstep(550.0, 705.0, p.y)
                        - 32.0 * smoothstep(770.0, 835.0, p.y);
    tip += 45.0 * smoothstep(837.0, 915.0, p.y)
         - 66.0 * smoothstep(970.0, 1020.0, p.y)
         - 99.0 * smoothstep(1030.0, 1130.0, p.y);
    float bounds = 1.0 - smoothstep(tip, tip + 40.0, p.x);
    float roof = 1.0 - smoothstep(940.0, 990.0, p.y) * smoothstep(498.0, 570.0, p.x);
    float fork = smoothstep(998.0, 1080.0, p.y) * (1.0 - smoothstep(1115.0, 1165.0, p.y));
    float axis = 273.0 - 0.145 * (p.y - 850.0);
    float trunk = smoothstep(21.0, 65.0, abs(p.x - axis) - 21.0 * fork);
    float anchor = mix(1.0, trunk, smoothstep(778.0, 861.0, p.y));
    return bounds * anchor * wireMask * roof * smoothstep(0.0, 16.0, p.x)
         * smoothstep(344.0, 393.0, p.y) * (1.0 - smoothstep(1130.0, 1270.0, p.y));
}

mediump vec3 stationColor(vec2 uv) {
    vec2 sampleUV = uv;
    if (uv.x < 0.61 && uv.y > 0.14) {
        vec2 p = uv * vec2(1080.0, 2400.0);
        float canopy = canopyWeight(p);
        if (canopy > 0.0) {
            // Delayed gust across branches, with a shorter response at the tips.
            vec2 clock = 6.2831853 * fract(time * vec2(0.2325, 0.48));
            float gust = sin(clock.x - 0.006 * p.x + 0.003 * p.y);
            float branch = sin(clock.y + 0.020 * p.y - 0.014 * p.x);
            float flutter = texture(clouds, p * 0.0028 - fract(time * vec2(0.195, 0.0475))).r - 0.5;
            float flex = 1.0 - 0.19 * smoothstep(550.0, 1140.0, p.y);
            vec2 motion = vec2(6.0 * gust + 4.1 * branch + 7.5 * flutter,
                               4.4 * branch - 2.0 * gust + 7.5 * flutter);
            sampleUV += canopy * flex * motion / vec2(1080.0, 2400.0);
        }
    }
    mediump vec3 base = texture(station, sampleUV).rgb;
    if (uv.y >= 0.50 || base.b - base.r <= 0.03) return base;
    // Slow-drifting soft clouds, only over blue sky in the upper frame so the
    // cherry blossoms, train, and power lines keep their baked look.
    vec2 cuv = uv * vec2(3.0, 6.0) + fract(time * vec2(14.0, 4.0) / 3600.0);
    mediump float drift = texture(clouds, cuv).r;
    mediump float blueSky = smoothstep(0.03, 0.22, base.b - base.r);
    mediump float skyBand = 1.0 - smoothstep(0.34, 0.50, uv.y);
    mediump float m = clamp(drift * blueSky * skyBand, 0.0, 1.0);
    mediump vec3 lit = base + vec3(1.0, 0.985, 0.95) * (m * 0.10);
    return clamp(lit, 0.0, 1.0);
}
