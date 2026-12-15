package data.scripts.weapons.misc;

import data.scripts.combat.Moci_CollisionStateManager;
import data.scripts.weapons.mech.Moci_MechProjDecoWeaponEffect;
import data.scripts.weapons.mech.Moci_MechSystemFollowerAnimationWeapon;

import java.awt.Color;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.lazywizard.lazylib.CollisionUtils;
import org.lazywizard.lazylib.MathUtils;
import org.lazywizard.lazylib.VectorUtils;
import org.lazywizard.lazylib.combat.AIUtils;
import org.lwjgl.util.vector.Vector2f;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BaseCombatLayeredRenderingPlugin;
import com.fs.starfarer.api.combat.CollisionClass;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatEngineLayers;
import com.fs.starfarer.api.combat.CombatEntityAPI;
import com.fs.starfarer.api.combat.DamageType;
import com.fs.starfarer.api.combat.EveryFrameWeaponEffectPlugin;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipCommand;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.api.combat.listeners.AdvanceableListener;
import com.fs.starfarer.api.graphics.SpriteAPI;
import com.fs.starfarer.api.loading.DamagingExplosionSpec;
import com.fs.starfarer.api.loading.WeaponSlotAPI;
import com.fs.starfarer.api.util.Misc;

import static data.scripts.weapons.mech.Moci_MechProjDecoWeaponEffect.syncFirePoint;

/**
 * 机甲打桩武器效果实现
 * 该类实现了一个特殊的机甲打桩武器效果，包括:
 * 1. 冲刺和打桩动画控制
 * 2. 碰撞检测和伤害应用
 * 3. 视觉和声音效果
 * 4. 机甲各部件的协调动画
 */
public class Moci_Weapon2Effect implements EveryFrameWeaponEffectPlugin {
    private boolean init = false;
  private static final float EXPLODE_DELAY = 2;
  private WeaponAPI source;
  private static final String OTHER_WEAPON_ID = "Moci_Weapon1";
  // 缓存差值向量，避免重复创建
  private final Vector2f diffVector = new Vector2f();

    @Override
    public void advance(float amount, CombatEngineAPI engine, WeaponAPI weapon) {
        if (engine == null || engine.isPaused()) {
            return;
        }
        if (!init) {
            init = true;
            weapon.getShip().addListener(new Moci_EffectScript(weapon));
            ShipAPI ship = weapon.getShip();
            String slotId = weapon.getSlot().getId();
            String sourceId = slotId + "_SOURCE";
            for (WeaponAPI w : ship.getAllWeapons()) {
                if (sourceId.equals(w.getSlot().getId())) {
                    source = w;
                    break;
                }
            }
            if (source != null) {
        // 使用缓存的向量进行计算
        Vector2f.sub(weapon.getSlot().getLocation(), source.getSlot().getLocation(), diffVector);
                Vector2f firePoint = weapon.getSpec().getTurretFireOffsets().get(0);
        syncFirePoint(source, diffVector, firePoint);
        
        // 创建一次透明颜色对象
        Color transparentColor = new Color(0, 0, 0, 0);
        // 隐藏源武器的所有精灵
                if (source.getSprite() != null) {
          source.getSprite().setColor(transparentColor);
                }
                if (source.getBarrelSpriteAPI() != null) {
          source.getBarrelSpriteAPI().setColor(transparentColor);
                }
                if (source.getUnderSpriteAPI() != null) {
          source.getUnderSpriteAPI().setColor(transparentColor);
                }
                if (source.getGlowSpriteAPI() != null) {
          source.getGlowSpriteAPI().setColor(transparentColor);
                }
            }
        }
        if (source != null) {
            weapon.setCurrAngle(source.getCurrAngle());
        }
    }

  /**
   * 机甲打桩武器效果的主要实现类
   * 该类负责管理武器的状态机、动画控制和效果执行
   * 实现了AdvanceableListener接口以便每帧更新
   */
    public static class Moci_EffectScript implements AdvanceableListener {
        final ShipAPI ship;
        final WeaponAPI weapon;
        private static final String CHARGE_COLLISION = "moci.alteisen.pile";
        // Above the MS baseline (100), below disabled, launching and refitting states.
        private static final int CHARGE_PRIORITY = 150;
        private final Vector2f previousTip = new Vector2f();
        private final Vector2f hitPoint = new Vector2f();
        private EmbeddedPile contact;
        private int owner;
    int chargeUP = 6; // 充能动画帧数
    int fire = 10; // 发射动画帧数
        float timer = 0;
        boolean fired = false;
        private static final float ENGINE_GLOW_MULT = 2f; // 引擎发光倍数
        private Moci_MechSystemFollowerAnimationWeapon wingPlugin = null;
    private punchAnimController controller = null;
    // 缓存所有武器以避免重复获取
    private List<WeaponAPI> cachedWeapons = null;
    // 缓存其他武器ID的武器，避免每帧遍历
    private WeaponAPI otherWeapon = null;

    // 自动瞄准相关常量
    private static final float AUTO_AIM_SEARCH_CONE_ANGLE = 10f; // 索敌锥角 (度)
    private static final float AUTO_AIM_SEARCH_RANGE = 500f;     // 索敌范围
    private static final float AUTO_AIM_WEIGHT_BALANCE_DISTANCE = 350f; // 权重平衡距离
    private static final float AUTO_AIM_ROTATION_DEGREES_PER_SECOND = 5f; // 每秒最大辅助转角


