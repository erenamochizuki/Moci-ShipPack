package data.subsystems.excelsior;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BaseCombatLayeredRenderingPlugin;
import com.fs.starfarer.api.combat.BeamAPI;
import com.fs.starfarer.api.combat.CombatEngineLayers;
import com.fs.starfarer.api.combat.CombatEntityAPI;
import data.scripts.combat.Moci_VisualStrip;
import java.util.IdentityHashMap;
import java.util.Map;
import com.fs.starfarer.api.combat.FogOfWarAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipEngineControllerAPI;
import com.fs.starfarer.api.combat.ShipSystemAPI.SystemState;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import data.hullmods.Moci_ExcelsiorReactor;
import data.scripts.util.Moci_ExcelsiorUtil;
import data.scripts.weapons.misc.Moci_ExcelsiorBand;
import data.shipsystems.scripts.phase.Moci_PhaseShuntDriveStats;
import org.lwjgl.util.vector.Vector2f;

import java.awt.Color;
import java.util.EnumSet;

final class Moci_ExcelsiorLights extends BaseCombatLayeredRenderingPlugin {
    private static final Color JET = new Color(108, 196, 255);
    private static final Color WHITE = new Color(213, 247, 255);
    private final ShipAPI ship;
    private final Moci_ExcelsiorPose pose;
    private final SpriteAPI flame, phase, rail;
    private static final Color CORNER = new Color(245, 222, 255);
    private static final Color VIOLET = new Color(179, 128, 255);
    private final Moci_VisualStrip reticle = new Moci_VisualStrip(12);
    private final Map<CombatEntityAPI, Lock> locks = new IdentityHashMap<>();
    private static final class Lock {
        float age;
        boolean seen;
    }
    private Moci_PhaseIntake intake;
    private float time, phaseFrame;
    private float railAge;
    private Moci_ExcelsiorBand firingBand;

    Moci_ExcelsiorLights(ShipAPI ship, Moci_ExcelsiorPose pose) {
        this.ship = ship;
        this.pose = pose;
        flame = Global.getSettings().getSprite("graphics/ships/excelsior/exhaust.png");
        flame.setAdditiveBlend();
        phase = Global.getSettings().getSprite("graphics/ships/excelsior/phase.png");
        phase.setAdditiveBlend();
        rail = Global.getSettings().getSprite("graphics/ships/excelsior/rail_flash.png");
        rail.setAdditiveBlend();
        // The visible cannon is cropped to [26,86) x [10,70) in each 112 px pose.
        rail.setSize(60f, 60f);
        rail.setCenter(30f, 14f);
        rail.setTexWidth(60f / 1024f);
        rail.setTexHeight(60f / 1024f);
    }

    void absorb(BeamAPI beam, float x, float y, float dx, float dy) {
        if (intake == null) intake = new Moci_PhaseIntake();
        intake.contact(ship.getLocation(), beam, x, y, dx, dy);
    }

    void fire(Moci_ExcelsiorBand band) {
        firingBand = band;
        railAge = 0f;
        rail.setColor(band.color(false));
    }

    @Override public float getRenderRadius() {
        return ship == Global.getCombatEngine().getPlayerShip() ? Moci_PhaseShuntDriveStats.range(ship) + 160f : 132f;
    }
    @Override public EnumSet<CombatEngineLayers> getActiveLayers() {
        return EnumSet.of(CombatEngineLayers.UNDER_SHIPS_LAYER, CombatEngineLayers.ABOVE_SHIPS_LAYER,
                CombatEngineLayers.FF_INDICATORS_LAYER);
    }

    @Override public void advance(float amount) {
        entity.getLocation().set(ship.getLocation());
        if (amount <= 0f || Global.getCombatEngine().isPaused()) return;
        time += amount;
        if (intake != null) intake.advance(amount, ship.isPhased());
        updateLocks(amount);
        if (firingBand != null) {
            railAge += amount * ship.getMutableStats().getTimeMult().getModifiedValue();
            if (railAge >= .26f || ship.isPhased() || pose.frame().clip != Moci_ExcelsiorPose.Clip.ROLL) {
                firingBand = null;
            }
        }
        if (ship.isPhased()) {
            // Eight light samples per sweep. Keep the clock continuous when the bank changes.
            phaseFrame = (phaseFrame + amount * 8f) % 8f;
        } else {
            phaseFrame = 0f;
        }
    }

    @Override public boolean isExpired() {
        return !ship.isAlive() || ship.isHulk() || !Global.getCombatEngine().isEntityInPlay(ship);
    }

