package data.scripts.weapons.gravity;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import data.scripts.weapons.render.Moci_ShaderManager;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GLContext;
import org.lwjgl.util.vector.Vector2f;

import java.awt.Color;
import java.util.EnumSet;
import java.util.List;

/** One visual per mounted cannon. Gameplay damage is handled independently of drawing or visibility. */
final class Moci_GravityBlastRenderer extends BaseCombatLayeredRenderingPlugin {
    private static final EnumSet<CombatEngineLayers> LAYERS = EnumSet.of(CombatEngineLayers.BELOW_SHIPS_LAYER, CombatEngineLayers.ABOVE_PARTICLES_LOWER);
    private static final String SHADER = "data/shaders/Moci_gravity_blast";
    private static final float PULSE_SECONDS = 0.48f;
    private static final float IMPACT_TAIL = 0.42f;
    private static final float MUZZLE_SIZE = 400f;
    private static final float RING_SIZE = 620f;
    // On the Nadesico the muzzle sits 156 units aft of the bow tips.
    private static final float BOW_LENGTH = 160f;
    private static final int SECTION_LENGTH = 64;
    private static final Color WARMUP_CORE = new Color(191, 217, 255, 24);
    private static final Color WARMUP_FRINGE = new Color(95, 82, 255, 14);
    private static final Color TRANSPARENT = new Color(0, 0, 0, 0);
    private static final float IMPACT_SIZE = 390f;

    private final CombatEngineAPI engine;
    private final WeaponAPI weapon;
    private final ShipAPI ship;
    private final Moci_GravityBlastLights lights;
    private final Vector2f muzzle = new Vector2f();
    private final Vector2f impact = new Vector2f();
    private float beamAngle, impactAngle, length, beamLevel, muzzleLevel;
    private float impactLevel, lastHitLevel, contactHeat, release = 1f, shotTime;
    private float chargeTime, shotSeed;
    private float ignitionPulse = 1f, impactPulse = 1f;
    private boolean cycling, ignited, coolingDown, shieldHit;
    private CombatEntityAPI contact;
    // The weapon config registers the centre barrel first. Each remaining angle has its own ray.
    private final float[] lowerSlope, upperSlope;

    private int program = -1;
    private int modeLoc, timeLoc, levelLoc, sizeLoc, pulseLoc, shieldLoc, releaseLoc;
    private int chargeTimeLoc, seedLoc, chargingLoc, contactDepthLoc;
    private float renderRadius = MUZZLE_SIZE;

    Moci_GravityBlastRenderer(CombatEngineAPI engine, WeaponAPI weapon) {
        this.engine = engine;
        this.weapon = weapon;
        this.ship = weapon.getShip();
        List<Float> offsets = weapon.getSlot().isHardpoint()
                ? weapon.getSpec().getHardpointAngleOffsets() : weapon.getSpec().getTurretAngleOffsets();
        int count = offsets.size();
        lights = new Moci_GravityBlastLights(engine, ship, count);
        lowerSlope = new float[count];
        upperSlope = new float[count];
        for (int i = 0; i < count; i++) {
            float angle = offsets.get(i);
            float left = Float.NEGATIVE_INFINITY, right = Float.POSITIVE_INFINITY;
            for (int j = 0; j < count; j++) {
                float other = offsets.get(j);
                float mid = (angle + other) * 0.5f;
                if (other < angle) left = Math.max(left, mid);
                if (other > angle) right = Math.min(right, mid);
            }
            lowerSlope[i] = Float.isFinite(left) ? (float) Math.tan(Math.toRadians(left)) : left;
            upperSlope[i] = Float.isFinite(right) ? (float) Math.tan(Math.toRadians(right)) : right;
        }
    }

    @Override public EnumSet<CombatEngineLayers> getActiveLayers() { return LAYERS; }
    @Override public void cleanup() { lights.clear(); }
    @Override public float getRenderRadius() { return renderRadius; }
    @Override public boolean isExpired() { return !ship.isAlive() || !engine.isEntityInPlay(ship); }

