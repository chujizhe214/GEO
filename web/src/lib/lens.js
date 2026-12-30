import vertex from './lens.vert?raw'
import fragment from './lens.frag?raw'

// Geometry is in a 1136 × 1024 orthographic view, centered at (0, 0).
// Each row is [x, y, radius, roll, sin(elevation), half rim height, optical density].
const lenses = [
  [-96, -410, 147, -.296, .203, .031, .05],
  [-84, -319, 280, -.333, .172, .025, .15],
  [-62, -217, 371, -.346, .202, .029, .37],
  [ -8,  -82, 430, -.358, .260, .040, 1.0],
  [ 39,   73, 379, -.331, .236, .030, .44],
  [ 67,  193, 294, -.336, .182, .027, .16],
  [ 89,  288, 164, -.322, .187, .028, .06]
]

const PERIOD = 24000

// Project the pointer onto the sloping optical axis in illustration units.
function axisY(px, py) {
  return py*512 + px*568*.34
}

function lensPose(i, phase, pointerX, pointerY, hover, wave) {
  const [x,y,radius,angle,tilt,rim,density] = lenses[i]
  const k = i - 3
  const lift = Math.sin(3*phase - k*.76)
  const drift = Math.sin(2*phase + k*.84)
  const spacing = 5.7*Math.sin(2*phase) - 2.5*Math.cos(phase + .15*k)
  const bank = .039 * Math.sin(2*phase - k*.83) + .013 * Math.sin(5*phase + k)
  // Nearby layers catch more of the moving highlight. The small difference in
  // travel between the front and back layers gives the stack depth.
  const distance = (axisY(pointerX,pointerY) - y - .34*x) / 124
  const near = hover * Math.exp(-distance*distance - 1.2*pointerX*pointerX)
  const response = near + wave
  const roll = angle + bank + pointerX*(.071 - k*.006) + response*.017
  const elevation = tilt + .033*drift + .01*Math.sin(phase - k) + .039*pointerY + .018*response
  const size = radius*(1+.025*response)
  const cy = y + 16*lift + spacing*k + 4*Math.cos(4*phase+k) +
    pointerY*(14-k*3) + hover*(k+1)*4 - response*12
  // Ease away from the upper edge using the projected height, including the bevel.
  const c = Math.cos(roll)
  const top = -512 + 8 + size*(Math.hypot(Math.sin(roll), c*elevation) + c*rim)
  return {
    x: x + 14*drift + 7*lift + pointerX*(23 - k*10 + near*12),
    y: cy < top+16 ? top + 16*Math.exp((cy-top-16)/16) : cy,
    roll, tilt:elevation,
    light: .12*Math.sin(phase*3 + .76*k) + bank*1.48 - pointerX*.26 + k*.032 + .065*response,
    radius:size, rim, density, near
  }
}

export function createLensRenderer(canvas) {
  const gl = canvas.getContext('webgl2', { alpha: true, antialias: false, depth: false })
  if (!gl) return null
  const program = gl.createProgram()
  if (!program) return null
  for (const [type, source] of [[gl.VERTEX_SHADER, vertex], [gl.FRAGMENT_SHADER, fragment]]) {
    const shader = gl.createShader(type)
    if (!shader) {
      gl.deleteProgram(program)
      return null
    }
    gl.shaderSource(shader, source)
    gl.compileShader(shader)
    gl.attachShader(program, shader)
    gl.deleteShader(shader)
    if (!gl.getShaderParameter(shader,gl.COMPILE_STATUS)) {
      console.error(gl.getShaderInfoLog(shader))
      gl.deleteProgram(program)
      return null
    }
  }
  gl.linkProgram(program)
  if (!gl.getProgramParameter(program, gl.LINK_STATUS)) {
    console.error(gl.getProgramInfoLog(program))
    gl.deleteProgram(program)
    return null
  }
  const disk = gl.getUniformLocation(program,'disk')
  const pose = gl.getUniformLocation(program,'pose')
  const glass = gl.getUniformLocation(program,'glass')
  const night = gl.getUniformLocation(program,'night')
  const highlight = gl.getUniformLocation(program,'highlight')
  gl.useProgram(program)
  gl.clearColor(0,0,0,0)
  gl.enable(gl.BLEND)
  gl.blendFuncSeparate(gl.SRC_ALPHA,gl.ONE_MINUS_SRC_ALPHA,gl.ONE,gl.ONE_MINUS_SRC_ALPHA)

  let rippleStart = -Infinity, rippleY = 0
  function ripple(elapsed, px, py) {
    rippleStart = elapsed
    rippleY = axisY(px,py)
  }

  function render(elapsed, px = 0, py = 0, dark = false, hover = 0) {
    const phase = (elapsed % PERIOD) / PERIOD * Math.PI * 2
    const layer = i => {
      const [x,y] = lenses[i]
      const t = (elapsed-rippleStart - Math.abs(rippleY - y - .34*x)*.59) / 840
      const wave = t > 0 && t < 1 ? Math.sin(t*Math.PI*2)*(1-t)**2*1.65 : 0
      return lensPose(i, phase, px, py, hover, wave)
    }
    gl.viewport(0,0,canvas.width,canvas.height)
    gl.clear(gl.COLOR_BUFFER_BIT)
    gl.uniform1f(night,dark ? 1 : 0)
    // Ground reflection expands and dims as the bottom element rises.
    const last = lenses.length - 1
    const base = layer(last)
    const height = (lenses[last][1] - base.y) / 32
    gl.uniform3f(disk, (base.x - lenses[last][0]) * .56, 416, 480 + height*25)
    gl.uniform2f(pose,0,0)
    gl.uniform3f(glass,0,0,.98 - height*.21)
    gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4)

    // Composite from the lowest lens up to retain the transmitted color.
    for (let i = last; i >= 0; i--) {
      const lens = i === last ? base : layer(i)
      const dx = px*568 - lens.x, dy = py*512 - lens.y
      const localX = (dx*Math.cos(lens.roll) + dy*Math.sin(lens.roll))/lens.radius
      gl.uniform2f(highlight,localX,lens.near)
      gl.uniform3f(disk,lens.x,lens.y,lens.radius)
      gl.uniform2f(pose,lens.roll,lens.tilt)
      gl.uniform3f(glass,lens.rim,lens.density,lens.light)
      gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4)
    }
  }
  function dispose() {
    gl.useProgram(null)
    gl.deleteProgram(program)
  }
  return { render, ripple, dispose }
}
