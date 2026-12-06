package xi.arsenal;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.graphics.SpriteAPI;
import data.scripts.weapons.render.Moci_ShaderManager;
import java.util.EnumSet;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;
import org.lwjgl.util.vector.Vector2f;

/** One emitter in the animated RX-105 backpack. Coordinates are pixels in the 204 x 306 BODY frames. */
public final class XiBackpackExhaust extends BaseCombatLayeredRenderingPlugin implements EveryFrameWeaponEffectPlugin {
    private static final float[] THROAT_Y = {202, 201, 204, 201};
    private static final float[] LIP_Y = {208, 206, 211, 211};
    private static final float[] FORESHORTENING = {.43f, .48f, .78f, 1f};
    // On the open frame the dark bore spans x=95..108 around x=102 (the armour is outside it).
    private static final float BORE_RADIUS = 7f;
    private static final float STANDING_SPEED = 2f; // Same deadband as the RX-105 standing pose.
    private static final int COLUMNS = 8, ROWS = 4;
    private static final float ATLAS_SIZE = 1024f, MOUTH_UV = .075f;
    private static final float SAMPLE_TIME = 1f / 80f, TRANSIT_TIME = .25f;
    private static final float IGNITION_TIME = .34f, RELEASE_TIME = .29f;
    private final float[] pressureHistory = new float[22];
    private int latestSample;
    private float sampleAge, valve, speedFade, peakPressure, jetPhase;
    private int program = -1, phaseUniform;
    private WeaponAPI body;
    private SpriteAPI atlas;
    private ShipAPI ship;
    private CombatEngineAPI combat;
    private boolean shiftControlled;
    private float previousSpeed, acceleration, throttle, animation, bend;

    @Override
    public void advance(float dt, CombatEngineAPI engine, WeaponAPI weapon) {
        if (engine == null || engine.isPaused() || dt <= 0 || weapon == null || weapon.getSlot() == null
                || !"BODY".equals(weapon.getSlot().getId()) || weapon.getAnimation() == null) return;
        if (body == null) {
            ShipAPI owner = weapon.getShip();
            if (owner == null || !engine.isEntityInPlay(owner) || !owner.isAlive()) return;
            body = weapon;
            ship = owner;
            combat = engine;
            shiftControlled = GundamFlightControls.supports(ship);
            previousSpeed = ship.getVelocity().length();
            atlas = Global.getSettings().getSprite("fx","moci_xi_backpack_plume");
            engine.addLayeredRenderingPlugin(this);
        }
        if (isExpired()) return;
        ShipEngineControllerAPI drive = ship.getEngineController();
        boolean flight = ship.getSystem() != null && ship.getSystem().isOn();
        boolean burning = drive.isAccelerating();
        float boost = shiftControlled ? (GundamFlightControls.isBoosting(engine, ship) ? 1f : 0f)
                : accelerationThrust(dt, burning);
        float demand = flight ? boost : (burning ? 1f : .52f);
        if (drive.isFlamedOut() || drive.getShipEngines().isEmpty() || drive.getShipEngines().get(0).isDisabled()) demand = 0f;
        float speed = ship.getVelocity().length();
        speedFade = smooth(clamp((speed - STANDING_SPEED) / 34f));
        if (speedFade == 0f) {
            if (peakPressure > 0f) java.util.Arrays.fill(pressureHistory, 0f);
            throttle = valve = sampleAge = peakPressure = 0f;
        } else {
            advancePressure(dt, demand);
        }
        double facing = Math.toRadians(body.getCurrAngle());
        float lateral = (float)(ship.getVelocity().y*Math.cos(facing) - ship.getVelocity().x*Math.sin(facing));
        float drift = Math.max(-12f,Math.min(12f,ship.getAngularVelocity()*.055f-lateral*.035f));
        bend += (drift-bend)*(1f-(float)Math.exp(-dt/.14f));
        animation = (animation + dt*(24f+14f*throttle)) % (COLUMNS*ROWS);
        jetPhase = (jetPhase + dt * .25f) % 1f;
    }

