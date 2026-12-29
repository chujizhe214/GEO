#version 300 es
precision highp float;

in vec2 p;
out vec4 color;
uniform vec2 pose;
uniform float night;
uniform vec2 highlight; // light position along the disk and pointer proximity
uniform vec3 glass; // half rim height, blue density, incident light offset

float beam(float d, float width) {
  float f = d / width;
  return exp(-f*f);
}

vec3 surface(vec2 uv, float tilt, float blue, float light) {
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

  // Light passing through the stack gathers towards the blue optical axis.
  float axis = .86*u + .17*y + .18*light;
  float focus = beam(axis, .58) * beam(y+.02,1.18);
  float orbit = length(vec2((x-.10*y+.04*light)*1.18,.79*y));
  vec3 sky = mix(vec3(.96,.976,1.),vec3(.48,.64,.92),.26*(1.-y));
  vec3 base = mix(sky,vec3(.036,.10,.22),night);
  float aperture = 1.-smoothstep(.42,1.02,orbit);
  vec3 core = mix(vec3(.055,.43,1.),vec3(.006,.028,.435),focus*blue);
  base = mix(base,core,blue*aperture);
  base = mix(base,vec3(.06,.40,.95),(.17+.25*blue)*beam(u+.4,.23));
  base = mix(base,vec3(.22,.64,1.),.32*beam(u-.35,.27));
  base = mix(base,vec3(.04,.39,.98),.37*beam(u-.08,.38)*beam(y+.56,.3));

  // Aperture edge, reflected window and a ghost of the lower rim.
  float sweep = reflected.y + .13*reflected.x - light*.075;
  float arc = x - .23*y + .15*y*y + light*.65;
  float depth = length(vec2(x+.022,y+.19-.44*light));
  base = mix(base,vec3(.61,.78,.99),.23*fresnel);
  base = mix(base,vec3(.27,.42,.77),.31*beam(depth-.93,.059));
  base = mix(base,vec3(.75,.91,1.),.35*beam(depth-.885,.011));
  base = mix(base,vec3(.66,.87,1.),.10*beam(depth-.85,.11));
  base = mix(base,vec3(.30,.43,.72),.31*beam(u+.7,.19));
  base = mix(base,vec3(.73,.87,1.),.29*beam(orbit-.85,.028));
  base = mix(base,vec3(.98,.99,1.),.42*beam(arc+.72,.085));
  base = mix(base,vec3(.99,1.,1.),.39*beam(arc+.79,.017));
  base = mix(base,vec3(.70,.69,.94),.41*beam(arc+.86,.035));
  float key = x + .24*y + .18*y*y + light;
  base = mix(base,vec3(.94,.97,1.),.48*beam(key-.68,.145)*beam(y+.25,.92));
  base = mix(base,vec3(.85,.98,1.),.34*beam(key-.56,.031));
  base = mix(base,vec3(.69,.58,1.),.47*beam(u-.84,.11));
  base = mix(base,vec3(.26,.41,.72),.46*beam(u-.79,.044));
  base += vec3(.12,.22,.37)*beam(sweep-.59,.054)*beam(x-.16,.68);
  base += vec3(.04,.19,.29)*blue*beam(y-.66+.24*x,.29)*beam(u-.13,.44);
  base += vec3(.54,.79,.66)*beam(y-.87+.10*x,.18)*beam(u-.08,.24) * (.23+.77*blue);
  base += vec3(.08,.17,.32)*beam(arc+.37,.031)*beam(y+.43,.46);
  base += vec3(.24,.34,.45)*beam(u-.77,.022)*beam(y-.30,.27);
  base = mix(base,vec3(.025,.28,.82),.29*beam(key-.44,.16)*beam(y+.06,.82));
  base = mix(base,vec3(.17,.29,.57),.30*beam(edge-.921,.075));
  base = mix(base,vec3(.55,.73,1.),.39*beam(edge-.96,.019));
  base += vec3(.32,.28,.21)*beam(edge-.976,.011);
  base = mix(base,vec3(.025,.10,.34),.58*beam(edge-.993,.006));
  float rim = beam(edge-.973,.029);
  base += vec3(.19,.17,.13)*rim*(.48+.52*cos(17.*x+3.*light));
  return base;
}

vec3 bevel(float x, float z, float blue, float light) {
  // The cylindrical edge sees narrow, high contrast streaks from both sides.
  float a = asin(clamp(x,-1.,1.)) + light + .056*z + .011*sin(5.*z + x*9.);
  float bands = .5 + .5*cos(13.*a + .34*sin(31.*a));
  vec3 b = mix(vec3(.18,.26,.39),vec3(.59,.72,.92),bands);
  b = mix(b,vec3(.005,.035,.18),.81*beam(a-.79,.18)+.79*beam(a+.59,.13));
  b = mix(b,vec3(.026,.16,.97),(.2+.8*blue)*beam(x,.56));
  b += vec3(.22,.54,.56)*beam(a-.23,.13);
  b += vec3(.79,.83,.86)*(beam(a-.20,.043)+beam(a+.95,.075)+beam(a+.46,.03));
  b += vec3(.51,.39,.53)*(beam(a-1.08,.03)+beam(a+1.24,.08));
  b += vec3(.6,.58,.55)*beam(z-.09,.065);
  b -= vec3(.14,.13,.11)*beam(z-.26,.085);
  b += vec3(.39,.48,.51)*beam(z-.96,.085);
  b += vec3(.27,.31,.39)*beam(a-.46,.018);
  b += vec3(.33,.24,.27)*beam(a-1.33,.047);
  b += vec3(.40,.28,.18)*beam(a+.93,.017);
  b += vec3(.18,.17,.16)*beam(a+.27,.016);
  b = mix(b,vec3(.09,.14,.22),.33*beam(z-.85,.065));
  b += vec3(.41,.46,.50)*beam(a+.71,.018);
  b = mix(b,vec3(.78,.91,1.),.22*beam(a+.41,.16));
  b = mix(b,vec3(.24,.38,.75),.44*beam(a+1.06,.026));
  return b;
}

void main() {
  if (glass.x == 0.) {
    float d = length(vec2(p.x,p.y*5.9));
    vec3 base = mix(vec3(.19,.39,.73),vec3(.03,.31,.92),night);
    vec3 shadow = mix(base,vec3(.43,.95,1.),beam(d,.28));
    color = vec4(shadow,glass.z*(.33*beam(d,.59)+.43*beam(d,.205))*(1.-smoothstep(.67,1.,d)));
    return;
  }
  float tilt = pose.y;
  float halfBand = glass.x;
  float blue = glass.y;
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
  vec3 top = surface(uv,tilt,blue,light);
  float z = clamp((y-front)/(2.*halfBand),0.,1.);
  float wall = smoothstep(-.5*aaY,.5*aaY,y-front);
  float gleam = beam(y-front,.003+.35*aaY);
  vec3 col = top;
  if (wall > 0.) col = mix(top,bevel(p.x,z,blue,light),wall);
  col += gleam * vec3(.38,.41,.46);
  float spot = p.x - highlight.x;
  col += highlight.y * (
    vec3(.10,.21,.32) * beam(spot+.09*uv.y,.29) +
    vec3(.54,.78,.96) * beam(spot,.12) * beam(y-front,.036)
  );
  float opacity = mix(.57+.43*blue,.98,max(wall,gleam));
  color = vec4(col,opacity * coverage);
}
