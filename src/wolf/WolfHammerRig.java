package wolf;

import org.json.JSONArray;
import org.json.JSONException;

/** Rebuilds the keyed hammer rig from its sprite registration points between animation frames. */
final class WolfHammerRig {
    private final float[][] frames;
    private final float[][][] upper;
    private final int[] shoulders, forearms, sides;
    private final int shaft, gripStart, gripEnd;
    private final int[][] spans;
    // Offsets in each digit's own axes; the shaft is registered to the driving (right) wrist.
    private final float[][] wristOffsets;
    private final double[] upperX=new double[2], upperY=new double[2], foreX=new double[2], foreY=new double[2];
    private final double[] wristX=new double[2], wristY=new double[2];
    private double gripCross, gripAlong, shaftCorrection;
    private int first, second;
    private float blend;

    WolfHammerRig(JSONArray aligned,JSONArray grip,float[][] frames,float[][][] upper,
                  int[] shoulders,int[] forearms,int[] sides,int shaft) throws JSONException {
        this.frames=frames; this.upper=upper; this.shoulders=shoulders; this.forearms=forearms;
        this.sides=sides; this.shaft=shaft;
        gripStart=grip==null?-1:grip.getInt(0);
        gripEnd=grip==null?-1:grip.getInt(1);
        spans=new int[aligned.length()][2];
        for(int i=0;i<spans.length;i++){
            JSONArray span=aligned.getJSONArray(i);
            spans[i][0]=span.getInt(0); spans[i][1]=span.getInt(1);
        }
        wristOffsets=new float[frames.length][sides.length*2];
        for(int i=0;i<frames.length;i++){
            float[] row=frames[i];
            for(int side=0;side<2;side++){
                int f=3*forearms[side], sign=side==0?1:-1;
                double a=Math.toRadians(row[f+2]), c=Math.cos(a), s=Math.sin(a);
                wristX[side]=row[f]+c*sign*3.5-s*15;
                wristY[side]=row[f+1]+s*sign*3.5+c*15;
            }
            for(int part=0;part<sides.length;part++){
                int side=part==shaft?1:sides[part];
                if(side<0 || part==forearms[side])continue;
                int p=part*3;
                double a=Math.toRadians(row[p+2]), c=Math.cos(a), s=Math.sin(a);
                double dx=row[p]-wristX[side], dy=row[p+1]-wristY[side];
                wristOffsets[i][2*part]=(float)(c*dx+s*dy);
                wristOffsets[i][2*part+1]=(float)(-s*dx+c*dy);
            }
            if(i==gripStart){
                double a=Math.toRadians(row[shaft*3+2]), c=Math.cos(a), s=Math.sin(a);
                double dx=wristX[0]-wristX[1], dy=wristY[0]-wristY[1];
                gripCross=c*dx+s*dy;
                gripAlong=-s*dx+c*dy;
            }
        }
    }

    private static float mix(float a,float b,float t){return a+(b-a)*t;}
    private static float turn(double from,double to){return (float)Math.IEEEremainder(to-from,360);}
    private float angle(float a,float b){return a+turn(a,b)*blend;}

    boolean sample(float tick){
        boolean active=false;
        for(int[] span:spans)if(tick>=span[0] && tick<=span[1]){active=true;break;}
        if(!active)return false;
        first=(int)tick; second=Math.min(first+1,frames.length-1); blend=tick-first;
        float[] a=frames[first], b=frames[second];
        for(int side=0;side<2;side++){
            int cap=3*shoulders[side], f=3*forearms[side], sign=side==0?1:-1;
            double r=Math.toRadians(angle(a[cap+2],b[cap+2])), c=Math.cos(r), s=Math.sin(r);
            double capPin=side==0?2:-4;
            double socketX=mix(a[cap],b[cap],blend)+c*capPin-s*5.5;
            double socketY=mix(a[cap+1],b[cap+1],blend)+s*capPin+c*5.5;
            r=Math.toRadians(angle(upper[first][side][2],upper[second][side][2])); c=Math.cos(r); s=Math.sin(r);
            upperX[side]=socketX-c*sign*2.5-s*4.5;
            upperY[side]=socketY-s*sign*2.5+c*4.5;
            double elbowX=socketX-c*sign*3-s*9, elbowY=socketY-s*sign*3+c*9;
            r=Math.toRadians(angle(a[f+2],b[f+2])); c=Math.cos(r); s=Math.sin(r);
            foreX[side]=elbowX-c*sign*6-s*10.5; foreY[side]=elbowY-s*sign*6+c*10.5;
            wristX[side]=foreX[side]+c*sign*3.5-s*15;
            wristY[side]=foreY[side]+s*sign*3.5+c*15;
        }
        shaftCorrection=0;
        if(tick>=gripStart && tick<=gripEnd){
            // Preserve the transverse wrist spacing. The off hand may slide along the shaft.
            double dx=wristX[0]-wristX[1], dy=wristY[0]-wristY[1];
            double along=Math.copySign(Math.sqrt(Math.max(0,dx*dx+dy*dy-gripCross*gripCross)),gripAlong);
            double solved=Math.toDegrees(Math.atan2(dy,dx)-Math.atan2(along,gripCross));
            shaftCorrection=turn(angle(a[shaft*3+2],b[shaft*3+2]),solved);
        }
        return true;
    }

    /** Called after sample, for hand layers and the shaft. Used by both render and contact. */
    void attachment(int part,float[] out,int at){
        int side=part==shaft?1:sides[part], p=part*3, k=part*2;
        float yaw=(float)(angle(frames[first][p+2],frames[second][p+2])+shaftCorrection);
        double r=Math.toRadians(yaw), c=Math.cos(r), s=Math.sin(r);
        float x=mix(wristOffsets[first][k],wristOffsets[second][k],blend);
        float y=mix(wristOffsets[first][k+1],wristOffsets[second][k+1],blend);
        out[at]=(float)(wristX[side]+c*x-s*y); out[at+1]=(float)(wristY[side]+s*x+c*y);
        out[at+2]=yaw;
    }

    void apply(float tick,float[] local){
        if(!sample(tick))return;
        for(int side=0;side<2;side++){
            int up=(sides.length+side)*3, f=forearms[side]*3;
            local[up]=(float)upperX[side]; local[up+1]=(float)upperY[side];
            local[f]=(float)foreX[side]; local[f+1]=(float)foreY[side];
        }
        for(int part=0;part<sides.length;part++){
            int side=part==shaft?1:sides[part];
            if(side>=0 && part!=forearms[side])attachment(part,local,part*3);
        }
    }
}
