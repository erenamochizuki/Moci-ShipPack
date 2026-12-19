package data.scripts.util;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.CombatEntityAPI;
import com.fs.starfarer.api.combat.CollisionClass;
import com.fs.starfarer.api.combat.DamageType;
import com.fs.starfarer.api.combat.DamagingProjectileAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.impl.campaign.ids.Personalities;
import com.fs.starfarer.api.loading.ProjectileSpawnType;
import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import org.lwjgl.util.vector.Vector2f;

public final class Moci_ExcelsiorUtil {
    // 反应堆、相位驱动、分流及相关 AI 和武器逻辑经授权改编自 DarkRevenant 的 Ship/Weapon Pack（swp_excelsior）。
    private Moci_ExcelsiorUtil() {
    }

    /** Shared by targeting, the HUD, and the actual shunt. Never recycle this ship's own ordnance. */
    public static boolean canShunt(ShipAPI ship, DamagingProjectileAPI p) {
        if (p.getSource() == ship || p.isExpired() || p.didDamage() || p.getBaseDamageAmount() <= 0f
                || p.getSpawnType() == ProjectileSpawnType.OTHER || p.getCollisionClass() == CollisionClass.GAS_CLOUD
                || p.getCollisionClass() == CollisionClass.NONE) return false;
        String id = p.getProjectileSpecId();
        if (p.getOwner() == ship.getOwner() && id != null
                && (id.startsWith("Moci_excelsiorcannon_shot") || id.startsWith("Moci_excelsiormg_shot"))) return false;
        return p.getWeapon() == null || p.getWeapon().getSpec() == null || !p.getWeapon().getSpec().hasTag("dummy_proj");
    }

    public static float shuntValue(CombatEntityAPI target) {
        float power = target.getMass();
        if (target instanceof DamagingProjectileAPI p) {
            float factor = p.getDamageType() == DamageType.FRAGMENTATION ? .25f : 1f;
            power = p.getDamageAmount() * factor + p.getEmpAmount() * .25f;
        }
        return Math.min(5000f, Math.max(0f, power));
    }

    public static List<CombatEntityAPI> shuntTargets(ShipAPI ship, float range) {
        List<CombatEntityAPI> results = new ArrayList<>();
        Vector2f here = ship.getLocation();
        var objects = Global.getCombatEngine().getAllObjectGrid().getCheckIterator(here, range * 2f, range * 2f);
        while (objects.hasNext()) {
            if (!(objects.next() instanceof CombatEntityAPI target)) continue;
            if (target.isExpired()) continue;
            if (target instanceof DamagingProjectileAPI p) {
                if (!canShunt(ship, p)) continue;
            } else if (target.getCollisionClass() != CollisionClass.ASTEROID) continue;
            float dx = target.getLocation().x - here.x, dy = target.getLocation().y - here.y;
            if (dx * dx + dy * dy <= range * range && shuntValue(target) > 0f) results.add(target);
        }
        return results;
    }

    /** Moving rays can expose inherited velocity only. Use the ray's own speed and heading in that case. */
    public static void projectileVelocity(DamagingProjectileAPI p, Vector2f output) {
        float vx = p.getVelocity().x, vy = p.getVelocity().y;
        if (p.getSpawnType() == ProjectileSpawnType.BALLISTIC_AS_BEAM) {
            float speed = p.getMoveSpeed();
            if (vx * vx + vy * vy < .25f * speed * speed) {
                double rad = Math.toRadians(p.getFacing());
                vx += speed * (float) Math.cos(rad);
                vy += speed * (float) Math.sin(rad);
            }
        }
        output.set(vx, vy);
    }

    public static boolean approaching(ShipAPI ship, DamagingProjectileAPI p, float seconds, float radius) {
        Vector2f v = new Vector2f();
        projectileVelocity(p, v);
        return intersects(p.getLocation().x - ship.getLocation().x, p.getLocation().y - ship.getLocation().y,
                v.x - ship.getVelocity().x, v.y - ship.getVelocity().y, seconds, radius);
    }

