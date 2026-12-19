package data.subsystems.excelsior;

import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipCommand;
import com.fs.starfarer.api.combat.WeaponAPI;
import org.lwjgl.util.vector.Vector2f;

/** Find a weak firing arc. If fuel and clearance permit, cut straight through instead of orbiting. */
final class Moci_ExcelsiorFlank {
    private final Vector2f point = new Vector2f();
    private ShipAPI marked, transit;
    private float nextSurvey, nextPass, deadline, approachX, approachY;
    private float bow, stern;
    private boolean crossed, reversing;
    private int side;

    ShipAPI target() { return transit; }
    boolean active() { return transit != null; }

    void clear() {
        marked = transit = null;
        nextSurvey = nextPass = 0f;
        side = 0;
    }

    void cancel() {
        transit = null;
        crossed = reversing = false;
    }

    int orbitSide(ShipAPI ship, ShipAPI target, float now) {
        if (target == null || target.isFrigate()) return 0;
        if (marked == target && now < nextSurvey) return side;
        nextSurvey = now + .21f;
        marked = target;
        double facing = Math.toRadians(target.getFacing());
        float c = (float) Math.cos(facing), s = (float) Math.sin(facing);
        float r = target.getCollisionRadius() + 265f;
        float dx = ship.getLocation().x - target.getLocation().x;
        float dy = ship.getLocation().y - target.getLocation().y;
        float scale = r / (float) Math.sqrt(Math.max(1f, dx * dx + dy * dy));
        dx *= scale;
        dy *= scale;
        bow = battery(target, dx, dy);
        stern = battery(target, -c * r, -s * r);
        // A left strafe while pointing inward is clockwise around the mark.
        float left = battery(target, .5f * dx + .866f * dy, .5f * dy - .866f * dx);
        float right = battery(target, .5f * dx - .866f * dy, .5f * dy + .866f * dx);
        side = Math.abs(left - right) > 85f ? (left < right ? 1 : -1) : 0;
        return side;
    }

    private float battery(ShipAPI target, float x, float y) {
        point.set(target.getLocation().x + x, target.getLocation().y + y);
        float weight = 0f;
        for (WeaponAPI gun : target.getAllWeapons()) {
            if (gun.isDisabled() || gun.isForceDisabled() || gun.isDecorative() || gun.usesAmmo() && gun.getAmmo() <= 0
                    || gun.getType() == WeaponAPI.WeaponType.SYSTEM || gun.distanceFromArc(point) > 5f) continue;
            float dx = point.x - gun.getLocation().x, dy = point.y - gun.getLocation().y;
            if (dx * dx + dy * dy > gun.getRange() * gun.getRange()) continue;
            var stats = gun.getDerivedStats();
            float threat = Math.max(stats.getDps(), stats.getDamagePerShot() * .6f);
            weight += Math.min(1250f, threat + stats.getEmpPerSecond() * .2f);
        }
        return weight;
    }

    static boolean enough(float seconds, float distance, float radius, float speed, float forward) {
        // Lost distance during spin-up is the area below the acceleration ramp. The
        // engine is not stationary for that entire duration. Keep one second for escape.
        float delta = Math.max(0f, speed - forward);
        float lost = delta * delta * (1f / 980f);
        return seconds > 1.07f + (distance + radius + 118f + lost) / Math.max(1f, speed);
    }

    boolean start(CombatEngineAPI engine, ShipAPI ship, ShipAPI target, Moci_ExcelsiorAttackRun run,
                  Moci_ExcelsiorThreats field, float seconds, float now) {
        if (now < nextPass || target == null || target.isFrigate() || target.isStation() || target.getParentStation() != null
                || target.isShipWithModules() || target.getHullLevel() < .24f || target.getFluxTracker().isOverloadedOrVenting()
                || run.gap < 110f || run.gap > 565f || run.alignment < .91f || ship.getHullLevel() < .47f
                || seconds < 2.75f || field.emitter != null || field.overlap || field.obstacle) return false;
        nextPass = now + .10f;
        // A fresh displacement charge lets the mark jump back in front of us while we
        // cannot fire. Wait for the displacement before committing the fuel.
        var drive = target.getSystem();
        if (drive != null && drive.getSpecAPI() != null && drive.getSpecAPI().getSpecJson() != null
                && drive.getCooldownRemaining() < 1.1f && (drive.getMaxAmmo() <= 0 || !drive.isOutOfAmmo())) {
            String type = drive.getSpecAPI().getSpecJson().optString("type");
            if ("DISPLACER".equals(type) || "TELEPORTER".equals(type)) return false;
        }
        double course = Math.toRadians(ship.getFacing());
        float headingX = (float) Math.cos(course);
        float headingY = (float) Math.sin(course);
        float radius = target.getCollisionRadius();
        float forward = ship.getVelocity().x * headingX + ship.getVelocity().y * headingY;
        float speed = ship.getMutableStats().getMaxSpeed().getModifiedValue() + 58f;
        float away = headingX * target.getVelocity().x + headingY * target.getVelocity().y;
        float sideSpeed = Math.abs(ship.getVelocity().x * headingY - ship.getVelocity().y * headingX);
        if (!enough(seconds - sideSpeed * (1f / 800f), run.distance, radius, speed - away * .40f, forward)) return false;
        double facing = Math.toRadians(target.getFacing());
        float c = (float) Math.cos(facing), s = (float) Math.sin(facing);
        if (headingX * c + headingY * s > -.69f) return false;
        orbitSide(ship, target, now);
        if (bow < 120f || stern > bow * .85f) return false;
        float t = Math.min(1.45f, (run.distance + radius) / (speed * 2.4f));
        float dx = target.getLocation().x + target.getVelocity().x * t - ship.getLocation().x;
        float dy = target.getLocation().y + target.getVelocity().y * t - ship.getLocation().y;
        float distance = (float) Math.sqrt(dx * dx + dy * dy);
        if (distance < 1f) return false;
        float inverse = 1f / distance;
        approachX = dx * inverse;
        approachY = dy * inverse;
        float cross = Math.abs(approachX * headingY - approachY * headingX);
        if (cross > .37f) return false;
        float endX = target.getLocation().x + target.getVelocity().x * t + (radius + 185f) * approachX;
        float endY = target.getLocation().y + target.getVelocity().y * t + (radius + 185f) * approachY;
        if (Math.abs(endX) > engine.getMapWidth() * .5f - 325f || Math.abs(endY) > engine.getMapHeight() * .5f - 325f) return false;
        var fog = engine.getFogOfWar(ship.getOwner());
        point.set(endX, endY);
        var nearby = engine.getShipGrid().getCheckIterator(point, 2200f, 2200f);
        while (nearby.hasNext()) {
            if (!(nearby.next() instanceof ShipAPI wing) || wing == ship || wing == target
                    || wing.isFighter() || wing.isPhased() || wing.isExpired()
                    || fog != null && !fog.isVisible(wing)) continue;
            float x = endX - wing.getLocation().x - wing.getVelocity().x * t;
            float y = endY - wing.getLocation().y - wing.getVelocity().y * t;
            boolean hostile = wing.getOwner() != ship.getOwner() && wing.getOwner() != 100 && wing.isAlive();
            float limit = (hostile ? 385f : 110f) + wing.getCollisionRadius();
            if (x * x + y * y < limit * limit || hostile && x * x + y * y < 800f * 800f
                    && battery(wing, x, y) > 380f) return false;
        }
        transit = target;
        crossed = reversing = false;
        deadline = now + 2.2f;
        nextPass = now + 4f;
        return true;
    }