    // Store gas pressure at emission. A point farther from the nozzle sees older gas.
    private void advancePressure(float dt, float demand) {
        float rate = demand >= valve ? 1f / IGNITION_TIME : -1f / RELEASE_TIME;
        float elapsed = sampleAge + dt;
        int steps = (int)(elapsed/SAMPLE_TIME);
        // Only the samples still in flight matter after a long frame.
        for (int step = Math.max(1, steps-pressureHistory.length+1); step <= steps; step++) {
            latestSample = (latestSample + 1) % pressureHistory.length;
            pressureHistory[latestSample] = smooth(advanceValve(demand, rate, step*SAMPLE_TIME-sampleAge));
        }
        sampleAge = elapsed-steps*SAMPLE_TIME;
        valve = advanceValve(demand, rate, dt);
        throttle = smooth(valve);
        peakPressure = throttle;
        for (float p : pressureHistory) peakPressure = Math.max(peakPressure, p);
    }
    private float advanceValve(float demand, float rate, float t) {
        return rate > 0f ? Math.min(demand, valve + rate*t) : Math.max(demand, valve + rate*t);
    }
    private float pressureAt(float depth) {
        float delay = depth * TRANSIT_TIME;
        float newest = pressureHistory[latestSample];
        if (delay <= sampleAge) return sampleAge > 0f ? throttle + (newest-throttle)*delay/sampleAge : throttle;
        float samples = (delay-sampleAge)/SAMPLE_TIME;
        int whole = (int)samples, size = pressureHistory.length;
        int i = (latestSample + size - whole) % size;
        return pressureHistory[i] + (pressureHistory[(i+size-1)%size]-pressureHistory[i])*(samples-whole);
    }

    // The DS testbed shares this BODY emitter and has its own movement controls.
    private float accelerationThrust(float dt, boolean burning) {
        float speed = ship.getVelocity().length();
        float blend = 1f - (float) Math.exp(-dt / .055f);
        acceleration += ((speed - previousSpeed) / dt - acceleration) * blend;
        previousSpeed = speed;
        return burning ? clamp((acceleration / Math.max(1f, ship.getAcceleration()) - .32f) / .45f) : 0f;
    }

    @Override public boolean isExpired() {
        return ship == null || !ship.isAlive() || ship.isHulk() || !combat.isEntityInPlay(ship);
    }
    @Override public EnumSet<CombatEngineLayers> getActiveLayers() {
        return EnumSet.of(CombatEngineLayers.BELOW_SHIPS_LAYER, CombatEngineLayers.ABOVE_SHIPS_LAYER);
    }
    @Override public float getRenderRadius() { return Float.MAX_VALUE; }

