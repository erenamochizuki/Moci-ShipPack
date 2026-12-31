package xi.arsenal;

import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.loading.WeaponSlotAPI;
import data.shipsystems.scripts.Moci_NZ666Psycommu;
import data.scripts.weapons.Moci_NZ666UpperArm;
import java.awt.Color;
import org.lwjgl.util.vector.Vector2f;

/** Arm and wing emitters use the same strike sampling, but only NZ-666 can intercept missiles. */
class KshatriyaSaberSweep extends SaberSweep<KshatriyaSaberCombo> {
    private static final Color FRINGE = new Color(105, 245, 206);
    private final WeaponSlotAPI joint;
    private final boolean left;

    KshatriyaSaberSweep(WeaponAPI blade, WeaponSlotAPI joint, boolean left) {
        super(blade, FRINGE, 0f, 0f);
        this.joint = joint;
        this.left = left;
    }

    record Pose(Vector2f root, float angle) implements Mount {
        Vector2f tip(float reach) {
            double a = Math.toRadians(angle);
            return new Vector2f(root.x + reach * (float) Math.cos(a), root.y + reach * (float) Math.sin(a));
        }
    }

    Pose pose(KshatriyaSaberCombo combo,float t,float x,float y,float facing) {
        float yaw = combo.armYaw(left,joint,t);
        float turn = Moci_NZ666UpperArm.wristTurn(left,combo.wristProgress(left,t));
        float limit = joint.getArc()*.5f + (left ? -1f : 1f)*joint.getAngle();
        Vector2f emitter = Moci_NZ666UpperArm.saberEmitter(left,yaw,turn,limit,combo.armStraight(left,t));
        Vector2f mount = joint.getLocation();
        double a = Math.toRadians(facing);
        float c = (float)Math.cos(a), s = (float)Math.sin(a);
        float forward = mount.x+emitter.y, lateral = mount.y-emitter.x;
        Vector2f root = new Vector2f(x+c*forward-s*lateral,y+s*forward+c*lateral);
        return new Pose(root,facing+yaw+turn+(left ? -53.5f : 53.5f));
    }

    @Override Pose sample(KshatriyaSaberCombo combo,float t,float fraction,float x,float y,float facing) {
        return pose(combo,t,x,y,facing);
    }

    float mountRadius() { return 100f; }

    @Override float extension(KshatriyaSaberCombo combo, float t) {
        return combo.spinning() ? KshatriyaSaberCombo.spinExtensionAt(t) : 1f;
    }

    @Override float strokeProgress(KshatriyaSaberCombo combo, float t) {
        return combo.strokeProgress(t);
    }

    void contact(KshatriyaSaberCombo combo, CombatEngineAPI engine, float first, float last,
                 float tickStart, float dt, Vector2f previous, float previousFacing) {
        if (joint == null || blade == null) return;
        sweep(combo, engine, first, last, tickStart, dt, previous, previousFacing,
                blade.getSpec().getMaxRange(), mountRadius(), Moci_NZ666Psycommu.level(blade.getShip()) > 0f);
    }
}
