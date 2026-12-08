package data.scripts.weapons.render;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.graphics.SpriteAPI;
import org.lwjgl.util.vector.Vector2f;

/** B-version muzzle, shell and proximity burst. Smoke darkens the scene; light is additive. */
public final class Moci_YamatoType3Visuals extends BaseCombatLayeredRenderingPlugin {
    private enum Clip {
        // Atlas origin (top left), cell size, columns, frames, fps, lifetime and axial offset.
        MUZZLE(0, 576, 128, 160, 16, 31, 36, .85f, 32f),
        SHELL(0, 896, 64, 32, 1, 1, 0, 0f, -8f),
        BURST(0, 0, 192, 192, 10, 30, 27, 1.09f, 0f);

        final int x, y, width, height, columns, frames, fps;
        final float duration, offset;

        Clip(int x, int y, int width, int height, int columns, int frames, int fps,
             float duration, float offset) {
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
            this.columns = columns;
            this.frames = frames;
            this.fps = fps;
            this.duration = duration;
            this.offset = offset;
        }
    }

    private final Clip clip;
    private final SpriteAPI smoke;
    private final SpriteAPI light;
    private final Vector2f drift;
    private final DamagingProjectileAPI shell;
    private float age;

    private Moci_YamatoType3Visuals(Clip clip, Vector2f drift, DamagingProjectileAPI shell) {
        super(CombatEngineLayers.ABOVE_SHIPS_AND_MISSILES_LAYER);
        this.clip = clip;
        this.drift = drift;
        this.shell = shell;
        smoke = clip == Clip.SHELL ? null : Global.getSettings().getSprite("mociYamatoType3", "smoke");
        light = Global.getSettings().getSprite("mociYamatoType3", "light");
        light.setAdditiveBlend();
    }

    public static void onFire(CombatEngineAPI engine, DamagingProjectileAPI shell, Vector2f shipVelocity) {
        new Moci_YamatoType3Visuals(Clip.MUZZLE, new Vector2f(shipVelocity), null)
                .place(engine, shell.getLocation(), shell.getFacing());
        new Moci_YamatoType3Visuals(Clip.SHELL, null, shell)
                .place(engine, shell.getLocation(), shell.getFacing());
    }

    public static void burst(CombatEngineAPI engine, Vector2f center, float angle) {
        new Moci_YamatoType3Visuals(Clip.BURST, null, null).place(engine, center, angle);
    }

    private void place(CombatEngineAPI engine, Vector2f point, float angle) {
        CombatEntityAPI anchor = engine.addLayeredRenderingPlugin(this);
        anchor.getLocation().set(point);
        anchor.setFacing(angle);
    }

    public static SpriteAPI warmupSprite() {
        SpriteAPI sprite = Global.getSettings().getSprite("mociYamatoType3", "light");
        selectCell(sprite, 64, 896, 32, 16);
        return sprite;
    }

    private static void selectCell(SpriteAPI sprite, int x, int y, int width, int height) {
        sprite.setTexX(x * (1f / 2048f));
        sprite.setTexY((1024 - y - height) * (1f / 1024f));
        sprite.setTexWidth(width * (1f / 2048f));
        sprite.setTexHeight(height * (1f / 1024f));
    }

    @Override
    public float getRenderRadius() {
        return 150f;
    }

    @Override
    public boolean isExpired() {
        if (shell != null) {
            return shell.isExpired() || shell.didDamage() || !Global.getCombatEngine().isEntityInPlay(shell);
        }
        return age >= clip.duration;
    }

    @Override
    public void advance(float amount) {
        if (Global.getCombatEngine().isPaused()) return;
        age += amount;
        if (shell != null) {
            entity.getLocation().set(shell.getLocation());
            entity.setFacing(shell.getFacing());
        } else if (drift != null) {
            entity.getLocation().translate(drift.x * amount, drift.y * amount);
        }
    }

    @Override
    public void render(CombatEngineLayers layer, ViewportAPI viewport) {
        if (isExpired()) return;
        int frame = Math.min((int) (age * clip.fps), clip.frames - 1);
        int x = clip.x + frame % clip.columns * clip.width;
        int y = clip.y + frame / clip.columns * clip.height;
        float alpha = viewport.getAlphaMult();
        if (shell != null && shell.isFading()) alpha *= shell.getBrightness();
        Vector2f point = shell == null ? entity.getLocation() : shell.getLocation();
        float facing = shell == null ? entity.getFacing() : shell.getFacing();
        double angle = Math.toRadians(facing);
        float cx = point.x + (float) Math.cos(angle) * clip.offset;
        float cy = point.y + (float) Math.sin(angle) * clip.offset;
        if (smoke != null) draw(smoke, x, y, cx, cy, facing, alpha);
        draw(light, x, y, cx, cy, facing, alpha);
    }

    private void draw(SpriteAPI sprite, int x, int y, float cx, float cy, float facing, float alpha) {
        selectCell(sprite, x, y, clip.width, clip.height);
        sprite.setSize(clip.width, clip.height);
        sprite.setAngle(facing);
        sprite.setAlphaMult(alpha);
        sprite.renderAtCenter(cx, cy);
    }
}
