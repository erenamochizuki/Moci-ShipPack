package data.scripts.weapons.render;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.graphics.SpriteAPI;
import org.magiclib.util.MagicRender;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.input.InputEventAPI;
import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import org.boxutil.manager.CombatRenderingManager;
import org.boxutil.units.standard.attribute.NodeData;
import org.boxutil.units.standard.entity.SegmentEntity;
import org.lwjgl.util.vector.Vector2f;
import com.fs.starfarer.api.util.Misc;
import com.fs.starfarer.api.combat.listeners.DamageDealtModifier;
import org.lazywizard.lazylib.VectorUtils;
import org.lazywizard.lazylib.CollisionUtils;
import org.lazywizard.lazylib.MathUtils;

/** Three straight pulses following the native shots from one turret. */
public final class Moci_YamatoPositronVolley extends BaseEveryFrameCombatPlugin implements DamageDealtModifier {
    private static final int BARRELS = 3, SAMPLES = 105;
    private static final float BORE = 4f; // Measured on the 1:1 turret sprite.
    private static final float HEAD_LENGTH = 7.75f*BORE;
    private static final float TAIL_FADE_LENGTH = 140f;
    private static final Color BLUE = new Color(55, 143, 255);
    private static final Color ICE = new Color(223, 244, 255);
    private final WeaponAPI gun;
    private final CombatEngineAPI engine;
    private final BarrelPose barrelPose;
    private final Vector2f[] launchPoints = new Vector2f[BARRELS];
    private final SpriteAPI[] barrelHighlights = new SpriteAPI[BARRELS];
    private final SpriteAPI[] lipReflections = new SpriteAPI[BARRELS];
    private final SpriteAPI[] muzzleGlows = new SpriteAPI[BARRELS];

    // Let the same native renderBarrel pass that draws the weapon report the pivot
    // of each sprite slice. This BoxUtil sprite records geometry without drawing.
    public static final class BarrelPose extends org.boxutil.units.standard.misc.AtlasSprite {
        private final Vector2f[] ports = new Vector2f[BARRELS];
        private final float[] lipDistance = new float[BARRELS];
        private final float[] lateral = new float[BARRELS];
        private float axisX, axisY;

        public BarrelPose(WeaponAPI weapon) {
            super(0, 1, 1, 1, 1, 0, 0, .5f, .5f, 0);
            var offsets = weapon.getSlot().isHardpoint() ? weapon.getSpec().getHardpointFireOffsets()
                    : weapon.getSpec().getTurretFireOffsets();
            for (int i=0; i<BARRELS; i++) {
                lateral[i] = offsets.get(i).y;
                ports[i] = new Vector2f();
            }
            sample(weapon);
        }

        public Vector2f muzzle(int barrel) {
            return new Vector2f(ports[barrel]);
        }

        public void sample(WeaponAPI weapon) {
            SpriteAPI sprite = weapon.getBarrelSpriteAPI();
            double angle = Math.toRadians(weapon.getCurrAngle());
            axisX = (float)Math.cos(angle);
            axisY = (float)Math.sin(angle);
            for (int i=0; i<BARRELS; i++) {
                ports[i].set(weapon.getFirePoint(i));
                lipDistance[i] = (ports[i].x-weapon.getLocation().x)*axisX + (ports[i].y-weapon.getLocation().y)*axisY;
            }
            if (sprite == null) return;
            setSize(sprite.getWidth(), sprite.getHeight());
            setCenter(sprite.getCenterX(), sprite.getHeight()*.5f);
            weapon.renderBarrel(this, weapon.getLocation(), 1f);
        }

        @Override public void renderRegionAtCenter(float x, float y, float u, float v, float w, float h) {
            // The visible muzzle lips occupy the leading edge of the 44 x 102 barrel art.
            float forward = getHeight() - getCenterY();
            for (int i=0; i<BARRELS; i++) {
                float across = lateral[i];
                float portU = (getCenterX()-across)/getWidth();
                if (portU >= u && portU < u+w) {
                    lipDistance[i] = forward;
                    ports[i].set(x+axisX*forward-axisY*across, y+axisY*forward+axisX*across);
                }
            }
        }
    }

    public Vector2f getLaunchPoint(int barrel) {
        return launchPoints[barrel];
    }

