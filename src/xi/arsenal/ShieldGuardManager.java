package xi.arsenal;

import com.fs.starfarer.api.combat.CollisionClass;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.DamagingProjectileAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipHullSpecAPI;
import com.fs.starfarer.api.combat.ShipVariantAPI;
import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.api.input.InputEventAPI;
import data.scripts.combat.Moci_CombatBus;
import data.scripts.combat.Moci_CombatSink;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.lazywizard.lazylib.MathUtils;
import org.lwjgl.util.vector.Vector2f;
import xi.arsenal.AdaptiveShieldGuard.Intercept;
import xi.arsenal.AdaptiveShieldGuard.JointRange;
import xi.arsenal.AdaptiveShieldGuard.Motion;

/**
 * 一场战斗一个实体盾管理器。总线统一维护武器索引，所有盾臂共用。
 * 机体可能有不同的时流，且武器在各自的回调中开火、转向。到期的盾臂在原生回调
 * 向这里查询当时的威胁，不提前一帧取样，不从总线重放动作或写盾牌角度。
 */
public final class ShieldGuardManager implements Moci_CombatSink {
    private static final String KEY = AdaptiveShieldGuard.KEY + ".manager";
    private static final int MAX_OBJECTS = 4096, MAX_ENEMIES = 64, MAX_WEAPONS = 96;
    private static final float SCAN_RADIUS = 2600f;
    private static final float SHOT_RANGE_SQUARED = 600f * 600f;
    private final CombatEngineAPI engine;
    private final Map<ShipAPI, Loadout> loadouts = new IdentityHashMap<>();
    private final Set<Object> visited = Collections.newSetFromMap(new IdentityHashMap<>());
    private float untilRefresh = .5f;
    private boolean closed;

    private ShieldGuardManager(CombatEngineAPI engine) {
        this.engine = engine;
    }

    static ShieldGuardManager get(CombatEngineAPI engine) {
        var data = engine.getCustomData();
        Object existing = data.get(KEY);
        if (existing instanceof ShieldGuardManager manager) return manager;
        if (existing != null) throw new IllegalStateException("Physical shield manager owner conflict");
        ShieldGuardManager manager = new ShieldGuardManager(engine);
        data.put(KEY, manager);
        Moci_CombatBus.register(manager);
        return manager;
    }

