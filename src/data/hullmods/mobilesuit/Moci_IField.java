package data.hullmods.mobilesuit;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;

import org.lazywizard.lazylib.ui.FontException;
import org.lazywizard.lazylib.ui.LazyFont;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.util.vector.Vector2f;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BaseCombatLayeredRenderingPlugin;
import com.fs.starfarer.api.combat.BaseEveryFrameCombatPlugin;
import com.fs.starfarer.api.combat.BaseHullMod;
import com.fs.starfarer.api.combat.BeamAPI;
import com.fs.starfarer.api.combat.BoundsAPI;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatEngineLayers;
import com.fs.starfarer.api.combat.CombatEntityAPI;
import com.fs.starfarer.api.combat.CombatUIAPI;
import com.fs.starfarer.api.combat.DamageAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.api.combat.listeners.DamageTakenModifier;
import com.fs.starfarer.api.input.InputEventAPI;
import com.fs.starfarer.api.ui.Alignment;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;

import data.hullmods.Moci_HullmodTooltip;
import data.scripts.combat.optics.Moci_BeamDeflection;
import data.scripts.gn.Moci_FieldLabel;
import data.scripts.util.Moci_TextLoader;

/**
 * I 力场：被动的光束防护。
 * 谁装谁生效，力场贴着安装者自己的碰撞轮廓，只拦持续光束（BeamAPI），代价记在独立的能量条上。
 * 母舰装了不覆盖模块，模块要各自安装。弹丸、导弹、爆炸不在拦截范围内。
 */
public class Moci_IField extends BaseHullMod {
    private static final String TEXT_ID = "Moci_IField";
    private static final String KEY = "moci.ifield";
    private static final String PHASE_KEY = "moci.ifield.phaseReceiver";
    private static final String SUPPRESSED_KEY = "moci.ifield.suppressed";
    private static final String STATUS_ICON = "graphics/hullmods/Moci_antibeamcoating.png";

    /** 能量上限 = 安装者幅能容量 × 此系数。 */
    public static final float CAPACITY_PER_FLUX_CAPACITY = 1f;
    /** 每秒回复 = 安装者幅能耗散 × 此系数。 */
    public static final float REGEN_PER_FLUX_DISSIPATION = 1f;
    /** 拦截期间及之后这么多秒内不回复。 */
    public static final float REGEN_DELAY = 1f;
    /** 耗尽停机后，回复到上限的这个比例才重启。 */
    public static final float RESTART_FRACTION = 0.3f;
    /** 力场边界在碰撞轮廓外的距离（像素）。 */
    public static final float PADDING = 5f;

    // 瞬时 DPS 达到这个值时散射画成喷流，否则画成扇面。
    private static final float RIGID_DPS = 300f;
    // 引擎给的光束终点正好落在轮廓上，留一点余量避免浮点误差漏判。
    private static final float REACH_SLACK = 2f;

    /**
     * 让某个安装者的力场停机或恢复。能量照常回复，只是不拦截。
     * 供需要额外供能条件的机体使用，例如刹帝利的翼部武装离线。
     */
    public static void setSuppressed(ShipAPI ship, boolean suppressed) {
        if (suppressed) ship.setCustomData(SUPPRESSED_KEY, Boolean.TRUE);
        else ship.removeCustomData(SUPPRESSED_KEY);
    }

    /** 与 I 力场共用一次射线求交，只有光源一侧的第一艘船结算吸收。 */
    @FunctionalInterface
    public interface PhaseReceiver {
        void absorb(ShipAPI ship, BeamAPI beam, float x, float y, float dx, float dy, float dt);
    }

    public static void registerPhaseReceiver(CombatEngineAPI engine, ShipAPI ship, PhaseReceiver receiver) {
        if (!ship.getCustomData().containsKey(PHASE_KEY) && ship.isAlive()) {
            manager(engine).register(ship, receiver);
        }
    }

    @Override
    public void advanceInCombat(ShipAPI ship, float amount) {
        CombatEngineAPI engine = Global.getCombatEngine();
        if (engine == null || !ship.isAlive() || ship.getCustomData().containsKey(KEY)) return;
        manager(engine).register(ship, null);
    }

    private static Manager manager(CombatEngineAPI engine) {
        Manager manager = (Manager) engine.getCustomData().get(KEY);
        if (manager == null) {
            manager = new Manager(engine);
            engine.getCustomData().put(KEY, manager);
            engine.addPlugin(manager);
            engine.getListenerManager().addListener(manager);
        }
        return manager;
    }

