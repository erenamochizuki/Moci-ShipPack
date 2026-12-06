package data.scripts.weapons.beam;

import data.scripts.weapons.units.Moci_MsRifleModes;
import xi.arsenal.*;

import com.fs.starfarer.api.combat.*;
import java.awt.Color;
import java.util.UUID;
import org.lwjgl.util.vector.Vector2f;

/** 蓄力照射的真实伤害倍率（1～2.5，处决再 ×2）与随蓄力变粗的光束宽度；不额外产生伤害。 */
public final class Moci_MsRifleBeamFx implements BeamEffectPlugin {
    private final String damageId = Moci_MsRifleModes.KEY + ".chargeDamage." + UUID.randomUUID();
    private DamageAPI previous;
    private float carry;

    @Override public void advance(float amount, CombatEngineAPI engine, BeamAPI beam) {
        if (beam == null || beam.getWeapon() == null) return;
        WeaponAPI weapon = beam.getWeapon();
        DamageAPI actual = beam.getDamage();
        if (actual != null) {
            if (previous != null && previous != actual) previous.getModifier().unmodify(damageId);
            float scale = Math.max(1, Math.min(Moci_MsRifleModes.MAX_DAMAGE * BeamRifleModes.EXECUTION_DAMAGE_MULT, Moci_MsRifleModes.firingScale(weapon)));
            actual.getModifier().modifyMult(damageId, scale);
            previous = actual;
        }
        float width = Moci_MsRifleModes.firingWidth(weapon);
        if (width > 0) beam.setWidth(width);
        if (engine == null || engine.isPaused() || !Float.isFinite(amount) || amount <= 0 || beam.getBrightness() <= .01f) return;
        carry = Math.min(.2f, carry + amount);
        if (carry < .05f) return;
        carry %= .05f;
        Color fringe = beam.getFringeColor(), core = beam.getCoreColor();
        if (engine.getViewport().isNearViewport(beam.getFrom(), 100))
            engine.addHitParticle(new Vector2f(beam.getFrom()), beam.getSource().getVelocity(), beam.getWidth() * 1.25f, beam.getBrightness() * .6f, .08f, core);
        if (beam.getDamageTarget() != null && engine.getViewport().isNearViewport(beam.getTo(), 100))
            engine.addSmoothParticle(new Vector2f(beam.getTo()), new Vector2f(), beam.getWidth() * 1.6f, beam.getBrightness() * .65f, .15f, fringe);
    }
}