    @Override
    public void advance(float amount) {
        if (isExpired()) {
            lights.clear();
            return;
        }
        if (engine.isPaused() || amount <= 0f) return;

        boolean charging = weapon.isFiring() && weapon.getCooldownRemaining() <= 0f && !weapon.isDisabled();
        List<BeamAPI> beams = weapon.getBeams();
        BeamAPI beam = beams == null || beams.isEmpty() ? null : beams.get(0);
        float brightness = beam == null ? 0f : Math.min(1f, Math.max(0f, beam.getBrightness()));
        // A native burst ray already exists while this weapon is warming up.
        // Keep its faint damage trace until the full-power visual takes over.
        boolean active = charging || (cycling && ignited && brightness > 0.001f);

        if (!active && impactLevel <= 0f && !cycling) return;
        muzzle.set(weapon.getFirePoint(0));
        beamAngle = weapon.getCurrAngle();
        length = 0f;
        if (active && !cycling) {
            shotTime = 0f;
            chargeTime = 0f;
            shotSeed = (float) (Math.random() * 251.0);
            ignitionPulse = 1f;
            ignited = false;
            coolingDown = false;
            if (charging) play("moci_wpn_gravity_blast_charge");
        }
        if (charging && brightness >= 0.99999f && !ignited) {
            ignited = true;
            ignitionPulse = 0f;
            play("moci_wpn_gravity_blast_fire");
        } else {
            ignitionPulse = Math.min(1f, ignitionPulse + amount / PULSE_SECONDS);
        }
        // Arm only during a real discharge's descent. A cancelled warmup, disabled
        // barrel or forced phase/vent never produces the stop flash.
        boolean normalCooldown = ignited && weapon.getCooldownRemaining() > 0f
                && !weapon.isDisabled() && !ship.isPhased() && !ship.getFluxTracker().isOverloadedOrVenting();
        if (!normalCooldown) coolingDown = false;
        else if (brightness > 0.001f && brightness < beamLevel) coolingDown = true;
        if (coolingDown && beamLevel > 0.001f && brightness <= 0.001f) {
            Moci_GravityBlastEmber.release(engine, weapon);
            coolingDown = false;
        }
        beamLevel = ignited && active ? brightness : 0f;
        boolean firing = beamLevel > 0.001f;
        if (firing) {
            muzzle.set(beam.getFrom());
            float dx = beam.getTo().x - muzzle.x, dy = beam.getTo().y - muzzle.y;
            length = (float) Math.hypot(dx, dy);
            if (length > 0.1f) beamAngle = (float) Math.toDegrees(Math.atan2(dy, dx));
        }
        if (active && program > 0 && beams != null) {
            // Mark the native ray's damage path during warmup. At ignition its
            // matching strip in the custom fan takes over the drawing.
            Color core = ignited ? TRANSPARENT : WARMUP_CORE;
            Color fringe = ignited ? TRANSPARENT : WARMUP_FRINGE;
            for (int i = 0; i < beams.size(); i++) {
                BeamAPI ray = beams.get(i);
                if (!core.equals(ray.getCoreColor())) ray.setCoreColor(core);
                if (!fringe.equals(ray.getFringeColor())) ray.setFringeColor(fringe);
            }
        }
        cycling = active;
        shotTime += amount;
        muzzleLevel = ignited ? beamLevel : (charging ? weapon.getChargeLevel() : 0f);
        // Integrate frequency instead of multiplying elapsed time by a varying speed.
        // Electrical strokes therefore decelerate without reversing as the globe grows.
        float progression = Math.min(1f, Math.max(0f, (muzzleLevel - 0.05f) / 0.85f));
        float motionRate = ignited ? 1f : 5f - 4f * progression * progression * (3f - 2f * progression);
        chargeTime += amount * motionRate;

        CombatEntityAPI hit = firing && length > 0.1f ? beam.getDamageTarget() : null;
        if (hit != null) {
            // Entity advance runs ahead of the engine collision pass. The previous ray end
            // retains the intercepted length and is safe to keep when a contact disappears.
            impact.set(beam.getRayEndPrevFrame());
            impactAngle = beamAngle;
            if (hit != contact) {
                impactPulse = 0f;
                contactHeat = 0f;
            } else {
                impactPulse = Math.min(1f, impactPulse + amount / PULSE_SECONDS);
            }
            release = 0f;
            // Retain a pinpoint at the end of a sustained hit. Its area contracts
            // continuously through native ramp-down, including if contact is lost early.
            contactHeat = Math.min(0.065f, contactHeat + amount * beamLevel * 0.12f);
            lastHitLevel = Math.max(beamLevel, contactHeat);
            shieldHit = touchesShield(hit, impact);
        } else {
            release = Math.min(1f, release + amount / IMPACT_TAIL);
            impactPulse = Math.min(1f, impactPulse + amount / PULSE_SECONDS);
        }
        contact = hit;
        impactLevel = lastHitLevel * (1f - release);
        if (weapon.isDisabled() || ship.getFluxTracker().isOverloadedOrVenting()) lights.clear();
        else lights.update(muzzle, muzzleLevel, ignited, beamLevel, beams);
        updateBounds(beams);
    }

