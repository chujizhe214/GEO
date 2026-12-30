#version 300 es
precision highp float;

in vec2 p;
out vec4 color;
uniform vec2 pose;
uniform float night;
uniform vec2 highlight; // light position along the disk and pointer proximity
uniform vec3 glass; // half rim height, optical density, incident light offset

float beam(float d, float width) {
  float f = d / width;
  return exp(-f*f);
}

float surface(vec2 uv, float tilt, float density, float light) {
  float r2 = dot(uv, uv);
  float side = sqrt(1. - tilt*tilt);
  // The crown is a shallow paraboloid. Rotate its normal into camera space.
  vec2 slope = .83 * tilt * uv;
  vec3 n = normalize(vec3(slope.x, tilt*slope.y-side, side*slope.y+tilt));
  vec3 reflected = reflect(vec3(0.,0.,-1.), n);
  float fresnel = .04 + .96 * pow(1. - max(n.z,0.), 5.);
  float x = uv.x, y = uv.y;
  float u = x + .72*light - .12*y + .16*y*y;
  float edge = sqrt(r2);

  // Light through the stack darkens at the optical axis. The denser middle
  // lens picks up the full reflection of the opposite side of the studio.
  float axis = .86*u + .17*y + .18*light;
  float focus = beam(axis, .58) * beam(y+.02,1.18);
  float orbit = length(vec2((x-.10*y+.04*light)*1.18,.79*y));
  float sky = mix(.91 + .08*y, .13 + .06*y, night);
  float aperture = 1.-smoothstep(.42,1.02,orbit);
  float core = mix(.68,.085,focus*density);
  float base = mix(sky,core,density*aperture);
  base = mix(base,.12,(.15+.27*density)*beam(u+.4,.23));
  base = mix(base,.82,.36*beam(u-.35,.27));
  base = mix(base,.21,.38*beam(u-.08,.38)*beam(y+.56,.3));

  // Aperture edge, reflected window and a ghost of the lower rim.
  float sweep = reflected.y + .13*reflected.x - light*.075;
  float arc = x - .23*y + .15*y*y + light*.65;
  float depth = length(vec2(x+.022,y+.19-.44*light));
  base = mix(base,.96,.23*fresnel);
  base = mix(base,.26,.31*beam(depth-.93,.059));
  base = mix(base,1.,.45*beam(depth-.885,.011));
  base = mix(base,.88,.10*beam(depth-.85,.11));
  base = mix(base,.26,.31*beam(u+.7,.19));
  base = mix(base,1.,.34*beam(orbit-.85,.028));
  base = mix(base,1.,.74*beam(arc+.72,.085));
  base = mix(base,1.,.62*beam(arc+.79,.017));
  base = mix(base,.42,.41*beam(arc+.86,.035));
  float key = x + .24*y + .18*y*y + light;
  base = mix(base,1.,.86*beam(key-.68,.145)*beam(y+.25,.92));
  base = mix(base,1.,.67*beam(key-.56,.031));
  base = mix(base,.69,.47*beam(u-.84,.11));
  base = mix(base,.16,.46*beam(u-.79,.044));
  base += .22*beam(sweep-.59,.054)*beam(x-.16,.68);
  base += .24*density*beam(y-.66+.24*x,.29)*beam(u-.13,.44);
  base += .66*beam(y-.87+.10*x,.18)*beam(u-.08,.24) * (.23+.77*density);
  base += .17*beam(arc+.37,.031)*beam(y+.43,.46);
  base += .34*beam(u-.77,.022)*beam(y-.30,.27);
  base = mix(base,.16,.29*beam(key-.44,.16)*beam(y+.06,.82));
  base = mix(base,.17,.30*beam(edge-.921,.075));
  base = mix(base,.88,.39*beam(edge-.96,.019));
  base += .28*beam(edge-.976,.011);
  base = mix(base,.09,.58*beam(edge-.993,.006));
  float rim = beam(edge-.973,.029);
  base += .17*rim*(.48+.52*cos(17.*x+3.*light));
  return base;
}

float bevel(float x, float z, float density, float light) {
  // The cylindrical edge sees narrow, high contrast streaks from both sides.
  float a = asin(clamp(x,-1.,1.)) + light + .056*z + .011*sin(5.*z + x*9.);
  float bands = .5 + .5*cos(13.*a + .34*sin(31.*a));
  float b = mix(.14,.78,bands);
  b = mix(b,.025,.81*beam(a-.79,.18)+.79*beam(a+.59,.13));
  b = mix(b,.14,(.2+.65*density)*beam(x,.56));
  b += .54*beam(a-.23,.13);
  b += .83*(beam(a-.20,.043)+beam(a+.95,.075)+beam(a+.46,.03));
  b += .51*(beam(a-1.08,.03)+beam(a+1.24,.08));
  b += .58*beam(z-.09,.065);
  b -= .13*beam(z-.26,.085);
  b += .48*beam(z-.96,.085);
  b += .31*beam(a-.46,.018);
  b += .24*beam(a-1.33,.047);
  b += .28*beam(a+.93,.017);
  b += .17*beam(a+.27,.016);
  b = mix(b,.08,.33*beam(z-.85,.065));
  b += .46*beam(a+.71,.018);
  b = mix(b,.94,.22*beam(a+.41,.16));
  b = mix(b,.24,.44*beam(a+1.06,.026));
  return b;
}

void main() {
  if (glass.x == 0.) {
    float d = length(vec2(p.x,p.y*5.9));
    float shadow = mix(.12,.72,beam(d,.24));
    color = vec4(vec3(shadow),glass.z*(.19*beam(d,.59)+.23*beam(d,.205))*(1.-smoothstep(.67,1.,d)));
    return;
  }
  float tilt = pose.y;
  float halfBand = glass.x;
  float density = glass.y;
  float light = glass.z;
  float side = sqrt(1.-tilt*tilt);
  float y = p.y + halfBand;
  float radiusY = sqrt(max(0.,1.-p.x*p.x));
  float front = tilt*radiusY;
  float outside = length(vec2(p.x,max(0.,abs(p.y)-halfBand)/tilt)) - 1.;
  float aaY = max(.0001, fwidth(y-front));
  float aa = max(.0001,fwidth(outside));
  float coverage = 1. - smoothstep(-aa*.55,aa*.55,outside);
  if (coverage <= 0.) discard;

  // Intersect the view ray with the curved upper face, then its polished rim.
  float sag = .415 * tilt * side;
  float h = y + sag * radiusY*radiusY;
  float v = 2.*h / (tilt + sqrt(max(0., tilt*tilt + 4.*sag*h)));
  vec2 uv = vec2(p.x,clamp(v,-radiusY,radiusY));
  float top = surface(uv,tilt,density,light);
  float z = clamp((y-front)/(2.*halfBand),0.,1.);
  float wall = smoothstep(-.5*aaY,.5*aaY,y-front);
  float gleam = beam(y-front,.003+.35*aaY);
  float value = top;
  if (wall > 0.) value = mix(top,bevel(p.x,z,density,light),wall);
  value += gleam * .42;
  float spot = p.x - highlight.x;
  value += highlight.y * (
    .22 * beam(spot+.09*uv.y,.29) +
    .78 * beam(spot,.12) * beam(y-front,.036)
  );
  float opacity = mix(.57+.38*density,.98,max(wall,gleam));
  // Keep reflections white with a trace of cool silver in the midtones.
  float tone = clamp(value, 0., 1.);
  vec3 silver = vec3(tone) + vec3(-.055,0.,.075)*tone*(1.-tone);
  color = vec4(silver,opacity * coverage);
}
