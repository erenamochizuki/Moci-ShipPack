#version 120
// WP636, expressed in the local coordinates of the gun, ray and contact.
varying vec2 uv;
varying float opacity;
uniform int uMode;
uniform vec2 uSize;
uniform float uTime;
uniform float uSeed;
uniform float uChargeTime;
uniform bool uCharging;
uniform float uLevel;
uniform float uPulse;
uniform float uShield;
uniform float uRelease;
uniform float uContactDepth;

const vec3 ice = vec3(0.24, 0.61, 1.0);
const vec3 lilac = vec3(0.46, 0.36, 0.96);

float hash(float n) {
    return fract(sin(mod(n, 251.0) * 53.137) * 4375.851);
}

float noise(float n) {
    float f = fract(n);
    return mix(hash(floor(n)), hash(floor(n) + 1.0), f*f*(3.0-2.0*f)) - 0.5;
}

// Smooth, irregular branches drifting downrange. z is in world units so
// the lightning keeps its scale when a shield intercepts the ray at close range.
float streamer(float y, float z, float seed, float radius, float side) {
    float motion = z * 0.012 - uTime * 18.0 + seed;
    float fold = 0.21 * sin(motion) + 0.24 * noise(motion * 1.7)
               + 0.15 * noise(motion * 5.1) + 0.05 * noise(motion * 13.0);
    float path = side * radius * (1.12 + fold);
    float dist = abs(y - path);
    float lineWidth = 0.85 + 0.010 * radius;
    float line = 1.0 - smoothstep(0.0, lineWidth + max(fwidth(y)*0.75, 0.45), dist);
    float bloom = exp(-dist / (lineWidth * 3.5));
    float broken = smoothstep(-0.32, 0.22, noise(motion * 0.72 + seed));
    return (line * 1.1 + bloom * 0.37) * (0.18 + 0.82 * broken);
}

vec3 wave() {
    float z = uv.x * uSize.x;
    float y = (uv.y - 0.5) * uSize.y;
    // Finite aperture matching the charged globe, followed by a fast bow flare
    // and a slower downrange expansion. Distances are in combat world units.
    float taper = 33.0 + 25.0*(1.0-exp(-pow(z/148.0,1.55))) + 0.0205*z;
    // Close the beam aperture while retaining peak radiance in the surviving filament.
    float radius = max(taper*pow(uLevel,1.10), max(0.85,1.2*fwidth(y)));
    float advect = z * 0.015 - uTime * 26.0;
    float r = abs(y) / max(1.0, radius);
    float billow = 0.13 * noise(advect*0.68) + 0.055 * sin(advect*1.65 + 4.0*y/max(radius,1.0));
    float edge = r + billow;
    float white = 1.0 - smoothstep(0.77, 1.05, edge);
    float silk = 0.5 + 0.5 * sin(y/max(radius,1.0)*19.0 + 1.6*sin(advect*0.6) + 2.9*noise(advect));
    float skin = (1.0-smoothstep(0.84, 1.21, edge)) * (0.52 + 0.38*silk);
    float mist = exp(-2.25 * edge*edge);
    float crossRay = y/max(radius,1.0);
    float scroll = advect*0.48;
    float crease = abs(sin(7.8*crossRay + 1.05*sin(scroll) + 0.87*noise(2.4*scroll)));
    float fold = (1.0 - smoothstep(0.06,0.40,crease)) * smoothstep(0.14,0.65,r);
    vec3 hot = mix(vec3(1.18,1.15,1.18),vec3(0.53,0.80,1.04),fold);
    vec3 color = hot*white + mix(lilac,ice,silk)*skin*(0.65-0.35*fold) + ice*mist*0.21;
    // Faint sheets flank the white body and break into longer streamers.
    float wake = edge - 1.18 - 0.19*sin(scroll*1.34 + crossRay);
    color += mix(ice,lilac,silk)*exp(-wake*wake*12.0)*silk*0.23;
    float inner = streamer(y,z,9.7,radius*0.78,1.0) + streamer(y,z,55.2,radius*0.81,-1.0);
    float outer = streamer(y,z,21.4,radius,1.0) + streamer(y,z,78.2,radius,-1.0);
    color += vec3(0.48,0.89,1.0)*inner + vec3(0.49,0.64,1.0)*outer;
    float remaining = (1.0-uv.x)*uSize.x;
    if (uContactDepth > 0.0) {
        // Keep the material luminous at the actual hull surface. Only round the
        // cosmetic extension, rolling the corona off before the embedded core.
        float fraction = remaining/uContactDepth;
        return color*smoothstep(0.0, 0.69+0.24*min(r,1.5), fraction);
    }
    if (uShield > 0.5) return color;
    // Round free-space tips without extending their range.
    float lip = remaining / max(3.0,radius*0.33);
    return color * smoothstep(-0.25,1.0,lip - r*r*0.8);
}

