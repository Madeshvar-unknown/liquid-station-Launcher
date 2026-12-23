#version 300 es
precision highp float;
in vec2 uv;
uniform sampler2D station;
uniform float time;
out vec4 color;

const float ASPECT = 2.222; // 2986 / 1344 (20:9 portrait artwork)
const mat2 ROT = mat2(0.80, -0.60, 0.60, 0.80);

vec3 mod289(vec3 x) { return x - floor(x * (1.0 / 289.0)) * 289.0; }
vec2 mod289(vec2 x) { return x - floor(x * (1.0 / 289.0)) * 289.0; }
vec3 permute(vec3 x) { return mod289(((x * 34.0) + 1.0) * x); }

// True 2D Simplex gradient noise returning vec3(value, dN/dx, dN/dy).
// C2-continuous triangular lattice — zero square/box grid artifacts.
vec3 snoiseGrad(vec2 v) {
    const vec4 C = vec4(
        0.211324865405187,   // (3.0 - sqrt(3.0)) / 6.0
        0.366025403784439,   // 0.5 * (sqrt(3.0) - 1.0)
       -0.577350269189626,   // -1.0 + 2.0 * C.x
        0.024390243902439    // 1.0 / 41.0
    );

    vec2 i = floor(v + dot(v, C.yy));
    vec2 x0 = v - i + dot(i, C.xx);

    vec2 i1 = (x0.x > x0.y) ? vec2(1.0, 0.0) : vec2(0.0, 1.0);
    vec4 x12 = x0.xyxy + C.xxzz;
    x12.xy -= i1;

    i = mod289(i);
    vec3 p = permute(permute(i.y + vec3(0.0, i1.y, 1.0)) + i.x + vec3(0.0, i1.x, 1.0));

    vec3 x = 2.0 * fract(p * C.www) - 1.0;
    vec3 h = abs(x) - 0.5;
    vec3 ox = floor(x + 0.5);
    vec3 a0 = x - ox;

    vec3 invLen = 1.79284291400159 - 0.85373472095314 * (a0 * a0 + h * h);
    vec2 g0 = vec2(a0.x, h.x) * invLen.x;
    vec2 g1 = vec2(a0.y, h.y) * invLen.y;
    vec2 g2 = vec2(a0.z, h.z) * invLen.z;

    vec2 x1 = x12.xy;
    vec2 x2 = x12.zw;

    vec3 m = max(0.5 - vec3(dot(x0, x0), dot(x1, x1), dot(x2, x2)), 0.0);
    vec3 m2 = m * m;
    vec3 m3 = m2 * m;
    vec3 m4 = m2 * m2;

    vec3 gv = vec3(dot(g0, x0), dot(g1, x1), dot(g2, x2));
    float value = 130.0 * dot(m4, gv);

    vec3 temp = -8.0 * m3 * gv;
    vec2 grad = 130.0 * (
        m4.x * g0 + temp.x * x0 +
        m4.y * g1 + temp.y * x1 +
        m4.z * g2 + temp.z * x2
    );
    return vec3(value, grad);
}

// 3 rotated octaves of analytic 2D Simplex gradient fBm.
// Returns vec3(height, dh/dp.x, dh/dp.y).
vec3 fbmGrad3(vec2 p, float t) {
    vec3 sum = vec3(0.0);
    mat2 basis = mat2(1.0);
    vec2 q = p;

    vec3 n0 = snoiseGrad(q + vec2(t * 0.16, -t * 0.34));
    sum.x += 0.54 * n0.x;
    sum.yz += 0.54 * (transpose(basis) * n0.yz);

    q = ROT * q * 2.03 + vec2(17.1, 31.7);
    basis = ROT * basis;
    vec3 n1 = snoiseGrad(q + vec2(-t * 0.24, t * 0.29));
    sum.x += 0.30 * n1.x;
    sum.yz += (0.30 * 2.03) * (transpose(basis) * n1.yz);

    q = ROT * q * (4.11 / 2.03) + vec2(-9.4, 23.3);
    basis = ROT * basis;
    vec3 n2 = snoiseGrad(q + vec2(t * 0.31, t * 0.21));
    sum.x += 0.16 * n2.x;
    sum.yz += (0.16 * 4.11) * (transpose(basis) * n2.yz);

    return sum;
}

