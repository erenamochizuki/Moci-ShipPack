package xi.arsenal;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.graphics.SpriteAPI;
import com.fs.starfarer.api.input.InputEventAPI;
import com.fs.starfarer.api.loading.WeaponGroupType;
import com.fs.starfarer.api.loading.WeaponSlotAPI;
import data.hullmods.module.Moci_ShieldModuleController;
import data.scripts.combat.Moci_CombatBus;
import data.scripts.combat.Moci_CombatSink;
import java.awt.Color;
import java.util.List;
import java.util.Map;
import org.lwjgl.util.vector.Vector2f;
import org.moci.mechlib.api.MechActionAPI.Action;

import static xi.arsenal.XiSaberMotion.*;

/** Xi carries a single port saber. The other hand keeps the rifle while the left arm drives the shield. */
public final class XiSaber implements EveryFrameWeaponEffectPlugin, Moci_CombatSink {
    static final String KEY = "xi.arsenal.saber";
    private static final Color HIDDEN = new Color(255, 255, 255, 0);
    private CombatEngineAPI engine;
    ShipAPI ship;
    private WeaponAPI gun, body;
    WeaponAPI cover;
    private ShipAPI shield;
    private WeaponSlotAPI shieldSlot;
    private final Vector2f shieldHome = new Vector2f();
    private final Vector2f moduleOffset = new Vector2f();
    private Offset shieldCoverOffset, shoulderOffset, underOffset;
    Hand left;
    private boolean held, queued, closed, drawRequested, manualStrike, canFire;
    private ShipAPI target, nearby;
    private float searchIn;
    private static final String[] TORSO = {"BODY"};
    private SaberHands mode = SaberHands.NONE;
    private Move move = Move.IDLE, next = Move.OUTWARD;
    private WeaponGroupAPI pressedGroup;
    private float aim, settle, recovery, link;
    float swap, time;
    private final Vector2f previous = new Vector2f();
    private float previousFacing;

    @Override public void advance(float amount, CombatEngineAPI engine, WeaponAPI weapon) {
        if (engine == null || weapon.getSlot() == null) return;
        String slot = weapon.getSlot().getId();
        if (!"SABER_L".equals(slot)) return;
        // Native beam is only the selectable damage source. No invisible ray or second damage path.
        weapon.setForceNoFireOneFrame(true);
        if (this.engine != null || engine.isPaused() || current(weapon.getShip()) != null || !XiRifleIdentity.isXi(weapon.getShip())
                || !engine.isEntityInPlay(weapon.getShip())) return;
        ship = weapon.getShip();
        WeaponAPI l = ZetaRifleMount.slot(ship, "ARM_L");
        gun = ZetaRifleMount.slot(ship, "ARM_R_SOURCE");
        body = ZetaRifleMount.slot(ship, "BODY");
        cover = ZetaRifleMount.slot(ship, "SHIELD_L_COVER");
        if (l == null || gun == null || cover == null) return;
        for (ShipAPI child : ship.getChildModulesCopy()) {
            if (Moci_ShieldModuleController.isAttached(ship, child, "SHIELD_L")) shield = child;
        }
        this.engine = engine;
        left = new Hand(l, weapon);
        shieldCoverOffset = new Offset(cover);
        shoulderOffset = new Offset(left.shoulder);
        underOffset = new Offset(left.under);
        ship.setCustomData(KEY, this);
        Moci_CombatBus.register(this);
        engine.addLayeredRenderingPlugin(new XiSaberRenderer(this)).getLocation().set(ship.getLocation());
    }

    private static XiSaber current(ShipAPI ship) {
        return ship != null && ship.getCustomData().get(KEY) instanceof XiSaber pair ? pair : null;
    }

    static boolean ownsArms(ShipAPI ship) {
        XiSaber pair = current(ship);
        return pair != null && pair.swap > 0f;
    }

    static void applyArm(WeaponAPI arm) {
        XiSaber pair = current(arm.getShip());
        if (pair == null || pair.swap <= 0f) return;
        if (arm == pair.left.arm) pair.left.apply();
    }

    @Override public boolean owns(CombatEngineAPI engine) { return this.engine == engine; }

