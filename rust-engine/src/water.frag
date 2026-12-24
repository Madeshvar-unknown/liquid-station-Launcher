#version 300 es
precision highp float;
in vec2 uv;
uniform sampler2D station;
uniform sampler2D water_normal;
uniform sampler2D caustics;
uniform highp float time;
out vec4 color;

float shorelineY(float x) {
    float y = 0.590;
    y = mix(y, 0.580, smoothstep(0.33, 0.39, x));
    y = mix(y, 0.575, smoothstep(0.61, 0.67, x));
    y = mix(y, 0.530, smoothstep(0.88, 0.92, x));
    return y;
}

void main() {
    highp float shoreY = shorelineY(uv.x);
    mediump float water = smoothstep(shoreY, shoreY + 0.015, uv.y);
    if (water <= 0.001) discard;

    highp float depthFactor = clamp((uv.y - 0.530) / 0.470, 0.0, 1.0);
    highp vec2 lutUv = vec2(
        (uv.x - 0.5) * mix(9.0, 3.0, sqrt(depthFactor)),
        pow(max(depthFactor, 0.0001), 0.52) * 6.0);

    // Dual opposing scrolls of the baked normal LUT instead of per-pixel fBm.
    mediump vec2 n1 = texture(water_normal, lutUv * 0.35 + vec2(time * 0.013, -time * 0.021)).rg;
    mediump vec2 n2 = texture(water_normal, lutUv * 0.11 + vec2(-time * 0.008, time * 0.011) + 0.37).rg;
    mediump vec2 grad = (n1 - 0.5) + (n2 - 0.5);

    mediump float dispScale = water * mix(0.40, 1.0, depthFactor);
    vec2 waterUV = clamp(uv + grad * vec2(0.0038, 0.0014) * dispScale, 0.0, 1.0);
    waterUV.y = max(waterUV.y, shoreY);
    mediump vec3 waterTex = texture(station, waterUV).rgb;

    mediump float ridge = texture(caustics, lutUv * 0.23 + vec2(time * 0.009, -time * 0.006)).r;
    mediump vec3 normal = normalize(vec3(-grad.x * 0.55, -grad.y * 0.55, 1.0));
    mediump vec3 sunDir = normalize(vec3(-0.35, -0.58, 0.74));
    mediump float spec = pow(max(dot(normal, sunDir), 0.0001), 7.0);

    mediump vec3 causticTint = mix(vec3(0.24, 0.88, 0.98), vec3(0.86, 0.99, 1.0), ridge);
    mediump float shimmerFloor = mix(0.45, 1.0, depthFactor);
    mediump vec3 litWater = waterTex
        + causticTint * (ridge * 0.17 * shimmerFloor)
        + vec3(0.70, 0.96, 1.0) * (spec * 0.16 * shimmerFloor);

    color = vec4(clamp(litWater, 0.0, 1.0), water);
}