// Each channel finishes and seeds its next stroke independently. Local progress along
// a path (s) lets a visible head travel, leaving a thinning conductive trail behind.
float dischargeTrail(float s, float age, float trail) {
    float head = min(1.12, age*1.56);
    float behind = head-s;
    return smoothstep(-0.045,0.018,behind) * (1.0-smoothstep(trail*0.40,trail,behind))
           * smoothstep(-0.04,0.035,s) * (1.0-smoothstep(0.88,1.03,s));
}

float lightningLine(float distance, float width) {
    float d = abs(distance)/width;
    return exp(-d*d) + 0.32*exp(-0.34*d);
}

vec3 muzzle() {
    vec2 p = (uv - 0.5)*uSize;
    float size = uCharging ? mix(0.13,1.0,smoothstep(0.02,0.90,uLevel))
                           : mix(0.014,1.0,pow(uLevel,1.12));
    float turbulence = (1.0-smoothstep(0.05,0.90,uLevel)) * (1.0-smoothstep(0.0,0.18,uRelease));
    // At full charge the hot core spans 130 by 98 world units. Resolve the initial
    // seed even when the centre falls between adjacent screen pixels.
    float pixel = max(fwidth(p.x), fwidth(p.y));
    vec2 axes = max(vec2(65.0,49.0)*size, vec2(1.65*pixel));
    vec2 q = p / axes;
    float r = length(q);
    float pixelRadius = max(fwidth(q.x),fwidth(q.y));
    if (r > 2.65) return vec3(0.0);
    vec2 n = q/max(r,0.0001);
    float t = uChargeTime;
    // Independent pressure fluctuations deform the shell, leaving the white centre steady.
    float billow = 0.52*sin(4.1*n.y+2.2*n.x+t*2.13+0.6*sin(t*1.57))
                 + 0.31*sin(4.3*n.x-3.9*n.y-t*3.41) + 0.17*sin(8.0*n.y+6.0*n.x+t*4.67);
    float edge = r + (0.046+0.16*turbulence)*billow*smoothstep(0.23,0.78,r);
    float hot = 1.0-smoothstep(0.63,1.08,edge);
    float halo = exp(-0.99*r*r);
    vec3 light = vec3(1.03,1.08,1.18)*hot + ice*halo*0.55
               + lilac*exp(-2.2*abs(edge-0.94))*0.21;
    light += vec3(0.52,0.83,1.0)*exp(-abs(edge-0.98)*16.0)*(0.65+0.35*billow);

    float surface = 0.0, expelled = 0.0;
    for (int i=0; i<17; i++) {
        float stream = float(i)*23.37 + uSeed*1.67;
        float cycle = t*(1.48+1.18*hash(stream+2.1)) + hash(stream+5.7);
        float age = fract(cycle);
        float id = stream + floor(cycle)*17.71;
        // Position and handedness change at rebirth, when opacity is exactly zero.
        float a = hash(id+0.3), b = hash(id+9.4), c = hash(id+13.5), d = hash(id+21.6);
        float envelope = smoothstep(0.0,0.13,age)*(1.0-smoothstep(0.73,1.0,age));
        float theta = 6.2831853*a + (b-0.5)*0.75*age;
        vec2 axis = vec2(cos(theta),sin(theta));
        vec2 local = vec2(dot(q,axis), q.y*axis.x-q.x*axis.y);
        float side = c < 0.5 ? -1.0 : 1.0;
        float fade = envelope*(0.76+0.24*sin(6.28*d+age*5.6));
        float width = max(pixelRadius*0.78,0.019+0.014*c);
        if (i<8) {
            // Walk across a changing latitude on the globe. Each branch chooses its
            // own azimuth, direction and distance, then rejoins the trunk near the tip.
            float s = side*atan(local.y,local.x+0.00001)/(1.05+1.75*b);
            if (s < -0.04 || s > 1.03) continue;
            float kink = noise(s*7.7+8.2*d+age*2.2)
                       + 0.42*noise(s*21.4-1.4*age+15.0*b);
            float path = 0.44+0.52*d+0.16*sin(s*4.0+age*2.9+6.28*c)
                         + kink*(0.25+0.13*turbulence);
            float delta = r-path;
            float fork = 0.17*sin(clamp((s-0.23)/0.58,0.0,1.0)*3.14159)*side;
            float trail = dischargeTrail(s,age,0.63+0.42*c);
            surface += fade*trail*(lightningLine(delta,width) + 0.54*lightningLine(delta-fork,width*0.73));
        } else {
            // Launch from the photosphere into a crooked, progressively revealed
            // outward path. Off-axis filaments may diverge or reconnect before decay.
            float root = 0.64+0.24*b;
            float s = (local.x-root)/(0.77+0.73*d);
            if (s < -0.04 || s > 1.03 || abs(local.y)>1.08) continue;
            float k = noise(s*6.1+13.1*c+age*2.57) + 0.46*noise(s*17.0-1.73*age+7.2*b);
            float path = side*(0.12+0.66*c)*s*s + sin(s*5.9+6.28*d+2.4*age)*0.14
                       + (0.31+0.22*turbulence)*k;
            float fork = side*max(0.0,s-(0.24+0.18*c))*(0.30+0.38*b);
            float trail = dischargeTrail(s,age,0.63+0.36*b);
            expelled += fade*trail*(lightningLine(local.y-path,width)
                        + 0.62*lightningLine(local.y-path-fork,width*0.74));
        }
    }
    // A blue channel under each white discharge keeps it readable on the hot surface.
    float channel = min(1.0,surface)*smoothstep(0.33,0.60,r);
    light *= 1.0-0.82*channel;
    light += vec3(0.13,0.60,1.13)*surface + vec3(0.55,0.86,1.22)*expelled*(1.65+0.42*turbulence);
    return light*(1.0-smoothstep(2.42,2.65,r));
}