    public static boolean intersects(float dx, float dy, float vx, float vy, float horizon, float radius) {
        float v2 = vx * vx + vy * vy, approach = -(dx * vx + dy * vy);
        if (v2 < 1f || approach <= 0f) return false;
        float t = Math.min(horizon, approach / v2);
        dx += t * vx;
        dy += t * vy;
        return dx * dx + dy * dy <= radius * radius;
    }

    public static int clamp255(int value) {
        return Math.max(0, Math.min(255, value));
    }

    public static float effectiveRadius(ShipAPI ship) {
        if (ship.getSpriteAPI() == null || ship.isPiece()) {
            return ship.getCollisionRadius();
        }
        float fudgeFactor = 1.5f;
        return ((ship.getSpriteAPI().getWidth() / 2f) + (ship.getSpriteAPI().getHeight() / 2f)) * 0.5f * fudgeFactor;
    }

    public static Color interpolateColor255(Color from, Color to, float progress) {
        float clamped = Math.max(0f, Math.min(1f, progress));
        float anti = 1f - clamped;
        float[] oldComp = from.getComponents(null);
        float[] newComp = to.getComponents(null);
        return new Color(
                clamp255((int) ((oldComp[0] * 255f * anti) + (newComp[0] * 255f * clamped))),
                clamp255((int) ((oldComp[1] * 255f * anti) + (newComp[1] * 255f * clamped))),
                clamp255((int) ((oldComp[2] * 255f * anti) + (newComp[2] * 255f * clamped))),
                clamp255((int) ((oldComp[3] * 255f * anti) + (newComp[3] * 255f * clamped)))
        );
    }

    public static Color fadeColor255(Color color, float mult) {
        float[] comp = color.getComponents(null);
        return new Color(
                clamp255((int) (comp[0] * 255f)),
                clamp255((int) (comp[1] * 255f)),
                clamp255((int) (comp[2] * 255f)),
                clamp255((int) (comp[3] * 255f * mult))
        );
    }

    public static float lerp(float from, float to, float alpha) {
        return (1f - alpha) * from + alpha * to;
    }

    public static String getLessAggressivePersonality(FleetMemberAPI member, ShipAPI ship) {
        String personality = getCurrentPersonality(member, ship);
        if (personality == null) {
            return Personalities.CAUTIOUS;
        }
        switch (personality) {
            case Personalities.TIMID:
            case Personalities.CAUTIOUS:
                return Personalities.TIMID;
            case Personalities.AGGRESSIVE:
                return Personalities.STEADY;
            case Personalities.RECKLESS:
                return Personalities.AGGRESSIVE;
            default:
                return Personalities.CAUTIOUS;
        }
    }

    public static String getMoreAggressivePersonality(FleetMemberAPI member, ShipAPI ship) {
        String personality = getCurrentPersonality(member, ship);
        if (personality == null) {
            return Personalities.AGGRESSIVE;
        }
        switch (personality) {
            case Personalities.TIMID:
                return Personalities.CAUTIOUS;
            case Personalities.CAUTIOUS:
                return Personalities.STEADY;
            case Personalities.STEADY:
                return Personalities.AGGRESSIVE;
            case Personalities.AGGRESSIVE:
            case Personalities.RECKLESS:
                return Personalities.RECKLESS;
            default:
                return Personalities.AGGRESSIVE;
        }
    }

    private static String getCurrentPersonality(FleetMemberAPI member, ShipAPI ship) {
        if (ship == null) {
            return null;
        }

        boolean playerOfficer = false;
        if (member != null
                && member.getFleetData() != null
                && member.getFleetData().getFleet() != null
                && member.getFleetData().getFleet().isPlayerFleet()
                && member.getCaptain() != null
                && (!member.getCaptain().isDefault() || member.getCaptain().isPlayer())) {
            playerOfficer = true;
        }
        if (playerOfficer) {
            return null;
        }

        String personality = null;
        if (member != null && member.getCaptain() != null) {
            personality = member.getCaptain().getPersonalityAPI().getId();
        } else if (ship.getCaptain() != null) {
            personality = ship.getCaptain().getPersonalityAPI().getId();
        }

        if (ship.getShipAI() != null && ship.getShipAI().getConfig() != null && ship.getShipAI().getConfig().personalityOverride != null) {
            personality = ship.getShipAI().getConfig().personalityOverride;
        }

        return personality;
    }
}
