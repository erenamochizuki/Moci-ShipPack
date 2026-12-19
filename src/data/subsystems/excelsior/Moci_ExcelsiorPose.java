package data.subsystems.excelsior;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BoundsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import org.dark.shaders.util.ShaderLib;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.lwjgl.util.vector.Vector2f;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Baked orthographic projections. Ship-local coordinates are (forward, port) in world units. */
final class Moci_ExcelsiorPose {
    enum Clip {
        ROLL("roll", 48), COBRA("cobra", 60);

        final String name;
        final Frame[] frames;
        Clip(String name, int count) {
            this.name = name;
            frames = new Frame[count];
        }

        Frame at(float progress) {
            return frames[Math.min(frames.length - 1, Math.max(0, (int) (progress * frames.length)))];
        }
    }

    private static final String DIR = "graphics/ships/excelsior/";
    private static final String HULL = "Moci_excelsior";

    static void load() throws IOException, JSONException {
        JSONObject file = Global.getSettings().loadJSON("data/config/Moci_Excelsior.json");
        for (Clip clip : Clip.values()) {
            Global.getSettings().loadTexture(DIR + clip.name + ".png");
            Global.getSettings().loadTexture(DIR + clip.name + "_glow.png");
            JSONArray rows = file.getJSONArray(clip.name);
            if (rows.length() != clip.frames.length) throw new JSONException("Excelsior clip " + clip.name);
            for (int i = 0; i < rows.length(); i++) {
                clip.frames[i] = new Frame(clip, i, rows.getJSONObject(i));
            }
        }
        Global.getSettings().loadTexture(DIR + "exhaust.png");
        Global.getSettings().loadTexture(DIR + "shunt_reticle.png");
    }

    static final class Frame {
        final int index;
        final Clip clip;
        final String normal;
        final float[] ports, jets, bounds;
        final float cosPitch, cosRoll;

        Frame(Clip clip, int index, JSONObject row) throws JSONException {
            this.index = index;
            this.clip = clip;
            normal = index == 0 ? HULL : HULL + "_" + clip.name + index;
            ports = read(row, "ports", 8);
            jets = read(row, "jets", 6);
            bounds = clip == Clip.COBRA || index == 0 ? read(row, "bounds", 0) : null;
            cosPitch = (float) row.getDouble("cosPitch");
            cosRoll = (float) row.getDouble("cosRoll");
        }

        private static float[] read(JSONObject row, String key, int size) throws JSONException {
            JSONArray a = row.getJSONArray(key);
            if (a.length() < 6 || a.length() % 2 != 0 || (size > 0 && size != a.length())) {
                throw new JSONException("Excelsior " + key);
            }
            float[] values = new float[a.length()];
            for (int i = 0; i < values.length; i++) values[i] = (float) a.getDouble(i);
            return values;
        }

        // 112px tile in a 128px cell with an 8px guard on a 1024px texture, row 0 at GL bottom.
        void select(SpriteAPI s) {
            s.setSize(112f, 112f);
            s.setCenter(56f, 56f);
            s.setTexWidth(112f / 1024f);
            s.setTexHeight(112f / 1024f);
            s.setTexX((index & 7) * .125f + 8f / 1024f);
            s.setTexY((index >> 3) * .125f + 8f / 1024f);
        }
    }

    private final ShipAPI ship;
    private final SpriteAPI[] hulls = new SpriteAPI[2], lights = new SpriteAPI[2];
    private final List<Mount> mounts = new ArrayList<>(4);
    private SpriteAPI idle;
    private float[] restShape;
    private Frame current;

    Moci_ExcelsiorPose(ShipAPI ship) {
        this.ship = ship;
        current = Clip.ROLL.frames[0];
    }

    Frame frame() { return current; }

    SpriteAPI glow() {
        int slot = current.clip.ordinal();
        if (lights[slot] == null) {
            lights[slot] = Global.getSettings().getSprite(DIR + current.clip.name + "_glow.png");
            lights[slot].setAdditiveBlend();
        }
        current.select(lights[slot]);
        return lights[slot];
    }

    private void bindMounts() {
        if (!mounts.isEmpty()) return;
        for (WeaponAPI weapon : ship.getAllWeapons()) {
            if (weapon.getSlot() == null || weapon.isDecorative()) continue;
            int p = port(weapon.getSlot().getId());
            if (p >= 0) mounts.add(new Mount(weapon, p));
        }
    }

