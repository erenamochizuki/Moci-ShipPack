package wolf;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import java.awt.Color;
import java.io.IOException;
import java.util.Arrays;
import org.json.JSONArray;
import org.json.JSONException;
import org.lwjgl.opengl.GL11;
import org.lwjgl.util.vector.Vector2f;

final class WolfSwordRig {
    static final float TIP = 112.5f;
    final WolfSwordDepth depth = new WolfSwordDepth();
    private final ShipAPI owner;
    private final WolfHead neck;
    private final Arm left, right;
    private float chestTurn, bladeTurn;
    private final WolfSwordClip.Frame idle;
    private final float idleNeckYaw;
    private boolean joining, fromIdle, flipGrip;
    private int mirrorBlade;
    private float startPalm, palmWeight;
    private int backBase, backCover, palmBase, palmCover, leftPalm, leftHold;
    private final WolfSwordLegs legs = new WolfSwordLegs();
    private final WolfSwordTravel travel = new WolfSwordTravel();
    private float recovery, sampledHeading;
    private float hipTurn, spreadTurn;
    private int torso, pack, hips, leftLeg = -1, rightLeg = -1, bladePart = -1;
    private float shutter;
    private final SpriteAPI[] sprites;
    private final String[] paths;
    private final float[] width, height, world;
    private final boolean[] blade;
    private final WolfClawBlur blur;
    private final Vector2f sampled = new Vector2f();
    private final float[] cable = new float[10];
    private WolfSwordClip.Frame frame;
    private int spike, head;
    private int leftShoulder = -1;
    final Vector2f edge = new Vector2f(), tip = new Vector2f(), barb = new Vector2f();
    boolean hasSpike;

    WolfSwordRig(ShipAPI owner) throws IOException, JSONException {
        this.owner = owner;
        neck = WolfHead.of(owner);
        JSONArray parts = WolfSwordClip.read("rig").getJSONArray("parts");
        int count = parts.length();
        sprites = new SpriteAPI[count];
        left = new Arm(1, count);
        right = new Arm(-1, count);
        paths = new String[count];
        width = new float[count];
        height = new float[count];
        blade = new boolean[count];
        world = new float[count * 3];
        blur = new WolfClawBlur(count);
        for (int i = 0; i < count; i++) {
            JSONArray part = parts.getJSONArray(i);
            String name = part.getString(0);
            if (name.isEmpty()) continue;
            // 旧轨道只提供髋角，整腿与分腿动作统一由新机体的九姿驱动。
            if (name.equals("legs")) { hips = i; continue; }
            if (name.equals("legLeft")) { leftLeg = i; continue; }
            if (name.equals("legRight")) { rightLeg = i; continue; }
            paths[i] = WolfSwordClip.ROOT + name + ".png";
            Global.getSettings().loadTexture(paths[i]);
            sprites[i] = Global.getSettings().getSprite(paths[i]);
            width[i] = WolfSwordClip.value(part, 1);
            height[i] = WolfSwordClip.value(part, 2);
            blade[i] = name.startsWith("greatsword");
            if (name.startsWith("left") || name.startsWith("palm_left")) left.bind(i, name);
            if (name.startsWith("right") || name.startsWith("palm_right") ||
                    name.startsWith("cross_right") || blade[i]) right.bind(i, name);
            if (name.equals("tailSpike")) spike = i;
            if (name.equals("head")) head = i;
            if (name.equals("torso")) torso = i;
            if (name.equals("pack")) pack = i;
            if (name.equals("leftShoulder")) leftShoulder = i;
            if (name.equals("greatsword")) bladePart = i;
            if (name.equals("greatsword-mirror")) mirrorBlade = i;
            if (name.equals("left_palm")) leftPalm = i;
            if (name.equals("left_hold_lower")) leftHold = i;
            if (name.equals("cross_right_palm")) backBase = i;
            if (name.equals("cross_right_cover")) backCover = i;
            if (name.equals("palm_right_base")) palmBase = i;
            if (name.equals("palm_right_cover")) palmCover = i;
        }
        idle = new WolfSwordClip.Frame(WolfSwordClip.read("idle-overhand").getJSONArray("frame"), this);
        idleNeckYaw = delta(angle(idle, head), angle(idle, torso));
    }

