package wolf;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.ShipAPI;
import org.lwjgl.util.vector.Vector2f;

/** Positional one-shots. Contact debounce belongs to each Wolf, even with several pilots in play. */
enum WolfSound {
    SWING("soe_swish",.62f,.65f,.09f),
    CLAW("soe_swish",1.23f,.37f,.10f),
    SCRATCH("hit_hull_glancing",1.18f,.36f,.10f),
    SHIELD("hit_shield_heavy_gun",.92f,.65f,.12f),
    DEFLECT("hit_glancing",1.25f,.48f,.10f),
    CLAMP("missile_weapon_reloaded",.80f,.68f,.10f),
    RELEASE("missile_weapon_reloaded",1.19f,.55f,.12f),
    BOOST("system_maneuvering_jets",1.22f,.38f,.28f),
    CABLE_OUT("moci_wpn_bit_launch",1.23f,.72f,.10f),
    REEL("system_recall_device",1.27f,.32f,.22f),
    PIERCE("hit_hull_solid",1.18f,.48f,.10f),
    STRAIN("hit_shield_light_energy",.80f,.37f,.32f),
    TEAR("system_emp_emitter_impact",.84f,.60f,.35f),
    LIMIT_ON("system_high_energy_focus_activate",.90f,.48f,.30f),
    LIMIT_OFF("system_high_energy_focus_deactivate",1.08f,.40f,.30f);

    private static final String KEY="moci.wolf.actionSoundTimes";
    private static final int COUNT=values().length;
    final String id;
    final float pitch, volume, interval;
    WolfSound(String id,float pitch,float volume,float interval) {
        this.id=id;this.pitch=pitch;this.volume=volume;this.interval=interval;
    }
    void play(ShipAPI wolf) { at(wolf,wolf.getLocation()); }
    void at(ShipAPI wolf, Vector2f point) {
        var engine=Global.getCombatEngine();
        if(engine==null || engine.isPaused() || Global.getSoundPlayer()==null) return;
        var fog=engine.getFogOfWar(0);
        if(wolf.getOwner()!=0 && fog!=null && !fog.isVisible(wolf))return;
        float[] next=(float[])wolf.getCustomData().get(KEY);
        if(next==null){next=new float[COUNT];wolf.setCustomData(KEY,next);}
        float now=engine.getTotalElapsedTime(false);
        if(now<next[ordinal()])return;
        next[ordinal()]=now+interval;
        Global.getSoundPlayer().playSound(id,pitch,volume,point,wolf.getVelocity());
    }
}