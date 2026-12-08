package data.scripts.weapons.units;

import data.scripts.util.Moci_TextLoader;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.util.Misc;
import org.lazywizard.lazylib.MathUtils;
import org.lwjgl.input.Keyboard;
import org.lwjgl.opengl.GL11;
import org.lwjgl.util.vector.Vector2f;

import java.awt.Color;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.Iterator;
import java.util.List;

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
    private boolean hasFiredThisFrame = false; // 本帧是否已开火
    private float chargeFxTimer = 0f;
    private float wakeFxTimer = 0f;
    private final List<DamagingProjectileAPI> activePulseShots = new ArrayList<>();

    // ========== 特效配置区域 ==========
    // 脉冲镭射弹：四层冷色调能量色阶（与 revision-v2 预览对齐）
    private static final Color PULSE_DEEP = new Color(11, 42, 143, 175);
    private static final Color PULSE_ELECTRIC = new Color(30, 107, 255, 205);
    private static final Color PULSE_CYAN = new Color(78, 226, 255, 230);
    private static final Color PULSE_PALE = new Color(244, 252, 255, 255);

    // 三式融合弹：短促的橙白炮焰与向两侧排出的暖灰烟。
    private static final Color HE_FLAME = new Color(255, 130, 49, 210);
    private static final Color HE_FLAME_CORE = new Color(255, 231, 183);
    private static final Color HE_SMOKE = new Color(170, 150, 133, 150);
    private static final Color HE_SPARK = new Color(255, 182, 77, 220);

    @Override
    public void advance(float amount, CombatEngineAPI engine, WeaponAPI weapon) {
        if (engine == null || weapon == null) {
            return;
        }

        ShipAPI ship = weapon.getShip();
        if (ship == null || !ship.isAlive() || ship.isHulk()) {
            activePulseShots.clear();
            return;
        }

        // 重置开火标记
        hasFiredThisFrame = false;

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

        // 显示当前弹药类型（仅玩家舰船）
        if (isPlayerShip) {
            String ammoType = useHE ? Moci_TextLoader.getText("code_Moci_YamatoMainGunAmmoSwitch", "t001", "三式融合弹") : Moci_TextLoader.getText("code_Moci_YamatoMainGunAmmoSwitch", "t002", "脉冲镭射弹");
            engine.maintainStatusForPlayerShip(STATUS_KEY,
                    "graphics/icons/hullsys/ammo_feeder.png",
                    weapon.getDisplayName() + ": " + ammoType,
                    Moci_TextLoader.getText("code_Moci_YamatoMainGunAmmoSwitch", "t003", "按") + getKeyName(ammoSwitchKey) + Moci_TextLoader.getText("code_Moci_YamatoMainGunAmmoSwitch", "t004", "键切换弹药"),
                    false);
        }

        if (!engine.isPaused() && amount > 0f) {
            if (!useHE) {
                advancePulseCharge(amount, engine, weapon, ship.getVelocity());
            } else {
                chargeFxTimer = 0f;
            }
            advancePulseWake(amount, engine);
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
        // 标记本帧已开火
        hasFiredThisFrame = true;

        // ========== 生成枪口特效 ==========
        if (useHE) {
            Global.getSoundPlayer().playSound("moci_wpn_yamato_maingun_02", 1f, 1f,
                    weapon.getLocation(), weapon.getShip().getVelocity());
            spawnFusionMuzzle(engine, projectile, weapon.getShip().getVelocity());

            // 替换为高爆弹丸
            engine.spawnProjectile(projectile.getSource(),
                    weapon,
                    weapon.getId() + "_HE",
                    projectile.getLocation(),
                    projectile.getFacing(),
                    projectile.getSource().getVelocity());
            engine.removeEntity(projectile);
        } else {
            // 脉冲镭射弹：清冽的蓝白核心喷流 + 窄锥高速离子火花 + 针梭弹体渲染 + 飞行尾屑
            Global.getSoundPlayer().playSound("moci_wpn_yamato_maingun_01", 1f, 1f,
                    weapon.getLocation(), weapon.getShip().getVelocity());
            spawnPulseMuzzle(engine, projectile, weapon.getShip().getVelocity());
            PulseBoltRenderer.track(engine, projectile);
            if (activePulseShots.size() >= 12) {
                activePulseShots.remove(0);
            }
            activePulseShots.add(projectile);
        }

        // 更新炮管索引（用于多管武器）
        updateBarrelIndex(weapon);
    }

    private static void spawnFusionMuzzle(CombatEngineAPI engine, DamagingProjectileAPI projectile,
                                          Vector2f shipVelocity) {
        Vector2f muzzle = projectile.getSpawnLocation();
        if (!engine.getViewport().isNearViewport(muzzle, 200f)) {
            return;
        }
        float facing = projectile.getFacing();
        Vector2f forward = Misc.getUnitVectorAtDegreeAngle(facing);
        Vector2f vent = new Vector2f(muzzle.x + forward.x * 7f, muzzle.y + forward.y * 7f);

        // Each side has its own plume even when only one barrel fires.
        for (int side = -1; side <= 1; side += 2) {
            for (int i = 0; i < 7; i++) {
                float angle = facing + side * MathUtils.getRandomNumberInRange(33f, 66f);
                Vector2f velocity = MathUtils.getPointOnCircumference(shipVelocity,
                        MathUtils.getRandomNumberInRange(45f, 90f), angle);
                engine.addNebulaSmokeParticle(vent, velocity, MathUtils.getRandomNumberInRange(14f, 23f),
                        3f, 0.05f, 0.22f, MathUtils.getRandomNumberInRange(0.49f, 0.85f), HE_SMOKE);
            }
        }

        // Shorter-lived particles at the tip let the flame collapse towards the muzzle.
        engine.addSmoothParticle(vent, shipVelocity, 58f, 0.85f, 0.16f, HE_FLAME);
        for (int i = 0; i < 7; i++) {
            float offset = 5f + 7f * i;
            Vector2f point = new Vector2f(muzzle.x + forward.x * offset, muzzle.y + forward.y * offset);
            engine.addSmoothParticle(point, shipVelocity, 28f - 3f * i, 1f, 0.14f - 0.013f * i, HE_FLAME_CORE);
        }
        for (int i = 0; i < 12; i++) {
            Vector2f velocity = MathUtils.getPointOnCircumference(shipVelocity,
                    MathUtils.getRandomNumberInRange(65f, 195f), facing + MathUtils.getRandomNumberInRange(-60f, 60f));
            engine.addHitParticle(vent, velocity, MathUtils.getRandomNumberInRange(3f, 6f),
                    0.9f, MathUtils.getRandomNumberInRange(0.18f, 0.33f), HE_SPARK);
        }
    }

    /**
     * 脉冲镭射弹预热蓄能：三根炮管泛起冰青-钴蓝聚能光华，甲板柔和反光，炮口前方有少量内缩电离微粒。
     */
    private void advancePulseCharge(float amount, CombatEngineAPI engine, WeaponAPI weapon, Vector2f shipVelocity) {
        float charge = weapon.getChargeLevel();
        if (charge <= 0.02f) {
            chargeFxTimer = 0f;
            return;
        }
        Vector2f wLoc = weapon.getLocation();
        if (!engine.getViewport().isNearViewport(wLoc, 180f)) {
            return;
        }
        chargeFxTimer += amount;
        if (chargeFxTimer < 0.045f) {
            return;
        }
        chargeFxTimer = 0f;

        List<Vector2f> offsets = weapon.getSlot().isHardpoint()
                ? weapon.getSpec().getHardpointFireOffsets()
                : (weapon.getSlot().isHidden()
                ? weapon.getSpec().getHiddenFireOffsets()
                : weapon.getSpec().getTurretFireOffsets());
        if (offsets == null || offsets.isEmpty()) {
            return;
        }

        double rad = Math.toRadians(weapon.getCurrAngle());
        float cos = (float) Math.cos(rad);
        float sin = (float) Math.sin(rad);

        // 炮盾前缘的柔和钴蓝漫反射
        Vector2f deck = new Vector2f(wLoc.x + cos * 24f, wLoc.y + sin * 24f);
        engine.addSmoothParticle(deck, shipVelocity, 28f + 12f * charge, 0.28f * charge, 0.08f, PULSE_DEEP);

        int count = offsets.size();
        for (int i = 0; i < count; i++) {
            Vector2f off = offsets.get(i);
            // turretOffsets 的 x (~29.5) 位于炮管根部，炮管贴图向前延伸至 ~50px
            float tipX = off.x + 20.5f;
            float midX = off.x + 11.0f;
            float wx = wLoc.x + tipX * cos - off.y * sin;
            float wy = wLoc.y + tipX * sin + off.y * cos;
            float mx = wLoc.x + midX * cos - off.y * sin;
            float my = wLoc.y + midX * sin + off.y * cos;
            boolean activeBarrel = (i == currentBarrel);
            float boost = activeBarrel ? (0.76f + 0.24f * charge) : (0.56f + 0.20f * charge);

            Vector2f barrelTip = new Vector2f(wx, wy);
            Vector2f barrelMid = new Vector2f(mx, my);
            engine.addSmoothParticle(barrelMid, shipVelocity, 14f * boost, 0.62f * charge, 0.08f, PULSE_ELECTRIC);
            engine.addSmoothParticle(barrelTip, shipVelocity, 12.5f * boost, 0.85f * charge, 0.075f, PULSE_CYAN);
            if (activeBarrel && charge > 0.55f) {
                engine.addSmoothParticle(barrelTip, shipVelocity, 7.5f * charge, 0.96f * charge, 0.06f, PULSE_PALE);
            }

            // 少量向炮口尖端内缩的电离微粒
            float dist = MathUtils.getRandomNumberInRange(7f, 15f);
            float lateral = MathUtils.getRandomNumberInRange(-3.8f, 3.8f);
            Vector2f pStart = new Vector2f(wx + cos * dist - sin * lateral, wy + sin * dist + cos * lateral);
            float pull = dist * 7.5f;
            Vector2f pVel = new Vector2f(shipVelocity.x - cos * pull + sin * lateral * 5f,
                    shipVelocity.y - sin * pull - cos * lateral * 5f);
            engine.addHitParticle(pStart, pVel, MathUtils.getRandomNumberInRange(2.0f, 3.5f),
                    0.85f * charge, 0.10f, activeBarrel ? PULSE_PALE : PULSE_CYAN);
        }
    }

    /**
     * 脉冲镭射弹出膛：轴向白炽核心喷流 + 冰青/钴蓝体积闪光 + 窄锥高速蓝白离子火花。
     */
    private static void spawnPulseMuzzle(CombatEngineAPI engine, DamagingProjectileAPI projectile,
                                         Vector2f shipVelocity) {
        Vector2f muzzle = projectile.getSpawnLocation();
        if (!engine.getViewport().isNearViewport(muzzle, 220f)) {
            return;
        }
        float facing = projectile.getFacing();
        Vector2f forward = Misc.getUnitVectorAtDegreeAngle(facing);

        // 炮管口与外层钴蓝/冰青闪光（对准炮管尖端）
        Vector2f tip = new Vector2f(muzzle.x + forward.x * 20.5f, muzzle.y + forward.y * 20.5f);
        Vector2f back = new Vector2f(tip.x - forward.x * 10f, tip.y - forward.y * 10f);
        Vector2f front = new Vector2f(tip.x + forward.x * 4f, tip.y + forward.y * 4f);
        engine.addSmoothParticle(back, shipVelocity, 54f, 0.68f, 0.20f, PULSE_DEEP);
        engine.addSmoothParticle(front, shipVelocity, 38f, 0.90f, 0.16f, PULSE_ELECTRIC);
        engine.addSmoothParticle(front, shipVelocity, 22f, 0.96f, 0.12f, PULSE_CYAN);

        // 沿炮管轴向排布的短促白炽喷流（前端更细更短寿）
        for (int i = 0; i < 6; i++) {
            float offset = 2f + 7.5f * i;
            Vector2f pt = new Vector2f(tip.x + forward.x * offset, tip.y + forward.y * offset);
            engine.addSmoothParticle(pt, shipVelocity, 16f - 2.0f * i, 1.0f, 0.11f - 0.011f * i,
                    i < 3 ? PULSE_PALE : PULSE_CYAN);
        }

        // 10 颗 ±18° 窄锥高速蓝白离子微粒
        for (int i = 0; i < 10; i++) {
            float ang = facing + MathUtils.getRandomNumberInRange(-18f, 18f);
            float spd = MathUtils.getRandomNumberInRange(145f, 340f);
            Vector2f vel = MathUtils.getPointOnCircumference(shipVelocity, spd, ang);
            engine.addHitParticle(front, vel, MathUtils.getRandomNumberInRange(2.8f, 5.2f),
                    0.95f, MathUtils.getRandomNumberInRange(0.08f, 0.17f),
                    (i % 3 == 0) ? PULSE_PALE : PULSE_CYAN);
        }
    }

    /**
     * 飞行尾屑：为飞行中的脉冲弹沿弹尾脱落细碎的冰青/白炽离子微粒。
     */
    private void advancePulseWake(float amount, CombatEngineAPI engine) {
        if (activePulseShots.isEmpty()) {
            wakeFxTimer = 0f;
            return;
        }
        wakeFxTimer += amount;
        boolean emit = wakeFxTimer >= 0.028f;
        if (emit) {
            wakeFxTimer = 0f;
        }

        Iterator<DamagingProjectileAPI> it = activePulseShots.iterator();
        while (it.hasNext()) {
            DamagingProjectileAPI proj = it.next();
            if (proj == null || proj.isExpired() || proj.isFading() || !engine.isEntityInPlay(proj)) {
                it.remove();
                continue;
            }
            if (!emit) {
                continue;
            }
            Vector2f loc = proj.getLocation();
            if (!engine.getViewport().isNearViewport(loc, 160f)) {
                continue;
            }
            Vector2f forward = Misc.getUnitVectorAtDegreeAngle(proj.getFacing());
            float lag = MathUtils.getRandomNumberInRange(42f, 108f);
            float side = MathUtils.getRandomNumberInRange(-4.2f, 4.2f);
            Vector2f pt = new Vector2f(loc.x - forward.x * lag - forward.y * side,
                    loc.y - forward.y * lag + forward.x * side);
            Vector2f drift = new Vector2f(forward.x * 90f - forward.y * side * 8f,
                    forward.y * 90f + forward.x * side * 8f);
            engine.addHitParticle(pt, drift, MathUtils.getRandomNumberInRange(2.4f, 4.4f),
                    0.85f, MathUtils.getRandomNumberInRange(0.09f, 0.16f),
                    Math.random() < 0.35 ? PULSE_PALE : PULSE_CYAN);
        }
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

    /**
     * 脉冲镭射弹针梭弹体渲染器（每场战斗单例，叠加渲染四层尖锐针梭能量弹体）。
     * 原版 BALLISTIC_AS_BEAM 弹体已设为透明，由此渲染器接管飞行视觉。
     */
    private static final class PulseBoltRenderer extends BaseCombatLayeredRenderingPlugin {
        private static final String RENDERER_KEY = "MOCI_YAMATO_PULSE_BOLT_RENDERER";
        private static final int SEGMENTS = 14;
        private static final float[] PROFILE_U = new float[SEGMENTS + 1];
        private static final float[] PROFILE_W = new float[SEGMENTS + 1];
        private static final float[] PROFILE_A = new float[SEGMENTS + 1];

        static {
            float invSeg = 1f / SEGMENTS;
            float noseU = 0.14f;
            float invNoseU = 1f / noseU;
            float invTailSpan = 1f / (1f - noseU);
            for (int i = 0; i <= SEGMENTS; i++) {
                float u = i * invSeg;
                PROFILE_U[i] = u;
                if (u <= noseU) {
                    float t = u * invNoseU;
                    PROFILE_W[i] = (float) Math.sin(t * (Math.PI * 0.5));
                    PROFILE_A[i] = 0.45f + 0.55f * t;
                } else {
                    float tail = 1f - (u - noseU) * invTailSpan;
                    PROFILE_W[i] = (float) Math.pow(Math.max(0f, tail), 1.55);
                    PROFILE_A[i] = (float) Math.pow(Math.max(0f, tail), 1.25);
                }
            }
        }

        private final CombatEngineAPI engine;
        private final List<DamagingProjectileAPI> bolts = new ArrayList<>();

        private PulseBoltRenderer(CombatEngineAPI engine) {
            this.engine = engine;
        }

        static void track(CombatEngineAPI engine, DamagingProjectileAPI proj) {
            if (engine == null || proj == null) return;
            Object existing = engine.getCustomData().get(RENDERER_KEY);
            PulseBoltRenderer renderer;
            if (existing instanceof PulseBoltRenderer r && !r.isExpired()) {
                renderer = r;
            } else {
                renderer = new PulseBoltRenderer(engine);
                engine.getCustomData().put(RENDERER_KEY, renderer);
                engine.addLayeredRenderingPlugin(renderer);
            }
            renderer.bolts.add(proj);
        }

        @Override
        public EnumSet<CombatEngineLayers> getActiveLayers() {
            return EnumSet.of(CombatEngineLayers.ABOVE_SHIPS_AND_MISSILES_LAYER);
        }

        @Override
        public float getRenderRadius() {
            return 100000f;
        }

        @Override
        public boolean isExpired() {
            return Global.getCombatEngine() != engine || engine.isCombatOver();
        }

        @Override
        public void advance(float amount) {
            if (bolts.isEmpty()) return;
            Iterator<DamagingProjectileAPI> it = bolts.iterator();
            while (it.hasNext()) {
                DamagingProjectileAPI p = it.next();
                if (p == null || p.isExpired() || !engine.isEntityInPlay(p)) {
                    it.remove();
                }
            }
        }

        @Override
        public void render(CombatEngineLayers layer, ViewportAPI viewport) {
            if (bolts.isEmpty() || viewport == null) return;
            float viewAlpha = viewport.getAlphaMult();
            if (viewAlpha <= 0.005f) return;

            GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_CURRENT_BIT);
            try {
                GL11.glDisable(GL11.GL_TEXTURE_2D);
                GL11.glDisable(GL11.GL_ALPHA_TEST);
                GL11.glDisable(GL11.GL_CULL_FACE);
                GL11.glEnable(GL11.GL_BLEND);
                GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);

                for (int i = 0; i < bolts.size(); i++) {
                    DamagingProjectileAPI p = bolts.get(i);
                    if (p == null || p.isExpired() || !engine.isEntityInPlay(p)) continue;
                    Vector2f loc = p.getLocation();
                    if (!viewport.isNearViewport(loc, 260f)) continue;
                    float fade = viewAlpha * (p.isFading() ? Math.max(0f, p.getBrightness()) : 1f);
                    if (fade <= 0.005f) continue;

                    float age = p.getElapsed();
                    float stretch = age < 0.035f ? (0.35f + 0.65f * (age * (1f / 0.035f))) : 1f;
                    double rad = Math.toRadians(p.getFacing());
                    float fx = (float) Math.cos(rad);
                    float fy = (float) Math.sin(rad);
                    float sx = -fy;
                    float sy = fx;

                    // 针梭弹体：前端尖锐刺出 (+22px)，后端拉长渐细 (-146px)
                    float nose = 22f * stretch;
                    float len = 168f * stretch;
                    float tipX = loc.x + fx * nose;
                    float tipY = loc.y + fy * nose;

                    // 四层叠加：钴蓝气动外晕 -> 电蓝等离子体 -> 冰青内鞘 -> 白炽针芯
                    drawShuttle(tipX, tipY, fx, fy, sx, sy, len, 13.5f, 0.05f, 0.22f, 0.85f, 0.34f * fade);
                    drawShuttle(tipX, tipY, fx, fy, sx, sy, len * 0.94f, 8.2f, 0.12f, 0.48f, 1.0f, 0.68f * fade);
                    drawShuttle(tipX - fx * 2f, tipY - fy * 2f, fx, fy, sx, sy, len * 0.84f, 4.4f, 0.36f, 0.90f, 1.0f, 0.90f * fade);
                    drawShuttle(tipX - fx * 4f, tipY - fy * 4f, fx, fy, sx, sy, len * 0.68f, 2.0f, 0.96f, 0.99f, 1.0f, 1.0f * fade);
                }
            } finally {
                GL11.glPopAttrib();
            }
        }

        private static void drawShuttle(float tipX, float tipY, float fx, float fy, float sx, float sy,
                                        float length, float maxHalfWidth,
                                        float r, float g, float b, float alpha) {
            GL11.glBegin(GL11.GL_TRIANGLE_STRIP);
            for (int i = 0; i <= SEGMENTS; i++) {
                float along = PROFILE_U[i] * length;
                float hw = PROFILE_W[i] * maxHalfWidth;
                float a = PROFILE_A[i] * alpha;
                float cx = tipX - fx * along;
                float cy = tipY - fy * along;
                GL11.glColor4f(r, g, b, a);
                GL11.glVertex2f(cx + sx * hw, cy + sy * hw);
                GL11.glVertex2f(cx - sx * hw, cy - sy * hw);
            }
            GL11.glEnd();
        }
    }
}
