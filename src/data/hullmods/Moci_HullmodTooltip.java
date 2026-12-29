package data.hullmods;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.loading.HullModSpecAPI;
import com.fs.starfarer.api.ui.Alignment;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;
import data.scripts.util.Moci_TextLoader;

import java.awt.Color;

/**
 * Shared helpers for Moci hullmod tooltips:
 * - Null-sector safe player colors, section headings, and native tables
 * - Standard red warning heading
 * - Live localized display-name lookup for vanilla and mod hullmods
 */
public final class Moci_HullmodTooltip {
    public static final float PAD = 3f;
    public static final float OPAD = 10f;
    public static final float TABLE_TOP_PAD = 6f;
    public static final float ROW_HEIGHT = 20f;

    private static final Color FALLBACK_BASE = new Color(70, 200, 255);
    private static final Color FALLBACK_DARK = new Color(31, 94, 112);
    private static final Color FALLBACK_BRIGHT = new Color(170, 222, 255);
    private static final Color WARN_TEXT = new Color(255, 150, 150, 255);
    private static final Color WARN_BG = new Color(200, 0, 0, 150);
    private static final Color PHASE_TEXT = new Color(195, 175, 215, 255);
    private static final Color PHASE_BG = new Color(82, 62, 108, 150);
    private static final Color SYSTEM_TEXT = new Color(151, 255, 0, 255);
    private static final Color SYSTEM_BG = new Color(160, 255, 0, 50);

    private Moci_HullmodTooltip() {}

    public static Color getPlayerBaseColor() {
        return hasPlayerFaction() ? Misc.getBasePlayerColor() : FALLBACK_BASE;
    }

    public static Color getPlayerDarkColor() {
        return hasPlayerFaction() ? Misc.getDarkPlayerColor() : FALLBACK_DARK;
    }

    public static Color getPlayerBrightColor() {
        return hasPlayerFaction() ? Misc.getBrightPlayerColor() : FALLBACK_BRIGHT;
    }

    private static boolean hasPlayerFaction() {
        return Global.getSector() != null && Global.getSector().getPlayerFaction() != null;
    }

    public static void addWarningHeading(TooltipMakerAPI tooltip, String title, float pad) {
        tooltip.addSectionHeading(title, WARN_TEXT, WARN_BG, Alignment.MID, pad);
    }

    public static void addPhaseSectionHeading(TooltipMakerAPI tooltip, String title, float pad) {
        tooltip.addSectionHeading(title, PHASE_TEXT, PHASE_BG, Alignment.MID, pad);
    }

    public static void addSystemSectionHeading(TooltipMakerAPI tooltip, String title, float pad) {
        tooltip.addSectionHeading(title, SYSTEM_TEXT, SYSTEM_BG, Alignment.MID, pad);
    }

    public static void addPlayerSectionHeading(TooltipMakerAPI tooltip, String title, float pad) {
        tooltip.addSectionHeading(title, getPlayerBaseColor(), getPlayerDarkColor(), Alignment.MID, pad);
    }

    /** Pairs of (String header, float widthFraction), safe in title/mission/codex screens where Sector is null. */
    public static void beginTable(TooltipMakerAPI tooltip, float width, Object... headersAndFractions) {
        Color base = getPlayerBaseColor();
        Color dark = getPlayerDarkColor();
        Color bright = getPlayerBrightColor();
        Object[] cols = new Object[headersAndFractions.length];
        for (int i = 0; i < headersAndFractions.length; i += 2) {
            cols[i] = headersAndFractions[i];
            cols[i + 1] = width * ((Number) headersAndFractions[i + 1]).floatValue();
        }
        tooltip.beginTable(base, dark, bright, ROW_HEIGHT, cols);
    }

    /**
     * Reads externalized hullmod text from Moci_Hullmod_Texts.json with safe fallback.
     */
    public static String text(String textId, String key, String fallback) {
        return Moci_TextLoader.getText(textId, key, fallback);
    }

    /**
     * Reads the live localized display name of a vanilla or mod hullmod from game specs.
     * Falls back safely when Global.getSettings() is unavailable or the hullmod is not loaded.
     */
    public static String getModName(String hullModId, String fallback) {
        if (hullModId != null && !hullModId.isEmpty() && Global.getSettings() != null) {
            try {
                HullModSpecAPI spec = Global.getSettings().getHullModSpec(hullModId);
                if (spec != null && spec.getDisplayName() != null && !spec.getDisplayName().trim().isEmpty()) {
                    return spec.getDisplayName().trim();
                }
            } catch (Exception ignored) {
                // Unknown/optional hullmod id or headless stub without loaded specs
            }
        }
        return (fallback != null && !fallback.isEmpty()) ? fallback : (hullModId != null ? hullModId : "");
    }
}
