package data.scripts.gn;

import java.awt.Color;
import java.util.List;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.GameState;
import com.fs.starfarer.api.combat.BaseEveryFrameCombatPlugin;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatUIAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.api.input.InputEventAPI;

import data.hullmods.gn.Moci_GNFieldDefense_Script;
import data.scripts.util.Moci_TextLoader;
import org.lazywizard.lazylib.ui.FontException;
import org.lazywizard.lazylib.ui.LazyFont;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;

/** GN 力场的玩家状态栏和舰船浮动能量条。 */
public class Moci_GNFieldDefenseUI extends BaseEveryFrameCombatPlugin {
    private static final String UI_KEY = "Moci_GNFieldDefenseUI";
    private static final String TEXT_ID = "Moci_GNFieldDefenseUI";
    private static final float BAR_WIDTH = 60f, BAR_HEIGHT = 5f;
    private static final Color SHIELD_COLOR_FULL = new Color(100, 200, 255, 180);
    private static final Color SHIELD_COLOR_MID = new Color(255, 255, 100, 180);
    private static final Color SHIELD_COLOR_CRITICAL = new Color(255, 50, 50, 180);

    private Moci_FieldLabel shieldLabel, restartLabel;
    private boolean fontInitialized;

    public static void register() {
        CombatEngineAPI engine = Global.getCombatEngine();
        if (engine != null && !engine.getCustomData().containsKey(UI_KEY)) {
            Moci_GNFieldDefenseUI ui = new Moci_GNFieldDefenseUI();
            engine.addPlugin(ui);
            engine.getCustomData().put(UI_KEY, ui);
        }
    }

    @Override
    public void advance(float amount, List<InputEventAPI> events) {
        if (Global.getCurrentState().equals(GameState.TITLE)) {
            return;
        }

        CombatEngineAPI engine = Global.getCombatEngine();
        if (engine == null) {
            return;
        }

        // 检查UI状态：HUD隐藏或显示对话框时不渲染
        if (!engine.isUIShowingHUD() || engine.isUIShowingDialog()) {
            return;
        }

        ViewportAPI viewport = engine.getViewport();
        if (viewport == null) {
            return;
        }

        // 为玩家船只显示界面状态条（使用MagicLib）
        ShipAPI playerShip = engine.getPlayerShip();
        if (playerShip != null && Moci_GNFieldDefense_Script.hasShield(playerShip)) {
            Moci_GNFieldDefense_Script script = Moci_GNFieldDefense_Script.getInstance(playerShip);
            if (script != null) {
                float shieldLevel = script.getShield().getShieldLevel();
                float shieldCurrent = script.getShield().getCurrent();
                float shieldExtra = script.getShield().getExtra();
                float shieldCap = script.getShield().getShieldCap();

                // 使用MagicLib绘制界面状态条
                org.magiclib.util.MagicUI.drawInterfaceStatusBar(playerShip, shieldLevel, null, null,
                    shieldExtra / (shieldExtra + shieldCap),
                    Moci_TextLoader.getText(TEXT_ID, "status.interface_label", "GN Field"),
                    (int) (shieldCurrent + shieldExtra));
            }
        }
    }

    // 在 HUD 层绘制，避免 advance 中提交的浮条被随后的世界画面覆盖。
    @Override
    public void renderInUICoords(ViewportAPI ignored) {
        if (Global.getCurrentState() == GameState.TITLE) return;
        CombatEngineAPI engine = Global.getCombatEngine();
        if (engine == null || !engine.isUIShowingHUD() || engine.isUIShowingDialog()) return;
        ViewportAPI viewport = engine.getViewport();
        ShipAPI playerShip = engine.getPlayerShip();
        if (viewport == null || playerShip == null) return;
        CombatUIAPI ui = engine.getCombatUI();
        if (ui != null && (ui.isShowingCommandUI() || ui.isShowingDeploymentDialog())) return;
        ShipAPI target = playerShip.getShipTarget();
        float mouseX = viewport.convertScreenXToWorldX(Global.getSettings().getMouseX());
        float mouseY = viewport.convertScreenYToWorldY(Global.getSettings().getMouseY());
        float viewMult = viewport.getViewMult();
        boolean drawing = false;
        try {
            for (ShipAPI ship : engine.getShips()) {
                if (ship.isFighter() || !ship.isAlive() || ship.isHulk() || ship.isStationModule()
                        || !Moci_GNFieldDefense_Script.hasShield(ship)) continue;
                float radius = ship.getCollisionRadius();
                var pos = ship.getLocation();
                if (!viewport.isNearViewport(pos, radius + 500f)) continue;
                // 锁定目标完整显示。玩家座舰、鼠标悬停和视野内友军使用缩小模式。
                if (ship != target && ship != playerShip) {
                    float dx = mouseX - pos.x, dy = mouseY - pos.y, threshold = 50f + radius;
                    if (dx * dx + dy * dy >= threshold * threshold
                            && (ship.getOwner() != playerShip.getOwner() || !viewport.isNearViewport(pos, -radius * 1.25f)))
                        continue;
                }
                Moci_GNFieldDefense_Script script = Moci_GNFieldDefense_Script.getInstance(ship);
                if (script == null) continue;
                var shield = script.getShield();
                boolean broken = shield.isShieldBroken();
                float level = broken ? 0f : shield.getShieldLevel();
                if (!broken && !(level > 0f)) continue;

                // 保持原有浮标位置、取整和相互遮挡顺序。整组能量条只设置一次屏幕投影。
                float screenRadius = Math.min(150f, radius / viewMult);
                screenRadius = ship == target ? Math.max(50f, screenRadius) : screenRadius * .66f;
                float offset = screenRadius * .6f * 1.6666f;
                float panelX = viewport.convertWorldXtoScreenX(pos.x) + offset;
                float panelY = viewport.convertWorldYtoScreenY(pos.y) + offset + 3f;
                if (!drawing) {
                    beginBars();
                    drawing = true;
                    initFont();
                }
                if (broken) {
                    // 重启延迟和充能共用同一标签，详细进度留在原生状态栏。
                    if (restartLabel != null) restartLabel.draw(panelX - 1f, panelY + 18f + restartLabel.height,
                            SHIELD_COLOR_CRITICAL, ship.getAlphaMult());
                } else {
                    renderShieldBar(panelX, panelY + 22f, level, ship.getAlphaMult());
                }
            }
        } finally {
            if (drawing) {
                GL11.glMatrixMode(GL11.GL_MODELVIEW);
                GL11.glPopMatrix();
                GL11.glMatrixMode(GL11.GL_PROJECTION);
                GL11.glPopMatrix();
                GL11.glPopAttrib();
            }
        }
    }

