package data.scripts.weapons.mech.vaisaga;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatEngineLayers;
import com.fs.starfarer.api.combat.CombatEntityAPI;
import com.fs.starfarer.api.combat.DamagingProjectileAPI;
import com.fs.starfarer.api.combat.OnFireEffectPlugin;
import com.fs.starfarer.api.combat.OnHitEffectPlugin;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.api.combat.listeners.ApplyDamageResultAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import data.scripts.combat.Moci_ProjectileVisuals;
import org.lwjgl.util.vector.Vector2f;

import java.awt.Color;

/** 触发弹只负责接收原生开火事件；所有飞刀、剑气和分身都是由引擎判定命中的独立实弹。 */
public final class Moci_VaisagaStrike implements OnFireEffectPlugin, OnHitEffectPlugin {
    private static final Color SILVER = new Color(228, 245, 255);
    private static final Color SCARLET = new Color(236, 61, 60);
    private static final Color STEEL = new Color(136, 193, 243);

    @Override
    public void onFire(DamagingProjectileAPI trigger, WeaponAPI weapon, CombatEngineAPI engine) {
        if (trigger == null || !"Moci_Vaisaga_trigger".equals(trigger.getProjectileSpecId())) return;
        engine.removeEntity(trigger);
        if (weapon != null && trigger.getSource() == weapon.getShip()) Moci_VaisagaCombat.start(weapon);
    }

    static void release(CombatEngineAPI engine, WeaponAPI source, float aim, Moci_VaisagaMove move, int tick) {
        ShipAPI ship = source.getShip();
        boolean second = tick > move.release;
        switch (move) {
            case KNIFE -> {
                for (int i = -1; i <= 1; i++) {
                    fire(engine, source, aim, "knife", 49f, i * 7f, i * 2.4f);
                }
            }
            case WAVE -> fire(engine, source, aim, second ? "wave" : "edge", 50f, 0f, 0f);
            case FLURRY -> fire(engine, source, aim, "flurry", 24f, 0f, 0f);
            case CLAW -> fire(engine, source, aim, "claw", 24f, 0f, 0f);
        }
        var fog = engine.getFogOfWar(0);
        if (ship.getOwner() == 0 || fog == null || fog.isVisible(ship)) {
            float pitch = switch (move) {
                case KNIFE -> 1.4f;
                case WAVE -> second ? .76f : 1.18f;
                case FLURRY -> .65f;
                case CLAW -> .93f;
            };
            Global.getSoundPlayer().playSound("soe_swish", pitch, .8f, ship.getLocation(), ship.getVelocity());
        }
    }

    private static void fire(CombatEngineAPI engine, WeaponAPI weapon, float aim, String art,
                             float forward, float left, float offset) {
        ShipAPI ship = weapon.getShip();
        double rad = Math.toRadians(aim);
        float x = (float) Math.cos(rad), y = (float) Math.sin(rad);
        Vector2f origin = ship.getLocation();
        Vector2f at = new Vector2f(origin.x + forward * x - left * y, origin.y + forward * y + left * x);
        CombatEntityAPI entity = engine.spawnProjectile(ship, weapon, Moci_VaisagaMove.PREFIX + art + "_round",
                at, aim + offset, ship.getVelocity());
        if (entity instanceof DamagingProjectileAPI shot) {
            Moci_ProjectileVisuals.attach(engine, shot, new Projection(shot, art, aim + offset, origin));
        }
    }

    /** 刀尖与引擎弹头对齐。图上的披风留在分身后方，不参与射程或碰撞判定。 */
    private static final class Projection extends Moci_ProjectileVisuals.Effect {
        private final DamagingProjectileAPI shot;
        private final SpriteAPI sprite;
        private final float heading, radius, length, inset, texHeight, texY;
        private final float startX, startY;
        private final boolean luminous;

        Projection(DamagingProjectileAPI shot, String art, float heading, Vector2f origin) {
            this.shot = shot;
            this.heading = heading;
            startX = origin.x;
            startY = origin.y;
            sprite = Global.getSettings().getSprite("mociVaisaga", art);
            inset = switch (art) {
                case "wave" -> 14f;
                case "flurry" -> 5f;
                default -> 1f;
            };
            length = sprite.getHeight();
            texY = sprite.getTexY();
            texHeight = sprite.getTexHeight();
            radius = length + sprite.getWidth() * .5f;
            luminous = art.equals("edge") || art.equals("wave");
        }

