// The Wrapped backgrounds. Each scene is a brightness field run through a heat-map palette, with
// film grain on top. uv is 0..1 from the page's top left; asp is height / width; t is seconds on
// the page; k is the scene's own dial (see WrappedScene).

float hash(vec2 p) { p = fract(p * vec2(123.34, 456.21)); p += dot(p, p + 45.32); return fract(p.x * p.y); }

float noise(vec2 p) {
    vec2 i = floor(p), f = fract(p);
    f = f * f * f * (f * (f * 6.0 - 15.0) + 10.0);
    return mix(mix(hash(i), hash(i + vec2(1.0, 0.0)), f.x), mix(hash(i + vec2(0.0, 1.0)), hash(i + vec2(1.0, 1.0)), f.x), f.y);
}

float fbm(vec2 p) { return noise(p) * 0.6 + noise(p * 2.03 + 7.1) * 0.28 + noise(p * 4.1 + 3.7) * 0.12; }

mat2 rot(float a) { float c = cos(a), s = sin(a); return mat2(c, -s, s, c); }

const vec3 INK = vec3(0.114, 0.114, 0.114);

vec3 ramp(float v, vec3 a, vec3 b, vec3 c, vec3 d, vec3 e) {
    v = clamp(v, 0.0, 1.0);
    vec3 o = mix(INK, a, smoothstep(0.02, 0.24, v));
    o = mix(o, b, smoothstep(0.24, 0.42, v));
    o = mix(o, c, smoothstep(0.42, 0.58, v));
    o = mix(o, d, smoothstep(0.60, 0.80, v));
    return mix(o, e, smoothstep(0.82, 1.0, v));
}

// Ink, violet, sky, olive, mint, peach.
vec3 violet(float v) {
    return ramp(v, vec3(0.35, 0.25, 0.84), vec3(0.51, 0.74, 0.96), vec3(0.35, 0.49, 0.03), vec3(0.74, 0.91, 0.84), vec3(0.94, 0.86, 0.70));
}
// Ink, red, green, blue, ice, lilac.
vec3 ember(float v) {
    v = clamp(v, 0.0, 1.0);
    vec3 o = mix(INK, vec3(0.32, 0.14, 0.13), smoothstep(0.0, 0.16, v));
    o = mix(o, vec3(0.88, 0.30, 0.20), smoothstep(0.14, 0.28, v));
    o = mix(o, vec3(0.09, 0.84, 0.33), smoothstep(0.30, 0.40, v));
    o = mix(o, vec3(0.22, 0.54, 0.95), smoothstep(0.42, 0.55, v));
    o = mix(o, vec3(0.67, 0.96, 1.0), smoothstep(0.60, 0.80, v));
    return mix(o, vec3(0.62, 0.68, 1.0), smoothstep(0.86, 1.0, v));
}
// Ink, green, coral, lilac, ice, teal.
vec3 lime(float v) {
    return ramp(v, vec3(0.25, 0.46, 0.14), vec3(0.98, 0.36, 0.27), vec3(0.60, 0.53, 1.0), vec3(0.75, 0.94, 1.0), vec3(0.19, 0.77, 0.80));
}

float blob(vec2 q, vec2 c, vec2 r, float a) { vec2 d = rot(a) * (q - c) / r; return exp(-dot(d, d)); }

// Rings spreading from the middle of the page, seen only straight above and below it.
float rings(vec2 q, float asp, float t, float k) {
    float r = length(q * vec2(0.86, 1.0));
    float a = abs(atan(q.x, abs(q.y)));
    float far = smoothstep(0.30, asp * 0.5, r);
    float wave = 0.5 + 0.5 * cos((r - t * 0.022) * 6.2832 / 0.215 - 0.6);
    float fan = exp(-pow(a / (0.33 + 0.30 * far), 2.6));
    float v = (0.10 + 0.86 * pow(wave, 1.4)) * fan * (0.14 + 0.90 * far) * smoothstep(0.34, 0.52, r);
    return v * (0.92 + 0.16 * k);
}