    @Override public void render(CombatEngineLayers layer, ViewportAPI view) {
        if (isExpired() || peakPressure*speedFade <= .001f || !view.isNearViewport(ship.getLocation(), 240f)) return;
        int frame = Math.min(3, Math.max(0, body.getAnimation().getFrame()));
        boolean throat = layer == CombatEngineLayers.ABOVE_SHIPS_LAYER;
        if (throat && frame < 2) return;
        float alpha = speedFade * view.getAlphaMult() * ship.getCombinedAlphaMult();
        Vector2f center = HiNuGripAnchors.renderOrigin(body);
        float socketDepth = LIP_Y[frame] - THROAT_Y[frame];
        float length = 155f * FORESHORTENING[frame];
        if (program < 0) {
            program = Moci_ShaderManager.getInstance().createShader("graphics/fx/Moci_xi_jet.vert",
                    "graphics/fx/Moci_xi_jet.frag", "MociXiBackpackJet");
            if (program != 0) phaseUniform = GL20.glGetUniformLocation(program, "phase");
        }
        int previousProgram = program == 0 ? 0 : GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_CURRENT_BIT | GL11.GL_POLYGON_BIT | GL11.GL_TEXTURE_BIT);
        GL11.glPushMatrix();
        try {
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            atlas.bindTexture();
            GL11.glTexEnvi(GL11.GL_TEXTURE_ENV,GL11.GL_TEXTURE_ENV_MODE,GL11.GL_MODULATE);
            GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glDisable(GL11.GL_ALPHA_TEST);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
            GL11.glTranslatef(center.x, center.y, 0);
            GL11.glRotatef(body.getCurrAngle(), 0, 0, 1);
            GL11.glTranslatef(153f - THROAT_Y[frame], 0, 0);
            // Only the exposed throat is drawn over BODY. Both vertical fins and the delta wings occlude the exterior plume.
            float split = socketDepth + (frame >= 2 ? 1f : 0f);
            float start = throat ? 0f : split;
            float end = throat ? split : length;
            if (program != 0) {
                GL20.glUseProgram(program);
                GL20.glUniform1f(phaseUniform, jetPhase);
                jet(start, end, length, split, throat, alpha);
            } else {
                int first = (int) animation;
                float mix = animation-first;
                plume(first, start, end, length, split, throat, alpha*(1f-mix));
                plume((first+1)%(COLUMNS*ROWS), start, end, length, split, throat, alpha*mix);
            }
        } finally {
            if (program != 0) GL20.glUseProgram(previousProgram);
            GL11.glPopMatrix();
            GL11.glPopAttrib();
        }
    }
    private void jet(float start,float end,float length,float lip,boolean throat,float alpha) {
        int segments = throat ? 4 : 32;
        float half = throat ? BORE_RADIUS : 3f*BORE_RADIUS;
        GL11.glBegin(GL11.GL_TRIANGLE_STRIP);
        for (int i=0; i<=segments; i++) {
            float d = start+(end-start)*i/segments, u = d/length;
            float free = clamp((d-lip)/(length-lip));
            float offset = bend*free*free;
            GL11.glColor4f(pressureAt(u), 1f, 1f, alpha);
            GL11.glTexCoord3f(u,-half,d-lip); GL11.glVertex2f(-d,offset-half);
            GL11.glTexCoord3f(u, half,d-lip); GL11.glVertex2f(-d,offset+half);
        }
        GL11.glEnd();
    }
    // One looping plume texture spans both passes. The lip clips the interior pass to the bore.
    private void plume(int frame,float start,float end,float length,float lip,boolean throat,float alpha) {
        if (alpha <= .001f) return;
        float cellHeight = ATLAS_SIZE/ROWS;
        float midU = ((frame%COLUMNS)+.5f)/COLUMNS;
        float half = throat ? BORE_RADIUS : 3f*BORE_RADIUS;
        float spanU = (.5f/COLUMNS-.5f/ATLAS_SIZE)*(half/(3f*BORE_RADIUS));
        float u0 = atlas.getTexX()+(midU-spanU)*atlas.getTexWidth();
        float u1 = atlas.getTexX()+(midU+spanU)*atlas.getTexWidth();
        float row = (frame/COLUMNS)*cellHeight;
        GL11.glBegin(GL11.GL_TRIANGLE_STRIP);
        for (int i=0;i<=12;i++) {
            float d = start+(end-start)*i/12f;
            float free = clamp((d-lip)/(length-lip));
            float z = d<lip ? MOUTH_UV*d/lip : MOUTH_UV+(1f-MOUTH_UV)*free;
            float v = atlas.getTexY()+(1f-(row+.5f+z*(cellHeight-1f))/ATLAS_SIZE)*atlas.getTexHeight();
            float offset = bend*free*free;
            GL11.glColor4f(1f,1f,1f,alpha*pressureAt(d/length));
            GL11.glTexCoord2f(u0,v); GL11.glVertex2f(-d,offset-half);
            GL11.glTexCoord2f(u1,v); GL11.glVertex2f(-d,offset+half);
        }
        GL11.glEnd();
    }
    private static float clamp(float value) { return Math.max(0f,Math.min(1f,value)); }
    private static float smooth(float value) { return value*value*(3f-2f*value); }
}
