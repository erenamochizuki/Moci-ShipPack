package wolf;

import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.DamageType;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipCommand;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import org.json.JSONException;
import org.lwjgl.util.vector.Vector2f;

final class WolfGreatsword {
    private static final WolfComboGuide.Page[] MOVES = {
            WolfComboGuide.Page.SWORD_1, WolfComboGuide.Page.SWORD_2, WolfComboGuide.Page.SWORD_3,
            WolfComboGuide.Page.SWORD_4, WolfComboGuide.Page.SWORD_5, WolfComboGuide.Page.SWORD_6
    };
    private static final int DOUBLE_SPIN_THROW = 4;
    private static final float TETHER_TAKEUP = .08f;
    private static final float DAMAGE_PER_POINT = 38f;
    private static final String DRIVE = "moci.wolf.swordDrive";
    private final WolfSwordClip[] moves = new WolfSwordClip[MOVES.length];
    private final CombatEngineAPI engine;
    private final ShipAPI ship;
    private final WolfSwordRig rig;
    private final Vector2f origin = new Vector2f(), previous = new Vector2f();
    private final Vector2f correction = new Vector2f(), anchor = new Vector2f();
    private final Vector2f socketOffset = new Vector2f();
    private final Vector2f oldTip = new Vector2f(), oldBarb = new Vector2f();
    private final Set<ShipAPI> struck = new HashSet<>();
    private final ArrayList<ShipAPI> candidates = new ArrayList<>();
    private record ShieldCut(ShipAPI target, WolfSwordClip.Hit stroke) {}
    private final ArrayList<ShieldCut> cuts = new ArrayList<>();
    private WolfSwordClip clip;
    private ShipAPI pinned, target;
    private int tracking, sounded;
    private float aimHeading, turnRate;
    private float hitAge, impactLoad, pressTime, releaseTime;
    private final Vector2f correctionSpeed = new Vector2f(), desiredSpeed = new Vector2f();
    private final Vector2f impactShift = new Vector2f();
    private final Vector2f oldEdge = new Vector2f();
    private final Vector2f sweepStart = new Vector2f(), sweepEnd = new Vector2f();
    private final Vector2f tailAim = new Vector2f();
    private float anchorAngle;
    private ShipAPI deflector, pressedShield;
    private final Vector2f shieldSeat = new Vector2f();
    private float seatDepth, seatAge;
    private boolean pressingShield;
    private int move, event;
    private float time, heading, cos, sin;
    private boolean playing;
    boolean selected;

    WolfGreatsword(CombatEngineAPI engine, ShipAPI ship) {
        this.engine = engine;
        this.ship = ship;
        try {
            rig = new WolfSwordRig(ship);
            for (int i = 0; i < moves.length; i++) moves[i] = new WolfSwordClip(i, rig);
        } catch (IOException | JSONException e) {
            throw new IllegalStateException("Unable to load wolf sword rig", e);
        }
        clip = moves[0];
    }

    boolean playing() { return playing; }
    WolfComboGuide.Page guidePage() { return playing ? MOVES[move] : WolfComboGuide.Page.SWORD; }
    void draw(WolfArmorOutline outline) { rig.draw(outline); }

    private void releaseDrive() {
        ship.getMutableStats().getMaxSpeed().unmodify(DRIVE);
        ship.getMutableStats().getTimeMult().unmodify(DRIVE);
        ship.removeCustomData(WolfBackpack.BOOST);
        target = pinned = deflector = pressedShield = null;
        candidates.clear();
        cuts.clear();
    }

    void cancel() {
        if (playing) {
            releaseDrive();
            float limit = ship.getMaxSpeed();
            Vector2f velocity = ship.getVelocity();
            if (velocity.lengthSquared() > limit * limit) velocity.scale(limit / velocity.length());
        }
        playing = false;
        struck.clear();
        clip = moves[0];
        time = 0f;
        rig.clear();
    }

