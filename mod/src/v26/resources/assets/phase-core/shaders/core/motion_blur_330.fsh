#version 330

// Motion blur as in motion_blur.fsh, written the way the game's newer renderer wants its shaders.

uniform sampler2D InSampler;
uniform sampler2D HistorySampler;

layout(std140) uniform MotionBlur {
    float Keep;
};

layout(location = 0) out vec4 fragColor;

void main() {
    ivec2 pixel = ivec2(gl_FragCoord.xy);
    vec4 now = texelFetch(InSampler, pixel, 0);
    vec3 before = texelFetch(HistorySampler, pixel, 0).rgb;
    // whole steps of a colour, always rounded towards the new frame: a picture that stands still becomes sharp again
    vec3 trail = trunc((before - now.rgb) * 255.0 * Keep) / 255.0;
    fragColor = vec4(now.rgb + trail, now.a);
}
