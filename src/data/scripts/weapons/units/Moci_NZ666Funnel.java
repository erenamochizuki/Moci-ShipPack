package data.scripts.weapons.units;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.graphics.SpriteAPI;
import org.lwjgl.util.vector.Vector2f;
import org.moci.mechlib.api.FunnelAPI;
import java.util.Random;
import wolf.WolfExhaustRibbon;
import data.shipsystems.scripts.Moci_NZ666Psycommu;
import xi.arsenal.PsychoframeHiNuSupport;

final class Moci_NZ666Funnel {
    static final String HULL = "Moci_NZ_666_funnel";
    static final float TRANSIT_SPEED = 1300f;
    enum Phase { DOCKED, CLEARING, MANEUVER, FIRE_HOLD, RETURN }
    private static final int BASE_BURSTS = 3;
    private static final float BASE_FLIGHT_TIME = 12f;
    private static final float BURST_TIME = .17f;
    private static final float IDLE_FLAME_LENGTH = 4f, FULL_FLAME_LENGTH = 84f;
    final Moci_NZ666FunnelBay bay;
    final int cell;
    final Vector2f dock = new Vector2f();
    final Vector2f goal = new Vector2f();
    final Vector2f firePosition = new Vector2f();
    final Vector2f nozzle = new Vector2f();
    final WolfExhaustRibbon exhaust = new WolfExhaustRibbon();
    float throttle;
    final Moci_PsycommuTrail trail=new Moci_PsycommuTrail();
    boolean hasStop;
    float retry;
    int crossingBurst;
    float recharge, age, lifetime;
    float settleTime, fireAt, entryFacing;
    Moci_NZ666FunnelOrbit orbit;
    int bursts;
    int burstLimit = BASE_BURSTS;
    float flightLimit = BASE_FLIGHT_TIME;
    private final Vector2f lastShotPosition = new Vector2f();
    private boolean hasLastShot, pulseStarted;
    private float pulseStartAge;
    boolean finalApproach;
    Phase phase = Phase.DOCKED;
    ShipAPI drone;
    CombatEntityAPI target;
    WeaponAPI gun;
    Moci_NZ666FunnelControl.Sortie sortie;

    Moci_NZ666Funnel(Moci_NZ666FunnelBay bay, int cell) { this.bay = bay; this.cell = cell; }
    boolean ready() { return phase == Phase.DOCKED && recharge <= 0; }

    void launch(Moci_NZ666FunnelControl control, Moci_NZ666FunnelControl.Sortie order, CombatEntityAPI enemy) {
        ShipAPI owner = control.ship;
        drone = control.engine.createFXDrone(control.droneVariant);
        drone.setOwner(owner.getOwner());
        drone.setAlly(owner.isAlly());
        drone.setDrone(true);
        if (control.nightingale) {
            drone.setCustomData(data.scripts.weapons.wingman.Moci_WingmanSupport.ROOT_MOTHERSHIP_KEY, owner);
        }
        drone.setForceHideFFOverlay(true);
        drone.setCollisionClass(CollisionClass.NONE);
        drone.setLayer(CombatEngineLayers.UNDER_SHIPS_LAYER);
        MutableShipStatsAPI stats = drone.getMutableStats(), source = owner.getMutableStats();
        stats.getEnergyWeaponDamageMult().applyMods(source.getEnergyWeaponDamageMult());
        stats.getDamageToFighters().applyMods(source.getDamageToFighters());
        stats.getDamageToFrigates().applyMods(source.getDamageToFrigates());
        stats.getDamageToDestroyers().applyMods(source.getDamageToDestroyers());
        stats.getDamageToCruisers().applyMods(source.getDamageToCruisers());
        stats.getDamageToCapital().applyMods(source.getDamageToCapital());
        stats.getEnergyWeaponFluxCostMod().modifyMult(HULL, 0);
        stats.getCRLossPerSecondPercent().modifyMult(HULL, 0);
        drone.getLocation().set(dock);
        control.engine.addEntity(drone);
        drone.setShipAI(null);
        FunnelAPI.bindDrone(drone, owner);
        gun = drone.getAllWeapons().get(0);
        gun.setPDAlso(true);
        if (!control.nightingale) {
            if (orbit == null) orbit = new Moci_NZ666FunnelOrbit();
            orbit.launch(drone, gun);
        }
        sortie = order;
        // One launch fixes the attack budget and time limit, including any later target reassignment.
        burstLimit = bay.sortieStats.attackCount(BASE_BURSTS);
        flightLimit = BASE_FLIGHT_TIME * bay.sortieStats.activeTimeMult();
        assign(enemy);
        outboard();
        drone.setFacing(bearing(dock, goal));
        phase = Phase.CLEARING;
        if (!control.engine.isInFastTimeAdvance()) {
            String sound = control.nightingale ? "moci_wpn_bit_launch" : "moci_wpn_nz666_funnel_launch";
            Global.getSoundPlayer().playSound(sound, 1f, 1f, dock, owner.getVelocity());
        }
        lifetime = age = 0;
        finalApproach = false;
        hasLastShot = false;
        trail.reset();
        exhaust.restart();
        throttle = 0;
    }

