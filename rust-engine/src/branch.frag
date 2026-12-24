#version 300 es
precision highp float;
in vec2 uv;
uniform sampler2D station;
uniform highp float time;
uniform highp int u_cluster;
out vec4 color;

const float ASPECT = 2.222;

float canopyBounds(vec2 p) {
    float upperRight = mix(0.46, 0.57, smoothstep(0.15, 0.29, p.y));
    float rightEdge = mix(upperRight, 0.31, smoothstep(0.365, 0.455, p.y));
    float mx = 1.0 - smoothstep(rightEdge - 0.07, rightEdge, p.x);
    float my = smoothstep(0.13, 0.17, p.y) * (1.0 - smoothstep(0.50, 0.56, p.y));
    return mx * my;
}

mediump float blossomMask(mediump vec3 c) {
    mediump float luma = dot(c, vec3(0.299, 0.587, 0.114));
    mediump float notBlueSky = 1.0 - smoothstep(0.16, 0.36, c.b - c.r);
    mediump float warmPink = smoothstep(-0.02, 0.05, c.r - c.g);
    mediump float notDarkWire = smoothstep(0.15, 0.28, luma);
    return notBlueSky * warmPink * notDarkWire;
}

vec2 branchPendulum(vec2 p, vec2 center, vec2 pivot, float radius, float angle, out float weight) {
    vec2 fromCenter = vec2(p.x - center.x, (p.y - center.y) * ASPECT);
    float radial = 1.0 - smoothstep(radius * 0.38, radius, length(fromCenter));
    vec2 r = vec2(p.x - pivot.x, (p.y - pivot.y) * ASPECT);
    float pivotAnchor = smoothstep(0.02, 0.11, length(r));
    weight = radial * pivotAnchor;
    float cs = cos(angle);
    float sn = sin(angle);
    vec2 rRot = vec2(r.x * cs - r.y * sn, r.x * sn + r.y * cs);
    vec2 disp = vec2(rRot.x - r.x, (rRot.y - r.y) / ASPECT);
    float dLen = length(disp);
    if (dLen > 0.008) {
        disp *= 0.008 / dLen;
    }
    return disp;
}

void main() {
    mediump vec3 base = texture(station, uv).rgb;
    mediump float bounds = canopyBounds(uv);
    mediump float trunkX = smoothstep(0.14, 0.175, uv.x) * (1.0 - smoothstep(0.285, 0.32, uv.x));
    mediump float trunkY = smoothstep(0.425, 0.46, uv.y) * (1.0 - smoothstep(0.585, 0.615, uv.y));
    mediump float trunkAnchor = 1.0 - trunkX * trunkY;
    mediump float maskPrefix = bounds * trunkAnchor * blossomMask(base);
    if (maskPrefix <= 0.001) discard;

    vec2 center;
    vec2 pivot;
    float radius;
    float angle;
    if (u_cluster == 0)      { center = vec2(0.28, 0.21); pivot = vec2(0.24, 0.34); radius = 0.25; angle = 0.018 * sin(time * 0.75); }
    else if (u_cluster == 1) { center = vec2(0.09, 0.27); pivot = vec2(0.20, 0.38); radius = 0.24; angle = 0.020 * sin(time * 0.95 + 1.4); }
    else if (u_cluster == 2) { center = vec2(0.43, 0.34); pivot = vec2(0.27, 0.41); radius = 0.22; angle = 0.022 * sin(time * 0.85 + 2.8); }
    else if (u_cluster == 3) { center = vec2(0.09, 0.44); pivot = vec2(0.21, 0.45); radius = 0.21; angle = 0.036 * sin(time * 1.10 + 4.1); }
    else                     { center = vec2(0.27, 0.41); pivot = vec2(0.24, 0.46); radius = 0.18; angle = 0.020 * sin(time * 1.25 + 5.3); }

    float w;
    vec2 disp = branchPendulum(uv, center, pivot, radius, angle, w);
    mediump float keep = maskPrefix * clamp(w, 0.0, 1.0);
    if (keep <= 0.001) discard;
    vec2 swayedUV = clamp(uv + disp, 0.0, 1.0);
    mediump vec3 swayed = texture(station, swayedUV).rgb;
    keep *= blossomMask(swayed);
    if (keep <= 0.001) discard;
    color = vec4(swayed, keep);
}
