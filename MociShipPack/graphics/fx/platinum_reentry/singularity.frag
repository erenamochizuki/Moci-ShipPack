#version 120
varying vec2 local;
uniform int pass,mouthCount;
uniform sampler2D scene;
uniform sampler2D sectionMask;
uniform vec4 hullSection;
uniform vec3 feed; // coupling, nozzle gap, fraction of slit closed
uniform vec4 crop,basis;
uniform vec2 extent,mouth;
uniform vec3 mouths[6];
uniform vec4 params;
uniform float time,recoil;
// Material fraction through the lip, head travel at release, lip/plume scale, time since release.
uniform vec4 passage;
float sat(float x){return clamp(x,0.,1.);}
float hash(float x){return fract(sin(x*73.137+18.53)*43758.54);}
float soft(float x){return exp(-min(x*x,32.));}
const vec3 pearl=vec3(.95,.98,1.), sky=vec3(.28,.58,1.), cobalt=vec3(.045,.17,.46);
const vec3 gold=vec3(1.,.62,.22), champagne=vec3(1.,.87,.63);

// Integrated light through a thin shell. The longer optical path at a tangent
// gives the pale rim and leaves the star field visible through the volume.
float chord(float v){return sqrt(max(0.,1.-v*v));}
float shell(float v){
    return max(0.,chord(v)-.84*chord(v/.84));
}
float noise2(vec2 p){
    vec2 i=floor(p),f=fract(p);f=f*f*(3.-2.*f);
    float k=i.x+61.*i.y;
    return mix(mix(hash(k),hash(k+1.),f.x),mix(hash(k+61.),hash(k+62.),f.x),f.y);
}
float hash3(vec3 p){
    p=fract(p*vec3(.1031,.1099,.1137));
    p+=dot(p,p.yxz+33.33);
    return fract((p.x+p.y)*p.z);
}
float field(vec3 p){
    vec3 i=floor(p),f=fract(p);f=f*f*(3.-2.*f);
    vec2 row=vec2(0.,1.);
    float nearSide=mix(mix(hash3(i),hash3(i+row.yxx),f.x),
                       mix(hash3(i+row.xyx),hash3(i+row.yyx),f.x),f.y);
    float farSide=mix(mix(hash3(i+row.xxy),hash3(i+row.yxy),f.x),
                      mix(hash3(i+row.xyy),hash3(i+row.yyy),f.x),f.y);
    return mix(nearSide,farSide,f.z);
}
// Integrate the blue mantle along the camera's depth axis. Its density
// profile is fixed in nozzle space, including the brighter near-side limb.
vec3 volume(float d,float y,float radius,float u){
    float r=max(2.5,radius),side=y/r;
    if(abs(side)>=1.27 || d<=0.)return vec3(0.);
    float path=sqrt(max(0.,1.27*1.27-side*side));
    vec3 sum=vec3(0.);
    float transmittance=1.;
    for(int i=0;i<16;i++){
        float z=path*(1.-(float(i)+.5)/8.);
        vec2 section=vec2(side,z);
        float rho=length(section);
        float turn=.6+.50*sin(d*.012)+d*.007;
        float co=cos(turn),si=sin(turn);
        vec2 spiral=vec2(co*side-si*z,si*side+co*z);
        vec3 samplePos=vec3(d*.015-2.1,spiral*1.80);
        float roll=field(samplePos);
        float detail=field(samplePos*2.35+vec3(2.1*roll,.9*roll,5.4));
        float shellAt=.76+.28*(roll-.5)+.10*(detail-.5);
        float sheet=soft((rho-shellAt)/(.075+.065*detail));
        float mist=soft(rho/.84)*(.24+.76*roll);
        float filament=soft((spiral.y-.31*sin(d*.021)-.13)/.15)*
                       soft((spiral.x-.08)/.55);
        float structure=mix(.63,1.13,smoothstep(.26,.73,.65*roll+.35*detail));
        float density=(sheet*.77+mist*.36+filament*.79)*structure;
        // Light scatters more strongly on the near, illuminated lip.
        float rimLight=.54+.46*sat(.5+.42*z-.34*side);
        vec3 color=mix(vec3(.22,.38,.67),vec3(.64,.82,1.),
                       sat(.16+.54*filament+.27*roll+.11*z));
        float ds=path*.125;
        sum+=transmittance*density*color*ds*rimLight;
        transmittance*=exp(-density*ds*.82);
    }
    return sum*1.34*smoothstep(0.,.075,u)*(1.-smoothstep(.61,1.,u));
}
vec3 meteor(float d,float y,float len,float age){
    if(d>=len || len<=.001)return vec3(0.);
    float u=sat(d/len);
    float nose=length(vec2(min(0.,d)*1.6+max(0.,d)*.38,y));
    vec3 head=pearl*1.9*exp(-nose/2.7)+sky*.65*exp(-nose/8.5);
    if(d<=0.)return head;
    // Opening angle is widest immediately after release; strands have
    // distinct directions, widths and lifetimes, but meet at the same point.
    float width=1.8+mix(.37,.14,smoothstep(.13,.62,age))*d*(1.-.41*u);
    float v=y/width,wake=1.-smoothstep(.26,1.,u);
    float cloud=.34*soft(v/.78)*wake;
    float strands=0.;
    for(int i=0;i<6;i++){
        float k=float(i),seed=hash(k+3.);
        float bend=(k-2.5)*.34+.19*sin(u*7.+k*.86-age*3.);
        float drift=.055*sin(d*.019+k+age*2.);
        float edge=(v-bend-drift)/(.075+.12*seed+.08*u);
        strands+=soft(edge)*(.52+.54*seed)*(1.-smoothstep(.16+.21*seed,.51+.48*seed,u));
    }
    vec3 ice=mix(vec3(.62,.87,1.),vec3(.25,.47,.85),smoothstep(.025,.64,u));
    vec3 mist=vec3(.12,.29,.53)*soft(v/1.12)*wake;
    vec3 tail=ice*(strands*.67+cloud)*exp(-u*1.5)+mist+
              pearl*.69*soft(v/.60)*exp(-d/35.);
    return (head+tail*smoothstep(0.,5.,d))*(1.-smoothstep(.82,1.,u));
}
vec3 plume(float d,float side){
    const float len=525.;
    float u=sat(d/len);
    if(d>len)return vec3(0.);
    // A pressure front moves through a full-length jet. Each section blooms
    // when the impulse arrives, then settles to its steady cross-section.
    float elapsed=time-.045-.135*u;
    float lit=smoothstep(-.008,.026,elapsed);
    if(lit<=0.)return vec3(0.);
    float surge=soft((elapsed-.043)/.049);
    float a=max(u,0.0001);
    // Broad pear-shaped envelope, widest a third of the way down the column.
    float radius=462.*pow(a,.91)*pow(1.-u,2.22);
    radius*=mix(.14,1.,smoothstep(-.01,.047,elapsed))*(1.+.46*surge);
    float y=side;
    float axis=0.,layers=0.,halo=0.,skin=0.;
    float downstream=smoothstep(.015,.36,u);
    for(int i=0;i<6;i++){
        if(i>=mouthCount && i>0)break;
        vec3 m=vec3(0.);
        if(i<mouthCount)m=mouths[i];
        float dist=d+m.x;
        float root=smoothstep(-1.4,2.,dist);
        float center=(m.y+m.z*17.*(1.-exp(-max(0.,dist)/19.)))*(1.-downstream);
        float v=y-center;
        float aa=max(.58,.52*fwidth(v));
        float coreWidth=max(aa,3.6*(1.-u)+.50);
        axis=max(axis,root*soft(v/coreWidth)*1.24);
        float inner=max(2.1,2.+radius*.24);
        layers=max(layers,root*soft(v/(inner*1.16)));
        float turbulence=noise2(vec2(dist*.017,v*.044));
        float outer=max(2.2,radius+2.2);
        float rel=v/(outer*(.985+.045*turbulence));
        // Feather the optical limb, which would otherwise alias in distant views.
        float haze=.5*shell(rel*.94)+.32*shell(rel)+.18*shell(rel*1.09);
        skin=max(skin,root*(haze*.91+.24*chord(rel))*(.81+.32*turbulence));
        halo=max(halo,root*soft(v/(3.+outer*1.40))*(.86+.14*turbulence));
    }
    float tip=1.-smoothstep(.77,1.,u);
    float fade=1.-smoothstep(.66,1.,u);
    // Advect long density streaks down the middle sheath in jet coordinates.
    // Keep their cross-section fixed as successive bright packets overtake it.
    float v=y/max(radius,3.);
    float middle=smoothstep(3.9,8.,abs(y))*(1.-smoothstep(.22,.44,abs(v)))*
                 smoothstep(.018,.10,u)*(1.-smoothstep(.68,.93,u));
    float stream=noise2(vec2((d-710.*time)/42.,v*9.2));
    float fine=noise2(vec2((d-810.*time)/23.,v*16.+.35*stream));
    float streak=smoothstep(.31,.78,.65*stream+.35*fine);
    vec3 gas=volume(d,y,radius,u)*.82*(mouthCount>0?smoothstep(.045,.27,u):1.);
    vec3 light=vec3(.89,.95,1.)*axis*mix(1.,.42,u)*tip+
               vec3(.52,.73,.98)*layers*.68*tip+
               vec3(.27,.40,.64)*skin*.46*fade+
               vec3(.10,.15,.29)*halo*.57*fade;
    // The streaks only modulate the existing blue-white jet between the
    // core and the mantle. Their passage changes neither boundary.
    light+=gas+vec3(.14,.32,.54)*(streak-.43)*middle*fade;
    float hot=length(vec2(d*.8,side));
    // An overexposed nozzle falls off into blue haze before the main
    // volume opens. Its bright footprint stays attached to the engine.
    float flare=mouthCount==0?1.:smoothstep(.03,.14,u);
    light+=flare*(vec3(.51,.74,1.)*.59*exp(-length(vec2(d*.61,side))/14.)
           +vec3(.18,.31,.65)*.39*soft(side/29.)*soft(d/69.));
    light+=pearl*recoil*(2.4*exp(-hot/2.3)+.60*exp(-hot/6.2));
    light+=vec3(.66,.88,1.)*(1.05*exp(-hot/3.5)+.30*exp(-hot/11.))*
           (mouthCount==0?1.:0.);
    // Beads share four helical paths. Depth determines which sparks shine through the gas.
    float sparkMask=smoothstep(.025,.12,u)*(1.-smoothstep(.81,.99,u))*smoothstep(.035,.16,elapsed);
    for(int i=0;i<4;i++){
        float k=float(i),spacing=9.5;
        float travel=(d-183.*time)/spacing+k*.37;
        float cell=floor(travel),h=hash(cell+71.*k),h2=hash(cell+173.+39.*k);
        float dx=(fract(travel)-.5-.23*(h-.5))*spacing;
        float phase=(d-dx)*.014-time*1.12+k*1.5707963;
        float orbit=radius*1.07+1.6;
        float dy=y-orbit*sin(phase);
        float nearSide=.5+.5*cos(phase);
        float sparkWidth=max(.72,.50*fwidth(side));
        vec2 off=vec2(dx/(1.40+.61*h2),dy/sparkWidth);
        float ember=soft(length(off))+.16*exp(-length(off)*.58);
        float flick=.69+.31*sin(7.*time+6.28*h2);
        light+=mix(gold,champagne,.24+.50*h2)*ember*(.35+.85*nearSide)*
               (.61+.58*h)*flick*sparkMask;
    }
    light*=lit*(1.+.48*surge);
    return light;
}
// Load the center of the slit as the head moves away. At detachment the
// free lip obeys a damped spring starting at full extension and zero velocity.
float lipDisplacement(){
    const float extension=24.;
    if(passage.w<=0.)return extension*smoothstep(0.,1.,passage.x);
    float dt=passage.w;
    return extension*exp(-8.7*dt)*(cos(22.*dt)+.39545*sin(22.*dt))*
           (1.-smoothstep(.42,.57,dt));
}
vec3 crossingJet(){
    const float fullLength=525.;
    float d=-local.x,age=params.x,travel=params.z;
    float through=passage.x;
    if(through>=1.){
        float release=min(travel,passage.y);
        float len=min(540.,max(0.,release-24.*passage.z)+.42*(travel-release));
        return meteor(d,local.y,len,age);
    }
    // Measure the two sections against the same moving throat. A material
    // point reaches the lip at s=through and then moves on with the bright head.
    float front=max(0.,travel-lipDisplacement()*passage.z);
    float ahead=front-d;
    float len=front+(1.-through)*fullLength;
    if(d>=len)return vec3(0.);
    float material=d;
    if(d>0.)material=through*fullLength*(ahead>0.?d/max(.001,front):1.)-min(0.,ahead);
    float pinch=1.-.77*smoothstep(0.,.09,age)*soft(ahead/34.);
    float swept=smoothstep(0.,.11,age)*smoothstep(0.,min(38.,.48*front+.001),ahead);
    vec3 incoming=plume(material,local.y/pinch);
    if(swept<=0.)return incoming;
    return mix(incoming,meteor(d,local.y,len,age),swept);
}
// Each pressure front leaves the mouth in its own plane. Its axial coordinate
// is foreshortened with the slit; its projected normal drives scene refraction.
vec3 aperture(){
    float age=max(0.,params.x),hit=smoothstep(0.,.19,age);
    float hold=1.-recoil;
    vec2 p=local;
    float r=length(p),angle=atan(p.y,p.x+.0001);
    vec2 radial=p/max(r,1.),shift=vec2(0.);
    float crest=0.,mist=0.;
    // As on the Kshatriya ribbon the sharp front leads a wider trailing band.
    // Use Xi's travelling pressure profile to refract the actual scene beneath it.
    const float interval=.57, speed=122.;
    float newest=floor(age/interval);
    for(int i=0;i<4;i++){
        float emission=newest-float(i);
        if(emission<0.)continue;
        float launchRadius=mix(5.,55.,hit);
        float radius=launchRadius+speed*(age-emission*interval);
        float spread=sat((radius-launchRadius)/175.);
        float inView=smoothstep(0.,9.,radius-launchRadius)*(1.-smoothstep(173.,235.,radius));
        // After the stern clears, individual crests travel back to the gate.
        // The aperture itself keeps its diameter throughout the pressure train.
        float returnStart=.22*sat(radius/225.);
        float folded=radius-255.*max(0.,recoil-returnStart)/(1.-returnStart);
        if(inView<=0. || folded<=0.)continue;
        float aspect=mix(mouth.x/max(mouth.y,1.),.265,spread);
        float side=p.y/max(16.,folded);
        float flex=spread*hold*(5.8*sin(3.1*side+emission*.91)+
                       2.8*sin(6.3*side-emission*.71+age*.40));
        vec2 proj=vec2((p.x-flex)/aspect,p.y);
        float pr=length(proj);
        vec2 dir=proj/max(1.,pr);
        float a=atan(proj.y,proj.x+.0001);
        vec2 grad=vec2(dir.x/aspect,dir.y);
        float slope=max(1.,length(grad));
        vec2 normal=grad/slope;
        float roll=noise2(dir*3.2+vec2(emission*1.83,age*.27));
        float warp=(sin(3.*a+.7*emission)+.48*sin(5.*a-emission*.8))*
                   (1.4+6.8*spread)*hold;
        float dist=(pr-folded-warp)/slope;
        float blur=1.4+spread*(3.8+4.*roll);
        // The trailing edge splits into thin veils then diffuses. Illuminate
        // coherent sectors so the outer arcs separate into drifting wisps.
        float visibility=mix(.52,1.,roll)*mix(1.,smoothstep(.19,.70,roll),.88*spread);
        float gain=inView*smoothstep(3.,15.,folded)*visibility;
        float line=soft(dist/blur),back=soft((dist+1.6*blur)/(blur*2.35));
        float veil=soft((dist+blur*(2.1+3.3*roll))/(blur*(.60+roll)));
        float curl=sin(recoil*3.14159);
        vec2 push=normal*(1.-2.*recoil)+vec2(-normal.y,normal.x)*curl;
        shift+=push*gain*(8.5*line-5.8*back);
        crest+=gain*(.55*line+.23*veil)*(1.-.55*spread);
        mist+=gain*(.42*back+.21*soft(dist/(blur*3.6)))*(.55+roll);
    }
    float envelope=1.-smoothstep(210.,244.,r);
    shift*=envelope*hit;
    float size=mouth.y;
    float flex=lipDisplacement()*(.16+.84*soft(p.y/(.64*size)));
    vec2 lipPos=vec2(p.x-flex,p.y);
    vec2 edge=vec2(lipPos.x*size/max(.001,mouth.x),lipPos.y);
    float disk=length(edge);
    float a=atan(edge.y,edge.x+.0001);
    // Screen-space placement alone cannot tell which half of the ring falls
    // inside the deck. Sample the assembled hull exactly where it crosses.
    float occupied=0.;
    if(hullSection.w>.5){
        vec2 uv=vec2(hullSection.x,.5+p.y*hullSection.y);
        float dy=2.*hullSection.z;
        occupied=.50*texture2D(sectionMask,uv).a+
                 .25*(texture2D(sectionMask,uv+vec2(0.,dy)).a+
                      texture2D(sectionMask,uv-vec2(0.,dy)).a);
    }
    float approaching=1.-smoothstep(-.65*mouth.x,.32*mouth.x,lipPos.x);
    float visibleRim=1.-occupied*approaching;
    shift+=radial*(8.*hit*exp(-abs(disk-size)/19.))*hold;
    vec2 pixel=gl_FragCoord.xy-crop.xy;
    vec3 base=texture2D(scene,clamp(pixel,vec2(.5),extent-.5)/crop.zw).rgb;
    vec3 bent=texture2D(scene,clamp(pixel+basis.xy*shift.x+basis.zw*shift.y,vec2(.5),extent-.5)/crop.zw).rgb;
    float dark=(1.-smoothstep(size-1.4,size+1.,disk))*hit;
    float flare=pow(max(0.,cos(angle*8.+.6*sin(angle*3.+.31))),16.);
    float skirt=exp(-abs(disk-size)/22.)*hit;
    vec3 color=bent+(vec3(.72,.50,.25)*(.40+.66*flare)*skirt+
               champagne*crest*.47+vec3(.58,.41,.27)*mist*.32)*hit*envelope;
    vec3 cavity=vec3(.003,.004,.008)+vec3(.051,.034,.029)*pow(sat(disk/size),4.);
    color=mix(color,cavity,dark);
    // The incoming gas illuminates only the throat it enters. The starfield
    // and aperture use the same composite before, during and after swallowing.
    float aft=max(0.,-lipPos.x);
    float spread=3.8+.23*aft;
    float flow=exp(-aft/(26.+.40*feed.y))*(1.-smoothstep(0.,12.,lipPos.x));
    float throat=soft(p.y/(4.+.14*mouth.y))*feed.x;
    float incoming=1.-passage.x;
    // Transmit the original ray through the narrow gas channel. Refracting
    // it here would sample the dark side of the lip and sever the white core.
    float tether=1.-smoothstep(.76,1.,passage.x);
    color=mix(color,base,dark*throat*tether);
    float strands=0.;
    for(int i=0;i<3;i++){
        float k=float(i)-1.;
        float bend=k*spread+.23*spread*sin(aft*.094+time*6.+k*2.1);
        strands+=soft((p.y-bend)/(1.2+.032*aft));
    }
    color+=feed.x*incoming*flow*(sky*.48*strands+vec3(.22,.53,.84)*soft(p.y/spread)*.43);
    float line=abs(disk-size);
    float lip=.65+.35*cos(a+age*.6);
    float reflection=feed.x*incoming*soft(p.y/(14.+10.*recoil))*approaching;
    vec3 rimTint=mix(champagne,vec3(.69,.88,1.),reflection);
    color+=(rimTint*soft(line/2.5)+mix(gold,sky,reflection)*.53*exp(-line/8.5))*lip*hit*visibleRim;
    color+=sky*.32*reflection*exp(-line/14.)*visibleRim;
    for(int i=0;i<4;i++){
        float k=float(i),outer=size+(6.+12.*k+3.*k*k)*(1.-feed.z);
        float arc=smoothstep(.08*k-.12,.13*k+.09,.56+.34*sin(a*(3.+k)+k*2.+age*.6)+.17*sin(a*9.-age));
        float gap=abs(disk-outer);
        color+=(champagne*soft(gap/(1.4+.12*k))+gold*.23*exp(-gap/4.5))*arc*
               exp(-k*.60)*.80*visibleRim*(1.-.66*hit*params.z);
    }
    float point=(1.-hit)+feed.z;
    color+=champagne*point*(1.35*exp(-r/3.)+.20*exp(-r/12.));
    // Hot tips travel down the last crease and merge into one afterimage.
    float tipDist=length(vec2(p.x,abs(p.y)-size));
    float tipLight=.64*exp(-tipDist/2.2)+.19*exp(-tipDist/6.);
    float crease=soft(p.x/1.15)*(1.-smoothstep(size,size+2.,abs(p.y)));
    color+=mix(champagne,gold,feed.z*.55)*(tipLight+.53*crease*feed.z)*smoothstep(0.,.20,feed.z);
    color+=champagne*(.09+.46*flare)*exp(-r/(17.+24.*point))*(1.-dark)*params.y;
    return mix(base,color,params.y*params.w);
}
// A single crest at the extinguished head. Its long axis lies in the
// aperture plane; the shorter axis and the refraction rotate with the flight.
vec3 cometWave(){
    float age=params.x,spread=1.-pow(1.-age,2.);
    float radius=mix(1.5,173.,spread),aspect=mix(.18,.285,spread);
    vec2 q=vec2(local.x/aspect,local.y);
    vec2 dir=q/max(length(q),.01);
    float a=atan(q.y,q.x+.0001);
    float roll=noise2(dir*3.6+vec2(.8,age*.7));
    float bend=(sin(3.*a+.7)+.43*sin(5.*a-.4))*spread*3.;
    vec2 grad=vec2(dir.x/aspect,dir.y);
    float slope=max(1.,length(grad));
    float d=(length(q)-radius-bend)/slope;
    float width=.95+2.7*spread,crest=soft(d/width);
    float veil=soft((d+width*(1.7+roll))/(width*2.5));
    float power=smoothstep(0.,.055,age)*(1.-smoothstep(.18,1.,age))*
                mix(.76,1.,roll)*mix(1.,smoothstep(.16,.72,roll),spread*.72)*params.w;
    vec2 shift=(grad/slope)*(crest-.62*veil)*6.*power;
    vec2 pixel=gl_FragCoord.xy-crop.xy+basis.xy*shift.x+basis.zw*shift.y;
    vec3 bg=texture2D(scene,clamp(pixel,vec2(.5),extent-.5)/crop.zw).rgb;
    float ember=exp(-length(local)/3.)*(1.-smoothstep(0.,.32,age));
    return bg+power*(champagne*(.82*crest+.07*veil)+gold*.34*veil)+champagne*ember*params.w;
}
vec3 shedRing(){
    float age=params.x,rad=26.+40.*age;
    vec2 p=vec2((local.x-local.y*.057)/.16,local.y);float a=atan(p.y,p.x+.001);
    float flow=noise2(vec2(cos(a)*3.7-age*1.4,sin(a)*3.7+time*.7));
    float r=length(p)-rad-(1.2+2.1*age)*sin(3.*a+time*3.)-2.*(flow-.5);
    float rim=.5+.5*cos(a+.65);
    float broad=.15+.85*rim;
    return (vec3(.47,.66,.85)*soft(r/(4.8+4.*flow))*broad+
            vec3(.24,.39,.61)*soft((r+4.)/14.)*(.45+.55*rim))*(.42+.85*flow)*
           smoothstep(0.,.13,age)*(1.-smoothstep(.25,1.,age));
}
vec3 exitRefraction(){
    vec2 p=local;
    float age=params.x;
    vec2 plane=vec2(p.x/.32,p.y);
    float r=length(plane);
    float envelope=1.-smoothstep(65.,143.,length(p));
    envelope*=1.-smoothstep(78.,124.,abs(p.x));
    float warp=sin(p.y*.044+age*5.)*3.+sin(p.y*.081-age*2.)*1.35;
    // The bow pushes the background forward. Broader pressure waves propagate
    // across the field and a narrow moving crease refracts the exposed armor.
    float crest=sin(r*.091-age*14.+warp*.19)*exp(-abs(r-81.*age)/67.);
    float crease=soft((p.x-warp)/18.)*soft(p.y/78.);
    vec2 slope=vec2(plane.x/.32,plane.y);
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
        float spread=sat(radius/178.),aspect=mix(.17,.31,spread);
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
        shift+=gradient/slope*(soft(d)-.72*soft((d+1.55)/1.36))*smoothstep(0.,.09,dt)*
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
    float spread=exp(-r/68.)*fan;
    float core=exp(-length(vec2(p.x,p.y*1.14))/7.6);
    vec3 light=vec3(.12,.41,1.)*(1.28*spread+.78*rays*exp(-r/84.))+
               vec3(.39,.86,1.)*(.97*exp(-r/26.)*fan)+vec3(.93,.99,1.)*2.3*core;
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
void main(){
    if(pass==7){gl_FragColor=vec4(arrival(),1.);return;}
    if(pass==6){gl_FragColor=vec4(crossingJet()*params.w,0.);return;}
    if(pass==5){gl_FragColor=vec4(cometWave(),1.);return;}
    if(pass==1){gl_FragColor=vec4(aperture(),1.);return;}
    if(pass==3){gl_FragColor=vec4(exitRefraction(),1.);return;}
    if(pass==4){
        float heat=local.x*soft(local.y*1.65)*params.w;
        gl_FragColor=vec4(mix(gold,pearl,.76*heat)*heat,0.);return;
    }
    vec3 c;
    if(pass==0)c=plume(-local.x,local.y);else c=shedRing();
    gl_FragColor=vec4(c*params.w,0.);
}