// Long slanted streaks along the top and bottom edges.
float streaks(vec2 q, float asp, float t, float k) {
    vec2 s = rot(-0.46) * (q + vec2(k * 3.7, k * 1.9));
    float n = noise(vec2(s.x * 1.7 - t * 0.05, s.y * 5.6 + t * 0.04)) * 0.78 + noise(vec2(s.x * 2.9 + 4.0, s.y * 8.0 - t * 0.05)) * 0.22;
    float e = (abs(q.y) + 0.16 * q.x) / (asp * 0.5);
    return smoothstep(0.14, 0.92, n) * smoothstep(0.42, 0.86, e) * 1.12 + 0.14 * smoothstep(0.55, 0.9, e);
}

// A row of leaning teardrops along the bottom, with their ghosts above.
float drops(vec2 uv, float asp, float t) {
    float y = (1.0 - uv.y) * asp;
    float bend = uv.x + 0.20 * y * y + 0.30 * y * uv.x - 0.10 * y - t * 0.012;
    float w = pow(0.5 + 0.5 * cos(bend * 6.2832 * (3.6 + uv.x * 1.8) - 1.1), 1.5);
    float h = 0.68 - 0.30 * uv.x + 0.07 * sin(bend * 11.0 + t * 0.3);
    float v = (0.18 + 0.72 * w) * smoothstep(h, h * 0.12, y);
    float top = uv.y * asp;
    float g = pow(0.5 + 0.5 * cos((uv.x + 0.24 * top) * 27.0), 3.0) * smoothstep(0.45, 0.0, top) * smoothstep(0.62, 0.25, uv.x);
    return v + g * 0.16;
}

// Layered bands around an ellipse: s is the distance from its edge, inwards positive.
float bands(float s) {
    return 0.76 * exp(-pow((s - 0.02) / 0.052, 2.0)) + 0.53 * smoothstep(0.03, 0.10, s) * smoothstep(0.42, 0.24, s) + 0.10 * smoothstep(-0.16, 0.0, s);
}

float hoops(vec2 q, float asp, float t) {
    float w = 0.02 * sin(t * 0.4);
    vec2 a = rot(-0.36) * (q - vec2(0.13 + w, -asp * 0.5 + 0.16));
    vec2 b = rot(-0.80) * (q - vec2(0.70, asp * 0.5 + 0.12 - w));
    float da = 0.56 - length(a * vec2(0.62, 1.16));
    float db = 0.62 - length(b * vec2(0.60, 1.05));
    return max(bands(da), bands(db));
}

float ripples(vec2 q, float asp, float t) {
    vec2 a = rot(0.06) * (q - vec2(-0.03, -asp * 0.5 + 0.17)) * vec2(0.62, 1.7);
    vec2 b = rot(-0.24) * (q - vec2(0.30, asp * 0.5 + 0.20)) * vec2(0.50, 1.15);
    float ra = length(a) + 0.02 * noise(q * 6.0 + t * 0.2), rb = length(b);
    float va = (0.40 + 0.30 * sin(ra * 34.0 - t * 0.9)) * smoothstep(0.40, 0.24, ra);
    float vb = (0.48 + 0.38 * sin(rb * 24.0 - t * 0.6)) * smoothstep(0.62, 0.44, rb);
    return max(va, vb) + 0.07 * smoothstep(0.34, 0.5, abs(q.x));
}

// Feathers fanned out from two points off the page.
float feathers(vec2 q, float asp, float t, float k) {
    vec2 a = q - vec2(-0.42 + k * 0.1, -asp * 0.5 - 0.62);
    vec2 b = q - vec2(0.75, asp * 0.5 + 0.52);
    float ta = atan(a.x, a.y) + t * 0.010, tb = atan(-b.x, -b.y) + t * 0.008;
    float ra = length(a), rb = length(b);
    float ca = 0.5 + 0.5 * cos(ta * 23.0 + 0.6 + ra * 2.4), cb = 0.5 + 0.5 * cos(tb * 19.0 + rb * 2.2);
    float ea = 1.12 + 0.12 * sin(ta * 5.0 + 1.0) + k * 0.24, eb = 1.24 + 0.14 * sin(tb * 4.0 + 2.0) - k * 1.0;
    float va = pow(ca, 0.7) * smoothstep(ea, ea - 0.34, ra) + 0.08 * smoothstep(ea + 0.2, ea, ra);
    float vb = pow(cb, 0.7) * smoothstep(eb, eb - 0.34, rb) + 0.08 * smoothstep(eb + 0.2, eb, rb);
    return max(va, vb) * 0.96;
}

