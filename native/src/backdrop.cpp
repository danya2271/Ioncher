#include <GLES3/gl3.h>
#include <jni.h>

namespace {
const char* vertex_source = R"(#version 300 es
precision highp float;
out vec2 uv;
void main() {
    vec2 p = vec2(float((gl_VertexID << 1) & 2), float(gl_VertexID & 2));
    uv = p;
    gl_Position = vec4(p * 2.0 - 1.0, 0.0, 1.0);
})";
const char* fragment_source = R"(#version 300 es
precision highp float;
in vec2 uv;
out vec4 color;
void main() {
    // Original layered silk wallpaper. Static rendering keeps idle GPU use low.
    vec2 p = uv;
    vec3 base = mix(vec3(0.12, 0.16, 0.38), vec3(0.37, 0.46, 0.77), p.y);
    float sweep = p.y - 0.17 - 0.35 * sin(p.x * 2.6 + 0.25);
    float ribbon = exp(-19.0 * sweep * sweep);
    base = mix(base, vec3(0.65, 0.64, 0.91), ribbon * 0.7);
    float coral = exp(-3.8 * dot((p - vec2(1.08, 0.65)) * vec2(1.0, 1.2),
                               (p - vec2(1.08, 0.65)) * vec2(1.0, 1.2)));
    base = mix(base, vec3(0.99, 0.62, 0.57), coral * 0.88);
    float edge = p.x + 0.3 * sin(p.y * 3.6) - 0.13;
    base = mix(base, vec3(0.23, 0.33, 0.66), (1.0 - smoothstep(-0.15, 0.06, edge)) * 0.8);
    float foldDistance = p.x - 0.30 + 0.17 * sin(p.y * 3.5);
    float fold = exp(-80.0 * foldDistance * foldDistance);
    base += vec3(0.19, 0.21, 0.31) * fold * 0.5;
    base *= 0.86 + 0.14 * p.y;
    color = vec4(base, 1.0);
})";
GLuint shader(GLenum kind, const char* source) {
    GLuint id = glCreateShader(kind);
    glShaderSource(id, 1, &source, nullptr);
    glCompileShader(id);
    GLint ok = 0;
    glGetShaderiv(id, GL_COMPILE_STATUS, &ok);
    if (!ok) { glDeleteShader(id); return 0; }
    return id;
}
}
extern "C" JNIEXPORT jint JNICALL
Java_dev_ioncher_launcher_ui_NativeBackdrop_createProgram(JNIEnv*, jobject) {
    const GLuint v = shader(GL_VERTEX_SHADER, vertex_source);
    const GLuint f = shader(GL_FRAGMENT_SHADER, fragment_source);
    if (!v || !f) { if (v) glDeleteShader(v); if (f) glDeleteShader(f); return 0; }
    GLuint program = glCreateProgram();
    glAttachShader(program, v); glAttachShader(program, f); glLinkProgram(program);
    glDeleteShader(v); glDeleteShader(f);
    GLint ok = 0; glGetProgramiv(program, GL_LINK_STATUS, &ok);
    if (!ok) { glDeleteProgram(program); return 0; }
    return static_cast<jint>(program);
}
extern "C" JNIEXPORT void JNICALL
Java_dev_ioncher_launcher_ui_NativeBackdrop_draw(JNIEnv*, jobject, jint program, jint w, jint h) {
    glViewport(0, 0, w, h);
    glClearColor(0.03f, 0.08f, 0.13f, 1.0f);
    glClear(GL_COLOR_BUFFER_BIT);
    if (!program) return;
    glUseProgram(static_cast<GLuint>(program));
    glDrawArrays(GL_TRIANGLES, 0, 3);
}