    /**
     * 构造函数，初始化武器效果脚本
     * @param weapon 关联的武器对象
     */
        private Moci_EffectScript(WeaponAPI weapon) {
            this.ship = weapon.getShip();
            this.weapon = weapon;
      
      // 缓存所有武器
      this.cachedWeapons = ship.getAllWeapons();
      
      // 初始化时查找所需的武器
      for (WeaponAPI w : cachedWeapons) {
        String slotId = w.getSlot().getId();
        if (slotId.equals("WING_R")) {
                    this.wingPlugin = (Moci_MechSystemFollowerAnimationWeapon) w.getEffectPlugin();
                }
        
        // 缓存OTHER_WEAPON_ID对应的武器
        if (w.getId().equals(OTHER_WEAPON_ID)) {
          this.otherWeapon = w;
        }
            }

      if (controller == null) {
             Set<Object[]> weapons = new HashSet<>();
             WeaponAPI body = null;
        for (WeaponAPI w : cachedWeapons) {
                 if (w.getSlot().getId().equals("BODY")) {
                     body = w;
                 }
                 if (punchAnimController.LINKED_WEAPON_SLOTS.contains(w.getSlot().getId())) {
                     if (w.getSprite() == null) {
                         continue;
                     }
                 float cx = w.getSprite().getCenterX();
                 float cy = w.getSprite().getCenterY();
            Object[] obj = new Object[] {w, cx, cy};
                 weapons.add(obj);
          }
                 }
                 controller = new punchAnimController(weapons, body, ship);
                 ship.addListener(controller);
             }
        }

    /**
     * 武器状态枚举，用于控制武器的状态机
     * 现在改为public以便外部访问
     */
        public enum State {
      IDLE(0),      // 空闲状态
      CHARGE_UP(2), // 冲刺时限（秒）
      PUNCH(0),     // 打击状态
      REBOUND(1),   // 反弹状态，持续1秒
      DE_CHARGE(0); // 放电状态
            private final float duration;

            State(float duration) {
                this.duration = duration;
            }
        }

        // 改为public以便外部访问
        public State state = State.IDLE;

        /**
         * 获取当前武器状态
         * @return 当前状态
         */
        public State getCurrentState() {
            return state;
        }
        
        /**
         * 检查是否处于充能状态
         * @return 如果处于充能状态则返回true
         */
        public boolean isCharging() {
            return state == State.CHARGE_UP;
        }

        /**
     * 触发武器开火
     * 只有在IDLE状态下才能触发
         */
        public void setFire() {
            CombatEngineAPI engine = Global.getCombatEngine();
            if (state != State.IDLE || engine == null || !activeShip(engine, ship) || ship.isLanding()
                    || ship.isLiftingOff() || weapon.isDisabled() || !finite(weapon.getFirePoint(0))) return;
            state = State.CHARGE_UP;
            timer = 0f;
            fired = false;
            owner = ship.getOwner();
            previousTip.set(weapon.getFirePoint(0));
            Moci_CollisionStateManager.getInstance().setCollisionModifier(ship, CHARGE_COLLISION,
                    CHARGE_PRIORITY, CollisionClass.FIGHTER);
            if (wingPlugin != null) wingPlugin.setExtraActive(true);
            controller.setTarget(20, .3f, 10f, State.CHARGE_UP);
        }

        @Override
        public void advance(float amount) {
            CombatEngineAPI engine = Global.getCombatEngine();
            if (engine == null || engine.isPaused() || amount <= 0f || !Float.isFinite(amount)) return;
            if (weapon.getAnimation() != null) weapon.getAnimation().pause();
            if (state == State.CHARGE_UP || state == State.PUNCH) {
                if (!activeShip(engine, ship) || ship.getOwner() != owner || ship.isLanding() || ship.isLiftingOff()
                        || weapon.isDisabled() || ship.getCollisionClass() != CollisionClass.FIGHTER) {
                    finish(false);
                    return;
                }
                if (otherWeapon != null) otherWeapon.setForceNoFireOneFrame(true);
            }
            if (state == State.CHARGE_UP) {
                // Keep the original dash speed, turn limit and recovery window.
                ship.blockCommandForOneFrame(ShipCommand.DECELERATE);
                ship.blockCommandForOneFrame(ShipCommand.ACCELERATE_BACKWARDS);
                ship.blockCommandForOneFrame(ShipCommand.TURN_LEFT);
                ship.blockCommandForOneFrame(ShipCommand.TURN_RIGHT);
                ship.blockCommandForOneFrame(ShipCommand.STRAFE_LEFT);
                ship.blockCommandForOneFrame(ShipCommand.STRAFE_RIGHT);
                timer += amount;
                ship.getMutableStats().getMaxSpeed().modifyFlat("Moci_Weapon2", 350);
                ship.getMutableStats().getAcceleration().modifyFlat("Moci_Weapon2", 10000);
                ship.giveCommand(ShipCommand.ACCELERATE, null, 0);
                ship.getEngineController().extendFlame(this, ENGINE_GLOW_MULT, ENGINE_GLOW_MULT, ENGINE_GLOW_MULT);
                if (weapon.getAnimation().getFrame() < chargeUP) weapon.getAnimation().play();
                advanceCharge(engine, amount);
            } else if (state == State.PUNCH) {
                advanceContact(engine, amount);
            } else if (state == State.REBOUND) {
                timer += amount;
                if (timer > State.REBOUND.duration) recover();
            } else if (state == State.DE_CHARGE) {
                int current = weapon.getAnimation().getFrame();
                if (current == 0) {
                    state = State.IDLE;
                } else {
                    timer += amount * weapon.getAnimation().getFrameRate();
                    int frames = (int)timer;
                    timer -= frames;
                    weapon.getAnimation().setFrame(Math.max(0, current - frames));
                }
            }
        }

        private void recover() {
            timer = 0f;
            state = State.DE_CHARGE;
            if (wingPlugin != null) wingPlugin.setExtraActive(false);
            controller.setTarget(0f, .2f, 0f, State.DE_CHARGE);
        }

