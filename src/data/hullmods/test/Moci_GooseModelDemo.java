package data.hullmods.test;

import org.boxutil.base.BaseControlData;
import org.boxutil.base.BaseRenderData;
import org.boxutil.base.api.RenderDataAPI;
import org.boxutil.manager.CombatRenderingManager;
import org.boxutil.manager.ModelManager;
import org.boxutil.units.standard.entity.CommonEntity;
import org.lwjgl.input.Keyboard;
import org.lwjgl.util.vector.Matrix4f;
import org.lwjgl.util.vector.Vector2f;
import org.lwjgl.util.vector.Vector3f;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BaseHullMod;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatEngineLayers;
import com.fs.starfarer.api.combat.ShipAPI;

import data.scripts.util.Moci_TextLoader;

/**
 * 三维模型演示：隐藏舰船原有的贴图，用 BoxUtil 的三维实体画“大白鹅”模型。
 * 模型由 tools/build_goose_model.py 生成，注册表是 data/config/Moci_BoxUtil/Moci_obj_data.csv。
 * 只用来在游戏里看三维模型的表现，不参与任何判定，舰船的碰撞和武器还是原来的。
 */
public class Moci_GooseModelDemo extends BaseHullMod {
    private static final String TEXT_ID = "Moci_GooseModelDemo";
    private static final String KEY = "moci.goose3d";
    private static final String[] MODEL_IDS = {"Moci_goose_0", "Moci_goose_1", "Moci_goose_2"};

    /** 模型最长半轴（机头方向）对应的像素数。佩涅罗佩贴图里机体长约 410 像素。 */
    private static final float HALF_SIZE = 205f;
    /** 模型中心相对舰船中心沿机头方向的偏移。贴图里机体中心在舰船中心后方约 77 像素。 */
    private static final float FORWARD_OFFSET = -77f;
    // 按键调整的速度：角度每秒多少度，缩放每秒变化的比例，自动旋转每秒多少度。
    private static final float TURN_RATE = 60f, SCALE_RATE = 0.6f, SPIN_RATE = 45f;
    // 转向时的自动侧倾：每 1 度每秒的转速对应多少度侧倾，最大侧倾角，跟随快慢（每秒）。
    private static final float BANK_PER_TURN_RATE = 0.45f, MAX_BANK = 35f, BANK_RESPONSE = 4f;
    private static final Vector3f AXIS_X = new Vector3f(1f, 0f, 0f);
    private static final Vector3f AXIS_Y = new Vector3f(0f, 1f, 0f);
    private static final Vector3f AXIS_Z = new Vector3f(0f, 0f, 1f);

    @Override
    public void advanceInCombat(ShipAPI ship, float amount) {
        CombatEngineAPI engine = Global.getCombatEngine();
        if (engine == null) return;
        // 原有的二维画面整个隐藏，包括机体部件和引擎。
        ship.setExtraAlphaMult(0f);
        ship.setApplyExtraAlphaToEngines(true);
        Pose pose = (Pose) ship.getCustomData().get(KEY);
        if (pose == null) {
            if (!ship.isAlive()) return;
            pose = new Pose(ship);
            ship.setCustomData(KEY, pose);
            for (String id : MODEL_IDS) {
                if (ModelManager.getModelData(id) == null)
                    throw new IllegalStateException("BoxUtil model is not registered: " + id);
                CommonEntity entity = new CommonEntity(id, true);
                entity.setBaseSize3D(HALF_SIZE, HALF_SIZE, HALF_SIZE);
                entity.setLayer(CombatEngineLayers.ABOVE_SHIPS_LAYER);
                entity.setGlobalTimer(0.3f, 86400f, 0.3f);
                entity.setControlData(pose);
                CombatRenderingManager.addEntity(entity);
            }
        }
        pose.advance(engine, amount);
    }