    void attack(WolfCombat.Direction direction, boolean right) {
        if (playing) return;
        move = (right ? 3 : 0) + (direction.forward < 0 ? 1 : direction.left != 0 ? 2 : 0);
        clip = moves[move];
        origin.set(ship.getLocation());
        previous.set(origin);
        correction.set(0, 0);
        socketOffset.set(0, 0);
        tailAim.set(0, 0);
        face(ship.getFacing());
        tracking = sounded = -1;
        hitAge = Float.POSITIVE_INFINITY;
        impactLoad = turnRate = 0f;
        pressingShield = false;
        correctionSpeed.set(0, 0);
        impactShift.set(0, 0);
        playing = true;
        pinned = null;
        event = 0;
        time = 0;
        struck.clear();
        rig.begin(clip.frames[0]);
        sample(0, origin.x, origin.y, heading);
    }

    private void face(float angle) {
        heading = (angle + 360f) % 360f;
        double radians = Math.toRadians(heading - 90f);
        cos = (float)Math.cos(radians);
        sin = (float)Math.sin(radians);
    }

    // 跟踪旋转中心为当前腰胯，已经走过的位移不能随下一段瞄准再次旋转。
    private void turn(float wanted, float dt, float rate) {
        float gap = (float)Math.IEEEremainder(wanted - heading, 360.0);
        float wantedRate = Math.max(-rate, Math.min(rate, gap * 15f));
        turnRate += (wantedRate - turnRate) * (float)-Math.expm1(-dt * 35f);
        root(time);
        float x = goal.x, y = goal.y;
        face(heading + turnRate * dt);
        root(time);
        origin.translate(x - goal.x, y - goal.y);
    }

    private void track(float dt) {
        WolfSwordClip.Cast cast = clip.cast;
        if (cast != null && time >= cast.release() && time < cast.catchTime()) {
            correctionSpeed.set(0, 0);
            turnRate = 0f;
            return;
        }
        // 只平滑追位的附加速度，保留动作原有的挥砍、突进和退步。
        desiredSpeed.set(0, 0);
        aimNext(dt, cast);
        float blend = (float)-Math.expm1(-dt * 30f);
        correctionSpeed.x += (desiredSpeed.x - correctionSpeed.x) * blend;
        correctionSpeed.y += (desiredSpeed.y - correctionSpeed.y) * blend;
        origin.translate(correctionSpeed.x * dt, correctionSpeed.y * dt);
    }

    private void aimNext(float dt, WolfSwordClip.Cast cast) {
        int next = event;
        if (next < clip.hits.length && (!struck.isEmpty() || time > clip.hits[next].strikeTime() + .045f)) next++;
        // 双旋投剑只瞄准出手方向，前两圈能扫到近敌，但不为找近战落点而追位。
        boolean spinning = move == DOUBLE_SPIN_THROW && time < cast.release();
        if (spinning) {
            while (next < clip.hits.length && clip.hits[next].kind() != WolfSwordClip.THROW) next++;
        }
        if (next >= clip.hits.length) return;
        WolfSwordClip.Hit hit = clip.hits[next];
        if (hit.kind() == WolfSwordClip.TAIL) return;
        if (next != tracking) {
            tracking = next;
            WolfAim aim = WolfAim.resolve(engine, ship, 0);
            target = aim.target;
            aimHeading = aim.heading;
        }
        if (!WolfAim.attackable(engine, ship, target)) {
            target = null;
            turn(aimHeading, dt, 320f);
            return;
        }
        boolean throwing = hit.kind() == WolfSwordClip.THROW;
        float remaining = Math.max(0f, hit.strikeTime() - time);
        float lead = throwing ? remaining + cast.impact() - cast.release() : remaining;
        lead = Math.min(.32f, lead);
        Vector2f pos = ship.getLocation();
        Vector2f center = WolfClawSurface.aim(target, ship.getMouseTarget());
        Vector2f velocity = target.getVelocity();
        float dx = center.x - pos.x, dy = center.y - pos.y;
        float range = 740f + target.getCollisionRadius();
        if (dx * dx + dy * dy > range * range && !throwing) return;
        float bearing = (float)Math.toDegrees(Math.atan2(dy + velocity.y * lead, dx + velocity.x * lead));
        float bias = Math.max(-48f, Math.min(48f, hit.bearing()));
        turn(bearing + bias, dt, remaining > .09f ? 355f : 185f);
        if (spinning) return;

        // 从真实盾面或船壳反推这一刀的起脚点，保留素材里的退步、绕侧和突刺。
        Vector2f surface = WolfClawSurface.hullOrShield(target, pos, center);
        if (surface == null) surface = center;
        float shiftX, shiftY;
        if (throwing) {
            float gap = -sin * (surface.x - pos.x) + cos * (surface.y - pos.y);
            float back = Math.min(0f, gap - Math.min(370f, cast.y() * .68f));
            float brake = phase(remaining, .015f, .115f);
            shiftX = -sin * back * brake;
            shiftY = cos * back * brake;
        } else {
            if (remaining > .62f) return;
            double axis = Math.toRadians(heading - bias);
            float x = origin.x + cos * hit.rootX() - sin * hit.rootY();
            float y = origin.y + sin * hit.rootX() + cos * hit.rootY();
            if (cast != null) {
                x += correction.x;
                y += correction.y;
            }
            // 用实刃长度和预期入盾深度反推机体站位。
            float reach = WolfShieldRip.near(target, surface, 1f)
                    ? hit.shieldReach(target.getShield().getRadius()) : hit.hullReach();
            // 长突刺保留冲程，但后撤不能超出本次进身能追回的距离。
            root(time);
            float budget = Math.max(0f, remaining - .032f) * 920f;
            float advance = -sin * (x - goal.x) + cos * (y - goal.y);
            float shortfall = Math.max(0f, advance - budget);
            shiftX = surface.x + lead * velocity.x - x - reach * (float)Math.cos(axis) - sin * shortfall;
            shiftY = surface.y + lead * velocity.y - y - reach * (float)Math.sin(axis) + cos * shortfall;
        }
        float gain = 2.15f / Math.max(.105f, remaining);
        float limit = throwing ? 930f : 700f;
        float distance2 = shiftX * shiftX + shiftY * shiftY;
        if (distance2 * gain * gain > limit * limit)
            gain = limit / (float)Math.sqrt(distance2);
        desiredSpeed.set(shiftX * gain, shiftY * gain);
    }