    private Vector2f getMuzzle(int barrel) {
        return barrelPose.ports[barrel];
    }
    private final Vector2f origin;
    private final float angle, ax, ay;
    private final Vector2f launchVelocity;
    private final float driftAlong, driftAcross;
    private final List<List<PathPoint>> paths = new ArrayList<>(BARRELS);
    private final DamagingProjectileAPI[] rounds = new DamagingProjectileAPI[BARRELS];
    private final float[] speed = new float[BARRELS];
    private final SegmentEntity[] cores = new SegmentEntity[BARRELS];
    private final SegmentEntity[] halos = new SegmentEntity[BARRELS];
    private final Vector2f viewCenter = new Vector2f();
    private final boolean[] culled = new boolean[BARRELS];
    private final Vector2f[] contacts = new Vector2f[BARRELS];
    private final CombatEntityAPI[] struck = new CombatEntityAPI[BARRELS];
    private final Vector2f[] rangeEnds = new Vector2f[BARRELS];
    private final float[] stoppedAt = new float[BARRELS], stoppedDistance = new float[BARRELS];
    private final Penetration[] burns = new Penetration[BARRELS];
    private final Vector2f[] incident = new Vector2f[BARRELS];
    private final float[] lostAt = new float[BARRELS];
    private final float[] drainedAt = new float[BARRELS];
    private final float reach;
    private final boolean[] shieldHits = new boolean[BARRELS];
    private final float[] nextImpact = new float[BARRELS];
    private int emitted;
    private float age;
    private boolean finished, scattered;

    // Per-pass samples in the fixed launch frame. Only the head deposits new samples.
    private record PathPoint(float distance, float worldX, float lane) {}
    private static final String ENTRY_DAMAGE = "moci_yamato_positron_entry";

    public Moci_YamatoPositronVolley(CombatEngineAPI engine, WeaponAPI gun, BarrelPose beforeRecoil) {
        this.engine = engine;
        this.gun = gun;
        // Capture all bonuses before a later ammo switch changes the weapon spec.
        reach = gun.getRange();
        barrelPose = new BarrelPose(gun);
        launchVelocity = new Vector2f(gun.getShip().getVelocity());
        angle = gun.getCurrAngle();
        ax = (float)Math.cos(Math.toRadians(angle));
        ay = (float)Math.sin(Math.toRadians(angle));
        // The native trigger kicks its first barrel before onFire is called.
        // Reproject the pre-kick depth at the current ship position and turret angle.
        for (int i=0; i<BARRELS; i++) {
            if (beforeRecoil == null) {
                launchPoints[i] = new Vector2f(gun.getFirePoint(i));
            } else {
                float depth = beforeRecoil.lipDistance[i], lane = beforeRecoil.lateral[i];
                Vector2f pivot = gun.getLocation();
                launchPoints[i] = new Vector2f(pivot.x+ax*depth-ay*lane, pivot.y+ay*depth+ax*lane);
            }
        }
        origin = new Vector2f(launchPoints[1]);
        driftAlong = launchVelocity.x*ax + launchVelocity.y*ay;
        driftAcross = launchVelocity.y*ax - launchVelocity.x*ay;
        for (int i=0; i<BARRELS; i++) paths.add(new ArrayList<>());
        gun.getShip().addListener(this);
        engine.addPlugin(this);
    }

    public boolean accepts(int barrel) {
        return !finished && age < .22f && rounds[barrel] == null;
    }

    public void attach(int barrel, DamagingProjectileAPI shot) {
        rounds[barrel] = shot;
        speed[barrel] = shot.getMoveSpeed();
        halos[barrel] = ribbon(new Color(53, 111, 228), new Color(77, 148, 220), true);
        cores[barrel] = ribbon(new Color(153, 200, 243), Color.WHITE, false);
        Vector2f launch = shot.getSpawnLocation();
        paths.get(barrel).add(pathPoint(along(launch), across(launch)));
        muzzleGlows[barrel] = Global.getSettings().getSprite("systemMap", "radar_entity");
        barrelHighlights[barrel] = Global.getSettings().getSprite("systemMap", "radar_entity");
        lipReflections[barrel] = Global.getSettings().getSprite("systemMap", "radar_entity");
        emitted++;
        lightMuzzle(barrel, 1f);
        drawStrand(barrel);
    }