        private void advanceCharge(CombatEngineAPI engine, float amount) {
            Vector2f tip = weapon.getFirePoint(0);
            if (!finite(tip) || !Float.isFinite(weapon.getCurrAngle())) {
                finish(false);
                return;
            }
            // Steering never grants a hit. Resolve the first physical contact, even for an unlocked ship.
            ShipAPI touched = firstContact(engine, tip);
            if (touched != null) {
                clearBoost();
                normalizeShipSpeed();
                contact = new EmbeddedPile(ship, touched, hitPoint, weapon.getCurrAngle());
                state = State.PUNCH;
                timer = 0f;
                weapon.getAnimation().setFrame(chargeUP);
                controller.setTarget(-30f, .15f, .1f, State.PUNCH);
                CombatEntityAPI host = engine.addLayeredRenderingPlugin(contact);
                if (host != null) host.getLocation().set(hitPoint);
                contact.follow();
                return;
            }
            if (timer > State.CHARGE_UP.duration) {
                finish(false);
                normalizeShipSpeed();
                return;
            }
            previousTip.set(tip);
            steer(engine, amount);
        }

        private ShipAPI firstContact(CombatEngineAPI engine, Vector2f tip) {
            ShipAPI closest = null;
            float best = Float.POSITIVE_INFINITY;
            float stepSq = MathUtils.getDistanceSquared(previousTip, tip);
            // Never sweep a teleport through intervening ships.
            if (!Float.isFinite(stepSq) || stepSq > 120f * 120f) {
                previousTip.set(tip);
                stepSq = 0f;
            }
            for (ShipAPI enemy : AIUtils.getNearbyEnemies(ship, ship.getCollisionRadius() + 100f)) {
                if (!enemyShip(engine, enemy)) continue;
                Vector2f point = null;
                if (CollisionUtils.isPointWithinBounds(previousTip, enemy)) point = previousTip;
                else if (enemy.getExactBounds() != null && stepSq > .0001f)
                    point = CollisionUtils.getCollisionPoint(previousTip, tip, enemy);
                if (point == null && CollisionUtils.isPointWithinBounds(tip, enemy)) point = tip;
                if (point == null) continue;
                float distance = MathUtils.getDistanceSquared(previousTip, point);
                if (distance < best) {
                    closest = enemy;
                    best = distance;
                    hitPoint.set(point);
                }
            }
            return closest;
        }

        private boolean enemyShip(CombatEngineAPI engine, ShipAPI other) {
            return other != ship && !other.isFighter() && other.getOwner() != owner
                    && activeShip(engine, other);
        }

        private void steer(CombatEngineAPI engine, float amount) {
            boolean player = engine.getPlayerShip() == ship && ship.getShipAI() == null;
            ShipAPI lock = player ? ship.getShipTarget() : null;
            ShipAPI chosen = null;
            float best = -Float.MAX_VALUE;
            for (ShipAPI enemy : AIUtils.getNearbyEnemies(ship, AUTO_AIM_SEARCH_RANGE)) {
                if (!enemyShip(engine, enemy)) continue;
                float angle = VectorUtils.getAngle(ship.getLocation(), enemy.getLocation());
                float error = Math.abs(MathUtils.getShortestRotation(ship.getFacing(), angle));
                if (error > AUTO_AIM_SEARCH_CONE_ANGLE * .5f) continue;
                if (enemy == lock) {
                    chosen = enemy;
                    break;
                }
                float score = calculateTargetWeight(enemy, ship);
                if (score > best) {
                    chosen = enemy;
                    best = score;
                }
            }
            if (chosen == null) return;
            // Let the pilot line up a particular part of the hull without steering back to its centre.
            Vector2f cursor = player ? ship.getMouseTarget() : null;
            if (finite(cursor) && CollisionUtils.isPointWithinBounds(cursor, chosen)) return;
            float angle = VectorUtils.getAngle(ship.getLocation(), chosen.getLocation());
            float error = MathUtils.getShortestRotation(ship.getFacing(), angle);
            float limit = AUTO_AIM_ROTATION_DEGREES_PER_SECOND * amount;
            if (Math.abs(error) > .1f) ship.setFacing(ship.getFacing() + Math.max(-limit, Math.min(limit, error)));
        }

        private void advanceContact(CombatEngineAPI engine, float amount) {
            if (!contact.update(engine, amount)) {
                finish(false);
                return;
            }
            contact.follow();
            if (!fired && contact.elapsed >= EmbeddedPile.IMPACT) {
                fired = true;
                executePunchEffect(engine, contact.victim, new Vector2f(contact.point), contact.heading);
            }
            if (fired) weapon.getAnimation().setFrame(Math.min(weapon.getAnimation().getNumFrames() - 1,
                    fire + (int)((contact.elapsed - EmbeddedPile.IMPACT) * weapon.getAnimation().getFrameRate())));
            if (contact.elapsed >= EmbeddedPile.RELEASE) {
                if (contact.valid(engine)) contact.recoil();
                finish(true);
            }
        }

        private void clearBoost() {
            ship.getMutableStats().getMaxSpeed().unmodify("Moci_Weapon2");
            ship.getMutableStats().getAcceleration().unmodify("Moci_Weapon2");
        }

        private void finish(boolean completed) {
            if (state == State.CHARGE_UP) clearBoost();
            Moci_CollisionStateManager.getInstance().removeCollisionModifier(ship, CHARGE_COLLISION);
            if (contact != null) contact.ended = true;
            contact = null;
            timer = 0f;
            if (completed) {
                weapon.getAnimation().setFrame(0);
                state = State.REBOUND;
                controller.setTarget(20f, .2f, .1f, State.REBOUND);
            } else {
                recover();
            }
        }

