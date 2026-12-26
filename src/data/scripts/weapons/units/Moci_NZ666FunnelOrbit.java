package data.scripts.weapons.units;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.CombatEntityAPI;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import java.awt.Color;
import java.util.List;
import org.lwjgl.util.vector.Vector2f;

/** Three inclined attack planes. Only x/y enter native collision and beam targeting. */
final class Moci_NZ666FunnelOrbit {
    private static final float DEG = (float) (Math.PI / 180.0);
    private static final float[] TILT = {48f, -54f, 56f};
    // These offsets keep the 24 projected positions at least .27 radii apart
    // through every quarter-turn. A common precession avoids retracing old stops.
    private static final float[] PHASE = {0f, 27f, 18f};
    private static final float TILE_SIZE = 44f, PARALLAX = .32f;
    static final float CLEARANCE_RADIUS = TILE_SIZE * (1f + PARALLAX) * (29f / 64f);
    private static final float[] QUADRANT = {0f, 180f, 90f, 270f};
    private static final Color FAR = new Color(202, 224, 245);
    private static final Color HALO = new Color(58, 242, 199);
    private static final Color CORE = new Color(202, 255, 246);
    private static final Color GHOST = new Color(163, 226, 233);
    private final Vector2f muzzle = new Vector2f();
    private final Vector2f departure = new Vector2f();
    private int slot;
    private float rotation, firstStrike;
    private float depth, entryDepth, destinationDepth, pitch, turnPitch;
    private float elapsed, inverseDuration, bendX, bendY, lift;
    private float side, projectedLength, bank;
    private int frame;
    boolean surrounding;

    // The 64px tiles start muzzle-up. Select individual cells on the original PNGs,
    // including non-power-of-two texture padding, without touching the hull sprite.
    static final class Atlas {
        private final SpriteAPI[] cells = new SpriteAPI[30];

        Atlas() {
            for (int i = 0; i < cells.length; i++) {
                boolean roll = i >= 24;
                SpriteAPI sprite = Global.getSettings().getSprite("fx",
                        roll ? "moci_nz666_funnel_roll" : "moci_nz666_funnel_pitch");
                float w = sprite.getTexWidth() * (1f / 6f);
                float h = sprite.getTexHeight() * (roll ? 1f : .25f);
                sprite.setTexX(sprite.getTexX() + (i % 6) * w);
                sprite.setTexY(sprite.getTexY() + (roll ? 0 : 3 - i / 6) * h);
                sprite.setTexWidth(w);
                sprite.setTexHeight(h);
                sprite.setNormalBlend();
                cells[i] = sprite;
            }
        }
    }

    void launch(ShipAPI drone, WeaponAPI gun) {
        drone.setDoNotRenderSprite(true);
        // A private vector keeps the physical beam socket attached to the projected
        // barrel, even when two funnels have different pitch on the same frame.
        gun.ensureClonedSpec();
        var spec = gun.getSpec();
        socket(spec.getTurretFireOffsets());
        socket(spec.getHardpointFireOffsets());
        socket(spec.getHiddenFireOffsets());
        depth = pitch = bank = 0f;
        updateProjection();
    }

    private void socket(List<Vector2f> offsets) {
        if (!offsets.isEmpty()) offsets.set(0, muzzle);
    }

    void assign(Moci_NZ666FunnelControl.Sortie sortie, CombatEntityAPI enemy, Vector2f origin, float speedMult) {
        surrounding = enemy instanceof ShipAPI ship && !ship.isFighter();
        if (!surrounding) return;
        slot = sortie.nextPosition(enemy);
        rotation = sortie.rotation;
        Vector2f p = enemy.getLocation();
        float travel = (float) Math.hypot(p.x - origin.x, p.y - origin.y) / (Moci_NZ666Funnel.TRANSIT_SPEED * speedMult);
        // The first four form two opposing pairs, even on a short command. Later
        // groups share a clock so the near side waits briefly for the far side.
        firstStrike = sortie.departure + travel + .46f + .13f * ((slot >> 2) % 3);
    }

    /** Returns z and writes the projected offset. Every third batch fills the opposite gaps. */
    static float project(int slot, int burst, float rotation, float radius, float correction, Vector2f out) {
        int plane = (slot >> 2) % 3;
        float sweep = plane == 1 ? -90f : 90f;
        double angle = (PHASE[plane] + QUADRANT[slot & 3] + (slot >= 12 ? 45f : 0f)
                + sweep * burst + correction) * DEG;
        double yaw = (rotation + 60f * plane + 7f * burst) * DEG;
        double tilt = TILT[plane] * DEG;
        float x = radius * (float) Math.cos(angle);
        float y = radius * (float) Math.sin(angle);
        float projected = y * (float) Math.cos(tilt);
        float c = (float) Math.cos(yaw), s = (float) Math.sin(yaw);
        out.set(c * x - s * projected, s * x + c * projected);
        return y * (float) Math.sin(tilt);
    }