    // 躯干贴图包含肩关节。读入旧帧时把被压住的左肩甲移到背包上方，与右肩甲同层。
    void layerShoulderArmor(int[] order) {
        int shoulder = -1;
        for (int i = 0; i < order.length; i++) {
            if (order[i] == leftShoulder) shoulder = i;
            if (order[i] == pack && shoulder >= 0) {
                System.arraycopy(order, shoulder + 1, order, shoulder, i - shoulder);
                order[i] = leftShoulder;
                return;
            }
        }
    }

    int count() { return sprites.length; }
    int spikeIndex() { return spike; }
    float spikeLength() { return height[spike]; }

    int bladeIndex(WolfSwordClip.Frame pose) {
        for (int id : pose.order) if (blade[id]) return id;
        throw new IllegalArgumentException("Sword frame has no blade");
    }

    void clear() {
        joining = false;
        frame = null;
        travel.reset();
        recovery = 0f;
        depth.clear();
        legs.reset();
        blur.clear();
        WolfBackpack.finishPose(owner);
    }

    // 沿用上一式收势。以肩窝、肘轴、腕座为旋心消解角差，镜像剑共用同一把剑的轴。
    void begin(WolfSwordClip.Frame start) {
        if (frame == null) legs.reset();
        WolfSwordClip.Frame previous = frame == null ? idle : frame;
        fromIdle = previous == idle;
        startPalm = frame == null ? 0f : palmWeight;
        joining = false;
        depth.clear();
        recovery = 0f;
        travel.reset();
        if (previous == start || previous.free) return;
        // 行进中出招，从上一帧实际的关节角衔接，包括收势回正到一半时。
        if (frame == idle) {
            float chest = world[torso * 3 + 2];
            float hip = world[hips * 3 + 2];
            chestTurn = delta(chest - sampledHeading + 90f, angle(start, torso));
            hipTurn = delta(hip, chest) - start.twist;
            spreadTurn = delta(world[leftLeg * 3 + 2], hip) - start.spread;
            bladeTurn = delta(world[bladePart * 3 + 2] - sampledHeading + 90f, angle(start, bladeIndex(start)));
        } else {
            chestTurn = delta(angle(previous, torso), angle(start, torso));
            hipTurn = previous.twist - start.twist;
            spreadTurn = previous.spread - start.spread;
            bladeTurn = delta(angle(previous, bladeIndex(previous)), angle(start, bladeIndex(start)));
        }
        left.remember(previous);
        right.remember(previous);
        joining = true;
    }

    float chestAngle(WolfSwordClip.Frame pose) { return angle(pose, torso); }

    float spread(WolfSwordClip.Frame pose) {
        return .5f * delta(angle(pose, leftLeg), angle(pose, rightLeg));
    }

    float twist(WolfSwordClip.Frame pose) {
        float hipsYaw = angle(pose, hips);
        if (pose.pose[hips * 5 + 3] == 0f) {
            hipsYaw = angle(pose, leftLeg);
            hipsYaw += .5f * delta(angle(pose, rightLeg), hipsYaw);
        }
        // 髋跟着胸甲走完整圈，只给腰部留下有限的反拧。
        float twist = delta(hipsYaw, angle(pose, torso));
        return 46f * (float)Math.tanh(twist * (1f / 60f));
    }

    private static float angle(WolfSwordClip.Frame f, int id) { return f.pose[id * 5 + 2]; }
    private static float delta(float a, float b) { return (float)Math.IEEEremainder(a - b, 360.0); }

    private final class Arm {
        private static final int UPPER = 1, FORE = 2, HAND = 3;
        private final int sign;
        private int upper, fore, split;
        private final int[] group;
        private float shoulder, elbow, wrist;

        Arm(int sign, int count) {
            this.sign = sign;
            group = new int[count];
        }

