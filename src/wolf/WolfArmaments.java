package wolf;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.GameState;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.ui.Alignment;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;
import com.fs.starfarer.loading.specs.Q;
import com.fs.starfarer.loading.specs.g;
import data.hullmods.Moci_HullmodTooltip;

import java.awt.Color;

/** The selected armament belongs to the variant, including in refit previews and simulation copies. */
public final class WolfArmaments extends BaseHullMod {
    static final String HULL = "Moci_ASW_G_08";
    static final String VARIABLE = "Moci_wolf_variable_mace";
    static final String GIANT = "Moci_wolf_giant_mace";
    private static final String LAST_VARIABLE = "moci.wolf.lastVariableMace";
    private static final String LAST_GIANT = "moci.wolf.lastGiantMace";
    static final String DOCK = WolfClawStrike.ROOT + "mace-equip/giant-dock.png";
    static final String GIANT_SPRITE = WolfClawStrike.ROOT + "mace-equip/giant-hammer.png";
    static final float GIANT_WIDTH = 68f, GIANT_HEIGHT = 300f;

    static boolean giant(ShipAPI ship) {
        return ship != null && ship.getVariant() != null && HULL.equals(ship.getHullSpec().getHullId())
                && ship.getVariant().hasHullMod(GIANT);
    }

    // Light hulls take the full equipment difference. On a capital the bonus is only a few percent.
    static float impactWeight(ShipAPI attacker, ShipAPI target) {
        return giant(attacker) ? Math.min(1f, 300f / Math.max(1f, target.getMass())) : 0f;
    }
    static float pushGain(float weight) { return 1f + .12f * weight; }
    static float turnGain(float weight) { return 1f + .16f * weight; }

    static float pushGain(ShipAPI ship,float weight) {
        return pushGain(weight)*(1f+WolfLimitRelease.PUSH*WolfLimitRelease.level(ship));
    }
    static float turnGain(ShipAPI ship,float weight) {
        return turnGain(weight)*(1f+WolfLimitRelease.TURN*WolfLimitRelease.level(ship));
    }

    static float heavyPlate(ShipAPI target) {
        return Math.max(0f, Math.min(1f, (target.getHullSpec().getArmorRating()-1000f)/300f));
    }

    // These are multipliers on the hammer contact only. The engine still resolves armor,
    // shield efficiency, damage type and overload normally.
    static float hammerDamage(ShipAPI attacker, ShipAPI target, org.lwjgl.util.vector.Vector2f point,
                              float damage, boolean shield) {
        // Calibrated with the five-stage W chain against the standard Eagle.
        if (!giant(attacker)) {
            if (shield) return damage * .484f;
            return damage * (.530f - .046f * heavyPlate(target));
        }
        if (shield) return damage * .54f * 1.45f;
        // Extra force on exposed hull has diminishing returns against heavy plating.
        damage *= .64f - .10f * heavyPlate(target);
        ArmorGridAPI grid = target.getArmorGrid();
        float armor = 0f;
        if (grid != null) {
            int[] cell = grid.getCellAtLocation(point);
            if (cell == null) {
                var inward = org.lwjgl.util.vector.Vector2f.sub(target.getLocation(), point, null);
                if (inward.lengthSquared() > 0f) {
                    inward.normalise(); inward.scale(2f);
                    cell = grid.getCellAtLocation(org.lwjgl.util.vector.Vector2f.add(point,inward,null));
                }
            }
            if (cell != null) armor = Math.max(0f, Math.min(1f, grid.getArmorFraction(cell[0], cell[1])));
        }
        return damage * (1.25f + .25f * armor);
    }

    @Override public boolean isApplicableToShip(ShipAPI ship) {
        return ship != null && HULL.equals(ship.getHullSpec().getHullId());
    }

