#version 300 es
precision highp float;
precision highp samplerCube;
uniform samplerCube uStudio;            // Its levels hold the room as each finish mirrors it; the last one is its soft light.
uniform sampler2D uShare;               // How much of it each finish mirrors, seen from every angle.
uniform vec3 uEye, uSun, uSunLight, uRim, uRimLight;
uniform vec4 uDark;                     // The colour of the sun's shadow and how strong it is.
uniform float uGlow;                    // How bright the room is.
uniform float uFade;                    // Below 1 for a duck that is away: all of it is dimmer, its shine too.
in vec3 vPlace, vNormal, vColor, vShade;
flat in vec4 vStuff;
out vec4 oColor;
#include shade
// What a light that comes from `l` adds: its colour on the surface and its shine.
vec3 lit(vec3 l, vec3 n, vec3 v, float nv, vec3 soft, vec3 f0, float a2) {
    float nl = dot(n, l);
    if (nl <= 0.0) return vec3(0);
    vec3 h = normalize(l + v);
    float nh = max(dot(n, h), 0.0), vh = max(dot(v, h), 0.0), k = 1.0 - vh, k2 = k * k;
    float d = nh * nh * (a2 - 1.0) + 1.0;
    float spread = a2 / (d * d), see = 0.5 / (nl * sqrt(nv * nv * (1.0 - a2) + a2) + nv * sqrt(nl * nl * (1.0 - a2) + a2));
    return nl * (soft + spread * see * (f0 + (1.0 - f0) * k2 * k2 * k));
}
#include end
void main() {
    vec3 n = normalize(vNormal), v = normalize(uEye - vPlace);
    float nv = max(abs(dot(n, v)), 0.001), rough = vStuff.x, metal = vStuff.y, a = rough * rough;
    vec3 f0 = mix(vec3(0.04), vColor, metal), soft = vColor * (1.0 - metal);
    vec2 share = texture(uShare, vec2((nv * 63.0 + 0.5) / 64.0, vStuff.w)).rg;
    // Rough surfaces swallow a little of the light from everywhere.
    vec3 color = uGlow * (soft * (1.0 - 0.23 * pow(rough, 1.56)) * textureLod(uStudio, n, 4.0).rgb + textureLod(uStudio, reflect(-v, n), vStuff.z).rgb * (f0 * share.x + share.y));
    vec3 sun = dot(n, uSun) > 0.0 ? mix(vec3(1), uDark.rgb, uDark.a * shade(vShade)) : vec3(0);
    color += uSunLight * sun * lit(uSun, n, v, nv, soft, f0, a * a) + uRimLight * lit(uRim, n, v, nv, soft, f0, a * a);
    oColor = vec4(finish(color * uFade), 1);
}
