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
    vec3 base = mix(vec3(0.025, 0.055, 0.12), vec3(0.09, 0.18, 0.27), uv.y);
    float a = exp(-5.0 * length((uv - vec2(0.15, 0.78)) * vec2(0.8, 1.2)));
    float b = exp(-4.5 * length((uv - vec2(0.98, 0.32)) * vec2(0.8, 1.1)));
    base += vec3(0.08, 0.52, 0.49) * a + vec3(0.28, 0.12, 0.40) * b;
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