    private void launch() {
        WolfSwordClip.Cast cast = clip.cast;
        Vector2f pos = ship.getLocation();
        float distance = cast.y();
        if (WolfAim.attackable(engine, ship, target)) {
            Vector2f aim = WolfClawSurface.aim(target, ship.getMouseTarget());
            Vector2f surface = WolfClawSurface.hullOrShield(target, pos, aim);
            if (surface == null) surface = aim;
            float flight = cast.impact() - cast.release();
            float dx = surface.x + target.getVelocity().x * flight - origin.x;
            float dy = surface.y + target.getVelocity().y * flight - origin.y;
            distance = -sin * dx + cos * dy + 34f;
        } else if (ship.getMouseTarget() != null) {
            Vector2f cursor = ship.getMouseTarget();
            distance = (float)Math.hypot(cursor.x - origin.x, cursor.y - origin.y);
        }
        float offset = Math.max(208f - cast.y(), Math.min(75f, distance - cast.y()));
        correction.set(-cos * cast.x() - sin * offset, -sin * cast.x() + cos * offset);
        WolfSound.RELEASE.play(ship);
    }

    // 剑和尾刃共用首次拦截的落点。盾面仅跟踪接触位置，穿甲时另跟随舰体旋转。
    private void followCast() {
        ShipAPI carrier = pinned != null ? pinned : deflector;
        if (carrier == null) return;
        if (!WolfAim.solidEnemy(ship, carrier) || !engine.isEntityInPlay(carrier)) {
            pinned = deflector = null;
            return;
        }
        float x, y;
        if (deflector != null) {
            var field = deflector.getShield();
            if (field == null || !field.isOn() || field.getActiveArc() <= .1f) {
                deflector = null;
                return;
            }
            Vector2f center = field.getLocation();
            x = center.x + field.getRadius() * tailAim.x;
            y = center.y + field.getRadius() * tailAim.y;
            shieldSeat.set(x, y);
            if (!field.isWithinArc(shieldSeat)) {
                deflector = null;
                return;
            }
        } else {
            Vector2f center = carrier.getLocation();
            double angle = Math.toRadians(carrier.getFacing() - anchorAngle);
            float c = (float)Math.cos(angle), s = (float)Math.sin(angle);
            x = center.x + c * tailAim.x - s * tailAim.y;
            y = center.y + s * tailAim.x + c * tailAim.y;
        }
        correction.translate(x - anchor.x, y - anchor.y);
        anchor.set(x, y);
    }

