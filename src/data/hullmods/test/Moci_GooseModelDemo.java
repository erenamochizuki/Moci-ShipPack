package data.hullmods.test;

import org.apache.log4j.Logger;
import org.boxutil.base.BaseControlData;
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
import data.shipsystems.scripts.Moci_RX104FFFlightArmorStats;

/**
 * 三维模型演示：隐藏舰船原有的贴图，用 BoxUtil 的三维实体画“大白鹅”模型。
 * 模型由 tools/build_goose_model.py 生成，注册表是 data/config/Moci_BoxUtil/Moci_obj_data.csv。
 * 只用来在游戏里看三维模型的表现，不参与任何判定，舰船的碰撞和武器还是原来的。
 *
 * 线程：BoxUtil 在它自己的后台线程里调用 controlAdvance，那里不碰战斗引擎，
 * 只读主线程每帧写好的姿态。舰船还在不在场上，按主线程多久没有报到来判断。
 */
public class Moci_GooseModelDemo extends BaseHullMod {
    private static final Logger LOG = Global.getLogger(Moci_GooseModelDemo.class);
    private static final String TEXT_ID = "Moci_GooseModelDemo";
    private static final String KEY = "moci.goose3d";
    private static final String[] MODEL_IDS = {"Moci_goose_0", "Moci_goose_1", "Moci_goose_2"};
    /** BoxUtil 自带的方块模型，按 B 显示在机体右侧，用来对照“模型有问题”还是“BoxUtil 没有画”。 */
    private static final String BOX_ID = "BUtil_box";