vec3 launchRing() {
    vec2 p=(uv-0.5)*uSize;
    float spread=1.0-pow(1.0-uPulse,3.0);
    vec2 radius=mix(vec2(14.0,52.0),vec2(70.0,259.0),spread);
    p.x-=12.0 + 58.0*spread;
    vec2 q=p/radius;
    float d=length(q)-1.0;
    float theta=atan(q.y,q.x+0.00001);
    float shear=0.025*sin(theta*9.0+13.0*uPulse)+0.031*noise(theta*11.0-15.0*uPulse);
    float rim=exp(-abs(d)*43.0);
    float film=exp(-abs(d+0.047)*10.0);
    float comb=exp(-abs(d+0.17+shear)*14.0)*(0.4+0.6*pow(abs(cos(theta*8.0+uPulse*5.0)),5.0));
    float plume=exp(-abs(d+0.23+shear)*3.6)*pow(abs(cos(theta*7.0-uPulse*3.8)),13.0);
    float flash=1.0-smoothstep(0.02,0.32,uPulse);
    vec3 color=vec3(1.24,1.30,1.48)*rim + ice*(0.73*film+0.7*comb+0.44*plume);
    color+=vec3(0.55,0.74,1.0)*flash*exp(-dot(q,q)*1.9);
    return color*(1.0-smoothstep(0.37,1.0,uPulse));
}

vec3 contact() {
    vec2 p = uv*2.0-1.0;
    float pixelScale = max(fwidth(p.x),fwidth(p.y));
    p /= max(pow(uLevel,1.08), 5.1*pixelScale);
    float r = length(p);
    float onset = 1.0 - smoothstep(0.18,1.0,uPulse);
    float heat = (1.0-uShield) * smoothstep(0.0,0.6,uRelease);
    float angle = atan(p.y,p.x + 0.00001);
    float lobes = 1.0 + 0.12*sin(5.0*angle + 8.0*uRelease) + 0.08*cos(3.0*angle - 11.0*uRelease);
    float dist = r / mix(1.0,lobes,heat);
    float glow = exp(-dist*dist*(12.0-5.0*heat));
    float core = exp(-dist*dist*mix(38.0,17.0,heat));
    vec3 cold = mix(vec3(0.84,0.48,0.95),ice,max(onset,uShield));
    vec3 color = mix(cold,vec3(1.0,0.20,0.028),heat)*glow
               + mix(vec3(1.18),vec3(1.5,0.83,0.18),heat)*core;
    float shell = 0.14 + 0.62*max(uPulse,uRelease);
    color += cold * exp(-abs(r-shell)*52.0)*onset*0.68;
    float ray = exp(-abs(p.x)*42.0-abs(p.y)*4.9) + exp(-abs(p.y)*75.0-abs(p.x)*3.8);
    color += vec3(0.64,0.80,1.0)*ray*(0.26+onset);
    return color * (1.0 - smoothstep(0.83,1.0,r));
}

void main() {
    vec3 light;
    if (uMode == 1) light = wave();
    else if (uMode == 0) light = muzzle();
    else if (uMode == 3) light = launchRing();
    else light = contact();
    // The globe, beam and hot impact taper spatially. Retain their temperature
    // down to the last bright point, then let the muzzle flare outlive the ray.
    float intensity = uMode == 3 ? uLevel : step(0.0001,uLevel);
    gl_FragColor = vec4(light, clamp(intensity*opacity,0.0,1.0));
}