        @Override public float getRenderRadius() { return radius; }

        @Override
        public void render(CombatEngineLayers layer, ViewportAPI view) {
            var fog = Global.getCombatEngine().getFogOfWar(0);
            if (shot.getOwner() != 0 && fog != null && !fog.isVisible(shot.getLocation())) return;
            float alpha = shot.getBrightness() * view.getAlphaMult();
            if (alpha <= .001f) return;
            sprite.setAngle((shot.getElapsed() > 0f ? shot.getFacing() : heading) - 90f);
            sprite.setAlphaMult(alpha);
            if (luminous) sprite.setAdditiveBlend();
            else sprite.setNormalBlend();
            Vector2f at = shot.getLocation();
            // 沿弹道从尖端显露原图。裁去仍在出手点后方的部分，不能把整条红披风压缩在刀尖上。
            float dx = at.x - startX, dy = at.y - startY;
            float distance2 = dx * dx + dy * dy;
            float visible = distance2 >= length * length ? length
                    : Math.min(length, (float) Math.sqrt(distance2) + inset);
            float span = texHeight * (visible / length);
            sprite.setTexY(texY + texHeight - span);
            sprite.setTexHeight(span);
            sprite.setHeight(visible);
            sprite.setCenter(sprite.getWidth() * .5f, visible - inset);
            sprite.renderAtCenter(at.x, at.y);
        }
    }

    @Override
    public void onHit(DamagingProjectileAPI shot, CombatEntityAPI target, Vector2f point, boolean shieldHit,
                      ApplyDamageResultAPI result, CombatEngineAPI engine) {
        if (shot == null || target == null || point == null || !engine.getViewport().isNearViewport(point, 180f)) return;
        var fog = engine.getFogOfWar(0);
        if (fog != null && !fog.isVisible(point)) return;
        String id = shot.getProjectileSpecId();
        boolean large = "Moci_Vaisaga_flurry_shot".equals(id) || "Moci_Vaisaga_claw_shot".equals(id);
        float size = large ? 56f : 21f;
        engine.addHitParticle(point, target.getVelocity(), size, 1f, .09f, SILVER);
        engine.addSmoothParticle(point, target.getVelocity(), size * 1.8f, .66f, .17f, shieldHit ? STEEL : SCARLET);
        if (large) Moci_ProjectileVisuals.world(engine, new Cut(point, target.getVelocity(), shot.getFacing(),
                "Moci_Vaisaga_claw_shot".equals(id), shieldHit));
    }

    /** 命中后留下的交叉斩痕或三道爪痕，脱离弹体独立消散；不另加伤害。 */
    private static final class Cut extends Moci_ProjectileVisuals.Effect {
        private final Vector2f at, drift;
        private final float heading, sideX, sideY;
        private final boolean claw;
        private final SpriteAPI streak = Global.getSettings().getSprite("mociVaisaga", "edge");
        private float age;

        Cut(Vector2f point, Vector2f velocity, float heading, boolean claw, boolean shieldHit) {
            at = new Vector2f(point);
            drift = new Vector2f(velocity);
            this.heading = heading;
            this.claw = claw;
            double rad = Math.toRadians(heading + 70f);
            sideX = (float) Math.cos(rad) * 11f;
            sideY = (float) Math.sin(rad) * 11f;
            streak.setAdditiveBlend();
            streak.setColor(shieldHit ? STEEL : new Color(255, 155, 145));
        }

        @Override public Vector2f center() { return at; }
        @Override public float getRenderRadius() { return 155f; }
        @Override public boolean isExpired() { return age >= .26f; }

        @Override public void advance(float amount) {
            age += amount;
            at.translate(drift.x * amount, drift.y * amount);
        }

        @Override public void render(CombatEngineLayers layer, ViewportAPI view) {
            for (int i = 0; i < 3; i++) {
                float t = (age - i * .036f) * 5.5f;
                if (t < 0f || t >= 1f) continue;
                float offset = claw ? i - 1 : 0f;
                float len = (claw ? 80f : 123f) * (.48f + t * .74f);
                float width = (claw ? 14f : 22f) * (1f - t);
                streak.setSize(width, len);
                streak.setCenter(width * .5f, len * .5f);
                streak.setAlphaMult((1f - t) * view.getAlphaMult());
                streak.setAngle(heading - 90f + (claw ? -20f : -55f + i * 58f));
                streak.renderAtCenter(at.x + sideX * offset, at.y + sideY * offset);
            }
        }
    }
}
