#version 300 es
precision highp float;
in vec2 local;
in float opacity;
out vec4 color;

void main() {
    vec2 p = local;
    p.x *= 1.2 - 0.38 * p.y;
    p.y += 0.28 * smoothstep(0.42, 0.85, p.y) * (1.0 - smoothstep(0.0, 0.4, abs(p.x)));
    float d = length(p);
    float edge = max(fwidth(d), 0.025);
    float alpha = 1.0 - smoothstep(0.86 - edge, 0.86 + edge, d);
    vec3 pink = mix(vec3(1.0, 0.53, 0.69), vec3(1.0, 0.92, 0.96), 0.5 + 0.5 * local.y);
    color = vec4(pink, opacity * alpha);
}