    private static final class Field {
        final ShipAPI ship;
        final Moci_BeamDeflection scatter;
        float energy = -1f;
        float sinceIntercept = REGEN_DELAY;
        boolean depleted;
        float hitDistance, hitIncidence;

        final PhaseReceiver receiver;

        Field(ShipAPI ship, PhaseReceiver receiver) {
            this.ship = ship;
            this.receiver = receiver;
            this.scatter = receiver == null ? Moci_BeamDeflection.forSurface(ship) : null;
        }

        float capacity() {
            return Math.max(0f, ship.getFluxTracker().getMaxFlux() * CAPACITY_PER_FLUX_CAPACITY);
        }

        float regen() {
            return Math.max(0f, ship.getMutableStats().getFluxDissipation().getModifiedValue()
                    * REGEN_PER_FLUX_DISSIPATION);
        }

        float level() {
            float capacity = capacity();
            return capacity <= 0f ? 0f : Math.min(1f, Math.max(0f, energy) / capacity);
        }

        boolean active() {
            if (receiver != null) return ship.isPhased() && ship.isAlive() && !ship.isHulk();
            return !depleted && energy > 0f && ship.isAlive() && !ship.isHulk() && !ship.isPhased()
                    && !Boolean.TRUE.equals(ship.getCustomData().get(SUPPRESSED_KEY));
        }

        void advance(float dt) {
            float capacity = capacity();
            if (energy < 0f) energy = capacity;
            sinceIntercept += dt;
            if (sinceIntercept >= REGEN_DELAY) energy += regen() * dt;
            if (energy > capacity) energy = capacity;
            if (depleted && capacity > 0f && energy >= capacity * RESTART_FRACTION) depleted = false;
        }

        void drain(float amount) {
            sinceIntercept = 0f;
            energy -= amount;
            if (energy <= 0f) {
                energy = 0f;
                depleted = true;
            }
        }

        /**
         * 光线从 (fx, fy) 沿单位方向 (dx, dy) 前进，在 reach 距离内第一次穿过安装者碰撞轮廓的距离。
         * 没有穿过时返回正无穷。命中时顺带记下入射角余弦，供散射画面使用。
         */
        float entry(float fx, float fy, float dx, float dy, float reach) {
            Vector2f center = ship.getLocation();
            float ox = center.x - fx, oy = center.y - fy;
            float radius = ship.getCollisionRadius() + PADDING;
            float along = ox * dx + oy * dy;
            if (along < -radius || along > reach + radius) return Float.POSITIVE_INFINITY;
            float lateral = ox * dy - oy * dx;
            if (lateral > radius || lateral < -radius) return Float.POSITIVE_INFINITY;
            BoundsAPI bounds = ship.getExactBounds();
            if (bounds == null) return Float.POSITIVE_INFINITY;
            bounds.update(center, ship.getFacing());
            float best = Float.POSITIVE_INFINITY, incidence = 1f;
            for (BoundsAPI.SegmentAPI edge : bounds.getSegments()) {
                Vector2f p = edge.getP1(), q = edge.getP2();
                float ex = q.x - p.x, ey = q.y - p.y;
                float cross = dx * ey - dy * ex;
                if (cross > -0.00001f && cross < 0.00001f) continue;
                float px = p.x - fx, py = p.y - fy;
                float inverse = 1f / cross;
                float t = (px * ey - py * ex) * inverse;
                float u = (px * dy - py * dx) * inverse;
                if (t < 0f || t > reach || u < 0f || u > 1f || t >= best) continue;
                best = t;
                float lengthSquared = ex * ex + ey * ey;
                incidence = lengthSquared <= 0f ? 1f
                        : Math.min(1f, Math.abs(cross) / (float) Math.sqrt(lengthSquared));
            }
            hitIncidence = incidence;
            return best;
        }
    }

    private static final class Manager extends BaseEveryFrameCombatPlugin implements DamageTakenModifier {
        final CombatEngineAPI engine;
        final List<Field> fields = new ArrayList<>();
        private Bars bars;

        Manager(CombatEngineAPI engine) {
            this.engine = engine;
        }

        void register(ShipAPI ship, PhaseReceiver receiver) {
            if (receiver == null && bars == null) {
                bars = new Bars(this);
                engine.addLayeredRenderingPlugin(bars);
            }
            Field field = new Field(ship, receiver);
            fields.add(field);
            ship.setCustomData(receiver == null ? KEY : PHASE_KEY, field);
        }

