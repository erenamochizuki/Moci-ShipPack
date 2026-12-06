package data.shipsystems.scripts.travel;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.impl.combat.BaseShipSystemScript;
import com.fs.starfarer.api.plugins.ShipSystemStatsScript;
import data.scripts.weapons.units.Moci_PlatinumJump;

/** Deployment starts exclusively on a native travel-drive activation. */
public final class Moci_YamatoArrival extends BaseShipSystemScript {
    private boolean started;
    private ShipSystemStatsScript retreat;
    @Override public void apply(MutableShipStatsAPI stats,String id,State state,float level){
        if(!(stats.getEntity() instanceof ShipAPI ship) || !ship.isAlive())return;
        if(state!=State.IN && state!=State.ACTIVE && state!=State.OUT)return;
        if(retreat==null && ship.isRetreating()){
            Moci_PlatinumJump.endDeployment(ship);
            retreat=Global.getSettings().getShipSystemSpec("Moci_TravelJump").getStatsScript();
        }
        if(retreat!=null){retreat.apply(stats,id,state,level);return;}
        if(started || state==State.OUT || Global.getCombatEngine().isPaused())return;
        started=true;
        Moci_PlatinumJump.beginDeployment(ship);
    }
    @Override public void unapply(MutableShipStatsAPI stats,String id){
        started=false;
        if(retreat!=null){retreat.unapply(stats,id);retreat=null;}
    }
}