    private SegmentEntity ribbon(Color fringe, Color core, boolean halo) {
        SegmentEntity strip = new SegmentEntity();
        // The stock smooth fringe has the same transverse profile in every texture column.
        // Its contour stays steady when the growing strip changes its UV coordinates.
        strip.getMaterialData().setDiffuse(Global.getSettings().getSprite(halo
                ? "graphics/fx/beamfringeb.png" : "graphics/fx/beam_laser_fringe.png"));
        strip.getMaterialData().setEmissive(Global.getSettings().getSprite(halo
                ? "graphics/fx/beamfringeb.png" : "graphics/fx/beam_laser_core.png"));
        strip.setAdditiveBlend();
        strip.setLayer(CombatEngineLayers.ABOVE_SHIPS_AND_MISSILES_LAYER);
        strip.setTexturePixels(halo ? 184f : 256f);
        if (halo) strip.setTextureSpeed(0f);
        strip.setInterpolation((short) 5);
        strip.setLocation(origin);
        strip.setFacingScale(angle, 1f, 1f);
        List<Vector2f> points = new ArrayList<>(SAMPLES);
        for (int i = 0; i < SAMPLES; i++) points.add(new Vector2f(i, 0f));
        strip.initLineStrip(points, fringe, core, 0f, false);
        strip.setGlobalTimer(0f, 10f, .05f);
        CombatRenderingManager.addEntity(strip);
        return strip;
    }

    private static float ease(float lo, float hi, float x) {
        float t = Math.max(0f, Math.min(1f, (x-lo)/(hi-lo)));
        return t*t*t*(t*(6f*t-15f)+10f);
    }

    private float along(Vector2f p) { return (p.x-origin.x)*ax + (p.y-origin.y)*ay; }
    private float across(Vector2f p) { return (p.y-origin.y)*ax - (p.x-origin.x)*ay; }

    // initLineStrip shares each interior endpoint between its two adjoining segments.
    private static NodeData node(SegmentEntity strip, int i) {
        return strip.getNodes().get(i == 0 ? 0 : 2*i-1);
    }
    private static void submit(SegmentEntity strip) {
        // Give BoxUtil matching Bezier handles on both sides of each join.
        for (int i = 0; i < SAMPLES; i++) {
            NodeData before = node(strip, Math.max(0, i - 1));
            NodeData here = node(strip, i);
            NodeData after = node(strip, Math.min(SAMPLES - 1, i + 1));
            float[] a = before.getState(), b = here.getState(), c = after.getState();
            float slope = (c[1] - a[1]) / Math.max(.001f, c[0] - a[0]);
            float left = (a[0] - b[0]) / 3f;
            float right = (c[0] - b[0]) / 3f;
            here.setTangentLeft(left, left*slope);
            here.setTangentRight(right, right*slope);
        }
        strip.setNodeRefreshIndex(0);
        strip.setNodeRefreshAllFromCurrentIndex();
        strip.submitNodes();
    }

    // The native collision head may stop at a target or start fading at maximum range.
    // The emission clock remains independent, so neither event cuts the tail off early.
    private float tailDistance(int barrel, float front) {
        float length = rounds[barrel].getProjectileSpec().getLength();
        if (stoppedAt[barrel] > 0f) {
            // The tail keeps its incoming speed while the hull crosses the ray.
            return Math.max(0f, stoppedDistance[barrel] - length) + (age - stoppedAt[barrel])*speed[barrel];
        }
        return Math.max(0f, front - Math.max(0f, length));
    }

    private void anchor(int barrel, CombatEntityAPI target, Vector2f point, boolean shield) {
        if (contacts[barrel] != null) return;
        Vector2f start = rounds[barrel].getSpawnLocation();
        Vector2f direction = Vector2f.sub(point, start, null);
        if (direction.lengthSquared() < .001f) direction.set(ax, ay);
        direction.normalise();
        incident[barrel] = direction;
        struck[barrel] = target;
        shieldHits[barrel] = shield;
        Vector2f surface = currentSurface(barrel);
        if (surface != null) point = surface;
        contacts[barrel] = new Vector2f(point);
        stoppedAt[barrel] = age;
        stoppedDistance[barrel] = along(point);
        append(paths.get(barrel), pathPoint(stoppedDistance[barrel], across(point)));
        if (cores[barrel] != null) drawStrand(barrel);
        impact(point, target, shield, true);
        nextImpact[barrel] = age + .15f;
    }

    private Vector2f tip(int barrel) {
        if (contacts[barrel] != null) return contacts[barrel];
        if (rangeEnds[barrel] != null) return rangeEnds[barrel];
        return rounds[barrel].getLocation();
    }

