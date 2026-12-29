#version 300 es
precision highp float;

uniform vec3 disk;      // center (x, y) and radius in illustration units
uniform vec2 pose;      // roll and sine of elevation
out vec2 p;

void main() {
  // Orthographic bounds of a circular lens, including its bevel.
  p = vec2((gl_VertexID & 1) == 0 ? -1.02 : 1.02, gl_VertexID < 2 ? -.43 : .43);
  float c = cos(pose.x), s = sin(pose.x);
  vec2 point = disk.xy + mat2(c, s, -s, c) * (p * disk.z);
  gl_Position = vec4(point / vec2(568., -512.), 0., 1.);
}
