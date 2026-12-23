uniform highp sampler2DShadow uShadow;
uniform float uSoft;                    // How far the edge of a shadow reaches, as a part of the shadow picture.
// 0 in the light, 1 in full shadow.
float shade(vec3 at) {
    if (any(greaterThan(abs(at - 0.5), vec3(0.495)))) return 0.0;
    float lit = 0.0;
    for (int i = 0; i < 12; i++) {
        float r = sqrt((float(i) + 0.5) / 12.0) * uSoft, turn = 2.39996323 * float(i);
        lit += texture(uShadow, vec3(at.xy + r * vec2(cos(turn), sin(turn)), at.z));
    }
    return 1.0 - lit / 12.0;
}