    private void play(String sound) {
        Global.getSoundPlayer().playSound(sound, 1f, 1f, muzzle, ship.getVelocity());
    }

    private static boolean touchesShield(CombatEntityAPI target, Vector2f point) {
        ShieldAPI shield = target.getShield();
        if (shield == null || !shield.isOn() || !shield.isWithinArc(point)) return false;
        float dx = point.x - shield.getLocation().x, dy = point.y - shield.getLocation().y;
        return Math.abs(Math.hypot(dx, dy) - shield.getRadius()) <= 12f;
    }

    private void updateBounds(List<BeamAPI> beams) {
        float padding = RING_SIZE * 0.72f;
        float xMin = muzzle.x, xMax = muzzle.x, yMin = muzzle.y, yMax = muzzle.y;
        if (beams != null) {
            for (int i = 0; i < beams.size(); i++) {
                Vector2f end = beams.get(i).getTo();
                xMin = Math.min(xMin, end.x);
                xMax = Math.max(xMax, end.x);
                yMin = Math.min(yMin, end.y);
                yMax = Math.max(yMax, end.y);
            }
        }
        if (impactLevel > 0f) {
            xMin = Math.min(xMin, impact.x);
            xMax = Math.max(xMax, impact.x);
            yMin = Math.min(yMin, impact.y);
            yMax = Math.max(yMax, impact.y);
        }
        entity.getLocation().set((xMin + xMax) * 0.5f, (yMin + yMax) * 0.5f);
        renderRadius = 0.5f * (float) Math.hypot(xMax - xMin, yMax - yMin) + padding;
    }

    boolean requiresChargeFallback() {
        return program == 0;
    }

    private boolean shaderReady() {
        if (program < 0) {
            if (!GLContext.getCapabilities().OpenGL20) {
                program = 0;
                return false;
            }
            program = Moci_ShaderManager.getInstance().createShader(SHADER + ".vert", SHADER + ".frag", "Moci_gravity_blast");
            if (program > 0) {
                modeLoc = GL20.glGetUniformLocation(program, "uMode");
                timeLoc = GL20.glGetUniformLocation(program, "uTime");
                chargeTimeLoc = GL20.glGetUniformLocation(program, "uChargeTime");
                seedLoc = GL20.glGetUniformLocation(program, "uSeed");
                chargingLoc = GL20.glGetUniformLocation(program, "uCharging");
                levelLoc = GL20.glGetUniformLocation(program, "uLevel");
                sizeLoc = GL20.glGetUniformLocation(program, "uSize");
                pulseLoc = GL20.glGetUniformLocation(program, "uPulse");
                shieldLoc = GL20.glGetUniformLocation(program, "uShield");
                releaseLoc = GL20.glGetUniformLocation(program, "uRelease");
                contactDepthLoc = GL20.glGetUniformLocation(program, "uContactDepth");
            }
        }
        return program > 0;
    }

