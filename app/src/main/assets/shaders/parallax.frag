// Depth parallax fragment shader. GLSL ES 1.00: works as-is in WebGL and OpenGL ES 2.0/3.0.
//
// The web preview (three.js) and the Android live wallpaper both run this file.
// Keep the two in sync so the wallpaper looks the same in both.
//
// Inputs:
//   uImage      the wallpaper (image.webp)
//   uDepth      its depth map (depth.png): white = near, black = far
//   uBlur       a tiny copy of the image for the smart-fit fill: halve image.webp (with filtering)
//               until it's at most 32 px wide. GL_LINEAR + GL_CLAMP_TO_EDGE, no mipmaps.
//   uOffset     smoothed tilt, each axis in -1..1 (0,0 = phone/mouse at rest).
//               +x = viewer moves right, +y = viewer moves up. config "vertical" is already applied.
//   uMovement   config.json "movement": how far the nearest/farthest pixels shift, in UV units
//   uZoom       config.json "zoom"
//   uUnlock     unlock-zoom animation factor, >= 1: 1 + unlockZoom * (1 - t)^3, t = 0..1 over 0.9 s
//   uCover      aspect fix so the image covers the screen without stretching (see below)
//   uFocus      config.json (focusX, 1.0 - focusY): the image point the crop is centred on,
//               in texture UV ((0,0) = bottom-left). (0.5, 0.5) = centre.
//   uFit        config.json "fit": 1.0 = "smart" (never cut the subject), 0.0 = "cover"
//   uSubject    config.json "subject" [x0, y0, x1, y1] (0..1, top-left origin) in texture UV:
//               vec4(x0, 1.0 - y1, x1, 1.0 - y0). The part of the image that must stay on screen.
//   uTime       seconds, wrapped (e.g. time % 1000.0) to keep float precision
//   uSheen      config.json "sheen":     light sweep on near objects that follows the tilt, 0 = off
//   uGlow       config.json "glow":      neon lights pulse, 0 = off
//   uFog        config.json "fog":       drifting haze in the far distance, 0 = off
//   uRain       config.json "rain":      rain streaks, hidden behind near objects, 0 = off
//   uSurf       config.json "surf":      bands of light rolling in over glowing water, far to near, 0 = off
//   uSparkle    config.json "sparkle":   twinkling glints drifting on glowing water, 0 = off
//   uLeaves     config.json "leaves":    autumn leaves tumbling down at three depths, hidden behind near objects, 0 = off
//   uFireflies  config.json "fireflies": glowing dots that wander and blink, brighter in shadow, 0 = off
//   uStars      config.json "stars":     stars in the dark far sky twinkle, plus a shooting star every 8 s, 0 = off
//               (leaves, fireflies and stars run only when above 0: the uniform branches skip the work)
//   uStress     preview only, 0.0 on Android: 1.0 tints stretched pixels red (see stretchMask in lib/stretch.ts)
//
// uCover, computed on the CPU once per resize:
//   screenAspect = width / height, imageAspect = imageWidth / imageHeight
//   screen wider than image:  uCover = vec2(1.0, imageAspect / screenAspect)
//   otherwise:                uCover = vec2(screenAspect / imageAspect, 1.0)
//
// Framing: on a screen with a different aspect than the image (most phones are ~20:9, the
// images 9:16), "cover" crops the sides. uFocus slides the visible window towards the subject,
// but never so far that the parallax shift (uMovement / 2) could pull pixels from past the
// image edge.
// "Smart" fit (uFit = 1) also guarantees that uSubject stays on screen, even at full tilt:
// when it doesn't fit, the view zooms out just enough, and the screen area past the image
// edges is filled with a blurred, darkened mirror of the image. When the subject fits,
// it looks exactly like cover.
// cropWindow() in lib/crop.ts is the same maths on the CPU, for UI and tests.

// highp where available: with mediump, UVs on a ~1700px texture can snap to 1-2px steps on some phones.
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

uniform sampler2D uImage;
uniform sampler2D uDepth;
uniform sampler2D uBlur;
uniform vec2 uOffset;
uniform float uMovement;
uniform float uZoom;
uniform float uUnlock;
uniform vec2 uCover;
uniform vec2 uFocus;
uniform float uFit;
uniform vec4 uSubject;
uniform float uTime;
uniform float uSheen;
uniform float uGlow;
uniform float uFog;
uniform float uRain;
uniform float uSurf;
uniform float uSparkle;
uniform float uLeaves;
uniform float uFireflies;
uniform float uStars;
uniform float uStress;

