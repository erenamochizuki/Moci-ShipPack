package wolf;

import org.lwjgl.util.vector.Vector2f;

/**
 * 背包单个喷口的位姿：船体局部坐标 + 角度（每台狼王各一份，随背包动画改写）。
 * 两个算法与原版 EngineSlot 的 computePosition / computeMidArcAngle 逐行一致，
 * 但不依赖游戏内部类，游戏升级不会失效。
 */
final class WolfNozzle {
    /** 船体局部坐标（+X 船头，+Y 左舷）；WolfBackpack.pose 直接改写它。 */
    final Vector2f local;
    private float angle;

    WolfNozzle(Vector2f local, float angle) {
        this.local = local;
        this.angle = angle;
    }

    void setAngle(float angle) {
        this.angle = angle;
    }

    float getAngle() {
        return angle;
    }

    /** 世界坐标：entityLocation + 按 entityFacing 旋转后的局部坐标。 */
    Vector2f computePosition(Vector2f entityLocation, float entityFacing) {
        float c = (float) Math.cos(Math.toRadians(entityFacing));
        float s = (float) Math.sin(Math.toRadians(entityFacing));
        Vector2f out = new Vector2f(entityLocation);
        out.x += local.x * c - local.y * s;
        out.y += local.x * s + local.y * c;
        return out;
    }

    /** 喷口朝向：舰船朝向 + 槽位角度。 */
    float computeMidArcAngle(float entityFacing) {
        return entityFacing + angle;
    }
}