    @Override public boolean owns(CombatEngineAPI battle) { return engine == battle; }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        Moci_CombatBus.unregister(this);
        loadouts.clear();
        visited.clear();
        engine.getCustomData().remove(KEY, this);
    }

    @Override
    public void advance(float amount, List<InputEventAPI> events) {
        if (closed || engine.isPaused()) return;
        if (engine.isCombatOver()) { close(); return; }
        untilRefresh -= amount;
        if (untilRefresh > 0) return;
        untilRefresh = .5f;
        // 只刷新最近用过的索引。没有持盾者时，既不扫描舰队，也不保留上一批敌舰。
        for (Iterator<Loadout> it = loadouts.values().iterator(); it.hasNext();) {
            Loadout loadout = it.next();
            if (!loadout.used || !loadout.ship.isAlive() || !engine.isEntityInPlay(loadout.ship)) {
                it.remove();
            } else {
                loadout.refresh();
                loadout.used = false;
            }
        }
    }

    /** 原始顺序和 96 件上限作用于全部武器，先计数再筛选。 */
    static final class Loadout {
        private final ShipAPI ship;
        private ShipHullSpecAPI hull;
        private ShipVariantAPI variant;
        private final List<WeaponAPI> guns = new ArrayList<>();
        private final List<WeaponAPI> arm = new ArrayList<>();
        private boolean used;
        private int nearbyIndex = -1;

        private Loadout(ShipAPI ship) {
            this.ship = ship;
            refresh();
        }

        private void refresh() {
            hull = ship.getHullSpec();
            variant = ship.getVariant();
            guns.clear();
            arm.clear();
            List<WeaponAPI> all = ship.getAllWeapons();
            int end = Math.min(all.size(), MAX_WEAPONS);
            for (int i = 0; i < end; i++) {
                WeaponAPI weapon = all.get(i);
                if (!weapon.isDecorative()) guns.add(weapon);
                if (weapon.getSlot() == null) continue;
                String slot = weapon.getSlot().getId();
                if ("ARM_L_SOURCE".equals(slot) || "ARM_L_FOLLOW".equals(slot)
                        || "SHIELD_L_COVER".equals(slot) || ZetaWristMount.LEFT_SLOT.equals(slot)) arm.add(weapon);
            }
        }

        String blockingAction() {
            for (int i = 0; i < arm.size(); i++) {
                WeaponAPI weapon = arm.get(i);
                String slot = weapon.getSlot().getId();
                if (ZetaWristMount.LEFT_SLOT.equals(slot) && ZetaWristMount.WEAPON_ID.equals(weapon.getId())
                        && ZetaWristMount.aimsArm(weapon)) return "The left wrist launcher is aiming";
                if (("ARM_L_SOURCE".equals(slot) || "ARM_L_FOLLOW".equals(slot)) && !weapon.isDecorative()
                        && (weapon.isFiring() || weapon.getChargeLevel() > .001f))
                    return "The left arm's native weapon action has priority";
            }
            return null;
        }

        void aimLinks(float world) {
            for (int i = 0; i < arm.size(); i++) {
                WeaponAPI weapon = arm.get(i);
                String slot = weapon.getSlot().getId();
                if ("ARM_L_SOURCE".equals(slot) || "ARM_L_FOLLOW".equals(slot)
                        || ("SHIELD_L_COVER".equals(slot) && weapon.isDecorative())) weapon.setCurrAngle(world);
            }
        }

        private Intercept aimedWeapon(ShipAPI own, Motion motion) {
            for (int i = 0; i < guns.size(); i++) {
                WeaponAPI weapon = guns.get(i);
                if (weapon.isDisabled() || (!weapon.isFiring() && weapon.getChargeLevel() <= .02f)) continue;
                Vector2f point = weapon.getLocation();
                double distance = AdaptiveShieldGuard.aimDistance(motion, point.x, point.y, weapon.getCurrAngle());
                if (!(distance > 0)) continue;
                // getRange 会调用动态射程修正器。只有炮口朝向可能穿过防御圈时才需要它。
                float range = weapon.getRange();
                if (!Float.isFinite(range) || range <= 0 || distance > range + motion.radius()) continue;
                String id = "aim:" + Objects.toString(ship.getId(), "") + ":"
                        + (weapon.getSlot() == null ? weapon.getId() : weapon.getSlot().getId());
                double angle = Math.toDegrees(Math.atan2(point.y - own.getLocation().y, point.x - own.getLocation().x));
                return new Intercept(id, angle, .8, 0, .5, "weapon-aim");
            }
            return null;
        }
    }

    Loadout loadout(ShipAPI ship) {
        Loadout result = loadouts.get(ship);
        if (result == null) {
            result = new Loadout(ship);
            loadouts.put(ship, result);
        } else if (result.hull != ship.getHullSpec() || result.variant != ship.getVariant()) {
            result.refresh();
        }
        result.used = true;
        return result;
    }

    /** 预备姿态只问是否有威胁。保留旧版本的舰体边缘距离、弹心距离和阵营规则。 */
    public static boolean hasNearbyThreat(CombatEngineAPI engine, ShipAPI ship) {
        if (engine == null || engine.isPaused()) return false;
        Loadout own = get(engine).loadout(ship);
        int owner = ship.getOwner();
        List<ShipAPI> ships = engine.getShips();
        // 只提示上次命中的位置，不持有敌舰。列表换序、转阵营、移除或离开范围均在本帧重新判断。
        int last = own.nearbyIndex;
        if (last >= 0 && last < ships.size() && nearbyEnemy(ship, owner, ships.get(last))) return true;
        for (int i = 0; i < ships.size(); i++) {
            if (i != last && nearbyEnemy(ship, owner, ships.get(i))) {
                own.nearbyIndex = i;
                return true;
            }
        }
        own.nearbyIndex = -1;
        return nearbyProjectile(ship, engine.getProjectiles()) || nearbyProjectile(ship, engine.getMissiles());
    }

    private static boolean nearbyEnemy(ShipAPI ship, int owner, ShipAPI other) {
        return other.getOwner() != owner && other.isAlive() && MathUtils.getDistance(ship, other) < 1000f;
    }

    private static boolean nearbyProjectile(ShipAPI ship, List<? extends DamagingProjectileAPI> shots) {
        Vector2f center = ship.getLocation();
        int owner = ship.getOwner();
        for (int i = 0; i < shots.size(); i++) {
            DamagingProjectileAPI shot = shots.get(i);
            if (shot.getOwner() == owner) continue;
            Vector2f point = shot.getLocation();
            if (point == null) continue;
            float x = point.x - center.x, y = point.y - center.y;
            float d2 = x * x + y * y;
            // 与原 Vector2f.length() 的 float 舍入一致，仅边界相邻的浮点数需要复核。
            if (d2 <= SHOT_RANGE_SQUARED
                    || (d2 == Math.nextUp(SHOT_RANGE_SQUARED) && (float)Math.sqrt(d2) <= 600f)) return true;
        }
        return false;
    }

    record Selection(Intercept best, int unreachable, boolean truncated) {}

    Selection choose(ShipAPI own, float normal, JointRange range, Intercept pick) {
        Vector2f point = own.getLocation(), velocity = own.getVelocity();
        Motion motion = new Motion(point.x, point.y, velocity.x, velocity.y, own.getCollisionRadius());
        Intercept best = null, previous = null;
        int objects = 0, enemies = 0, unreachable = 0;
        // 保留每个防御者的网格边界、顺序和截断口径。不能把相邻机体的候选并成一个列表。
        var grid = engine.getAllObjectGrid();
        Iterator<?> candidates = grid == null ? engine.getProjectiles().iterator()
                : grid.getCheckIterator(point, SCAN_RADIUS * 2f, SCAN_RADIUS * 2f);
        try {
            while (candidates.hasNext() && objects++ < MAX_OBJECTS) {
                Object object = candidates.next();
                if (!visited.add(object)) continue;
                Intercept candidate = null;
                if (object instanceof DamagingProjectileAPI shot && shot.getOwner() >= 0
                        && shot.getOwner() != own.getOwner() && !shot.didDamage() && !shot.isFading()
                        && shot.getCollisionClass() != CollisionClass.NONE) {
                    candidate = AdaptiveShieldGuard.predictProjectile(motion, shot);
                } else if (object instanceof ShipAPI enemy && enemies++ < MAX_ENEMIES && enemy != own
                        && enemy.getOwner() >= 0 && enemy.getOwner() != own.getOwner() && enemy.isAlive() && !enemy.isHulk()) {
                    candidate = loadout(enemy).aimedWeapon(own, motion);
                }
                if (candidate == null) continue;
                if (!Float.isFinite(AdaptiveShieldGuard.jointTarget((float)candidate.angle(), own.getFacing(), normal, range))) {
                    unreachable++;
                    continue;
                }
                if (pick != null && pick.id().equals(candidate.id())) previous = candidate;
                if (best == null || candidate.score() > best.score()
                        || (candidate.score() == best.score() && candidate.id().compareTo(best.id()) < 0)) best = candidate;
            }
            if (previous != null && best != null && best.score() < previous.score() * 1.22) best = previous;
            return new Selection(best, unreachable, candidates.hasNext());
        } finally {
            visited.clear();
        }
    }
}
