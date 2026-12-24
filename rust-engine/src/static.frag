#version 300 es
precision highp float;
in vec2 uv;
uniform sampler2D station;
uniform sampler2D clouds;
uniform highp float time;
out vec4 color;

void main() {
    mediump vec3 base = texture(station, uv).rgb;
    // Slow-drifting soft clouds, only over blue sky in the upper frame so the
    // cherry blossoms, train, and power lines keep their baked look.
    vec2 cuv = uv * vec2(3.0, 6.0) + vec2(time * 0.004, time * 0.0012);
    mediump float drift = texture(clouds, cuv).r;
    mediump float blueSky = smoothstep(0.03, 0.22, base.b - base.r);
    mediump float skyBand = 1.0 - smoothstep(0.34, 0.50, uv.y);
    mediump float m = clamp(drift * blueSky * skyBand, 0.0, 1.0);
    mediump vec3 lit = base + vec3(1.0, 0.985, 0.95) * (m * 0.10);
    color = vec4(clamp(lit, 0.0, 1.0), 1.0);
}
