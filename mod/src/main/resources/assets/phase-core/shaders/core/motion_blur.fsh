#version 150

// Motion blur: the frame just drawn with a share of the frames before it.

uniform sampler2D InSampler;
uniform sampler2D HistorySampler;

#ifdef PLAIN_UNIFORM
uniform float Keep;
#else
layout(std140) uniform MotionBlur {
    float Keep;
};
#endif

out vec4 fragColor;

void main() {
    ivec2 pixel = ivec2(gl_FragCoord.xy);
    vec4 now = texelFetch(InSampler, pixel, 0);
    vec3 before = texelFetch(HistorySampler, pixel, 0).rgb;
    // whole steps of a colour, always rounded towards the new frame: a picture that stands still becomes sharp again
    vec3 trail = trunc((before - now.rgb) * 255.0 * Keep) / 255.0;
    fragColor = vec4(now.rgb + trail, now.a);
}
