package wolf;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * Map the two Moci mace sets onto the remastered shoulders without baking a
 * second set of grip timings. All coordinates below are combat sprite pixels.
 * The input is the interpolated source rig after recoil, carry and handover.
 */
final class WolfMaceRig {
    private static final double UPPER = Math.hypot(15.5,6);
    private static final double FORE = Math.hypot(8,28);
    private static final double INV_ELBOW_FACTOR = 1.0 / (2 * UPPER * FORE);
    private static final double BEND = Math.toDegrees(Math.atan2(15.5,6)-Math.atan2(8,28));
    private static final double LOWER = BEND-60;
    private final int torso, shaft, pack, tail;
    private final int[] shoulders, forearms, attached;
    final WolfMaceHand[] hands = new WolfMaceHand[2];
    final float[] alpha;
    private final boolean giant;
    private final float[][] frames;
    private final float[] probe;
    private final Arm[] arms={new Arm(1),new Arm(-1)};
    final float[] source;
    float gripStation;

    static float minGrip(boolean giant){return giant ? -103f : -87f;}
    static float maxGrip(boolean giant){return giant ? 3f : 21f;}

    WolfMaceRig(JSONObject clip, int[] sides, int[] shoulders, int[] forearms,
                int torsoPart, int tailPart, int packPart, float[][] frames) throws JSONException {
        this.frames=frames;
        this.shoulders=shoulders;
        this.forearms=forearms;
        torso=3*torsoPart;
        tail=3*tailPart;
        pack=3*packPart;
        int weapon=clip.getInt("maceShaft");
        shaft=3*weapon;
        giant=clip.getJSONArray("parts").getJSONObject(weapon).getJSONArray("size").getDouble(1)>250;
        attached=sides.clone();
        attached[weapon]=1;
        for(int fore:forearms)attached[fore]=-1;
        source=new float[3*(sides.length+2)];
        probe=new float[source.length];
        alpha=new float[sides.length];
        java.util.Arrays.fill(alpha,1f);
        for(int side=0;side<2;side++)hands[side]=new WolfMaceHand(clip.getJSONArray("maceHands").getJSONObject(side));
    }

    void startFrom(WolfMaceRig previous){
        for(int side=0;side<2;side++)hands[side].startFrom(previous.hands[side]);
    }

    private static double clamp(double v,double low,double high){return Math.min(high,Math.max(low,v));}
    private static double fade(double v){
        double u=clamp(v,0,1);
        return u*u*(3-2*u);
    }

    private static final class Arm {
        final int sign;
        double oldX,oldY,x,y,elbowX,elbowY;
        double sx,sy,a,b;
        Arm(int sign){this.sign=sign;}

        // Polar bearing of the wrist about the PSD socket before shoulder rotation.
        private double shoulder(double bearing,double bend){
            double r=Math.toRadians(bend);
            double lateral=15.5+8*Math.cos(r)+28*Math.sin(r);
            double forward=6+28*Math.cos(r)-8*Math.sin(r);
            return clamp(bearing-Math.toDegrees(Math.atan2(lateral,forward)),-75,75);
        }

        private double limit(double a,double b){
            double w=fade(Math.abs(a) * .05);
            double low=a>=0?LOWER:-75-a;
            double high=a>=0?75-a:-a;
            return clamp(b,-50+w*(low+50),90+w*(high-90));
        }

        void readWrist(float[] p,int fore){
            double old=Math.toRadians(p[fore+2]);
            oldX=p[fore]+sign*3.5*Math.cos(old)-15*Math.sin(old);
            oldY=p[fore+1]+sign*3.5*Math.sin(old)+15*Math.cos(old);
        }

        void solve(float[] p,int chest,int cap,int upper,int fore,double c,double s,double offsetX,double offsetY){
            sx=p[chest]-sign*18.5*c+11*s;
            sy=p[chest+1]-sign*18.5*s-11*c;
            double dx=oldX+offsetX-sx,dy=oldY+offsetY-sy;
            double bearing=Math.toDegrees(Math.atan2(-sign*(dx*c+dy*s),dy*c-dx*s));
            double cosB=(dx*dx+dy*dy-UPPER*UPPER-FORE*FORE) * INV_ELBOW_FACTOR;
            b=BEND-Math.toDegrees(Math.acos(clamp(cosB,-1,1)));
            // Project on the same ray. Zero bend is legal for every shoulder angle.
            if(limit(shoulder(bearing,b),b)!=b){
                double low=0,high=b;
                for(int step=0;step<17;step++){
                    double mid=(low+high)*.5;
                    if(limit(shoulder(bearing,mid),mid)==mid)low=mid;
                    else high=mid;
                }
                b=low;
            }
            a=shoulder(bearing,b);
            place(p,cap,p[chest]-sign*26.5*c+5.5*s,p[chest+1]-sign*26.5*s-5.5*c,p[chest+2]);
            pose(p,chest,upper,fore);
        }

