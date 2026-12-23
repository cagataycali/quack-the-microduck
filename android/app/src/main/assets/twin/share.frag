#version 300 es
precision highp float;
// How much of the room each finish mirrors (one row each), from edge on at the left to straight at it on the right:
// the part that takes the surface's own colour, and the part that stays white. Drawn once.
uniform float uRough;
uniform float uWide;
out vec4 oColor;
void main() {
    float nv = max(0.002, (gl_FragCoord.x - 0.5) / (uWide - 1.0)), a = uRough * uRough, k = a * 0.5;
    vec3 v = vec3(sqrt(1.0 - nv * nv), 0, nv);
    vec2 sum = vec2(0);
    for (int i = 0; i < 512; i++) {
        float x = (float(i) + 0.5) / 512.0, turn = 2.39996323 * float(i), c = sqrt((1.0 - x) / (1.0 + (a * a - 1.0) * x)), s = sqrt(1.0 - c * c);
        vec3 h = vec3(s * cos(turn), s * sin(turn), c);
        float vh = max(dot(v, h), 0.0), nl = 2.0 * vh * h.z - nv;
        if (nl <= 0.0) continue;
        float see = nl / (nl * (1.0 - k) + k) * nv / (nv * (1.0 - k) + k) * vh / (h.z * nv), far = pow(1.0 - vh, 5.0);
        sum += see * vec2(1.0 - far, far);
    }
    oColor = vec4(min(sum / 512.0, 1.0), 0, 1);
}