    // Transverse radius of the front half of an ellipse.
    private static float roundCap(float back, float depth) {
        float u = Math.max(0f, Math.min(1f, back/depth));
        return (float)Math.sqrt(u*(2f-u));
    }

    private static float samplePosition(float rear, float front, int index) {
        // Resolve the short change in brightness at the lip even at full pulse length.
        // Keep the original fine spacing at the nose.
        final int rootIntervals = 10;
        float rootLength = Math.min(6f*BORE, (front-rear)*.2f);
        if (index <= rootIntervals) return rear + rootLength*index/rootIntervals;
        float remaining = (SAMPLES-1-index)/(float)(SAMPLES-1-rootIntervals);
        return front - (front-rear-rootLength)*remaining*remaining;
    }

    private static float mix(float a, float b, float t) {
        return a + (b-a)*t;
    }

    private PathPoint pathPoint(float x, float lane) {
        return new PathPoint(x, x+driftAlong*age, lane+driftAcross*age);
    }

    private static void append(List<PathPoint> path, PathPoint p) {
        if (path.isEmpty() || p.distance > path.get(path.size()-1).distance) path.add(p);
    }

    private static float between(PathPoint a, PathPoint b, float x) {
        if (b.distance <= a.distance) return 0f;
        return Math.max(0f, Math.min(1f, (x-a.distance)/(b.distance-a.distance)));
    }

    private static float tailLight(float x, float rear, float released) {
        return mix(1f, ease(0f, TAIL_FADE_LENGTH, x-rear), released);
    }

    private void lightMuzzle(int barrel, float feed) {
        if (!engine.getViewport().isNearViewport(getMuzzle(barrel), 100f)) return;
        float flash = 1f-ease(0f, .115f, age);
        float facing = gun.getCurrAngle();
        Vector2f glow = getMuzzle(barrel);
        Vector2f size = new Vector2f(3.2f*BORE + 34f*flash, 2.9f*BORE + 30f*flash);
        Color color = new Color(108, 179, 255, Math.round((153f + 53f*flash)*feed));
        // The exposed tube is 17 units long at rest and shortens as it recoils into the housing.
        // The housing starts at row 17 of the 102-pixel barrel assembly.
        float housingFront = gun.getBarrelSpriteAPI() == null ? 34f : gun.getBarrelSpriteAPI().getHeight()*.5f-17f;
        float exposed = Math.max(0f, barrelPose.lipDistance[barrel]-housingFront);
        if (exposed > 0f) {
            Vector2f onTube = MathUtils.getPointOnCircumference(glow, exposed*.34f, facing+180f);
            MagicRender.singleframe(barrelHighlights[barrel], onTube,
                    new Vector2f(1.75f*exposed, 1.6f*BORE), facing,
                    new Color(97, 168, 255, Math.round((173f+39f*flash)*feed)), true,
                    CombatEngineLayers.ABOVE_SHIPS_AND_MISSILES_LAYER);
        }
        MagicRender.singleframe(muzzleGlows[barrel], new Vector2f(glow), size, facing, color, true,
                CombatEngineLayers.ABOVE_SHIPS_AND_MISSILES_LAYER);
        // The soft face overlaps the lip on both sides and meets the full-width white core.
        MagicRender.singleframe(lipReflections[barrel], new Vector2f(glow),
                new Vector2f(2.5f*BORE, 1.8f*BORE), facing,
                new Color(205, 232, 255, Math.round(205f*feed)), true,
                CombatEngineLayers.ABOVE_SHIPS_AND_MISSILES_LAYER);
    }

    private Vector2f contactPoint(int barrel, CombatEntityAPI target) {
        DamagingProjectileAPI shot = rounds[barrel];
        Vector2f start = shot.getSpawnLocation();
        float reach = along(target.getLocation()) + target.getCollisionRadius() * 2f + 20f;
        Vector2f end = new Vector2f(start.x + ax*reach, start.y + ay*reach);
        ShieldAPI shield = target.getShield();
        if (shield != null && shield.isOn()) {
            Vector2f hit = Misc.intersectSegmentAndCircle(start, end, shield.getLocation(), shield.getRadius());
            if (hit != null && shield.isWithinArc(hit)) {
                shieldHits[barrel] = true;
                return hit;
            }
        }
        if (target.getExactBounds() != null) {
            Vector2f hull = CollisionUtils.getCollisionPoint(start, end, target);
            if (hull != null) return hull;
        }
        return target.getExactBounds() == null ? new Vector2f(shot.getLocation()) : null;
    }

