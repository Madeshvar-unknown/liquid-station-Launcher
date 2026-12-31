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

// The app wraps time on the hour. Round the slower rates to complete cycles.
vec2 waterClock(vec2 hz) {
    return fract(time * (round(hz * (0.70 * 3600.0)) / 3600.0));
}

// Horizontal orbital displacement from an incoming swell and its echo.
// Mirror the phase at the shoreline. The outgoing component has the
// opposite horizontal velocity and loses energy as it leaves the wall.
float shoreMotion(vec2 uv, vec2 p) {
    // Approximate the main reflecting faces in artwork pixels. The detailed
    // distance mask still clips individual posts, rocks and railings.
    float x = uv.x * 1080.0;
    float wall = 1430.0 - 40.0 * smoothstep(290.0, 680.0, x)
               - 0.43 * max(0.0, x - 810.0);
    float waterline = max(1284.0, wall);
    float coastY = waterPlane(vec2(uv.x, waterline / 2400.0)).y;
    float distanceM = max(0.0, p.y - coastY);
    vec2 clock = 6.2831853 * waterClock(vec2(0.670, 0.385));
    float phase = clock.x + 0.36 * p.x + 0.45 * sin(clock.y + 1.47 * p.x);
    float incoming = phase + 2.25 * p.y;
    // Allow a short run-up before the water drains back.
    float echo = incoming - 4.50 * distanceM - 0.82;
    float reflection = 0.48 / (1.0 + 0.80 * distanceM);
    return sin(incoming) - reflection * sin(echo);
}

// Centre lines of the dark strokes in station_bg, in artwork pixels at
// x = 880, 940, 980 and 1040. Extend each through gaps in the reflection.
// These guides displace the original paint. They never generate colour.
const vec4 shadowRows[17] = vec4[17](
    vec4(1284, 1284, 1284, 1284),
    vec4(1310, 1306, 1304, 1300),
    vec4(1330, 1325, 1320, 1315),
    vec4(1354, 1341, 1334, 1330),
    vec4(1368, 1356, 1350, 1345),
    vec4(1380, 1375, 1370, 1363),
    vec4(1397, 1389, 1387, 1384),
    vec4(1405, 1396, 1400, 1394),
    vec4(1415, 1408, 1409, 1406),
    vec4(1425, 1424, 1420, 1417),
    vec4(1435, 1437, 1439, 1440),
    vec4(1444, 1444, 1449, 1450),
    vec4(1458, 1464, 1463, 1466),
    vec4(1470, 1477, 1477, 1483),
    vec4(1489, 1493, 1488, 1493),
    vec4(1501, 1506, 1501, 1505),
    vec4(1528, 1531, 1516, 1517)
);

// A pair holds the displaced row and the distance back to the source.
// Each guide travels less than half the gap to its neighbours.
vec2 stroke(int index, float x, vec4 weights) {
    float i = float(index);
    float rate = 0.52 + 0.25 * fract(i * 0.618);
    vec2 phase = 6.2831853 * waterClock(vec2(rate, 0.09 + 0.004 * i));
    float along = (x - 940.0) * (0.010 + 0.008 * fract(i * 0.41));
    float swing = 2.25 + 0.90 * fract(i * 0.73);
    // Tightest pair lies at y=1437/1444. Limit its compression.
    if (index >= 6 && index <= 11) swing *= 0.85;
    // Vary the strength slowly so consecutive returns differ.
    swing *= 0.92 + 0.08 * sin(phase.y + i * 2.4);
    float shift = swing * sin(phase.x + i * 1.41 + along);
    return vec2(dot(weights, shadowRows[index]) - shift, shift);
}

float paintedShift(vec2 px) {
    vec3 t = smoothstep(vec3(880, 940, 980), vec3(940, 980, 1040), vec3(px.x));
    vec4 weights = vec4(1.0 - t.x, t.x - t.y, t.y - t.z, t.z);
    // Find the two moving guides around the pixel. Interpolate their
    // offsets, not their colours, to keep the original shadows distinct.
    vec2 top = vec2(shadowRows[0].x, 0.0);
    vec2 bottom = stroke(16, px.x, weights);
    int lo = 0;
    for (int jump = 8; jump > 0; jump /= 2) {
        vec2 mid = stroke(lo + jump, px.x, weights);
        if (mid.x <= px.y) {
            top = mid;
            lo += jump;
        } else {
            bottom = mid;
        }
    }
    float f = clamp((px.y - top.x) / (bottom.x - top.x), 0.0, 1.0);
    return mix(top.y, bottom.y, f);
}

// Short, foreshortened ripples break up the painted reflections. The
// two scales share the existing normal map and use different travel times.
vec4 surfaceDetail(vec2 p) {
    const vec2 neutral = vec2(128.0 / 255.0);
    vec2 a = texture(water_normal, p * vec2(0.23, 0.69)
                     + waterClock(vec2(0.175, 0.625))).rg - neutral;
    vec2 b = texture(water_normal, p * vec2(0.76, 1.75) + 0.044 * a
                     + waterClock(vec2(-0.1325, 0.48))).rg - neutral;
    return vec4(0.66 * a + 0.46 * b, a);
}