float arcs(vec2 q, float asp, float t) {
    float a = length((q - vec2(-0.12, -asp * 0.5 - 1.02)) * vec2(0.62, 1.0));
    float b = length((q - vec2(0.42, asp * 0.5 + 1.00)) * vec2(0.62, 1.0));
    float ea = 1.58 - a, eb = 1.60 - b;
    float va = smoothstep(0.0, 0.16, ea) * (0.50 + 0.30 * sin(ea * 27.0 - t * 0.35));
    float vb = smoothstep(0.0, 0.16, eb) * (0.50 + 0.30 * sin(eb * 27.0 + t * 0.35));
    return max(va, vb);
}

float whirl(vec2 q, float t) {
    vec2 d = rot(-0.12) * (q - vec2(-0.02, -0.02)) * vec2(1.0, 2.05);
    float r = length(d), a = atan(d.y, d.x);
    float s = 0.5 + 0.5 * sin(a + r * 21.0 - t * 0.7);
    return s * smoothstep(0.66, 0.44, r) * (0.34 + 0.95 * r) + 0.17 * smoothstep(0.1, 0.9, length(q)) * noise(q * 1.7 + t * 0.05) * 1.4;
}

float window(vec2 q, float asp, float t) {
    vec2 b = vec2(0.355, 0.69);
    vec2 d = abs(q - vec2(0.01, 0.0)) - b + 0.355;
    float s = length(max(d, 0.0)) + min(max(d.x, d.y), 0.0) - 0.355;
    if (s < 0.0) return 0.58 * exp(s * 95.0);
    vec2 f = q * vec2(1.0, 0.72);
    float sw = 0.5 + 0.5 * sin(atan(f.y, f.x) * 2.0 + length(f) * 7.0 - t * 0.45 + 0.8);
    float glow = 0.58 * exp(-s * 34.0);
    return max(glow, (sw * sw) * smoothstep(0.0, 0.22, s) * 0.98);
}

// Violet light in two corners, falling in soft vertical folds. k floods it from below.
vec3 folds(vec2 uv, float asp, float t, float k) {
    float col = noise(vec2(floor(uv.x * 26.0) * 0.37, 2.0)) * 0.6 + noise(vec2(uv.x * 7.0, 4.0 + t * 0.12)) * 0.4;
    float a = smoothstep(0.62, 0.0, length((uv - vec2(0.02, 0.0)) * vec2(0.9, 2.1 + col)));
    float b = smoothstep(0.75, 0.0, length((uv - vec2(1.05, 1.0)) * vec2(0.9, 1.4 + col)));
    float c = smoothstep(0.42, 0.0, length((uv - vec2(0.05, 1.04)) * vec2(0.9, 1.6)));
    vec3 o = mix(INK, vec3(0.31, 0.23, 0.72), clamp(a + b + c * 0.8, 0.0, 1.0) * (0.72 + 0.12 * sin(t * 0.5)));
    float f = clamp(k * 1.5 - (1.0 - uv.y) * 1.15 + (col - 0.5) * 0.35, 0.0, 1.0);
    return mix(o, vec3(0.58, 0.56, 0.95), f * 0.9);
}

// A turning planet: k 0 is a small one in the middle, 1 fills the bottom of the page.
vec3 planet(vec2 q, float asp, float t, float k, bool violetOne) {
    float R = violetOne ? 0.235 : mix(0.38, 0.62, k);
    vec2 c = violetOne ? vec2(0.0, 0.0) : vec2(0.0, mix(0.06, asp * 0.5 - 0.08, k));
    vec2 d = (q - c) / R;
    float r2 = dot(d, d);
    vec3 o = INK;
    if (!violetOne) {
        float r = sqrt(r2);
        float rim = exp(-abs(r - 1.12) * 5.5) * smoothstep(0.96, 1.12, r);
        vec3 g = mix(vec3(0.21, 0.42, 0.12), vec3(0.45, 0.22, 0.13), 0.5 + 0.5 * sin(atan(d.y, d.x) + t * 0.3));
        o = mix(o, g, rim * 0.95 + 0.20 * smoothstep(0.6, 1.0, abs(q.x) + abs(q.y) * 0.3));
    }
    if (r2 < 1.0) {
        vec3 s = vec3(d, sqrt(1.0 - r2));
        s.yz = rot(-0.35) * s.yz;
        s.xz = rot(t * 0.22) * s.xz;
        vec3 u = s * 1.55 + 4.3;
        float land = fbm(u.xy + u.z * 0.83) * 0.55 + fbm(u.yz * 1.1 + u.x * 0.71 + 9.0) * 0.45;
        float on = smoothstep(0.505, 0.525, land);
        float heat = 0.34 + 0.85 * fbm(s.xy * 3.1 + s.z * 2.0 + 11.0);
        float shore = 1.0 - smoothstep(0.525, 0.57, land);
        vec3 L = violetOne ? violet(mix(heat * 0.72, 0.34, shore)) : lime(mix(heat, 0.40, shore));
        o = mix(mix(o, vec3(0.085), smoothstep(1.0, 0.97, r2)), L, on * smoothstep(1.0, 0.95, r2));
    }
    return o;
}

