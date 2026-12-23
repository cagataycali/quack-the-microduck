#version 300 es
precision highp float;
layout(location = 0) in vec3 aPlace;
layout(location = 1) in vec3 aNormal;
layout(location = 2) in vec4 aPaint;    // The root of the colour, for finer dark tones, and which bone and finish.
uniform mat4 uCamera, uSunView;
uniform vec4 uBones[48];                // Three rows for each bone.
uniform vec3 uTint[4];                  // For shell, painted, metal and glass.
out vec3 vPlace, vNormal, vColor, vShade;
flat out vec4 vStuff;                   // Roughness, how much of a metal it is, its picture of the room and its row in uShare.
void main() {
    int what = int(aPaint.a * 255.0 + 0.5), finish = what & 3, bone = (what >> 2) * 3;
    vec4 p = vec4(aPlace, 1);
    vPlace = vec3(dot(uBones[bone], p), dot(uBones[bone + 1], p), dot(uBones[bone + 2], p));
    vNormal = vec3(dot(uBones[bone].xyz, aNormal), dot(uBones[bone + 1].xyz, aNormal), dot(uBones[bone + 2].xyz, aNormal));
    vColor = aPaint.rgb * aPaint.rgb * uTint[finish];
    vStuff = finish == 0 ? vec4(0.40, 0.0, 2.0, 0.125) : finish == 1 ? vec4(0.46, 0.0, 3.0, 0.375) : finish == 2 ? vec4(0.30, 0.75, 1.0, 0.625) : vec4(0.08, 0.1, 0.0, 0.875);
    // A step out along the normal keeps a surface out of its own shadow.
    vShade = (uSunView * vec4(vPlace + normalize(vNormal) * 0.0008, 1)).xyz * 0.5 + 0.5;
    gl_Position = uCamera * vec4(vPlace, 1);
}
