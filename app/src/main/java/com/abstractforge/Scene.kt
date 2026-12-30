package com.abstractforge

import android.opengl.GLES30 as GL

private const val VERTEX = """#version 310 es
void main() {
  vec2 p = vec2((gl_VertexID << 1) & 2, gl_VertexID & 2);
  gl_Position = vec4(p * 2.0 - 1.0, 0.0, 1.0);
}"""

private const val FRAGMENT = """#version 310 es
precision highp float;
uniform vec2 uRes;
uniform float uT, uI;
uniform int uMode;
uniform vec3 uC[4];
uniform vec4 uF; // frequency, flow, speed, beat
uniform vec4 uS; // symmetry, offset, grain, vignette
out vec4 o;
vec3 pal(float t) { return uC[0] + uC[1] * cos(6.28318 * (uC[2] * t + uC[3])); }
float hash(vec2 p) { return fract(sin(dot(p, vec2(12.9898, 78.233))) * 43758.5453); }
mat2 rot(float a) { return mat2(cos(a), sin(a), -sin(a), cos(a)); }

vec3 fluid(vec2 p, float t) {
  for (int i = 1; i < 6; i++) {
    float k = float(i);
    p += (0.25 + 0.45 * uI) / k * sin(k * uF.x * p.yx + t * uF.y + uS.y + k);
  }
  return pal(length(p) * 0.6 + t * 0.08) * (0.65 + 0.35 * sin(p.x * 3.0 + p.y * 2.0));
}
float map(vec3 p, float t) {
  p.xy *= rot(p.z * 0.12 * uI + t * 0.15);
  vec3 q = mod(p, 3.0) - 1.5;
  return length(q) - 0.65 - 0.2 * uI * sin(uF.x * q.x * 3.0 + t) * sin(4.0 * q.y) * sin(4.0 * q.z);
}
vec3 march(vec2 p, float t) {
  vec3 ro = vec3(1.5 + 0.3 * sin(t * 0.3), 1.5, t), rd = normalize(vec3(p, 1.3));
  float d = 0.0, glow = 0.0;
  for (int i = 0; i < 56; i++) {
    float h = map(ro + rd * d, t);
    glow += 0.012 / (1.0 + h * h * 20.0);
    if (h < 0.002 || d > 30.0) break;
    d += h * 0.6;
  }
  return pal(d * 0.07 + uS.y) * (exp(-d * 0.09) + glow);
}
vec3 swarm(vec2 p, float t) {
  vec3 c = pal(uS.y) * 0.04;
  int n = 50 + int(uI * 90.0);
  for (int i = 0; i < n; i++) {
    float k = float(i);
    float a = hash(vec2(k, uS.y)), b = hash(vec2(uS.y, k));
    vec2 q = vec2(sin(t * (0.2 + a) + b * 6.283), cos(t * (0.2 + b) + a * 6.283));
    q = rot(t * 0.1 + k * 0.01) * q * (0.2 + a);
    c += pal(a + t * 0.03) * 0.0025 / (length(p - q) + 0.004);
  }
  return c;
}
vec3 kaleido(vec2 p, float t) {
  float seg = 6.28318 / uS.x;
  float a = abs(mod(atan(p.y, p.x) + t * 0.1, seg) - seg * 0.5);
  p = length(p) * vec2(cos(a), sin(a));
  vec2 z = p;
  vec3 c = vec3(0.0);
  for (int i = 0; i < 5; i++) {
    z = fract(z * (1.3 + 0.4 * uI)) - 0.5;
    float d = length(z) * exp(-length(p));
    d = abs(sin(d * uF.x * 3.0 + t) / 8.0);
    c += pal(length(p) + float(i) * 0.3 + t * 0.1) * pow(0.012 / max(d, 0.001), 1.2);
  }
  return c;
}
void main() {
  vec2 p = (2.0 * gl_FragCoord.xy - uRes) / min(uRes.x, uRes.y);
  float t = uT * uF.z;
  p += 0.08 * uI * vec2(sin(t * 0.23), cos(t * 0.31));
  p *= 1.0 - 0.04 * uI * pow(0.5 + 0.5 * sin(6.28318 * uF.w * uT), 3.0);
  vec3 c = uMode == 1 ? fluid(p, t) : uMode == 2 ? march(p, t) : uMode == 3 ? swarm(p, t) : kaleido(p, t);
  vec2 uv = gl_FragCoord.xy / uRes - 0.5;
  c *= 1.0 - uS.w * dot(uv, uv) * 2.0;
  c += uS.z * (hash(gl_FragCoord.xy + fract(uT) * 100.0) - 0.5);
  o = vec4(clamp(c, 0.0, 1.0), 1.0);
}"""

/** Must be created and used on a thread with a current GL context. */
class Scene {
    private val program = GL.glCreateProgram()
    init {
        for ((type, src) in listOf(GL.GL_VERTEX_SHADER to VERTEX, GL.GL_FRAGMENT_SHADER to FRAGMENT)) {
            val s = GL.glCreateShader(type)
            GL.glShaderSource(s, src)
            GL.glCompileShader(s)
            val ok = IntArray(1)
            GL.glGetShaderiv(s, GL.GL_COMPILE_STATUS, ok, 0)
            check(ok[0] != 0) { "Shader error: " + GL.glGetShaderInfoLog(s) }
            GL.glAttachShader(program, s)
        }
        GL.glLinkProgram(program)
        val ok = IntArray(1)
        GL.glGetProgramiv(program, GL.GL_LINK_STATUS, ok, 0)
        check(ok[0] != 0) { "Link error: " + GL.glGetProgramInfoLog(program) }
    }
    private fun loc(n: String) = GL.glGetUniformLocation(program, n)

    fun draw(p: Params, w: Int, h: Int, t: Float) {
        GL.glViewport(0, 0, w, h)
        GL.glUseProgram(program)
        GL.glUniform2f(loc("uRes"), w.toFloat(), h.toFloat())
        GL.glUniform1f(loc("uT"), t)
        GL.glUniform1f(loc("uI"), p.intensity)
        GL.glUniform1i(loc("uMode"), p.mode)
        GL.glUniform3fv(loc("uC"), 4, p.palette, 0)
        GL.glUniform4f(loc("uF"), p.freq, p.flow, p.speed, p.beat)
        GL.glUniform4f(loc("uS"), p.sym, p.offset, p.grain, p.vignette)
        GL.glDrawArrays(GL.GL_TRIANGLES, 0, 3)
    }
}
