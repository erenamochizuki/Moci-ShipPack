package data.scripts.weapons.units;

import data.scripts.util.Moci_TextLoader;
import com.fs.starfarer.api.Global;
import data.scripts.weapons.render.Moci_YamatoPositronVolley;
import data.scripts.weapons.render.Moci_YamatoType3;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.util.Misc;
import org.lwjgl.input.Keyboard;

/**
 * 大和号主炮弹药切换系统
 * 支持在普通弹和高爆弹之间切换
 * 集成了不同弹药类型的枪口特效
 */
public class Moci_YamatoMainGunAmmoSwitch implements EveryFrameWeaponEffectPlugin, OnFireEffectPlugin {
    private boolean useHE = false;
    private static final String MOD_ID = "moci_shippack";
    private static final String AMMO_SWITCH_KEY_SETTING = "Moci_YamatoMainGunAmmoSwitchKey";
    private static final int DEFAULT_AMMO_SWITCH_KEY = Keyboard.KEY_B;
    private static final String STATUS_KEY = "MOCI_YAMATO_MAINGUN_AMMO_SWITCH";
    private static final String PLAYER_SHARED_AMMO_KEY = STATUS_KEY + "_PLAYER_USE_HE";
    private static final String PLAYER_SHARED_KEY_PRESSED_KEY = STATUS_KEY + "_PLAYER_KEY_PRESSED";
    private boolean keyPressed = false;
    private int currentBarrel = 0; // 当前炮管索引
    private Moci_YamatoPositronVolley.BarrelPose chargingPose;
    private Boolean firingHE;
    private float recovery;
    private int remainingTriggers;
    private boolean spawningVolley;

    @Override
    public void advance(float amount, CombatEngineAPI engine, WeaponAPI weapon) {
        if (engine == null || weapon == null) {
            return;
        }

        ShipAPI ship = weapon.getShip();
        if (ship == null || !ship.isAlive() || ship.isHulk()) {
            return;
        }

        boolean isPlayerShip = engine.getPlayerShip() == ship;
        int ammoSwitchKey = getAmmoSwitchKey();

        // 玩家控制：按配置键切换弹药
        if (ship.getShipAI() == null) {
            if (isPlayerShip) {
                Object sharedAmmo = ship.getCustomData().get(PLAYER_SHARED_AMMO_KEY);
                if (sharedAmmo instanceof Boolean) {
                    useHE = (Boolean) sharedAmmo;
                } else {
                    ship.setCustomData(PLAYER_SHARED_AMMO_KEY, useHE);
                }

                Object sharedKeyPressed = ship.getCustomData().get(PLAYER_SHARED_KEY_PRESSED_KEY);
                keyPressed = sharedKeyPressed instanceof Boolean && (Boolean) sharedKeyPressed;

                if (Keyboard.isKeyDown(ammoSwitchKey)) {
                    if (!keyPressed) {
                        keyPressed = true;
                        useHE = !useHE;
                        ship.setCustomData(PLAYER_SHARED_AMMO_KEY, useHE);
                        ship.setCustomData(PLAYER_SHARED_KEY_PRESSED_KEY, true);
                    }
                } else {
                    keyPressed = false;
                    ship.setCustomData(PLAYER_SHARED_KEY_PRESSED_KEY, false);
                }
            }
        } else {
            // AI控制：根据目标状态自动选择弹药
            ShipAPI target = null;
            MissileAPI targetMissile = null;

            // 获取武器组的自动开火目标
            WeaponGroupAPI weaponGroup = ship.getWeaponGroupFor(weapon);
            if (weaponGroup != null) {
                AutofireAIPlugin autofireAI = weaponGroup.getAutofirePlugin(weapon);
                if (autofireAI != null) {
                    target = autofireAI.getTargetShip();
                    targetMissile = autofireAI.getTargetMissile();
                }
            }

            // 如果没有自动开火目标，使用舰船的主目标
            if (target == null) {
                target = ship.getShipTarget();
            }

            // 检查目标是否在武器射界内
            if (target != null) {
                float weaponAngle = Misc.normalizeAngle(weapon.getSlot().getAngle() + ship.getFacing());
                if (!Misc.isInArc(weaponAngle, weapon.getSlot().getArc(), weapon.getLocation(), target.getLocation())) {
                    target = null;
                }
            }

            // 根据目标类型和护盾状态选择弹药
            if (targetMissile != null) {
                // 如果目标是导弹，使用高爆弹
                useHE = true;
            } else if (target != null) {
                // 如果目标是战机或无人机，使用高爆弹
                if (target.isFighter() || target.isDrone()) {
                    useHE = true;
                } else if (target.getShield() == null || target.getShield().isOff()) {
                    // 目标没有护盾或护盾关闭 -> 使用高爆弹
                    useHE = true;
                } else {
                    // 检查武器是否在护盾覆盖范围外
                    useHE = !Misc.isInArc(target.getShield().getFacing(),
                            target.getShield().getActiveArc(),
                            target.getLocation(),
                            weapon.getLocation());
                }
            }
        }

        // Move the saved time between barrels to the interval between volleys.
        if (recovery > 0f) {
            if (!weapon.isInBurst()) {
                weapon.setRemainingCooldownTo(Math.max(weapon.getCooldownRemaining(), recovery));
                recovery = 0f;
            } else {
                recovery = Math.max(0f, recovery - amount);
            }
        }
        if (!weapon.isInBurst()) {
            remainingTriggers = 0;
        }
        // Latch the ammo type for all three shots of one burst.
        if (firingHE == null || !weapon.isInBurst()) firingHE = useHE;
        if (!Boolean.TRUE.equals(firingHE) && weapon.getChargeLevel() > 0f
                && weapon.getChargeLevel() < 1f && remainingTriggers == 0) {
            if (chargingPose == null) chargingPose = new Moci_YamatoPositronVolley.BarrelPose(weapon);
            else chargingPose.sample(weapon);
        }
        float baseRange = Boolean.TRUE.equals(firingHE) ? 700f : weapon.getOriginalSpec().getMaxRange();
        if (weapon.getSpec().getMaxRange() != baseRange) {
            weapon.ensureClonedSpec();
            weapon.getSpec().setMaxRange(baseRange);
        }

        // 显示当前弹药类型（仅玩家舰船）
        if (isPlayerShip) {
            String ammoType = useHE ? Moci_TextLoader.getText("code_Moci_YamatoMainGunAmmoSwitch", "t001", "三式防空弹") : Moci_TextLoader.getText("code_Moci_YamatoMainGunAmmoSwitch", "t002", "阳电子冲击炮");
            engine.maintainStatusForPlayerShip(STATUS_KEY,
                    "graphics/icons/hullsys/ammo_feeder.png",
                    weapon.getDisplayName() + ": " + ammoType,
                    Moci_TextLoader.getText("code_Moci_YamatoMainGunAmmoSwitch", "t003", "按") + getKeyName(ammoSwitchKey) + Moci_TextLoader.getText("code_Moci_YamatoMainGunAmmoSwitch", "t004", "键切换弹药"),
                    false);
        }
    }