        // Rotate about the shoulder to preserve the authored distance between
        // sockets. At a joint limit the elbow must follow the shoulder too.
        void fitSpan(float[] p,int chest,int upper,int fore,Arm other,double span,double weight){
            double error=Math.hypot(x-other.x,y-other.y)-span;
            if(Math.abs(error)<.0001)return;
            double slope=sign*((y-other.y)*(x-sx)-(x-other.x)*(y-sy));
            double start=a,bend=b;
            double end=clamp(a-Math.copySign(13,error*slope),-75,75);
            double target=span+error*(1-weight);
            double low=start,high=end,best=start;
            for(int i=0;i<17;i++){
                a=i==0 ? end : (low+high)*.5;
                b=limit(a,bend);
                pose(p,chest,upper,fore);
                double diff=Math.hypot(x-other.x,y-other.y)-target;
                if(i==0 && diff*error>=0){
                    if(Math.abs(diff)<Math.abs(error*weight))best=a;
                    break;
                }
                best=a;
                if(diff*error>0)low=a;
                else high=a;
            }
            a=best;
            b=limit(a,bend);
            pose(p,chest,upper,fore);
        }

        private void pose(float[] p,int chest,int upper,int fore){
            double ua=p[chest+2]+sign*a, fa=ua+sign*b;
            double cu=Math.cos(Math.toRadians(ua)),su=Math.sin(Math.toRadians(ua));
            double cf=Math.cos(Math.toRadians(fa)),sf=Math.sin(Math.toRadians(fa));
            place(p,upper,sx-sign*8.5*cu-4*su,sy-sign*8.5*su+4*cu,ua);
            double ex=sx-sign*15.5*cu-6*su,ey=sy-sign*15.5*su+6*cu;
            place(p,fore,ex-sign*4.5*cf-3.5*sf,ey-sign*4.5*sf+3.5*cf,fa);
            elbowX=ex;
            elbowY=ey;
            x=ex-sign*8*cf-28*sf;
            y=ey-sign*8*sf+28*cf;
        }
    }

    private static void place(float[] p,int index,double x,double y,double angle){
        p[index]=(float)x;
        p[index+1]=(float)y;
        p[index+2]=(float)angle;
    }

    private void solve(float[] p,float tick,int onlyColumn,float blend){
        double r=Math.toRadians(p[torso+2]),c=Math.cos(r),s=Math.sin(r);
        if(onlyColumn<0){
            if(pack>=0)place(p,pack,p[torso]+23.5*s,p[torso+1]-23.5*c,p[torso+2]);
            if(tail>=0)place(p,tail,p[torso]+c+37*s,p[torso+1]+s-37*c,p[torso+2]);
        }
        Arm left=arms[0],right=arms[1];
        left.readWrist(p,3*forearms[0]);
        right.readWrist(p,3*forearms[1]);

        float[] opacity=onlyColumn<0 ? alpha : null;
        WolfMaceHand support=hands[0],drive=hands[1];
        double both=support.prepare(p,tick,p[shaft+2],blend,opacity);
        drive.prepare(p,tick,p[shaft+2],blend,opacity);
        double yaw=Math.toRadians(p[shaft+2]),cx=Math.cos(yaw),sy=Math.sin(yaw);
        double gapX=left.oldX-right.oldX,gapY=left.oldY-right.oldY;
        double station=(right.oldY-p[shaft+1])*cx-(right.oldX-p[shaft])*sy;
        double spacing=gapY*cx-gapX*sy;
        // A hand may still overlap the handle visually during release.
        // Let the arm follow its own path as soon as the grip opens.
        both*=both*fade((30-Math.abs(gapX*cx+gapY*sy)) * (1.0 / 18.0));
        // Preserve the authored slide between contact points, allowing each
        // wrist its own offset for the selected PSD grip.
        double across=drive.pinX-support.pinX;
        double along=spacing+drive.pinY-support.pinY;
        double dx=cx*across-sy*along,dy=sy*across+cx*along;
        right.solve(p,torso,3*shoulders[1],3*(attached.length+1),3*forearms[1],c,s,0,0);
        left.solve(p,torso,3*shoulders[0],3*attached.length,3*forearms[0],c,s,
                both*(right.x+dx-left.oldX),both*(right.y+dy-left.oldY));
        double correction=0;
        if(both>0){
            right.solve(p,torso,3*shoulders[1],3*(attached.length+1),3*forearms[1],c,s,
                    both*(left.x-dx-right.oldX),both*(left.y-dy-right.oldY));
            double distance=Math.hypot(across,along);
            int side=along>0 ? 0 : 1;
            arms[side].fitSpan(p,torso,3*(attached.length+side),3*forearms[side],arms[1-side],distance,both);
            if(Math.abs(Math.hypot(left.x-right.x,left.y-right.y)-distance)>.0001){
                side=1-side;
                arms[side].fitSpan(p,torso,3*(attached.length+side),3*forearms[side],arms[1-side],distance,both);
            }
            double wx=left.x-right.x,wy=left.y-right.y;
            double span=Math.sqrt(Math.max(0,wx*wx+wy*wy-across*across));
            double turn=Math.atan2(wy,wx)-Math.atan2(Math.copySign(span,along),across)-yaw;
            correction=Math.IEEEremainder(turn,Math.PI*2)*both;
        }
        double ca=Math.cos(yaw+correction),sa=Math.sin(yaw+correction);
        double actual=(left.y-right.y)*ca-(left.x-right.x)*sa+support.pinY-drive.pinY;
        // Shift both sockets together at the pommel and at the head.
        double low=minGrip(giant)-both*Math.min(0,actual);
        double high=maxGrip(giant)-both*Math.max(0,actual);
        station=clamp(station,low,high);
        if(onlyColumn<0)gripStation=(float)station;
        double localY=drive.pinY-station;
        double turn=Math.toDegrees(correction);
        place(p,shaft,right.x+ca*drive.pinX-sa*localY,right.y+sa*drive.pinX+ca*localY,p[shaft+2]+turn);
        if(onlyColumn!=shaft){
            drive.place(p,turn);
            support.place(p,turn);
        }
    }