    private static float phase(float t, float start, float end) {
        float f = Math.max(0f, Math.min(1f, (t - start) / (end - start)));
        return f * f * (3f - 2f * f);
    }

    private final Vector2f goal = new Vector2f();
    private float root(float t) {
        // 屏蔽原素材里的起手垫步，转向时腰胯旋心也固定在原地。
        if (move == DOUBLE_SPIN_THROW && t < clip.cast.release()) {
            goal.set(origin);
            return 0f;
        }
        float index = clip.index(t);
        int n = Math.min((int)index, clip.frames.length - 2);
        WolfSwordClip.Frame a = clip.frames[n], b = clip.frames[n + 1];
        float x = a.x - clip.frames[0].x + (b.x - a.x) * (index - n);
        float y = a.y - clip.frames[0].y + (b.y - a.y) * (index - n);
        float pull = clip.cast == null ? 0 : phase(t, clip.cast.dash(), clip.cast.catchTime());
        goal.set(origin.x + cos * x - sin * y + pull * correction.x,
                 origin.y + sin * x + cos * y + pull * correction.y);
        return pull;
    }

    private void sample(float t, float x, float y, float facing) {
        float fx = 0, fy = 0, sx = 0, sy = 0;
        WolfSwordClip.Cast cast = clip.cast;
        if (cast != null && t >= cast.release() && t < cast.retract()) {
            float pull = root(t);
            float flight = phase(t, cast.release(), cast.impact());
            float reach = 1f - phase(t, cast.catchTime() - .06f, cast.catchTime());
            fx = flight * (goal.x - x) * reach + (flight - pull) * correction.x;
            fy = flight * (goal.y - y) * reach + (flight - pull) * correction.y;
            float tail = phase(t, cast.fire(), cast.latch());
            float attached = tail * (1f - phase(t, cast.catchTime(), cast.retract()));
            sx = tail * (goal.x - x) * reach + (tail - pull) * correction.x + attached * socketOffset.x;
            sy = tail * (goal.y - y) * reach + (tail - pull) * correction.y + attached * socketOffset.y;
        }
        rig.sample(clip, t, facing, x, y, fx, fy, sx, sy);
        if (deflector != null) seatSword();
    }

    // 命中和尾索仍取实盾交点。飞剑先破入，再缓慢压至接剑帧的深度。
    private void seatSword() {
        float depth = seatDepth * (.10f + .62f * phase(seatAge, 0f, .055f)
                + .28f * phase(seatAge, .055f, .145f));
        shieldSeat.set(anchor.x - sin * depth, anchor.y + cos * depth);
        rig.seatAtShield(shieldSeat);
    }

    // 每刀的第一次真实接触才产生阻力。轻扫短促，重斩压进装甲后再卸力。
    private void impact(float power, boolean ranged, boolean shield, Vector2f swing) {
        float weight = Math.max(0f, Math.min(1f, (power - 5f) * .05f));
        hitAge = 0f;
        pressingShield = shield && !ranged;
        if (ranged) {
            // 飞剑由落点约束，尾刃由绳索传力，机体不承受持剑挥砍的反冲。
            impactLoad = .32f + .18f * weight;
            pressTime = shield ? .034f : .018f;
            releaseTime = shield ? .102f : .066f;
            impactShift.set(0, 0);
            return;
        }
        if (pressingShield) {
            // 先顺势切入，进盾后吃力，再连续放开。短连斩的受阻窗随刀重缩短。
            impactLoad = .47f + .29f * weight;
            pressTime = .025f + .034f * weight;
            releaseTime = pressTime + .044f + .030f * weight;
            float push = 3f + 3f * weight;
            impactShift.set(-sin * push, cos * push);
            return;
        }
        impactLoad = .49f + .31f * weight;
        pressTime = .019f + .032f * weight;
        releaseTime = pressTime + .043f + .034f * weight;
        float amount = 3f + 8f * weight;
        impactShift.set((sin * .54f - swing.x * .66f) * amount, (-cos * .54f - swing.y * .66f) * amount);
    }

