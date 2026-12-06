package data.shipsystems.scripts;

import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.impl.combat.BaseShipSystemScript;
import data.scripts.weapons.units.Moci_NZ666FullBodyAnimationController;
import java.util.ArrayList;
import java.util.List;

public final class Moci_NZ666Psycommu extends BaseShipSystemScript {
    public static final String ID = "Moci_NZ666Psycommu";
    private static final float RATE_BONUS = .5f;

    private static final String PD_MOUNTS = ID + ".pdMounts";

    public static float level(ShipAPI ship) {
        ShipSystemAPI system = ship.getSystem();
        return system != null && ID.equals(system.getId()) ? system.getEffectLevel() : 0f;
    }

    public static float cycleRate(ShipAPI ship) { return 1f + RATE_BONUS * level(ship); }

    @Override public void apply(MutableShipStatsAPI stats, String id, State state, float level) {
        if (state != State.IN && state != State.ACTIVE && state != State.OUT) {
            unapply(stats,id);
            return;
        }
        if (stats.getEntity() instanceof ShipAPI ship && !ship.getCustomData().containsKey(PD_MOUNTS)) {
            List<WeaponAPI> changed = new ArrayList<>();
            for (WeaponAPI weapon : ship.getAllWeapons()) {
                if (weapon.isDecorative() || weapon.hasAIHint(WeaponAPI.AIHints.PD_ALSO)
                        || weapon.hasAIHint(WeaponAPI.AIHints.PD) || weapon.hasAIHint(WeaponAPI.AIHints.PD_ONLY)) continue;
                weapon.setPDAlso(true);
                changed.add(weapon);
            }
            ship.setCustomData(PD_MOUNTS, changed);
        }
        float wingAssist = Moci_NZ666FullBodyAnimationController.isWingless(stats) ? 0f : level;
        stats.getMaxSpeed().modifyMult(id, 1f + .25f * wingAssist);
        stats.getAcceleration().modifyMult(id, 1f + .5f * level);
        stats.getDeceleration().modifyMult(id, 1f + .5f * level);
        stats.getMaxTurnRate().modifyMult(id, 1f + .55f * wingAssist);
        stats.getTurnAcceleration().modifyMult(id, 1f + .65f * level);
        float rate = 1f + RATE_BONUS * level;
        stats.getBallisticRoFMult().modifyMult(id, rate);
        stats.getEnergyRoFMult().modifyMult(id, rate);
        stats.getMissileRoFMult().modifyMult(id, rate);
        stats.getBallisticAmmoRegenMult().modifyMult(id, rate);
        stats.getEnergyAmmoRegenMult().modifyMult(id, rate);
        stats.getMissileAmmoRegenMult().modifyMult(id, rate);
    }

    @Override public void unapply(MutableShipStatsAPI stats, String id) {
        if (stats.getEntity() instanceof ShipAPI ship && ship.getCustomData().get(PD_MOUNTS) instanceof List<?> mounts) {
            // Native mounts may already have received PD_ALSO from the built-in hullmod.
            if (!ship.getVariant().hasHullMod("Moci_PsycommuControl"))
                for (Object mount : mounts) if (mount instanceof WeaponAPI weapon) weapon.setPDAlso(false);
            ship.removeCustomData(PD_MOUNTS);
        }
        stats.getMaxSpeed().unmodify(id);
        stats.getAcceleration().unmodify(id);
        stats.getDeceleration().unmodify(id);
        stats.getMaxTurnRate().unmodify(id);
        stats.getTurnAcceleration().unmodify(id);
        stats.getBallisticRoFMult().unmodify(id);
        stats.getEnergyRoFMult().unmodify(id);
        stats.getMissileRoFMult().unmodify(id);
        stats.getBallisticAmmoRegenMult().unmodify(id);
        stats.getEnergyAmmoRegenMult().unmodify(id);
        stats.getMissileAmmoRegenMult().unmodify(id);
    }

    @Override public StatusData getStatusData(int index, State state, float level) {
        return switch (index) {
            case 0 -> new StatusData("机动与转向增强", false);
            case 1 -> new StatusData("武器冷却与浮游炮充能加快", false);
            case 2 -> new StatusData("扫描波可锁定导弹与战机", false);
            default -> null;
        };
    }
}
