#version 300 es
out vec2 uv;
uniform vec2 crop;
uniform float scroll;

void main() {
    vec2 corner = vec2((gl_VertexID << 1) & 2, gl_VertexID & 2);
    gl_Position = vec4(corner * 2.0 - 1.0, 0.0, 1.0);
    // PNG rows start at the top. Reserve a narrow margin for horizontal travel.
    uv = vec2(0.5) + (corner - 0.5) * vec2(crop.x, -crop.y);
    uv.x += (scroll - 0.5) * 0.024;
}
