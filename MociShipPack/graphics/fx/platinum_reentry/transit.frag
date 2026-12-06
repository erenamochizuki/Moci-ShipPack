#version 120
uniform sampler2D background, painted, silhouette;
uniform vec2 cropOrigin,texSize,span;
uniform vec4 gunPose;
uniform float wipe,dissolveSeed;
uniform int mode;
uniform float maskSize;
uniform vec3 foldPlane,mouth;
uniform vec2 exitPlane,contactSpan;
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
    if(mode>=3 && mode<=6){
        float boundary=foldPlane.z;
        if(mode==4 || mode==6){
            float span=contactSpan.y-contactSpan.x;
            if(span>=3.){
                float y=(2.*local.y*mouth.z-contactSpan.x-contactSpan.y)/span;
                boundary+=mouth.x*(.76-1.12*min(1.,y*y));
            }
        }
        float exposed=boundary-local.x;
        if(mode==6 && exposed>49.)discard;
        if(mode==5 && local.x>=exitPlane.y)discard;
        vec2 st=local/maskSize+.5;
        vec4 atlas=texture2D(silhouette,st);
        float coverage=max(atlas.a,texture2D(silhouette,st,1.5).a);
        if(coverage<.002)discard;
        if(mode==6 && exposed>0.){
            // Grazing light belongs only to the armor touching the opening.
            // The opaque aperture and its rim have already drawn behind the hull.
            vec3 armor=texture2D(painted,uv).rgb;
            float shoulder=min(texture2D(silhouette,st+vec2(0.,8./maskSize)).a,
                               texture2D(silhouette,st-vec2(0.,8./maskSize)).a);
            float relief=dot(armor,vec3(.25,.52,.23));
            float seam=exp(-exposed/2.9);
            float bounce=exp(-exposed/(11.+10.*(1.-shoulder)))*(1.-smoothstep(32.,49.,exposed));
            vec3 warm=vec3(1.,.60,.26)*bounce*(.22+.48*relief+.53*(1.-shoulder));
            gl_FragColor=vec4(armor+warm+vec3(1.,.87,.64)*seam*.73,atlas.a);
        }else if(mode!=4){
            gl_FragColor=vec4(texture2D(background,uv).rgb,smoothstep(.002,.10,coverage));
        }else{
            vec2 pixel=screenPose.xy+vec2(screenPose.z*local.x-screenPose.w*local.y,
                                         screenPose.w*local.x+screenPose.z*local.y);
            float depth=boundary-(foldPlane.x+local.x*foldPlane.y);
            if(depth<0.)discard;
            bool visible=all(greaterThanEqual(pixel,vec2(0))) && all(lessThan(pixel,cropExtent));
            vec3 color=visible?texture2D(painted,pixel/texSize).rgb:atlas.rgb;
            color=mix(color,vec3(1.,.83,.49),.85*exp(-depth*.32));
            gl_FragColor=vec4(color,atlas.a);
        }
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
        if(exitPlane.x>.5 && local.x<exitPlane.y)discard;
        vec2 pixel=screenPose.xy+vec2(screenPose.z*local.x-screenPose.w*local.y,
                                     screenPose.w*local.x+screenPose.z*local.y);
        if(any(lessThan(pixel,vec2(0))) || any(greaterThanEqual(pixel,cropExtent)))discard;
        uv=pixel/texSize;
    }
    vec3 bg=texture2D(background,uv).rgb, hull=texture2D(painted,uv).rgb;
    vec3 diff=abs(hull-bg);
    float mask=smoothstep(.025,.12,max(max(diff.r,diff.g),diff.b));
    if(wipe>0.){
        vec2 st=local/maskSize+.5;
        float coverage=texture2D(silhouette,st).a;
        float feather=texture2D(silhouette,st,2.).a;
        mask=smoothstep(.001,.045,max(coverage,feather));
        if(mask<.005 || max(max(diff.r,diff.g),diff.b)<.002)discard;
        vec2 seed=vec2(dissolveSeed, .71*dissolveSeed);
        vec2 uvHull=local+vec2(9.*sin(local.y*.09),6.*sin(local.x*.07));
        float islands=noise(uvHull/24.+seed)-.5;
        float flakes=noise(local/7.8+seed*.38)-.5;
        float grain=noise(local/2.4-seed)-.5;
        float rough=clamp(4.*wipe*(1.-wipe),0.,1.);
        float gap=local.x-mix(span.y,span.x,wipe)+rough*(92.*islands+31.*flakes+8.*grain);
        float erase=smoothstep(-1.4,1.4,gap);
        float lip=exp(-abs(gap)*.64)*smoothstep(.37,.77,flakes+.5)*rough;
        gl_FragColor=vec4(mix(hull,bg,erase)+vec3(.61,.37,.94)*lip*.62,mask);
        return;
    }
    vec2 rel=local-gunPose.xy;
    vec2 gun=vec2(dot(rel,gunPose.zw),dot(rel,vec2(-gunPose.w,gunPose.z)));
    bool onRifle=gun.x>=-6. && gun.x<=196. && gun.y>=-23. && gun.y<=31.;
    if(exitPlane.x<.5 && !onRifle && (local.y < -85. || local.y > 85. || local.x < -145. || local.x > 186.))discard;
    if(exitPlane.x>.5){
        // Use the full armor silhouette for both the attached ice and the flake atlas.
        mask=texture2D(silhouette,local/maskSize+.5).a;
    }else{
        if(onRifle)mask=smoothstep(.005,.038,max(max(diff.r,diff.g),diff.b));
        mask*=1.-smoothstep(.10,.38,hull.b-hull.r);
    }
    if(mask<.01)discard;
    float seed=plate.x;
    float crack=(1.-smoothstep(.02,.54,border))*(1.-smoothstep(.00,.27,plate.y));
    float grain=hash(floor(local*1.8));
    float luma=dot(hull,vec3(.25,.60,.15));
    vec3 ice=mix(hull,vec3(.73,.88,.98)*(.57+.43*luma)+.06*grain,.68+.17*seed);
    ice=mix(ice,vec3(.88,.96,1.),crack*.23);
    gl_FragColor=vec4(ice,mask*(1.-.46*crack));
}
