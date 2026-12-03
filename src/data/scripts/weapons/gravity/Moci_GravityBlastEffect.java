package data.scripts.weapons.gravity;

import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatEntityAPI;
import com.fs.starfarer.api.combat.CombatEngineLayers;
import com.fs.starfarer.api.combat.FogOfWarAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.WeaponAPI;
import data.scripts.weapons.beam.Moci_WaveMotionGunIntake;
import org.lwjgl.util.vector.Vector2f;

/** The alternate presentation shares the original weapon lockout; the original emitters remain available as a GPU fallback. */
public final class Moci_GravityBlastEffect extends Moci_GravityBeamCannonEffect {
    // One batch matches one frame of the Wave Motion Gun at 60 fps.
    private static final float INTAKE_BATCHES_PER_SECOND = 60f;
    private final Moci_WaveMotionGunIntake intake = new Moci_WaveMotionGunIntake(
            CombatEngineLayers.BELOW_SHIPS_LAYER, Moci_WaveMotionGunIntake.Palette.GRAVITY_BLAST);
    private final Moci_GravityBlastChargeDown chargeDown = new Moci_GravityBlastChargeDown();
    private double pendingBatches;
    private Moci_GravityBlastRenderer visual;

    // Luminous white body, before the outer lightning/corona. Matches wave() in the fragment shader.
    static float beamCoreRadius(float distance) {
        return 33f + 25f * (1f - (float) Math.exp(-Math.pow(distance / 148f, 1.55))) + 0.0205f * distance;
    }

    @Override
    protected boolean useScreenDistortion() {
        return false;
    }

    @Override
    protected boolean useOriginalChargeVisuals() {
        return visual != null && visual.requiresChargeFallback();
    }

    @Override
    public void advance(float amount, CombatEngineAPI engine, WeaponAPI weapon) {
        super.advance(amount, engine, weapon);
        if (engine.isPaused() || weapon == null || weapon.getShip() == null) return;
        chargeDown.advance(amount, engine, weapon);
        advanceIntake(amount, engine, weapon);
        if (!weapon.isFiring() || weapon.isDisabled() || !weapon.getShip().isAlive()) return;
        if (visual != null && !visual.isExpired()) return;
        if (!engine.isEntityInPlay(weapon.getShip())) return;

        visual = new Moci_GravityBlastRenderer(engine, weapon);
        CombatEntityAPI host = engine.addLayeredRenderingPlugin(visual);
        if (host != null) host.getLocation().set(weapon.getFirePoint(0));
    }

    void advanceIntake(float amount, CombatEngineAPI engine, WeaponAPI weapon) {
        if (engine.isPaused() || amount <= 0f) return;
        float charge = weapon.getChargeLevel();
        boolean charging = weapon.isFiring() && !weapon.isDisabled() && weapon.getCooldownRemaining() <= 0f
                && charge > 0f && charge < 1f;
        if (!charging && !intake.hasTrails()) {
            pendingBatches = 0;
            return;
        }

        ShipAPI ship = weapon.getShip();
        Vector2f muzzle = weapon.getFirePoint(0);
        FogOfWarAPI fog = engine.getFogOfWar(0);
        if (!ship.isAlive() || !engine.isEntityInPlay(ship) || ship.isPhased()
                || !engine.getViewport().isNearViewport(muzzle, 450f)
                || (fog != null && (!fog.isVisible(ship) || !fog.isVisible(muzzle)))) {
            pendingBatches = 0;
            intake.clear();
            return;
        }

        intake.advance(amount);
        if (!charging || ship.getFluxTracker().isOverloadedOrVenting()) {
            pendingBatches = 0;
            return;
        }

        // Prevent a single stalled frame from depositing an entire cloud at one position.
        pendingBatches += Math.min(amount, 0.25f) * INTAKE_BATCHES_PER_SECOND;
        int batches = (int) (pendingBatches + 1e-6);
        pendingBatches = Math.max(0, pendingBatches - batches);
        for (int i = 0; i < batches; i++) {
            intake.emit(engine, muzzle, weapon.getCurrAngle(), ship.getVelocity(), charge);
        }
    }
}