    private boolean manual() { return ship == engine.getPlayerShip() && ship.getShipAI() == null; }
    private boolean uiBusy() {
        CombatUIAPI ui = engine.getCombatUI();
        return engine.isUIShowingDialog() || ui != null && (ui.isShowingCommandUI() || ui.isShowingDeploymentDialog())
                || !org.lwjgl.opengl.Display.isActive();
    }

    private boolean usable() {
        return !ship.isPhased() && !ship.controlsLocked() && !ship.getFluxTracker().isOverloadedOrVenting();
    }

    @Override public void processInput(float amount, List<InputEventAPI> events) {
        if (closed || !manual() || engine.isPaused() || uiBusy() || !usable()
                || !selectedForInput()) {
            held = queued = false;
            return;
        }
        if (events == null) return;
        for (InputEventAPI event : events) {
            if (event.isConsumed()) continue;
            if (event.isControlUpEvent("SHIP_FIRE")) held = false;
            if (event.isRepeat() || !event.isControlDownEvent("SHIP_FIRE")) continue;
            held = queued = true;
            pressedGroup = ship.getSelectedGroupAPI();
            if (pressedGroup.getWeaponsCopy().size() == 1) event.consume();
        }
    }

    private boolean selectedForInput() {
        WeaponGroupAPI group = ship.getWeaponGroupFor(left.weapon);
        return group == ship.getSelectedGroupAPI() && active(group, left.weapon);
    }

    static boolean active(WeaponGroupAPI group, WeaponAPI saber) {
        return group != null && (group.getType() != WeaponGroupType.ALTERNATING || group.getActiveWeapon() == saber);
    }

    // The gun may be tracking a distant enemy while an unrelated hull is within reach of the saber.
    private ShipAPI meleeTarget(float dt) {
        ShipAPI locked = ship.getShipTarget();
        if (nearEnemy(locked)) return locked;
        BeamRifleModes rifle = BeamRifleModes.instance(ship);
        ShipAPI tracked = rifle == null ? null : rifle.trackedShip();
        if (tracked != locked && nearEnemy(tracked)) return tracked;
        if (nearby != locked && nearby != tracked && nearEnemy(nearby)) return nearby;
        nearby = null;
        if ((searchIn -= dt) > 0f) return null;
        searchIn = .1f;
        Vector2f at = ship.getLocation();
        var grid = engine.getShipGrid().getCheckIterator(at, 600f, 600f);
        float best = Float.POSITIVE_INFINITY;
        while (grid.hasNext()) {
            if (!(grid.next() instanceof ShipAPI other) || other == locked || other == tracked) continue;
            float dx = other.getLocation().x - at.x, dy = other.getLocation().y - at.y;
            float distance = dx * dx + dy * dy;
            if (distance < best && nearEnemy(other)) {
                nearby = other;
                best = distance;
            }
        }
        return nearby;
    }

    private boolean nearEnemy(ShipAPI enemy) {
        if (enemy == null || enemy.getOwner() != 1 - ship.getOwner() || !enemy.isAlive() || enemy.isPhased()
                || enemy.isPiece() || enemy.isFighter() || enemy.isDrone() || !engine.isEntityInPlay(enemy)
                || enemy.getCollisionClass() == CollisionClass.NONE || !engine.isAwareOf(ship.getOwner(), enemy)) return false;
        Vector2f at = ship.getLocation(), to = enemy.getLocation();
        // A short weapon on an offset shoulder can reach farther on its own side.
        float reach = XiSaberSweep.FRONT + XiSaberSweep.HALF_GRIP + (swap > 0f ? 36f : 25f);
        float radius = enemy.getCollisionRadius();
        ShieldAPI shield = enemy.getShield();
        if (shield != null && shield.isOn()) {
            radius = Math.max(radius, shield.getRadius() + com.fs.starfarer.api.util.Misc.getDistance(to, shield.getLocation()));
        }
        float range = reach + 56f + radius;
        float dx = to.x - at.x, dy = to.y - at.y;
        if (dx * dx + dy * dy > range * range || Math.abs(bearing(to)) > 38f) return false;
        Vector2f edge = SaberSweep.surface(enemy, at, to);
        if (edge == null) return false;
        return left.reaches(edge, reach);
    }