    private float resistance(float age) {
        if (age >= releaseTime) return 0f;
        float onset = pressingShield ? .020f : .012f;
        if (age < onset)
            return impactLoad * (.56f + .44f * phase(age, 0f, onset));
        return impactLoad * (1f - phase(age, pressTime, releaseTime));
    }

    private float impactTravel(float age) {
        if (pressingShield) return phase(age, 0f, pressTime);
        float peak = pressTime + .018f;
        return phase(age, 0f, peak) - .65f * phase(age, peak, releaseTime);
    }

    void advance(float dt) {
        Vector2f pos = ship.getLocation();
        if (!playing) {
            rig.depth.clear();
            rig.travel(clip, time, dt, ship.getFacing(), pos.x, pos.y);
            rig.capture(dt, 1f);
            return;
        }
        if (dt <= 0) return;
        ship.blockCommandForOneFrame(ShipCommand.TURN_LEFT);
        ship.blockCommandForOneFrame(ShipCommand.TURN_RIGHT);
        if (move == DOUBLE_SPIN_THROW && time < clip.cast.release()) origin.set(pos);
        float stepX = pos.x - previous.x, stepY = pos.y - previous.y;
        float oldHeading = heading;
        // 受力时同时放缓下一刀的追位与转向，保留入盾推进和触甲反冲。
        track(dt * clip.tempo(time) * (1f - resistance(hitAge + dt * .5f)));
        float rotation = (float)Math.IEEEremainder(heading - oldHeading, 360.0);
        ship.setFacing(heading);
        ship.setAngularVelocity(0);
        followCast();
        float cadence = 1f + WolfLimitRelease.CADENCE * WolfLimitRelease.level(ship);
        // 投剑接回手后尽快收索。最后一击的长回正段平滑加速，收势时回到正常速率。
        if (clip.cast != null && time >= clip.cast.catchTime() && time < clip.cast.retract()) {
            float catchTime = clip.cast.catchTime(), retract = clip.cast.retract();
            float gather = phase(time, catchTime, catchTime + .045f) * (1f - phase(time, retract - .045f, retract));
            cadence *= 1f + 1.1f * gather;
        }
        float recovery = clip.hits[clip.hits.length - 1].end();
        if (time > recovery && clip.duration - recovery > .4f) {
            float lift = phase(time, recovery, recovery + .15f);
            cadence *= 1f + .32f * lift * (1f - phase(time, clip.duration - .15f, clip.duration));
        }
        float freeEnd = Math.min(clip.duration, time + dt * cadence);
        if (event < clip.hits.length && freeEnd >= clip.hits[event].start()) {
            candidates.clear();
            for (ShipAPI victim : engine.getShips())
                if (WolfAim.solidEnemy(ship, victim)) candidates.add(victim);
        }

        // 按实时时间分步。某一步碰到舰体，帧内剩余各步立即使用受阻速度。
        int steps = Math.max(1, (int)Math.ceil(dt * cadence * 120f));
        float invSteps = 1f / steps;
        float step = dt * invSteps;
        float rx = 0f, ry = 0f;
        for (int i = 1; i <= steps; i++) {
            float f = i * invSteps;
            float speed = 1f - resistance(hitAge + step * .5f);
            float t = Math.min(clip.duration, time + step * cadence * speed * clip.tempo(time));
            if (hitAge < releaseTime) {
                float travel = impactTravel(hitAge + step) - impactTravel(hitAge);
                rx += impactShift.x * travel;
                ry += impactShift.y * travel;
            }
            hitAge += step;
            if (deflector != null) seatAge += step;
            if (clip.cast != null && time < clip.cast.release() && t >= clip.cast.release()) launch();
            if (clip.cast != null && time < clip.cast.dash() && t >= clip.cast.dash()) WolfSound.REEL.play(ship);
            oldEdge.set(rig.edge);
            oldTip.set(rig.tip);
            oldBarb.set(rig.barb);
            boolean hadSpike = rig.hasSpike;
            sample(t, previous.x + stepX * f, previous.y + stepY * f, oldHeading + rotation * f);
            while (event < clip.hits.length && t >= clip.hits[event].end()) {
                event++;
                struck.clear();
            }
            if (event < clip.hits.length && t >= clip.hits[event].start()) {
                WolfSwordClip.Hit hit = clip.hits[event];
                if (sounded != event) {
                    sounded = event;
                    if (hit.kind() == WolfSwordClip.TAIL) WolfSound.CABLE_OUT.play(ship);
                    else WolfSound.SWING.play(ship);
                }
                if (hit.kind() != WolfSwordClip.TAIL || (hadSpike && rig.hasSpike)) contact(hit);
            }
            if (!cuts.isEmpty()) traceCuts(t);
            time = t;
        }
        previous.set(pos);
        float load = resistance(hitAge);
        rig.depth.update(engine, ship, rig.edge, rig.tip);
        if (pressedShield != null && (hitAge >= releaseTime || !engine.isEntityInPlay(pressedShield)))
            pressedShield = null;
        if (pressedShield != null)
            WolfMeleeContact.swordPressure(engine, pressedShield, rig.edge, rig.tip, load);
        rig.capture(dt, 1f - load);
        if (time >= clip.duration) {
            playing = false;
            releaseDrive();
            struck.clear();
            ship.getVelocity().set(0, 0);
            return;
        }
        // 旋身至掷出只转髋。飞剑保留自己的投射轨迹，机体从尾索拉紧时开始进身。
        if (move == DOUBLE_SPIN_THROW && time < clip.cast.dash() - TETHER_TAKEUP) {
            ship.getVelocity().set(0f, 0f);
            return;
        }
        if (clip.cast != null && time >= clip.cast.catchTime()) pinned = deflector = null;
        root(time);
        // Obstructions may consume a lunge. Do not replay lost travel during recovery.
        float dx = goal.x - pos.x, dy = goal.y - pos.y;
        float gapSquared = dx * dx + dy * dy;
        float maxTravel = 34f + dt * 1750f;
        if (gapSquared > maxTravel * maxTravel && (clip.cast == null || time > clip.cast.catchTime())) {
            float lost = 1f - maxTravel / (float)Math.sqrt(gapSquared);
            origin.translate(-dx * lost, -dy * lost);
            root(time);
        }
        Vector2f velocity = ship.getVelocity();
        // 以连续时间收敛到动作轨迹，减小低帧率下逐帧补偿造成的来回冲撞。
        float follow = (float)-Math.expm1(-dt * 80f) / dt;
        origin.translate(rx, ry);
        float drive = 1f - .8f * load;
        if (move == DOUBLE_SPIN_THROW && time < clip.cast.dash())
            drive *= phase(time, clip.cast.dash() - TETHER_TAKEUP, clip.cast.dash());
        velocity.set(((goal.x - pos.x) * drive + rx) * follow,
                     ((goal.y - pos.y) * drive + ry) * follow);
        if (clip.cast == null || time < clip.cast.release() || time >= clip.cast.catchTime())
            rig.depth.limitDrive(pos, rig.tip, velocity, origin, dt);
        float speed = velocity.length();
        // 沿用尾刃突进的局部时钟，交给引擎积分和碰撞，避免冲刺被原版航速上限截断。
        float limit = clip.cast == null ? 1750f : 3050f;
        float driveTime = Math.max(1f, Math.min(limit, speed) * (1f / 510f));
        ship.getMutableStats().getTimeMult().modifyMult(DRIVE, driveTime);
        if (driveTime > 1f) velocity.scale(510f / speed);
        if (speed > 185f) ship.setCustomData(WolfBackpack.BOOST, Boolean.TRUE);
        else ship.removeCustomData(WolfBackpack.BOOST);
        ship.getMutableStats().getMaxSpeed().modifyFlat(DRIVE, Math.min(510f, speed));
    }