    @Override
    public String modifyDamageDealt(Object source, CombatEntityAPI entity, DamageAPI damage, Vector2f point, boolean shield) {
        if (point == null || !(source instanceof DamagingProjectileAPI shot)) return null;
        for (int barrel = 0; barrel < BARRELS; barrel++) {
            if (rounds[barrel] != shot) continue;
            if (along(point) > reach) {
                damage.getModifier().modifyMult(ENTRY_DAMAGE, 0f);
                return ENTRY_DAMAGE;
            }
            if (entity instanceof ShipAPI ship && !ship.isFighter()) {
                boolean firstContact = contacts[barrel] == null;
                anchor(barrel, ship, point, shield);
                if (!shield) {
                    damage.setType(DamageType.HIGH_EXPLOSIVE);
                    if (firstContact && damage.getDamage() > 0f) {
                        burns[barrel] = beginPenetration(ship, contacts[barrel], incident[barrel],
                                damage.getDamage() * INTERNAL_SHARE);
                        if (burns[barrel] != null) {
                            damage.getModifier().modifyMult(ENTRY_DAMAGE, 1f - INTERNAL_SHARE);
                            return ENTRY_DAMAGE;
                        }
                    }
                }
            }
            return null;
        }
        return null;
    }

    // Re-intersect the original world-space flight line. An old wound belongs
    // to the armour, whereas the beam can only end on the incident ray.
    private Vector2f currentSurface(int barrel) {
        CombatEntityAPI target = struck[barrel];
        if (!engine.isEntityInPlay(target)) return null;
        Vector2f start = rounds[barrel].getSpawnLocation(), ray = incident[barrel];
        float original = (start.x-origin.x)*ax + (start.y-origin.y)*ay;
        float speedAlong = ray.x*ax + ray.y*ay;
        if (speedAlong <= .001f) return null;
        float distance = (reach-original)/speedAlong;
        Vector2f end = new Vector2f(start.x + ray.x*distance, start.y + ray.y*distance);
        if (shieldHits[barrel]) {
            ShieldAPI shield = target.getShield();
            if (shield == null || !shield.isOn()) return null;
            Vector2f hit = Misc.intersectSegmentAndCircle(start, end, shield.getLocation(), shield.getRadius());
            return hit != null && shield.isWithinArc(hit) ? hit : null;
        }
        if (target.getExactBounds() != null) {
            target.getExactBounds().update(target.getLocation(), target.getFacing());
            return CollisionUtils.getCollisionPoint(start, end, target);
        }
        return Misc.intersectSegmentAndCircle(start, end, target.getLocation(), target.getCollisionRadius());
    }

    private static final float INTERNAL_SHARE = .62f;

    private static final class Penetration {
        final ShipAPI ship;
        final Vector2f entry;
        final float facing, depth, start, damage;
        final int count;
        int deposited;

        Penetration(ShipAPI ship, Vector2f entry, float facing, float depth, float start, float damage) {
            this.ship = ship;
            this.entry = entry;
            this.facing = facing;
            this.depth = depth;
            this.start = start;
            this.damage = damage;
            // One stock armour impact already affects a neighbourhood of cells.
            this.count = Math.max(1, Math.min(3, (int)Math.ceil(depth / (3f * ship.getArmorGrid().getCellSize()))));
        }
    }

    private Penetration beginPenetration(ShipAPI ship, Vector2f point, Vector2f ray, float damage) {
        BoundsAPI bounds = ship.getExactBounds();
        if (bounds == null) return null;
        bounds.update(ship.getLocation(), ship.getFacing());
        // Heat follows the incoming ray. A breach in a narrow
        // section of armour always ends at the first exit from that section.
        float limit = Math.min(32f*BORE, ship.getCollisionRadius()*.77f);
        Vector2f end = new Vector2f(point.x+limit*ray.x, point.y+limit*ray.y);
        // Ignore the entry intersection explicitly. Starting a ray a fraction
        // inside the lip can still count as touching it in collision helpers.
        float depth = limit;
        for (BoundsAPI.SegmentAPI edge : bounds.getSegments()) {
            Vector2f exit = Misc.intersectSegments(point, end, edge.getP1(), edge.getP2());
            if (exit == null) continue;
            float along = (exit.x-point.x)*ray.x + (exit.y-point.y)*ray.y;
            if (along > .35f) depth = Math.min(depth, along);
        }
        if (depth < 1f) return null;
        Vector2f middle = new Vector2f(point.x + ray.x*depth*.5f, point.y + ray.y*depth*.5f);
        if (!CollisionUtils.isPointWithinBounds(middle, ship)) return null;
        Vector2f local = VectorUtils.rotate(Vector2f.sub(point, ship.getLocation(), null), -ship.getFacing());
        float facing = (float)Math.toDegrees(Math.atan2(ray.y, ray.x))-ship.getFacing();
        return new Penetration(ship, local, facing, depth, age, damage);
    }

