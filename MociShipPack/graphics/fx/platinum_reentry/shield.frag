#version 120
varying vec2 local;
uniform sampler2D silhouette;
uniform vec2 incident;
uniform vec4 phase,banks;
uniform float heat,time,visibility;
float hash(vec2 p){return fract(sin(dot(p,vec2(127.1,311.7)))*43758.5453);}
float noise(vec2 p){
    vec2 k=floor(p),f=fract(p);f=f*f*(3.-2.*f);
    return mix(mix(hash(k),hash(k+vec2(1,0)),f.x),mix(hash(k+vec2(0,1)),hash(k+1.),f.x),f.y);
}
float armor(vec2 p,float radius,float pixel){
    return texture2D(silhouette,p/512.+.5,log2(radius/pixel)).a;
}
void main(){
    vec2 side=vec2(-incident.y,incident.x);
    float along=dot(local,incident),across=dot(local,side);
    float pixel=max(.05,max(length(dFdx(local)),length(dFdy(local))));
    // Sample both sides of the actual upwind silhouette, including thin tips.
    float skin=armor(local,1.,pixel);
    float under=armor(local-incident*2.8,3.,pixel);
    float ahead=armor(local+incident*6.,4.,pixel);
    float impact=max(0.,max(skin,under)-ahead);
    float halo=max(0.,armor(local-incident*4.,9.,pixel)-armor(local+incident*8.,9.,pixel));
    float shear=abs(armor(local+side*3.,4.,pixel)-armor(local-side*3.,4.,pixel));
    // Long flames leave two broad shoulder streams. The local wind carries
    // each pulse aft, widening it and pushing it away from the centerline.
    float stream=0.,core=0.;
    for(int j=0;j<2;j++){
        vec2 root=j==0?banks.xy:banks.zw;
        float signSide=j==0?1.:-1.;
        float d=dot(root-local,incident);
        float travel=max(0.,d);
        float age=time-travel/385.;
        float packet=noise(vec2(age*2.8,6.3+9.*signSide));
        float meander=sin(age*5.7+1.8*signSide)*(.072*travel);
        float center=dot(root,side)+signSide*(travel*.097+meander);
        float width=5.+13.*smoothstep(0.,100.,travel)+travel*.026;
        float lane=(across-center)/width;
        float ember=time*345.+along;
        float feather=noise(vec2(ember*.027,(across-center)*.076+signSide*7.));
        float fold=.5+.5*sin(ember*.058+1.35*lane+3.2*feather);
        float length=215.+48.*packet+16.*signSide;
        float reach=smoothstep(-12.,13.,d)*(1.-smoothstep(.48*length,length,d));
        stream+=reach*exp(-lane*lane*(.94+1.15*feather))*(.39+.62*feather+.34*fold);
        float ridge=(lane-(.22+.33*fold)*sin(ember*.039+2.7*packet))*(2.6+.8*feather);
        core+=exp(-ridge*ridge)*reach*(.46+.55*packet+.38*fold)*(1.-smoothstep(48.,197.,d));
    }
    // A continuous boundary layer follows the silhouette. Downstream it
    // lifts away from the plates as a thicker, sheared volume of plasma.
    float advect=along+time*258.;
    float roll=noise(vec2(advect*.012,across*.031+phase.y));
    vec2 flow=vec2(advect*.027,across*.058);
    flow.y+=1.7*roll+.52*sin(advect*.027);
    float billow=noise(flow);
    float drift=(roll-.5)*17.;
    float lift=armor(local+incident*(10.+12.*billow)-side*drift,15.,pixel);
    float closeGas=armor(local-incident*3.,11.,pixel);
    float shell=max(skin,smoothstep(.055,.63,max(closeGas,.85*lift)));
    float fold=smoothstep(.24,.79,billow+.13*sin(flow.x+2.4*flow.y));
    float sheet=shell*(.37+.46*fold);
    float ridge=1.-smoothstep(.06,.29,abs(billow-.52+.13*sin(flow.y*2.3)));
    float crest=shell*ridge*(.25+.75*roll);
    float hot=(.84*impact+.71*halo)*(.69+.31*roll)+.18*shear*shell;
    float strength=heat*visibility;
    if(phase.x>0.){
        // The last portion of the wipe follows the wake all the way downstream.
        // Each pixel loses its own emission and absorption together.
        vec2 seed=vec2(phase.y,.71*phase.y);
        vec2 bent=local+vec2(9.*sin(local.y*.09),6.*sin(local.x*.07));
        float roughness=92.*(noise(bent/24.+seed)-.5)+31.*(noise(local/7.8+seed*.38)-.5)
                        +8.*(noise(local/2.4-seed)-.5);
        float last=phase.z, tailStart=last+48.;
        float station=along<tailStart?last+48.*exp((along-tailStart)/112.):along;
        float front=mix(phase.w,last-4.,phase.x);
        strength*=(1.-smoothstep(-6.,6.,station-front+4.*phase.x*(1.-phase.x)*roughness))
                 *(1.-smoothstep(.92,1.,phase.x));
    }
    // Indigo haze, violet flowing plasma and a cold lavender stagnation line.
    vec3 light=vec3(.32,.078,.72)*stream+vec3(.71,.35,.92)*core*.86
              +mix(vec3(.36,.082,.73),vec3(.69,.25,.96),fold)*sheet
              +vec3(.50,.24,.70)*crest+vec3(.72,.53,.92)*hot;
    float absorption=clamp(sheet*.90+.17*crest+.13*stream+.23*hot,0.,.86);
    if(max(light.b,absorption)*strength<.004)discard;
    gl_FragColor=vec4(light*strength,absorption*strength);
}
