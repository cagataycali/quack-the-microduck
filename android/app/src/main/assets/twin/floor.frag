#version 300 es
precision highp float;
uniform vec4 uDark;
uniform vec4 uBack;                     // What lies behind the floor. With it mixed in here, light adds up right on every chip.
uniform vec2 uSlide;                    // How far the duck has walked: the dots go by under it.
uniform vec4 uLayers;                   // How strong the glow, the dots and the spot under the feet are, and how wide the glow is.
in vec2 vAt;
in vec3 vShade;
out vec4 oColor;
#include shade
#include end
void over(inout vec4 under, vec3 color, float alpha) { under = vec4(color * alpha + under.rgb * (1.0 - alpha), alpha + under.a * (1.0 - alpha)); }
void main() {
    float far = length(vAt);
    vec4 c = uBack;
    float r = far / uLayers.w;
    over(c, vec3(0.521, 0.807, 0.624), uLayers.x * (r < 0.4 ? mix(1.0, 0.42, r / 0.4) : 0.42 * max(0.0, (1.0 - r) / 0.6)));
    over(c, uDark.rgb, uDark.a * shade(vShade));
    vec2 cell = (fract((vAt + uSlide) / 0.1) - 0.5) * 0.1;
    float edge = max(length(fwidth(vAt)), 0.0002);
    over(c, vec3(0.20, 0.30, 0.24), uLayers.y * (1.0 - smoothstep(0.0022 - edge * 0.5, 0.0022 + edge, length(cell))) * (1.0 - smoothstep(0.12, 1.0, far)));
    r = far / 0.145;
    over(c, vec3(0.0037, 0.0070, 0.0044), uLayers.z * (r < 0.35 ? mix(0.75, 0.42, r / 0.35) : r < 0.7 ? mix(0.42, 0.1, (r - 0.35) / 0.35) : 0.1 * max(0.0, (1.0 - r) / 0.3)));
    // The colour is already weighted by how much it covers.
    oColor = vec4(c.a > 0.0 ? finish(c.rgb / c.a) * c.a : vec3(0), c.a);
}
