#version 300 es
precision highp float;
out vec2 uv;
uniform vec2 crop;
uniform float scroll;

uniform highp float time;

// Six local wave groups, evaluated on the three fullscreen vertices.
// No simulation grid, history buffer or per-pixel random number generation.
const int GROUPS = 6;
flat out highp vec4 waveMotion[GROUPS]; // centre (m), wave vector (rad/m)
flat out highp vec4 waveShape[GROUPS];  // phase, height (m), 1/radius², k²

float sampleWave(inout highp uint seed) {
    seed = 1664525u * seed + 1013904223u;
    return float(seed >> 8u) * (1.0 / 16777216.0);
}

void waveGroup(int i) {
    // Different clocks, staggered starts and random quiet gaps. Whole cycles
    // per hour keep each group continuous when the renderer wraps its clock.
    float slot = float(i);
    // Slow only ambient water. Rounding retains the seamless hour wrap.
    float cycles = round(0.70 * (691.0 + 79.0 * slot));
    float clock = time * (cycles / 3600.0) + fract(0.37 + 0.618034 * slot);
    highp uint seed = uint(mod(floor(clock), cycles)) + 4096u * uint(i + 1);
    seed = (seed ^ (seed >> 16u)) * 2246822519u;
    float start = 0.18 * sampleWave(seed);
    float end = 1.0 - 0.16 * sampleWave(seed);
    float age = (fract(clock) - start) / (end - start);
    float rise = mix(0.22, 0.52, sampleWave(seed));
    float envelope = smoothstep(0.0, rise, age) * (1.0 - smoothstep(rise, 1.0, age));

    // Overlapping depth ranges keep some crests near the train and others
    // over the pebbles. Choose the location at peak energy, then advect it.
    float depth = 0.35 + 1.72 * mod(slot, 3.0) + 4.15 * sampleWave(seed);
    float x = (sampleWave(seed) - 0.5) * (4.6 + 0.52 * depth);
    // Negative plane Y points from the viewer to the platform.
    float bearing = mix(-0.32, 0.32, sampleWave(seed)) - 0.11 * x;
    vec2 direction = vec2(sin(bearing), -cos(bearing));
    float k = 6.2831853 / mix(0.52, 1.38, sampleWave(seed));
    // Deep-water dispersion: group velocity is half the crest velocity.
    float omega = sqrt(9.81 * k);
    float dt = (age - rise) * (end - start) * (3600.0 / cycles);
    float travel = 0.5 * omega * dt * 0.70;
    vec2 centre = vec2(x, -depth) + direction * (travel / k);
    float phase = 6.2831853 * sampleWave(seed) - travel;
    float height = mix(0.085, 0.17, sampleWave(seed)) * envelope / k;
    float radius = mix(1.65, 2.75, sampleWave(seed)) + 0.10 * depth;
    waveMotion[i] = vec4(centre, direction * k);
    waveShape[i] = vec4(phase, height, 1.0 / (radius * radius), k * k);
}

void main() {
    for (int i = 0; i < GROUPS; ++i) waveGroup(i);
    vec2 corner = vec2((gl_VertexID << 1) & 2, gl_VertexID & 2);
    gl_Position = vec4(corner * 2.0 - 1.0, 0.0, 1.0);
    uv = vec2(0.5) + (corner - 0.5) * vec2(crop.x, -crop.y);
    uv.x += (scroll - 0.5) * 0.024;
}
