#version 300 es
precision highp float;
out vec2 uv;
uniform vec2 crop;
uniform float scroll;
uniform int u_mode;    // 0 = full static quad, 1 = water strip, 2 = branch overlay
uniform int u_cluster; // 0..4 for branch overlays

vec2 uvToNdc(vec2 p) {
    vec2 corner = vec2(
        (p.x - (scroll - 0.5) * 0.024 - 0.5) / crop.x + 0.5,
        (p.y - 0.5) / (-crop.y) + 0.5);
    return corner * 2.0 - 1.0;
}

vec4 quadRect(vec4 r, int vid) {
    // r = (uvLeft, uvTop, uvRight, uvBottom); 6 verts = 2 triangles.
    vec2 p;
    if (vid == 0) p = vec2(r.x, r.y);
    else if (vid == 1) p = vec2(r.z, r.y);
    else if (vid == 2) p = vec2(r.x, r.w);
    else if (vid == 3) p = vec2(r.z, r.y);
    else if (vid == 4) p = vec2(r.z, r.w);
    else p = vec2(r.x, r.w);
    p.x += (scroll - 0.5) * 0.024; // keep parallax identical to the static pass
    uv = p;
    return vec4(uvToNdc(p), 0.0, 1.0);
}

void main() {
    if (u_mode == 0) {
        vec2 corner = vec2((gl_VertexID << 1) & 2, gl_VertexID & 2);
        gl_Position = vec4(corner * 2.0 - 1.0, 0.0, 1.0);
        uv = vec2(0.5) + (corner - 0.5) * vec2(crop.x, -crop.y);
        uv.x += (scroll - 0.5) * 0.024;
        return;
    }
    vec4 rect;
    if (u_mode == 1) {
        // Water strip only: from just above the highest waterline down to the bottom.
        rect = vec4(0.5 - 0.5 * crop.x, 0.520, 0.5 + 0.5 * crop.x, 0.5 + 0.5 * crop.y);
    } else {
        // One small sakura branch cluster rect (expanded by the sway margin).
        if (u_cluster == 0) rect = vec4(0.020, 0.010, 0.540, 0.480);
        else if (u_cluster == 1) rect = vec4(0.000, 0.040, 0.340, 0.530);
        else if (u_cluster == 2) rect = vec4(0.170, 0.100, 0.660, 0.570);
        else if (u_cluster == 3) rect = vec4(0.000, 0.200, 0.320, 0.630);
        else rect = vec4(0.060, 0.200, 0.500, 0.630);
        rect = max(rect, vec4(0.0));
        rect.x = max(rect.x, 0.5 - 0.5 * crop.x);
        rect.z = min(rect.z, 0.5 + 0.5 * crop.x);
    }
    gl_Position = quadRect(rect, gl_VertexID);
}