    /**
     * 计算潜在目标的权重，用于自动瞄准
     * @param potentialTarget 潜在目标舰船
     * @param selfShip 自身舰船
     * @return 目标权重，越高越好
     */
    private float calculateTargetWeight(ShipAPI potentialTarget, ShipAPI selfShip) {
        if (potentialTarget == null || selfShip == null) return -1f;

        float distance = MathUtils.getDistance(selfShip, potentialTarget);
        float angleToTarget = VectorUtils.getAngle(selfShip.getLocation(), potentialTarget.getLocation());
        float shipFacing = selfShip.getFacing();
        // 角度差，0表示正前方，AUTO_AIM_SEARCH_CONE_ANGLE/2 表示在锥形边缘
        float angleDifference = Math.abs(Misc.getAngleDiff(shipFacing, angleToTarget));

        // 分数越高越好
        // 角度分数：越接近0度越好，最大为 AUTO_AIM_SEARCH_CONE_ANGLE / 2f
        float angleScore = Math.max(0, (AUTO_AIM_SEARCH_CONE_ANGLE / 2f) - angleDifference);
        // 距离分数：越近越好，最大为 AUTO_AIM_SEARCH_RANGE
        float distanceScore = Math.max(0, AUTO_AIM_SEARCH_RANGE - distance);

        float angleFactor;
        float distanceFactor;

        if (distance <= AUTO_AIM_WEIGHT_BALANCE_DISTANCE) {
            angleFactor = 2.0f; // 近距离时，角度更重要
            distanceFactor = 1.0f;
        } else {
            angleFactor = 1.0f; // 远距离时，距离更重要
            distanceFactor = 2.0f;
        }
        // 基础权重，防止0权重
        float baseWeight = 1.0f;
        return baseWeight + (angleScore * angleFactor) + (distanceScore * distanceFactor);
    }


    /**
     * 规范化舰船速度，确保不超过最大速度
     */
    private void normalizeShipSpeed() {
                float defaultMaxSpeed = ship.getMaxSpeed();
                if (ship.getVelocity().length() > defaultMaxSpeed) {
                    Vector2f velocity = ship.getVelocity();
                    velocity.normalise();
                    velocity.scale(defaultMaxSpeed);
                    ship.getVelocity().set(velocity);
                }
    }

    /**
     * 执行打桩效果，包括伤害应用和视觉效果
     */
    private void executePunchEffect(CombatEngineAPI engine, ShipAPI target, Vector2f point, float heading) {
      float angle = 180 + heading;
      // 获取触发武器的伤害值
      float damage = 0;
      for (WeaponAPI w : ship.getAllWeapons()) {
          if (w.getId().equals("Moci_Weapon2")) {
              damage = w.getDamage().getDamage();
              break;
          }
      }
      
      // 应用伤害（打桩机）
      engine.applyDamage(target, point, damage, DamageType.KINETIC, damage, true, false, ship);
      
      engine.addLayeredRenderingPlugin(new DelayedImpact(target, point, heading, ship, damage));

      // 播放音效
      Global.getSoundPlayer().playSound("moci_wpn_weapon_02", 1f, 1f, point, new Vector2f());
      
      // 缓存向量对象，减少创建
      Vector2f vel = new Vector2f();
      Vector2f particlePos = new Vector2f();
      Color smokeColor = new Color(0.6f, 0.6f, 0.6f, 0.5f);
      Color hitColor1 = new Color(255, 125, 50);
      Color hitColor2 = new Color(255, 20, 10);
      Color hitColor3 = new Color(255, 200, 50);
      Color hitColor4 = new Color(255, 234, 212);
      
      // 添加烟雾粒子效果
      for (int i = 0; i < 20; i++) {
        // 重用向量对象
        vel.set(0, 0);
        MathUtils.getRandomPointInCone(vel, 100, angle - 20, angle + 20);
        vel.scale((float) Math.random());
        Vector2f.add(vel, ship.getVelocity(), vel);
        
        float grey = MathUtils.getRandomNumberInRange(0.5f, 0.75f);
        smokeColor = new Color(grey, grey, grey, MathUtils.getRandomNumberInRange(0.25f, 0.75f));
        
        particlePos.set(point);
        MathUtils.getRandomPointInCircle(particlePos, 5);
        
        engine.addSmokeParticle(
            particlePos,
            vel,
            MathUtils.getRandomNumberInRange(5, 20),
            MathUtils.getRandomNumberInRange(0.25f, 0.75f),
            MathUtils.getRandomNumberInRange(0.25f, 1f),
            smokeColor);
      }
      
      // 添加撞击粒子效果
      for (int i = 0; i < 10; i++) {
        vel.set(0, 0);
        MathUtils.getRandomPointInCone(vel, 250, angle - 20, angle + 20);
        Vector2f.add(vel, ship.getVelocity(), vel);
        
        engine.addSmoothParticle(
            point,
            vel,
            MathUtils.getRandomNumberInRange(2, 4),
            1,
            MathUtils.getRandomNumberInRange(0.05f, 0.25f),
            hitColor1);
      }
      
      // 添加爆炸核心粒子效果
      vel.set(0, 0);
      MathUtils.getRandomPointInCone(vel, 100, angle - 20, angle + 20);
      vel.scale((float) Math.random());
      Vector2f.add(vel, ship.getVelocity(), vel);
      
      engine.addSmoothParticle(point, vel, 100, 0.5f, 0.5f, hitColor2);
      engine.addSmoothParticle(point, vel, 80, 0.75f, 0.15f, hitColor3);
      engine.addSmoothParticle(point, vel, 50, 1, 0.05f, hitColor4);
    }
    
  }

  /**
   * 打桩动画控制器类
   * 负责协调机甲各部件的动画，实现打桩动作的视觉效果
   */
  private static class punchAnimController implements AdvanceableListener {
    final Set<Object[]> weapons;
    final WeaponAPI body;
    final ShipAPI ship;
    private float originalBodyAngle = 0f;
    private float originalBodyArc = 0f;
    private boolean slotModified = false;
    
