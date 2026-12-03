#version 330

uniform sampler2D MainSampler;
uniform sampler2D PrevSampler;

layout(std140) uniform AccumulationUniforms {
    float blendFactor;
    int   hasPrevious;
    int   padding1;
    int   padding2;
};

in vec2 texCoord;
layout(location = 0) out vec4 fragColor;
#ifdef COPY_OUTPUT
layout(location = 1) out vec4 outputColor;
#endif

void main() {
    vec3 curr = texture(MainSampler, texCoord).rgb;
    vec3 prev = hasPrevious != 0 ? texture(PrevSampler, texCoord).rgb : curr;
    vec3 currLinear = curr * curr;
    vec3 prevLinear = prev * prev;

    vec3 blended = mix(currLinear, prevLinear, blendFactor);
    fragColor = vec4(sqrt(blended), 1.0);
#ifdef COPY_OUTPUT
    outputColor = fragColor;
#endif
}