    @Override public boolean showInRefitScreenModPickerFor(ShipAPI ship) { return false; }
    @Override public int getDisplaySortOrder() { return 3000; }
    @Override public int getDisplayCategoryIndex() { return 2; }
    @Override public boolean shouldAddDescriptionToTooltip(ShipAPI.HullSize size, ShipAPI ship, boolean forSpec) {
        return false;
    }
    @Override public void addPostDescriptionSection(TooltipMakerAPI tooltip, ShipAPI.HullSize size,
                                                    ShipAPI ship, float width, boolean forSpec) {
        float pad = Moci_HullmodTooltip.PAD;
        float opad = Moci_HullmodTooltip.OPAD;
        Color hl = Misc.getHighlightColor();
        Color good = Misc.getPositiveHighlightColor();
        boolean isGiant = spec != null && GIANT.equals(spec.getId());

        if (isGiant) {
            tooltip.addPara(Moci_HullmodTooltip.text("Moci_wolf_armaments", "tooltip.t01", "单手持重型巨锤出击，大幅强化近战锤击威力与轻舰击退能力。"), pad);
            tooltip.addSectionHeading(Moci_HullmodTooltip.text("Moci_wolf_armaments", "tooltip.t02", "锤击伤害加成"), Alignment.MID, opad);
            Moci_HullmodTooltip.beginTable(tooltip, width,
                    "命中状态", 0.50f,
                    "基础伤害提升", 0.50f);
            tooltip.addRow(Alignment.MID, hl, Moci_HullmodTooltip.text("Moci_wolf_armaments", "tooltip.t03", "裸露结构"), Alignment.MID, good,  "+25%");
            tooltip.addRow(Alignment.MID, hl, Moci_HullmodTooltip.text("Moci_wolf_armaments", "tooltip.t04", "满状态装甲"), Alignment.MID, good,  "+50%");
            tooltip.addRow(Alignment.MID, hl, Moci_HullmodTooltip.text("Moci_wolf_armaments", "tooltip.t05", "护盾"), Alignment.MID, good,  "+45%");
            tooltip.addTable("", 0, Moci_HullmodTooltip.TABLE_TOP_PAD);
            tooltip.addPara(Moci_HullmodTooltip.text("Moci_wolf_armaments", "tooltip.t06", "%s 轻型目标受到更强的 %s 与 %s ，目标越重差距越小。"),
                    opad, new Color[]{hl, good, good},  "#", Moci_HullmodTooltip.text("Moci_wolf_armaments", "tooltip.t07", "击退"), Moci_HullmodTooltip.text("Moci_wolf_armaments", "tooltip.t08", "偏转"));
            tooltip.addPara(Moci_HullmodTooltip.text("Moci_wolf_armaments", "tooltip.t09", "%s 长按 %s 投锤换爪， %s 收锤； %s 投掷命中后按住 %s 再点右键可沿索追击。"),
                    pad, new Color[]{hl, hl, hl, hl, hl},  "#",  "1", Moci_HullmodTooltip.text("Moci_wolf_armaments", "tooltip.t10", "右键"), Moci_HullmodTooltip.text("Moci_wolf_armaments", "tooltip.t11", "S+右键"),  "S");
            tooltip.addPara(Moci_HullmodTooltip.text("Moci_wolf_armaments", "tooltip.t12", "%s 移除此插件可切换为 %s 。"), pad, new Color[]{hl, hl},  "#", Moci_HullmodTooltip.text("Moci_wolf_armaments", "tooltip.t13", "可变大锤"));
        } else {
            tooltip.addPara(Moci_HullmodTooltip.text("Moci_wolf_armaments", "tooltip.t14", "标准锤击威力，兼顾爪形与锤形自由切换。"), pad);
            tooltip.addSectionHeading(Moci_HullmodTooltip.text("Moci_wolf_armaments", "tooltip.t15", "操作与切换"), Alignment.MID, opad);
            tooltip.addPara(Moci_HullmodTooltip.text("Moci_wolf_armaments", "tooltip.t16", "%s 默认以 %s 出击，按 %s 收锤，按 %s 展锤。"),
                    pad, new Color[]{hl, hl, hl, hl},  "#", Moci_HullmodTooltip.text("Moci_wolf_armaments", "tooltip.t17", "锤形"),  "1",  "2");
            tooltip.addPara(Moci_HullmodTooltip.text("Moci_wolf_armaments", "tooltip.t12", "%s 移除此插件可切换为 %s 。"), pad, new Color[]{hl, hl},  "#", Moci_HullmodTooltip.text("Moci_wolf_armaments", "tooltip.t18", "巨锤武装"));
        }
    }

