#version 300 es
precision highp float;
// The white room around the duck: a large soft light above and two windows. This draws one side of a cube that says how
// much of that room each surface reflects, blurred as much as the surface is rough. Drawn once.
uniform mat3 uSide;
uniform float uRough;   // Below zero: light that arrives from everywhere, for the colour under the shine.
uniform int uTries;
in vec2 vAt;
out vec4 oColor;
const float PI = 3.14159265;

vec3 linear(vec3 c) { return mix(c / 12.92, pow((c + 0.055) / 1.055, vec3(2.4)), step(0.04045, c)); }
float soft(float x) { float q = x * x; return sign(x) * sqrt(1.0 - exp(-q * (1.27324 + 0.14 * q) / (1.0 + 0.14 * q))); }
// A lamp with a glow around it. `box` is its left, bottom, right and top in the picture of the room.
float lamp(vec2 at, vec4 box) {
    vec2 a = (at - box.xy) / 16.3, b = (at - box.zw) / 16.3;
    float glow = 0.25 * (soft(a.x) - soft(b.x)) * (soft(a.y) - soft(b.y));
    vec2 inside = clamp(at - box.xy + 0.5, 0.0, 1.0) * clamp(box.zw - at + 0.5, 0.0, 1.0);
    return 1.0 - (1.0 - glow) * (1.0 - inside.x * inside.y);
}
vec3 room(vec3 d) {
    vec2 at = vec2(fract(0.25 - atan(d.x, -d.y) / (2.0 * PI)) * 512.0, (1.0 - acos(clamp(d.z, -1.0, 1.0)) / PI) * 256.0);
    float up = at.y / 256.0;
    vec3 wall = mix(vec3(0.561, 0.604, 0.573), vec3(0.702, 0.733, 0.706), clamp(up / 0.46, 0.0, 1.0));
    wall = mix(wall, vec3(0.788, 0.804, 0.784), clamp((up - 0.46) / 0.09, 0.0, 1.0));
    wall = mix(wall, vec3(0.957, 0.949, 0.925), clamp((up - 0.55) / 0.45, 0.0, 1.0));
    float dark = (1.0 - lamp(at, vec4(60, 190, 210, 240))) * (1.0 - lamp(at, vec4(300, 150, 346, 226))) * (1.0 - lamp(at, vec4(420, 140, 450, 230)));
    return linear(mix(vec3(1), wall, dark));
}
void main() {
    vec3 n = normalize(uSide * vec3(vAt * 2.0 - 1.0, 1.0));
    vec3 side = normalize(cross(abs(n.z) < 0.9 ? vec3(0, 0, 1) : vec3(1, 0, 0), n)), up = cross(n, side);
    vec3 sum = vec3(0);
    float weight = 0.0, a = uRough * uRough;
    for (int i = 0; i < uTries; i++) {
        float x = (float(i) + 0.5) / float(uTries), turn = 2.39996323 * float(i);
        float c = uRough < 0.0 ? sqrt(1.0 - x) : sqrt((1.0 - x) / (1.0 + (a * a - 1.0) * x)), s = sqrt(1.0 - c * c);
        vec3 h = s * cos(turn) * side + s * sin(turn) * up + c * n;
        vec3 l = uRough < 0.0 ? h : 2.0 * c * h - n;
        float w = uRough < 0.0 ? 1.0 : max(dot(n, l), 0.0);
        sum += room(l) * w; weight += w;
    }
    oColor = vec4(sum / weight, 1);
}