    private static void beginBars() {
        float width = Global.getSettings().getScreenWidth(), height = Global.getSettings().getScreenHeight();
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_CURRENT_BIT
                | GL11.GL_TEXTURE_BIT | GL11.GL_TRANSFORM_BIT);
        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glPushMatrix();
        GL11.glLoadIdentity();
        GL11.glOrtho(0, width, 0, height, -1, 1);
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glPushMatrix();
        GL11.glLoadIdentity();
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
    }

    private void initFont() {
        if (fontInitialized) return;
        fontInitialized = true;
        LazyFont labelFont;
        try {
            labelFont = LazyFont.loadFont("graphics/fonts/victor10.fnt");
        } catch (FontException e) {
            Global.getLogger(Moci_GNFieldDefenseUI.class).warn("[MOCI-GN] 浮标字体加载失败，仅绘制能量条", e);
            return;
        }
        String title = Moci_TextLoader.getText(TEXT_ID, "status.label", "GN");
        shieldLabel = new Moci_FieldLabel(labelFont, title, true);
        restartLabel = new Moci_FieldLabel(labelFont,
                Moci_TextLoader.getText(TEXT_ID, "status.restart_label", "Restarting"), true);
    }

    private void renderShieldBar(float x, float y, float level, float alpha) {
        float left = (int)(x + 25f + 3f), bottom = (int)(y - 2f);
        float filled = (BAR_WIDTH - 1f) * level;
        Color color = getShieldColor(level);
        GL11.glBegin(GL11.GL_QUADS);
        GL11.glColor4ub((byte)0, (byte)0, (byte)0, (byte)(int)(127 * alpha));
        quad(left + 1f, bottom - 1f, filled);
        quad(left + BAR_WIDTH, bottom - 1f, 1f);
        GL11.glColor4ub((byte)color.getRed(), (byte)color.getGreen(), (byte)color.getBlue(), (byte)(int)(color.getAlpha() * alpha));
        quad(left, bottom, filled);
        quad(left + BAR_WIDTH - 1f, bottom, 1f);
        GL11.glEnd();
        if (shieldLabel != null) shieldLabel.draw(x - 1f, y - 4f + shieldLabel.height, color, alpha);
    }

    private static void quad(float x, float y, float width) {
        GL11.glVertex2f(x, y);
        GL11.glVertex2f(x, y + BAR_HEIGHT);
        GL11.glVertex2f(x + width, y + BAR_HEIGHT);
        GL11.glVertex2f(x + width, y);
    }

    // 低能量红色，半能量黄色，满能量蓝色。
    private static Color getShieldColor(float level) {
        if (level >= 1f) return SHIELD_COLOR_FULL;
        if (level == .5f) return SHIELD_COLOR_MID;
        if (level <= 0f) return SHIELD_COLOR_CRITICAL;
        Color a = level >= .5f ? SHIELD_COLOR_MID : SHIELD_COLOR_CRITICAL;
        Color b = level >= .5f ? SHIELD_COLOR_FULL : SHIELD_COLOR_MID;
        float t = level >= .5f ? (level - .5f) * 2f : level * 2f;
        int r = (int)(a.getRed() + (b.getRed() - a.getRed()) * t);
        int g = (int)(a.getGreen() + (b.getGreen() - a.getGreen()) * t);
        int blue = (int)(a.getBlue() + (b.getBlue() - a.getBlue()) * t);
        return new Color(r, g, blue, a.getAlpha());
    }
}