    // 需要协调动画的武器槽位
    private static final Set<String> LINKED_WEAPON_SLOTS =
        new HashSet<>(
            Arrays.asList(
                "HEAD", "BODY", "WING_R", "SHOULDER_R", "ARM_L", "SHOULDER_L", "WING_L", "WING_B"));
    // 需要旋转的部件
    private static final Set<String> ROTATING_PARTS =
        new HashSet<>(Arrays.asList("BODY", "WING_B"));
    // 左侧部件
    private static final Set<String> LEFT_PARTS =
        new HashSet<>(Arrays.asList("ARM_L", "SHOULDER_L", "WING_L"));
    // 右侧部件
    private static final Set<String> RIGHT_PARTS =
        new HashSet<>(Arrays.asList("SHOULDER_R", "WING_R"));
    private static final String HEAD_SLOT = "HEAD";
    
    // 用于隐藏舰船原始精灵
    private float originalShipSpriteWidth = 0f;
    private float originalShipSpriteHeight = 0f;
    private boolean hasStoredOriginalSize = false;
    
    // 缓存不同类型的武器部件，避免每帧重新判断
    private final List<Object[]> rotatingParts = new ArrayList<>();
    private final List<Object[]> headParts = new ArrayList<>();
    private final List<Object[]> rightParts = new ArrayList<>();
    private final List<Object[]> leftParts = new ArrayList<>();
    private final List<Object[]> otherParts = new ArrayList<>();
    
    // 缓存机体中心点
    private Vector2f bodyCenter = new Vector2f();

    /**
     * 构造函数
     * @param weapons 需要控制的武器集合
     * @param body 机体主体武器
     * @param ship 舰船对象
     */
    private punchAnimController(Set<Object[]> weapons, WeaponAPI body, ShipAPI ship) {
      this.weapons = weapons;
      this.body = body;
      this.ship = ship;
      if (body != null && body.getSlot() != null) {
        WeaponSlotAPI slot = body.getSlot();
        originalBodyAngle = slot.getAngle();
        originalBodyArc = slot.getArc();
        bodyCenter.set(body.getSlot().getLocation());
      }
      
      // 预先分类所有武器部件
      for (Object[] obj : weapons) {
        WeaponAPI weapon = (WeaponAPI) obj[0];
        String slotId = weapon.getSlot().getId();
        
        if (ROTATING_PARTS.contains(slotId)) {
          rotatingParts.add(obj);
        } else if (slotId.equals(HEAD_SLOT)) {
          headParts.add(obj);
        } else if (RIGHT_PARTS.contains(slotId)) {
          rightParts.add(obj);
        } else if (LEFT_PARTS.contains(slotId)) {
          leftParts.add(obj);
        } else {
          otherParts.add(obj);
        }
      }
    }

    // 动画控制参数
    float punchTargetAngle = 0;
    float currentAngle = 0;
    float timer = 0;
    float actionTime = 0;
    float waitWhenArrive = 0;
    private STATE state = STATE.IDLE;
    private Moci_EffectScript.State currentAnimPhase = Moci_EffectScript.State.IDLE;

    /**
     * 动画控制器状态枚举
     */
    enum STATE {
      IDLE,  // 空闲
      PUNCH, // 打击动作
      WAIT,  // 等待
      BACK   // 回退动作
    }

    /**
     * 设置动画目标
     * @param angle 目标角度
     * @param actionTime 动作时间
     * @param waitWhenArrive 到达后等待时间
     * @param animPhase 当前动画阶段
     */
    public void setTarget(
        float angle, float actionTime, float waitWhenArrive, Moci_EffectScript.State animPhase) {
      // 如果已经在执行相同阶段的动画，则不重复设置
      if (state != STATE.IDLE && currentAnimPhase == animPhase) {
        return;
      }
      this.currentAnimPhase = animPhase;
      punchTargetAngle = angle;
      this.actionTime = actionTime;
      this.waitWhenArrive = waitWhenArrive;
      this.state = STATE.PUNCH;
      timer = 0;
      
      // 隐藏舰船原始精灵，使用武器精灵代替
      if (!hasStoredOriginalSize && ship.getSpriteAPI() != null) {
        originalShipSpriteWidth = ship.getSpriteAPI().getWidth();
        originalShipSpriteHeight = ship.getSpriteAPI().getHeight();
        hasStoredOriginalSize = true;
        ship.getSpriteAPI().setSize(0f, 0f);
      }
      
      // 修改机体武器槽位以允许360度旋转
      if (body != null && body.getSlot() != null && !slotModified) {
        WeaponSlotAPI slot = body.getSlot();
        slot.setArc(360f);
        slotModified = true;
      }
    }

