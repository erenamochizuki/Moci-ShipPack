package wolf;

import com.fs.starfarer.api.combat.*;
import org.lwjgl.util.vector.Vector2f;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.impl.combat.BaseShipSystemScript;

public final class WolfLimitRelease extends BaseShipSystemScript {
    public static final String ID = "Moci_WolfLimitRelease";
    static final float CRUISE = 380f, SPRINT = 550f;
    static final float CADENCE = .10f, PUSH = .08f, TURN = .08f;
    static float level(ShipAPI ship) {
        if (ship == null || ship.getSystem() == null || !ID.equals(ship.getSystem().getId())) return 0f;
        return ship.getSystem().getEffectLevel();
    }

    // Authored recovery poses per combat second. Only links with a successor use this clock.
    static float linkRate(ShipAPI ship) {
        return 1.25f + 2.75f * level(ship);
    }

    // The mobile-suit identity hullmod contributes permanent flat speed before the system.
    static float cruisingBase(MutableShipStatsAPI stats) {
        var speed=stats.getMaxSpeed();
        var identity=speed.getFlatStatMod("Moci_MobileSuitsIDcard");
        return speed.getBaseValue()+(identity==null?0f:identity.getValue());
    }

    // Scripted contacts have no native projectile hit-strength context. Modify only the
    // armor component during this synchronous damage application and restore it on return.
    static void contactDamage(CombatEngineAPI engine,ShipAPI attacker,ShipAPI target,Vector2f point,
                              float damage,DamageType type,boolean bypass) {
        contactDamage(engine,attacker,target,point,damage,type,bypass,attacker);
    }
    static void contactDamage(CombatEngineAPI engine,ShipAPI attacker,ShipAPI target,Vector2f point,
                              float damage,DamageType type,boolean bypass,Object contactSource) {
        // Scripted weapon contacts have a source: MOCI suits discard anonymous collision damage.
        float level=level(attacker);
        if(level<=0f){
            engine.applyDamage(contactSource,target,point,damage,type,0f,bypass,false,attacker,true);
            return;
        }
        var armor=target.getMutableStats().getArmorDamageTakenMult();
        String key="moci.wolf.releaseArmorContact";
        var previous=armor.getMultStatMod(key);
        float restore=previous==null?1f:previous.getValue();
        armor.modifyMult(key,1f+.08f*level);
        try{engine.applyDamage(contactSource,target,point,damage,type,0f,bypass,false,attacker,true);}
        finally{
            if(previous==null)armor.unmodify(key);
            else armor.modifyMult(key,restore);
        }
    }

    @Override public void apply(MutableShipStatsAPI stats, String id, State state, float level) {
        stats.getMaxSpeed().modifyFlat(id, (CRUISE - cruisingBase(stats)) * level);
        stats.getAcceleration().modifyMult(id, 1f + 0.55f * level);
        stats.getDeceleration().modifyMult(id, 1f + 1.0f * level);
        stats.getTurnAcceleration().modifyMult(id, 1f + 0.85f * level);
        stats.getMaxTurnRate().modifyMult(id, 1f + 0.65f * level);
        stats.getHitStrengthBonus().modifyPercent(id, 8f * level);
    }

    @Override public void unapply(MutableShipStatsAPI stats, String id) {
        stats.getMaxSpeed().unmodify(id);
        stats.getAcceleration().unmodify(id);
        stats.getDeceleration().unmodify(id);
        stats.getTurnAcceleration().unmodify(id);
        stats.getMaxTurnRate().unmodify(id);
        stats.getHitStrengthBonus().unmodify(id);
    }
}