    private void assign(CombatEntityAPI enemy) {
        target = enemy;
        bursts = 0;
        if (orbit != null) orbit.assign(sortie, enemy, bay.cover.getShip().getLocation(), bay.sortieStats.moveSpeedMult());
        crossingBurst = enemy instanceof ShipAPI hull && !hull.isFighter() ? sortie.variation.nextInt(burstLimit) : -1;
        beginManeuver();
    }

    private void stopToFire(float facing, CombatEngineAPI engine) {
        phase = Phase.FIRE_HOLD;
        pulseStarted = false;
        age = 0;
        firePosition.set(drone.getLocation());
        entryFacing = facing;
        settleTime = .07f + .05f*sortie.variation.nextFloat();
        fireAt = orbit == null ? settleTime : orbit.settle(engine.getTotalElapsedTime(false), settleTime, bursts);
    }

    private void beginManeuver() {
        phase = Phase.MANEUVER;
        hasStop = false;
        age = retry = 0;
    }

    private boolean chooseStop(Moci_NZ666FunnelControl control, float transitSpeed) {
        Random random = sortie.variation;
        float range = gun.getRange();
        if (orbit != null && orbit.surrounding && orbit.choose(this, control, range, transitSpeed)) return true;
        // Fighters, missiles and obstructed formations keep free, individually checked stops.
        float extent = range + Moci_NZ666FunnelStop.targetRadius(target);
        Vector2f center = target.getLocation();
        Vector2f position = drone.getLocation();
        double across = Math.atan2(center.y-position.y,center.x-position.x);
        // One change of position per attack favours a point beyond the hull. Other stops use the full circle.
        double spread = Math.atan2(target.getCollisionRadius()*.4f,Math.max(1f,extent));
        for (int i=0; i<24; i++) {
            double angle = bursts==crossingBurst && i<12
                    ? across+(2*random.nextDouble()-1)*spread : random.nextDouble()*Math.PI*2;
            float distance = extent*(float)Math.sqrt(random.nextFloat());
            goal.set(center.x+distance*(float)Math.cos(angle),center.y+distance*(float)Math.sin(angle));
            if (!control.stops.allowed(goal,drone,target,range,control.engine)) continue;
            // Lead a moving target once at departure. The world-space destination stays fixed throughout the leg.
            float travel = (float)Math.hypot(goal.x-position.x,goal.y-position.y)/transitSpeed;
            Vector2f velocity = target.getVelocity();
            goal.translate(velocity.x*travel,velocity.y*travel);
            if (hasLastShot && org.lazywizard.lazylib.MathUtils.getDistanceSquared(goal, lastShotPosition) < 170f*170f) continue;
            if (orbit != null && orbit.surrounding) orbit.beginLeg(position, goal, 0f);
            return true;
        }
        return false;
    }

    private void nextTargetOrReturn(CombatEntityAPI next) {
        if (next == null) { phase = Phase.RETURN; return; }
        assign(next);
        lifetime = 0;
    }

    private void outboard() {
        Vector2f center = bay.cover.getShip().getLocation();
        float dx = dock.x - center.x, dy = dock.y - center.y;
        float scale = 95 / Math.max(1, (float)Math.hypot(dx, dy));
        goal.set(dock.x + dx * scale, dock.y + dy * scale);
    }

