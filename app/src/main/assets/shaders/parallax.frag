// Depth parallax fragment shader. GLSL ES 1.00: works as-is in WebGL and OpenGL ES 2.0/3.0.
//
// The web preview (three.js) and the Android live wallpaper both run this file.
// Keep the two in sync so the wallpaper looks the same in both.
//
// Inputs:
//   uImage      the wallpaper (image.webp). With mipmaps where the GPU allows it (ES 3.0:
//               GL_LINEAR_MIPMAP_LINEAR + glGenerateMipmap, like the web): uDof uses them for a
//               smoother blur. Without mipmaps the blur still works, a little grainier.
//   uDepth      its depth map (depth.png): white = near, black = far
//   uBlur       a tiny copy of the image for the smart-fit fill: halve image.webp (with filtering)
//               until it's at most 32 px wide. GL_LINEAR + GL_CLAMP_TO_EDGE, no mipmaps.
//   uBg         the background layer (bg.webp, made by `npm run bg`; optional): the image with the
//               edges of near objects painted over by what's behind them. A tilt's gaps show it
//               instead of stretched pixels. GL_LINEAR + GL_CLAMP_TO_EDGE, mipmaps like uImage
//               where the GPU allows it. A pack without bg.webp: bind any texture (the image)
//               and set uHasBg to 0.0.
//   uHasBg      1.0 when the pack has bg.webp, else 0.0 (gaps then stretch the background, as before)
//   uOffset     smoothed tilt, each axis in -1..1 (0,0 = phone/mouse at rest).
//               +x = viewer moves right, +y = viewer moves up. config "vertical" is already applied.
//   uMovement   config.json "movement": how far the nearest/farthest pixels shift, in UV units
//   uFocusDepth config.json "focusDepth" (default 0.5): the depth that stays still, 0 = far, 1 = near.
//               Must be set: left at 0, the far sky would stay still and near objects move twice as far.
//   uDof        config.json "dof": depth of field, blur away from uFocusDepth, 0 = off
//   uZoom       config.json "zoom"
//   uUnlock     unlock-zoom animation factor, >= 1: 1 + unlockZoom * (1 - t)^3, t = 0..1 over 0.9 s.
//               Also gives the zoom depth: near things start a little larger than far ones (UNLOCK_DEPTH).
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
//   Newer effects, each 0 = off and skipped entirely (uniform branch) at 0:
//   uLight      config.json "light":     surfaces catch a light that swings with the tilt (shading from the
//               depth map), and a highlight slides over shiny ones. Changes with the tilt only, not with time.
//   uRipple     config.json "ripple":    water ripples, and bright reflections on it glitter
//   uDust       config.json "dust":      soft out-of-focus specks floating just in front of the scene
//   uDrift      config.json "drift":     the far sky (clouds, nebulae) slowly billows
//   uSpin       config.json "spin":      a disk (a black hole's) turns, the inner part faster
//   uSpinArea   config.json "spinArea" [x0, y0, x1, y1]: the disk as drawn before spinAngle turns it
//               (0..1, top-left origin), as centre and radii in texture UV:
//               vec4((x0 + x1) / 2.0, 1.0 - (y0 + y1) / 2.0, (x1 - x0) / 2.0, (y1 - y0) / 2.0)
//   uSpinAngle  config.json "spinAngle" (degrees, + = clockwise on screen) as radians in texture UV
//               (v up, so counter-clockwise is +): -spinAngle * PI / 180.0
//   uFall       config.json "fall":      water inside uFallArea falls (a waterfall)
//   uFallArea   config.json "fallArea" [x0, y0, x1, y1] in texture UV: vec4(x0, 1.0 - y1, x1, 1.0 - y0)
//   uFlicker    config.json "flicker":   neon signs now and then glitch, warm lamps flicker like flames
//   uTraffic    config.json "traffic":   lights of flying cars crossing the far city, behind buildings
//   uFlare      config.json "flare":     lens flare from the light at uFlareAt, swinging against the tilt.
//               Changes with the tilt only, not with time.
//   uFlareAt    config.json "flareAt" [x, y] (the sun or moon in the picture) in texture UV: vec2(x, 1.0 - y)
//   uGlass      config.json "glass":     raindrops run down a pane over uGlassArea and bend the view behind
//   uGlassArea  config.json "glassArea" [x0, y0, x1, y1] in texture UV: vec4(x0, 1.0 - y1, x1, 1.0 - y0)
//   uWind       config.json "wind":      hair, cloth, grass and leaves inside uWindArea sway in the wind
//   uWindArea   config.json "windArea" [x0, y0, x1, y1] in texture UV: vec4(x0, 1.0 - y1, x1, 1.0 - y0)
//   uPetals     config.json "petals":    cherry blossom petals drift down at three depths, hidden behind near objects
//   uSnow       config.json "snow":      snow at five depths, hidden behind near objects, 0 = off
//   uSnowFront  config.json "snowFront": depth of the nearest flakes (1 = in front of everything)
//   uFrost      config.json "frost":     frost on the glass over uFrostArea, wiped off by uWipe
//   uFrostArea  config.json "frostArea" [x0, y0, x1, y1] in texture UV: vec4(x0, 1.0 - y1, x1, 1.0 - y0)
//   uWipe       the wiped part of the frost: 64 x 128, one channel (red; GL_LUMINANCE is fine), 1 = clear,
//               first row = bottom of the image. GL_LINEAR + GL_CLAMP_TO_EDGE. From lib/interact.ts.
//   uFireworks  config.json "fireworks", or "midnight" just after midnight (fireworksNow in lib/interact.ts)
//   uBursts     fireworks set off by touches (lib/interact.ts): vec4(x, y in texture UV, age, size).
//               size 0 = unused. age < 0 = still held, -age = how charged. Drawn even at uFireworks 0.
//   uClock      config.json "clock":     clock hands on the face in uClockArea, 0 = off
//   uClockArea  config.json "clockArea" [x0, y0, x1, y1], as centre and radii like uSpinArea
//   uClockHands hour, minute and second hand in turns, clockwise from 12 (clockHands in lib/interact.ts)
//   uStress    preview only, 0.0 on Android: 1.0 tints stretched pixels red (see stretchMask in lib/stretch.ts)
//
// uCover, computed on the CPU once per resize:
//   screenAspect = width / height, imageAspect = imageWidth / imageHeight
//   screen wider than image:  uCover = vec2(1.0, imageAspect / screenAspect)
//   otherwise:                uCover = vec2(screenAspect / imageAspect, 1.0)
//
// Framing: on a screen with a different aspect than the image (most phones are ~20:9, the
// images 9:16), "cover" crops the sides. uFocus slides the visible window towards the subject,
// but never so far that the parallax shift (uMovement * max(uFocusDepth, 1 - uFocusDepth), which
// is uMovement / 2 at the default focus depth) could pull pixels from past the image edge.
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
uniform sampler2D uBg;
uniform float uHasBg;
uniform vec2 uOffset;
uniform float uMovement;
uniform float uFocusDepth;
uniform float uDof;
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
uniform float uLight;
uniform float uRipple;
uniform float uDust;
uniform float uDrift;
uniform float uSpin;
uniform vec4 uSpinArea;
uniform float uSpinAngle;
uniform float uFall;
uniform vec4 uFallArea;
uniform float uFlicker;
uniform float uTraffic;
uniform float uFlare;
uniform vec2 uFlareAt;
uniform float uGlass;
uniform vec4 uGlassArea;
uniform float uWind;
uniform vec4 uWindArea;
uniform float uPetals;
uniform float uSnow;
uniform float uSnowFront;
uniform float uFrost;
uniform vec4 uFrostArea;
uniform sampler2D uWipe;
uniform float uFireworks;
uniform vec4 uBursts[4];
uniform float uClock;
uniform vec4 uClockArea;
uniform vec3 uClockHands;
uniform float uStress;

varying vec2 vUv; // 0..1 across the screen, (0,0) = bottom-left

// uFocusDepth is the depth that stays still: nearer pixels move one way, farther ones the other.
// At 0.5 (mid-depth) the largest shift at either end is half of uMovement. At the subject's
// depth, the subject stays put and the world turns around it.

// Smart fit: the sharp image fades into the blurred fill over this distance (UV) at its edges.
const float EDGE_FEATHER = 0.03;