    void alignGuns() {
        bindMounts();
        for (Mount mount : mounts) {
            if (mount.port < 4) mount.project(current, ship.getFacing());
        }
    }

    void begin(Clip clip) {
        bindMounts();
        idle = ship.getSpriteAPI();
        if (clip == Clip.COBRA && ship.getExactBounds() != null) {
            List<BoundsAPI.SegmentAPI> edges = ship.getExactBounds().getOrigSegments();
            restShape = new float[edges.size() * 2];
            for (int i = 0; i < edges.size(); i++) {
                Vector2f point = edges.get(i).getP1();
                restShape[2 * i] = point.x;
                restShape[2 * i + 1] = point.y;
            }
        }
        if (hulls[clip.ordinal()] == null) {
            hulls[clip.ordinal()] = Global.getSettings().getSprite(DIR + clip.name + ".png");
        }
        current = null;
        apply(clip.frames[0]);
    }

    void apply(Frame next) {
        if (next != current) {
            SpriteAPI hull = hulls[next.clip.ordinal()];
            next.select(hull);
            ship.setSprite(hull);
            ShaderLib.overrideShipTexture(ship, next.normal);
            if (restShape != null && restShape.length >= 6) setShape(next.bounds);
            current = next;
        }
        for (Mount mount : mounts) mount.project(next, ship.getFacing());
    }

    void restore() {
        for (Mount mount : mounts) mount.restore();
        if (idle != null) ship.setSprite(idle);
        idle = null;
        ShaderLib.overrideShipTexture(ship, null);
        if (restShape != null && restShape.length >= 6 && !ship.isPiece()) setShape(restShape);
        restShape = null;
        current = Clip.ROLL.frames[0];
        if (ship.isAlive()) alignGuns();
    }

    private void setShape(float[] points) {
        BoundsAPI shape = ship.getExactBounds();
        if (shape == null) return;
        shape.clear();
        for (int i = 0; i < points.length; i += 2) {
            int j = i + 2 < points.length ? i + 2 : 0;
            shape.addSegment(points[i], points[i + 1], points[j], points[j + 1]);
        }
        shape.update(ship.getLocation(), ship.getFacing());
    }

    static int port(String id) {
        return switch (id) {
            case "WS0001" -> 0; // left rail
            case "WS0002" -> 2; // right rotary
            case "WS0006" -> 4; // left missile rack
            case "WS0005" -> 6;
            default -> -1;
        };
    }

    /** Each instance keeps all barrel offsets, including multi-tube weapons installed in refit. */
    private static final class Mount {
        private final WeaponAPI weapon;
        private final int port;
        private final List<Barrel> barrels = new ArrayList<>();

        Mount(WeaponAPI weapon, int port) {
            this.weapon = weapon;
            this.port = port;
            weapon.ensureClonedSpec();
            var spec = weapon.getSpec();
            bind(spec.getHardpointFireOffsets());
            bind(spec.getTurretFireOffsets());
            bind(spec.getHiddenFireOffsets());
        }

        private void bind(List<Vector2f> offsets) {
            if (offsets == null) return;
            for (int i = 0; i < offsets.size(); i++) {
                Vector2f original = offsets.get(i);
                Vector2f local = new Vector2f(original);
                offsets.set(i, local); // cloned lists can still contain vectors shared with the weapon prototype
                barrels.add(new Barrel(local, original.x, original.y));
            }
        }

        void project(Frame frame, float facing) {
            float rad = (float) Math.toRadians(facing - weapon.getCurrAngle());
            float c = (float) Math.cos(rad), s = (float) Math.sin(rad);
            Vector2f slot = weapon.getSlot().getLocation();
            float fore = frame.ports[port] - slot.x;
            float portSide = frame.ports[port + 1] - slot.y;
            for (Barrel b : barrels) {
                // Built-ins have a fixed modelled mouth. Racks retain their own longitudinal launch distance.
                float left = portSide + (port < 4 ? 0f : b.y * frame.cosRoll);
                b.live.set(c * fore - s * left + (port < 4 ? 0f : b.x), s * fore + c * left);
            }
        }

        void restore() {
            for (Barrel b : barrels) b.live.set(b.x, b.y);
        }

        private record Barrel(Vector2f live, float x, float y) {}
    }
}