    /** 模型单位到像素的倍数。模型机头方向的半轴是 0.8374（生成脚本的输出），佩涅罗佩贴图里机体长约 410 像素。 */
    private static final float MODEL_SIZE = 205f / 0.8374f;
    /** 模型中心相对舰船中心沿机头方向的偏移。贴图里机体中心在舰船中心后方约 77 像素。 */
    private static final float FORWARD_OFFSET = -77f;
    // 按键调整的速度：角度每秒多少度，缩放每秒变化的比例，自动旋转每秒多少度。
    private static final float TURN_RATE = 60f, SCALE_RATE = 0.6f, SPIN_RATE = 45f;
    // 转向时的自动侧倾：每 1 度每秒的转速对应多少度侧倾，最大侧倾角，跟随快慢（每秒）。
    private static final float BANK_PER_TURN_RATE = 0.45f, MAX_BANK = 35f, BANK_RESPONSE = 4f;
    // 参考方块：边长（像素），在舰船中心右侧多远，每秒转多少度。
    private static final float BOX_SIZE = 120f, BOX_RIGHT = 260f, BOX_SPIN = 50f;
    // 实体的淡入、持续、淡出时间（秒）。持续时间到了会被续上，只要舰船还在。
    private static final float FADE_IN = 0.3f, LIFETIME = 8192f, FADE_OUT = 0.3f;
    /** 主线程这么久（非暂停时间，秒）没有报到，就当舰船已经不在场上，模型淡出。 */
    private static final float GONE_AFTER = 0.5f;
    /** 每个子模型每帧各累加一次，合起来正好是一帧的时间。 */
    private static final float MODEL_SHARE = 1f / MODEL_IDS.length;
    /** 模型建好后第几秒各写一行状态日志。 */
    private static final float[] REPORT_AT = {1f, 5f};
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
            // 飞行装甲漂移不再画它的二维翻滚帧，侧滚由三维模型自己转。
            ship.setCustomData(Moci_RX104FFFlightArmorStats.EXTERNAL_BODY_KEY, true);
        }
        pose.advance(engine, amount);
    }

    /** 各个子模型共用一份姿态。BoxUtil 每帧对每个实体调用一次 controlAdvance。 */
    private static final class Pose extends BaseControlData {
        final ShipAPI ship;
        // 以下几项由主线程每帧写，BoxUtil 的线程读。读到的几项最多相差一帧，不加锁。
        volatile float x, y, heading, rollNow, pitchNow, sizeNow, boxX, boxY, boxTurn;
        /** 主线程上次报到之后经过的非暂停时间，由 BoxUtil 的线程累加，主线程清零。 */
        volatile float silent;
        volatile CommonEntity box;
        // 以下只在主线程用。
        CommonEntity[] models;
        float pitch, roll, yaw, bank, spin, scale = 1f, age;
        boolean spinning, spinKeyDown, boxKeyDown;
        int reports;

        Pose(ShipAPI ship) {
            this.ship = ship;
        }

        void advance(CombatEngineAPI engine, float dt) {
            if (!ship.isAlive()) return;
            silent = 0f;
            if (dt > 0f) {
                float wanted = Math.max(-MAX_BANK, Math.min(MAX_BANK, -ship.getAngularVelocity() * BANK_PER_TURN_RATE));
                bank += (wanted - bank) * Math.min(1f, dt * BANK_RESPONSE);
                if (spinning) spin = (spin + SPIN_RATE * dt) % 360f;
                boxTurn = (boxTurn + BOX_SPIN * dt) % 360f;
                // 开场卡顿的那一帧时间步长很大，限制一下，状态日志才会真的在第 1、5 秒写。
                age += Math.min(dt, 0.1f);
                if (ship == engine.getPlayerShip() && !engine.isUIShowingDialog()) readKeys(engine, dt);
            }

            // 模型空间：+X 机头，+Y 机体左侧，+Z 朝向镜头。
            double facing = Math.toRadians(ship.getFacing());
            float cos = (float) Math.cos(facing), sin = (float) Math.sin(facing);
            Vector2f at = ship.getLocation();
            Object drift = ship.getCustomData().get(Moci_RX104FFFlightArmorStats.ROLL_DEGREES_KEY);
            x = at.x + cos * FORWARD_OFFSET;
            y = at.y + sin * FORWARD_OFFSET;
            heading = ship.getFacing() + yaw;
            rollNow = roll + bank + spin + (drift instanceof Float degrees ? degrees : 0f);
            pitchNow = pitch;
            sizeNow = MODEL_SIZE * scale;
            boxX = at.x + sin * BOX_RIGHT;
            boxY = at.y - cos * BOX_RIGHT;

            String lost = lost();
            if (lost != null) build(lost);
            report();
        }

        private void readKeys(CombatEngineAPI engine, float dt) {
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
            boolean boxKey = Keyboard.isKeyDown(Keyboard.KEY_B);
            if (boxKey && !boxKeyDown) toggleBox();
            boxKeyDown = boxKey;
            if (Keyboard.isKeyDown(Keyboard.KEY_HOME)) {
                pitch = roll = yaw = spin = 0f;
                scale = 1f;
                spinning = false;
            }
            engine.maintainStatusForPlayerShip(KEY, null, Moci_TextLoader.getText(TEXT_ID, "status.title"),
                    String.format("P %.0f  R %.0f  Y %.0f  x%.2f", pitch, roll, yaw, scale), false);
        }

        /** 模型还没建、或者已经被 BoxUtil 移除时返回原因，否则返回 null。 */
        private String lost() {
            if (models == null) return "first build";
            for (CommonEntity model : models) {
                if (model.hasDelete()) return "an entity was deleted";
                if (model.isGlobalTimerOver()) return "an entity's timer ran out";
            }
            return null;
        }

        private void build(String why) {
            if (models != null) {
                for (CommonEntity old : models) if (!old.hasDelete()) old.delete();
            }
            models = new CommonEntity[MODEL_IDS.length];
            StringBuilder results = new StringBuilder();
            for (int i = 0; i < models.length; i++) {
                models[i] = create(MODEL_IDS[i]);
                place(models[i]);
                results.append(CombatRenderingManager.addEntity(models[i])).append(' ');
            }
            age = 0f;
            reports = 0;
            LOG.info(String.format("[Moci_Goose3D] models built (%s) for %s at (%.0f, %.0f), size %.0f, addEntity results %s",
                    why, ship.getHullSpec().getHullId(), x, y, sizeNow, results.toString().trim()));
        }

        private CommonEntity create(String id) {
            if (ModelManager.getModelData(id) == null)
                throw new IllegalStateException("BoxUtil model is not registered: " + id);
            CommonEntity entity = new CommonEntity(id, true);
            entity.setLayer(CombatEngineLayers.ABOVE_SHIPS_LAYER);
            entity.setGlobalTimer(FADE_IN, LIFETIME, FADE_OUT);
            entity.setControlData(this);
            return entity;
        }

        private void toggleBox() {
            CommonEntity shown = box;
            if (shown != null && !shown.hasDelete()) {
                box = null;
                shown.delete();
                LOG.info("[Moci_Goose3D] reference box removed");
                return;
            }
            CommonEntity created = create(BOX_ID);
            box = created;
            place(created);
            LOG.info("[Moci_Goose3D] reference box added, addEntity result " + CombatRenderingManager.addEntity(created));
        }

        private void report() {
            if (reports >= REPORT_AT.length || age < REPORT_AT[reports]) return;
            CommonEntity model = models[0];
            Matrix4f matrix = model.getModelMatrix();
            LOG.info(String.format("[Moci_Goose3D] %.0f s after build: ship at (%.0f, %.0f), model matrix at (%.0f, %.0f), size %.0f, "
                            + "timer state %d, alpha %.2f, deleted %b, held by BoxUtil %b",
                    REPORT_AT[reports], ship.getLocation().x, ship.getLocation().y, matrix.m30, matrix.m31,
                    model.getBaseSizeX(), model.getGlobalTimerState(), model.getGlobalTimerAlpha(), model.hasDelete(),
                    CombatRenderingManager.containsEntity(CombatEngineLayers.ABOVE_SHIPS_LAYER, model)));
            reports++;
        }

        @Override
        public void controlAdvance(RenderDataAPI entity, float amount) {
            if (!(entity instanceof CommonEntity model)) return;
            if (model != box) silent += amount * MODEL_SHARE;
            float[] timer = model.getGlobalTimer();
            if (!ship.isAlive() || silent > GONE_AFTER) {
                // 舰船不在了：转入淡出，淡完由 BoxUtil 移除。
                if (timer[0] > 1f) timer[0] = 1f;
                return;
            }
            // 持续时间用完或者淡出误开始时续回去。
            if (timer[0] <= 1f && timer[0] > 0f) timer[0] = 2f;
            place(model);
        }

        /** 变换从右往左作用到顶点上：先俯仰、再侧滚、再转到机头朝向、最后平移。 */
        private void place(CommonEntity model) {
            Matrix4f matrix = model.getModelMatrix();
            matrix.setIdentity();
            if (model == box) {
                matrix.m30 = boxX;
                matrix.m31 = boxY;
                float turn = (float) Math.toRadians(boxTurn);
                matrix.rotate(turn, AXIS_Z);
                matrix.rotate(turn * 0.7f, AXIS_X);
                model.setBaseSize3D(BOX_SIZE, BOX_SIZE, BOX_SIZE);
                return;
            }
            matrix.m30 = x;
            matrix.m31 = y;
            matrix.rotate((float) Math.toRadians(heading), AXIS_Z);
            matrix.rotate((float) Math.toRadians(rollNow), AXIS_X);
            matrix.rotate((float) Math.toRadians(pitchNow), AXIS_Y);
            float size = sizeNow;
            model.setBaseSize3D(size, size, size);
        }
    }
}