    /**
     * 每帧更新方法，实现动画控制逻辑
     * @param amount 时间增量
     */
    @Override
    public void advance(float amount) {
      // PUNCH状态：执行打击动作
      if (state == STATE.PUNCH) {
        timer += amount;
        float progress = Math.min(1, timer / actionTime);
        currentAngle = Misc.interpolate(0, punchTargetAngle, progress);
        if (progress == 1) {
          state = STATE.WAIT;
          timer = 0;
        }
      } 
      // WAIT状态：等待指定时间
      else if (state == STATE.WAIT) {
        timer += amount;
        // 充能状态下不进入BACK状态，保持姿势
        if (currentAnimPhase == Moci_EffectScript.State.CHARGE_UP) {
          // 空实现，保持当前姿势
        } else if (timer >= waitWhenArrive) {
          state = STATE.BACK;
          timer = 0;
        }
      } 
      // BACK状态：执行回退动作
      else if (state == STATE.BACK) {
        // 根据不同动画阶段调整回退速度
        float effectiveActionTime = actionTime;
        if (currentAnimPhase == Moci_EffectScript.State.DE_CHARGE) {
          effectiveActionTime = actionTime * 2.5f;
        } else if (currentAnimPhase == Moci_EffectScript.State.REBOUND) {
          effectiveActionTime = actionTime * 1.8f;
        }
        timer += amount;
        float progress = Math.min(1, timer / effectiveActionTime);
        currentAngle = Misc.interpolate(punchTargetAngle, 0, progress);
        if (progress == 1) {
          state = STATE.IDLE;
          timer = 0;
          // 恢复舰船原始精灵
          if (currentAnimPhase == Moci_EffectScript.State.DE_CHARGE
              && hasStoredOriginalSize
              && ship.getSpriteAPI() != null) {
            ship.getSpriteAPI().setSize(originalShipSpriteWidth, originalShipSpriteHeight);
          }
          // 恢复机体武器槽位原始设置
          if (currentAnimPhase == Moci_EffectScript.State.DE_CHARGE
              && body != null
              && body.getSlot() != null
              && slotModified) {
            WeaponSlotAPI slot = body.getSlot();
            slot.setArc(originalBodyArc);
            slot.setAngle(originalBodyAngle);
            slotModified = false;
          }
        }
      }
      
      // 更新机体中心点
      if (body != null) {
        bodyCenter.set(body.getSlot().getLocation());
      }
      
      // 处理旋转部件
      for (Object[] obj : rotatingParts) {
        WeaponAPI weapon = (WeaponAPI) obj[0];
        String slotId = weapon.getSlot().getId();
        float rotationAngle = currentAngle;
        
        if (slotId.equals("BODY")) {
          if (currentAnimPhase == Moci_EffectScript.State.CHARGE_UP) {
            rotationAngle = -currentAngle * 0.7f;
          } else if (currentAnimPhase == Moci_EffectScript.State.PUNCH) {
            rotationAngle = -currentAngle * 1.2f;
          } else if (currentAnimPhase == Moci_EffectScript.State.REBOUND) {
            rotationAngle = currentAngle * 0.8f;
          }
        } else if (slotId.equals("WING_B")) {
          if (currentAnimPhase == Moci_EffectScript.State.CHARGE_UP) {
            rotationAngle = currentAngle * 1.2f;
          } else if (currentAnimPhase == Moci_EffectScript.State.PUNCH) {
            rotationAngle = -currentAngle * 0.9f;
          } else if (currentAnimPhase == Moci_EffectScript.State.REBOUND) {
            rotationAngle = -currentAngle * 0.7f;
          }
        }
        
        weapon.setCurrAngle(rotationAngle + ship.getFacing());
      }
      
      // 处理头部部件
      processPartGroup(headParts, getHeadAngle());
      
      // 处理右侧部件
      processPartGroup(rightParts, getRightPartsAngle());
      
      // 处理左侧部件
      processPartGroup(leftParts, getLeftPartsAngle());
      
      // 处理其他部件
      processPartGroup(otherParts, currentAngle);
    }
    
    /**
     * 根据当前动画阶段获取头部角度
     */
    private float getHeadAngle() {
      if (currentAnimPhase == Moci_EffectScript.State.CHARGE_UP) {
        return -currentAngle * 1.0f;
      } else if (currentAnimPhase == Moci_EffectScript.State.PUNCH) {
        return -currentAngle * 0.8f;
      } else if (currentAnimPhase == Moci_EffectScript.State.REBOUND) {
        return currentAngle * 0.5f;
      }
      return currentAngle;
    }
    
    /**
     * 根据当前动画阶段获取右侧部件角度
     */
    private float getRightPartsAngle() {
      if (currentAnimPhase == Moci_EffectScript.State.CHARGE_UP) {
        return currentAngle;
      } else if (currentAnimPhase == Moci_EffectScript.State.PUNCH) {
        return -currentAngle;
      } else if (currentAnimPhase == Moci_EffectScript.State.REBOUND) {
        return currentAngle;
      }
      return currentAngle;
    }
    
    /**
     * 根据当前动画阶段获取左侧部件角度
     */
    private float getLeftPartsAngle() {
      if (currentAnimPhase == Moci_EffectScript.State.CHARGE_UP) {
        return currentAngle;
      } else if (currentAnimPhase == Moci_EffectScript.State.PUNCH) {
        return -currentAngle;
      } else if (currentAnimPhase == Moci_EffectScript.State.REBOUND) {
        return 0;
      }
      return currentAngle;
    }
    
    /**
     * 处理一组部件的位置和旋转
     * @param parts 部件组
     * @param angleToUse 要应用的角度
     */
    private void processPartGroup(List<Object[]> parts, float angleToUse) {
      for (Object[] obj : parts) {
        WeaponAPI weapon = (WeaponAPI) obj[0];
        Vector2f offset = new Vector2f(weapon.getSlot().getLocation());
        Vector2f rotate = Vector2f.sub(offset, bodyCenter, null);
        
        // 应用旋转和位移
        VectorUtils.rotate(rotate, angleToUse);
        Vector2f.add(rotate, bodyCenter, rotate);
        Vector2f.sub(rotate, offset, rotate);
        float cx = (float) obj[1] + rotate.y;
        float cy = (float) obj[2] + rotate.x;
        weapon.getSprite().setCenterX(cx);
        weapon.getSprite().setCenterY(cy);
      }
    }
  }

    private static boolean finite(Vector2f point) {
        return point != null && Float.isFinite(point.x) && Float.isFinite(point.y);
    }

    private static boolean activeShip(CombatEngineAPI engine, ShipAPI ship) {
        return engine != null && ship != null && engine.isEntityInPlay(ship) && ship.isAlive() && !ship.isHulk()
                && !ship.isPhased() && ship.getCollisionClass() != CollisionClass.NONE
                && finite(ship.getLocation()) && finite(ship.getVelocity()) && Float.isFinite(ship.getFacing());
    }

