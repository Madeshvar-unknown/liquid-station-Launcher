#version 300 es
uniform float time;
uniform vec2 viewport;
out vec2 local;
out float opacity;

float hash(float x) {
    return fract(sin(x * 73.17 + 4.3) * 43758.54);
}

void main() {
    float id = float(gl_InstanceID);
    float depth = hash(id + 32.0);
    float phase = hash(id + 64.0) * 6.283185;
    float age = fract(hash(id) + time * (0.022 + depth * 0.019));
    float sway = time * (0.54 + 0.28 * depth) + phase;
    float x = fract(hash(id + 96.0) + age * 0.31 + 0.035 * sin(sway));
    float y = 0.79 * age + 0.007 * sin(sway * 1.7);
    opacity = (0.48 + depth * 0.45) * smoothstep(0.0, 0.07, age)
            * (1.0 - smoothstep(0.80, 1.0, age));
    local = vec2(gl_VertexID & 1, gl_VertexID >> 1) * 2.0 - 1.0;
    float angle = phase + time * 0.68 + sin(sway);
    vec2 size = vec2(0.45 + 0.27 * cos(sway * 2.3), 1.0);
    vec2 point = mat2(cos(angle), sin(angle), -sin(angle), cos(angle)) * (local * size);
    point *= min(viewport.x, viewport.y) * (0.0038 + 0.0055 * depth);
    gl_Position = vec4(vec2(x * 2.08 - 1.04, 1.02 - y * 2.0) + 2.0 * point / viewport, 0.0, 1.0);
}
