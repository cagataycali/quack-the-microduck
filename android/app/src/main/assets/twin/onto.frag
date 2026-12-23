#version 300 es
// Puts a finished picture on the window, point by point.
precision highp float;
uniform highp sampler2D uPicture;
out vec4 color;
#include end
void main() {
    vec4 c = texelFetch(uPicture, ivec2(gl_FragCoord.xy), 0);
    color = vec4(finish(c.rgb), c.a);
}
