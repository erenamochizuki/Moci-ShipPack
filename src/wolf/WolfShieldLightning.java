package wolf;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.EmpArcEntityAPI;
import com.fs.starfarer.api.combat.ShieldAPI;
import com.fs.starfarer.api.util.Misc;
import java.awt.Color;
import java.util.ArrayList;
import org.lazywizard.lazylib.MathUtils;
import org.lwjgl.util.vector.Vector2f;

/** Supplies real contact points to the same native emitter used by claw disassembly. */
final class WolfShieldLightning {
    private final WolfShieldContest grip;
    private final Color fringe=Global.getSettings().getWeaponSpec("ioncannon").getGlowColor();
    private final ArrayList<EmpArcEntityAPI> arcs=new ArrayList<>();
    private final float[] nextPalm={0f,.095f};
    private final EmpArcEntityAPI[] handArcs=new EmpArcEntityAPI[2],bridgeArcs=new EmpArcEntityAPI[9];
    private int nextHand;
    private final float[] nextBridge=new float[9];
    private float time;

    WolfShieldLightning(WolfShieldContest grip){this.grip=grip;}
    private static float random(float a,float b){return a+(b-a)*Misc.random.nextFloat();}
    private EmpArcEntityAPI flash(Vector2f from,Vector2f to,float strength){
        float distance=Misc.getDistance(from,to);
        if(distance<2.5f)return null;
        var params=new EmpArcEntityAPI.EmpArcParams();
        params.glowColorOverride=fringe;
        params.glowSizeMult=.13f+.065f*strength;
        params.glowAlphaMult=.72f;
        params.flickerRateMult=.60f;
        params.segmentLengthMult=Math.min(.52f,.18f+.005f*distance);
        params.brightSpotFullFraction=.78f;params.brightSpotFadeFraction=.20f;
        params.nonBrightSpotMinBrightness=.81f;
        params.movementDurOverride=random(.11f,.16f);
        params.flamesOutMissiles=false;
        var arc=WolfGripEffects.discharge(grip.engine,grip.wolf,grip.target,from,to,fringe,params,
                2.15f+2.6f*strength,1.05f+1.18f*strength);
        if(arc!=null){
            arc.setFadedOutAtStart(false);
            arc.setRenderGlowAtStart(false);arc.setRenderGlowAtEnd(false);
            arcs.add(arc);
        }
        return arc;
    }
    private EmpArcEntityAPI palm(ShieldAPI shield,Vector2f seam,int hand,float pull){
        Vector2f palm=grip.palmOr(hand,null);
        if(palm==null)return null;
        float r=shield.getRadius(),angle=Misc.getAngleInDegrees(shield.getLocation(),palm);
        float seamAngle=Misc.getAngleInDegrees(shield.getLocation(),seam);
        float delta=(float)Math.IEEEremainder(angle-seamAngle,360);
        float side=Math.abs(delta)>.2f?Math.signum(delta):(hand==0?-1f:1f);
        float reach=Math.min(r*.20f,random(11f,29f)*(1f+.22f*pull));
        float bend=side*random(.28f,1f)*reach;
        float endAngle=angle+(float)Math.toDegrees(bend/r);
        if(shield.getActiveArc()<359.9f){
            float half=shield.getActiveArc()*.5f;
            float offset=(float)Math.IEEEremainder(endAngle-shield.getFacing(),360);
            endAngle=shield.getFacing()+Math.max(-half,Math.min(half,offset));
        }
        Vector2f end=MathUtils.getPointOnCircumference(shield.getLocation(),r-reach*random(.22f,.85f),endAngle);
        return flash(palm,end,random(.20f,.48f)+.22f*pull);
    }
    void advance(float dt,ShieldAPI shield,Vector2f seam,float progress){
        time+=dt;
        arcs.removeIf(EmpArcEntityAPI::isExpired);
        float width=grip.skin.openingWidth();
        float tension=Math.max(0f,Math.min(1f,.77f*progress+.23f*Math.min(1f,width/38f)));
        float finish=Math.max(0f,Math.min(1f,(tension-.91f)/.065f));
        for(int hand=0;hand<2;hand++){
            if(time<nextPalm[hand] || (tension<.40f && hand!=nextHand))continue;
            if(handArcs[hand]!=null && !handArcs[hand].isExpired())continue;
            if(tension<.40f && handArcs[1-hand]!=null && !handArcs[1-hand].isExpired())continue;
            handArcs[hand]=palm(shield,seam,hand,progress);
            nextHand=1-hand;
            nextPalm[hand]=time+random(.20f,.34f)*(1f-.66f*tension);
        }
        if(width<2f || !grip.skin.hasContacts())return;
        // Only the last loaded stretch releases a dense set of bridges together.
        // Each band owns one native arc, including its fading portion.
        int bands=1+(tension>.36f?1:0)+(tension>.60f?1:0)+(tension>.81f?1:0)
                +Math.round(5f*finish*finish);
        for(int i=0;i<bands;i++){
            if(time<nextBridge[i] || bridgeArcs[i]!=null && !bridgeArcs[i].isExpired())continue;
            float u=.12f+.83f*(i+random(.18f,.82f))/bands;
            float skew=random(.06f,.15f)*(Misc.random.nextBoolean()?1f:-1f);
            float v=Math.max(.07f,Math.min(.99f,u+skew));
            Vector2f from=grip.skin.edge(shield,seam,-1,u),to=grip.skin.edge(shield,seam,1,v);
            if(shield.isWithinArc(from) && shield.isWithinArc(to))
                bridgeArcs[i]=flash(from,to,random(.48f,.93f));
            nextBridge[i]=time+random(.17f,.25f)*(1f-.66f*tension);
        }
    }
    void close(){
        for(var arc:arcs)if(!arc.isExpired())grip.engine.removeEntity(arc);
        arcs.clear();
    }
}