varying vec2 vUv; // 0..1 across the screen, (0,0) = bottom-left

// Depth that stays still. 0.5 = mid-depth: near pixels move one way, far pixels the other,
// so the largest shift at either end is only half of uMovement.
const float FOCUS = 0.5;

// Smart fit: the sharp image fades into the blurred fill over this distance (UV) at its edges.
const float EDGE_FEATHER = 0.03;

// Depth layers checked per pixel. More = cleaner edges, fewer = faster. 8 is fine on low-end phones.
const int STEPS = 12;

float hash(vec2 p) {
  return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453);
}

// Smooth 2D value noise, used for the fog.
float noise(vec2 p) {
  vec2 i = floor(p);
  vec2 f = fract(p);
  f = f * f * (3.0 - 2.0 * f);
  return mix(mix(hash(i), hash(i + vec2(1.0, 0.0)), f.x),
             mix(hash(i + vec2(0.0, 1.0)), hash(i + vec2(1.0, 1.0)), f.x), f.y);
}

// One layer of rain: thin slanted streaks falling down.
float streaks(vec2 p, float columns, float speed, float seed) {
  p.x += p.y * 0.15; // wind slant
  float column = floor(p.x * columns);
  float r = hash(vec2(column, seed));
  float x = fract(p.x * columns);
  float y = fract(p.y * 1.2 + uTime * speed * (0.8 + 0.4 * r) + r * 7.0);
  float line = 1.0 - smoothstep(0.0, 0.12, abs(x - 0.5)); // thin vertical line
  float drop = smoothstep(0.0, 0.08, y) * (1.0 - smoothstep(0.08, 0.3, y)); // short streak
  return step(r, 0.45) * line * drop;
}

// Image UV is about 1.8x taller than wide on screen (the images are 9:16 to 1:2). The particle
// effects scale v by this so leaves and fireflies come out the right shape, not squashed.
const float TALL = 1.8;

vec2 rotate(vec2 p, float a) {
  float c = cos(a);
  float s = sin(a);
  return vec2(c * p.x - s * p.y, s * p.x + c * p.y);
}

// One layer of falling leaves: at most one leaf per grid cell, swaying, spinning and tumbling
// (it turns edge-on and back) as the grid scrolls down. Returns the leaf colour and its alpha.
// A leaf never reaches past its cell, so no neighbour cells need checking.
vec4 leafLayer(vec2 p, float cells, float speed, float density, float seed) {
  vec2 q = vec2(p.x, p.y * TALL) * cells;
  q.y += uTime * speed; // v runs bottom-up: the pattern moves down
  vec2 cell = floor(q);
  float r = hash(cell + seed);
  if (r > density) return vec4(0.0);
  float r2 = hash(cell + seed + 17.0);
  vec2 f = fract(q) - 0.5;
  f.x -= 0.22 * sin(uTime * (0.9 + r2) + r * 30.0) + (r2 - 0.5) * 0.2; // sway, and jitter so the grid doesn't show
  f.y -= (r / density - 0.5) * 0.16;
  f = rotate(f, uTime * (0.6 + r2) * sign(r2 - 0.5) + r * 20.0);
  float flip = abs(cos(uTime * (1.2 + 2.0 * r2) + r * 9.0));
  const float LEN = 0.16;
  float t = clamp(f.y / LEN, -1.0, 1.0);
  float edge = 0.075 * (0.25 + 0.75 * flip) * (1.0 - t * t); // half-width: pointed at both ends
  float alpha = (1.0 - smoothstep(edge * 0.7, edge, abs(f.x))) * (1.0 - smoothstep(0.9, 1.0, abs(f.y) / LEN));
  vec3 c = mix(vec3(0.80, 0.18, 0.05), vec3(0.98, 0.55, 0.10), hash(cell + seed + 5.0)); // red to orange
  c = mix(c, vec3(0.95, 0.78, 0.25), step(0.8, hash(cell + seed + 9.0)));             // some yellow
  c *= 1.0 - 0.3 * (1.0 - smoothstep(0.0, 0.012, abs(f.x)));                           // darker midrib
  c *= 0.55 + 0.45 * flip; // the face catches the light, the edge doesn't
  return vec4(c, alpha);
}