        /** 沿光线最先碰到的、正在工作的敌对力场。命中距离和入射角记在返回的 Field 上。 */
        Field nearest(ShipAPI source, float fx, float fy, float dx, float dy, float reach) {
            Field found = null;
            float best = Float.POSITIVE_INFINITY;
            for (Field field : fields) {
                if (!field.active()) continue;
                if (source == null && field.receiver != null) continue;
                if (source != null && source.getOwner() == field.ship.getOwner()) continue;
                float t = field.entry(fx, fy, dx, dy, reach);
                if (t < best) {
                    best = t;
                    found = field;
                    field.hitDistance = t;
                }
            }
            return found;
        }

        @Override
        public void advance(float dt, List<InputEventAPI> events) {
            if (engine.isPaused() || dt <= 0f) return;
            boolean active = false;
            for (int i = fields.size() - 1; i >= 0; i--) {
                Field f = fields.get(i);
                if (!f.ship.isAlive() || !engine.isEntityInPlay(f.ship)) {
                    f.ship.removeCustomData(f.receiver == null ? KEY : PHASE_KEY);
                    fields.remove(i);
                    continue;
                }
                if (f.receiver == null) f.advance(dt);
                active |= f.active();
            }
            if (active) interceptBeams(dt);
            if (bars != null) maintainStatus();
        }

        private void interceptBeams(float dt) {
            for (BeamAPI beam : engine.getBeams()) {
                if (beam.getBrightness() <= 0f || beam.getWidth() <= 0f) continue;
                Vector2f from = beam.getFrom(), to = beam.getTo();
                float dx = to.x - from.x, dy = to.y - from.y;
                float length = (float) Math.sqrt(dx * dx + dy * dy);
                if (length < 0.001f) continue;
                float inverse = 1f / length;
                dx *= inverse;
                dy *= inverse;
                Field field = nearest(beam.getSource(), from.x, from.y, dx, dy, length + REACH_SLACK);
                if (field == null) continue;
                float stop = Math.max(0f, field.hitDistance - PADDING);
                if (field.receiver != null) {
                    float x = from.x + dx * stop, y = from.y + dy * stop;
                    beam.getTo().set(x, y);
                    field.receiver.absorb(field.ship, beam, x, y, dx, dy, dt);
                    continue;
                }
                float dps = field.scatter.intercept(beam, from.x + dx * stop, from.y + dy * stop, dx, dy,
                        field.hitIncidence, RIGID_DPS, field.ship);
                field.drain(dps * dt);
            }
        }

        private void maintainStatus() {
            ShipAPI player = engine.getPlayerShip();
            if (player == null || !player.isAlive()) return;
            int total = 0, online = 0;
            float energy = 0f, capacity = 0f;
            for (Field field : fields) {
                if (field.receiver != null) continue;
                if (field.ship != player && field.ship.getParentStation() != player) continue;
                total++;
                if (field.active()) online++;
                energy += Math.max(0f, field.energy);
                capacity += field.capacity();
            }
            if (total == 0) return;
            int percent = capacity <= 0f ? 0 : Math.round(100f * energy / capacity);
            engine.maintainStatusForPlayerShip(KEY, STATUS_ICON,
                    Moci_TextLoader.getText(TEXT_ID, "status.title"),
                    Moci_TextLoader.getText(TEXT_ID, "status.online") + " " + online + "/" + total
                            + "  " + percent + "%", online == 0);
        }

        // 引擎的伤害结算可能早于本帧截断光束终点，这里按光束起点到伤害点的线段再判一次。
        @Override
        public String modifyDamageTaken(Object param, CombatEntityAPI target, DamageAPI damage,
                                        Vector2f point, boolean shieldHit) {
            if (point == null || !(param instanceof BeamAPI beam)) return null;
            Vector2f from = beam.getFrom();
            float dx = point.x - from.x, dy = point.y - from.y;
            float length = (float) Math.sqrt(dx * dx + dy * dy);
            if (length < 0.001f) return null;
            float inverse = 1f / length;
            if (nearest(beam.getSource(), from.x, from.y, dx * inverse, dy * inverse,
                    length + REACH_SLACK) == null) return null;
            damage.getModifier().modifyMult(KEY, 0f);
            return KEY;
        }
    }

    /**
     * 玩家座舰和当前锁定目标身上每个力场的能量条，屏幕上大小固定。
     * 模块的条画在母舰外围、该模块的外侧；装在舰体上的画在舰体下方。
     */
    private static final class Bars extends BaseCombatLayeredRenderingPlugin {
        private static final float WIDTH = 44f, HEIGHT = 4f, BORDER = 1f, MARGIN = 16f, LABEL_GAP = 4f;
        private static final Color LABEL_COLOR = new Color(150, 205, 255);
        private Moci_FieldLabel label;
        final Manager manager;
        private final Vector2f anchor = new Vector2f();