    private static int getAmmoSwitchKey() {
        try {
            if (Global.getSettings().getModManager().isModEnabled("lunalib")) {
                return lunalib.lunaSettings.LunaSettings.getInt(MOD_ID, AMMO_SWITCH_KEY_SETTING);
            }
        } catch (Exception ignored) {
            // LunaLib不可用或配置缺失时使用默认B键。
        }
        return DEFAULT_AMMO_SWITCH_KEY;
    }

    private static String getKeyName(int keyCode) {
        String keyName = Keyboard.getKeyName(keyCode);
        return keyName == null || keyName.length() == 0 ? Keyboard.getKeyName(DEFAULT_AMMO_SWITCH_KEY) : keyName;
    }

    @Override
    public void onFire(DamagingProjectileAPI projectile, WeaponAPI weapon, CombatEngineAPI engine) {
        if (spawningVolley) return;
        if (remainingTriggers == 0) {
            int barrels = weapon.usesAmmo() ? Math.min(3, 1 + weapon.getAmmo()) : 3;
            if (Boolean.TRUE.equals(firingHE)) {
                var pose = new Moci_YamatoPositronVolley.BarrelPose(weapon);
                var ship = weapon.getShip();
                float facing = projectile.getFacing();
                Global.getSoundPlayer().playSound("moci_wpn_yamato_maingun_02", 1f, 1f, weapon.getLocation(), ship.getVelocity());
                spawningVolley = true;
                try {
                    for (int offset = 0; offset < barrels; offset++) {
                        var mouth = pose.muzzle((currentBarrel + offset) % 3);
                        engine.spawnProjectile(ship, weapon, weapon.getId() + "_HE",
                                mouth, facing, ship.getVelocity());
                        Moci_YamatoType3.fire(engine, weapon, mouth, facing);
                    }
                } finally {
                    spawningVolley = false;
                }
                engine.removeEntity(projectile);
            } else {
                var volley = new Moci_YamatoPositronVolley(engine, weapon, chargingPose);
                chargingPose = null;
                Global.getSoundPlayer().playSound("moci_wpn_yamato_maingun_01", 1f, 1f,
                        weapon.getLocation(), weapon.getShip().getVelocity());
                spawningVolley = true;
                try {
                    for (int offset=0; offset<barrels; offset++) {
                        int barrel = (currentBarrel+offset)%3;
                        var mouth = volley.getLaunchPoint(barrel);
                        DamagingProjectileAPI shot = projectile;
                        if (offset != 0 || org.lwjgl.util.vector.Vector2f.sub(
                                projectile.getSpawnLocation(), mouth, null).lengthSquared() > .001f) {
                            shot = (DamagingProjectileAPI)engine.spawnProjectile(
                                    weapon.getShip(), weapon, weapon.getId(), mouth,
                                    projectile.getFacing(), weapon.getShip().getVelocity());
                            if (offset == 0) engine.removeEntity(projectile);
                        }
                        volley.attach(barrel, shot);
                    }
                } finally {
                    spawningVolley = false;
                }
            }
            remainingTriggers = 2;
        } else {
            // The engine accounts for each barrel's ammo, flux and recoil. Its remaining
            // burst callbacks acknowledge projectiles already emitted on the first frame.
            engine.removeEntity(projectile);
            remainingTriggers--;
        }
        if (remainingTriggers > 0) {
            weapon.setRefireDelay(.012f);
        } else {
            float rate = weapon.getShip().getMutableStats().getBallisticRoFMult().getModifiedValue();
            recovery = Math.max(0f, weapon.getSpec().getBurstDuration()-.024f)/Math.max(.01f,rate);
        }

        // 更新炮管索引（用于多管武器）
        updateBarrelIndex(weapon);
    }

    /**
     * 更新当前炮管索引
     */
    private void updateBarrelIndex(WeaponAPI weapon) {
        currentBarrel++;

        int barrelCount = weapon.getSpec().getTurretAngleOffsets().size();
        if (weapon.getSlot().isHardpoint()) {
            barrelCount = weapon.getSpec().getHardpointAngleOffsets().size();
        } else if (weapon.getSlot().isHidden()) {
            barrelCount = weapon.getSpec().getHiddenAngleOffsets().size();
        }

        if (currentBarrel >= barrelCount) {
            currentBarrel = 0;
        }
    }
}