    private boolean advancePenetration(Penetration burn) {
        ShipAPI ship = burn.ship;
        if (!engine.isEntityInPlay(ship) || !ship.isAlive()) return false;
        float spacing = burn.depth / burn.count;
        float front = (age - burn.start) * 500f;
        float along = (burn.deposited + .5f) * spacing;
        while (burn.deposited < burn.count && front >= along) {
            Vector2f worldEntry = VectorUtils.rotate(burn.entry, ship.getFacing(), new Vector2f());
            Vector2f.add(worldEntry, ship.getLocation(), worldEntry);
            Vector2f world = MathUtils.getPointOnCircumference(worldEntry, along, burn.facing + ship.getFacing());
            if (CollisionUtils.isPointWithinBounds(world, ship) && ship.getArmorGrid().getCellAtLocation(world) != null) {
                // Stock armour processing owns the burns, glow, cooling and hull masking.
                engine.applyDamage(ship, world, burn.damage / burn.count, DamageType.HIGH_EXPLOSIVE,
                        0f, true, false, gun.getShip(), false);
            }
            burn.deposited++;
            along += spacing;
        }
        return burn.deposited < burn.count;
    }

    private void impact(Vector2f spot, CombatEntityAPI target, boolean shield, boolean first) {
        Vector2f drift = target.getVelocity();
        if (!shield) {
            // The flash starts on the struck plate. Slower smoke trails the hot ejecta.
            if (first) {
                engine.spawnExplosion(spot, drift, new Color(255, 133, 52), 21f, .20f);
                engine.addHitParticle(spot, drift, 11f, .92f, .075f, new Color(255, 234, 181));
                engine.spawnDebrisSmall(spot, drift, 3, angle+180f, 24f, 24f, 62f, 100f);
                engine.spawnDebrisMedium(spot, drift, 1, angle+180f, 16f, 17f, 42f, 70f);
            }
            for (int i=0; i<(first ? 4 : 1); i++) {
                float direction = angle + 180f + MathUtils.getRandomNumberInRange(-14f, 14f);
                Vector2f sparks = MathUtils.getPointOnCircumference(drift,
                        MathUtils.getRandomNumberInRange(34f, 82f), direction);
                engine.addHitParticle(spot, sparks, 2.1f + i*.33f, .94f, .23f + .032f*i,
                        new Color(255, 161, 63));
                if (i%2 == 0) {
                    Vector2f smoke = MathUtils.getPointOnCircumference(drift,
                            MathUtils.getRandomNumberInRange(12f, 24f), direction);
                    engine.addNebulaSmokeParticle(spot, smoke, first ? 6.5f + i : 4f,
                            1.65f, .10f, .45f, first ? .78f : .45f, new Color(106, 94, 86, 156));
                }
            }
            return;
        }
        if (first) engine.spawnExplosion(spot, drift, ICE, 50f, .32f);
        engine.addHitParticle(spot, drift, first ? 42f : 21f, .9f, .16f, ICE);
        for (int i = 0; i < (first ? 12 : 4); i++) {
            float direction = angle + 180f + MathUtils.getRandomNumberInRange(-78f, 78f);
            float kick = MathUtils.getRandomNumberInRange(65f, 175f);
            Vector2f v = MathUtils.getPointOnCircumference(drift, kick, direction);
            engine.addHitParticle(spot, v, 3f + i%3, 1f, .21f + .04f*(i%5), ICE);
            if (i == 0 || (first && i%4 == 0)) {
                Vector2f arcEnd = MathUtils.getPointOnCircumference(spot, kick*.32f, direction);
                EmpArcEntityAPI arc = engine.spawnEmpArcVisual(spot, null, arcEnd, null, first ? 2.8f : 1.6f, BLUE, ICE);
                arc.setRenderGlowAtEnd(false);
            }
        }
    }

