package xi.arsenal;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import data.scripts.weapons.units.Moci_NZ666FunnelBay;
import org.lwjgl.util.vector.Vector2f;

/** Pixel centers and outward tangents on the nine left cover poses; the right bank is mirrored. */
final class KshatriyaWingSaber extends KshatriyaSaberSweep {
    private static final float[][] FRONT = {
        {55.8f,32.5f,23}, {48.7f,38.3f,28}, {48.8f,44.8f,31}, {41.3f,52.3f,37},
        {30.6f,65,46}, {21.3f,78.2f,60}, {13,96.5f,79}, {8.1f,114.1f,88}, {1,136.7f,104}
    };
    private static final float[][] REAR = {
        {1.9f,108.3f,77}, {10,131.5f,91}, {15,149.5f,102}, {23.3f,167.8f,120},
        {30.6f,182.6f,134}, {43.3f,193.7f,143}, {50.8f,201.2f,149}, {50.7f,207.7f,152}, {56.3f,213.5f,156}
    };
    final WeaponAPI cover;
    final boolean left;
    private final float[][] poses;
    private final SpriteAPI[] caps = new SpriteAPI[3];
    private int previousFrame = -1, frame = -1;
    private float tick;

    KshatriyaWingSaber(WeaponAPI saber, WeaponAPI cover, boolean left, boolean front) {
        super(saber, cover.getSlot(), left);
        this.cover = cover;
        this.left = left;
        poses = front ? FRONT : REAR;
        // In the supplied sheets "back" traces the noseward cover, "front" the aft cover.
        String cap = "moci_nz666_cap_" + (left ? "left_" : "right_") + (front ? "back_" : "front_");
        for (int i = 0; i < caps.length; i++) caps[i] = Global.getSettings().getSprite("fx", cap + i);
    }

    int visibleFrame() { return cover.getAnimation().getFrame(); }
    boolean powered() { return visibleFrame() < poses.length && Moci_NZ666FunnelBay.powered(cover); }
    void track(float dt) {
        int next = visibleFrame();
        previousFrame = frame < 0 || frame >= poses.length ? next : frame;
        frame = next;
        tick = dt;
    }

    private Pose at(int index, float x, float y, float facing) {
        float[] row = poses[index];
        ShipAPI ship = cover.getShip();
        float relative = cover.getCurrAngle() - ship.getFacing();
        SpriteAPI sprite = cover.getSprite();
        float across = (left ? row[0] : 210f-row[0]) * sprite.getWidth()/210f - sprite.getCenterX();
        float forward = (252f-row[1])*sprite.getHeight()/252f - sprite.getCenterY();
        double a = Math.toRadians(relative);
        Vector2f mount = cover.getSlot().getLocation();
        float fx = mount.x + (float)(forward*Math.cos(a)+across*Math.sin(a));
        float fy = mount.y + (float)(forward*Math.sin(a)-across*Math.cos(a));
        a = Math.toRadians(facing);
        return new Pose(new Vector2f(x+(float)(fx*Math.cos(a)-fy*Math.sin(a)),
                                   y+(float)(fx*Math.sin(a)+fy*Math.cos(a))),
                        facing+relative+(left ? row[2] : -row[2]));
    }

    Pose visiblePose() {
        ShipAPI ship = cover.getShip();
        return at(visibleFrame(), ship.getLocation().x, ship.getLocation().y, ship.getFacing());
    }
    @Override float mountRadius() { return 185f; }
    @Override Pose sample(KshatriyaSaberCombo combo,float t,float fraction,float x,float y,float facing) {
        int current = visibleFrame();
        Pose end = at(current,x,y,facing);
        if (previousFrame < 0 || previousFrame >= poses.length || previousFrame == current) return end;
        Pose start = at(previousFrame,x,y,facing);
        return new Pose(new Vector2f(start.root().x+(end.root().x-start.root().x)*fraction,
                start.root().y+(end.root().y-start.root().y)*fraction), start.angle()+(end.angle()-start.angle())*fraction);
    }
    Pose exposure(float age) {
        ShipAPI ship = cover.getShip();
        Vector2f pos = ship.getLocation(), vel = ship.getVelocity();
        return sample(null,0,Math.max(0f,1f-age/Math.max(.001f,tick)),pos.x-vel.x*age,
                      pos.y-vel.y*age,ship.getFacing()-ship.getAngularVelocity()*age);
    }
    void drawCap(Pose root, float alpha) {
        int current = visibleFrame(), key = (current+2)/4;
        SpriteAPI cap = caps[key];
        float delta = poses[current][2]-poses[key*4][2];
        cap.setAngle(cover.getCurrAngle()-90f+(left ? delta : -delta));
        cap.setAlphaMult(alpha);
        cap.renderAtCenter(root.root().x,root.root().y);
    }
}