    @Override
    public void render(CombatEngineLayers layer, ViewportAPI viewport) {
        boolean underHull = layer == CombatEngineLayers.BELOW_SHIPS_LAYER;
        if (underHull && muzzleLevel <= 0f) return;
        if ((muzzleLevel <= 0f && impactLevel <= 0f && beamLevel <= 0f) || isExpired()) return;
        float alpha = viewport.getAlphaMult() * ship.getAlphaMult() * ship.getExtraAlphaMult() * ship.getExtraAlphaMult2();
        if (alpha <= 0f || !shaderReady()) return;

        List<BeamAPI> beams = weapon.getBeams();
        BeamAPI centerRay = beams == null || beams.isEmpty() ? null : beams.get(0);
        Vector2f start = centerRay == null ? muzzle : centerRay.getFrom();
        float facing = weapon.getCurrAngle();
        boolean currentContact = contact != null && centerRay != null && centerRay.getDamageTarget() == contact;
        Vector2f hitPoint = currentContact ? centerRay.getTo() : impact;
        FogOfWarAPI fog = engine.getFogOfWar(0);
        boolean seeMuzzle = fog == null || fog.isVisible(ship);
        boolean seeImpact = impactLevel > 0f && (fog == null || fog.isVisible(hitPoint));
        if (underHull && !seeMuzzle) return;
        int previousProgram = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_CURRENT_BIT | GL11.GL_TRANSFORM_BIT);
        try {
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glDisable(GL11.GL_ALPHA_TEST);
            GL11.glDisable(GL11.GL_LIGHTING);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
            GL20.glUseProgram(program);
            GL20.glUniform1f(timeLoc, shotTime);
            GL11.glColor4f(1f, 1f, 1f, alpha);
            if (underHull) {
                GL20.glUniform1f(chargeTimeLoc, chargeTime);
                GL20.glUniform1f(seedLoc, shotSeed);
                GL20.glUniform1i(chargingLoc, ignited ? 0 : 1);
                quad(0, start, facing, MUZZLE_SIZE, MUZZLE_SIZE, muzzleLevel, ignitionPulse, false,
                        ignited ? 1f - beamLevel : 0f);
            }
            if (seeMuzzle && beamLevel > 0f && beams != null) {
                drawFan(beams, facing, underHull);
                if (!underHull && ignitionPulse < 1f) {
                    quad(3, start, facing, RING_SIZE, RING_SIZE, beamLevel, ignitionPulse, false, 0f);
                }
            }
            if (underHull) return;
            if (beamLevel > 0f && beams != null) drawSideContacts(beams, facing, fog);
            if (seeImpact) {
                quad(2, hitPoint, impactAngle, IMPACT_SIZE, IMPACT_SIZE, impactLevel, impactPulse, shieldHit, release);
            }
        } finally {
            GL20.glUseProgram(previousProgram);
            GL11.glPopAttrib();
        }
    }

    /** The gameplay rays end at their individual collision planes. Only hull contacts
     * carry a short, feathered lip beyond that plane, bounded by the intersected hull. */
    private void drawFan(List<BeamAPI> beams, float facing, boolean underHull) {
        double angle = Math.toRadians(facing);
        float fx = (float) Math.cos(angle), fy = (float) Math.sin(angle);
        int count = Math.min(beams.size(), lowerSlope.length);
        for (int i = 0; i < count; i++) {
            BeamAPI beam = beams.get(i);
            Vector2f origin = beam.getFrom(), end = beam.getTo();
            float length = (end.x - origin.x)*fx + (end.y - origin.y)*fy;
            if (!Float.isFinite(length) || length <= 0.1f || beam.getBrightness() <= 0f) continue;
            CombatEntityAPI hit = beam.getDamageTarget();
            boolean shield = hit != null && touchesShield(hit, end);
            float depth = 0f;
            if (hit instanceof ShipAPI && !shield) {
                float rayLength = (float) Math.hypot(end.x-origin.x, end.y-origin.y);
                float hullLip = Math.min(42f, Math.max(0f, hit.getCollisionRadius())*0.22f);
                depth = hullLip * beam.getBrightness() * (length/rayLength);
            }
            float drawnLength = length + depth;
            float first = underHull ? 0f : BOW_LENGTH;
            float last = underHull ? Math.min(BOW_LENGTH, drawnLength) : drawnLength;
            if (last <= first) continue;
            float height = 2f*beamEnvelope(drawnLength);
            setPass(1, drawnLength, height, beam.getBrightness(), ignitionPulse, shield, 0f);
            GL20.glUniform1f(contactDepthLoc, depth);
            GL11.glPushMatrix();
            try {
                GL11.glTranslatef(origin.x, origin.y, 0f);
                GL11.glRotatef(facing, 0f, 0f, 1f);
                GL11.glBegin(GL11.GL_TRIANGLE_STRIP);
                fanSection(i, first, drawnLength, height);
                // Beyond 512 the flare's remaining curvature is under half a world unit.
                // A shared subdivision grid prevents cracks between different length strips.
                int next = ((int) (first / SECTION_LENGTH) + 1) * SECTION_LENGTH;
                for (int x = next; x <= 512 && x < last; x += SECTION_LENGTH) {
                    fanSection(i, x, drawnLength, height);
                }
                fanSection(i, last, drawnLength, height);
                GL11.glEnd();
            } finally {
                GL11.glPopMatrix();
            }
        }
    }

    /** The outer mesh includes space for wandering lightning and the diffuse blue corona. */
    private static float beamEnvelope(float x) {
        return 1.92f * Moci_GravityBlastEffect.beamCoreRadius(x) + 8f;
    }

    private void fanSection(int barrel, float x, float length, float height) {
        // The common source has a finite aperture. Within a few dozen units the interior
        // boundaries settle onto the physical angular bisectors of the real rays.
        float projected = x + 28f*(float) Math.exp(-x/32f);
        float lo = Float.isFinite(lowerSlope[barrel]) ? projected*lowerSlope[barrel] : -beamEnvelope(x);
        float hi = Float.isFinite(upperSlope[barrel]) ? projected*upperSlope[barrel] : beamEnvelope(x);
        float u = x/length;
        vertex(u, 0.5f + lo/height, x, lo);
        vertex(u, 0.5f + hi/height, x, hi);
    }

    private void drawSideContacts(List<BeamAPI> beams, float facing, FogOfWarAPI fog) {
        for (int i = 1; i < beams.size(); i++) {
            BeamAPI ray = beams.get(i);
            CombatEntityAPI target = ray.getDamageTarget();
            if (target == null || ray.getBrightness() <= 0f || (fog != null && !fog.isVisible(ray.getTo()))) continue;
            // Show one flash per target, even when several adjacent barrels hit the same shield.
            boolean seen = false;
            for (int j = 0; j < i; j++) {
                if (beams.get(j).getDamageTarget() == target) {
                    seen = true;
                    break;
                }
            }
            if (!seen) {
                quad(2, ray.getTo(), facing, IMPACT_SIZE*0.56f, IMPACT_SIZE*0.56f,
                        ray.getBrightness()*0.80f, 1f, touchesShield(target, ray.getTo()), 0f);
            }
        }
    }

    private void setPass(int mode, float width, float height, float level, float pulse, boolean shield, float tail) {
        GL20.glUniform1i(modeLoc, mode);
        GL20.glUniform1f(levelLoc, level);
        GL20.glUniform1f(pulseLoc, pulse);
        GL20.glUniform1f(shieldLoc, shield ? 1f : 0f);
        GL20.glUniform1f(releaseLoc, tail);
        GL20.glUniform2f(sizeLoc, width, height);
    }

    private void quad(int mode, Vector2f origin, float angle, float width, float height, float level,
                      float pulse, boolean shield, float tail) {
        setPass(mode, width, height, level, pulse, shield, tail);
        float left = -0.5f * width;
        GL11.glPushMatrix();
        try {
            GL11.glTranslatef(origin.x, origin.y, 0f);
            GL11.glRotatef(angle, 0f, 0f, 1f);
            GL11.glBegin(GL11.GL_QUADS);
            vertex(0f, 0f, left, -height * 0.5f);
            vertex(1f, 0f, left + width, -height * 0.5f);
            vertex(1f, 1f, left + width, height * 0.5f);
            vertex(0f, 1f, left, height * 0.5f);
            GL11.glEnd();
        } finally {
            GL11.glPopMatrix();
        }
    }

    private static void vertex(float u, float v, float x, float y) {
        GL11.glTexCoord2f(u, v);
        GL11.glVertex2f(x, y);
    }
}