// One layer of fireflies: a soft glowing dot wandering in some grid cells, blinking on and off,
// the whole swarm drifting slowly up. Returns brightness.
float fireflyLayer(vec2 p, float cells, float seed) {
  vec2 q = vec2(p.x, p.y * TALL) * cells;
  q.y -= uTime * 0.05;
  vec2 cell = floor(q);
  float r = hash(cell + seed);
  if (r > 0.35) return 0.0;
  float r2 = hash(cell + seed + 7.0);
  vec2 pos = 0.5 + 0.28 * vec2(sin(uTime * (0.35 + 0.3 * r2) + r * 40.0), sin(uTime * (0.28 + 0.25 * r) + r2 * 30.0));
  vec2 d = fract(q) - pos;
  float d2 = dot(d, d);
  float blink = smoothstep(0.2, 0.9, sin(uTime * (0.7 + 0.8 * r2) + r * 60.0));
  return (exp(-d2 * 900.0) + 0.35 * exp(-d2 * 80.0)) * blink;
}

// Mirror UVs at the image edges (valid for -1..2).
vec2 mirrorUv(vec2 p) {
  return 1.0 - abs(1.0 - abs(p));
}

// Smart fit: what fills the screen past the image edge. A blurred, darkened mirror of the
// image (from the tiny uBlur copy, softened with 4 taps), darker further out.
// `outside` = distance past the edge in UV (<= 0 inside).
vec3 edgeFill(vec2 uv, float outside) {
  vec2 m = mirrorUv(uv);
  const float R = 0.02;
  vec3 c = texture2D(uBlur, mirrorUv(m + vec2(R, R))).rgb
         + texture2D(uBlur, mirrorUv(m + vec2(-R, R))).rgb
         + texture2D(uBlur, mirrorUv(m + vec2(R, -R))).rgb
         + texture2D(uBlur, mirrorUv(m + vec2(-R, -R))).rgb;
  return c * 0.25 * (0.7 - 0.35 * smoothstep(0.0, 0.2, outside));
}

// ---- Parallax by ray-marching the depth map ----
// For a screen pixel at `base`, a surface at depth h would show the image at base + k*(h - FOCUS).
// Walk h from nearest (1) to farthest (0) and stop at the first layer where the depth map
// is at least that near: the frontmost surface wins, so near objects hide what's behind
// them instead of showing their edges twice. Returns h.
float marchDepth(vec2 base, vec2 k) {
  float prevH = 1.0;
  float prevGap = texture2D(uDepth, base + k * (1.0 - FOCUS)).r - 1.0; // <= 0
  for (int i = 1; i <= STEPS; i++) {
    float layer = 1.0 - float(i) / float(STEPS);
    float gap = texture2D(uDepth, base + k * (layer - FOCUS)).r - layer;
    if (gap >= 0.0) {
      // Crossed the surface between prevH and layer: interpolate for a smooth result.
      return mix(prevH, layer, prevGap / min(prevGap - gap, -0.0001));
    }
    prevH = layer;
    prevGap = gap;
  }
  return 0.0;
}