float shorelineY(float x) {
    // Contoured waterline in top-down UV coordinates (y = 0.0 top, y = 1.0 bottom):
    //   island (0.00-0.36): 0.590
    //   platform (0.36-0.64): 0.580
    //   train waterline (0.64-0.90): 0.575
    //   open water right of train (0.90-1.00): 0.530
    float y = 0.590;
    y = mix(y, 0.580, smoothstep(0.33, 0.39, x));
    y = mix(y, 0.575, smoothstep(0.61, 0.67, x));
    y = mix(y, 0.530, smoothstep(0.88, 0.92, x));
    return y;
}

float canopyBounds(vec2 p) {
    // Keeps station roof, departure board, sunflowers, train, and upper-right cables strictly excluded.
    float upperRight = mix(0.46, 0.57, smoothstep(0.15, 0.29, p.y));
    float rightEdge = mix(upperRight, 0.31, smoothstep(0.365, 0.455, p.y));
    float mx = 1.0 - smoothstep(rightEdge - 0.07, rightEdge, p.x);
    float my = smoothstep(0.13, 0.17, p.y) * (1.0 - smoothstep(0.50, 0.56, p.y));
    return mx * my;
}

float blossomMask(vec3 c) {
    // Soft blossom color mask: rejects pure blue sky, white clouds, black overhead wires, and dark roof.
    float luma = dot(c, vec3(0.299, 0.587, 0.114));
    float notBlueSky = 1.0 - smoothstep(0.16, 0.36, c.b - c.r);
    float warmPink = smoothstep(-0.02, 0.05, c.r - c.g);
    float notDarkWire = smoothstep(0.15, 0.28, luma);
    return notBlueSky * warmPink * notDarkWire;
}

// Rigid pendulum rotation around a branch-to-trunk pivot in aspect-corrected space.
// Returns the UV displacement (backward sample offset) for a given cluster weight.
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
    // Cap arc travel cleanly within ~0.008 UV at the outermost tips.
    float dLen = length(disp);
    if (dLen > 0.008) {
        disp *= 0.008 / dLen;
    }
    return disp;
}