    private void contact(WolfSwordClip.Hit hit) {
        boolean tail = hit.kind() == WolfSwordClip.TAIL;
        boolean projectile = tail || hit.kind() == WolfSwordClip.THROW;
        if (projectile && !struck.isEmpty()) return;
        Vector2f end = tail ? rig.barb : rig.tip;
        Vector2f start = tail ? oldBarb : oldTip;
        ShipAPI closest = null;
        Vector2f point = null;
        float best = Float.MAX_VALUE;
        for (ShipAPI victim : candidates) {
            if (struck.contains(victim) || !WolfAim.solidEnemy(ship, victim)) continue;
            float reach = victim.getCollisionRadius() + 185f;
            if (victim.getShield() != null && victim.getShield().isOn())
                reach = Math.max(reach, victim.getShield().getRadius() + 185f);
            float dx = victim.getLocation().x - end.x, dy = victim.getLocation().y - end.y;
            if (dx * dx + dy * dy > reach * reach) continue;
            Vector2f at = WolfClawSurface.hullOrShield(victim, start, end);
            if (at == null && !tail) at = WolfClawSurface.hullOrShield(victim, rig.edge, end);
            if (at == null && !projectile) at = sweepBlade(victim, false);
            if (at == null) continue;
            if (!projectile) {
                damage(victim, at, start, end, hit);
                continue;
            }
            float hitX = at.x - start.x, hitY = at.y - start.y;
            float distanceSquared = hitX * hitX + hitY * hitY;
            if (distanceSquared < best) {
                best = distanceSquared;
                closest = victim;
                point = at;
            }
        }
        if (closest != null) damage(closest, point, start, end, hit);
    }

