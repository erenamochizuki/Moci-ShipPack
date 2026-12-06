#version 120
uniform sampler2D background, painted, silhouette;
uniform vec2 cropOrigin,texSize;
uniform int mode;
uniform float exitPlane;
uniform vec4 screenPose;
uniform vec2 cropExtent;
varying vec2 local, plate;
varying float border;
float hash(vec2 p){return fract(sin(dot(p,vec2(127.1,311.7)))*43758.5453);}
float noise(vec2 p){
    vec2 i=floor(p),f=fract(p);f=f*f*(3.-2.*f);
    return mix(mix(hash(i),hash(i+vec2(1,0)),f.x),mix(hash(i+vec2(0,1)),hash(i+1.),f.x),f.y);
}
void main(){
    vec2 uv=(gl_FragCoord.xy-cropOrigin)/texSize;
    if (mode == 5) {
        if (local.x >= exitPlane) discard;
        vec2 st=local*(1./1024.)+.5;
        float coverage=max(texture2D(silhouette,st).a,texture2D(silhouette,st,1.5).a);
        if (coverage<.002) discard;
        gl_FragColor=vec4(texture2D(background,uv).rgb,smoothstep(.002,.10,coverage));
        return;
    }
    if(mode==7){
        // These texels stay on the armor after the plate lifts. The very same
        // triangles then lift as powder, retaining the armor silhouette in flight.
        float mask=texture2D(background,local).a;
        if(mask<.01)discard;
        vec2 texel=local*1024.;
        float bloom=noise(texel*.071)+.32*noise(texel*.21);
        float grain=hash(floor(texel));
        float loss=smoothstep(-.14,.16,border+.075*(bloom-.66)+.035*(grain-.5));
        float fraction=plate.y<0.?1.-loss:loss;
        float lifted=smoothstep(0.,1.,plate.y);
        vec3 rime=mix(vec3(.74,.80,.83),vec3(.95,.97,1.),lifted);
        float density=mix(.20+.24*bloom+.09*grain,.70+.22*grain,lifted);
        gl_FragColor=vec4(rime,mask*density*plate.x*fraction);
        return;
    }
    if(mode==2){
        vec4 ice=texture2D(background,local);
        // The first detached frame carries the exact coating texels. As it tumbles
        // away from the armor, the thin ice becomes translucent.
        gl_FragColor=vec4(mix(ice.rgb,vec3(.72,.87,.95),.48*plate.y),ice.a*plate.x*(1.-.19*plate.y));
        return;
    }
    if(mode==1){
        if(local.x<exitPlane)discard;
        vec2 pixel=screenPose.xy+vec2(screenPose.z*local.x-screenPose.w*local.y,
                                     screenPose.w*local.x+screenPose.z*local.y);
        if(any(lessThan(pixel,vec2(0))) || any(greaterThanEqual(pixel,cropExtent)))discard;
        uv=pixel/texSize;
    }
    vec3 hull=texture2D(painted,uv).rgb;
    float mask=texture2D(silhouette,local*(1./1024.)+.5).a;
    if(mask<.01)discard;
    float seed=plate.x;
    float crack=(1.-smoothstep(.02,.54,border))*(1.-smoothstep(.00,.27,plate.y));
    float grain=hash(floor(local*1.8));
    float luma=dot(hull,vec3(.25,.60,.15));
    vec3 ice=mix(hull,vec3(.73,.88,.98)*(.57+.43*luma)+.06*grain,.68+.17*seed);
    ice=mix(ice,vec3(.88,.96,1.),crack*.23);
    gl_FragColor=vec4(ice,mask*(1.-.46*crack));
}