        Bars(Manager manager) {
            super(CombatEngineLayers.ABOVE_SHIPS_AND_MISSILES_LAYER);
            this.manager = manager;
        }

        @Override
        public float getRenderRadius() {
            return 1000000f;
        }

        @Override
        public boolean isExpired() {
            return false;
        }

        @Override
        public void render(CombatEngineLayers layer, ViewportAPI view) {
            CombatEngineAPI engine = manager.engine;
            if (!engine.isUIShowingHUD() || engine.isUIShowingDialog()) return;
            CombatUIAPI ui = engine.getCombatUI();
            if (ui == null || ui.isShowingCommandUI() || ui.isShowingDeploymentDialog()) return;
            ShipAPI player = engine.getPlayerShip();
            if (player == null || manager.fields.isEmpty()) return;
            ShipAPI target = player.getShipTarget();
            float scale = view.getViewMult();
            float alpha = view.getAlphaMult();
            boolean drawing = false;
            try {
                for (Field field : manager.fields) {
                    if (field.receiver != null) continue;
                    ShipAPI root = field.ship.getParentStation() != null ? field.ship.getParentStation() : field.ship;
                    if (root != player && root != target) continue;
                    if (!field.ship.isAlive() || field.ship.isPhased()) continue;
                    place(field, scale);
                    if (!view.isNearViewport(anchor, WIDTH * scale)) continue;
                    if (!drawing) {
                        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_CURRENT_BIT
                                | GL11.GL_TEXTURE_BIT | GL11.GL_TRANSFORM_BIT);
                        drawing = true;
                        GL11.glMatrixMode(GL11.GL_MODELVIEW);
                        GL13.glActiveTexture(GL13.GL_TEXTURE0);
                        GL11.glDisable(GL11.GL_TEXTURE_2D);
                        GL11.glEnable(GL11.GL_BLEND);
                        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
                    }
                    draw(field, anchor.x, anchor.y, scale, alpha);
                    drawLabel(anchor.x - (WIDTH * 0.5f + BORDER + LABEL_GAP) * scale, anchor.y, scale);
                }
            } finally {
                if (drawing) GL11.glPopAttrib();
            }
        }

        // 把这根条的中心算到 anchor 里。模块：沿母舰中心指向模块轮廓中心的方向，放到模块最远点之外。
        private void place(Field field, float scale) {
            ShipAPI ship = field.ship, parent = ship.getParentStation();
            Vector2f center = parent != null ? parent.getLocation() : ship.getLocation();
            float sumX = 0f, sumY = 0f, farthest = 0f;
            int count = 0;
            BoundsAPI bounds = parent == null ? null : ship.getExactBounds();
            if (bounds != null) {
                bounds.update(ship.getLocation(), ship.getFacing());
                for (BoundsAPI.SegmentAPI edge : bounds.getSegments()) {
                    Vector2f p = edge.getP1();
                    float dx = p.x - center.x, dy = p.y - center.y;
                    sumX += dx;
                    sumY += dy;
                    count++;
                    farthest = Math.max(farthest, dx * dx + dy * dy);
                }
            }
            float lengthSquared = sumX * sumX + sumY * sumY;
            if (count == 0 || lengthSquared < 1f) {
                anchor.set(center.x, center.y - ship.getCollisionRadius() - MARGIN * scale);
                return;
            }
            float reach = ((float) Math.sqrt(farthest) + MARGIN * scale) / (float) Math.sqrt(lengthSquared);
            anchor.set(center.x + sumX * reach, center.y + sumY * reach);
        }

        // 文字标签画在条的左边，右端对齐到 right，竖直方向以 y 居中。
        private void drawLabel(float right, float y, float scale) {
            if (label == null) {
                try {
                    LazyFont font = LazyFont.loadFont("graphics/fonts/victor10.fnt");
                    // 中英文版共用的能量条标签，与左侧原生状态栏的本地化文本无关。
                    label = new Moci_FieldLabel(font, "I-Field", false);
                } catch (FontException e) {
                    throw new IllegalStateException("Cannot load the I-field label font", e);
                }
            }
            GL11.glPushMatrix();
            try {
                GL11.glTranslatef(right, y, 0f);
                GL11.glScalef(scale, scale, 1f);
                label.draw(-label.width, label.height * 0.5f, LABEL_COLOR, 1f);
            } finally {
                GL11.glPopMatrix();
            }
        }