    /** 三个子模型共用一份姿态。BoxUtil 每帧对每个实体调用一次 controlAdvance。 */
    private static final class Pose extends BaseControlData {
        final ShipAPI ship;
        final Vector3f translation = new Vector3f();
        float pitch, roll, yaw, bank, spin, scale = 1f;
        boolean spinning, spinKeyDown;

        Pose(ShipAPI ship) {
            this.ship = ship;
        }

        void advance(CombatEngineAPI engine, float dt) {
            if (dt <= 0f) return;
            float wanted = Math.max(-MAX_BANK, Math.min(MAX_BANK, -ship.getAngularVelocity() * BANK_PER_TURN_RATE));
            bank += (wanted - bank) * Math.min(1f, dt * BANK_RESPONSE);
            if (spinning) spin = (spin + SPIN_RATE * dt) % 360f;
            if (ship != engine.getPlayerShip() || engine.isUIShowingDialog()) return;

            float step = TURN_RATE * dt;
            if (Keyboard.isKeyDown(Keyboard.KEY_I)) pitch += step;
            if (Keyboard.isKeyDown(Keyboard.KEY_K)) pitch -= step;
            if (Keyboard.isKeyDown(Keyboard.KEY_J)) roll += step;
            if (Keyboard.isKeyDown(Keyboard.KEY_L)) roll -= step;
            if (Keyboard.isKeyDown(Keyboard.KEY_N)) yaw += step;
            if (Keyboard.isKeyDown(Keyboard.KEY_M)) yaw -= step;
            if (Keyboard.isKeyDown(Keyboard.KEY_RBRACKET)) scale *= 1f + SCALE_RATE * dt;
            if (Keyboard.isKeyDown(Keyboard.KEY_LBRACKET)) scale *= 1f - SCALE_RATE * dt;
            scale = Math.max(0.1f, Math.min(5f, scale));
            boolean spinKey = Keyboard.isKeyDown(Keyboard.KEY_P);
            if (spinKey && !spinKeyDown) spinning = !spinning;
            spinKeyDown = spinKey;
            if (Keyboard.isKeyDown(Keyboard.KEY_HOME)) {
                pitch = roll = yaw = spin = 0f;
                scale = 1f;
                spinning = false;
            }
            engine.maintainStatusForPlayerShip(KEY, null, Moci_TextLoader.getText(TEXT_ID, "status.title"),
                    String.format("P %.0f  R %.0f  Y %.0f  x%.2f", pitch, roll, yaw, scale), false);
        }

        @Override
        public void controlAdvance(RenderDataAPI entity, float amount) {
            CombatEngineAPI engine = Global.getCombatEngine();
            if (engine == null || !ship.isAlive() || !engine.isEntityInPlay(ship)) {
                // 舰船没了就让模型淡出。
                float[] timer = entity.getGlobalTimer();
                if (timer[0] > 1f) timer[0] = 1f;
                return;
            }
            if (!(entity instanceof BaseRenderData data)) return;
            // 模型空间：+X 机头，+Y 机体左侧，+Z 朝向镜头。变换从右往左作用到顶点上。
            double facing = Math.toRadians(ship.getFacing());
            float cos = (float) Math.cos(facing), sin = (float) Math.sin(facing);
            Vector2f at = ship.getLocation();
            Matrix4f matrix = data.getModelMatrix();
            matrix.setIdentity();
            translation.set(at.x + cos * FORWARD_OFFSET, at.y + sin * FORWARD_OFFSET, 0f);
            matrix.translate(translation);
            matrix.rotate((float) Math.toRadians(ship.getFacing() + yaw), AXIS_Z);
            matrix.rotate((float) Math.toRadians(roll + bank + spin), AXIS_X);
            matrix.rotate((float) Math.toRadians(pitch), AXIS_Y);
            if (data instanceof CommonEntity model) {
                float size = HALF_SIZE * scale;
                model.setBaseSize3D(size, size, size);
            }
        }
    }
}
