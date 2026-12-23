#version 300 es
precision highp float;
layout(location = 0) in vec3 aPlace;
layout(location = 2) in vec4 aPaint;
uniform mat4 uSunView;
uniform vec4 uBones[48];
void main() {
    int bone = (int(aPaint.a * 255.0 + 0.5) >> 2) * 3;
    vec4 p = vec4(aPlace, 1);
    gl_Position = uSunView * vec4(dot(uBones[bone], p), dot(uBones[bone + 1], p), dot(uBones[bone + 2], p), 1);
}
