package data.hullmods.ships.nadesico;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BaseHullMod;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipHullSpecAPI;
import com.fs.starfarer.api.combat.ShipVariantAPI;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;
import com.fs.starfarer.loading.specs.BaseWeaponSpec;
import com.fs.starfarer.loading.specs.HullVariantSpec;
import data.hullmods.Moci_HullmodTooltip;

/** 内置控制器只管理抚子 B 的舰首槽。当前炮组显示在内置栏，拆下时自动换装另一组。 */
public class Moci_GravityCannonRefit extends BaseHullMod {
    private static final String MOUNT = "Moci_GravityCannonMount";
    private static final String HULL = "Moci_Nadesico";
    private static final String BLAST_MOD = "Moci_GravityBlastRefit";
    private static final String STREAM_MOD = "Moci_GravityStreamRefit";
    private static final String WAS_BLAST = "moci_nadesico_gravity_blast";
    private static final String WAS_STREAM = "moci_nadesico_gravity_stream";
    private static final String SLOT = "MAIN_01";
    private static final String DEFAULT_CANNON = "Moci_GravityBlast";
    private static final String STREAM = "Moci_GravityStream";
    // 旧版默认炮。仍可能出现在别处复制来的配装里，同样允许被替换
    private static final String LEGACY = "Moci_GravityWaveCannon";

    @Override public int getDisplayCategoryIndex() { return 0; }
    @Override public int getDisplaySortOrder() { return -2000; }

    @Override
    public boolean showInRefitScreenModPickerFor(ShipAPI ship) {
        return false;
    }

    @Override
    public boolean isApplicableToShip(ShipAPI ship) {
        return ship != null && supports(ship.getHullSpec());
    }

    private static boolean supports(ShipHullSpecAPI hull) {
        return hull != null && hull.isBuiltInMod(MOUNT) && (HULL.equals(hull.getHullId())
                || HULL.equals(hull.getDParentHullId()) || (HULL + "_default_D").equals(hull.getHullId()));
    }

    @Override
    public void applyEffectsBeforeShipCreation(ShipAPI.HullSize size, MutableShipStatsAPI stats, String id) {
        if (!MOUNT.equals(id) || stats == null) return;
        ShipVariantAPI variant = stats.getVariant();
        if (variant == null || !supports(variant.getHullSpec())) return;
        String current = variant.getWeaponId(SLOT);
        if (current != null && !DEFAULT_CANNON.equals(current) && !STREAM.equals(current) && !LEGACY.equals(current)) return;

        // 改装重建时内置槽可能已经恢复成默认炮，故用装配自身的标签区分初次装配和拆除了哪一组。
        boolean blast = variant.hasHullMod(BLAST_MOD);
        boolean stream = variant.hasHullMod(STREAM_MOD);
        if (!blast && !stream) {
            stream = variant.hasTag(WAS_BLAST) || (!variant.hasTag(WAS_STREAM) && STREAM.equals(current));
            variant.addMod(stream ? STREAM_MOD : BLAST_MOD);
        } else if (blast && stream) {
            // 直接套用带引力奔流的装配时，预设中的默认炮组可能还在。
            variant.removeMod(BLAST_MOD);
        }
        String previous = stream ? WAS_BLAST : WAS_STREAM;
        String selected = stream ? WAS_STREAM : WAS_BLAST;
        if (variant.hasTag(previous)) variant.removeTag(previous);
        if (!variant.hasTag(selected)) variant.addTag(selected);

        String desired = stream ? STREAM : DEFAULT_CANNON;
        if (desired.equals(current)) return;

        // 0.98a's public two-argument overload skips built-ins. This overload writes only
        // this variant's slot entry, preserving the hull specification and the player's groups.
        BaseWeaponSpec spec = (BaseWeaponSpec) Global.getSettings().getWeaponSpec(desired);
        ((HullVariantSpec) variant).addWeapon(SLOT, spec, true);
    }

    @Override
    public boolean shouldAddDescriptionToTooltip(ShipAPI.HullSize hullSize, ShipAPI ship, boolean isForModSpec) {
        return spec == null || MOUNT.equals(spec.getId());
    }

    @Override
    public void addPostDescriptionSection(TooltipMakerAPI tooltip, ShipAPI.HullSize hullSize,
                                          ShipAPI ship, float width, boolean isForModSpec) {
        if (spec == null || MOUNT.equals(spec.getId())) return;
        boolean stream = STREAM_MOD.equals(spec.getId());
        String next = stream ? Moci_HullmodTooltip.getModName(BLAST_MOD, "重力冲击炮组")
                : Moci_HullmodTooltip.getModName(STREAM_MOD, "引力奔流炮组");
        tooltip.addPara(Moci_HullmodTooltip.text(spec.getId(), "tooltip.fire", stream
                        ? "五束平行的引力子流汇成一道光束，集中照射前方目标。"
                        : "九束引力子流呈扇形展开，可同时击中多个目标。"),
                Moci_HullmodTooltip.PAD);
        tooltip.addPara(Moci_HullmodTooltip.text(MOUNT, "tooltip.switch", "在装配界面拆下本炮组，即可换装 %s 。"),
                Moci_HullmodTooltip.OPAD, Misc.getHighlightColor(), next);
    }
}
