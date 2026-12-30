uniform sampler2D water_normal;
uniform sampler2D caustics;

uniform lowp sampler2D water_mask;

// Signed distance in source-art pixels. Only the detailed 256-pixel-high
// coastline band needs a texture; sky and the open foreground skip the lookup.
const float WATER_TOP = 1250.0 / 2400.0;
const float WATER_BOTTOM = 1506.0 / 2400.0;
float waterDistance(vec2 uv) {
    if (uv.y < WATER_TOP) return -24.0;
    if (uv.y >= WATER_BOTTOM) return 24.0;
    vec2 maskUV = vec2(uv.x, (uv.y - WATER_TOP) / (WATER_BOTTOM - WATER_TOP));
    return 48.0 * texture(water_mask, maskUV).r - 24.0;
}

uniform int u_splash_count;
uniform highp vec4 u_splashes[4]; // artwork UV, age in seconds, strength

// Project the bay onto a horizontal plane in metres. Distant crests are
// narrower and closer together on screen than those over the pebbles.
vec2 waterPlane(vec2 p) {
    // Continue the original projection through the small pockets behind the
    // platform. Clamping at 0.54 would flatten those ripples into stripes.
    float near = (p.y - 0.54) / 0.46;
    return vec2(5.0 * (p.x - 0.5), 4.8 * (near - 1.0)) / (0.46 + 0.54 * near);
}

const int GROUPS = 6;
flat in highp vec4 waveMotion[GROUPS];
flat in highp vec4 waveShape[GROUPS];

vec3 localWaves(vec2 p) {
    vec3 waves = vec3(0.0);
    for (int i = 0; i < GROUPS; ++i) {
        vec4 shape = waveShape[i];
        vec2 d = p - waveMotion[i].xy;
        float r2 = dot(d, d);
        float falloff = 1.0 - r2 * shape.z;
        if (falloff <= 0.0 || shape.y == 0.0) continue;

        // A gently curved crest with a compact envelope. Both the height
        // and its gradient vanish at the edge, even where two groups cross.
        vec2 k = waveMotion[i].zw;
        float phase = dot(k, d) + shape.x + 0.38 * r2;
        float height = shape.y * falloff * falloff;
        float crest = sin(phase);
        waves.xy += height * cos(phase) * (k + 0.76 * d)
                  - 4.0 * shape.y * falloff * shape.z * d * crest;
        waves.z += shape.w * height * crest; // leading curvature for caustics
    }
    return waves;
}

// Short crests beside the platform. Coordinates are metres
// across and along the current. A moving cell holds one short crest. Its
// height and derivatives go to zero before the next cell takes over.
vec4 stationCrest(vec2 pos, vec2 spacing, float rowsPerHour) {
    vec2 grid = pos / spacing;
    // Subtract whole rows separately to preserve subpixel travel late in
    // the hour. The row count must be a multiple of eight for the stagger.
    float travel = time * (rowsPerHour / 3600.0);
    grid.y -= fract(travel);
    float row = floor(grid.y) - floor(travel);
    grid.x += fract(row * 0.625);
    // Wrap the cell identity with the renderer's hour clock. All the random
    // values belong to the crest, so they stay constant as it travels.
    highp uint key = uint(mod(row, rowsPerHour)) + 8192u * uint(floor(grid.x) + 32.0);
    key = (key ^ (key >> 16u)) * 2246822519u;
    key = (key ^ (key >> 13u)) * 3266489917u;
    key ^= key >> 16u;
    highp uvec4 bits = uvec4(key);
    vec4 r = vec4((bits >> uvec4(0, 8, 16, 24)) & 255u) / 255.0;
    // Independent lifetimes, peak times and small speed variations. The
    // speed correction is bounded so no crest ever reverses direction.
    float rate = floor(991.0 + 643.0 * r.z);
    float age = fract(time * (rate / 3600.0) + r.x);
    float peak = 0.27 + 0.30 * r.y;
    float strength = smoothstep(0.0, peak, age) * (1.0 - smoothstep(peak, 1.0, age));
    vec2 d = fract(grid) - 0.5;
    d.x += 0.12 * (r.y - 0.5);
    d.y += 0.11 * (r.w - 0.5) + 0.14 * (r.z - 0.5) * (age - peak);
    d.y += 0.14 * d.x * d.x;
    vec2 radius = vec2(0.37 + 0.065 * r.x, 0.32 + 0.043 * r.z);
    vec2 q = d / radius;
    float f = max(0.0, 1.0 - dot(q, q));
    float amp = strength * mix(0.092, 0.135, r.w);
    // Differentiate the compact height profile h = A * (1 - r²)^3.
    // The second derivative along the flow gives a bright crest and a
    // darker shoulder, even in the shadow cast by the train.
    vec2 grad = -3.6 * amp * f * f * q / radius;
    grad.x += 0.28 * d.x * grad.y;
    return vec4(grad * (spacing.y * radius.y) / spacing,
                amp * 8.3 * f * (f - 4.0 * q.y * q.y), amp * f * f);
}

vec3 disturbances(vec2 p) {
    vec3 pulse = vec3(0.0);
    for (int i = 0; i < u_splash_count; ++i) {
        vec4 hit = u_splashes[i];
        if (waterDistance(hit.xy) <= 0.0) continue;
        vec2 delta = p - waterPlane(hit.xy);
        float r = length(delta);
        float age = hit.z;
        // Outgoing shallow-water pulse, c = sqrt(g*h) for a 14 cm surface layer.
        // The packet widens as it travels and loses energy around its circumference.
        float width = 0.14 + 0.07 * age;
        float q = (r - 1.17 * age) / width;
        if (abs(q) > 3.0) continue;
        float damping = exp(-0.7 * q * q - 0.85 * age) * inversesqrt(1.0 + 5.0 * r);
        float envelope = hit.w * damping * (1.0 - smoothstep(1.4, 2.0, age));
        float crest = cos(3.5 * q);
        float radial = -(3.5 * sin(3.5 * q) + 1.4 * q * crest) * (0.024 / width);
        pulse.xy += delta / max(r, 0.045) * radial * envelope;
        pulse.z += crest * envelope;
    }
    return pulse;
}

