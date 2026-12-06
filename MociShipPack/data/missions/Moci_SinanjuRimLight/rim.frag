#version 120
uniform sampler2D beforeShip, afterShip, glow;
uniform vec2 sceneSize, sceneExtent, hullCenter, glowSize, glowExtent, blurStep;
uniform float zoom, opacity;
uniform int pass;
varying vec2 uv;

vec2 sceneUV(vec2 p) { return clamp(p, vec2(.5), sceneExtent-.5)/sceneSize; }
vec3 armor(vec2 p) { return texture2D(afterShip, sceneUV(p)).rgb; }
float luma(vec3 c) { return dot(c,vec3(.25,.62,.13)); }

// Both samples use the same camera and raster position on the same frame.
float surface(vec2 p) {
    vec3 delta = abs(armor(p)-texture2D(beforeShip,sceneUV(p)).rgb);
    return smoothstep(.014,.095,max(delta.r,max(delta.g,delta.b)));
}
const vec2 key=vec2(-.64,.77);
float relief(vec2 p) {
    return surface(p)*(.10+.90*luma(armor(p)));
}
vec2 gradient(vec2 p,float radius) {
    vec2 d=vec2(radius*zoom,0.);
    return vec2(relief(p+d.xy)-relief(p-d.xy),relief(p+d.yx)-relief(p-d.yx));
}
float exposure(vec2 p) {
    return smoothstep(-50.,80.,dot((p-hullCenter)/zoom,key));
}
vec3 reflection(vec2 p,vec3 color,float coverage) {
    if(coverage<.01)return vec3(0.);
    float y=luma(color);
    float gilt=smoothstep(.06,.28,min(color.r-color.b,1.55*(color.g-color.b)));
    float pearl=smoothstep(.27,.72,y)*(1.-gilt);
    vec2 g=.65*gradient(p,3.4)+.35*gradient(p,1.3);
    vec3 n=normalize(vec3(-2.6*g,1.));
    // Area-light reflection on broad lacquer planes; a tighter lobe belongs to the gilding.
    vec3 halfLight=normalize(vec3(key*.52,.85));
    float h=max(0.,dot(n,halfLight));
    float soft=pow(h,11.), polished=pow(h,33.);
    float litSide=exposure(p);
    float roll=max(0.,dot(n.xy,key));
    float edge=max(0.,coverage-surface(p+key*(1.05*zoom)));
    float lip=edge*pow(roll,1.6)*(.82*pearl+.80*gilt)*smoothstep(.20,.68,y);
    float metal=polished*(.08+.65*pearl+1.52*gilt);
    float enamel=soft*pearl*.46;
    vec3 ivory=vec3(1.,.83,.65),champagne=vec3(1.,.71,.35);
    return coverage*(.26+.74*litSide)
        *(enamel*ivory+(metal+lip)*mix(ivory,champagne,gilt));
}
vec3 sampleGlow(vec2 d) {
    vec2 pixel=clamp(uv*glowExtent+d,vec2(.5),glowExtent-.5);
    return texture2D(glow,pixel/glowSize).rgb;
}
void main() {
    vec2 p=uv*sceneExtent;
    if(pass==0) {
        vec3 response=reflection(p,armor(p),surface(p));
        gl_FragColor=vec4(response*smoothstep(.22,.70,luma(response)),1.); return;
    }
    if(pass==1) {
        float sigma=max(1.05,zoom*1.08), weights=1.;
        vec3 sum=sampleGlow(vec2(0.));
        for(int i=1;i<=14;++i) {
            float x=float(i), w=exp(-.5*x*x/(sigma*sigma));
            sum+=w*(sampleGlow(x*blurStep)+sampleGlow(-x*blurStep));
            weights+=2.*w;
        }
        gl_FragColor=vec4(sum/weights,1.); return;
    }
    vec3 base=armor(p);
    float mask=surface(p), y=luma(base), side=exposure(p);
    vec3 highlights=reflection(p,base,mask);
    // The fill is cool in shadow. A bounded highlight roll-off preserves painted white details.
    vec3 shaded=base*mix(vec3(1.),mix(vec3(.93,.95,.98),vec3(1.11,1.048,.985),side),
                         mask*smoothstep(.04,.43,y));
    vec3 lit=shaded+(1.-clamp(shaded,0.,1.))*(1.-exp(-1.18*highlights));
    lit+=sampleGlow(vec2(0.))*vec3(.53,.43,.30);
    gl_FragColor=vec4(mix(base,lit,opacity),1.);
}
