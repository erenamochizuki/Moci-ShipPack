package data.shipsystems.scripts.travel;

import com.fs.starfarer.api.combat.*;
import java.awt.Color;
import java.util.EnumSet;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

final class Moci_YamatoArrivalPass extends BaseCombatLayeredRenderingPlugin {
    static final float BOW = 361f, STERN = -285f, PRELUDE = .98f;
    private static final float DRIVE_END = 1.85f, BURST_SPEED = 600f;
    private static final String SPEED = "moci_yamato_arrival_speed";
    private record Visibility(float alpha, boolean phased) {}

    final ShipAPI ship;
    private final CombatEngineAPI engine;
    private final Map<ShipAPI, Visibility> hidden = new IdentityHashMap<>();
    final float bearing, x, y, exitX, exitY;
    final int seed = ThreadLocalRandom.current().nextInt();
    private final Moci_YamatoArrivalVisuals visuals;
    float age;
    boolean driving = true;
    private boolean cancelled;

    Moci_YamatoArrivalPass(ShipAPI ship, CombatEngineAPI engine) {
        this.ship = ship;
        this.engine = engine;
        bearing = ship.getFacing();
        double radians = Math.toRadians(bearing);
        x = (float) Math.cos(radians);
        y = (float) Math.sin(radians);
        float distance = arrivalDistance();
        if (distance > 0f) {
            for (float d = distance; d > 0f; d -= 45f) {
                float dx = x * d, dy = y * d;
                if (clearExit(ship.getLocation().x + dx, ship.getLocation().y + dy)) {
                    for (ShipAPI module : ship.getChildModulesCopy()) module.getLocation().translate(dx, dy);
                    ship.getLocation().translate(dx, dy);
                    break;
                }
            }
        }
        exitX = ship.getLocation().x + BOW * x;
        exitY = ship.getLocation().y + BOW * y;
        hide(ship);
        for (ShipAPI module : ship.getChildModulesCopy()) hide(module);
        ship.getVelocity().set(0, 0);
        visuals = new Moci_YamatoArrivalVisuals(this);
    }

    private float arrivalDistance() {
        if (engine.isSimulation() || engine.getContext() == null) return 0f;
        float fraction = engine.getTotalElapsedTime(false) < .1f ? .25f : .5f;
        float speed = Math.min(BURST_SPEED, ship.getMaxSpeedWithoutBoost() + 400f);
        return Math.min(engine.getMapHeight() * fraction, speed * engine.getContext().getInitialDeploymentBurnDuration());
    }

    private boolean overlaps(CombatEntityAPI other, float px, float py) {
        if (other == ship || other.getCollisionClass() == CollisionClass.NONE) return false;
        if (other instanceof ShipAPI module && module.getParentStation() == ship) return false;
        float dx = px - other.getLocation().x, dy = py - other.getLocation().y;
        float radius = ship.getCollisionRadius() + other.getCollisionRadius() + 50f;
        return dx * dx + dy * dy < radius * radius;
    }

    private boolean clearExit(float px, float py) {
        if (Math.abs(px) > engine.getMapWidth() * .5f - 180f || Math.abs(py) > engine.getMapHeight() * .5f - 180f) return false;
        for (ShipAPI other : engine.getShips()) if (overlaps(other, px, py)) return false;
        for (CombatEntityAPI rock : engine.getAsteroids()) if (overlaps(rock, px, py)) return false;
        return true;
    }

    private void hide(ShipAPI part) {
        hidden.put(part, new Visibility(part.getExtraAlphaMult2(), part.isPhased()));
        part.setPhased(true);
        part.setExtraAlphaMult2(0f);
    }

    private void reveal() {
        hidden.forEach((part, old) -> {
            part.setExtraAlphaMult2(old.alpha());
            part.setPhased(old.phased());
        });
        hidden.clear();
    }

    void cancel() {
        cancelled = true;
        driving = false;
        reveal();
        ship.getMutableStats().getMaxSpeed().unmodify(SPEED);
    }

    float exitPlane() {
        return (exitX - ship.getLocation().x) * x + (exitY - ship.getLocation().y) * y;
    }

    static float ease(float value, float start, float finish) {
        float u = Math.min(1f, Math.max(0f, (value - start) / (finish - start)));
        return u * u * (3f - 2f * u);
    }

    @Override
    public void advance(float amount) {
        if (isExpired()) { cancel(); return; }
        if (engine.isPaused() || amount <= 0f) return;
        if (ship.isRetreating()) { cancel(); return; }
        entity.getLocation().set(ship.getLocation());
        age += amount;
        visuals.invalidate();
        if (!driving) return;
        float revealAge = age - PRELUDE;
        if (revealAge >= DRIVE_END) {
            reveal();
            driving = false;
            ship.getMutableStats().getMaxSpeed().unmodify(SPEED);
            if (ship.getTravelDrive() != null && ship.getTravelDrive().isActive()) {
                ship.turnOffTravelDrive();
                ship.getTravelDrive().deactivate();
            }
            return;
        }
        ship.setFacing(bearing);
        ship.setAngularVelocity(0);
        ship.blockCommandForOneFrame(ShipCommand.USE_SYSTEM);
        ship.setHoldFireOneFrame(true);
        float speed = 0f, brightness = 0f;
        if (revealAge >= 0f) {
            if (!hidden.isEmpty()) reveal();
            float cruise = ship.getMutableStats().getMaxSpeed().getBaseValue();
            float boost = Math.max(0f, BURST_SPEED - cruise) * (1f - ease(revealAge, 1.26f, DRIVE_END));
            ship.getMutableStats().getMaxSpeed().modifyFlat(SPEED, boost);
            speed = cruise + boost;
            brightness = ease(STERN - exitPlane(), 0, 80f);
        }
        ship.getVelocity().set(x * speed, y * speed);
        if (brightness < 1f) {
            ShipEngineControllerAPI engines = ship.getEngineController();
            int value = Math.round(255f * brightness);
            Color flame = new Color(value * 3 / 4, value * 9 / 10, value, value);
            float blend = ease(1f - brightness, 0, .72f);
            engines.fadeToOtherColor(SPEED, flame, flame, blend, blend);
            for (var nozzle : engines.getShipEngines()) {
                if (!nozzle.isDisabled()) engines.setFlameLevel(nozzle.getEngineSlot(), brightness);
            }
        }
    }

    @Override
    public boolean isExpired() {
        return cancelled || !ship.isAlive() || !engine.isEntityInPlay(ship) || age > PRELUDE + Moci_YamatoArrivalFrost.END_TIME;
    }

    @Override
    public void cleanup() {
        cancel();
        ship.removeCustomData(Moci_YamatoArrival.CURRENT);
        visuals.cleanup();
    }

    @Override public float getRenderRadius() { return 1900f; }
    @Override public EnumSet<CombatEngineLayers> getActiveLayers() {
        return EnumSet.of(CombatEngineLayers.ASTEROIDS_LAYER, CombatEngineLayers.ABOVE_SHIPS_AND_MISSILES_LAYER,
                CombatEngineLayers.ABOVE_PARTICLES_LOWER);
    }

    @Override public void render(CombatEngineLayers layer, ViewportAPI view) {
        if (!isExpired() && (ship == engine.getPlayerShip() || engine.isAwareOf(0, ship))) visuals.render(layer, view);
    }
}