    /** The ship drives on its engines. No repositioning, invulnerability extension or forced heading. */
    boolean advance(ShipAPI ship, float now, float seconds) {
        if (now >= deadline || !transit.isAlive() || transit.isPhased() || seconds < .35f) {
            cancel();
            return false;
        }
        float dx = transit.getLocation().x - ship.getLocation().x, dy = transit.getLocation().y - ship.getLocation().y;
        float distance = dx * approachX + dy * approachY;
        float radius = transit.getCollisionRadius();
        if (distance < 0f) crossed = true;
        if (crossed && -distance > radius + 94f) {
            brake(ship);
            return true;
        }
        double facing = Math.toRadians(ship.getFacing());
        float x = (float) Math.cos(facing), y = (float) Math.sin(facing);
        float crossTrack = -dx * approachY + dy * approachX;
        float crossSpeed = (ship.getVelocity().y - transit.getVelocity().y * .42f) * approachX
                - (ship.getVelocity().x - transit.getVelocity().x * .42f) * approachY;
        float offset = crossTrack - crossSpeed * .38f;
        if (Math.abs(offset) > 12f) {
            boolean left = offset > 0f;
            ship.blockCommandForOneFrame(left ? ShipCommand.STRAFE_RIGHT : ShipCommand.STRAFE_LEFT);
            ship.giveCommand(left ? ShipCommand.STRAFE_LEFT : ShipCommand.STRAFE_RIGHT, null, 0);
        } else {
            ship.blockCommandForOneFrame(ShipCommand.STRAFE_LEFT);
            ship.blockCommandForOneFrame(ShipCommand.STRAFE_RIGHT);
        }
        float headingError = (float) Math.toDegrees(Math.atan2(x * approachY - y * approachX, x * approachX + y * approachY));
        float w = ship.getAngularVelocity();
        float error = headingError - w * Math.abs(w) * .5f / Math.max(1f, ship.getTurnDeceleration());
        if (Math.abs(error) > 1.5f || Math.abs(w) > 6f) {
            boolean left = error > 0f;
            ship.blockCommandForOneFrame(left ? ShipCommand.TURN_RIGHT : ShipCommand.TURN_LEFT);
            ship.giveCommand(left ? ShipCommand.TURN_LEFT : ShipCommand.TURN_RIGHT, null, 0);
        } else {
            ship.blockCommandForOneFrame(ShipCommand.TURN_LEFT);
            ship.blockCommandForOneFrame(ShipCommand.TURN_RIGHT);
        }
        // Bleed speed before materializing, not after the nose has already swung around.
        float forward = ship.getVelocity().x * approachX + ship.getVelocity().y * approachY;
        float coast = (forward * forward - 100f * 100f) / (2f * Math.max(90f, ship.getDeceleration()));
        if (crossed && forward > 125f && distance + radius + 97f < coast) {
            brake(ship);
        } else {
            ship.blockCommandForOneFrame(ShipCommand.DECELERATE);
            ship.blockCommandForOneFrame(ShipCommand.ACCELERATE_BACKWARDS);
            ship.giveCommand(ShipCommand.ACCELERATE, null, 0);
        }
        return false;
    }

    void leaving(float now) {
        reversing = crossed;
        deadline = now + .55f;
    }

    boolean reverse(ShipAPI ship, float now) {
        if (now >= deadline || !reversing || !transit.isAlive() || transit.isPhased()) {
            cancel();
            return false;
        }
        brake(ship);
        return Moci_ExcelsiorTactics.shouldReverse(ship, transit);
    }

    static void brake(ShipAPI ship) {
        ship.blockCommandForOneFrame(ShipCommand.ACCELERATE);
        ship.blockCommandForOneFrame(ShipCommand.ACCELERATE_BACKWARDS);
        ship.giveCommand(ShipCommand.DECELERATE, null, 0);
    }
}
