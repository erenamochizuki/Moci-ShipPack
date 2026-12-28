package data.shipsystems.scripts;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.combat.listeners.DamageTakenModifier;
import com.fs.starfarer.api.graphics.SpriteAPI;
import com.fs.starfarer.api.impl.combat.BaseShipSystemScript;
import com.fs.starfarer.api.input.InputEventAPI;
import com.fs.starfarer.api.util.Misc;
import data.scripts.util.Moci_TextLoader;
import data.scripts.weapons.render.Moci_ShaderManager;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL20;
import org.lwjgl.util.vector.Vector2f;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.lwjgl.opengl.GL11.*;

/** 米诺夫斯基粒子散布。只在系统升起、维持和收束期间干扰，重叠区域只结算一次。 */
public class Moci_MissileJammerSystemScript extends BaseShipSystemScript {
    public static final String playerSkillBanTag = "Moci_PlayerIgnoreJammer";
    static final float RANGE = 3000f;
    private static final String KEY = "Moci_MissileJammer";

    @Override
    public void apply(MutableShipStatsAPI stats, String id, State state, float effectLevel) {
        if (state != State.IN && state != State.ACTIVE && state != State.OUT) {
            unapply(stats, id);
            return;
        }
        CombatEngineAPI engine = Global.getCombatEngine();
        if (engine == null || !(stats.getEntity() instanceof ShipAPI ship) || !ship.isAlive()) return;
        Fields fields = (Fields) engine.getCustomData().get(KEY);
        boolean first = fields == null;
        if (first) {
            fields = new Fields();
            engine.getCustomData().put(KEY, fields);
            engine.addPlugin(fields);
        }
        Field field = fields.find(ship);
        if (field == null) {
            field = new Field(ship);
            fields.active.add(field);
        }
        if (first) engine.addLayeredRenderingPlugin(new MistLayer(fields));
        boolean on = state == State.IN || state == State.ACTIVE;
        if (on && !field.on) field.particles.burst(engine, ship);
        field.on = on;
    }

    @Override
    public void unapply(MutableShipStatsAPI stats, String id) {
        CombatEngineAPI engine = Global.getCombatEngine();
        if (engine == null || !(stats.getEntity() instanceof ShipAPI ship)) return;
        Fields fields = (Fields) engine.getCustomData().get(KEY);
        if (fields == null) return;
        Field field = fields.find(ship);
        if (field != null) fields.active.remove(field);
    }

    private static final class Field {
        final ShipAPI emitter;
        final Moci_MinovskyParticles particles = new Moci_MinovskyParticles();
        boolean on;

        Field(ShipAPI emitter) {
            this.emitter = emitter;
        }

        boolean covers(CombatEntityAPI entity) {
            // 本舰不受自己的散布影响，但会受到其他散布舰的干扰。
            return emitter != entity && Misc.getDistanceSq(emitter.getLocation(), entity.getLocation()) <= RANGE * RANGE;
        }
    }

    /** 全场共享一份受影响集合。由战斗插件回收，来源舰被立即移除时也不依赖它的回调。 */
    private static final class Fields extends BaseEveryFrameCombatPlugin {
        final List<Field> active = new ArrayList<>();
        final Map<ShipAPI, Interference> affected = new IdentityHashMap<>();
        final Set<MissileAPI> jammed = Collections.newSetFromMap(new IdentityHashMap<>());

        Field find(ShipAPI ship) {
            for (int i = 0; i < active.size(); i++) {
                if (active.get(i).emitter == ship) return active.get(i);
            }
            return null;
        }

        Field covering(CombatEntityAPI entity) {
            for (int i = 0; i < active.size(); i++) {
                Field field = active.get(i);
                if (field.covers(entity)) return field;
            }
            return null;
        }