    // 薄船首可能从两次剑尖采样之间穿过，补扫剑腹与近刃。
    private Vector2f sweepBlade(ShipAPI victim, boolean hullOnly) {
        for (int i = 1; i < 4; i++) {
            float u = i * .25f;
            sweepStart.set(oldTip.x + u * (oldEdge.x - oldTip.x), oldTip.y + u * (oldEdge.y - oldTip.y));
            sweepEnd.set(rig.tip.x + u * (rig.edge.x - rig.tip.x), rig.tip.y + u * (rig.edge.y - rig.tip.y));
            Vector2f hit = hullOnly ? WolfClawSurface.hull(victim, sweepStart, sweepEnd)
                    : WolfClawSurface.hullOrShield(victim, sweepStart, sweepEnd);
            if (hit != null) return hit;
        }
        return null;
    }

    // 盾面与装甲是两个接触面。每刀对同一目标最多结算一次盾伤和一次实刃入甲。
    private void traceCuts(float t) {
        for (int i = cuts.size() - 1; i >= 0; i--) {
            ShieldCut cut = cuts.get(i);
            ShipAPI victim = cut.target();
            WolfSwordClip.Hit stroke = cut.stroke();
            boolean thrown = stroke.kind() == WolfSwordClip.THROW;
            float end = thrown ? clip.cast.catchTime() : stroke.end();
            if (t >= end || !WolfAim.solidEnemy(ship, victim) || !engine.isEntityInPlay(victim)) {
                cuts.remove(i);
                continue;
            }
            Vector2f point = WolfClawSurface.hull(victim, rig.edge, rig.tip);
            if (point == null) point = WolfClawSurface.hull(victim, oldTip, rig.tip);
            if (point == null && !thrown) point = sweepBlade(victim, true);
            // 目标移动或盾面收缩时，整段剑刃可能已在船壳内，没有新的边界交点。
            if (point == null) {
                float dx = rig.tip.x - victim.getLocation().x, dy = rig.tip.y - victim.getLocation().y;
                float radius = victim.getCollisionRadius();
                float distance2 = dx * dx + dy * dy;
                if (distance2 <= radius * radius && WolfAim.hullGapSquared(victim, rig.tip, distance2, radius) == 0f)
                    point = new Vector2f(rig.tip);
            }
            if (point == null) continue;
            cuts.remove(i);
            biteHull(victim, point, stroke);
        }
    }

    private Vector2f swingDirection(Vector2f from, Vector2f to) {
        Vector2f swing = Vector2f.sub(to, from, null);
        if (swing.lengthSquared() < .001f) swing.set(-sin, cos);
        else swing.normalise();
        return swing;
    }

    private void biteHull(ShipAPI victim, Vector2f point, WolfSwordClip.Hit stroke) {
        Vector2f swing = swingDirection(oldTip, rig.tip);
        WolfMeleeContact.sword(engine, victim, point, swing, stroke.power(), false);
        WolfSound.PIERCE.at(ship, point);
        // 沿用原本的装甲、部件与船体结算。碰盾时已经施加过冲量。
        var grid = victim.getArmorGrid();
        int[] cell = grid == null ? null : grid.getCellAtLocation(point);
        float before = cell == null ? 0f : grid.getArmorFraction(cell[0], cell[1]);
        float hp = victim.getHitpoints();
        DamageType type = stroke.kind() == WolfSwordClip.THROW ? DamageType.KINETIC : DamageType.HIGH_EXPLOSIVE;
        WolfImpactResponse.damageMelee(engine, ship, victim, point, stroke.power() * DAMAGE_PER_POINT, type, true, ship);
        if (cell != null)
            WolfArmorWear.mark(engine, victim, point, cell, before - grid.getArmorFraction(cell[0], cell[1]),
                    victim.getHitpoints() < hp);
    }

