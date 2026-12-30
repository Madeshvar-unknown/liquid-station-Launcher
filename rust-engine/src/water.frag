uniform sampler2D water_normal;
uniform sampler2D caustics;

float shorelineY(float x) {
    // Source-art UVs (0.0 = top sky, 1.0 = bottom pebbles).
    // Hug the grassy island edge, concrete platform wall, train skirt, and open bay.
    float y = mix(0.596, 0.584, smoothstep(0.25, 0.40, x));
    y -= 0.012 * (1.0 - smoothstep(0.025, 0.075, x));
    y = mix(y, 0.592, smoothstep(0.42, 0.49, x));
    y = mix(y, 0.579, smoothstep(0.49, 0.65, x));
    y -= 0.024 * clamp((x - 0.765) / 0.135, 0.0, 1.0);
    // Follow the train skirt to the last carriage and the water beyond it.
    return mix(y, 0.555, smoothstep(0.90, 0.94, x));
}

uniform int u_splash_count;
uniform highp vec4 u_splashes[4]; // artwork UV, age in seconds, strength

// Project the bay onto a horizontal plane in metres. Distant crests are
// narrower and closer together on screen than those over the pebbles.
vec2 waterPlane(vec2 p) {
    float near = clamp((p.y - 0.54) / 0.46, 0.0, 1.0);
    return vec2(5.0 * (p.x - 0.5), 4.8 * (near - 1.0)) / (0.46 + 0.54 * near);
}

// Linear gravity waves. Each component contributes the gradient of its
// height field and the negative Laplacian used for light convergence.
vec3 swell(vec2 p, vec2 direction, float wavelength, float amplitude, float phase) {
    const float TAU = 6.28318530718;
    float k = TAU / wavelength;
    // omega^2 = g*k. Round to whole cycles over the renderer's one-hour loop.
    float omega = floor(sqrt(9.81 * k) * (3600.0 / TAU) + 0.5) * (TAU / 3600.0);
    float angle = k * dot(direction, p) - omega * time + phase;
    return amplitude * k * vec3(direction * cos(angle), k * sin(angle));
}

vec3 disturbances(vec2 p) {
    vec3 pulse = vec3(0.0);
    for (int i = 0; i < u_splash_count; ++i) {
        vec4 hit = u_splashes[i];
        if (hit.y <= shorelineY(hit.x)) continue;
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

mediump vec3 waterColor(vec2 uv) {
    float shore = shorelineY(uv.x);
    if (uv.y <= shore) return texture(station, uv).rgb;
    float mask = smoothstep(0.0, 0.013, uv.y - shore);
    float near = clamp((uv.y - 0.54) / 0.46, 0.0, 1.0);
    vec2 p = waterPlane(uv);
    // Dominant breeze from the train, with weaker crossing swells and fine chop.
    vec3 waves = swell(p, vec2(-0.960,  0.280), 1.32, 0.016, 0.3)
               + swell(p, vec2(-0.600,  0.800), 0.83, 0.008, 1.7)
               + swell(p, vec2(-0.800, -0.600), 0.53, 0.004, 4.1)
               + swell(p, vec2( 0.280,  0.960), 0.32, 0.002, 2.2);
    const vec2 NEUTRAL = vec2(128.0 / 255.0);
    vec2 fine = texture(water_normal, p * 0.91 + time * vec2(0.17, -0.04)).rg - NEUTRAL;
    vec2 chop = texture(water_normal, p * 1.57 + time * vec2(0.11, 0.07)).rg - NEUTRAL;
    vec3 pulse = disturbances(p);
    vec2 slope = waves.xy + 0.11 * fine + 0.058 * chop + pulse.xy;

    // Limit refraction along both submerged rails and in the clear shallows.
    float railA = abs(uv.y - (0.675 - 0.144 * uv.x));
    float railB = abs(uv.y - (0.729 - 0.200 * uv.x));
    float rail = (1.0 - smoothstep(0.004, 0.017, min(railA, railB)))
               * (1.0 - smoothstep(0.70, 0.81, uv.x));
    float shallows = smoothstep(0.32, 0.92, near);
    float bend = mask * (1.0 - 0.92 * rail) * (1.0 - 0.69 * shallows);
    bend *= smoothstep(0.0, 0.012, min(min(uv.x, 1.0 - uv.x), 1.0 - uv.y));
    vec2 refracted = uv + (slope + 0.8 * pulse.xy) * vec2(0.028, 0.012) * bend;
    refracted.y = max(refracted.y, shorelineY(refracted.x));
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
    float caustic = smoothstep(0.50, 0.91, focus + waves.z * 0.105);
    mediump vec3 lit = base * (1.0 + 0.24 * (dot(normal, sun) - sun.z));
    lit += vec3(0.50, 0.91, 0.95) * (caustic - 0.20) * mix(0.038, 0.106, shallows);
    lit = mix(lit, vec3(0.56, 0.82, 0.98), 0.48 * fresnel);
    lit = mix(lit, vec3(1.0, 0.99, 0.93), 0.64 * glitter);
    // Opposite sides of a passing ripple focus and disperse the light.
    lit += vec3(0.72, 0.92, 1.0) * (0.29 * pulse.z);
    return mix(base, clamp(lit, 0.0, 1.0), mask * (1.0 - 0.80 * rail));
}