        @Override
        public void advance(float amount, List<InputEventAPI> events) {
            CombatEngineAPI engine = Global.getCombatEngine();
            if (engine.isPaused()) return;
            for (int i = active.size() - 1; i >= 0; i--) {
                Field field = active.get(i);
                ShipAPI emitter = field.emitter;
                if (!emitter.isAlive() || !engine.isEntityInPlay(emitter)
                        || emitter.getSystem() == null || !emitter.getSystem().isActive()) {
                    active.remove(i);
                    continue;
                }
                field.particles.advance(amount);
                Iterator<Object> nearby = engine.getMissileGrid().getCheckIterator(
                        emitter.getLocation(), RANGE * 2f, RANGE * 2f);
                while (nearby.hasNext()) {
                    if (nearby.next() instanceof MissileAPI missile && !missile.isExpired()
                            && engine.isEntityInPlay(missile) && field.covers(missile) && jammed.add(missile)) {
                        missile.getEngineStats().getMaxTurnRate().modifyMult(KEY, 0f);
                    }
                }
            }

            jammed.removeIf(missile -> {
                if (!missile.isExpired() && engine.isEntityInPlay(missile) && covering(missile) != null) return false;
                missile.getEngineStats().getMaxTurnRate().unmodify(KEY);
                return true;
            });
            affected.values().removeIf(effect -> {
                ShipAPI ship = effect.ship;
                if (ship.isAlive() && engine.isEntityInPlay(ship) && covering(ship) != null) return false;
                effect.clear();
                return true;
            });
            if (active.isEmpty()) {
                engine.getCustomData().remove(KEY);
                engine.removePlugin(this);
                return;
            }
            for (ShipAPI target : engine.getShips()) {
                if (!target.isAlive() || !engine.isEntityInPlay(target)) continue;
                Field field = covering(target);
                if (field == null) continue;
                Interference effect = affected.get(target);
                if (effect == null) {
                    effect = new Interference(target, active);
                    affected.put(target, effect);
                    target.addListener(effect);
                }
                effect.update(engine, field.emitter);
            }
        }
    }

    /** 所有散布舰共用一次绘制，放在舰体和弹道下方。 */
    private static final class MistLayer extends BaseCombatLayeredRenderingPlugin {
        private final Fields fields;
        private SpriteAPI mist;
        private int program = -1;
        private int sampler;

        MistLayer(Fields fields) {
            super(CombatEngineLayers.BELOW_SHIPS_LAYER);
            this.fields = fields;
        }

        @Override
        public boolean isExpired() {
            CombatEngineAPI engine = Global.getCombatEngine();
            return engine == null || engine.getCustomData().get(KEY) != fields;
        }

        @Override
        public float getRenderRadius() {
            return Float.MAX_VALUE; // 每个作用域独立裁剪
        }