    private void damage(ShipAPI victim, Vector2f point, Vector2f from, Vector2f to, WolfSwordClip.Hit hit) {
        boolean firstContact = struck.isEmpty();
        struck.add(victim);
        Vector2f swing = swingDirection(from, to);
        // A 10-point stroke uses the same pre-multiplier scale as a medium claw rake.
        float power = hit.power() * DAMAGE_PER_POINT;
        boolean shield = WolfImpactResponse.shieldContact(victim, point);
        boolean blocked = WolfMeleeContact.visibleShieldContact(victim, shield);
        boolean ranged = hit.kind() == WolfSwordClip.THROW || hit.kind() == WolfSwordClip.TAIL;
        boolean field = blocked && shield && !WolfShieldRip.film(victim);
        boolean bladeOnField = field && hit.kind() != WolfSwordClip.TAIL;
        if (bladeOnField) cuts.add(new ShieldCut(victim, hit));
        if (firstContact) {
            pressedShield = bladeOnField ? victim : null;
            impact(hit.power(), ranged, field, swing);
        }
        WolfMeleeContact.sword(engine, victim, point, swing, hit.power(), blocked);
        if (ranged) {
            WolfMeleeContact.hit(engine, victim, point, power, blocked, WolfMeleeContact.Kind.HAFT, DamageType.KINETIC);
            if (hit.kind() == WolfSwordClip.THROW) {
                float dx = point.x - origin.x, dy = point.y - origin.y;
                float side = cos * dx + sin * dy - clip.seatedX;
                seatDepth = field ? Math.min(38f, victim.getShield().getRadius() * .225f) : 0f;
                float offset = -sin * dx + cos * dy + (shield ? seatDepth : 62f) - clip.seatedY;
                correction.set(cos * side - sin * offset, sin * side + cos * offset);
                anchor.set(point);
                if (shield) {
                    deflector = victim;
                    seatAge = 0f;
                    Vector2f.sub(point, victim.getShield().getLocation(), tailAim);
                    // 相对盾心保存，兼容偏心、展开中的盾以及落在弧内的接触点。
                    tailAim.scale(1f / Math.max(1f, victim.getShield().getRadius()));
                    seatSword();
                } else {
                    pinned = victim;
                    anchorAngle = victim.getFacing();
                    Vector2f.sub(point, victim.getLocation(), tailAim);
                }
                // 按尾刃落点与剑尖的实际间距补偿，不同投剑路线使用不同的索长。
                float tx = point.x - origin.x - correction.x;
                float ty = point.y - origin.y - correction.y;
                float depth = shield ? 5f : 12f;
                float inward = depth / Math.max(.001f, tailAim.length());
                socketOffset.set(tx - cos * clip.barbX + sin * clip.barbY - tailAim.x * inward,
                                 ty - sin * clip.barbX - cos * clip.barbY - tailAim.y * inward);
            }
            WolfLimitRelease.contactDamage(engine, ship, victim, point, power * WolfImpactResponse.MELEE_DAMAGE_MULT,
                    DamageType.KINETIC, false);
            (shield ? WolfSound.SHIELD : WolfSound.PIERCE).at(ship, point);
        } else {
            WolfArmorWear.hit(engine, ship, victim, point, swing, power, DamageType.HIGH_EXPLOSIVE);
            if (hit.kind() == WolfSwordClip.LAUNCH && !victim.isStation() && !victim.isStationModule()) {
                if (move == 2 || move == 5) swing.set(.88f * cos - .475f * sin, .88f * sin + .475f * cos);
                float impulse = Math.min(430f, 240000f / Math.max(1f, victim.getMass()));
                victim.getVelocity().translate(swing.x * impulse, swing.y * impulse);
            }
        }
    }
}
