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

float waterNear(vec2 uv) {
    return clamp((uv.y - 0.525) / 0.475, 0.0, 1.0);
}

uniform int u_splash_count;
uniform highp vec4 u_splashes[4]; // artwork UV, age in seconds, strength

// Project the bay onto a horizontal plane in metres. Distant crests are
// narrower and closer together on screen than those over the pebbles.
vec2 waterPlane(vec2 p) {
    float near = waterNear(p);
    return vec2(5.0 * (p.x - 0.5), 4.8 * (near - 1.0)) / (0.40 + 0.60 * near);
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
    float mask = smoothstep(0.0, 3.0, edgeDistance);
    float near = waterNear(uv);
    float farWater = 1.0 - smoothstep(0.06, 0.30, near);
    vec2 p = waterPlane(uv);
    vec3 waves = localWaves(p);
    // Keep the surface quiet between groups. Wind roughens passing crests.
    const vec2 NEUTRAL = vec2(128.0 / 255.0);
    vec2 fine = texture(water_normal, p * 0.91 + time * vec2(0.17, -0.04)).rg - NEUTRAL;
    vec3 pulse = disturbances(p);
    float roughness = mix(0.052, 0.15, farWater) + min(0.12, abs(waves.z) * 0.12);
    vec2 slope = waves.xy + roughness * fine + pulse.xy;

    // The water above the rails still moves and reflects light. Protect only
    // their narrow silhouettes against refraction.
    float railA = abs(uv.y - (0.675 - 0.144 * uv.x));
    float railB = abs(uv.y - (0.729 - 0.200 * uv.x));
    float rail = (1.0 - smoothstep(0.0025, 0.009, min(railA, railB)))
               * (1.0 - smoothstep(0.70, 0.81, uv.x));
    float shallows = smoothstep(0.32, 0.92, near);
    float bend = mask * (1.0 - 0.90 * rail) * (1.0 - 0.56 * shallows);
    bend *= smoothstep(0.0, 0.012, min(min(uv.x, 1.0 - uv.x), 1.0 - uv.y));
    vec2 shift = (slope + 0.8 * pulse.xy) * vec2(0.034, mix(0.015, 0.009, farWater)) * bend;
    // Keep the refracted sample on the water side of the true coastline.
    // Even tiny gaps and posts stay visible; the wave's lighting carries
    // right up to a wall while displacement disappears at the edge.
    if (uv.y < WATER_BOTTOM && edgeDistance < 23.8) {
        float travelPixels = length(shift * vec2(1080.0, 2400.0));
        shift *= min(1.0, max(0.0, edgeDistance - 2.0) / max(travelPixels, 0.01));
    }
    vec2 refracted = uv + shift;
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
    float focus = texture(caustics, p * 0.61 + 0.42 * slope + farWater * time * vec2(0.047, -0.031)).r;
    float caustic = smoothstep(0.50, 0.91, focus + waves.z * 0.16);
    mediump vec3 lit = base * (1.0 + 0.40 * (dot(normal, sun) - sun.z));
    lit += vec3(0.50, 0.91, 0.95) * (caustic - 0.20) * mix(0.085, 0.106, shallows);
    lit = mix(lit, vec3(0.56, 0.82, 0.98), 0.48 * fresnel);
    lit = mix(lit, vec3(1.0, 0.99, 0.93), 0.64 * glitter);
    // Small, broken sky reflections on the raised faces of local waves.
    float shine = smoothstep(0.32, 1.35, waves.z) * (0.5 + fine.x);
    lit += (1.0 - lit) * vec3(0.13, 0.20, 0.23) * shine;
    // Intermittent wave wash at the bank and platform. The same packet
    // curvature drives the brightness, including in very narrow water gaps.
    float contact = (1.0 - smoothstep(3.0, 18.0, edgeDistance)) *
                    clamp(waves.z * 0.45 + fine.y * 0.9, -0.5, 0.7);
    lit += vec3(0.06, 0.135, 0.16) * contact;
    // Opposite sides of a passing ripple focus and disperse the light.
    lit += vec3(0.72, 0.92, 1.0) * (0.29 * pulse.z);
    return mix(base, clamp(lit, 0.0, 1.0), mask * (1.0 - 0.12 * rail));
}
