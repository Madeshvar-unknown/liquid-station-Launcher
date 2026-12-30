uniform int u_glass_count;
uniform highp vec4 u_glass_rects[4];
uniform highp float u_glass_radii[4];
uniform highp vec2 u_viewport;
uniform highp vec2 u_ripple_origin;
uniform highp float u_ripple_t;
uniform highp vec2 crop;
uniform highp float scroll;

// All distances and gradients are in screen pixels, including the corner arcs.
float sdRoundBox(vec2 p, vec2 halfSize, float radius, out vec2 normal) {
    vec2 q = abs(p) - halfSize + radius;
    vec2 corner = max(q, vec2(0.0));
    float len = length(corner);
    vec2 axis = q.x > q.y ? vec2(1.0, 0.0) : vec2(0.0, 1.0);
    normal = sign(p) * (len > 0.0 ? corner / len : axis);
    return len + min(max(q.x, q.y), 0.0) - radius;
}

mediump vec3 frost(vec2 center, vec2 stepUV) {
    vec2 dx = vec2(stepUV.x, 0.0);
    vec2 dy = vec2(0.0, stepUV.y);
    mediump vec3 taps = texture(station, center).rgb * 2.0;
    taps += texture(station, center + dx).rgb + texture(station, center - dx).rgb;
    taps += texture(station, center + dy).rgb + texture(station, center - dy).rgb;
    taps += texture(station, center + dx + dy).rgb + texture(station, center - dx - dy).rgb;
    taps += texture(station, center + dx - dy).rgb + texture(station, center - dx + dy).rgb;
    return taps / 10.0;
}

void main() {
    // gl_FragCoord starts at bottom left. Android bounds and station UV start at top left.
    vec2 pixel = vec2(gl_FragCoord.x, u_viewport.y - gl_FragCoord.y);
    vec2 uvPerPixel = crop / u_viewport;
    float unit = min(u_viewport.x, u_viewport.y);
    vec2 sampleUV = uv;
    mediump float highlight = 0.0;
    // Keep the glass tap effect on land. Water taps already disturb the surface.
    vec2 origin = 0.5 + (u_ripple_origin - 0.5) * crop;
    origin.x += (scroll - 0.5) * 0.024;
    if (u_ripple_t > 0.0 && waterDistance(origin) <= 0.0) {
        vec2 delta = pixel - u_ripple_origin * u_viewport;
        float distancePx = length(delta);
        float t = u_ripple_t;
        float band = (distancePx / unit - 0.82 * t) / (0.022 + 0.021 * t);
        if (abs(band) < 2.5) {
            float envelope = exp(-band * band) * (1.0 - t) * (1.0 - t);
            sampleUV += delta / max(distancePx, 1.0) * uvPerPixel * unit * 0.004 * band * envelope;
            highlight = 0.19 * envelope;
        }
    }

    float coast = waterDistance(sampleUV);
    mediump vec3 scene;
    if (coast > 0.0) {
        scene = waterColor(sampleUV, coast);
    } else {
        scene = sampleUV.y < 0.54 ? stationColor(sampleUV) : texture(station, sampleUV).rgb;
    }
    if (u_glass_count > 0) {
        for (int i = 0; i < u_glass_count; ++i) {
            vec4 rect = u_glass_rects[i] * u_viewport.xyxy;
            vec2 halfSize = (rect.zw - rect.xy) * 0.5;
            vec2 p = pixel - rect.xy - halfSize;
            if (any(greaterThan(abs(p), halfSize))) continue;
            float radius = min(u_glass_radii[i] * unit, min(halfSize.x, halfSize.y));
            vec2 normal;
            float d = sdRoundBox(p, halfSize, radius, normal);
            if (d >= 0.0) continue;

            float bevelWidth = min(unit * 0.018, min(halfSize.x, halfSize.y));
            float bevel = smoothstep(-bevelWidth, 0.0, d);
            vec2 bent = sampleUV - normal * uvPerPixel * (0.46 * bevelWidth * bevel);
            mediump vec3 blurred = frost(bent, uvPerPixel * (unit * 0.0065));
            mediump vec3 glass = mix(scene, blurred, 0.48 + 0.48 * bevel);
            float diagonal = dot(p / halfSize, vec2(0.64, 0.36));
            float streak = diagonal - 1.25 * sin(time * 0.23);
            mediump float sheen = 0.048 * exp(-12.0 * streak * streak);
            mediump float key = 0.5 + 0.5 * dot(normal, vec2(-0.6, -0.8));
            mediump float rim = smoothstep(-1.7, -0.7, d) * (0.22 + 0.58 * key * key);
            glass *= 1.0 - 0.065 * bevel * (1.0 - key);
            glass += (1.0 - glass) * vec3(0.80, 0.94, 1.0) * (rim + sheen);
            scene = mix(scene, glass, smoothstep(0.0, 0.75, -d));
            break;
        }
    }
    scene += (1.0 - scene) * vec3(0.31, 0.88, 1.0) * highlight;
    color = vec4(scene, 1.0);
}