        private static void draw(Field field, float x, float y, float scale, float alpha) {
            float halfWidth = WIDTH * 0.5f * scale, halfHeight = HEIGHT * 0.5f * scale, border = BORDER * scale;
            float level = field.level();
            boolean active = field.active();
            GL11.glBegin(GL11.GL_QUADS);
            GL11.glColor4f(0f, 0f, 0f, 0.55f * alpha);
            quad(x - halfWidth - border, y - halfHeight - border, x + halfWidth + border, y + halfHeight + border);
            if (active) {
                // 满能量偏蓝，能量越低越红。
                GL11.glColor4f(1f - 0.65f * level, 0.25f + 0.55f * level, 0.2f + 0.8f * level, 0.85f * alpha);
            } else {
                // 停机或等待重启时用灰色显示回充进度。
                GL11.glColor4f(0.6f, 0.6f, 0.6f, 0.7f * alpha);
            }
            quad(x - halfWidth, y - halfHeight, x - halfWidth + 2f * halfWidth * level, y + halfHeight);
            if (!active) {
                // 重启线：回充到这里力场才会重新工作。
                float mark = x - halfWidth + 2f * halfWidth * RESTART_FRACTION;
                GL11.glColor4f(1f, 1f, 1f, 0.8f * alpha);
                quad(mark - 0.5f * border, y - halfHeight, mark + 0.5f * border, y + halfHeight);
            }
            GL11.glEnd();
        }

        private static void quad(float x0, float y0, float x1, float y1) {
            GL11.glVertex2f(x0, y0);
            GL11.glVertex2f(x1, y0);
            GL11.glVertex2f(x1, y1);
            GL11.glVertex2f(x0, y1);
        }
    }

    @Override
    public String getDescriptionParam(int index, ShipAPI.HullSize hullSize) {
        return null;
    }

    @Override
    public boolean shouldAddDescriptionToTooltip(ShipAPI.HullSize hullSize, ShipAPI ship, boolean isForModSpec) {
        return false;
    }

    @Override
    public void addPostDescriptionSection(TooltipMakerAPI tooltip, ShipAPI.HullSize hullSize,
                                          ShipAPI ship, float width, boolean isForModSpec) {
        float pad = Moci_HullmodTooltip.PAD;
        float opad = Moci_HullmodTooltip.OPAD;
        Color hl = Misc.getHighlightColor();
        Color good = Misc.getPositiveHighlightColor();
        Color bad = Misc.getNegativeHighlightColor();

        tooltip.addPara(Moci_HullmodTooltip.text("Moci_IField", "tooltip.t01", "沿机体轮廓被动展开光束防护力场，消耗独立的力场能量拦截持续光束。"), pad);
        tooltip.addSectionHeading(Moci_HullmodTooltip.text("Moci_IField", "tooltip.t02", "力场参数"), Alignment.MID, opad);
        Moci_HullmodTooltip.beginTable(tooltip, width,
                "力场属性", 0.42f,
                "运行规则", 0.58f);
        tooltip.addRow(Alignment.MID, hl, Moci_HullmodTooltip.text("Moci_IField", "tooltip.t03", "能量上限 / 每秒回复"),
                Alignment.MID, good, Moci_HullmodTooltip.text("Moci_IField", "tooltip.t04", "等于舰船幅能容量 / 耗散"));
        tooltip.addRow(Alignment.MID, hl, Moci_HullmodTooltip.text("Moci_IField", "tooltip.t05", "拦截消耗"),
                Alignment.MID, hl, Moci_HullmodTooltip.text("Moci_IField", "tooltip.t06", "每1点光束伤害耗1点能量"));
        tooltip.addRow(Alignment.MID, hl, Moci_HullmodTooltip.text("Moci_IField", "tooltip.t07", "回复延迟 / 停机重启"),
                Alignment.MID, hl, (int) REGEN_DELAY + "秒后回复 / " + Math.round(RESTART_FRACTION * 100f) + "%重启");
        tooltip.addTable("", 0, Moci_HullmodTooltip.TABLE_TOP_PAD);
        tooltip.addPara(Moci_HullmodTooltip.text("Moci_IField", "tooltip.t08", "%s 仅拦截持续光束，对 %s 与 %s %s 。"),
                opad, new Color[]{hl, hl, hl, bad},  "#", Moci_HullmodTooltip.text("Moci_IField", "tooltip.t09", "弹丸"), Moci_HullmodTooltip.text("Moci_IField", "tooltip.t10", "导弹"), Moci_HullmodTooltip.text("Moci_IField", "tooltip.t11", "无效"));
    }

    @Override
    public Color getBorderColor() {
        return new Color(100, 150, 255);
    }

    @Override
    public Color getNameColor() {
        return new Color(120, 170, 255);
    }

    @Override
    public int getDisplaySortOrder() {
        return -1500;
    }
}
