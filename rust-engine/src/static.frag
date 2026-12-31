#version 300 es
precision highp float;
in vec2 uv;
uniform sampler2D station;
uniform sampler2D clouds;
uniform highp float time;
out vec4 color;

mediump float wireGuard(vec2 p) {
    // Thin soft guard strictly along the two overhead black power wires
    // (measured lines: x = 0.394 + 1.139*y and x = 0.668 + 0.643*y).
    mediump float distA = abs(p.x - (0.394 + 1.139 * p.y)) / 1.516;
    mediump float distB = abs(p.x - (0.668 + 0.643 * p.y)) / 1.189;
    return smoothstep(0.010, 0.028, min(distA, distB));
}

mediump float roofGuard(vec2 p) {
    // Diagonal station roof top edge (measured: y ~= 0.292 + 0.244*x for
    // x >= ~0.45); keep the clock/sign area and roof rigid.
    mediump float roofEdge = 0.292 + 0.244 * p.x;
    mediump float roofX = smoothstep(0.42, 0.47, p.x);
    return 1.0 - roofX * smoothstep(roofEdge - 0.040, roofEdge - 0.004, p.y);
}

mediump float blossomMask(mediump vec3 c) {
    mediump float luma = dot(c, vec3(0.299, 0.587, 0.114));
    mediump float notBlueSky = 1.0 - smoothstep(0.16, 0.36, c.b - c.r);
    mediump float warmPink = smoothstep(-0.02, 0.05, c.r - c.g);
    // Keep thin black overhead power wires and dark branches completely rigid.
    mediump float notDarkWire = smoothstep(0.18, 0.34, luma);
    return notBlueSky * warmPink * notDarkWire;
}

mediump float canopyBounds(vec2 p) {
    // Unified crown envelope measured from station_bg.png: pink blossoms span
    // x 0.00..0.53 UV and y 0.156..0.54 UV (left edge to outer right tips).
    mediump float top = smoothstep(0.125, 0.165, p.y);
    // Fade at the extreme left texture edge so a negative sway never samples
    // the clamped edge texel (horizontal smear bands).
    mediump float leftEdge = smoothstep(0.002, 0.018, p.x);
    mediump float rightTips = 1.0 - smoothstep(0.525, 0.590, p.x);
    // One vertical anchor: 0.0 at the trunk base/island (y~0.57), 1.0 across
    // the full upper crown (y<=0.30).
    mediump float anchor = 1.0 - smoothstep(0.30, 0.57, p.y);
    // Keep the brown trunk/fork rigid near its base.
    mediump float trunkX = smoothstep(0.14, 0.175, p.x) * (1.0 - smoothstep(0.285, 0.32, p.x));
    mediump float trunkY = smoothstep(0.425, 0.46, p.y) * (1.0 - smoothstep(0.585, 0.615, p.y));
    mediump float trunkAnchor = 1.0 - trunkX * trunkY;
    return top * leftEdge * rightTips * anchor * roofGuard(p) * trunkAnchor * wireGuard(p);
}

mediump vec3 stationColor(vec2 uv) {
    mediump vec3 base = texture(station, uv).rgb;
    // Smooth bounds-only displacement field: blossom color only gates the
    // warped sample, so pale-blossom mask speckle cannot shatter the texture.
    mediump float swayWeight = canopyBounds(uv);
    if (swayWeight > 0.001 && blossomMask(base) > 0.05) {
        // Low-frequency unified breeze: the whole crown breathes together.
        highp float phase = time * 1.45 + uv.y * 1.1;
        highp float outerTip = smoothstep(0.02, 0.26, abs(uv.x - 0.25));
        highp float swayX = (sin(phase)
            + 0.25 * outerTip * sin(time * 2.35 + uv.x * 1.0)) * 0.0095 * swayWeight;
        highp float swayY = cos(phase) * 0.0025 * swayWeight;
        vec2 swayedUV = clamp(uv + vec2(swayX, swayY), 0.0, 1.0);
        mediump vec3 swayed = texture(station, swayedUV).rgb;
        // Single warped sample only: fall back to the fixed pixel if the shifted
        // sample would pull in a wire, trunk, roof, train, or sky edge.
        if (blossomMask(swayed) > 0.05
            && wireGuard(swayedUV) > 0.5
            && roofGuard(swayedUV) > 0.5) {
            base = swayed;
        }
    }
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