    /** Only the sprite penetrates the hull. The pilot never inherits a position change. */
    private static final class EmbeddedPile extends BaseCombatLayeredRenderingPlugin {
        static final float IMPACT = .24f, RELEASE = .56f;
        private final ShipAPI pilot, victim;
        private final int pilotSide, targetSide;
        private final Vector2f local, point, lastPilot, offset;
        private final float relativeAngle;
        private final SpriteAPI sprite;
        private float heading, elapsed;
        private boolean ended;

        EmbeddedPile(ShipAPI pilot, ShipAPI victim, Vector2f hit, float angle) {
            super(CombatEngineLayers.BELOW_SHIPS_LAYER);
            this.pilot = pilot;
            this.victim = victim;
            pilotSide = pilot.getOwner();
            targetSide = victim.getOwner();
            point = new Vector2f(hit);
            lastPilot = new Vector2f(pilot.getLocation());
            offset = Vector2f.sub(hit, lastPilot, null);
            local = LocationToOffSet(victim, hit);
            heading = angle;
            relativeAngle = angle - victim.getFacing();
            sprite = Global.getSettings().getSprite("graphics/missiles/Moci_pile.png");
        }

        boolean valid(CombatEngineAPI engine) {
            return !ended && activeShip(engine, pilot) && activeShip(engine, victim)
                    && pilot.getOwner() == pilotSide && victim.getOwner() == targetSide && pilotSide != targetSide;
        }

        boolean update(CombatEngineAPI engine, float dt) {
            if (!valid(engine)) return false;
            Vector2f next = OffSetToLocation(victim, local);
            float step = Math.min(48f, 8f + 650f * dt);
            if (!finite(next) || MathUtils.getDistanceSquared(next, point) > step * step
                    || MathUtils.getDistanceSquared(pilot.getLocation(), lastPilot) > step * step) return false;
            float dx = next.x - pilot.getLocation().x - offset.x;
            float dy = next.y - pilot.getLocation().y - offset.y;
            if (dx*dx + dy*dy > 32f*32f) return false;
            lastPilot.set(pilot.getLocation());
            point.set(next);
            heading = victim.getFacing() + relativeAngle;
            elapsed += dt;
            return true;
        }

        void follow() {
            // Bound both the correction and inherited speed. A fast dash must not tow the pilot.
            float dx = point.x - pilot.getLocation().x - offset.x;
            float dy = point.y - pilot.getLocation().y - offset.y;
            float ease = Math.min(6f, 40f / Math.max(1f, (float)Math.hypot(dx, dy)));
            Vector2f velocity = victim.getVelocity();
            float vx = velocity.x + dx*ease, vy = velocity.y + dy*ease;
            float scale = 1f;
            if (vx*vx + vy*vy > 400f*400f) scale = 400f / (float)Math.hypot(vx, vy);
            pilot.getVelocity().set(vx*scale, vy*scale);
        }

        void recoil() {
            double radians = Math.toRadians(heading);
            pilot.getVelocity().translate(-90f * (float)Math.cos(radians), -90f * (float)Math.sin(radians));
        }

        @Override public boolean isExpired() { return !valid(Global.getCombatEngine()); }
        @Override public float getRenderRadius() { return 150f; }
        @Override public void advance(float amount) {
            if (!ended) entity.getLocation().set(point);
        }

        @Override public void render(CombatEngineLayers layer, ViewportAPI viewport) {
            if (layer != this.layer || isExpired() || pilot.isDoNotRender() || victim.isDoNotRender()
                    || !Global.getCombatEngine().isAwareOf(0, victim)) return;
            float depth = elapsed < IMPACT ? 9f * Math.min(1f, elapsed * 8.333333f)
                    : 19f - 35f * Math.min(1f, Math.max(0f, (elapsed - .34f) * 4.5454545f));
            float shift = depth - sprite.getHeight() * .5f;
            double angle = Math.toRadians(heading);
            sprite.setColor(Color.WHITE);
            sprite.setAlphaMult(Math.min(pilot.getCombinedAlphaMult(), victim.getCombinedAlphaMult()));
            sprite.setAngle(heading - 90f);
            sprite.renderAtCenter(point.x + shift*(float)Math.cos(angle), point.y + shift*(float)Math.sin(angle));
        }
    }

    // A committed hit keeps its own target-local anchor and damage after the arm withdraws.
    private static final class DelayedImpact extends BaseCombatLayeredRenderingPlugin {
        private final ShipAPI ship, source;
        private final int targetSide, sourceSide;
        private final Vector2f offset, location;
        private final float facing, damage;
        private int explosionCount;
        private float nextExplosionTime = EXPLODE_DELAY, lastBeepTime, timer;
        private static final float BEEP_INTERVAL = 1f;
        private final Color explosionColor1 = new Color(255, 79, 15, 255);
        private final Color explosionColor2 = new Color(255, 227, 185, 100);
        private final Vector2f zeroVector = new Vector2f();

        DelayedImpact(ShipAPI ship, Vector2f location, float facing, ShipAPI source, float damage) {
            this.ship = ship;
            this.source = source;
            this.damage = damage;
            targetSide = ship.getOwner();
            sourceSide = source.getOwner();
            this.offset = LocationToOffSet(ship, location);
            this.facing = normalizeAngle(facing - ship.getFacing());
            this.location = new Vector2f(location);
        }