        @Override
        public void render(CombatEngineLayers layer, ViewportAPI view) {
            if (isExpired() || view.getAlphaMult() <= 0f) return;
            if (program == -1) {
                program = Moci_ShaderManager.getInstance().createShader("data/shaders/Moci_minovsky_mist.vert",
                        "data/shaders/Moci_minovsky_mist.frag", "Moci_minovsky_mist");
                if (program != 0) {
                    sampler = GL20.glGetUniformLocation(program, "field");
                }
            }
            // 不支持着色器时保留原生喷发及完整的系统效果。
            if (program == 0) return;
            FogOfWarAPI fog = Global.getCombatEngine().getFogOfWar(0);
            int previous = glGetInteger(GL20.GL_CURRENT_PROGRAM);
            int textureUnit = glGetInteger(GL13.GL_ACTIVE_TEXTURE);
            glPushAttrib(GL_ENABLE_BIT | GL_COLOR_BUFFER_BIT | GL_CURRENT_BIT | GL_TEXTURE_BIT);
            try {
                GL13.glActiveTexture(GL13.GL_TEXTURE0);
                glEnable(GL_TEXTURE_2D);
                glEnable(GL_BLEND);
                glDisable(GL_ALPHA_TEST);
                glDisable(GL_DEPTH_TEST);
                glDisable(GL_CULL_FACE);
                GL14.glBlendEquation(GL14.GL_FUNC_ADD);
                GL20.glUseProgram(program);
                GL20.glUniform1i(sampler, 0);
                glBlendFunc(GL_SRC_ALPHA, GL_ONE);
                if (mist == null) {
                    // 专用的无缝噪声图。由采样器处理重复，避免在着色器里取小数造成接缝处 mip 跳变。
                    mist = Global.getSettings().getSprite("mociFields", "mist");
                    mist.bindTexture();
                    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_REPEAT);
                    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_REPEAT);
                } else {
                    mist.bindTexture();
                }
                glBegin(GL_QUADS);
                try {
                    for (int i = 0; i < fields.active.size(); i++) {
                        Field field = fields.active.get(i);
                        ShipAPI ship = field.emitter;
                        if (!ship.isAlive() || ship.getSystem() == null || !view.isNearViewport(ship.getLocation(), RANGE)
                                || (ship.getOwner() != 0 && fog != null && !fog.isVisible(ship))) continue;
                        field.particles.draw(ship, view.getAlphaMult() * ship.getSystem().getEffectLevel());
                    }
                } finally {
                    glEnd();
                }
            } finally {
                glPopAttrib();
                GL13.glActiveTexture(textureUnit);
                GL20.glUseProgram(previous);
            }
        }
    }

    private static final class Interference implements DamageTakenModifier {
        final ShipAPI ship;
        final List<Field> fields;
        float multiplier = 1f;

        Interference(ShipAPI ship, List<Field> fields) {
            this.ship = ship;
            this.fields = fields;
        }

        void update(CombatEngineAPI engine, ShipAPI emitter) {
            float range = ship.hasTag(playerSkillBanTag) ? 1f : switch (ship.getHullSize()) {
                case CAPITAL_SHIP -> .5f;
                case CRUISER -> .55f;
                default -> .6f;
            };
            if (multiplier != range) setRange(range);
            if (ship == engine.getPlayerShip() && range < 1f) {
                ShipSystemSpecAPI spec = emitter.getSystem().getSpecAPI();
                String prefix = Moci_TextLoader.getText("code_Moci_MissileJammerSystemScript", "t001", "武器射程降低");
                engine.maintainStatusForPlayerShip(KEY, spec.getIconSpriteName(), spec.getName(),
                        prefix + Math.round((1f - range) * 100f) + "%", true);
            }
        }

        void setRange(float range) {
            MutableShipStatsAPI stats = ship.getMutableStats();
            multiplier = range;
            if (range == 1f) {
                stats.getBallisticWeaponRangeBonus().unmodify(KEY);
                stats.getEnergyWeaponRangeBonus().unmodify(KEY);
                stats.getMissileWeaponRangeBonus().unmodify(KEY);
            } else {
                stats.getBallisticWeaponRangeBonus().modifyMult(KEY, range);
                stats.getEnergyWeaponRangeBonus().modifyMult(KEY, range);
                stats.getMissileWeaponRangeBonus().modifyMult(KEY, range);
            }
        }

        void clear() {
            setRange(1f);
            ship.removeListener(this);
        }

        @Override
        public String modifyDamageTaken(Object param, CombatEntityAPI target, DamageAPI damage,
                                        Vector2f point, boolean shieldHit) {
            ShipAPI source = param instanceof DamagingProjectileAPI shot ? shot.getSource()
                    : param instanceof BeamAPI beam ? beam.getSource() : null;
            if (source == null) return null;
            boolean covered = false;
            for (int i = 0; i < fields.size(); i++) {
                Field field = fields.get(i);
                if (!field.covers(ship)) continue;
                if (field.covers(source)) return null;
                covered = true;
            }
            if (!covered) return null;
            damage.getModifier().modifyMult(KEY, .2f);
            return KEY;
        }
    }
}