    /** Installed only on the Wolf hull. Removing the displayed 0 OP armament cycles to the other one. */
    public static final class Selector extends BaseHullMod {
        private static java.util.Set<String> generatedNames;
        private static boolean hasDefaultName(String name, String prefix) {
            if (name.isBlank()) return true;
            if (generatedNames == null) {
                var names = new java.util.HashSet<String>();
                try {
                    var groups = Global.getSettings().getMergedJSON("data/strings/ship_names.json");
                    for (var it = groups.keys(); it.hasNext();) {
                        var group = groups.getJSONArray((String) it.next());
                        for (int i = 0; i < group.length(); i++) names.add(group.getString(i));
                    }
                } catch (java.io.IOException | org.json.JSONException e) {
                    Global.getLogger(Selector.class).warn("Could not read the ship name pool", e);
                }
                generatedNames = names;
            }
            String base = name;
            if (prefix != null && name.startsWith(prefix + " ")) base = name.substring(prefix.length() + 1);
            else if (name.startsWith("ISS ")) base = name.substring(4);
            return generatedNames.contains(base) || generatedNames.contains(base.replaceFirst(" [IVXLCDM]+$", ""));
        }

        @Override public void advanceInCampaign(com.fs.starfarer.api.fleet.FleetMemberAPI member, float amount) {
            var sector = Global.getSector();
            if (sector == null || member == null || !HULL.equals(member.getHullSpec().getHullId())) return;
            var fleet = sector.getPlayerFleet();
            if (fleet == null || fleet.getFleetData() != member.getFleetData()) return;
            var data = sector.getPersistentData();
            String key = "moci.wolf.defaultName." + member.getId();
            String name = member.getShipName();
            if (data.containsKey(key) || name == null) return;
            if (hasDefaultName(name, fleet.getFaction().getShipNamePrefix())) member.setShipName("ASG-G-08");
            data.put(key, Boolean.TRUE);
        }

        @Override public void applyEffectsBeforeShipCreation(ShipAPI.HullSize size, MutableShipStatsAPI stats, String id) {
            ShipVariantAPI v = stats.getVariant();
            if (v == null || !HULL.equals(v.getHullSpec().getHullId())) return;
            // Older saved loadouts can still contain the pre-rename gun and its HUD group.
            if ("Moci_heavry_vulcan".equals(v.getWeaponId("HEAD_SOURCE"))) {
                ((com.fs.starfarer.loading.specs.HullVariantSpec)v).addWeapon("HEAD_SOURCE",
                        com.fs.starfarer.loading.Q.String("Moci_ASW_G_08_head"),true);
            }
            v.getWeaponGroups().removeIf(group -> group.getSlots().remove("HEAD_SOURCE") && group.getSlots().isEmpty());
            boolean normal = v.hasHullMod(VARIABLE), heavy = v.hasHullMod(GIANT);
            if (!normal && !heavy) {
                heavy = v.hasTag(LAST_VARIABLE);
                v.addMod(heavy ? GIANT : VARIABLE);
            } else if (normal && heavy) {
                heavy = !v.hasTag(LAST_GIANT);
                v.removeMod(heavy ? VARIABLE : GIANT);
            }
            v.removeTag(heavy ? LAST_VARIABLE : LAST_GIANT);
            v.addTag(heavy ? LAST_GIANT : LAST_VARIABLE);
            appearance(v, heavy && Global.getCurrentState() != GameState.COMBAT);
        }

        static void appearance(ShipVariantAPI v, boolean heavy) {
            g current = (g) v.getHullSpec();
            if (DOCK.equals(current.getSpriteName()) == heavy) return;
            // clone() deep-copies the sprite spec. Keep the hull id, slot layout and collision polygon.
            g copy = current.clone();
            if (heavy) {
                copy.setSpriteSpec(new Q(DOCK, 384f, 256f, 192f, 128f, current.getCollisionRadius(),
                        copy.getSpriteSpec().Ø00000()));
            } else {
                g stock = (g) Global.getSettings().getHullSpec(current.getHullId());
                copy.setSpriteSpec(stock.getSpriteSpec().Ö00000());
            }
            v.setHullSpecAPI(copy);
        }

        @Override public void applyEffectsAfterShipCreation(ShipAPI ship,String id) {
            if (!giant(ship)) return;
            try { Global.getSettings().loadTexture(DOCK); }
            catch(java.io.IOException ex) { throw new IllegalStateException(DOCK,ex); }
            var sprite = Global.getSettings().getSprite(DOCK);
            sprite.setSize(384f,256f);
            sprite.setCenter(192f,128f);
            ship.setSprite(sprite);
        }
    }
}
