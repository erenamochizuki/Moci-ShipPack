package xi.arsenal;

import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.WeaponAPI;
import java.awt.Color;
import org.lwjgl.util.vector.Vector2f;

/** One grip trajectory drives both emitters. The short return blade does not get a second hit. */
final class XiSaberSweep extends SaberSweep<XiSaberSweep.Trajectory> {
    static final float HALF_GRIP = 10f, FRONT = 170f, REAR = 70f;
    private static final float MOUNT_RADIUS = 136f;
    private static final Color FRINGE = new Color(97, 255, 187);
    private final Trajectory trajectory;
    private float start, inverseDuration;

    record Pose(Vector2f grip, float angle) implements Mount {
        @Override public Vector2f root() { return grip; }
    }

    @FunctionalInterface
    interface Trajectory {
        Pose sample(float t, float x, float y, float facing);
        default float projection(float t) { return 1f; }
    }

    XiSaberSweep(WeaponAPI saber, Trajectory trajectory) {
        super(saber, FRINGE, HALF_GRIP, REAR);
        this.trajectory = trajectory;
    }

    void reset(float start, float end) {
        reset();
        this.start = start;
        inverseDuration = 1f / Math.max(.001f, end - start);
    }

    @Override Pose sample(Trajectory trajectory, float t, float fraction, float x, float y, float facing) {
        return trajectory.sample(t, x, y, facing);
    }

    @Override float extension(Trajectory trajectory, float t) { return trajectory.projection(t); }

    @Override float strokeProgress(Trajectory trajectory, float t) {
        return Math.max(0f, Math.min(1f, (t - start) * inverseDuration));
    }

    void prepareDisplay(CombatEngineAPI engine) {
        prepareDisplay(engine, MOUNT_RADIUS + HALF_GRIP + FRONT);
    }

    void contact(CombatEngineAPI engine, float first, float last,
                 float tickStart, float dt, Vector2f previous, float previousFacing) {
        sweep(trajectory, engine, first, last, tickStart, dt, previous, previousFacing,
                FRONT, MOUNT_RADIUS, false);
    }
}