    void returnGrip(float[] p,float caughtStation,float angle,float blend){
        Arm drive=arms[1];
        drive.readWrist(p,3*forearms[1]);
        double rest=Math.toRadians(p[shaft+2]);
        double held=(drive.oldY-p[shaft+1])*Math.cos(rest)-(drive.oldX-p[shaft])*Math.sin(rest);
        double station=caughtStation+blend*(held-caughtStation);
        double yaw=Math.toRadians(angle);
        place(p,shaft,drive.oldX+station*Math.sin(yaw),drive.oldY-station*Math.cos(yaw),angle);
    }

    void apply(float[] p,float tick,float blend){
        System.arraycopy(p,0,source,0,p.length);
        solve(p,tick,-1,blend);
    }

    // The original grip uses the right elbow for kickback and the right
    // shoulder as a pivot for torso recoil. Apply both in source coordinates.
    void applyLoad(float[] p,float bend,float roll){
        if(bend!=0f){
            int f=3*forearms[1];
            double a=Math.toRadians(p[f+2]);
            double x=p[f]-6*Math.cos(a)+10.5*Math.sin(a);
            double y=p[f+1]-6*Math.sin(a)-10.5*Math.cos(a);
            rotateGroup(p,x,y,bend,true);
        }
        if(roll!=0f){
            int cap=3*shoulders[1];
            double a=Math.toRadians(p[cap+2]);
            double x=p[cap]-4*Math.cos(a)-5.5*Math.sin(a);
            double y=p[cap+1]-4*Math.sin(a)+5.5*Math.cos(a);
            rotateGroup(p,x,y,roll,false);
        }
    }

    private void rotateGroup(float[] p,double x,double y,float angle,boolean drivingArm){
        double r=Math.toRadians(angle),c=Math.cos(r),s=Math.sin(r);
        for(int i=0;i<attached.length;i++){
            if((attached[i]==1 || i==forearms[1])!=drivingArm)continue;
            int j=i*3;
            double dx=p[j]-x,dy=p[j+1]-y;
            place(p,j,x+c*dx-s*dy,y+s*dx+c*dy,p[j+2]+angle);
        }
    }

    float[][] weaponTrack(WolfHammerRig aligned){
        float[][] track=new float[frames.length][5];
        for(int i=0;i<frames.length;i++)sample(i,aligned,shaft,0,0,track[i]);
        return track;
    }

    // The contact sweep evaluates subframes before the renderer. Use the same
    // grip solution here, including the legacy aligned-arm intervals.
    void sample(float tick,WolfHammerRig aligned,int column,float bend,float roll,float[] out){
        int i=Math.min((int)tick,frames.length-1),j=Math.min(i+1,frames.length-1);
        float a=tick-i;
        for(int k=0;k<frames[i].length;k+=3){
            for(int axis=k;axis<k+2;axis++)
                probe[axis]=frames[i][axis]+a*(frames[j][axis]-frames[i][axis]);
            probe[k+2]=frames[i][k+2]+a*(float)Math.IEEEremainder(frames[j][k+2]-frames[i][k+2],360);
        }
        if(aligned!=null)aligned.apply(tick,probe);
        applyLoad(probe,bend,roll);
        solve(probe,tick,column,1f);
        System.arraycopy(probe,column,out,0,3);
        out[3]=(float)arms[1].elbowX;
        out[4]=(float)arms[1].elbowY;
    }
}