// Light streaming past, out of the middle. k mixes from violet to lime.
vec3 warp(vec2 q, float asp, float t, float k) {
    float v = 0.0;
    for (int i = 0; i < 26; i++) {
        float f = float(i);
        float a = f * 2.39996 + hash(vec2(f, 1.0)) * 0.5;
        float z = fract(hash(vec2(f, 7.0)) + t * (0.10 + 0.07 * hash(vec2(f, 3.0))));
        float r0 = 0.05 + z * z * 1.35;
        vec2 dir = vec2(cos(a), sin(a));
        float along = dot(q, dir), across = abs(dot(q, vec2(-dir.y, dir.x)));
        float len = 0.03 + r0 * 0.75;
        float p = clamp((along - r0) / len, 0.0, 1.0);
        float w = 0.004 + r0 * 0.030 * (0.45 + 0.55 * p);
        float d = length(vec2(across, max(max(r0 - along, along - r0 - len), 0.0)));
        v = max(v, exp(-d * d / (w * w)) * (0.12 + 0.62 * p) * smoothstep(0.0, 0.08, z));
    }
    float edge = max(smoothstep(0.24, 0.62, abs(q.x)), smoothstep(asp * 0.32, asp * 0.62, abs(q.y)));
    edge *= 0.65 + 0.5 * noise(q * 3.0 + t * 0.2);
    vec3 A = mix(mix(INK, vec3(0.30, 0.22, 0.72), edge), violet(v), smoothstep(0.02, 0.25, v));
    vec3 B = mix(mix(INK, vec3(0.24, 0.42, 0.12), edge), lime(v), smoothstep(0.02, 0.25, v));
    return mix(A, B, k);
}

// The listening place: a room at an hour of the day to look around in. k = hour + turn / 100.
vec3 place(vec2 uv, float asp, float t, float k) {
    float hour = floor(k), turn = (fract(k) - 0.5) * 10.0;
    float x = uv.x + turn;
    float night = max(smoothstep(18.0, 21.0, hour), smoothstep(7.0, 5.0, hour));
    float noon = 1.0 - clamp(abs(hour - 13.0) / 6.0, 0.0, 1.0);
    vec3 wall = mix(mix(vec3(0.93, 0.68, 0.56), vec3(0.95, 0.84, 0.68), noon), vec3(0.24, 0.20, 0.44), night);
    vec3 dark = mix(vec3(0.20, 0.08, 0.07), vec3(0.06, 0.05, 0.13), night);
    float y = uv.y;
    // Light pools along the wall.
    float pool = exp(-pow((fract(x * 0.42) - 0.5) * 2.6, 2.0));
    vec3 o = mix(dark, wall, smoothstep(0.20, 0.44, y) * (0.40 + 0.60 * pool) * (1.0 - 0.55 * smoothstep(0.56, 0.74, y)));
    o *= 0.96 + 0.04 * cos(x * 120.0) * (1.0 - night * 0.5);
    // Round windows, with the hour's sky in them.
    vec2 w = vec2((fract(x * 0.42 + 0.5) - 0.5) / 0.42, (y - 0.50) * asp);
    float wr = length(w * vec2(1.0, 0.92));
    vec3 sky = mix(mix(vec3(0.98, 0.55, 0.36), vec3(0.10, 0.62, 0.68), noon), vec3(0.05, 0.07, 0.20), night);
    sky = mix(sky, sky * 1.35 + 0.05, smoothstep(0.3, -0.3, w.y));
    sky += night * step(0.994, hash(floor(w * 90.0))) * 0.8;
    float moon = smoothstep(0.075, 0.066, length(w - vec2(0.09, -0.10)));
    sky = mix(sky, mix(vec3(1.0, 0.90, 0.70), vec3(0.93, 0.93, 1.0), night), moon);
    o = mix(o, dark * 1.6 + 0.08, smoothstep(0.345, 0.335, wr));
    o = mix(o, sky, smoothstep(0.295, 0.285, wr));
    // Plants swaying in front.
    vec3 leaf = mix(vec3(0.18, 0.24, 0.09), vec3(0.05, 0.08, 0.12), night);
    for (int i = 0; i < 9; i++) {
        float f = float(i);
        float gx = fract(x * 0.42 + 0.02) / 0.42 - 0.12 - f * 0.075;
        float h = 0.30 + 0.26 * hash(vec2(f, 5.0));
        float up = (0.86 - y) * asp;
        float lean = (hash(vec2(f, 9.0)) - 0.5) * 0.55;
        float d = abs(gx - lean * up * up * 2.2 - 0.010 * sin(t * 0.9 + f) * up);
        float wd = 0.030 * smoothstep(0.0, 0.08, up) * smoothstep(h, h * 0.35, up);
        o = mix(o, leaf * (0.75 + 0.5 * hash(vec2(f, 2.0))), smoothstep(wd, wd * 0.72, d) * step(0.0005, wd));
    }
    float hide = max(smoothstep(0.34, 0.16, y), smoothstep(0.70, 0.84, y));
    return mix(o, dark, hide * 0.94);
}