mediump vec3 waterColor(vec2 uv, float edgeDistance) {
    float mask = smoothstep(0.0, 4.0, edgeDistance);
    float near = clamp((uv.y - 0.54) / 0.46, 0.0, 1.0);
    vec2 p = waterPlane(uv);
    // LOW RAM NEAR ZERO BATTERY: reuse the water pass and its normal map.
    // Only the narrow transition strip evaluates both wave fields.
    const float STATION_END = 0.650;
    const float STATION_START = 0.585;
    float stationWeight = 1.0 - smoothstep(STATION_START, STATION_END, uv.y);
    float ridge = 0.0;
    vec3 waves = uv.y > STATION_START ? localWaves(p) : vec3(0.0);
    if (uv.y < STATION_END) {
        const vec2 current = vec2(-0.530, 0.848);
        const vec2 across = vec2(current.y, -current.x);
        vec2 pos = vec2(dot(p, across), dot(p, current));
        // Longer waves travel faster. Both scales share a single current.
        vec4 crests = stationCrest(pos, vec2(2.24, 0.99), 3328.0)
                    + stationCrest(pos + vec2(0.73, 0.31), vec2(1.64, 0.77), 3800.0);
        ridge = stationWeight * crests.w;
        vec2 gradient = across * crests.x + current * crests.y;
        waves = mix(waves, vec3(gradient, crests.z), stationWeight);
    }
    const vec2 NEUTRAL = vec2(128.0 / 255.0);
    vec2 fine = texture(water_normal, p * 0.91 + time * vec2(0.17, -0.04)).rg - NEUTRAL;
    vec3 pulse = disturbances(p);
    float roughness = 0.052 + min(0.12, abs(waves.z) * 0.12);
    vec2 slope = waves.xy + roughness * (1.0 - 0.48 * stationWeight) * fine + pulse.xy;

    // Limit refraction along both submerged rails and in the clear shallows.
    float railA = abs(uv.y - (0.675 - 0.144 * uv.x));
    float railB = abs(uv.y - (0.729 - 0.200 * uv.x));
    float rail = (1.0 - smoothstep(0.004, 0.017, min(railA, railB)))
               * (1.0 - smoothstep(0.70, 0.81, uv.x));
    float shallows = smoothstep(0.32, 0.92, near);
    float bend = mask * (1.0 - 0.92 * rail) * (1.0 - 0.56 * shallows);
    bend *= smoothstep(0.0, 0.012, min(min(uv.x, 1.0 - uv.x), 1.0 - uv.y));
    // Distant waves move light right up to the train, but the image
    // displacement fades before a sample can cross onto solid objects.
    if (uv.y < STATION_END) {
        bend *= mix(1.0, 0.54, stationWeight) * smoothstep(2.0, 15.0, edgeDistance);
    }
    vec2 refracted = uv + (slope + 0.8 * pulse.xy) * vec2(0.034, 0.015) * bend;
    mediump vec3 base = texture(station, refracted).rgb;

    // Reflection strengthens toward grazing angles. Light, refraction and
    // the moving patches of focused sunlight all follow the same surface.
    vec3 normal = normalize(vec3(-slope, 1.0));
    vec3 eye = normalize(vec3(-0.045 * p.x, 1.0, 0.29 + near));
    const vec3 sun = vec3(-0.251, -0.823, 0.510);
    float grazing = 1.0 - clamp(dot(normal, eye), 0.0, 1.0);
    float fresnel = 0.02 + 0.98 * grazing * grazing * grazing * grazing * grazing;
    float spec = max(dot(normal, normalize(eye + sun)), 0.0);
    float glitter = pow(spec, 120.0) * (0.42 + 0.58 * smoothstep(-0.2, 0.3, fine.y));
    float focus = texture(caustics, p * 0.61 + 0.42 * slope).r;
    float caustic = smoothstep(0.50, 0.91, focus + waves.z * 0.16);
    mediump vec3 lit = base * (1.0 + 0.40 * (dot(normal, sun) - sun.z));
    lit += vec3(0.50, 0.91, 0.95) * (caustic - 0.20) * mix(0.038, 0.106, shallows);
    lit = mix(lit, vec3(0.56, 0.82, 0.98), 0.48 * fresnel);
    lit = mix(lit, vec3(1.0, 0.99, 0.93), (0.64 - 0.49 * stationWeight) * glitter);
    // Small, broken sky reflections on the raised faces of local waves.
    float shine = smoothstep(0.32, 1.35, waves.z) * (0.5 + fine.x);
    lit += (1.0 - lit) * vec3(0.13, 0.20, 0.23) * shine;
    // In the platform shadow, reflect a sliver of sky from each passing crest.
    lit += (1.0 - lit) * vec3(1.48, 1.97, 2.18) * ridge * (1.0 + 0.42 * fine.y);
    // Opposite sides of a passing ripple focus and disperse the light.
    lit += vec3(0.72, 0.92, 1.0) * (0.29 * pulse.z);
    return mix(base, clamp(lit, 0.0, 1.0), mask * (1.0 - mix(0.80, 0.16, stationWeight) * rail));
}
