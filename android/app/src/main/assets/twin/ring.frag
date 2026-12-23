#version 300 es
precision highp float;
uniform vec4 uInk;
uniform vec2 uRadii;                    // Inner and outer; the inner one of a dot is below zero.
in vec2 vAt;
out vec4 oColor;
#include end
void main() {
    float r = length(vAt), edge = max(fwidth(r), 0.00001);
    float a = uInk.a * clamp((uRadii.y - r) / edge + 0.5, 0.0, 1.0) * clamp((r - uRadii.x) / edge + 0.5, 0.0, 1.0);
    oColor = vec4(finish(uInk.rgb) * a, a);
}