        void bind(int id, String name) {
            if (name.endsWith("Shoulder")) return;
            if (name.endsWith("UpperArm")) {
                upper = id;
                group[id] = UPPER;
            } else if (name.endsWith("Arm") || name.contains("Arm-")) {
                if (name.endsWith("Arm")) fore = id;
                if (name.endsWith("-rear")) split = id;
                group[id] = FORE;
            } else group[id] = HAND;
        }

        void remember(WolfSwordClip.Frame pose) {
            int arm = pose.pose[fore * 5 + 3] != 0f ? fore : split;
            int hand = sign < 0 ? backBase : leftPalm;
            if (frame == idle) {
                shoulder = sign * delta(world[upper * 3 + 2], world[torso * 3 + 2]);
                elbow = sign * delta(world[arm * 3 + 2], world[upper * 3 + 2]);
                wrist = delta(world[hand * 3 + 2], world[arm * 3 + 2]);
                return;
            }
            if (pose.pose[hand * 5 + 3] == 0f) hand = sign < 0 ? palmBase : leftHold;
            shoulder = sign * delta(angle(pose, upper), angle(pose, torso));
            elbow = sign * delta(angle(pose, arm), angle(pose, upper));
            wrist = delta(angle(pose, hand), angle(pose, arm));
        }

        void join(float weight, float bladeAngle) {
            int chest = torso * 3, u = upper * 3, f = fore * 3;
            if (!Float.isFinite(world[f])) f = split * 3;
            float a = sign * delta(world[u + 2], world[chest + 2]);
            float b = sign * delta(world[f + 2], world[u + 2]);
            float target = a, flex = b;
            if (frame == idle) {
                target += sign < 0 ? travel.rightShoulder : travel.leftShoulder;
                flex += sign < 0 ? travel.rightElbow : travel.leftElbow;
            }
            float wanted = Math.max(-75f, Math.min(75f, mix(target, shoulder, weight)));
            // 双臂角度通解，零位两侧各 20 度平滑衔接。
            float w = Math.min(1f, Math.abs(wanted) * .05f);
            w *= w * (3f - 2f * w);
            float low = mix(-50f, wanted >= 0 ? -7.106656f : -75f - wanted, w);
            float high = mix(90f, wanted >= 0 ? 75f - wanted : -wanted, w);
            float bend = Math.max(low, Math.min(high, mix(flex, elbow, weight)));
            rotate(UPPER, chest, -sign * 18.5f, -11f, sign * (wanted - a));
            rotate(FORE, u, -sign * 7f, 2f, sign * (bend - b));
            if (fromIdle || frame == idle) {
                // 翻掌时剑相对手背的角度相差近半圈，腕关节只在两帧的局部角之间插值。
                int hand;
                if (sign < 0) hand = Float.isFinite(world[backBase * 3]) ? backBase : palmBase;
                else hand = Float.isFinite(world[leftPalm * 3]) ? leftPalm : leftHold;
                float bendWrist = delta(world[hand * 3 + 2], world[f + 2]);
                // 由手腕吸收肩肘摆幅，维持待机的刃向及握柄角。
                float goal = bendWrist;
                if (frame == idle && sign < 0) {
                    goal = delta(sampledHeading - 90f + angle(idle, hand), world[f + 2]);
                }
                float desired = Math.max(-45f, Math.min(45f, mix(goal, wrist, weight)));
                rotate(HAND, f, -sign * 3.5f, 24.5f, desired - bendWrist);
                if (sign < 0) rollGrip(hand, bladeAngle, weight);
            } else if (sign < 0) {
                int sword = bladeIndex(frame) * 3;
                rotate(HAND, f, 3.5f, 24.5f, delta(bladeAngle, world[sword + 2]));
            }
        }

        private void rotate(int first, int parent, float x, float y, float turn) {
            double basis = Math.toRadians(world[parent + 2]);
            float c = (float)Math.cos(basis), s = (float)Math.sin(basis);
            float px = world[parent] + c * x - s * y, py = world[parent + 1] + s * x + c * y;
            double radians = Math.toRadians(turn);
            c = (float)Math.cos(radians);
            s = (float)Math.sin(radians);
            for (int id : frame.order) {
                if (group[id] < first) continue;
                int p = id * 3;
                float dx = world[p] - px, dy = world[p + 1] - py;
                world[p] = px + c * dx - s * dy;
                world[p + 1] = py + s * dx + c * dy;
                world[p + 2] += turn;
            }
        }
    }