// Reflect just the portion of the station above each waterline. The
// narrow band reuses the existing artwork and the local surface slope.
mediump vec3 shoreReflection(vec2 px, vec2 fine, mediump vec3 base, float edge) {
    if (px.y > 1470.0 || px.x < 365.0) return base;
    float front = 1390.0 - 0.435 * max(px.x - 810.0, 0.0);
    float wall = 1410.0 - 0.23 * max(px.x - 545.0, 0.0);
    float line = mix(wall, front, smoothstep(660.0, 710.0, px.x));
    float across = smoothstep(370.0, 425.0, px.x);
    float post = smoothstep(972.0, 997.0, px.x);
    line = mix(line, 1335.0 - 0.34 * (px.x - 1021.0), post);
    float depth = px.y - line;
    float strength = across * smoothstep(0.0, 7.0, edge) * smoothstep(0.0, 5.0, depth)
                   * (1.0 - smoothstep(0.0, 83.0, depth));
    if (strength < 0.001) return base;
    vec2 mirror = vec2(px.x, line - 1.35 * depth);
    mirror += (0.38 + depth * 0.021) * fine * vec2(26.0, 18.0);
    mediump vec3 reflected = texture(station, mirror / vec2(1080, 2400)).rgb;
    mediump vec3 tint = reflected * vec3(0.48, 0.76, 0.90) + vec3(0.015, 0.065, 0.105);
    return mix(base, tint, strength * mix(0.32, 0.62, post));
}