    boolean choose(Moci_NZ666Funnel craft, Moci_NZ666FunnelControl control, float range, float transitSpeed) {
        Vector2f p = craft.drone.getLocation(), goal = craft.goal;
        CombatEntityAPI target = craft.target;
        float size = Moci_NZ666FunnelStop.targetRadius(target);
        float radius = Math.min(.90f * range + .2f * size, .57f * range + .80f * size);
        Vector2f center = target.getLocation();
        for (int attempt = 0; attempt < 12; attempt++) {
            float offset = ((attempt + 1) >> 1) * ((attempt & 1) == 0 ? 11f : -11f);
            float height = project(slot, craft.bursts, rotation, radius, offset, goal);
            goal.translate(center.x, center.y);
            if (!control.stops.allowed(goal, craft.drone, target, range, control.engine)) continue;
            // Lead once. A fresh clearance check on arrival protects a moving target.
            float travel = (float) Math.hypot(goal.x - p.x, goal.y - p.y) * (1.04f / transitSpeed);
            Vector2f v = target.getVelocity();
            goal.translate(v.x * travel, v.y * travel);
            beginLeg(p, goal, height);
            return true;
        }
        return false;
    }

    void beginLeg(Vector2f p, Vector2f to, float height) {
        departure.set(p);
        entryDepth = depth;
        destinationDepth = height;
        float dx = to.x - p.x, dy = to.y - p.y;
        float distance = Math.max(1f, (float) Math.hypot(dx, dy));
        float bend = (slot % 2 == 0 ? .125f : -.125f);
        bendX = -dy * bend;
        bendY = dx * bend;
        lift = Math.copySign(Math.min(155f, distance * .23f), height);
        elapsed = 0f;
        inverseDuration = (Moci_NZ666Funnel.TRANSIT_SPEED * (1f / 1.04f)) / distance;
    }

    boolean fly(Vector2f p, Vector2f to, float dt) {
        elapsed += dt;
        float u = Math.min(1f, elapsed * inverseDuration);
        float arc = 4f * u * (1f - u);
        p.set(departure.x + u * (to.x - departure.x) + bendX * arc,
                departure.y + u * (to.y - departure.y) + bendY * arc);
        depth = entryDepth + u * (destinationDepth - entryDepth) + lift * arc;
        return u >= 1f;
    }

    float settle(float now, float turn, int burst) {
        turnPitch = pitch;
        return surrounding && burst == 0 ? Math.max(turn, Math.min(.62f, firstStrike - now)) : turn;
    }

    void animate(Moci_NZ666Funnel craft, float dt, float oldX, float oldY, float oldDepth) {
        Vector2f p = craft.drone.getLocation();
        if (craft.phase == Moci_NZ666Funnel.Phase.FIRE_HOLD) {
            Vector2f center = craft.target.getLocation();
            float aim = (float) Math.atan2(-depth, Math.hypot(center.x - p.x, center.y - p.y));
            float t = Math.min(1f, craft.age / craft.settleTime);
            pitch = turnPitch + (aim - turnPitch) * (t*t*(3f - 2f*t));
        } else {
            if (craft.phase == Moci_NZ666Funnel.Phase.RETURN || !surrounding) {
                depth *= (float) Math.exp(-dt * 6f);
            }
            float slope = (float) Math.atan2(depth - oldDepth, Math.hypot(p.x - oldX, p.y - oldY));
            pitch += (slope - pitch) * (float) -Math.expm1(-dt * 22f);
            bank = (bank + dt * 18f) % 6f;
        }
        updateProjection();
    }

    float depth() { return depth; }
    float rear() { return projectedLength * (26f / 64f); }

    private void updateProjection() {
        int tilt = Math.round(pitch * (12f / (float) Math.PI));
        frame = tilt == 0 ? 24 + (int) bank : (tilt + 24) % 24;
        side = TILE_SIZE * (1f + PARALLAX * Math.max(-1f, Math.min(1f, depth * .002f)));
        projectedLength = side * (float) Math.cos(tilt * (Math.PI / 12.0));
        muzzle.set(projectedLength * (27f / 64f), 0f);
    }

    void draw(Atlas atlas, ShipAPI drone, float alpha) {
        SpriteAPI body = sprite(atlas, false);
        body.setAngle(drone.getFacing() - 90f);
        body.setAlphaMult(alpha);
        Vector2f p = drone.getLocation();
        body.renderAtCenter(p.x, p.y);
    }

    // Use the engine's radial particles at the actual beam origin, once per pulse.
    void flash(CombatEngineAPI engine, Vector2f point, Vector2f velocity) {
        engine.addSmoothParticle(point, velocity, side * 1.15f, .8f, .18f, HALO);
        engine.addSmoothParticle(point, velocity, side * .44f, 1f, .11f, CORE);
    }

    SpriteAPI sprite(Atlas atlas, boolean trail) {
        SpriteAPI sprite = atlas.cells[frame];
        sprite.setSize(side, side);
        sprite.setCenter(side * .5f, side * .5f);
        sprite.setColor(trail ? GHOST : depth < -70f ? FAR : Color.WHITE);
        return sprite;
    }
}
