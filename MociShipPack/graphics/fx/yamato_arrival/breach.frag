#version 120
varying vec2 local;
uniform int pass;
uniform sampler2D scene, sectionMask;
uniform vec4 hullSection, crop, basis, params;
uniform vec2 extent;
float sat(float x){return clamp(x,0.,1.);}
float soft(float x){return exp(-min(x*x,32.));}
vec3 exitRefraction(){
    vec2 p=local;
    float age=params.x;
    vec2 plane=vec2(p.x*(1./.32),p.y);
    float r=length(plane);
    float envelope=1.-smoothstep(65.,143.,length(p));
    envelope*=1.-smoothstep(78.,124.,abs(p.x));
    float warp=sin(p.y*.044+age*5.)*3.+sin(p.y*.081-age*2.)*1.35;
    // The bow pushes the background forward. Broader pressure waves propagate
    // across the field and a narrow moving crease refracts the exposed armor.
    float crest=sin(r*.091-age*14.+warp*.19)*exp(-abs(r-81.*age)*(1./67.));
    float crease=soft((p.x-warp)*(1./18.))*soft(p.y*(1./78.));
    vec2 slope=vec2(plane.x*(1./.32),plane.y);
    vec2 radial=slope/max(12.,length(slope));
    vec2 shift=(radial*crest*13.+vec2(crease*(14.+4.*cos(age*10.)),crease*warp*.7))*
               envelope*params.y*params.w;
    vec2 screen=gl_FragCoord.xy-crop.xy+basis.xy*shift.x+basis.zw*shift.y;
    return texture2D(scene,clamp(screen,vec2(.5),extent-.5)/crop.zw).rgb;
}
vec3 arrival(){
    vec2 p=local;
    float r=length(p),age=params.x,reveal=params.y;
    vec2 dir=p/max(r,.001);
    vec2 shift=vec2(0.);
    for(int i=0;i<4;i++){
        float dt=age-.195*float(i);
        if(dt<=0.)continue;
        float radius=4.+128.*dt;
        // Each front leaves a transverse aperture. Its narrow axis follows the
        // heading, while the curvature and normal are evaluated in projected space.
        float spread=sat(radius*(1./178.)),aspect=mix(.17,.31,spread);
        float v=p.y/max(radius,12.);
        float flex=spread*(3.7*sin(2.6*v+.41*float(i))+1.6*sin(5.4*v-.8*dt));
        vec2 q=vec2((p.x-flex)/aspect,p.y);
        vec2 unitDir=q/max(.01,length(q));
        float angle=atan(q.y,q.x+.001);
        float crest=radius+spread*(2.6*sin(3.*angle+.53*float(i))+.9*sin(5.*angle-dt));
        vec2 gradient=vec2(unitDir.x/aspect,unitDir.y);
        float slope=max(1.,length(gradient));
        float width=1.6+spread*(2.7+.9*cos(angle*2.+dt));
        float d=(length(q)-crest)/(slope*width);
        shift+=gradient/slope*(soft(d)-.72*soft((d+1.55)*(1./1.36)))*smoothstep(0.,.09,dt)*
               (1.-smoothstep(.70,1.41,dt))*(.86+.14*cos(3.*angle-float(i)));
    }
    shift*=10.8*params.w;
    vec2 pixel=gl_FragCoord.xy-crop.xy+basis.xy*shift.x+basis.zw*shift.y;
    vec3 sceneColor=texture2D(scene,clamp(pixel,vec2(.5),extent-.5)/crop.zw).rgb;
    float flash=smoothstep(-.34,-.13,reveal)*(1.-smoothstep(.04,.94,reveal))*params.w;
    if(flash<=0. || r>=225.)return sceneColor;
    // Broad forward-scattered light from a stationary breach. Positive X is
    // the bow direction; only the compact source scatters behind the breach.
    float forward=smoothstep(-.24,.84,dir.x);
    float fan=.13+.87*forward;
    float a=atan(p.y,p.x+.001);
    float rays=0.;
    for(int i=0;i<7;i++){
        float k=float(i),tilt=(k-3.)*.248+.058*sin(k*3.1+.45*age);
        rays+=soft((a-tilt)/(.064+.033*sin(k+1.)))*
              (.30+.24*cos(k*2.4))*smoothstep(2.,21.,r);
    }
    float fringe=1.-smoothstep(139.,224.,r);
    float spread=exp(-r*(1./68.))*fan;
    float core=exp(-length(vec2(p.x,p.y*1.14))*(1./7.6));
    vec3 light=vec3(.12,.41,1.)*(1.28*spread+.78*rays*exp(-r*(1./84.)))+
               vec3(.39,.86,1.)*(.97*exp(-r*(1./26.))*fan)+vec3(.93,.99,1.)*2.3*core;
    // Sample the same hull silhouette as the ice, in the refracted coordinates.
    // Only armor already across the exit plane can intercept the light.
    vec2 source=p+shift;
    float blocked=0.;
    if(hullSection.w>.5 && source.x>=0.){
        vec2 st=hullSection.xy+source*hullSection.z;
        blocked=texture2D(sectionMask,st).a;
    }
    return sceneColor+light*fringe*flash*(1.-.97*blocked);
}
void main() {
    gl_FragColor = vec4(pass == 7 ? arrival() : exitRefraction(), 1.);
}
