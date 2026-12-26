package wolf;

import com.fs.starfarer.api.combat.ShipAPI;
import org.lwjgl.util.vector.Vector2f;

/** 航行时全身共同抵抗加速度，匀速滑行回到持剑待机。 */
final class WolfSwordTravel {
    private final Load forward = new Load(), lateral = new Load(), turn = new Load();
    private float lastX, lastY, lastTurnRate;
    private boolean ready;
    float chest, hips, brace;
    float leftShoulder, leftElbow, rightShoulder, rightElbow;

    void reset() {
        ready = false;
        forward.reset();
        lateral.reset();
        turn.reset();
        chest = hips = brace = 0f;
        leftShoulder = leftElbow = rightShoulder = rightElbow = 0f;
    }

    void advance(ShipAPI ship, float dt) {
        if (dt <= 0f) return;
        Vector2f v = ship.getVelocity();
        float rate = ship.getAngularVelocity();
        // 先在世界坐标系求速度差，原地转向不会把已有的滑行速度当成侧推。
        float dx = v.x - lastX, dy = v.y - lastY, spin = rate - lastTurnRate;
        lastX = v.x;
        lastY = v.y;
        lastTurnRate = rate;
        if (!ready) {
            ready = true;
            return;
        }

        double heading = Math.toRadians(ship.getFacing());
        float c = (float)Math.cos(heading), s = (float)Math.sin(heading);
        // 按整段速度增量限幅，强制动和斜向喷射仍保留实际受力方向。
        float scale = 1f / Math.max(dt * Math.max(1f, ship.getAcceleration()), (float)Math.hypot(dx, dy));
        float yaw = spin / (dt * Math.max(1f, ship.getTurnAcceleration()));
        float follow = (float)-Math.expm1(-dt * 14f);
        float thrust = forward.update((dx * c + dy * s) * scale, follow);
        float side = lateral.update((dy * c - dx * s) * scale, follow);
        float twist = turn.update(Math.max(-1f, Math.min(1f, yaw)), follow);

        float lean = 5f * side - 3f * twist;
        chest = lean - 5f * thrust;
        hips = .65f * chest;
        brace = thrust;
        leftShoulder = 9f * thrust - lean;
        leftElbow = thrust;
        rightShoulder = 4f * thrust + .6f * lean;
        rightElbow = -3f * thrust;
    }

    // 启停共用两级缓动，滤掉低推力抖动，卸力后精确归零。
    private static final class Load {
        private float filtered, value;

        void reset() {
            filtered = value = 0f;
        }

        float update(float target, float follow) {
            if (Math.abs(target) < .025f) target = 0f;
            filtered += (target - filtered) * follow;
            value += (filtered - value) * follow;
            if (target == 0f && Math.abs(filtered) < .005f && Math.abs(value) < .005f) reset();
            return value;
        }
    }
}