void main() {
    // background.vert maps PNG row 0 to uv.y = 0.0 (top) and the bottom row to uv.y = 1.0 (bottom).
    // All masks live in texture UV space so scrollOffset parallax and cropping stay locked to the artwork.
    vec3 base = texture(station, uv).rgb;
    vec3 finalColor = base;

    // 1. Five independent radial branch-cluster pendulums (zero liquid/high-frequency noise on tree).
    float bounds = canopyBounds(uv);
    if (bounds > 0.001) {
        // Anchor trunk and grassy bank (x: 0.16-0.30, y: 0.44-0.60) strictly at 0.0 displacement.
        float trunkX = smoothstep(0.14, 0.175, uv.x) * (1.0 - smoothstep(0.285, 0.32, uv.x));
        float trunkY = smoothstep(0.425, 0.46, uv.y) * (1.0 - smoothstep(0.585, 0.615, uv.y));
        float trunkAnchor = 1.0 - trunkX * trunkY;

        float baseBlossom = blossomMask(base);
        float maskPrefix = bounds * trunkAnchor * baseBlossom;
        if (maskPrefix > 0.001) {
            float w1, w2, w3, w4, w5;
            vec2 d1 = branchPendulum(uv, vec2(0.28, 0.21), vec2(0.24, 0.34), 0.25, 0.018 * sin(time * 0.75 + 0.0), w1);
            vec2 d2 = branchPendulum(uv, vec2(0.09, 0.27), vec2(0.20, 0.38), 0.24, 0.020 * sin(time * 0.95 + 1.4), w2);
            vec2 d3 = branchPendulum(uv, vec2(0.43, 0.34), vec2(0.27, 0.41), 0.22, 0.022 * sin(time * 0.85 + 2.8), w3);
            vec2 d4 = branchPendulum(uv, vec2(0.09, 0.44), vec2(0.21, 0.45), 0.21, 0.036 * sin(time * 1.10 + 4.1), w4);
            vec2 d5 = branchPendulum(uv, vec2(0.27, 0.41), vec2(0.24, 0.46), 0.18, 0.020 * sin(time * 1.25 + 5.3), w5);

            float totalW = w1 + w2 + w3 + w4 + w5;
            if (totalW > 0.001) {
                vec2 swayOffset = (d1 * w1 + d2 * w2 + d3 * w3 + d4 * w4 + d5 * w5) / max(totalW, 1.0);
                float clusterW = clamp(totalW, 0.0, 1.0);
                vec2 swayedUV = clamp(uv + swayOffset * (bounds * trunkAnchor), 0.0, 1.0);
                vec3 swayed = texture(station, swayedUV).rgb;
                float keep = maskPrefix * clusterW * blossomMask(swayed);
                finalColor = mix(base, swayed, keep);
            }
        }
    }

    // 2. Full contoured water (x: 0.0 -> 1.0) with 40% shoreline strength floor & rotated Simplex fBm.
    float shoreY = shorelineY(uv.x);
    float water = smoothstep(shoreY, shoreY + 0.015, uv.y);
    if (water > 0.001) {
        // Use a continuous horizon reference (0.530) for perspective noise coordinates so waves flow
        // seamlessly across the contoured step at x = 0.90 while the mask still hugs shorelineY(uv.x).
        float depthFactor = clamp((uv.y - 0.530) / (1.0 - 0.530), 0.0, 1.0);
        // Tighter horizontal perspective ripples right at the waterline, broader swells toward y = 1.0.
        vec2 wp = vec2(
            (uv.x - 0.5) * mix(7.2, 2.2, sqrt(depthFactor)),
            pow(max(depthFactor, 0.0001), 0.52) * 5.2
        );

        vec3 wave = fbmGrad3(wp, time);
        vec2 grad = wave.yz;

        // Non-zero 40% floor right at the waterline so water near the tree and train visibly ripples.
        float dispScale = water * mix(0.40, 1.0, depthFactor);
        vec2 ripple = grad * vec2(0.0019, 0.00072) * dispScale;

        vec2 waterUV = clamp(uv + ripple, 0.0, 1.0);
        // Prevent ripples near the shoreline from pulling train, platform, or island pixels downward.
        waterUV.y = max(waterUV.y, shoreY);
        vec3 waterTex = texture(station, waterUV).rgb;

        // Subtle sunlit caustic shimmer derived from a second rotated Simplex fBm layer (zero grid/box tiling).
        vec3 causticFbm = fbmGrad3(wp * 1.15 + vec2(5.2, 1.3) + grad * 0.05, -time * 0.78);
        float ridge = 1.0 - smoothstep(0.0, 0.42, abs(causticFbm.x));

        vec3 normal = normalize(vec3(-grad.x * 0.22, -grad.y * 0.22, 1.0));
        vec3 sunDir = normalize(vec3(-0.35, -0.58, 0.74));
        float spec = pow(max(dot(normal, sunDir), 0.0001), 7.0);

        vec3 causticTint = mix(vec3(0.24, 0.88, 0.98), vec3(0.86, 0.99, 1.0), ridge);
        float shimmerFloor = mix(0.45, 1.0, depthFactor);
        vec3 litWater = waterTex
            + causticTint * (water * ridge * 0.17 * shimmerFloor)
            + vec3(0.70, 0.96, 1.0) * (water * spec * 0.16 * shimmerFloor);

        finalColor = mix(finalColor, litWater, water);
    }

    color = vec4(clamp(finalColor, 0.0, 1.0), 1.0);
}