mediump vec3 waterColor(vec2 uv, float edgeDistance) {
    float mask = smoothstep(0.0, 4.0, edgeDistance);
    const vec2 pixel = 1.0 / vec2(1080.0, 2400.0);
    vec2 px = uv * vec2(1080, 2400);
    vec2 p = waterPlane(uv);
    vec4 surfaceFlow = surfaceDetail(p);
    vec2 fine = surfaceFlow.xy;
    vec2 swell = surfaceFlow.zw;
    // Most of the lateral displacement comes from the longer waves.
    // Fine chop breaks reflections without pulling the bottom into streaks.
    vec2 ripplePx = swell * vec2(16.0, 4.5) + fine * vec2(3.7, 3.3);
    // Quieter water sheltered by the platform, more exposed at the rails.
    float shelter = (1.0 - smoothstep(1415.0, 1525.0, px.y))
                  * (1.0 - smoothstep(690.0, 840.0, px.x));
    ripplePx *= 1.0 - 0.64 * shelter;
    ripplePx.y *= smoothstep(0.0, 12.0, 2400.0 - px.y);
    ripplePx.x *= smoothstep(0.0, 16.0, min(px.x, 1080.0 - px.x));
    float painted = smoothstep(830.0, 870.0, px.x) * (1.0 - smoothstep(1510.0, 1570.0, px.y));
    vec2 detail = vec2(0.0);
    if (painted > 0.0) {
        float shift = paintedShift(px);
        float lateral = smoothstep(1320.0, 1380.0, px.y) * (1.0 - smoothstep(1068.0, 1080.0, px.x));
        detail = (vec2(0.42 * lateral, 1.0) * shift + ripplePx)
               * smoothstep(1.0, 23.0, edgeDistance) * pixel;
        // The painting already contains the shadow and its sky reflection.
        // Skip the open-water lighting and wave groups between touches.
        if (painted == 1.0 && u_splash_count == 0) {
            return shoreReflection(px, fine, texture(station, uv + detail).rgb, edgeDistance);
        }
    }
    float near = clamp((uv.y - 0.54) / 0.46, 0.0, 1.0);
    // LOW RAM NEAR ZERO BATTERY: reuse the normal map in the existing
    // pass. The smaller chop and the longer swell approach the same shore.
    float bay = 1.0 - smoothstep(0.620, 0.735, uv.y);
    float excursion = bay > 0.0 ? shoreMotion(uv, p) : 0.0;
    vec3 waves = uv.y > 0.585 ? localWaves(p) : vec3(0.0);
    if (bay > 0.0) {
        waves *= smoothstep(0.585, 0.64, uv.y);
        waves.xy += bay * (swell * vec2(0.041, 0.092) + fine * 0.040);
    }
    vec3 pulse = disturbances(p);
    float roughness = 0.052 + min(0.12, abs(waves.z) * 0.12);
    vec2 slope = waves.xy + roughness * (1.0 - 0.48 * bay) * fine + pulse.xy;

    // Limit refraction along both submerged rails and in the clear shallows.
    float railA = abs(uv.y - (0.675 - 0.144 * uv.x));
    float railB = abs(uv.y - (0.729 - 0.200 * uv.x));
    float track = min(railA, railB) * 2400.0;
    float width = mix(13.0, 3.0, uv.x);
    float railSpan = 1.0 - smoothstep(0.74, 0.77, uv.x);
    float rail = railSpan * (1.0 - smoothstep(width, width + 12.0, track));
    float shallows = smoothstep(0.32, 0.92, near);
    float bend = mask * (1.0 - 0.92 * rail) * (1.0 - 0.56 * shallows);
    bend *= smoothstep(0.0, 0.012, min(min(uv.x, 1.0 - uv.x), 1.0 - uv.y));
    vec2 offset = (slope + 0.8 * pulse.xy) * vec2(0.034, 0.015) * bend;
    if (bay > 0.0) {
        // Project shoreward travel into artwork pixels. Reflect the
        // foreshortening of the surface and steer along the gaps between
        // the distant posts, where sideways drift would touch the metal.
        float scale = 0.46 + 0.54 * ((uv.y - 0.54) / 0.46);
        float lateral = smoothstep(0.540, 0.566, uv.y);
        vec2 velocity = scale * vec2(((uv.x - 0.5) * 172.0 + 6.0) * lateral, 242.0 * scale);

        float amplitude = mix(0.078, 0.11, smoothstep(0.67, 0.90, uv.x));
        vec2 drift = velocity * (amplitude + 0.012 * swell.y);
        // Limit travel to the water between the rails and at the coast.
        // Leave room for touch refraction, even on the strongest return.
        float room = max(0.0, edgeDistance - 1.25);
        float reach = mix(48.0, max(0.0, track - width), railSpan);
        // Constrain the amplitude before the oscillation. A hard cut at
        // the crest would flatten the turn and stretch the sleepers.
        float limit = min(0.39 * reach, 0.65 * room);
        drift *= limit * inversesqrt(limit * limit + dot(drift, drift));
        drift *= excursion;
        drift.x *= smoothstep(0.0, 0.025, min(uv.x, 1.0 - uv.x));
        drift *= bay * mask;
        offset *= mix(1.0, 0.44 * smoothstep(0.0, 21.0, room), bay);
        offset += pixel * drift;
    }
    offset = mix(offset, detail + pulse.xy * vec2(0.06, 0.027) * bend
                        * smoothstep(2.0, 20.0, edgeDistance), painted);
    vec2 smallBend = ripplePx * (1.0 + 0.55 * rail) * smoothstep(1.0, 23.0, edgeDistance)
                   * (1.0 - 0.49 * shallows) * pixel;
    offset += (1.0 - painted) * smallBend;
    // Bound the combined distortion, including taps, to the signed mask.
    if (edgeDistance < 24.0) {
        vec2 deltaPx = offset * vec2(1080.0, 2400.0);
        offset *= min(1.0, max(0.0, edgeDistance - 1.0) / max(length(deltaPx), 0.01));
    }
    mediump vec3 base = texture(station, uv + offset).rgb;
    base = shoreReflection(px, fine, base, edgeDistance);

    // Reflection strengthens toward grazing angles. Light, refraction and
    // the moving patches of focused sunlight all follow the same surface.
    vec3 normal = normalize(vec3(-slope, 1.0));
    vec3 eye = normalize(vec3(-0.045 * p.x, 1.0, 0.29 + near));
    const vec3 sun = vec3(-0.251, -0.823, 0.510);
    float grazing = 1.0 - clamp(dot(normal, eye), 0.0, 1.0);
    float fresnel = 0.02 + 0.98 * grazing * grazing * grazing * grazing * grazing;
    float spec = max(dot(normal, normalize(eye + sun)), 0.0);
    float glitter = pow(spec, 120.0) * (0.42 + 0.58 * smoothstep(-0.2, 0.3, fine.y));
    float caustic = 0.20;
    if (bay < 1.0) {
        float focus = texture(caustics, p * 0.61 + 0.42 * slope).r;
        caustic = mix(smoothstep(0.50, 0.91, focus + waves.z * 0.16), 0.20, bay);
    }
    mediump vec3 lit = base * (1.0 + 0.40 * (dot(normal, sun) - sun.z));
    lit += vec3(0.50, 0.91, 0.95) * (caustic - 0.20) * mix(0.038, 0.106, shallows);
    lit = mix(lit, vec3(0.56, 0.82, 0.98), (0.48 + 0.20 * bay) * fresnel);
    lit = mix(lit, vec3(1.0, 0.99, 0.93), (0.64 - 0.45 * bay) * glitter);
    // Small, broken sky reflections on the raised faces of local waves.
    float shine = smoothstep(0.32, 1.35, waves.z) * (0.5 + fine.x);
    lit += (1.0 - lit) * vec3(0.13, 0.20, 0.23) * shine;
    lit = mix(lit, base, painted);
    // Opposite sides of a passing ripple focus and disperse the light.
    lit += vec3(0.72, 0.92, 1.0) * (0.29 * pulse.z);
    return mix(base, clamp(lit, 0.0, 1.0), mask * (1.0 - mix(0.80, 0.16, bay) * rail));
}