vec3 heat(float v, int id) {
    if (id == 0 || id == 3 || id == 9) return violet(v);
    if (id == 1 || (id >= 4 && id <= 7)) return ember(v);
    return lime(v);
}

vec3 scene(int id, vec2 uv, float asp, float t, float k, float reveal) {
    vec2 q = vec2(uv.x - 0.5, (uv.y - 0.5) * asp);
    float v = 0.0;
    if (id == 11) return mix(INK, folds(uv, asp, t, k), reveal);
    if (id == 12) return mix(INK, planet(q, asp, t, k, false), reveal);
    if (id == 13) return mix(INK, warp(q, asp, t, k), reveal);
    if (id == 15) return place(uv, asp, t, k) * (0.35 + 0.65 * reveal);
    if (id == 16) return INK;
    if (id == 0 || id == 14) v = rings(q, asp, t, k);
    else if (id == 9) {
        // The planet, dimmed by k once words sit over it.
        vec3 p = mix(planet(q, asp, t, 0.0, true), INK, k * 0.85);
        float d = rings(q, asp, t, 0.0);
        return mix(INK, mix(p, violet(d), smoothstep(0.02, 0.2, d)), reveal);
    }
    else if (id == 1) {
        vec2 n = q + 0.10 * vec2(noise(q * 3.0 + t * 0.15), noise(q * 3.0 + 5.0 - t * 0.12)) - 0.05;
        v = blob(n, vec2(0.02, -0.82 + 0.02 * sin(t * 0.7)), vec2(0.20, 0.10), 0.0) + blob(n, vec2(-0.56, -0.42), vec2(0.16, 0.46), 0.25)
          + blob(n, vec2(0.56, 0.04), vec2(0.13, 0.32), 0.45) + 0.11 * smoothstep(0.30, 0.95, length(n - vec2(0.1, -0.1)));
    }
    else if (id == 2) v = streaks(q, asp, t, k);
    else if (id == 3) v = drops(uv, asp, t);
    else if (id == 4) v = hoops(q, asp, t);
    else if (id == 5) v = ripples(q, asp, t);
    else if (id == 6) v = feathers(q, asp, t, k);
    else if (id == 7) v = 0.17 * smoothstep(0.30, 0.55, max(abs(q.x), abs(q.y) / asp)) * (0.5 + noise(q * vec2(3.0, 9.0) + t * 0.1));
    else if (id == 8) v = arcs(q, asp, t);
    else if (id == 17) v = whirl(q, t);
    else if (id == 10) v = window(q, asp, t);
    // Blooming in runs up the palette rather than fading, so colours arrive one after another.
    v *= smoothstep(0.0, 1.0, reveal * 1.15);
    return heat(v, id);
}

float grain(vec2 px, float t) { return (hash(floor(px * 0.5) + floor(t * 12.0) * 3.1) - 0.5) * 0.045; }