    private float bearing(Vector2f target) {
        Vector2f at = ship.getLocation();
        if (target == null) return 0;
        float angle = (float) Math.toDegrees(Math.atan2(target.y - at.y, target.x - at.x));
        return (float) Math.IEEEremainder(angle - ship.getFacing(), 360);
    }

    private void takeArm() {
        left.entry = (float) Math.IEEEremainder(left.arm.getCurrAngle() - ship.getFacing(), 360);
        shieldCoverOffset.capture();
        shoulderOffset.capture();
        underOffset.capture();
        if (shieldAttached()) {
            shieldSlot = Moci_ShieldModuleController.writableSlot(ship, shield, "SHIELD_L");
            if (shieldSlot != null) {
                RifleFiringPose.detachLocation(shieldSlot);
                shieldHome.set(shieldSlot.getLocation());
            }
        }
    }

    @Override public void advance(float amount, List<InputEventAPI> events) {
        if (closed) return;
        if (engine.isCombatOver() || !ship.isAlive() || ship.wasRemoved() || !engine.isEntityInPlay(ship)) {
            close();
            return;
        }
        // Input and cleanup stay on the combat bus. MechActions owns the only ship-local step.
    }

    static void collect(ShipAPI ship, Action action, float dt) {
        XiSaber saber = current(ship);
        if (saber != null && !saber.closed) saber.collect(action, dt);
    }

    private void collect(Action action, float dt) {
        boolean pilot = manual();
        WeaponGroupAPI group = ship.getWeaponGroupFor(left.weapon);
        boolean available = usable() && !left.weapon.isDisabled() && !left.weapon.isPermanentlyDisabled()
                && !left.weapon.isForceDisabled();
        canFire = available && !ship.isHoldFire() && !ship.isHoldFireOneFrame();
        boolean selected = pilot && group != null && group == ship.getSelectedGroupAPI() && active(group, left.weapon);
        if (!selected || !canFire || pressedGroup != group || uiBusy()) held = queued = false;
        manualStrike = selected && canFire && (held || queued);
        boolean auto = pilot ? group != null && group != ship.getSelectedGroupAPI() && group.isAutofiring()
                : ship.getShipAI() != null;
        target = auto && canFire && move == Move.IDLE && ship.getFluxLevel() < .75f && active(group, left.weapon)
                ? meleeTarget(dt) : null;
        drawRequested = available && selected || target != null;
        if (swap > 0f) {
            // A change of weapon group stops the next beat. The current cut and return are indivisible.
            if (move != Move.IDLE && canFire) drawRequested = true;
            else if (!selected && (mode == SaberHands.NONE || action.contested(500))) drawRequested = false;
            action.commit();
        } else if (drawRequested) {
            action.request(selected ? 500 : 300, TORSO);
        }
    }

    static void afterDecision(ShipAPI ship, float dt) {
        XiSaber saber = current(ship);
        if (saber == null || saber.closed) return;
        if (MechActions.allowed(ship, MechActions.XI_SABER)) saber.step(dt);
        else {
            saber.queued = false;
            if (saber.swap > 0f) saber.release();
        }
    }

    private void step(float dt) {
        recovery = Math.max(0f, recovery - dt);
        if (swap == 0f) {
            if (!drawRequested) return;
            takeArm();
        }
        if (move != Move.IDLE && !canFire) interrupt();
        SaberHands wanted = drawRequested ? SaberHands.LEFT : SaberHands.NONE;
        link = mode == wanted && canFire ? Math.max(0, link - dt) : 0;
        mode = wanted;
        left.switchWeapon(mode.left, dt);
        swap = left.progress;
        if (swap <= 0f) {
            release();
            return;
        }
        settle = Math.max(0f, settle - dt);
        if (move == Move.IDLE && ready() && settle <= 0f && recovery <= 0f && canFire && (manualStrike || target != null)) {
            move = link > 0 ? next : Move.OUTWARD;
            queued = false;
            aim = Math.max(-18f, Math.min(18f, bearing(manualStrike ? ship.getMouseTarget() : target.getLocation())));
            time = 0f;
        }
        float before = time;
        time = Math.min(move.duration, time + dt);
        left.advance(before, dt);
        // Body follow does not change the physical heading or move the rifle's native pivot.
        float twist = ((left.joint.arm() - 14f) * .16f - left.joint.forward() * .20f)
                * ease((swap - .5f) * 2f);
        if (body != null) body.setCurrAngle(ship.getFacing() + twist);
        left.shoulder(twist);
        float follow = .44f * left.joint.forward();
        shoulderOffset.apply(follow);
        underOffset.apply(follow);
        if (move.single != null && !engine.isInFastTimeAdvance()) {
            SaberAudio.playLoop(left.weapon, left.level);
        }
        if (move != Move.IDLE && time >= move.duration) {
            next = move.next();
            link = move.single == null ? 0 : LINK_WINDOW;
            move = Move.IDLE;
            time = 0;
        }
        previous.set(ship.getLocation());
        previousFacing = ship.getFacing();
    }