// Unlock zoom in depth: at the start (uUnlock = 1 + unlockZoom) the near side is magnified by
// about UNLOCK_DEPTH * unlockZoom * (1 - uFocusDepth) more than the focus depth, the far side
// shrinks by UNLOCK_DEPTH * unlockZoom * uFocusDepth, and both settle with the zoom. While
// UNLOCK_DEPTH * uFocusDepth <= 1, the far side never reaches past where the screen edges are
// at rest (the zoom-in it rides on gives it that room), so no new edge pixels show.
const float UNLOCK_DEPTH = 1.0;

// Depth layers checked per pixel. More = fewer thin objects skipped at full tilt, fewer = faster.
// 8 is fine on low-end phones.
const int STEPS = 12;
// Halvings of the layer where the march found the surface (binary search). Without them, an
// edge between two layers (a near object against the sky) is guessed by a straight line
// between the two samples, and the guess lands in a different place for every layer, which
// draws the edge two or three times in steps at full tilt. 5 halvings: within ~0.3 px.
const int REFINE = 5;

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

// One layer of cherry blossom petals: like leafLayer, but small, round and pink to white,
// drifting sideways with the wind as they fall. Returns the petal colour and its alpha.
// A petal never reaches past its cell.
vec4 petalLayer(vec2 p, float cells, float speed, float density, float seed) {
  vec2 q = vec2(p.x, p.y * TALL) * cells;
  q += vec2(0.35, 1.0) * uTime * speed; // v runs bottom-up: falls, and drifts left
  vec2 cell = floor(q);
  float r = hash(cell + seed);
  if (r > density) return vec4(0.0);
  float r2 = hash(cell + seed + 17.0);
  vec2 f = fract(q) - 0.5;
  f.x -= 0.22 * sin(uTime * (1.1 + r2) + r * 30.0) + (r2 - 0.5) * 0.2;
  f.y -= (r / density - 0.5) * 0.2;
  f = rotate(f, uTime * (0.8 + r2) * sign(r2 - 0.5) + r * 20.0);
  float flip = abs(cos(uTime * (1.5 + 2.0 * r2) + r * 9.0)); // turning edge-on and back
  // An oval with a small notch at its tip.
  vec2 e = f / vec2(0.075 * (0.25 + 0.75 * flip), 0.1);
  float alpha = (1.0 - smoothstep(0.75, 1.0, length(e))) * smoothstep(0.15, 0.35, length(e - vec2(0.0, 0.95)));
  vec3 c = mix(vec3(1.0, 0.68, 0.8), vec3(1.0, 0.93, 0.96), hash(cell + seed + 5.0));
  c *= 0.7 + 0.3 * flip; // the face catches the light, the edge doesn't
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

// One layer of dust: an out-of-focus speck (a soft disc with a slightly brighter rim, like a
// camera's bokeh) in some grid cells, wandering slowly and fading in and out, the whole layer
// drifting. Returns brightness. A speck never reaches past its cell.
float dustLayer(vec2 p, float cells, float seed) {
  vec2 q = vec2(p.x, p.y * TALL) * cells + vec2(0.06, 0.04) * uTime;
  vec2 cell = floor(q);
  float r = hash(cell + seed);
  if (r > 0.3) return 0.0;
  float r2 = hash(cell + seed + 7.0);
  vec2 pos = 0.5 + 0.22 * vec2(sin(uTime * (0.21 + 0.2 * r2) + r * 40.0), sin(uTime * (0.17 + 0.2 * r) + r2 * 30.0));
  float radius = 0.1 + 0.13 * r2;
  float d = length(fract(q) - pos) / radius;
  float disc = (1.0 - smoothstep(0.75, 1.0, d)) * (0.7 + 0.3 * smoothstep(0.5, 0.95, d));
  float fade = smoothstep(-0.3, 0.6, sin(uTime * (0.3 + 0.3 * r) + r2 * 50.0));
  return disc * fade * (0.6 + 0.4 * r2);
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

// ---- Depth of field (uDof) ----
// Within DOF_SHARP of uFocusDepth a pixel is sharp; past that the blur grows in a straight line,
// to full DOF_RAMP further on. Straight, like a camera's: the depth map is inverse depth, and a
// lens blurs in proportion to the inverse-depth difference from the focus.
const float DOF_SHARP = 0.06;
const float DOF_RAMP = 0.6;
// Blur radius at full blur, in UV across the image (about 7 px on a 1024 px wide image).
const float DOF_RADIUS = 0.007;
// Mip level bias at full blur, scaled by sqrt(amount): wide enough that the 9 reads blend into
// one soft disc instead of 9 copies of a bright point (ignored without mipmaps).
const float DOF_BIAS = 3.0;

// The image at `uv`, blurred by `amount` (0 = sharp, 1 = full): 9 reads on a golden-angle
// spiral that fills a disc (round on screen: TALL squashes it back in v).
// No early exit for sharp pixels: a mipmapped read inside a per-pixel branch can pick the wrong
// mip level on some GPUs. At amount 0 all 9 reads hit the same texel, which is cheap.
vec3 depthOfField(vec2 uv, float amount) {
  vec2 r = amount * DOF_RADIUS * vec2(1.0, 1.0 / TALL);
  float b = sqrt(amount) * DOF_BIAS;
  vec3 c = texture2D(uImage, uv, b).rgb
         + texture2D(uImage, uv + r * vec2(0.250, 0.000), b).rgb
         + texture2D(uImage, uv + r * vec2(-0.319, 0.292), b).rgb
         + texture2D(uImage, uv + r * vec2(0.049, -0.557), b).rgb
         + texture2D(uImage, uv + r * vec2(0.402, 0.525), b).rgb
         + texture2D(uImage, uv + r * vec2(-0.739, -0.131), b).rgb
         + texture2D(uImage, uv + r * vec2(0.700, -0.445), b).rgb
         + texture2D(uImage, uv + r * vec2(-0.234, 0.870), b).rgb
         + texture2D(uImage, uv + r * vec2(-0.446, -0.859), b).rgb;
  return c / 9.0;
}

// ---- Parallax by ray-marching the depth map ----
// For a screen pixel at `base`, a surface at depth h would show the image at base + k*(h - uFocusDepth).
// Walk h from nearest (1) to farthest (0) and stop at the first layer where the depth map
// is at least that near: the frontmost surface wins, so near objects hide what's behind
// them instead of showing their edges twice. Returns h.
float marchDepth(vec2 base, vec2 k) {
  float prevH = 1.0;
  float prevGap = texture2D(uDepth, base + k * (1.0 - uFocusDepth)).r - 1.0; // <= 0
  for (int i = 1; i <= STEPS; i++) {
    float layer = 1.0 - float(i) / float(STEPS);
    float gap = texture2D(uDepth, base + k * (layer - uFocusDepth)).r - layer;
    if (gap >= 0.0) {
      // Crossed the surface between prevH (in front of it) and layer (on or behind it).
      // Halve that span REFINE times, then interpolate within what's left.
      float front = prevH;
      float frontGap = prevGap;
      float back = layer;
      float backGap = gap;
      for (int j = 0; j < REFINE; j++) {
        float mid = 0.5 * (front + back);
        float midGap = texture2D(uDepth, base + k * (mid - uFocusDepth)).r - mid;
        if (midGap >= 0.0) {
          back = mid;
          backGap = midGap;
        } else {
          front = mid;
          frontGap = midGap;
        }
      }
      return mix(front, back, frontGap / min(frontGap - backGap, -0.0001));
    }
    prevH = layer;
    prevGap = gap;
  }
  return 0.0;
}

// ---- Gaps behind near objects ----
// Tilting slides a near object off background the photo doesn't have. The march then lands on
// the object's edge in depth.png, the soft ramp from near down to far, and stretches the pixels
// there across the gap, so bright details at the edge (spray, lights) smear into spikes. Where
// that happens, show the background just past the ramp instead, on the side the ray came from
// (+k): the gap fills with stretched background, which reads as more background.
// Width of that ramp: dilate 3 + blur 1 in `npm run depth` ≈ 6 px, as UV across the image.
const float GAP_RAMP = 0.007;
// With the background layer: the last bit of the ramp below the object's top (0..1 up the
// ramp) fades from bg.webp to the ramp's own pixels, so the object's outline stays crisp.
const float BG_TOP = 0.92;

// The image point the march lands on for screen point `base`, before the gap fill. The stress
// test measures the gaps with this: the fill changes what a gap shows, not how big it is.
vec2 marchUv(vec2 base, vec2 k) {
  return base + k * (marchDepth(base, k) - uFocusDepth);
}

// The image point that screen point `base` shows: the march, then the gap fill.
// Also, for the background layer (uBg): `gap` = how much this pixel is a gap (0..1) and
// `behind` = where bg.webp shows what the gap reveals.
vec2 parallaxUv(vec2 base, vec2 k, out float gap, out vec2 behind) {
  float h = marchDepth(base, k);
  vec2 uv = base + k * (h - uFocusDepth);
  vec2 dir = vec2(k.x, k.y * TALL); // k in pixel proportions
  float len = length(dir);
  vec2 ramp = dir / max(len, 1e-6) * vec2(GAP_RAMP, GAP_RAMP / TALL);
  float nearSide = texture2D(uDepth, uv - ramp).r;
  float farSide = texture2D(uDepth, uv + ramp).r;
  float drop = nearSide - farSide;
  // How fast the depth falls along the tilt, times the tilt: the march shows a pixel here
  // about 1 / (1 + steep) as wide as it is. A slope (steep < 1) only stretches a little and is
  // left alone; a wall stretches a lot and gets the background. At rest steep is 0.
  float steep = len * drop / (2.0 * GAP_RAMP);
  // Where on the wall the ray landed: 0 = its foot (background), 1 = its top (the object).
  // Fading out at both ends keeps the result continuous with the object and the background.
  float t = (h - farSide) / max(drop, 0.001);
  float onWall = smoothstep(0.75, 1.5, steep) * smoothstep(0.0, 0.15, t) * (1.0 - smoothstep(0.85, 1.0, t));
  // The background layer: what the gap really shows is the background at its own depth
  // (farSide), which in the image is hidden under the object. bg.webp has it painted there.
  // No fade at the foot: there bg.webp is the image itself, so it joins up on its own.
  gap = smoothstep(0.75, 1.5, steep) * (1.0 - smoothstep(BG_TOP, 1.0, t));
  behind = base + k * (farSide - uFocusDepth);
  return uv + ramp * onWall;
}

// Water: blue / cyan pixels that aren't sky (sky has depth ~0).
float waterMask(vec3 c, float depth) {
  return smoothstep(0.1, 0.35, c.b - c.r)
       * smoothstep(0.2, 0.5, max(c.g, c.b))
       * smoothstep(0.03, 0.12, depth);
}

// The image at `uv`, softened by the depth of field when uDof is on (uniform branch).
vec3 sampleImage(vec2 uv, float depth) {
  // Past the image edge (smart fit) read its mirror image, like the edge fill it fades into:
  // the texture's clamped edge pixels would show as streaks there.
  uv = mirrorUv(uv);
  if (uDof > 0.0) {
    return depthOfField(uv, uDof * clamp((abs(depth - uFocusDepth) - DOF_SHARP) / DOF_RAMP, 0.0, 1.0));
  }
  return texture2D(uImage, uv).rgb;
}

// ---- Moving parts of the picture ----
// These move what's in the image itself, not a layer on top: they change where the image is
// read. They run on the point the parallax march found, so they don't change its gaps or the
// stretch check, and they're small (a few px), so they don't pull in what's past the edges.

// Ripple: water pixels shift back and forth in a flowing pattern of wide, thin ripples (water
// seen at a low angle), finer further away. Returns the shift in UV.
vec2 rippleShift(vec2 uv, float depth) {
  float fine = mix(2.2, 1.0, smoothstep(0.1, 0.7, depth));
  vec2 p = vec2(uv.x * 14.0, uv.y * 70.0) * fine;
  float t = uTime;
  vec2 s = vec2(noise(p + vec2(t * 0.5, t * 0.8)), noise(p * 1.6 + vec2(-t * 0.7, t * 0.4) + 17.0)) - 0.5;
  return s * vec2(0.004, 0.0036) * (0.6 + 0.6 * depth);
}

// Drift: the far sky warps slowly, two sizes of swirl on top of each other, so clouds and
// nebulae billow. Returns the shift in UV (up to about 1% of the image).
vec2 driftShift(vec2 uv) {
  vec2 p = vec2(uv.x, uv.y * TALL) * 3.0;
  float t = uTime * 0.25;
  vec2 s = vec2(noise(p + vec2(t, 0.3 * t)), noise(p + vec2(4.7, 1.9) - vec2(0.4 * t, t))) - 0.5;
  s += 0.5 * (vec2(noise(p * 2.3 + vec2(-t, t) * 1.5 + 9.1), noise(p * 2.3 + vec2(t, 0.7 * t) * 1.5 + 3.3)) - 0.5);
  return s * 0.02 * vec2(1.0, 1.0 / TALL);
}

// Wind: inside uWindArea, hair, cloth, grass and leaves sway. A wave runs along the wind with a
// faster flutter on top, and gusts come and go. The box's edges (where hair meets the head, a
// stem the ground) stay put; the middle moves most. Returns the shift in UV.
const float WIND_AMP = 0.007; // UV across the image at full strength (~6 px)
vec2 windShift(vec2 uv) {
  vec2 f = (uv - uWindArea.xy) / max(uWindArea.zw - uWindArea.xy, 0.001);
  float m = smoothstep(0.0, 0.3, f.x) * smoothstep(0.0, 0.3, 1.0 - f.x)
          * smoothstep(0.0, 0.3, f.y) * smoothstep(0.0, 0.3, 1.0 - f.y);
  vec2 p = vec2(uv.x, uv.y * TALL) * 9.0;
  float gust = 0.55 + 0.45 * sin(uTime * 0.45) * sin(uTime * 0.27 + 1.0);
  float n = noise(p * 0.5 + vec2(uTime * 0.6, 0.0));
  float wave = sin(uTime * 2.2 + p.x * 0.9 - p.y * 0.6 + n * 4.0);
  float flutter = 0.3 * sin(uTime * 5.1 + p.y * 2.3 + n * 9.0);
  return vec2(wave + flutter, 0.4 * wave * flutter + 0.15 * sin(uTime * 1.7 + p.x)) * vec2(1.0, 1.0 / TALL) * WIND_AMP * gust * m;
}

// Spin and fall make something move steadily, which a still picture can't do forever: each point
// is read from a little way back along the motion, swinging forward over a cycle and jumping
// back. Two reads half a cycle apart cross-fade so that the jumps never show (a "flow map").
// A read at phase p (0..1 through the cycle) is (p - 0.5) cycles of motion back; its weight is
// 1 - |2p - 1|, so it's at full weight exactly when it reads the picture as it is. The cycle is
// offset by a slow noise across the picture, so the cross-fade doesn't pulse all at once.

// Spin: the disk in uSpinArea, turned by uSpinAngle, as a unit circle (its edge at radius 1).
vec2 toDisk(vec2 uv) {
  vec2 p = rotate(vec2(uv.x - uSpinArea.x, (uv.y - uSpinArea.y) * TALL), -uSpinAngle);
  return p / max(vec2(uSpinArea.z, uSpinArea.w * TALL), 0.001);
}
vec2 fromDisk(vec2 d) {
  vec2 p = rotate(d * vec2(uSpinArea.z, uSpinArea.w * TALL), uSpinAngle);
  return uSpinArea.xy + vec2(p.x, p.y / TALL);
}
// Turn rate at the disk's edge (rad/s at spin 1); the inside turns faster, like a real disk
// (1 / r^1.5, capped at SPIN_INNER of the radius). Each read swings SPIN_SPEED * SPIN_CYCLE per
// cycle: kept small, so the two cross-faded reads stay close and don't show as a double image.
const float SPIN_SPEED = 0.1;
const float SPIN_CYCLE = 1.0;
const float SPIN_INNER = 0.7;

// Fall: how fast the water drops (UV/s at fall 1), and the cycle of its reads.
const float FALL_SPEED = 0.07;
const float FALL_CYCLE = 0.8;
// The falling water inside uFallArea: light and not colourful (not the rocks, not the blue sky),
// faded out at the sides and ends of the area.
float fallMask(vec2 uv, vec3 plain) {
  vec2 f = (uv - uFallArea.xy) / max(uFallArea.zw - uFallArea.xy, 0.001);
  float box = smoothstep(0.0, 0.2, f.x) * smoothstep(0.0, 0.2, 1.0 - f.x)
            * smoothstep(0.0, 0.08, f.y) * smoothstep(0.0, 0.08, 1.0 - f.y);
  float l = dot(plain, vec3(0.299, 0.587, 0.114));
  float sat = max(max(plain.r, plain.g), plain.b) - min(min(plain.r, plain.g), plain.b);
  return box * smoothstep(0.4, 0.65, l) * (1.0 - smoothstep(0.3, 0.5, sat));
}

// ---- Rain on glass (uGlass) ----
// Drops on a pane just in front of the scene, over uGlassArea. Big ones slide down in columns
// with a trail of small ones; little ones sit still and slowly come and go. Each drop is a tiny
// lens: it shows the view behind it flipped and magnified (the image read at an offset), with a
// dark rim and a highlight. The pane is near (GLASS_DEPTH), so it moves with the tilt like
// near objects.
const float GLASS_DEPTH = 0.95;
// How far a drop's lens reaches, in drop radii (more = a wider, more flipped view).
const float GLASS_LENS = 2.2;

// A drop at `d` from its centre, in its radii. Returns vec4(read offset in radii, coverage,
// shade: + highlight, - rim).
vec4 dropLens(vec2 d) {
  float r = length(d);
  float body = 1.0 - smoothstep(0.8, 1.0, r);
  vec2 offset = -d * GLASS_LENS * (0.6 + 0.4 * r * r) * body; // flipped, bent more near the rim
  float rim = smoothstep(0.5, 0.95, r);
  vec2 h = d - vec2(-0.3, 0.35);
  float highlight = exp(-dot(h, h) * 30.0);
  return vec4(offset, body, (highlight - 0.5 * rim) * body);
}

// All the drops at pane point g (base UV moved with the pane). Returns vec4(read offset in UV,
// coverage, shade).
vec4 glassDrops(vec2 g) {
  vec2 q = vec2(g.x, g.y * TALL); // square units: 1 = the image width
  vec4 best = vec4(0.0);

  // Sliding drops: COLS columns, each scrolling down at its own speed, a drop in some cells.
  const float COLS = 7.0;
  const float CELL = 0.55; // cell height
  float col = floor(q.x * COLS);
  float rc = hash(vec2(col, 1.7));
  vec2 c = vec2(q.x * COLS, (q.y + uTime * (0.03 + 0.05 * rc)) / CELL); // v up: + time moves drops down
  vec2 cell = floor(c);
  float r = hash(cell + 11.0);
  if (r < 0.6) {
    float r2 = hash(cell + 23.0);
    float size = 0.022 + 0.018 * r2;                      // radius
    float dropY = 0.2 + 0.25 * r;                          // in the cell, 0..1 bottom-up
    float x = (fract(c.x) - 0.5) / COLS
            - 0.012 * sin(c.y * 6.0 + r * 20.0) - 0.02 * (r2 - 0.5); // wobbles down the pane
    float y = (fract(c.y) - dropY) * CELL;                 // above the drop: +
    vec2 d = vec2(x, y * (y < 0.0 ? 0.85 : 1.15)) / size;  // heavier at the bottom
    vec4 drop = dropLens(d);
    drop.xy *= size;
    best = drop;
    // Its trail: small drops left behind above it, smaller further up.
    float up = y - size;
    if (up > 0.0 && up < 0.18) {
      const float SPACING = 0.022;
      float i = floor(up / SPACING);
      float ri = hash(vec2(i, r * 91.0));
      float small = size * 0.35 * (1.0 - up / 0.18) * (0.6 + 0.4 * ri);
      vec2 td = vec2(x - 0.006 * (ri - 0.5), mod(up, SPACING) - SPACING * 0.5) / max(small, 0.001);
      vec4 trail = dropLens(td) * step(0.3, ri);
      trail.xy *= small;
      if (trail.z > best.z) best = trail;
    }
  }

  // Still drops: one per cell in some cells, appearing and drying up slowly.
  vec2 s = q * 26.0;
  vec2 sc = floor(s);
  float rs = hash(sc + 5.0);
  if (rs < 0.5) {
    float rs2 = hash(sc + 9.0);
    float fade = smoothstep(-0.2, 0.4, sin(uTime * 0.25 * (0.5 + rs) + rs2 * 40.0));
    vec2 pos = 0.3 + 0.4 * vec2(rs2, hash(sc + 13.0));
    float small = (0.1 + 0.15 * rs) * fade; // in cells: shrinks to nothing as it dries
    vec4 still = dropLens((fract(s) - pos) / max(small, 0.001));
    still.xy *= small / 26.0;
    if (still.z > best.z) best = still;
  }

  return vec4(best.x, best.y / TALL, best.z, best.w);
}

// ---- Tilt light (uLight) ----
// The depth map's slope gives each pixel a surface direction. A light from the upper left that
// swings with the tilt brightens the sides facing it and darkens the others, and a highlight
// slides over surfaces as the phone turns (shinier: water and bright pixels). Flat areas keep
// their colour: only the relief changes. Steep slopes are skipped: those are where an object
// meets what's behind it (its outline), not a surface.
// Slope measured over LIGHT_STEP (UV across the image, ~10 px) each way: wide enough that the
// depth map's 8-bit steps don't show as grain.
const float LIGHT_STEP = 0.01;
// How much the slope turns the surface (more = deeper relief).
const float LIGHT_RELIEF = 0.35;
// Slopes up to this are surfaces; an outline's ramp measures ~25 (0.5 over 2 * LIGHT_STEP).
const float LIGHT_MAX_SLOPE = 4.0;
vec3 tiltLight(vec3 color, vec2 uv, float depth, float water, float luma) {
  vec2 dx = vec2(LIGHT_STEP, 0.0);
  vec2 dy = vec2(0.0, LIGHT_STEP / TALL);
  float r = texture2D(uDepth, uv + dx).r;
  float l0 = texture2D(uDepth, uv - dx).r;
  float u = texture2D(uDepth, uv + dy).r;
  float d = texture2D(uDepth, uv - dy).r;
  vec2 slope = vec2(r - l0, u - d) / (2.0 * LIGHT_STEP);
  float len = length(slope);
  // An outline also bends the depth sharply: one side jumps while the other doesn't. A surface
  // is nearly straight over this distance, so a bend of more than a few levels is an outline.
  float bendX = abs(r + l0 - 2.0 * depth);
  float bendY = abs(u + d - 2.0 * depth);
  // Just outside an object, one tap reaches the foot of its outline and the others don't: a
  // small, one-sided change that a fixed bend limit lets through (a thin bright ring around
  // everything, LIGHT_STEP away). On a surface the change is two-sided: bend is small next to it.
  float oneSided = max(bendX / (abs(r - l0) + 0.006), bendY / (abs(u - d) + 0.006));
  float surface = (1.0 - smoothstep(LIGHT_MAX_SLOPE, 2.5 * LIGHT_MAX_SLOPE, len))
                * (1.0 - smoothstep(0.012, 0.035, max(bendX, bendY)))
                * (1.0 - smoothstep(0.3, 0.6, oneSided));
  slope *= min(1.0, LIGHT_MAX_SLOPE / max(len, 0.001)); // near an outline, no steeper than a surface
  vec3 n = normalize(vec3(-slope * LIGHT_RELIEF, 1.0));
  vec3 l = normalize(vec3(-0.45 + 0.4 * uOffset.x, 0.55 + 0.4 * uOffset.y, 0.7));
  vec3 v = normalize(vec3(0.6 * uOffset, 1.0)); // towards the viewer, who moves with the tilt
  vec3 h = normalize(l + v);
  float diffuse = dot(n, l) - l.z;                                  // 0 on a flat surface
  float spec = max(pow(max(dot(n, h), 0.0), 20.0) - pow(h.z, 20.0), 0.0); // 0 on a flat surface
  float gloss = 0.3 + 0.7 * max(water, smoothstep(0.45, 0.85, luma));
  float amount = uLight * surface;
  return color * (1.0 + diffuse * 0.8 * amount) + (0.5 + 0.5 * color) * spec * gloss * 0.7 * amount;
}

// ---- Sky traffic (uTraffic) ----
// Flying cars: lanes of small lights crossing the far city at a few depths, each lane at its
// own height, slope and speed, going either way, with a short light trail. A lane is hidden
// wherever the scene is nearer than it, so the cars pass behind buildings.
vec3 skyTraffic(vec2 base, vec2 k, float depth) {
  vec3 sum = vec3(0.0);
  for (int i = 0; i < 6; i++) {
    float fi = float(i);
    float layer = 0.1 + 0.06 * fi; // lane depth, far to nearer
    vec2 p = base + k * (layer - uFocusDepth);
    float h1 = hash(vec2(fi, 4.1));
    float h2 = hash(vec2(fi, 8.3));
    float h3 = hash(vec2(fi, 2.9));
    float dir = h2 > 0.5 ? 1.0 : -1.0;
    float laneV = 0.3 + 0.55 * h1 + (p.x - 0.5) * (h3 - 0.5) * 0.12;
    float speed = 0.02 + 0.08 * layer + 0.015 * h3; // UV/s: nearer lanes look faster
    float gap = 0.16 + 0.2 * h3;                    // UV between car slots
    float s = (p.x - dir * uTime * speed) / gap;
    float car = floor(s);
    float hc = hash(vec2(car, fi + 1.3));
    if (hc > 0.55) continue; // empty slot
    float along = (fract(s) - 0.5) * gap * dir;     // + ahead of the car, - behind it
    float across = (p.y - laneV) * TALL;
    float size = 0.002 + 0.005 * layer;
    float head = exp(-(along * along + across * across) / (size * size));
    float trail = step(along, 0.0) * exp(along / (size * 14.0)) * exp(-across * across / (size * size * 0.25));
    vec3 c = hc < 0.22 ? vec3(1.0, 0.92, 0.8) : hc < 0.38 ? vec3(1.0, 0.35, 0.45) : hc < 0.47 ? vec3(0.4, 0.9, 1.0) : vec3(1.0, 0.45, 1.0);
    sum += c * (head * 2.0 + trail * 0.5) * (1.0 - smoothstep(layer, layer + 0.06, depth));
  }
  return sum;
}

// ---- Lens flare (uFlare) ----
// From the light at uFlareAt: a glow around it, and ghosts (light bouncing inside a camera lens)
// on the line from it through the middle of the screen. The light is as far as anything gets
// (depth 0), so it moves with the far layer; the ghosts swing against the tilt, the further along
// the line the more, like a real lens.
const float FLARE_SWING = 0.08;
float flareDisc(vec2 p, vec2 at, float radius) {
  return 1.0 - smoothstep(radius * 0.6, radius, length((p - at) * vec2(1.0, TALL)));
}
float flareRing(vec2 p, vec2 at, float radius) {
  float d = length((p - at) * vec2(1.0, TALL)) / radius;
  return smoothstep(0.75, 0.92, d) * (1.0 - smoothstep(0.92, 1.0, d));
}
vec3 lensFlare(vec2 base, vec2 k, vec2 center) {
  vec2 light = uFlareAt + k * uFocusDepth; // the screen point (in base UV) that shows it
  vec2 axis = center - uOffset * FLARE_SWING - light;
  vec3 tint = texture2D(uBlur, uFlareAt).rgb;
  tint = 0.3 + 0.7 * tint / max(max(tint.r, max(tint.g, tint.b)), 0.05); // its hue, full brightness
  float d = length((base - light) * vec2(1.0, TALL));
  vec3 c = tint * (exp(-d * 14.0) * 0.22 + exp(-d * d * 1500.0) * 0.25);
  c += tint * vec3(1.0, 0.7, 0.4) * flareDisc(base, light + axis * 0.5, 0.022) * 0.1;
  c += tint * vec3(0.55, 1.0, 0.7) * flareDisc(base, light + axis * 1.3, 0.05) * 0.05;
  c += tint * vec3(0.7, 0.6, 1.0) * flareRing(base, light + axis * 1.65, 0.1) * 0.09;
  c += tint * vec3(1.0, 0.85, 0.6) * flareDisc(base, light + axis * 2.05, 0.014) * 0.14;
  return c;
}

// ---- Snow (uSnow) ----
// One layer of snowflakes: soft round dots swaying as they fall. `soft` = how blurred (0..1),
// `radius` in cells. A flake never reaches past its cell. Returns coverage.
float snowLayer(vec2 p, float cells, float speed, float density, float radius, float soft, float seed) {
  vec2 q = vec2(p.x, p.y * TALL) * cells;
  q += vec2(0.18 * speed, speed) * uTime; // v runs bottom-up: falls, and drifts left
  q.y += hash(vec2(floor(q.x), seed)) * 7.0; // each column its own rows, so no lines show
  vec2 cell = floor(q);
  float r = hash(cell + seed);
  if (r > density) return 0.0;
  float r2 = hash(cell + seed + 17.0);
  float size = radius * (0.55 + 0.45 * r2);
  vec2 f = fract(q) - 0.5;
  f.x -= (0.42 - radius) * sin(uTime * (0.5 + 0.7 * r2) + r * 50.0);
  f.y -= (0.42 - radius) * (r2 * 2.0 - 1.0);
  return (1.0 - smoothstep(size * (1.0 - soft), size, length(f))) * (0.65 + 0.35 * r / density);
}

// ---- Frost (uFrost) ----
// Ice on the inside of a window: the view behind goes blurry and pale, thicker towards the edges
// of the pane, with needles of ice. The pane sits at FROST_DEPTH (lib/interact.ts has it too);
// what's nearer than FROST_BEHIND (the frame, things on the sill) stays in front of it.
const float FROST_DEPTH = 0.65;
const float FROST_BEHIND = 0.45;
// Ridged noise: thin bright lines where the noise crosses its middle.
float ridge(vec2 p) {
  return 1.0 - abs(2.0 * noise(p) - 1.0);
}
vec3 frostedGlass(vec3 color, vec2 uv, vec2 g, float depth) {
  vec2 f = (g - uFrostArea.xy) / max(uFrostArea.zw - uFrostArea.xy, 0.001);
  float inside = step(0.0, f.x) * step(f.x, 1.0) * step(0.0, f.y) * step(f.y, 1.0);
  float glass = inside * (1.0 - smoothstep(FROST_BEHIND, FROST_BEHIND + 0.1, depth));
  vec2 q = vec2(g.x, g.y * TALL);
  float warp = noise(q * 9.0);
  // Needles of ice in two directions, broken up and bent a little, on a cloudy base. (Bent by
  // moving the point, not turning it: a turn grows with distance and draws swirls.)
  vec2 bent = q + 0.035 * vec2(warp, noise(q * 9.0 + 31.0));
  float needles = pow(ridge(rotate(bent, 0.6) * vec2(75.0, 11.0)), 5.0) * smoothstep(0.3, 0.7, noise(q * 14.0 + 7.0))
                + pow(ridge(rotate(bent, -0.75) * vec2(75.0, 11.0) + 50.0), 5.0) * smoothstep(0.3, 0.7, noise(q * 14.0 + 77.0));
  float grain = noise(q * 160.0);
  float ice = 0.45 * noise(q * 22.0) + 0.35 * needles + 0.2 * grain;
  vec2 e = min(f, 1.0 - f);
  float edge = 1.0 - smoothstep(0.0, 0.42, min(e.x, e.y * 1.6) + 0.16 * (warp - 0.5));
  float wiped = texture2D(uWipe, g).r;
  // The ice breaks the wiped edge up a little (never where nothing was wiped).
  float clear = smoothstep(0.2, 0.6, wiped + (0.6 * noise(q * 22.0) + 0.4 * noise(q * 55.0) - 0.5) * 0.45 * smoothstep(0.0, 0.2, wiped));
  float cover = clamp((0.62 + 0.38 * edge) * uFrost, 0.0, 1.0) * glass * (1.0 - clear);
  vec3 blurred = texture2D(uBlur, clamp(uv + (vec2(warp, grain) - 0.5) * 0.03, 0.0, 1.0)).rgb;
  vec3 frosted = blurred * 0.85 + vec3(0.5, 0.64, 0.85) * (0.1 + 0.5 * ice * (0.35 + 0.65 * edge));
  color = mix(color, frosted, cover);
  // Water pushed to the rim of the wiped patch catches the light.
  float rim = clear * (1.0 - clear) * 4.0;
  return color + vec3(0.5, 0.62, 0.8) * rim * glass * uFrost * 0.22;
}

// ---- Fireworks (uFireworks, uBursts) ----
// A shell rises for FW_RISE seconds, bursts, and its sparks fly out, slow down, fall and fade
// over FW_LIFE. Each of the three shells of sparks is split into sectors with one spark in each,
// so a burst costs three sparks per pixel however many it has. They're in the far sky
// (FIREWORK_DEPTH in lib/interact.ts): everything else hides them.
const float FW_RISE = 0.7;
const float FW_LIFE = 2.4;
const float FW_DEPTH = 0.02;
const float FW_RADIUS = 0.2; // of a burst of size 1, in UV across the image

vec3 fireworkTint(float h) {
  if (h < 0.3) return vec3(1.0, 0.72, 0.28);  // gold
  if (h < 0.5) return vec3(1.0, 0.28, 0.25);  // red
  if (h < 0.68) return vec3(0.35, 1.0, 0.5);  // green
  if (h < 0.86) return vec3(0.4, 0.6, 1.0);   // blue
  return vec3(1.0, 0.45, 0.9);                // pink
}

// One firework seen from `p` (from its centre, in UV across the image). Returns its light, and in
// a how much it lights up the scene.
vec4 firework(vec2 p, float age, float size, float seed) {
  float d2 = dot(p, p);
  vec3 tint = fireworkTint(hash(vec2(seed, 2.7)));
  if (age < 0.0) {
    // Held: a crackling spark that grows.
    float g = -age;
    float crackle = 0.75 + 0.25 * sin(uTime * 47.0) * sin(uTime * 31.0);
    return vec4(vec3(1.0, 0.85, 0.55) * (exp(-d2 * 12000.0 / (0.3 + g)) * 1.6 + exp(-d2 * 1100.0 / (0.2 + g)) * 0.6) * crackle, 0.1 * g);
  }
  if (age < FW_RISE) {
    float left = 1.0 - age / FW_RISE;
    vec2 d = p - vec2(0.004 * sin(age * 40.0), -0.4 * left * left);
    float tail = step(d.y, 0.0) * exp(d.y * 28.0) * exp(-d.x * d.x * 160000.0);
    return vec4(vec3(1.0, 0.8, 0.5) * (exp(-dot(d, d) * 90000.0) + tail * 0.6), 0.0);
  }
  float t = (age - FW_RISE) / FW_LIFE;
  if (t >= 1.0) return vec4(0.0);
  float radius = FW_RADIUS * size;
  float flash = exp(-t * 14.0);
  float fade = pow(1.0 - t, 1.4);
  vec3 sum = tint * exp(-d2 / (radius * radius * 0.5)) * (0.45 * flash + 0.07 * fade);
  sum += vec3(1.0, 0.95, 0.85) * exp(-d2 / (radius * radius * 0.012)) * flash * 1.5;
  if (d2 < radius * radius * 1.7) {
    p.y += 0.22 * radius * t * t; // the sparks fall
    float r = length(p);
    float turn = atan(p.y, p.x) / 6.28318;
    float spread = radius * (1.0 - exp(-5.0 * t));
    for (int i = 0; i < 3; i++) {
      float fi = float(i);
      float n = 16.0 + 7.0 * fi;
      float s = fract(turn + hash(vec2(seed, fi + 5.0))) * n;
      float id = floor(s);
      float h = hash(vec2(id, seed + fi * 3.1));
      float across = (fract(s) - 0.5 - (h - 0.5) * 0.4) / n * 6.28318 * r;
      float at = spread * (0.5 + 0.2 * fi + 0.12 * hash(vec2(id + 40.0, seed + fi)));
      float along = r - at; // + = outside the spark
      float w = 0.0042 * (0.6 + 0.4 * size) * (1.0 - 0.4 * t);
      float spark = exp(-(across * across + along * along) / (w * w)) * 1.6;
      float tail = step(along, 0.0) * exp(along / (0.03 + 0.3 * at * (1.0 - t))) * exp(-across * across / (w * w * 0.3)) * 0.65;
      // Towards the end the sparks crackle.
      float crackle = mix(1.0, step(0.45, hash(vec2(id + fi * 50.0, floor(age * 15.0)))) * 1.5, smoothstep(0.45, 0.75, t));
      vec3 c = mix(tint, fireworkTint(hash(vec2(seed, 8.1))), step(1.5, fi)); // the outer shell in a second colour
      sum += (mix(c, vec3(1.0), 0.35 * spark) * spark + c * tail) * fade * crackle;
    }
  }
  return vec4(sum, (0.5 * flash + 0.12 * fade) * min(size, 1.5));
}

// All of them: three launch spots taking turns by themselves (at uFireworks), and the touches'.
vec4 allFireworks(vec2 p) {
  vec4 sum = vec4(0.0);
  if (uFireworks > 0.0) {
    for (int i = 0; i < 3; i++) {
      float fi = float(i);
      float cycle = uTime / 4.3 + fi * 0.37;
      float shot = floor(cycle);
      float h = hash(vec2(shot, fi + 0.7));
      vec2 at = vec2(0.25 + 0.5 * h, 0.7 + 0.2 * hash(vec2(shot, fi + 3.9)));
      float age = fract(cycle) * 4.3 - 0.6 * hash(vec2(shot, fi + 6.1));
      if (age > 0.0) sum += firework((p - at) * vec2(1.0, TALL), age, 0.65 + 0.6 * hash(vec2(shot, fi + 9.2)), h * 10.0 + fi) * uFireworks;
    }
  }
  for (int i = 0; i < 4; i++) {
    vec4 b = uBursts[i];
    if (b.w > 0.0) sum += firework((p - b.xy) * vec2(1.0, TALL), b.z, b.w, fract(b.x * 7.3 + b.y * 3.7) * 10.0);
  }
  return sum;
}

// ---- Clock (uClock) ----
// Hour marks and hands on the blank face in uClockArea, painted on the surface itself (they move
// with it). `d` = the point on the face, its rim at length 1.
float clockHand(vec2 d, float turns, float len, float width) {
  vec2 q = rotate(d, turns * 6.28318); // the hand points up
  float w = width * (1.0 - 0.55 * clamp(q.y / len, 0.0, 1.0)); // tapers
  return (1.0 - smoothstep(w - 0.012, w + 0.012, abs(q.x))) * smoothstep(-0.17, -0.15, q.y) * (1.0 - smoothstep(len - 0.02, len, q.y));
}
vec3 clockFace(vec3 color, vec2 uv) {
  vec2 d = (uv - uClockArea.xy) / max(uClockArea.zw, 0.001);
  float r = length(d);
  if (r > 1.0) return color;
  // Marks: 12, longer and wider at 12, 3, 6 and 9.
  float s = fract(atan(d.x, d.y) / 6.28318 + 1.0) * 12.0;
  float hour = mod(floor(s + 0.5), 12.0);
  float main3 = 1.0 - step(0.5, mod(hour, 3.0));
  float side = abs(s - floor(s + 0.5)) / 12.0 * 6.28318 * r;
  float mark = (1.0 - smoothstep(0.0, 0.012, side - mix(0.014, 0.028, main3)))
             * smoothstep(0.0, 0.02, r - mix(0.78, 0.7, main3)) * (1.0 - smoothstep(0.88, 0.9, r));
  float ring = smoothstep(0.93, 0.945, r) * (1.0 - smoothstep(0.96, 0.975, r));
  float ink = max(max(mark, ring), max(clockHand(d, uClockHands.x, 0.5, 0.05), clockHand(d, uClockHands.y, 0.76, 0.036)));
  ink = max(ink, 1.0 - smoothstep(0.06, 0.075, r));
  color = mix(color, vec3(0.13, 0.08, 0.05), ink * uClock * 0.92);
  return mix(color, vec3(0.62, 0.12, 0.08), clockHand(d, uClockHands.z, 0.8, 0.014) * uClock);
}

void main() {
  // ---- Framing ----
  // Size of the screen in image UV: cover the screen, zoomed in by uZoom.
  vec2 win = uCover / uZoom;
  float shift = uMovement * max(uFocusDepth, 1.0 - uFocusDepth); // largest parallax shift, either way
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
  vec2 k = uOffset * uMovement; // shift per unit of (depth - uFocusDepth)
  // Unlock zoom in depth: while it settles, near things are a little larger than far ones too,
  // like a camera pulling back. A shift outwards from the centre, so the march handles it like
  // the tilt. It fades with uUnlock, as does the extra zoom that keeps it inside the edges.
  k -= (base - center) * (UNLOCK_DEPTH * (uUnlock - 1.0));

  float gap;
  vec2 behind;
  vec2 uv = parallaxUv(base, k, gap, behind);

  float depth = texture2D(uDepth, uv).r;

  // ---- Moving parts of the picture: where to read the image ----
  // uvA, or for spin and fall a cross-fade of uvA and uvB (by mixB).
  vec2 uvA = uv;
  vec2 uvB = uv;
  float mixB = 0.0;
  float rippleMask = 0.0;
  float foam = 0.0;
  vec4 pane = vec4(0.0); // rain on glass: read offset, coverage, shade
  if (uRipple + uDrift + uSpin + uFall + uGlass + uWind > 0.0) {
    vec2 shift = vec2(0.0);
    // The picture as it is here, for the masks below.
    vec3 plain = texture2D(uImage, uv).rgb;
    if (uRipple > 0.0) {
      // On the water around a pixel, not just the pixel: bright reflections (a moon path) aren't
      // blue themselves, but the water around them is.
      vec3 around = texture2D(uBlur, clamp(uv, 0.0, 1.0)).rgb;
      rippleMask = max(waterMask(plain, depth), min(waterMask(around, depth) * 1.5, 1.0));
      shift += rippleShift(uv, depth) * rippleMask * uRipple;
    }
    if (uDrift > 0.0) {
      shift += driftShift(uv) * (1.0 - smoothstep(0.06, 0.16, depth)) * uDrift;
    }
    if (uWind > 0.0) {
      shift += windShift(uv) * uWind;
    }
    if (uSpin > 0.0) {
      vec2 d = toDisk(uv);
      float r = length(d);
      // Inside the disk, and only what glows: the black hole itself stays put, round.
      float m = (1.0 - smoothstep(0.85, 1.15, r)) * smoothstep(0.04, 0.15, dot(plain, vec3(0.299, 0.587, 0.114)));
      float turn = SPIN_SPEED * uSpin * SPIN_CYCLE / pow(max(r, SPIN_INNER), 1.5); // rad per cycle
      float ph = fract(uTime / SPIN_CYCLE + noise(d * 2.0 + 5.0));
      uvA = mix(uvA, fromDisk(rotate(d, -turn * (ph - 0.5))), m);
      uvB = mix(uvB, fromDisk(rotate(d, -turn * (fract(ph + 0.5) - 0.5))), m);
      mixB = mix(mixB, abs(2.0 * ph - 1.0), m);
    }
    if (uFall > 0.0) {
      foam = fallMask(uv, plain);
      float drop = FALL_SPEED * uFall * FALL_CYCLE; // UV per cycle
      float ph = fract(uTime / FALL_CYCLE + noise(vec2(uv.x * 60.0, uv.y * 4.0)));
      uvA = mix(uvA, uv + vec2(0.0, drop * (ph - 0.5)), foam);
      uvB = mix(uvB, uv + vec2(0.0, drop * (fract(ph + 0.5) - 0.5)), foam);
      mixB = mix(mixB, abs(2.0 * ph - 1.0), foam);
    }
    if (uGlass > 0.0) {
      vec2 f = (uv - uGlassArea.xy) / max(uGlassArea.zw - uGlassArea.xy, 0.001);
      float area = smoothstep(0.0, 0.03, f.x) * smoothstep(0.0, 0.03, 1.0 - f.x)
                 * smoothstep(0.0, 0.03, f.y) * smoothstep(0.0, 0.03, 1.0 - f.y);
      pane = glassDrops(base + k * (GLASS_DEPTH - uFocusDepth)) * area * min(uGlass * 1.5, 1.0);
      shift += pane.xy;
    }
    uvA += shift;
    uvB += shift;
  }

  // Depth of field: sharp at uFocusDepth, softer the further a pixel is from it.
  // (uniform branches: with all of these off it's one plain read, as before)
  vec3 color = sampleImage(uvA, depth);
  if (uSpin + uFall > 0.0) {
    color = mix(color, sampleImage(uvB, depth), mixB);
  }

  // Background layer: in the gaps a tilt opens next to near objects, what's behind them
  // (uniform branch; the read is outside any per-pixel branch, so its mip level is right).
  if (uHasBg > 0.0) {
    float blur = uDof * clamp((abs(depth - uFocusDepth) - DOF_SHARP) / DOF_RAMP, 0.0, 1.0);
    vec3 back = texture2D(uBg, behind + (uvA - uv), sqrt(blur) * DOF_BIAS).rgb; // moving parts move it too
    color = mix(color, back, gap);
  }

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

  // ---- Clock: painted on the face, before anything that falls in front of it ----
  if (uClock > 0.0) {
    color = clockFace(color, uv);
  }

  // ---- Fireworks: in the sky behind everything, lighting the scene in front as they burst ----
  if (uFireworks + uBursts[0].w + uBursts[1].w + uBursts[2].w + uBursts[3].w > 0.0) {
    vec4 fw = allFireworks(base + k * (FW_DEPTH - uFocusDepth));
    float sky = 1.0 - smoothstep(FW_DEPTH, FW_DEPTH + 0.03, depth);
    color = color * (1.0 + 0.7 * fw.a * (1.0 - sky)) + fw.rgb * sky;
  }

  // ---- Glowing water: blue/cyan pixels that aren't sky (sky has depth ~0) ----
  float water = waterMask(color, depth);

  // ---- Tilt light ----
  if (uLight > 0.0) {
    color = tiltLight(color, uv, depth, max(water, rippleMask), luma);
  }

  // ---- Ripple: bright reflections on the water glitter as the ripples pass ----
  if (uRipple > 0.0) {
    float glitter = noise(vec2(uv.x * 90.0, uv.y * 400.0) + vec2(uTime * 1.3, -uTime * 2.0));
    color *= 1.0 + rippleMask * smoothstep(0.35, 0.8, luma) * (glitter - 0.4) * 0.9 * uRipple;
  }

  // ---- Fall: streaks of foam running down the falling water ----
  if (uFall > 0.0) {
    float streak = noise(vec2(uv.x * 150.0, uv.y * 6.0 + uTime * 1.2 * uFall));
    color += vec3(0.9, 0.97, 1.0) * pow(streak, 4.0) * foam * 0.35;
  }

  // ---- Rain on glass: each drop's rim and highlight ----
  if (uGlass > 0.0) {
    // Darker rim, a bright highlight, and the water itself catching a little light (so drops
    // show on a dark night sky too, where the view through them is just as dark).
    color *= 1.0 + min(pane.w, 0.0) * 0.8;
    color += vec3(0.9, 0.95, 1.0) * max(pane.w, 0.0) * 0.5 + (color * 0.25 + 0.05) * pane.z;
  }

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

  // ---- Flicker: neon signs now and then glitch, warm lamps flicker like flames ----
  if (uFlicker > 0.0) {
    // Not in the sky (depth ~0): a moon or the sun is warm and bright too, but doesn't flicker.
    float lit = smoothstep(0.02, 0.08, depth) * uFlicker;
    vec2 fp = vec2(uv.x * 10.0, uv.y * 18.0);
    vec3 around = texture2D(uBlur, clamp(uv, 0.0, 1.0)).rgb;
    float aroundLuma = dot(around, vec3(0.299, 0.587, 0.114));
    // Every 4 s a small soft patch or two (a few % of the picture, new ones each time) buzz for
    // a third of a second: their neon dips a little, a few times. Only lights that glow against
    // a darker area (uBlur is that average) count as neon: lit flowers, awnings and walls next to a
    // lamp are bright and colourful too, but they don't glow, and dimming them read as parts of the
    // picture vanishing. Kept gentle: a deep, fast, wide dim looked like the whole wallpaper dimming.
    float cycle = uTime * 0.25;
    float slot = floor(cycle);
    float zone = smoothstep(0.8, 0.86, noise(fp * 0.6 + vec2(slot * 7.31, slot * 3.17)));
    float emissive = neon * smoothstep(0.12, 0.3, luma - aroundLuma);
    float off = zone * step(fract(cycle), 0.08) * step(0.5, hash(vec2(floor(uTime * 12.0), slot)));
    color = mix(color, color * 0.6, emissive * off * lit);
    // Warm lights (lamps, lanterns) waver softly, the glow around them a little. Smooth across the
    // picture (no block edges on a big lit area), each place on its own rhythm, and slow enough
    // that a big lit area breathes instead of strobing.
    float flame = noise(fp + vec2(uTime * 3.0, 0.0)) * 0.6 + noise(fp * 1.3 + vec2(9.0, uTime * 5.0)) * 0.4;
    float warm = smoothstep(0.55, 0.85, peak) * smoothstep(0.1, 0.3, color.r - color.b);
    float warmAround = smoothstep(0.3, 0.6, aroundLuma) * smoothstep(0.08, 0.25, around.r - around.b);
    color *= 1.0 + (warm * 0.25 + warmAround * 0.08) * (flame - 0.5) * lit;
  }

  // ---- Fog: haze drifting sideways, only in the far distance ----
  float far = 1.0 - smoothstep(0.15, 0.55, depth);
  vec2 fogUv = vec2(uv.x * 3.0 + uTime * 0.04, uv.y * 5.0);
  float haze = noise(fogUv) * 0.6 + noise(fogUv * 2.3 - uTime * 0.03) * 0.4;
  vec3 fogColor = color * 0.6 + 0.3; // a lighter tint of the scene's own colours
  color = mix(color, fogColor, far * haze * uFog * 0.8);

  // ---- Rain: two layers at mid depths, hidden where the scene is nearer than the layer ----
  vec2 rainFar = base + k * (0.35 - uFocusDepth);
  vec2 rainNear = base + k * (0.6 - uFocusDepth);
  float rain = streaks(rainFar, 70.0, 1.6, 1.0) * 0.6 * (1.0 - smoothstep(0.3, 0.4, depth))
             + streaks(rainNear, 40.0, 2.2, 2.0) * (1.0 - smoothstep(0.55, 0.65, depth));
  color += vec3(0.75, 0.85, 1.0) * rain * uRain * 0.45;

  // ---- Leaves: three layers at different depths, each hidden where the scene is nearer ----
  // (the front layer passes in front of everything, so it's sparse)
  if (uLeaves > 0.0) {
    float light = 0.65 + 0.5 * luma; // follow the scene's brightness
    vec4 leaf = leafLayer(base + k * (0.3 - uFocusDepth), 11.0, 1.0, 0.4, 3.0);
    color = mix(color, leaf.rgb * light, leaf.a * (1.0 - smoothstep(0.25, 0.35, depth)) * uLeaves * 0.8);
    leaf = leafLayer(base + k * (0.6 - uFocusDepth), 7.0, 0.9, 0.35, 5.0);
    color = mix(color, leaf.rgb * light, leaf.a * (1.0 - smoothstep(0.55, 0.65, depth)) * uLeaves);
    leaf = leafLayer(base + k * (0.95 - uFocusDepth), 4.0, 0.75, 0.15, 7.0);
    color = mix(color, leaf.rgb * light, leaf.a * uLeaves);
  }

  // ---- Cherry blossom petals: like the leaves, three depths hidden behind nearer objects ----
  if (uPetals > 0.0) {
    float light = 0.7 + 0.45 * luma;
    vec4 petal = petalLayer(base + k * (0.3 - uFocusDepth), 15.0, 0.6, 0.35, 13.0);
    color = mix(color, petal.rgb * light, petal.a * (1.0 - smoothstep(0.25, 0.35, depth)) * uPetals * 0.8);
    petal = petalLayer(base + k * (0.6 - uFocusDepth), 9.0, 0.5, 0.3, 15.0);
    color = mix(color, petal.rgb * light, petal.a * (1.0 - smoothstep(0.55, 0.65, depth)) * uPetals);
    petal = petalLayer(base + k * (0.95 - uFocusDepth), 5.0, 0.4, 0.12, 17.0);
    color = mix(color, petal.rgb * light, petal.a * uPetals);
  }

  // ---- Snow: five depths up to uSnowFront, small and quick to blur far away, big and soft near ----
  if (uSnow > 0.0) {
    vec3 around = texture2D(uBlur, clamp(uv, 0.0, 1.0)).rgb;
    vec3 snow = vec3(0.72, 0.8, 0.95) + around * 0.5; // lit by the lights around it
    float d1 = 0.12 * uSnowFront, d2 = 0.3 * uSnowFront, d3 = 0.55 * uSnowFront, d4 = 0.8 * uSnowFront;
    float a = snowLayer(base + k * (d1 - uFocusDepth), 34.0, 1.5, 0.5, 0.13, 0.7, 3.0) * 0.5 * (1.0 - smoothstep(d1, d1 + 0.05, depth));
    a = max(a, snowLayer(base + k * (d2 - uFocusDepth), 21.0, 1.4, 0.45, 0.13, 0.6, 5.0) * 0.65 * (1.0 - smoothstep(d2, d2 + 0.05, depth)));
    a = max(a, snowLayer(base + k * (d3 - uFocusDepth), 13.0, 1.2, 0.4, 0.13, 0.55, 7.0) * 0.8 * (1.0 - smoothstep(d3, d3 + 0.05, depth)));
    a = max(a, snowLayer(base + k * (d4 - uFocusDepth), 7.5, 0.95, 0.3, 0.13, 0.7, 9.0) * 0.8 * (1.0 - smoothstep(d4, d4 + 0.05, depth)));
    // The nearest flakes are out of focus, so big, faint and few.
    a = max(a, snowLayer(base + k * (uSnowFront - uFocusDepth), 4.0, 0.75, 0.2, 0.17, 0.9, 11.0) * 0.5 * (1.0 - smoothstep(uSnowFront, uSnowFront + 0.05, depth)));
    color = mix(color, snow, a * uSnow);
  }

  // ---- Fireflies: two layers, hidden behind nearer objects and kept off the open sky
  // (they'd look like stars there), brighter where the scene is dark ----
  if (uFireflies > 0.0) {
    float ff = fireflyLayer(base + k * (0.4 - uFocusDepth), 7.0, 11.0) * 0.7 * (1.0 - smoothstep(0.35, 0.45, depth))
             + fireflyLayer(base + k * (0.75 - uFocusDepth), 4.0, 23.0) * (1.0 - smoothstep(0.7, 0.8, depth));
    ff *= smoothstep(0.02, 0.08, depth);
    color += vec3(1.0, 0.85, 0.35) * ff * (1.8 - luma) * uFireflies;
  }

  // ---- Stars: in the dark far sky only (depth ~0), so never on the land or near objects ----
  if (uStars > 0.0) {
    float sky = 1.0 - smoothstep(0.06, 0.15, depth);
    // Twinkle: pixels much brighter than the area around them (uBlur is that average) are stars,
    // if that area is dark: the rim of a moon is brighter than its surroundings too, but they're lit.
    float around = dot(texture2D(uBlur, clamp(uv, 0.0, 1.0)).rgb, vec3(0.299, 0.587, 0.114));
    float star = smoothstep(0.1, 0.35, luma - around) * (1.0 - smoothstep(0.2, 0.4, around)) * sky;
    // And only points: brighter than the pixels ~3 px away on all four sides. A neon strip or a
    // lit edge is as bright along its length, and twinkling it cell by cell cut it into blocks.
    const vec3 LUMA = vec3(0.299, 0.587, 0.114);
    vec2 px = vec2(0.003, 0.003 / TALL);
    float side = max(max(dot(texture2D(uImage, uv + vec2(px.x, 0.0)).rgb, LUMA), dot(texture2D(uImage, uv - vec2(px.x, 0.0)).rgb, LUMA)),
                     max(dot(texture2D(uImage, uv + vec2(0.0, px.y)).rgb, LUMA), dot(texture2D(uImage, uv - vec2(0.0, px.y)).rgb, LUMA)));
    star *= smoothstep(0.05, 0.15, luma - side);
    star *= 1.0 - gap * uHasBg; // a gap shows bg.webp, not the pixels measured here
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
      vec2 p = base + k * (0.0 - uFocusDepth);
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

  // ---- Sky traffic: flying cars behind the buildings ----
  if (uTraffic > 0.0) {
    color += skyTraffic(base, k, depth) * uTraffic;
  }

  // ---- Frost: on the glass, over everything outside the window ----
  if (uFrost > 0.0) {
    color = frostedGlass(color, uv, base + k * (FROST_DEPTH - uFocusDepth), depth);
  }

  // ---- Dust: two layers of out-of-focus specks just in front of everything, lit by the scene
  // around them. The front one is nearer than any surface, so it moves the most with the tilt. ----
  if (uDust > 0.0) {
    float specks = dustLayer(base + k * (1.15 - uFocusDepth), 4.0, 3.0)
                 + dustLayer(base + k * (0.9 - uFocusDepth), 8.0, 9.0) * 0.6 * (1.0 - smoothstep(0.85, 0.95, depth));
    vec3 around = texture2D(uBlur, clamp(uv, 0.0, 1.0)).rgb;
    color += (around * 0.8 + vec3(0.12, 0.1, 0.08)) * specks * uDust * 0.5;
  }

  // ---- Lens flare ----
  if (uFlare > 0.0) {
    color += lensFlare(base, k, center) * uFlare;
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
    // Measured on the march without the gap fill (see marchUv). The CPU check steps down the
    // image; v runs bottom-up here.
    vec2 m = marchUv(base, k);
    float sx = (marchUv(base + vec2(D, 0.0), k).x - m.x) / D;
    float sy = (m.y - marchUv(base - vec2(0.0, D), k).y) / D;
    // With the background layer, the gaps show bg.webp instead of stretched pixels.
    float covered = step(0.5, gap * uHasBg);
    if ((sx < STRETCH_RATIO || sy < STRETCH_RATIO) && covered < 0.5) color = mix(color, vec3(1.0, 0.1, 0.1), 0.65);
  }

  gl_FragColor = vec4(color, 1.0);
}
