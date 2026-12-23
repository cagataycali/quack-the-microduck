#version 300 es
precision highp float;
uniform mat4 uCamera, uSunView;
uniform vec4 uSpot;                     // Where on the floor, how high above it, and half its size.
out vec2 vAt;
out vec3 vShade;
void main() {
    vAt = vec2(gl_VertexID & 1, gl_VertexID >> 1) * 2.0 - 1.0;
    vec4 p = vec4(uSpot.xy + vAt * uSpot.w, uSpot.z, 1);
    vAt *= uSpot.w;
    vShade = (uSunView * p).xyz * 0.5 + 0.5;
    gl_Position = uCamera * p;
}