    private boolean ready() {
        return mode == SaberHands.LEFT && left.progress == 1f;
    }

    private void interrupt() {
        left.interrupted = left.joint;
        left.reset();
        settle = .16f;
        recovery = move.duration - time;
        move = Move.IDLE;
        link = 0;
        time = 0;
    }

    boolean shieldAttached() {
        return !closed && Moci_ShieldModuleController.isAttached(ship, shield, "SHIELD_L")
                && engine.isEntityInPlay(shield);
    }

    private void release() {
        swap = time = settle = link = 0f;
        move = Move.IDLE;
        mode = SaberHands.NONE;
        held = queued = false;
        pressedGroup = null;
        left.release();
        shieldCoverOffset.restore();
        shoulderOffset.restore();
        underOffset.restore();
        shieldSlot = null;
        if (body != null) body.setCurrAngle(ship.getFacing());
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        if (swap > 0f) release();
        if (current(ship) == this) ship.removeCustomData(KEY);
        Moci_CombatBus.unregister(this);
    }

    public Map<String, Object> status() {
        String stage = swap == 0f ? "RIFLE" : mode == SaberHands.NONE ? "RETURN" : !ready() ? "DRAW"
                : move != Move.IDLE ? "SLASH" : "READY";
        Vector2f grip = left.displayed().grip();
        return Map.ofEntries(Map.entry("stage", stage), Map.entry("mode", mode.name()), Map.entry("move", move.name()),
                Map.entry("time", time), Map.entry("swap", swap), Map.entry("gunStowed", false),
                Map.entry("leftBlade", left.extension), Map.entry("rightBlade", 0f),
                Map.entry("leftAngle", ship.getFacing() + left.joint.blade()),
                Map.entry("rightAngle", gun.getCurrAngle()),
                Map.entry("gripX", grip.x), Map.entry("gripY", grip.y));
    }

    final class Hand implements XiSaberSweep.Trajectory {
        final WeaponAPI arm, weapon;
        final XiSaberSweep sweep;
        private final WeaponAPI shoulder, under;
        private final HiddenLayer original;
        private final Vector2f slot;
        Joint joint = new Joint(0, 0), interrupted;
        float entry, extension, progress, level;

        Hand(WeaponAPI arm, WeaponAPI weapon) {
            this.arm = arm;
            this.weapon = weapon;
            shoulder = ZetaRifleMount.slot(ship, "SHOULDER_L");
            under = ZetaRifleMount.slot(ship, "SHOULDER_L_UNDER");
            slot = arm.getSlot().getLocation();
            original = new HiddenLayer(arm.getSprite());
            sweep = new XiSaberSweep(weapon, this);
        }

        void switchWeapon(boolean draw, float dt) {
            progress = Math.max(0f, Math.min(1f, progress + dt * (draw ? 1f / .30f : -1f / RETURN)));
        }

        void reset() { sweep.reset(); }

        boolean reaches(Vector2f edge, float reach) {
            Vector2f at = arm.getLocation();
            float dx = edge.x - at.x, dy = edge.y - at.y;
            return dx * dx + dy * dy <= reach * reach;
        }

        @Override public float projection(float t) { return move.projection(t); }

        @Override public XiSaberSweep.Pose sample(float t, float x, float y, float facing) {
            return pose(true, slot, attack(true, move, t, aim), 1f, x, y, facing);
        }

        XiSaberSweep.Pose displayed() {
            Vector2f loc = ship.getLocation();
            return pose(true, slot, joint, progress, loc.x, loc.y, ship.getFacing());
        }

        Cut cut() { return move.single; }

