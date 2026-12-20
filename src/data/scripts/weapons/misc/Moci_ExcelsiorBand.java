package data.scripts.weapons.misc;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.DamagingProjectileAPI;
import com.fs.starfarer.api.loading.ProjectileWeaponSpecAPI;
import java.awt.Color;

/** Discharge identity follows the round, including after a flux threshold or a ship change. */
public enum Moci_ExcelsiorBand {
    NEEDLE("_0", 0x279aff, 0xffe42b, 0xa9deff, 0xfff5a0, 0x1747ef, 0xff960b),
    FLASH("_4", 0x4384ff, 0xffb91c, 0xb0cdff, 0xffe786, 0x2933f3, 0xff6a03),
    SPLIT("_12", 0x6277ff, 0xff9013, 0xbfb4ff, 0xffd373, 0x4825ff, 0xff4904),
    HELIX("_24", 0x8472ff, 0xff6612, 0xcab9ff, 0xffba62, 0x602ae6, 0xf12601),
    ARC("_40", 0xa46fff, 0xff4014, 0xd7b5ff, 0xff9350, 0x7546ec, 0xe30c06),
    SURGE("_60", 0xc668ff, 0xff1810, 0xebc2ff, 0xff6a38, 0x8756e6, 0xc90708);

    private static final Moci_ExcelsiorBand[] BANDS = values();
    private final String railWeapon, rotaryWeapon;
    private final String railRound, rotaryRound;
    private final float arcChance, shieldBonus;
    private final Color rail, rotary, railCore, rotaryCore, railTail, rotaryTail;
    private final String cannonSound, rotarySound, shieldSound, impactSound;

    Moci_ExcelsiorBand(String suffix, int rail, int rotary, int railCore, int rotaryCore, int railTail, int rotaryTail) {
        railWeapon = Moci_FluxShuntOnFireEffect.RAIL + suffix;
        rotaryWeapon = Moci_FluxShuntOnFireEffect.ROTARY + suffix;
        railRound = Moci_FluxShuntOnFireEffect.RAIL + "_shot" + suffix;
        rotaryRound = Moci_FluxShuntOnFireEffect.ROTARY + "_shot" + suffix;
        arcChance = (.01f * (20 + 16 * ordinal()));
        shieldBonus = 20f + 12f * ordinal();
        this.rail = new Color(rail);
        this.rotary = new Color(rotary);
        this.railCore = new Color(railCore);
        this.rotaryCore = new Color(rotaryCore);
        this.railTail = new Color(railTail);
        this.rotaryTail = new Color(rotaryTail);
        cannonSound = "moci_wpn_excelsior_rail" + suffix;
        rotarySound = "moci_wpn_excelsior_rotary" + suffix;
        shieldSound = "moci_fx_excelsior_shield" + suffix;
        impactSound = "moci_fx_excelsior_impact" + suffix;
    }

    public static Moci_ExcelsiorBand at(int tier) { return BANDS[tier]; }

    public String weaponId(boolean rotary) { return rotary ? rotaryWeapon : railWeapon; }

    /** The installed mount is a free trigger. Only the six projectile weapon specs carry discharge costs. */
    public ProjectileWeaponSpecAPI spec(boolean rotary) {
        return (ProjectileWeaponSpecAPI) Global.getSettings().getWeaponSpec(weaponId(rotary));
    }

    public float cost(boolean rotary) {
        return spec(rotary).getEnergyPerShot();
    }

    public static Moci_ExcelsiorBand fromRound(String spec) {
        if (spec != null) {
            for (Moci_ExcelsiorBand band : BANDS) {
                if (spec.equals(band.railRound) || spec.equals(band.rotaryRound)) return band;
            }
        }
        return null;
    }

    /** Original beam widths were 9, 11, ... 19. Pull runtime particle scale from the actual .proj. */
    public float cannonScale(DamagingProjectileAPI shot) {
        var spec = shot.getProjectileSpec();
        return spec == null ? 1f : Math.max(.35f, Math.min(3f, spec.getWidth() / (9f + 2f * ordinal())));
    }

    public float arcChance() { return arcChance; }
    public float shieldBonus() { return shieldBonus; }
    public boolean isRotaryRound(String spec) { return rotaryRound.equals(spec); }
    public Color color(boolean mg) { return mg ? rotary : rail; }
    public Color core(boolean mg) { return mg ? rotaryCore : railCore; }
    public Color tail(boolean mg) { return mg ? rotaryTail : railTail; }
    public String discharge(boolean mg) { return mg ? rotarySound : cannonSound; }
    public String hit(boolean shield) { return shield ? shieldSound : impactSound; }
}
