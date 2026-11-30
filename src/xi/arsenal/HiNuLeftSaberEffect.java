package xi.arsenal;
import com.fs.starfarer.api.combat.*;
/** Preserve the native blade callback once, then join the owning arm's late pose. */
public final class HiNuLeftSaberEffect extends data.scripts.weapons.melee.Moci_BladeEffectPlugin {
    @Override public void advanceAfter(float amount,CombatEngineAPI engine,WeaponAPI weapon){
        super.advanceAfter(amount,engine,weapon);
        if(engine!=null&&!engine.isPaused())LeftArmAttachments.apply(weapon);
    }
}