    // 沿试摆台的两套握点翻掌，手底、手背和剑柄始终共用同一握点。
    private void rollGrip(int base, float yaw, float weight) {
        int p = base * 3;
        float hand = world[p + 2];
        double angle = Math.toRadians(hand);
        float c = (float)Math.cos(angle), s = (float)Math.sin(angle);
        // 进出行进姿态都从腕座计算握点，途中再次起手也继承当前的翻掌进度。
        palmWeight = mix(palmWeight, startPalm, weight);
        boolean palmUp = palmWeight > .5f;
        flipGrip = palmUp != (base == palmBase);
        float dx = (base == palmBase ? -3.5f : 5f) + 4f * palmWeight;
        float dy = (base == palmBase ? 7.5f : 5.5f) - 3.5f * palmWeight;
        float x = world[p] + c * dx - s * dy, y = world[p + 1] + s * dx + c * dy;
        if (palmUp) {
            seatPart(palmBase, x, y, hand, c, s, .5f, 4f);
            seatPart(palmCover, x, y, hand, c, s, 0f, -1.5f);
        } else {
            seatPart(backBase, x, y, hand, c, s, 5f, 5.5f);
            seatPart(backCover, x, y, hand, c, s, -2.5f, 3.5f);
        }
        angle = Math.toRadians(yaw);
        float pin = palmUp ? 1f : -1f;
        seatPart(bladeIndex(frame), x, y, yaw, (float)Math.cos(angle), (float)Math.sin(angle), pin, -39.5f);
    }

    private void seatPart(int part, float x, float y, float yaw, float c, float s, float pinX, float pinY) {
        placePart(part, x - c * pinX + s * pinY, y - s * pinX - c * pinY, yaw);
    }

    private void placePart(int part, float x, float y, float angle) {
        int index = part * 3;
        world[index] = x;
        world[index + 1] = y;
        world[index + 2] = angle;
    }

    void capture(float dt, float release) {
        shutter = release;
        neck.advance(dt, world[torso * 3 + 2] + 90f, frame == idle, idleNeckYaw - travel.chest);
        neck.placeSword(world, head * 3, torso * 3);
        int p = pack * 3;
        float angle = owner.getFacing() - 90f;
        legs.advance(dt, sampled, world[hips * 3 + 2], frame == idle ? travel : null);
        double basis = Math.toRadians(angle);
        float c = (float)Math.cos(basis), s = (float)Math.sin(basis);
        float dx = world[p] - sampled.x, dy = world[p + 1] - sampled.y;
        WolfBackpack.pose(owner, dx * c + dy * s, dy * c - dx * s, world[p + 2] - angle, 0f);
        // 镜像换刃按同一把剑记录，避免翻手的一帧丢失挥砍轨迹。
        // 行进镜头跟随机体，限制平移拖影，避免遮住腕部与头甲。
        float exposure = frame == idle ? .0038f : Float.POSITIVE_INFINITY;
        blur.capture(dt, owner, world, exposure, 0f, false);
    }

    // A missing layer has zero width. Switch layer order at the midpoint, interpolating
    // only matching parts so the palm never blends into the back of the hand.
    void sample(WolfSwordClip clip, float time, float heading, float x, float y,
                float freeX, float freeY, float spikeX, float spikeY) {
        float f = clip.index(time);
        int n = Math.min((int)f, clip.frames.length - 2);
        float u = f - n;
        WolfSwordClip.Frame a = clip.frames[n], b = clip.frames[n + 1];
        float blend = joining ? Math.max(0f, 1f - time * 5f) : 0f;
        blend *= blend * (3f - 2f * blend);
        pose(a, b, u, blend, heading, x, y, freeX, freeY, spikeX, spikeY);
    }

