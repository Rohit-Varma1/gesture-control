package com.rohitvarma.gesturecontrol

/**
 * Lagoon's program, word for word the draft's (work/unlock-round24/lagoon.js, written there by tools/port.py:
 * change it there). [UnlockLagoon] puts the pictures in front of it.
 */
internal const val LAGOON_BODY_AGSL = """
uniform float uT;
uniform vec3 uEye;   // the eye, and where each pixel of the screen is in the lagoon: uAt + x * uAcross + y * uDown
uniform vec3 uAt;
uniform vec3 uAcross;
uniform vec3 uDown;
uniform vec4 uWater; // depth, wet 0..1, chop, raft thickness
uniform vec4 uWave;  // amplitude, ring 1 radius, ring 2 radius, final
const vec3 LIGHT = vec3(-0.42, -0.52, 0.743);
float sat(float x){ return clamp(x, 0., 1.); }
float lum(vec3 c){ return dot(c, vec3(.2126, .7152, .0722)); }
vec3 vivid(vec3 c, float s){ float l = lum(c); return max(mix(vec3(l), c, s), vec3(0.)); }
float ring(float r, float R, float w, float k){ float x = r - R; return exp(-x * x / (w * w)) * cos(x * k); }
// A ring's height, and how it slopes and curves along the way it runs.
vec3 ring3(float r, float R, float w, float k){
  float x = r - R; float e = exp(-x * x / (w * w)); float c = cos(x * k); float s = sin(x * k); float u = -2. * x / (w * w);
  return e * vec3(c, u * c - k * s, (u * u - 2. / (w * w) - k * k) * c - 2. * u * k * s);
}
// The swell that leaves the fingerprint: two rings, lower the further they have run.
float swell(vec2 p){
  float r = length(p - THUMB);
  return uWave.x * inversesqrt(1. + r / 900.) * (ring(r, uWave.y, 380., .0085) + .7 * ring(r, uWave.z, 260., .012));
}
// The water's own slow movement: long low swells far out, a little chop near.
float rest(vec2 p){
  float away = THUMB.y - p.y;
  float longs = smoothstep(1100., 2300., away) * uWater.y * 11. * (sin(p.y * .0105 + 1.4 * sin(p.x * .0019 + 1.) - uT * 5.) + .5 * sin(p.y * .023 - p.x * .004 - uT * 7. + 2.));
  float near = (1. - smoothstep(1700., 2600., away)) * uWater.z;
  return longs + near * (sin(dot(p, vec2(.021, .013)) + uT * 5.1) + .8 * sin(dot(p, vec2(-.016, .027)) - uT * 6.3 + 1.7));
}
float height(vec2 p){ return swell(p) + rest(p); }
vec3 swell3(float r){
  return uWave.x * inversesqrt(1. + r / 900.) * (ring3(r, uWave.y, 380., .0085) + .7 * ring3(r, uWave.z, 260., .012));
}
// What is far away and mirrored in the water: the wallpaper's own colours, far out of focus.
vec3 backdrop(vec3 d){
  float fl = max(length(d.xy), 1e-3);
  float el = sat(d.z / fl * 1.5);
  return vivid(wall5(vec2(540. + 520. * d.x / fl, S.y * (.47 - .45 * el))), 1.35) * (1.1 - .3 * el) + vec3(.012, .012, .02);
}
vec3 bedAt(vec2 q, float lod){ // lod: 0 sharp to 1 soft
  vec2 m = clamp(q, vec2(0.), S);
  float off = length(q - m);
  vec3 c = wallSoft(m, lod);
  if (off > 0.) { c = mix(c, wall5(m), sat(off / 240.)); }
  // the wallpaper's own top and bottom edge carry the status bar and gesture pill: softened away while there is water
  float edge = max(1. - smoothstep(150., 230., m.y), smoothstep(2290., 2350., m.y)) * sat(uWater.y * 6.);
  if (edge > 0.) { c = mix(c, wall6(m), edge); }
  return c * mix(1., .38, sat(off / 1100.));
}
vec3 scene(vec2 p){
  vec3 d = normalize(uAt + p.x * uAcross + p.y * uDown - uEye);
  if (d.z > -.012) { return backdrop(vec3(d.xy, abs(d.z) + .004)); }
  float t = -uEye.z / d.z;
  for (int i = 0; i < 2; i++) { vec3 Y = uEye + t * d; t += (Y.z - height(Y.xy)) / (-d.z) * .9; }
  vec3 X = uEye + t * d;
  vec2 away = X.xy - THUMB;
  float r = max(length(away), 1e-3);
  vec3 sw = swell3(r);
  float rs = rest(X.xy);
  float hh = sw.x + rs;
  vec2 slope = sw.y * away / r + vec2(rest(X.xy + vec2(3., 0.)) - rs, rest(X.xy + vec2(0., 3.)) - rs) / 3.;
  vec3 N = normalize(vec3(-slope, 1.));
  float wetS = sat(uWater.y * 3.);
  // what floats: Home's own apps, widgets and words, on rafts of glass
  vec4 ic = icons0(X.xy);
  vec3 hv = normalize(LIGHT - d);
  float shade = clamp(1. + (dot(N, LIGHT) - LIGHT.z) * 1.3, .74, 1.22);
  vec3 lit = ic.rgb * shade + ic.a * pow(max(dot(N, hv), 0.), 60.) * .30;
  if (ic.a > .995) { return lit; }
  float fr = (.045 + .955 * pow(1. - max(dot(-d, N), 0.), 5.)) * wetS;
  // through the water to the bed
  vec3 rd = refract(d, N, 1. / 1.33);
  float depth = max(uWater.x + hh * uWater.y, 0.);
  float L = depth / max(-rd.z, .25);
  vec2 q = X.xy + rd.xy * L;
  vec3 bed = vivid(bedAt(q, sat(depth / 320.)), 1. + .3 * uWater.y);
  float sh = iconsSoft(q + vec2(.42, .52) * uWater.x * 1.15, sat(uWater.x / 200.)).a * smoothstep(0., 40., uWater.x);
  bed *= 1. - .62 * sh;
  // the swell gathers the light into bands that run out under everything
  float focus = 1. / clamp(1. + sw.z * (uWater.x + 60.) * 2.6, .58, 1.7);
  vec3 glow = vivid(wall5(q), 1.6) * 1.3 + vec3(.05, .10, .13);
  bed = bed * mix(1., focus, uWater.y) + glow * max(focus - 1., 0.) * .55 * uWater.y * (1. - .7 * sh);
  vec3 tr = exp(-L * vec3(.0030, .0011, .0008));
  vec3 deep = vivid(wall8(vec2(540., S.y * .62)), 1.2) * .22 + vec3(.0, .035, .05);
  bed = bed * tr + deep * (1. - tr.g) * .8;
  // the far glow in the water, brightest on the slopes that face you, and a soft road of it toward you
  vec3 R = reflect(d, N); R.z = abs(R.z) + .02;
  vec3 sky = backdrop(R);
  float spec = pow(max(dot(N, hv), 0.), 48.) * .22 * wetS;
  float facing = sat(dot(N.xy, -normalize(d.xy + vec2(1e-4))) * 3.2);
  vec3 col = mix(bed, sky, sat(fr + .55 * facing * facing * wetS)) + spec;
  float road = exp(-pow(R.x / max(length(R.xy), 1e-3) / .30, 2.)) * smoothstep(.25, .9, fr);
  col += vivid(sky, 1.5) * road * .5 * wetS;
  // far water goes into the haze
  float haze = (1. - exp(-max(length(X - uEye) - 3200., 0.) / 5200.)) * wetS;
  if (haze > .003) { col = mix(col, backdrop(vec3(d.xy, .02)), haze); }
  // the rafts' sides, and each piece lighting the water round it in its own colour
  vec2 p2 = X.xy + d.xy * (uWater.w / max(-d.z, .3));
  float a2 = icons1(p2).a;
  vec4 soft = icons4(p2);
  float side = a2 * (1. - ic.a) * sat(uWater.w / 6.) * smoothstep(.30, .62, soft.a);
  col = mix(col, vivid(soft.rgb / max(soft.a, .06), 1.2) * .5 + vec3(.03, .04, .06) + .25 * sky, side * .9);
  vec4 halo = icons4(X.xy);
  col += vivid(halo.rgb / max(halo.a, .08), 1.5) * halo.a * (1. - ic.a) * .42 * wetS;
  return col * (1. - ic.a) + lit;
}
vec3 lagoon(vec2 p){
  if (uWave.w >= 1.) { return home(p); }
  vec3 col = scene(p);
  // the status bar and the gesture pill stay where they are, lifted off the picture by how they differ from it
  float bar = max(1. - smoothstep(170., 200., p.y), smoothstep(2310., 2335., p.y));
  if (bar > 0.) { vec3 h = home(p); vec3 df = abs(h - wall3(p)); col = mix(col, h, bar * sat((max(df.r, max(df.g, df.b)) - .10) / .12)); }
  return mix(col, home(p), uWave.w);
}
"""
