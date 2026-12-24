#version 300 es
precision highp float;
out vec2 uv;
uniform vec2 crop;
uniform float scroll;
uniform int u_mode; // 0 = full background, 1 = water strip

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
    // Begin above the highest water mask so the mesh edge always draws at zero alpha.
    vec4 rect = vec4(0.5 - 0.5 * crop.x, 0.520, 0.5 + 0.5 * crop.x, 0.5 + 0.5 * crop.y);
    gl_Position = quadRect(rect, gl_VertexID);
}
