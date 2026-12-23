uniform float uCoded;                   // 1 when the picture itself cannot turn light into screen colours.
vec3 finish(vec3 c) {
    c = clamp(c, 0.0, 1.0);
    return uCoded > 0.5 ? mix(c * 12.92, 1.055 * pow(c, vec3(1.0 / 2.4)) - 0.055, step(0.0031308, c)) : c;
}