    void travel(WolfSwordClip clip, float time, float dt, float heading, float x, float y) {
        // 原地保留各式收势。重新起步时用同一组肩肘限位过渡到行进姿态。
        if (time > 0f && frame != idle) {
            if (owner.getVelocity().lengthSquared() < 36f && Math.abs(owner.getAngularVelocity()) < 3f) {
                sample(clip, time, heading, x, y, 0f, 0f, 0f, 0f);
                return;
            }
            begin(idle);
            recovery = 1f;
        }
        travel.advance(owner, dt);
        float weight = recovery * recovery * (3f - 2f * recovery);
        pose(idle, idle, 0f, weight, heading, x, y, 0f, 0f, 0f, 0f);
        recovery = Math.max(0f, recovery - dt * (1f / .32f));
    }

    private void pose(WolfSwordClip.Frame a, WolfSwordClip.Frame b, float u, float blend,
                      float heading, float x, float y, float freeX, float freeY, float spikeX, float spikeY) {
        frame = u < .5f ? a : b;
        flipGrip = false;
        sampledHeading = heading;
        float moving = frame == idle ? 1f - blend : 0f;
        float lean = travel.chest * moving;
        float basis = heading - 90f + chestTurn * blend + lean;
        double radians = Math.toRadians(basis);
        float cos = (float)Math.cos(radians), sin = (float)Math.sin(radians);
        sampled.set(x, y);
        hasSpike = frame.cable.length > 0;
        Arrays.fill(world, Float.NaN);
        for (int id : frame.order) {
            if (id == hips || id == leftLeg || id == rightLeg) continue;
            int p = id * 5, k = id * 3;
            float[] first = a.pose[p + 3] == 0 ? b.pose : a.pose;
            float[] next = b.pose[p + 3] == 0 ? a.pose : b.pose;
            float dx = mix(first[p], next[p], u), dy = mix(first[p + 1], next[p + 1], u);
            float angle = first[p + 2] + (float)Math.IEEEremainder(next[p + 2] - first[p + 2], 360) * u;
            float wx = x + cos * dx - sin * dy, wy = y + cos * dy + sin * dx;
            if (blade[id] && frame.free) {
                wx += freeX;
                wy += freeY;
            } else if (id == spike) {
                wx += spikeX;
                wy += spikeY;
            }
            world[k] = wx;
            world[k + 1] = wy;
            world[k + 2] = (basis + angle) % 360f;
            float w = width[id] * mix(first[p + 3], next[p + 3], u);
            float h = height[id] * mix(first[p + 4], next[p + 4], u);
            sprites[id].setSize(w, h);
            sprites[id].setCenter(w * .5f, h * .5f);
            if (id == spike) {
                double t = Math.toRadians(world[k + 2]);
                barb.set(wx + h * .5f * (float)Math.sin(t), wy - h * .5f * (float)Math.cos(t));
            }
        }
        float twist = mix(a.twist, b.twist, u) + hipTurn * blend;
        float spread = mix(a.spread, b.spread, u) + spreadTurn * blend;
        twist += travel.hips * moving - lean;
        float facing = world[torso * 3 + 2] + Math.max(-46f, Math.min(46f, twist));
        placePart(hips, x, y, facing);
        placePart(leftLeg, x, y, facing + spread);
        placePart(rightLeg, x, y, facing - spread);
        int sword = bladeIndex(frame) * 3;
        palmWeight = sword == mirrorBlade * 3 ? 1f : 0f;
        if (blend > 0f || frame == idle) {
            float yaw = world[sword + 2] + (bladeTurn - chestTurn) * blend - lean;
            left.join(blend, yaw);
            right.join(blend, yaw);
        }
        if (sword != bladePart * 3) System.arraycopy(world, sword, world, bladePart * 3, 3);
        double t = Math.toRadians(world[sword + 2]);
        float vx = -(float)Math.sin(t), vy = (float)Math.cos(t);
        edge.set(world[sword] - 19f * vx, world[sword + 1] - 19f * vy);
        tip.set(world[sword] + TIP * vx, world[sword + 1] + TIP * vy);
        for (int k = 0; k < frame.cable.length; k += 2) {
            float dx = frame.cable[k] - frame.x, dy = frame.cable[k + 1] - frame.y;
            float pull = k <= 4 ? 0 : (k - 4) * .25f;
            cable[k] = x + cos * dx - sin * dy + spikeX * pull;
            cable[k + 1] = y + cos * dy + sin * dx + spikeY * pull;
        }
    }

