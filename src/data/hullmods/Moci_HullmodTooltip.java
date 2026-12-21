package data.hullmods;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.ui.Alignment;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;

import java.awt.Color;

/** Shared helpers for Moci hullmod tooltips (null-sector safe table theme and standard warning bar). */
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

    private Moci_HullmodTooltip() {}

    public static void addWarningHeading(TooltipMakerAPI tooltip, String title, float pad) {
        tooltip.addSectionHeading(title, WARN_TEXT, WARN_BG, Alignment.MID, pad);
    }

    /** Pairs of (String header, float widthFraction), safe in title/mission/codex screens where Sector is null. */
    public static void beginTable(TooltipMakerAPI tooltip, float width, Object... headersAndFractions) {
        boolean hasPlayer = Global.getSector() != null && Global.getSector().getPlayerFaction() != null;
        Color base = hasPlayer ? Misc.getBasePlayerColor() : FALLBACK_BASE;
        Color dark = hasPlayer ? Misc.getDarkPlayerColor() : FALLBACK_DARK;
        Color bright = hasPlayer ? Misc.getBrightPlayerColor() : FALLBACK_BRIGHT;
        Object[] cols = new Object[headersAndFractions.length];
        for (int i = 0; i < headersAndFractions.length; i += 2) {
            cols[i] = headersAndFractions[i];
            cols[i + 1] = width * ((Number) headersAndFractions[i + 1]).floatValue();
        }
        tooltip.beginTable(base, dark, bright, ROW_HEIGHT, cols);
    }
}
