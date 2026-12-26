package wolf;

import com.fs.starfarer.api.Global;
import java.io.IOException;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Trial rig coordinates are in combat units, +Y forward, positive angles counterclockwise. */
final class WolfSwordClip {
    static final String ROOT = WolfClawStrike.ROOT + "sword/";
    static final String[] FILES = {
        "sword-w-left-six", "sword-tail-pull", "sword-spin-thrust-launch",
        "charge-side-spin", "dual-spin-tether", "sword-ad-right"
    };
    static final int LAUNCH = 1, THROW = 2, TAIL = 3;
    record Hit(float start, float end, float power, int kind, float strikeTime,
               float rootX, float rootY, float bearing, float reach) {
        float hullReach() { return Math.min(118f, Math.max(66f, reach - 36f)); }

        float shieldReach(float radius) {
            float depth = Math.min(28f + power * 1.12f, radius * .28f);
            return Math.max(66f, reach - depth);
        }
    }
    record Cast(float x, float y, float release, float impact, float fire, float latch,
                float dash, float catchTime, float retract) {}

    final float duration;
    private final double framesPerSecond;
    final Frame[] frames;
    private final float[] tempo;
    final Hit[] hits;
    final Cast cast;
    final float barbX, barbY, seatedX, seatedY;

    static JSONObject read(String name) throws IOException, JSONException {
        return Global.getSettings().loadJSON(ROOT + name + ".json", "moci_shippack");
    }

    static float value(JSONArray array, int index) throws JSONException {
        return (float)array.getDouble(index);
    }

    static final class Frame {
        final float x, y, twist, spread;
        final boolean free;
        final float[] cable;
        final int[] order;
        final float[] pose;

        Frame(JSONArray row, WolfSwordRig rig) throws JSONException {
            x = value(row, 0);
            y = value(row, 1);
            free = row.getInt(2) != 0;
            cable = new float[row.getInt(3)];
            for (int i = 0; i < cable.length; i++) cable[i] = value(row, 4 + i);
            int start = 4 + cable.length;
            order = new int[(row.length() - start) / 6];
            pose = new float[rig.count() * 5];
            for (int i = 0; i < order.length; i++) {
                int at = start + 6 * i;
                int part = row.getInt(at);
                order[i] = part;
                // Position relative to torso, rotation, and two projection scales.
                int p = 5 * part;
                pose[p] = value(row, at + 1) - x;
                pose[p + 1] = value(row, at + 2) - y;
                for (int k = 2; k < 5; k++) pose[p + k] = value(row, at + 1 + k);
            }
            rig.layerShoulderArmor(order);
            twist = rig.twist(this);
            spread = rig.spread(this);
        }
    }

    WolfSwordClip(int index, WolfSwordRig rig) throws IOException, JSONException {
        JSONObject data = read(FILES[index]);
        duration = (float)data.getDouble("seconds");
        JSONArray c = data.optJSONArray("throw");
        cast = c == null ? null : new Cast(value(c, 0), value(c, 1), value(c, 2), value(c, 3),
                value(c, 4), value(c, 5), value(c, 6), value(c, 7), value(c, 8));
        JSONArray rows = data.getJSONArray("frames");
        frames = new Frame[rows.length()];
        framesPerSecond = (frames.length - 1) / (double)duration;
        for (int i = 0; i < frames.length; i++) frames[i] = new Frame(rows.getJSONArray(i), rig);
        tempo = new float[frames.length];
        for (int i = 0; i < frames.length; i++) {
            int from = Math.max(0, i - 2), to = Math.min(frames.length - 1, i + 2);
            float sweep = rig.chestAngle(frames[to]) - rig.chestAngle(frames[from]);
            double speed = Math.abs(Math.IEEEremainder(sweep, 360.0)) * framesPerSecond / (to - from);
            // 只摊开旋身速度尖峰，在接近每秒 1200 度时渐入，保留蓄力和反向的原帧。
            float peak = (float)Math.max(0.0, speed - 1120.0);
            tempo[i] = 1f / (1f + peak * .00061f);
        }
        if (cast == null) {
            barbX = barbY = seatedX = seatedY = 0f;
        } else {
            // 两条投剑轨迹落定后剑尖的偏差不同，使用接剑帧反推入甲深度。
            Frame seat = frames[Math.round(index(cast.catchTime()))];
            int sword = rig.bladeIndex(seat) * 5;
            double yaw = Math.toRadians(seat.pose[sword + 2]);
            seatedX = seat.x - frames[0].x + seat.pose[sword] - WolfSwordRig.TIP * (float)Math.sin(yaw);
            seatedY = seat.y - frames[0].y + seat.pose[sword + 1] + WolfSwordRig.TIP * (float)Math.cos(yaw);
            Frame latch = frames[Math.round(index(cast.latch()))];
            int p = rig.spikeIndex() * 5;
            double angle = Math.toRadians(latch.pose[p + 2]);
            float length = rig.spikeLength() * .5f * latch.pose[p + 4];
            barbX = latch.x - frames[0].x + latch.pose[p] + length * (float)Math.sin(angle);
            barbY = latch.y - frames[0].y + latch.pose[p + 1] - length * (float)Math.cos(angle);
        }
        JSONArray events = data.getJSONArray("hits");
        hits = new Hit[events.length()];
        for (int i = 0; i < hits.length; i++) hits[i] = plan(events.getJSONArray(i), rig);
    }

    // 在各段命中窗内找到剑尖最接近进攻轴的一帧。侧击和突刺各自保留原始进身距离。
    private Hit plan(JSONArray row, WolfSwordRig rig) throws JSONException {
        float start = value(row, 0), end = value(row, 1), power = value(row, 2);
        int kind = row.getInt(3);
        if (kind == THROW || kind == TAIL)
            return new Hit(start, end, power, kind, start, 0, 0, 0, 0);
        int first = (int)Math.ceil(index(start)), last = (int)index(end);
        int peak = first;
        float best = -Float.MAX_VALUE, x = 0, y = 0;
        for (int i = first; i <= last; i++) {
            Frame frame = frames[i];
            int p = rig.bladeIndex(frame) * 5;
            double angle = Math.toRadians(frame.pose[p + 2]);
            float length = WolfSwordRig.TIP * frame.pose[p + 4];
            float dx = frame.pose[p] - length * (float)Math.sin(angle);
            float dy = frame.pose[p + 1] + length * (float)Math.cos(angle);
            float score = dy - .65f * Math.abs(dx);
            if (score > best) {
                best = score;
                peak = i;
                x = dx;
                y = dy;
            }
        }
        float bearing = (float)Math.toDegrees(Math.atan2(x, y));
        float reach = (float)Math.hypot(x, y);
        return new Hit(start, end, power, kind, (float)(peak / framesPerSecond),
                frames[peak].x - frames[0].x, frames[peak].y - frames[0].y, bearing, reach);
    }

    float tempo(float seconds) {
        float f = index(seconds);
        int n = Math.min((int)f, tempo.length - 2);
        return tempo[n] + (tempo[n + 1] - tempo[n]) * (f - n);
    }

    float index(float seconds) {
        return Math.min(frames.length - 1, (float)(seconds * framesPerSecond));
    }
}