        boolean cutting() {
            return move != Move.IDLE && progress == 1 && time >= cut().start() && time < cut().end();
        }

        void shoulder(float twist) {
            float lift = (joint.arm() - 14f) * .19f * ease((swap - .5f) * 2f);
            float angle = ship.getFacing() + twist + lift;
            if (shoulder != null) shoulder.setCurrAngle(angle);
            if (under != null) under.setCurrAngle(angle);
        }

        void advance(float before, float dt) {
            boolean swinging = move != Move.IDLE && progress == 1f;
            if (swinging) joint = attack(true, move, time, aim);
            else {
                Joint offHand = reserve(true, entry, swap, move, time);
                joint = progress == 0f ? offHand : draw(true, offHand.arm(), progress);
            }
            if (settle > 0) joint = joint.mix(interrupted, ease(settle * (1f / .16f)));
            level = swinging ? move.ignition(time) : 0f;
            extension = extension(true, progress) * move.visibleExtension(time, level);
            apply();
            if (swinging) contact(move.single, before, dt);
            // A standby emitter has no contact surface and needs no nearby-ship query.
            if (level > 0 && !cutting()) sweep.prepareDisplay(engine);
        }

        private void contact(Cut cut, float before, float dt) {
            float start = Math.max(before, cut.start()), end = Math.min(time, cut.end());
            if (end <= start) return;
            if (before <= cut.start()) sweep.reset(cut.start(), cut.end());
            sweep.contact(engine, start, end, -before, dt, previous, previousFacing);
            if (time >= cut.end()) sweep.reset();
        }

        void apply() {
            original.hide();
            arm.setCurrAngle(ship.getFacing() + joint.arm());
            alignShield();
        }

        void alignShield() {
            cover.setCurrAngle(arm.getCurrAngle());
            shieldCoverOffset.apply(joint.forward());
            if (shieldSlot == null || !shieldAttached() || shield.getStationSlot() != shieldSlot) return;
            shieldSlot.getLocation().set(shieldHome.x + joint.forward(), shieldHome.y);
            shieldSlot.setAngle(joint.arm());
            float angle = arm.getCurrAngle();
            Vector2f offset = shield.getModuleOffset();
            moduleOffset.set(0f, 0f);
            translate(moduleOffset, angle, offset.x, offset.y);
            Vector2f.sub(shieldSlot.computePosition(ship), moduleOffset, shield.getLocation());
            shield.setFacing(angle);
        }

        void release() {
            extension = progress = level = 0;
            reset();
            original.restore();
            shoulder(0f);
            joint = draw(true, entry, 0);
            arm.setCurrAngle(ship.getFacing() + entry);
            // During combat teardown the old engine's entity lists have already been released.
            if (!closed) alignShield();
        }
    }

    /** Ship-local forward offset, captured after the rifle relinquishes its brace. */
    private static final class Offset {
        private final WeaponAPI weapon;
        private final Vector2f applied = new Vector2f();
        private Vector2f original;

        Offset(WeaponAPI weapon) { this.weapon = weapon; }
        void capture() {
            if (weapon != null) original = weapon.getRenderOffsetForDecorativeBeamWeaponsOnly();
        }
        void apply(float forward) {
            if (weapon == null) return;
            applied.set(forward + (original == null ? 0f : original.x), original == null ? 0f : original.y);
            weapon.setRenderOffsetForDecorativeBeamWeaponsOnly(applied);
        }
        void restore() {
            if (weapon != null && weapon.getRenderOffsetForDecorativeBeamWeaponsOnly() == applied)
                weapon.setRenderOffsetForDecorativeBeamWeaponsOnly(original);
        }
    }

    // Only the renderer is replaced. Native weapons keep their centre, size, ammo and cooldown.
    private static final class HiddenLayer {
        private final SpriteAPI sprite;
        private Color color;
        private float alpha;

        HiddenLayer(SpriteAPI sprite) { this.sprite = sprite; }
        void hide() {
            if (color == null) {
                color = sprite.getColor();
                alpha = sprite.getAlphaMult();
            }
            sprite.setColor(HIDDEN);
            sprite.setAlphaMult(0);
        }
        void restore() {
            if (color == null) return;
            sprite.setColor(color);
            sprite.setAlphaMult(alpha);
            color = null;
        }
    }
}