    private void scatter() {
        scattered = true;
        for (int i = 0; i < 24; i++) {
            double a = i * 2.39996;
            float speed = 25f + 70f * (i % 5) / 4f;
            Vector2f v = new Vector2f(gun.getShip().getVelocity());
            v.translate((float)Math.cos(a)*speed, (float)Math.sin(a)*speed);
            engine.addSmoothParticle(getMuzzle(i%BARRELS), v, 2.5f+i%4,
                    .85f, .2f+(i%5)*.045f, BLUE);
        }
    }

    @Override public void advance(float dt, List<InputEventAPI> events) {
        if (dt <= 0f || engine.isPaused()) {
            // A paused camera can pan back to a pulse whose last update was culled.
            for (int i=0; i<BARRELS; i++) {
                if (culled[i] && cores[i] != null) drawStrand(i);
            }
            return;
        }
        age += dt;
        barrelPose.sample(gun);
        origin.translate(launchVelocity.x*dt, launchVelocity.y*dt);
        if (!scattered && age >= .075f && emitted > 0) scatter();
        int live = 0;
        boolean burning = false;
        for (int i = 0; i < BARRELS; i++) {
            if (burns[i] != null) {
                if (advancePenetration(burns[i])) burning = true;
                else burns[i] = null;
            }
            if (cores[i] == null) continue;
            if (contacts[i] != null && lostAt[i] == 0f) {
                Vector2f surface = currentSurface(i);
                if (surface != null) contacts[i].set(surface);
                else lostAt[i] = age;
            }
            DamagingProjectileAPI p = rounds[i];
            CombatEntityAPI target = p.getDamageTarget();
            boolean firstHit = p.didDamage() && target != null && contacts[i] == null && rangeEnds[i] == null;
            Vector2f surface = null;
            if (firstHit && engine.isEntityInPlay(target)) {
                surface = contactPoint(i, target);
                if (surface == null) surface = p.getLocation();
                if (along(surface) <= reach) anchor(i, target, surface, shieldHits[i]);
            }
            if (contacts[i] == null && rangeEnds[i] == null &&
                    (along(p.getLocation()) >= reach || !engine.isEntityInPlay(p))) {
                float distance = Math.min(reach, along(p.getLocation()));
                float lane = across(p.getLocation());
                rangeEnds[i] = new Vector2f(origin.x + ax*distance - ay*lane, origin.y + ay*distance + ax*lane);
                if (engine.isEntityInPlay(p)) engine.removeEntity(p);
            }
            Vector2f tip = tip(i);
            float front = along(tip);
            if (stoppedAt[i] == 0f && (contacts[i] != null || rangeEnds[i] != null)) {
                stoppedAt[i] = age;
                stoppedDistance[i] = front;
            }
            float rear = tailDistance(i, front);
            if ((stoppedAt[i] > 0f && rear >= front) || (lostAt[i] != 0f && age-lostAt[i] >= .12f)) {
                drainedAt[i] = age;
                cores[i].delete();
                cores[i] = null;
                if (halos[i] != null) {
                    halos[i].delete();
                    halos[i] = null;
                }
            } else {
                if (contacts[i] != null) {
                    if (lostAt[i] == 0f && engine.isEntityInPlay(struck[i]) && age >= nextImpact[i]) {
                        impact(tip, struck[i], shieldHits[i], false);
                        nextImpact[i] = age + .15f;
                    }
                }
                if (rear < 18f) lightMuzzle(i, 1f-ease(0f, 18f, rear));
                if (contacts[i] == null) append(paths.get(i), pathPoint(front, across(tip)));
                drawStrand(i);
                live++;
            }
        }
        if (live == 0 && !burning && age > .12f) {
            finished = true;
            gun.getShip().removeListener(this);
            engine.removePlugin(this);
            return;
        }
    }