        @Override public void advance(float amount) {
            CombatEngineAPI engine = Global.getCombatEngine();
            if (isExpired || engine.isPaused() || amount <= 0f || !Float.isFinite(amount)) return;
            if (!activeShip(engine, ship) || ship.getOwner() != targetSide || source.getOwner() != sourceSide
                    || ship.getOwner() == source.getOwner()) {
                isExpired = true;
                return;
            }
            location.set(OffSetToLocation(ship, offset));
            entity.getLocation().set(location);
            timer += amount;

            if (timer < EXPLODE_DELAY && timer - lastBeepTime >= BEEP_INTERVAL) {
                Global.getSoundPlayer().playSound("moci_wpn_beep", 1f, .7f, location, zeroVector);
                lastBeepTime = timer;
            }
            if (timer >= nextExplosionTime) {
                float f = normalizeAngle(facing + ship.getFacing());
                DamagingExplosionSpec spec = new DamagingExplosionSpec(
                        .25f, 75, 50, damage * .2f, damage * .1f,
                        CollisionClass.MISSILE_FF, CollisionClass.MISSILE_FF,
                        3, 5, 1f, 55, explosionColor1, explosionColor2);
                spec.setUseDetailedExplosion(false);
                engine.spawnDamagingExplosion(spec, source, location);
                forceRotate(1, f, 45f, null, location, ship, true, 10);
                explosionCount++;
                nextExplosionTime += .25f;
                if (explosionCount >= 6) isExpired = true;
            }
        }

        private boolean isExpired;
        @Override public boolean isExpired() { return isExpired; }
    }

  /**
   * 将相对偏移量转换为世界坐标
   * @param entity 参考实体
   * @param offset 相对偏移量
   * @return 世界坐标
   */
    public static Vector2f OffSetToLocation(CombatEntityAPI entity, Vector2f offset) {
    if (entity == null || offset == null) return new Vector2f(); // 添加空值检查
        Vector2f loc = new Vector2f(offset);
        VectorUtils.rotate(loc, entity.getFacing(), loc);
        Vector2f.add(loc, entity.getLocation(), loc);
        return loc;
    }

  /**
   * 将世界坐标转换为相对偏移量
   * @param entity 参考实体
   * @param loc 世界坐标
   * @return 相对偏移量
   */
    public static Vector2f LocationToOffSet(CombatEntityAPI entity, Vector2f loc) {
    if (entity == null || loc == null) return new Vector2f(); // 添加空值检查
        Vector2f offset = new Vector2f(loc);
        Vector2f.sub(offset, entity.getLocation(), offset);
        VectorUtils.rotate(offset, -entity.getFacing(), offset);
        return offset;
    }

  /**
   * 规范化角度到-180到180度范围
   * @param ang 输入角度
   * @return 规范化后的角度
   */
    public static float normalizeAngle(float ang) {
        while ((ang > 180f || ang < -180f)) {
            if (ang > 180f) {
                ang -= 360f;
            }
            if (ang < -180f) {
                ang += 360f;
            }
        }
        return ang;
    }

    /**
   * 对舰船施加旋转力
   * @param amount 时间增量
   * @param facing 力的方向
   * @param force 力的大小
   * @param Dirvel 方向速度向量，可为null
   * @param loc 力的作用点
   * @param targetShip 目标舰船
   * @param effectSpeed 是否影响线速度
   * @param rotateSpeed 旋转速度系数
   */
  public static void forceRotate(
      float amount,
      float facing,
      float force,
      Vector2f Dirvel,
      Vector2f loc,
      ShipAPI targetShip,
      boolean effectSpeed,
      float rotateSpeed) {
    if (targetShip == null || loc == null) return; // 添加空值检查
    
        ShipAPI ship_ = targetShip;
        float r = ship_.getCollisionRadius();
    // 如果是模块，考虑与母舰的距离
        if (targetShip.getParentStation() != null) {
            ship_ = targetShip.getParentStation();
            r += Misc.getDistance(targetShip.getLocation(), ship_.getLocation());
        }

    // 根据质量调整力的大小
        float mass = ship_.getMass();
        float massFactor = 1f;
        if (mass > 1000f) {
            massFactor = Math.max(0f, 1f - (mass - 1000f) / 3000f);
            force *= massFactor;
        }

    // 计算力的作用效果
        float f = VectorUtils.getAngle(ship_.getLocation(), loc);
        float d = Misc.getDistance(ship_.getLocation(), loc);
        if (d > r) {
            d = r;
        }
    float dr = d / r;
    float speed_ang = normalizeAngle(facing - f);
    float Rotate_percent = Math.abs(speed_ang / 90);
        if (Rotate_percent > 1) {
            Rotate_percent = 2 - Rotate_percent;
        }
    Rotate_percent *= dr;
        float forcePercent = 1 - Rotate_percent;
        if (speed_ang < 0) {
            Rotate_percent = -Rotate_percent;
        }
    
    // 应用旋转力
        Rotate_percent *= force / ship_.getMass();
        float rotate = Rotate_percent * rotateSpeed;
        if (Math.abs(ship_.getAngularVelocity()) < Math.abs(rotate)) {
            ship_.setAngularVelocity(rotate * amount + ship_.getAngularVelocity());
        }
    
    // 应用线性力
        if (effectSpeed) {
            if (Dirvel == null) {
                Dirvel = new Vector2f(1, 0);
                VectorUtils.rotate(Dirvel, facing);
            }
            Dirvel.scale(forcePercent * force / ship_.getMass());
            forceSpeed(Dirvel, ship_);
        }
    }

    /**
   * 对舰船施加线性力
   * @param vel 速度向量
   * @param launcher 目标舰船
     */
    public static void forceSpeed(Vector2f vel, ShipAPI launcher) {
    if (launcher == null || vel == null) return; // 添加空值检查
        Vector2f shipV = launcher.getVelocity();
        Vector2f.add(shipV, vel, shipV);
    }

  /**
   * 获取舰船上的EffectScript实例
   * @param ship 目标舰船
   * @return EffectScript实例，如果不存在则返回null
   */
    public static Moci_EffectScript getEffectScriptInstance(ShipAPI ship) {
        if (ship == null) return null;
        if (ship.hasListenerOfClass(Moci_EffectScript.class)) {
            return ship.getListeners(Moci_EffectScript.class).get(0);
        }
        return null;
    }
}