    @Override public void render(CombatEngineLayers layer, ViewportAPI viewport) {
        if (isExpired()) return;
        if (layer == CombatEngineLayers.FF_INDICATORS_LAYER) {
            drawIndicators(viewport);
            return;
        }
        if (ship.isDoNotRender() || ship.isDoNotRenderSprite()) return;
        FogOfWarAPI fog = Global.getCombatEngine().getFogOfWar(0);
        if (fog != null && ship.getOwner() != 0 && !fog.isVisible(ship)) return;
        float alpha = ship.getCombinedAlphaMult() * viewport.getAlphaMult();
        if (alpha <= 0f) return;
        Vector2f center = ship.getLocation();
        if (layer == CombatEngineLayers.ABOVE_SHIPS_LAYER) {
            if (intake != null && ship.isPhased()) {
                intake.draw(center, time, alpha / Math.max(.25f, ship.getExtraAlphaMult()));
            }
            if (ship.getFluxTracker().isOverloaded()) return;
            float level = ship.isPhased() && ship.getPhaseCloak() != null
                    ? ship.getPhaseCloak().getEffectLevel() : 0f;
            if (level > 0f) {
                // Compensate only for our cloak's hull fade, not fog or viewport fades.
                float strength = alpha * level / Math.max(.25f, ship.getExtraAlphaMult());
                int column = (int) phaseFrame;
                float blend = phaseFrame - column;
                int row = pose.frame().phaseRow();
                phase.setAngle(ship.getFacing() - 90f);
                drawPhase(center, row, column, strength * (1f - blend));
                drawPhase(center, row, (column + 1) & 7, strength * blend);
                if (level >= 1f) return;
            }
            float power = Math.min(1f, ship.getCurrFlux() * (1f / 6000f));
            float pulse = .84f + .16f * (float) Math.sin(time * (4f + 8f * power));
            SpriteAPI glow = pose.glow();
            glow.setAngle(ship.getFacing() - 90f);
            glow.setAlphaMult(alpha * (1f - level) * (.33f + .62f * power) * pulse);
            glow.renderAtCenter(center.x, center.y);
            if (firingBand != null && !ship.isPhased() && pose.frame().clip == Moci_ExcelsiorPose.Clip.ROLL) {
                drawRail(alpha, center);
            }
        } else if (Moci_ExcelsiorManeuvers.maneuvering(ship)) {
            drawExhaust(alpha, center);
        }
    }

    private boolean showTargets() {
        var engine = Global.getCombatEngine();
        return ship == engine.getPlayerShip() && engine.isUIShowingHUD() && ship.getSystem() != null
                && !ship.getSystem().isOutOfAmmo() && ship.getSystem().getState() == SystemState.IDLE
                && !ship.getFluxTracker().isOverloadedOrVenting();
    }

    private void updateLocks(float dt) {
        if (!showTargets()) {
            if (!locks.isEmpty()) locks.clear();
            return;
        }
        // 与实际分流共用筛选和费用修正半径。只为仍在范围内的目标保存入场时钟。
        for (Lock lock : locks.values()) lock.seen = false;
        for (var target : Moci_ExcelsiorUtil.shuntTargets(ship, Moci_PhaseShuntDriveStats.range(ship))) {
            Lock lock = locks.computeIfAbsent(target, ignored -> new Lock());
            lock.seen = true;
            lock.age += dt;
        }
        locks.values().removeIf(lock -> !lock.seen);
    }

    private void drawIndicators(ViewportAPI viewport) {
        if (locks.isEmpty() || !showTargets()) return;
        float pixel = viewport.convertScreenWidthToWorldWidth(1f);
        float pixelsPerUnit = 1f / Math.max(.001f, pixel);
        float density = Math.min(1f, Math.max(0, locks.size() - 5) * .05f);
        reticle.begin(viewport.getAlphaMult() * (.94f - .26f * density));
        try {
            for (var entry : locks.entrySet()) {
                CombatEntityAPI target = entry.getKey();
                Vector2f at = target.getLocation();
                if (target.isExpired() || !viewport.isNearViewport(at, 88f*pixel)) continue;
                float size = pixel * Moci_ExcelsiorReactor.indicatorPixels(target, pixelsPerUnit);
                drawLock(at, size, pixel, entry.getValue().age);
            }
        } finally { reticle.end(); }
    }