    void remove(CombatEngineAPI engine) {
        if (drone != null) {
            FunnelAPI.unbindDrone(drone);
            if (engine.isEntityInPlay(drone)) engine.removeEntity(drone);
        }
        drone = null;
        target = null;
        gun = null;
        sortie = null;
        phase = Phase.DOCKED;
        trail.reset();
        exhaust.restart();
        recharge = 3f;
    }

    void advance(float dt, Moci_NZ666FunnelControl control) {
        if (phase == Phase.DOCKED) {
            if (bay.online()) {
                float rate = Moci_NZ666Psycommu.cycleRate(control.ship) * (control.nightingale ? 2f : 1f);
                recharge = Math.max(0, recharge - dt * rate * bay.sortieStats.rechargeRateMult());
            }
            return;
        }
        if (!bay.live || !drone.isAlive() || !control.engine.isEntityInPlay(drone)) {
            remove(control.engine);
            return;
        }
        lifetime += dt;
        age += dt;
        boolean canAttack = lifetime <= flightLimit && control.hostile(target);
        if (phase == Phase.FIRE_HOLD && (!canAttack
                || !control.stops.allowed(firePosition,drone,target,gun.getRange(),control.engine))) {
            gun.stopFiring();
            beginManeuver();
        }
        if (phase != Phase.RETURN && !canAttack) {
            CombatEntityAPI next = lifetime <= flightLimit ? sortie.replacement(control) : null;
            if (next == null) phase = Phase.RETURN;
            else { boolean clearing = phase == Phase.CLEARING; assign(next); if (clearing) phase = Phase.CLEARING; }
        }
        Vector2f p = drone.getLocation();
        float oldX = p.x, oldY = p.y, facing = drone.getFacing();
        float oldDepth = orbit == null ? 0f : orbit.depth();
        // These drones move by script, so the mother's psychoframe bonus must scale their world displacement.
        float speedMult = bay.sortieStats.moveSpeedMult()
                * (control.nightingale ? PsychoframeHiNuSupport.movementMult(control.ship) : 1f);
        float travelStep = dt * speedMult;
        boolean firing = false;
        switch (phase) {
            case CLEARING -> {
                outboard();
                facing = bearing(p, goal);
                if (move(p, goal, 1050*travelStep) || age >= .22f) { beginManeuver(); }
            }
            case MANEUVER -> {
                if (!hasStop && (retry-=dt)<=0) {
                    hasStop=chooseStop(control, TRANSIT_SPEED * speedMult);
                    retry=.10f;
                }
                float step = TRANSIT_SPEED*travelStep;
                if (hasStop) {
                    if (orbit != null && orbit.surrounding) {
                        boolean arrived = orbit.fly(p, goal, travelStep);
                        if (p.x != oldX || p.y != oldY)
                            facing = (float) Math.toDegrees(Math.atan2(p.y - oldY, p.x - oldX));
                        if (!arrived) break;
                    } else {
                        if (p.x != goal.x || p.y != goal.y) facing = bearing(p, goal);
                        float dx = goal.x - p.x, dy = goal.y - p.y;
                        if (dx*dx + dy*dy > step*step) {
                            move(p, goal, step);
                            break;
                        }
                    }
                    if (control.stops.allowed(goal,drone,target,gun.getRange(),control.engine)) {
                        p.set(goal);
                        stopToFire(facing, control.engine);
                        break;
                    }
                    beginManeuver();
                }
                // A blocked destination is flown through at cruise speed; only a legal stop can end a leg.
                double heading=Math.toRadians(facing);
                p.translate(step*(float)Math.cos(heading),step*(float)Math.sin(heading));
            }
            case FIRE_HOLD -> {
                // Pin the emitter in world space. Only its aim tracks a moving target during a pulse.
                p.set(firePosition);
                float turn = Math.min(1,age/settleTime);
                facing = entryFacing+(float)Math.IEEEremainder(bearing(p,target.getLocation())-entryFacing,360)
                        *turn*turn*(3-2*turn);
                boolean complete;
                if (!pulseStarted) {
                    for (BeamAPI beam : gun.getBeams()) if (beam.getBrightness() > .001f) {
                        pulseStarted = true;
                        if (control.nightingale) {
                            hasLastShot = true;
                            pulseStartAge = age;
                            lastShotPosition.set(firePosition);
                        } else if (!control.engine.isInFastTimeAdvance() && control.engine.isAwareOf(0, drone)) {
                            orbit.flash(control.engine, beam.getFrom(), drone.getVelocity());
                        }
                        break;
                    }
                }
                if (control.nightingale) {
                    firing = age >= settleTime && (!pulseStarted || !gun.isBurstBeam() && age < pulseStartAge+BURST_TIME);
                    complete = pulseStarted && !firing;
                } else {
                    firing = age >= fireAt && age < fireAt+BURST_TIME;
                    complete = age >= fireAt+BURST_TIME+.10f;
                }
                if (complete
                        && !gun.isFiring() && gun.getChargeLevel() <= .001f) {
                    if (pulseStarted && ++bursts >= burstLimit) nextTargetOrReturn(sortie.overflow(control));
                    else beginManeuver();
                }
            }
            case RETURN -> {
                outboard();
                if (finalApproach) goal.set(dock);
                facing = bearing(p, goal);
                float returnStep = (finalApproach ? 850 : TRANSIT_SPEED) * travelStep;
                if (speedMult < 1f) {
                    // A slowing effect must not leave a returning unit permanently behind a moving carrier.
                    returnStep = Math.max(returnStep, (control.ship.getVelocity().length() + 60f) * dt);
                }
                if (move(p, goal, returnStep)) {
                    if (finalApproach) { remove(control.engine); return; }
                    finalApproach = true;
                }
            }
            default -> { }
        }
        if (orbit != null) orbit.animate(this, dt, oldX, oldY, oldDepth);
        boolean under = phase == Phase.CLEARING || phase == Phase.RETURN && finalApproach
                || orbit != null && orbit.depth() < -10f;
        drone.setLayer(under ? CombatEngineLayers.UNDER_SHIPS_LAYER : CombatEngineLayers.ABOVE_SHIPS_LAYER);
        drone.getVelocity().set(0, 0);
        drone.setAngularVelocity(0);
        drone.setFacing(facing);
        // FX drones move by scripted displacement; their native velocity stays zero.
        float speed = (float)Math.hypot(p.x-oldX,p.y-oldY)/dt;
        float speedFraction = Math.min(1,speed/TRANSIT_SPEED);
        throttle += (speedFraction-throttle)*(float)-Math.expm1(-dt/(speedFraction>throttle?.035f:.055f));
        double axis = Math.toRadians(facing);
        float rear = orbit == null ? 16f : orbit.rear();
        nozzle.set(p.x-rear*(float)Math.cos(axis),p.y-rear*(float)Math.sin(axis));
        exhaust.sampleWorld(nozzle,facing+180,dt,.32f+.68f*throttle,.14f*throttle);
        drone.getMutableStats().getEnergyRoFMult().modifyMult(Moci_NZ666Psycommu.ID,
                Moci_NZ666Psycommu.cycleRate(control.ship));
        gun.setCurrAngle(facing);
        if (orbit != null && !gun.getBeams().isEmpty()) gun.updateBeamFromPoints();
        if (firing) { drone.setShipTarget(target instanceof ShipAPI hull ? hull : null); gun.setForceFireOneFrame(true); }
        else gun.setForceNoFireOneFrame(true);
        // Sample actual world travel at fixed time intervals, including slow simulation frames.
        trail.sample(dt,oldX,oldY,p,facing,under);
    }

    void drawExhaust(SpriteAPI texture) {
        float length = IDLE_FLAME_LENGTH+(FULL_FLAME_LENGTH-IDLE_FLAME_LENGTH)*throttle;
        exhaust.drawShortWorld(drone,texture,nozzle,drone.getFacing()+180,.46f+.12f*throttle,length);
    }

    void drawTrail(SpriteAPI sprite, boolean under) {
        if (drone!=null) trail.draw(sprite,drone.getLocation(),under);
    }
    static float bearing(Vector2f from, Vector2f to) {
        return (float)Math.toDegrees(Math.atan2(to.y-from.y,to.x-from.x));
    }
    private static boolean move(Vector2f p, Vector2f to, float limit) {
        float dx = to.x-p.x, dy = to.y-p.y, length = (float)Math.hypot(dx, dy);
        if (length <= limit) { p.set(to); return true; }
        p.translate(dx*limit/length, dy*limit/length);
        return false;
    }
}