    // 飞剑沿投掷轴压入盾内，接剑后由手腕继续驱动。
    void seatAtShield(Vector2f point) {
        if (!frame.free) return;
        int sword = bladeIndex(frame) * 3;
        float dx = point.x - tip.x, dy = point.y - tip.y;
        world[sword] += dx;
        world[sword + 1] += dy;
        if (sword != bladePart * 3) System.arraycopy(world, sword, world, bladePart * 3, 3);
        edge.translate(dx, dy);
        tip.set(point);
    }

    private static float mix(float a, float b, float u) { return a + (b - a) * u; }

    private void drawCable(float x, float y, float alpha) {
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_CURRENT_BIT | GL11.GL_LINE_BIT | GL11.GL_COLOR_BUFFER_BIT);
        try {
            GL11.glDisable(GL11.GL_TEXTURE_2D);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            GL11.glLineWidth(2f);
            GL11.glColor4f(.62f, .64f, .69f, alpha);
            GL11.glBegin(GL11.GL_LINE_STRIP);
            for (int i = 0; i <= 24; i++) {
                int k = i <= 12 ? 0 : 4;
                float t = i * (1f / 12f) - k * .25f, r = 1f - t;
                GL11.glVertex2f(x + r*r*cable[k] + 2*r*t*cable[k+2] + t*t*cable[k+4],
                                y + r*r*cable[k+1] + 2*r*t*cable[k+3] + t*t*cable[k+5]);
            }
            GL11.glEnd();
        } finally {
            GL11.glPopAttrib();
        }
    }

    private void drawSword(SpriteAPI sprite, float x, float y, Color tint, float alpha) {
        boolean masked = depth.active();
        if (masked) depth.push();
        try {
            if (masked) depth.mask(x, y, owner);
            if (blur.drawBlade(sprite, bladePart, 0f, 1f, tint, alpha, shutter, frame.free))
                sprite.setAlphaMult(alpha * Math.min(.94f, .43f + (1f - shutter) * .95f));
            if (masked) depth.markBlade();
            sprite.renderAtCenter(x, y);
            if (masked) depth.overlay(alpha);
        } finally {
            if (masked) depth.end();
        }
    }

    void draw(WolfArmorOutline outline) {
        if (frame == null) return;
        float dx = owner.getLocation().x - sampled.x, dy = owner.getLocation().y - sampled.y;
        float alpha = owner.getCombinedAlphaMult();
        Color tint = owner.getSpriteAPI().getColor();
        if (outline == null && hasSpike) drawCable(dx, dy, alpha);
        for (int id : frame.order) {
            if (id == rightLeg) continue;
            if (id == leftLeg || id == hips) {
                legs.draw(outline, blur, leftLeg, rightLeg, owner.getLocation(), world, tint, alpha);
                continue;
            }
            int image = id;
            if (flipGrip) {
                boolean palmUp = palmWeight > .5f;
                if (id == palmBase || id == backBase) id = image = palmUp ? palmBase : backBase;
                else if (id == palmCover || id == backCover) id = image = palmUp ? palmCover : backCover;
                else if (blade[id]) image = palmUp ? mirrorBlade : bladePart;
            }
            SpriteAPI sprite = sprites[image];
            int k = id * 3;
            float x = world[k] + dx, y = world[k + 1] + dy, angle = world[k + 2];
            if (outline != null) {
                if (!blade[id] && id != spike) outline.addWorld(paths[id], sprite, x, y, angle);
                continue;
            }
            sprite.setAngle(angle);
            sprite.setColor(tint);
            sprite.setAlphaMult(alpha);
            if (blade[id]) {
                drawSword(sprite, x, y, tint, alpha);
                continue;
            }
            if (id == head) WolfLimitEyes.drawUnderHead(owner, x, y, angle);
            if (!blur.drawMovingPart(sprite, id, 0f, 1f, tint, alpha)) sprite.renderAtCenter(x, y);
            if (id == pack) WolfBackpack.renderOverStowedWeapon(owner);
        }
    }
}