    /** 四角转过四分之一圈收紧。中心透明，内环持续转动，刻度始终朝向四个正方向。 */
    private void drawLock(Vector2f at, float size, float pixel, float age) {
        float u = Math.max(0, 1 - age*(1f/.28f));
        float radius = size * (.36f + .18f*u*u);
        float flash = age>.28f && age<.5f && ((int)(20*age)&1)!=0 ? .56f : 1f;
        float turn = u*u*(float)(Math.PI*.5), q = (float)Math.cos(turn), w = (float)Math.sin(turn);
        float phi = 1.4f*age, cx = (float)Math.cos(phi), cy = (float)Math.sin(phi);
        float dx = 1f, dy = 0;
        for (int j = 0; j < 4; j++) {
            reticle.reset();
            for (int k = 0; k < 3; k++) {
                float x = radius*(k==0 ? .57f : 1f), y = radius*(k==2 ? .57f : 1f);
                reticle.point(at.x+q*x-w*y, at.y+w*x+q*y, pixel*1.52f, flash*(k==1 ? 1f : .48f));
            }
            reticle.stroke(VIOLET, 2.55f, .54f);
            reticle.stroke(CORNER, 1.07f, .94f);
            reticle.reset();
            float rx = cx, ry = cy;
            for (int m = 0; m <= 10; m++) {
                reticle.point(at.x+size*.22f*rx, at.y+size*.22f*ry, pixel*1.23f,
                        flash*(float)Math.sin((m+.5f)*(Math.PI/11)));
                float nx = rx*.99449256f-ry*.10480717f;
                ry = rx*.10480717f+ry*.99449256f;
                rx = nx;
            }
            reticle.stroke(VIOLET, 2.7f, .57f);
            reticle.stroke(VIOLET, 1.14f, 1.06f);
            reticle.reset();
            reticle.point(at.x+dx*.27f*size, at.y+dy*.27f*size, pixel*1.41f, flash);
            reticle.point(at.x+dx*.34f*size, at.y+dy*.34f*size, pixel*1.2f, flash*.26f);
            reticle.stroke(CORNER, 1, .83f);
            float tmp = q; q = -w; w = tmp;
            tmp = cx; cx = -cy; cy = tmp;
            tmp = dx; dx = -dy; dy = tmp;
        }
    }

    private void drawRail(float alpha, Vector2f center) {
        // Follow the current roll, not the pose in which the shot was spawned.
        int index = pose.frame().index;
        float progress = Math.min(4f, railAge * 32f);
        int key = (int) progress;
        float blend = progress - key;
        float fade = Math.min(1f, (.26f - railAge) * (1f / .135f));
        float strength = alpha * (.72f + .056f * firingBand.ordinal()) * fade * fade;
        rail.setAngle(ship.getFacing() - 90f);
        rail.setTexX(((index & 15) * 64 + 2) * (1f / 1024f));
        int row = (index >> 4) * 5 + key;
        drawRailCell(center, row, strength * (1f - blend));
        if (blend > 0f) drawRailCell(center, row + 1, strength * blend);
    }

    private void drawRailCell(Vector2f center, int row, float strength) {
        rail.setTexY((row * 64 + 2) * (1f / 1024f));
        rail.setAlphaMult(strength);
        rail.renderAtCenter(center.x, center.y);
    }

    private void drawPhase(Vector2f center, int row, int column, float strength) {
        if (strength <= 0f) return;
        Moci_ExcelsiorPose.Frame.selectCell(phase, column, row);
        phase.setAlphaMult(strength);
        phase.renderAtCenter(center.x, center.y);
    }

    private void drawExhaust(float alpha, Vector2f center) {
        ShipEngineControllerAPI motors = ship.getEngineController();
        if (motors == null || motors.isDisabled() || motors.isFlamedOut()) return;
        Moci_ExcelsiorPose.Frame frame = pose.frame();
        float rad = (float) Math.toRadians(ship.getFacing());
        float c = (float) Math.cos(rad), s = (float) Math.sin(rad);
        float pitch = Math.abs(frame.cosPitch);
        float throttle = motors.isAccelerating() ? 1f : motors.isAcceleratingBackwards() ? .28f : .56f;
        for (int i = 0; i < Math.min(3, motors.getShipEngines().size()); i++) {
            if (motors.getShipEngines().get(i).isDisabled()) continue;
            float x = frame.jets[i * 2], y = frame.jets[i * 2 + 1];
            float px = center.x + x * c - y * s, py = center.y + x * s + y * c;
            float width = i == 0 ? 21f : 14f;
            float length = (i == 0 ? 58f : 37f) * throttle * (.13f + .87f * pitch)
                    * (1f + .065f * (float) Math.sin(time * 51f + i));
            float spread = (i == 0 ? 0f : i == 1 ? -8f : 8f) * frame.cosRoll;
            flame.setAngle(ship.getFacing() - 90f + spread + (frame.cosPitch < 0 ? 180f : 0f));
            flame.setAlphaMult(alpha * (.4f + .45f * pitch));
            flame.setColor(JET);
            flame.setSize(width, length);
            flame.setCenter(.5f * width, .95f * length);
            flame.renderAtCenter(px, py);
            flame.setColor(WHITE);
            flame.setSize(.5f * width, .42f * length);
            flame.setCenter(.25f * width, .4f * length);
            flame.renderAtCenter(px, py);
        }
    }
}