    private void drawStrand(int barrel) {
        SegmentEntity strip = cores[barrel];
        SegmentEntity halo = halos[barrel];
        Vector2f muzzle = getMuzzle(barrel);
        Vector2f tip = tip(barrel);
        // Enclose the entire straight pulse, including the drifting tail and recoiling muzzle.
        // Either end can be off screen even when the middle crosses the viewport.
        Vector2f initial = launchPoints[barrel];
        float minX = Math.min(Math.min(initial.x, origin.x), Math.min(muzzle.x, tip.x));
        float maxX = Math.max(Math.max(initial.x, origin.x), Math.max(muzzle.x, tip.x));
        float minY = Math.min(Math.min(initial.y, origin.y), Math.min(muzzle.y, tip.y));
        float maxY = Math.max(Math.max(initial.y, origin.y), Math.max(muzzle.y, tip.y));
        viewCenter.set((minX+maxX)*.5f, (minY+maxY)*.5f);
        if (!engine.getViewport().isNearViewport(viewCenter, Math.max(maxX-minX, maxY-minY)*.5f + 100f)) {
            // Keep flight history, hit detection and penetration running. Hide stale geometry
            // until submitNodes restores the full strip on the next visible update.
            if (!culled[barrel]) {
                strip.setSegmentsRenderingCount(0);
                halo.setSegmentsRenderingCount(0);
                culled[barrel] = true;
            }
            return;
        }
        culled[barrel] = false;
        halo.setLocation(origin);
        float front = along(tip);
        boolean pinned = contacts[barrel] != null;
        float roundTail = tailDistance(barrel,front);
        float attached = 1f-ease(0f, 18f, roundTail);
        float released = ease(0f, TAIL_FADE_LENGTH, roundTail);
        float start = roundTail + (along(muzzle)-roundTail)*attached;
        start = Math.min(start, front);
        List<PathPoint> path = paths.get(barrel);
        int segment = 0;
        float slope = 0f, intercept = 0f;
        if (pinned) {
            Vector2f ray = incident[barrel], launch = rounds[barrel].getSpawnLocation();
            slope = (ray.y*ax-ray.x*ay)/Math.max(.001f, ray.x*ax+ray.y*ay);
            intercept = across(launch) - slope*along(launch);
        }
        float visibility = lostAt[barrel] == 0f ? 1f : 1f-ease(0f, .12f, age-lostAt[barrel]);
        strip.setLocation(origin);
        for (int i=0; i<SAMPLES; i++) {
            float x = samplePosition(start, front, i);
            while (segment+1 < path.size() && path.get(segment+1).distance <= x) segment++;
            PathPoint a = path.get(segment), b = path.get(Math.min(segment+1,path.size()-1));
            float t = between(a,b,x);
            float drawnX = mix(a.worldX,b.worldX,t)-driftAlong*age;
            if (x < path.get(0).distance) drawnX = x;
            float lane = mix(a.lane,b.lane,t)-driftAcross*age;
            float back = front-x;
            float cap = pinned ? 1f : roundCap(back, BORE*1.35f);
            if (pinned) drawnX = x;
            float y = pinned ? intercept + slope*x : lane;
            float atMuzzle = attached*(1f-ease(0f, 20f, x-start));
            drawnX = mix(drawnX,x,atMuzzle);
            y = mix(y,across(muzzle),atMuzzle);
            float atHead = 1f-ease(0f,32f,back);
            drawnX = mix(drawnX,x,atHead);
            float hood = pinned ? 0f : 1f-ease(2.3f*BORE, HEAD_LENGTH, back);
            float tail = tailLight(x,start,released);
            float width = BORE*(.45f+.55f*tail);
            // The white lobe ends inside the blue cap, leaving a visible band across its face.
            float setback = BORE*.76f;
            float innerCap = pinned ? 1f : roundCap(back-setback, BORE*1.05f);
            NodeData n = node(strip, i);
            n.setLocation(drawnX,y);
            n.setWidth(width*innerCap*(.56f+hood*.72f));
            NodeData light = node(halo, i);
            light.setLocation(drawnX, y);
            // Keep the white lobe distinct inside a soft blue sleeve.
            float sleeve = 1f - attached*(1f-ease(0f, 2.8f*BORE, x-start));
            light.setWidth(width*cap*(2.75f+.24f*hood)*mix(.78f, 1f, sleeve));
            float glow = tail*visibility*mix(.57f, 1f, sleeve);
            light.setAlpha(.86f*glow);
            light.setEmissiveAlpha(.22f*glow);
            float white = pinned ? 1f : ease(setback, setback+.25f*BORE, back);
            // Only feather the exposure across the lip. The bore diameter stays constant.
            float lip = attached*(1f-ease(0f, BORE, x-start));
            white *= tail*tail*visibility*(1f-.20f*lip);
            n.setAlpha(white);
            n.setEmissiveAlpha(white);
        }
        submit(strip);
        submit(halo);
    }

}