void main() {
  // ---- Framing ----
  // Size of the screen in image UV: cover the screen, zoomed in by uZoom.
  vec2 win = uCover / uZoom;
  float shift = 0.5 * uMovement; // largest parallax shift, either way
  // Smart fit: the subject plus the parallax shift on each side, but no further than the
  // image edges (a subject touching an edge already ends there).
  vec2 keepLo = max(uSubject.xy - shift, 0.0);
  vec2 keepHi = min(uSubject.zw + shift, 1.0);
  // Zoom out until that fits.
  vec2 need = keepHi - keepLo;
  win *= mix(1.0, max(1.0, max(need.x / win.x, need.y / win.y)), uFit);
  win /= uUnlock;
  vec2 halfSize = 0.5 * win;
  // Centre on the focus point, but keep `shift` of image past the screen edges when there's room.
  vec2 limit = min(halfSize + shift, vec2(0.5));
  vec2 center = clamp(uFocus, limit, 1.0 - limit);
  // Smart fit: then move just enough to keep the whole subject on screen (centre it if it
  // can't fit, which only happens during the unlock zoom).
  vec2 lo = keepHi - halfSize;
  vec2 hi = keepLo + halfSize;
  vec2 keep = mix(clamp(center, min(lo, hi), max(lo, hi)), 0.5 * (keepLo + keepHi), step(hi, lo));
  center = mix(center, keep, uFit);
  vec2 base = (vUv - 0.5) * win + center;
  vec2 k = uOffset * uMovement; // shift per unit of (depth - FOCUS)

  float h = marchDepth(base, k);
  vec2 uv = base + k * (h - FOCUS);

  float depth = texture2D(uDepth, uv).r;
  vec3 color = texture2D(uImage, uv).rgb;

  // Past the image edge (smart fit, or a zoom too low for the movement): blurred fill,
  // treated as far away so the near-object effects skip it.
  float outside = max(max(-uv.x, uv.x - 1.0), max(-uv.y, uv.y - 1.0));
  float feather = EDGE_FEATHER * uFit;
  if (outside > -feather) {
    // (smoothstep needs edge0 < edge1, so no feather in cover mode)
    float t = feather > 0.0 ? smoothstep(-feather, feather, outside) : 1.0;
    color = mix(color, edgeFill(uv, outside), t);
    depth = mix(depth, 0.0, t);
  }
  float luma = dot(color, vec3(0.299, 0.587, 0.114));

  // ---- Glowing water: blue/cyan pixels that aren't sky (sky has depth ~0) ----
  float water = smoothstep(0.1, 0.35, color.b - color.r)
              * smoothstep(0.2, 0.5, max(color.g, color.b))
              * smoothstep(0.03, 0.12, depth);

  // Surf: bright bands travelling along the depth map from far to near, like waves rolling in.
  float surfPhase = depth * 6.0 - uTime * 0.25;
  float surfBand = pow(0.5 + 0.5 * sin(surfPhase * 6.2832), 6.0);
  color += (color * 1.2 + vec3(0.05, 0.25, 0.35)) * surfBand * water * uSurf; // brighten + a cyan glow

  // Sparkle: a few cells of a fine grid twinkle, drifting slowly towards the viewer.
  vec2 glint = vec2(uv.x, uv.y * 16.0 / 9.0) * 80.0 + vec2(0.0, uTime * 1.5);
  float glintSeed = hash(floor(glint) + 31.0);
  float twinkle = pow(max(0.0, sin(uTime * (2.0 + 3.0 * glintSeed) + glintSeed * 40.0)), 20.0);
  float glintDot = 1.0 - smoothstep(0.0, 0.35, length(fract(glint) - 0.5));
  color += vec3(0.7, 0.95, 1.0) * step(0.85, glintSeed) * twinkle * glintDot * water * uSparkle * 1.8;

  // ---- Neon glow: bright, saturated pixels (neon signs, lights) slowly pulse ----
  float peak = max(max(color.r, color.g), color.b);
  float saturation = peak - min(min(color.r, color.g), color.b);
  float neon = smoothstep(0.55, 0.9, peak) * smoothstep(0.25, 0.6, saturation);
  float pulse = 0.5 + 0.5 * sin(uTime * 2.0 + depth * 8.0); // phase by depth: lights don't pulse in sync
  color += color * neon * pulse * uGlow * 0.6;

  // ---- Fog: haze drifting sideways, only in the far distance ----
  float far = 1.0 - smoothstep(0.15, 0.55, depth);
  vec2 fogUv = vec2(uv.x * 3.0 + uTime * 0.04, uv.y * 5.0);
  float haze = noise(fogUv) * 0.6 + noise(fogUv * 2.3 - uTime * 0.03) * 0.4;
  vec3 fogColor = color * 0.6 + 0.3; // a lighter tint of the scene's own colours
  color = mix(color, fogColor, far * haze * uFog * 0.8);

  // ---- Rain: two layers at mid depths, hidden where the scene is nearer than the layer ----
  vec2 rainFar = base + k * (0.35 - FOCUS);
  vec2 rainNear = base + k * (0.6 - FOCUS);
  float rain = streaks(rainFar, 70.0, 1.6, 1.0) * 0.6 * (1.0 - smoothstep(0.3, 0.4, depth))
             + streaks(rainNear, 40.0, 2.2, 2.0) * (1.0 - smoothstep(0.55, 0.65, depth));
  color += vec3(0.75, 0.85, 1.0) * rain * uRain * 0.45;

  // ---- Leaves: three layers at different depths, each hidden where the scene is nearer ----
  // (the front layer passes in front of everything, so it's sparse)
  if (uLeaves > 0.0) {
    float light = 0.65 + 0.5 * luma; // follow the scene's brightness
    vec4 leaf = leafLayer(base + k * (0.3 - FOCUS), 11.0, 1.0, 0.4, 3.0);
    color = mix(color, leaf.rgb * light, leaf.a * (1.0 - smoothstep(0.25, 0.35, depth)) * uLeaves * 0.8);
    leaf = leafLayer(base + k * (0.6 - FOCUS), 7.0, 0.9, 0.35, 5.0);
    color = mix(color, leaf.rgb * light, leaf.a * (1.0 - smoothstep(0.55, 0.65, depth)) * uLeaves);
    leaf = leafLayer(base + k * (0.95 - FOCUS), 4.0, 0.75, 0.15, 7.0);
    color = mix(color, leaf.rgb * light, leaf.a * uLeaves);
  }

  // ---- Fireflies: two layers, hidden behind nearer objects and kept off the open sky
  // (they'd look like stars there), brighter where the scene is dark ----
  if (uFireflies > 0.0) {
    float ff = fireflyLayer(base + k * (0.4 - FOCUS), 7.0, 11.0) * 0.7 * (1.0 - smoothstep(0.35, 0.45, depth))
             + fireflyLayer(base + k * (0.75 - FOCUS), 4.0, 23.0) * (1.0 - smoothstep(0.7, 0.8, depth));
    ff *= smoothstep(0.02, 0.08, depth);
    color += vec3(1.0, 0.85, 0.35) * ff * (1.8 - luma) * uFireflies;
  }

  // ---- Stars: in the dark far sky only (depth ~0), so never on the land or near objects ----
  if (uStars > 0.0) {
    float sky = 1.0 - smoothstep(0.06, 0.15, depth);
    // Twinkle: pixels much brighter than the area around them (uBlur is that average) are stars.
    float around = dot(texture2D(uBlur, clamp(uv, 0.0, 1.0)).rgb, vec3(0.299, 0.587, 0.114));
    float star = smoothstep(0.1, 0.35, luma - around) * sky;
    float starSeed = hash(floor(uv * 150.0));
    color *= 1.0 + star * sin(uTime * (1.5 + 3.0 * starSeed) + starSeed * 50.0) * 0.6 * uStars;

    // Shooting star: every PERIOD seconds, a streak crosses the upper sky in DURATION seconds,
    // at a random place and direction, on the farthest layer.
    const float PERIOD = 8.0;
    const float DURATION = 0.8;
    float slot = floor(uTime / PERIOD);
    float tIn = uTime - slot * PERIOD;
    if (tIn < DURATION) {
      float prog = tIn / DURATION;
      vec2 p = base + k * (0.0 - FOCUS);
      p.y *= TALL;
      vec2 dir = normalize(vec2(sign(hash(vec2(slot, 1.3)) - 0.5), -0.55));
      vec2 start = vec2(0.25 + 0.5 * hash(vec2(slot, 3.1)), (0.62 + 0.3 * hash(vec2(slot, 7.7))) * TALL) - dir * 0.15;
      vec2 rel = p - (start + dir * 0.55 * prog); // from the head
      float behind = -dot(rel, dir);
      float across = dot(rel, vec2(-dir.y, dir.x));
      float trail = 0.18 * min(prog * 3.0, 1.0);
      float streak = step(-0.003, behind) * (1.0 - smoothstep(0.0, trail, behind)) * exp(-across * across / 0.0000045);
      float head = exp(-dot(rel, rel) / 0.00002);
      color += vec3(0.85, 0.9, 1.0) * (streak + head) * sin(3.14159 * prog) * sky * uStars * 1.2;
    }
  }

  // ---- Sheen: a diagonal band of light across near objects that slides with the tilt ----
  float near = smoothstep(0.45, 0.85, depth);
  float diagonal = dot(vUv - 0.5, vec2(0.86, 0.5));
  float band = exp(-pow((diagonal - uOffset.x * 0.6 - uOffset.y * 0.3) * 6.0, 2.0));
  color += vec3(0.8, 0.9, 1.0) * band * near * (0.3 + luma) * uSheen * 0.35;

  // ---- Stress test (preview only): red where the march stretches pixels ----
  // A step on screen that moves less than STRETCH_RATIO of a normal step through the image.
  if (uStress > 0.5) {
    const float D = 0.006;
    const float STRETCH_RATIO = 0.35;
    vec2 bx = base + vec2(D, 0.0);
    vec2 by = base - vec2(0.0, D); // the CPU check steps down the image; v runs bottom-up here
    float sx = (bx.x + k.x * (marchDepth(bx, k) - FOCUS) - uv.x) / D;
    float sy = (uv.y - (by.y + k.y * (marchDepth(by, k) - FOCUS))) / D;
    if (sx < STRETCH_RATIO || sy < STRETCH_RATIO) color = mix(color, vec3(1.0, 0.1, 0.1), 0.65);
  }

  gl_FragColor = vec4(color, 1.0);
}
