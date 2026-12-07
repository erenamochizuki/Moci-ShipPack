package data.scripts.weapons.units;

import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.graphics.SpriteAPI;
import data.hullmods.mobilesuit.Moci_IField;
import org.lwjgl.util.vector.Vector2f;

/** Six cells beneath the animated binder. Coordinates are pixel centers on the left-front master. */
public class Moci_NZ666FunnelBay {
    private static final int[][] CELLS = {
        {86,74,77,80,95,83,84,89,97,93,86,100},
        {82,77,74,82,91,84,81,91,94,95,84,102},
        {80,80,71,86,89,87,78,95,93,96,83,104},
        {75,84,68,91,85,89,75,99,91,97,82,107},
        {68,90,61,100,77,96,68,108,86,100,76,113},
        {64,97,58,108,74,101,67,115,83,103,76,118},
        {60,104,57,114,70,106,66,120,80,109,76,121},
        {55,112,54,122,66,113,65,126,76,113,74,126},
        {51,125,52,135,63,125,64,137,73,120,74,132}
    };
    final WeaponAPI cover;
    final WeaponAPI command;
    WeaponAPI weapon;
    // Each native weapon is paired with exactly one destructible station module.

    public static boolean powered(WeaponAPI cover) {
        Object bay = cover.getShip().getCustomData().get(cover.getSlot().getId());
        return bay instanceof Moci_NZ666FunnelBay wing && wing.online();
    }

    boolean online() {
        return live && module.getParentStation() == cover.getShip() && module.isAlive()
                && !module.isHulk() && !module.isPhased() && weapon != null && !weapon.isDisabled()
                && !weapon.isPermanentlyDisabled() && !module.getFluxTracker().isOverloadedOrVenting();
    }

    int readyCount() {
        if (!online()) return 0;
        int ready = 0;
        for (Moci_NZ666Funnel cell : cells) if (cell.ready()) ready++;
        return ready;
    }
    final Moci_NZ666Funnel[] cells;
    final String slot;
    final boolean back, right;
    ShipAPI module;
    boolean live;
    int next;

    Moci_NZ666FunnelBay(WeaponAPI cover, WeaponAPI command) {
        this(cover, command, 6, cover.getSlot().getId().replaceFirst("_COVER$", ""));
        cover.getShip().setCustomData(cover.getSlot().getId(), this);
    }

    private Moci_NZ666FunnelBay(WeaponAPI cover, WeaponAPI command, int capacity, String slot) {
        this.command = command;
        this.cover = cover;
        this.slot = slot;
        right = slot.startsWith("WING_R");
        back = slot.endsWith("B");
        cells = new Moci_NZ666Funnel[capacity];
        for (int i = 0; i < cells.length; i++) cells[i] = new Moci_NZ666Funnel(this, i);
    }

    static final class Nightingale extends Moci_NZ666FunnelBay {
        private int docked = 5;
        private float launchAnimation;

        Nightingale(WeaponAPI launcher) {
            super(launcher, launcher, 5, launcher.getSlot().getId());
            weapon = launcher;
        }

        @Override boolean online() {
            return live && !weapon.isDisabled() && !weapon.isPermanentlyDisabled();
        }

        @Override void update(ShipAPI ship, float dt) {
            live = ship.isAlive() && !ship.isHulk();
            int occupied = 0;
            for (int i = 0; i < cells.length; i++) {
                cells[i].dock.set(weapon.getFirePoint(i));
                if (cells[i].drone == null) occupied++;
            }
            if (occupied < docked) launchAnimation = .5f;
            docked = occupied;
            var animation = weapon.getAnimation();
            animation.pause();
            int frame = launchAnimation > 0f ? 6 + Math.min(3, (int)((.5f-launchAnimation)*8f)) : (occupied+1)%6;
            animation.setFrame(frame);
            launchAnimation = Math.max(0f, launchAnimation-dt);
        }
    }

    void update(ShipAPI ship, float dt) {
        if (module == null || !module.isAlive() || module.getParentStation() != ship) {
            module = null;
            weapon = null;
            for (ShipAPI child : ship.getChildModulesCopy()) {
                if (child.isAlive() && child.getStationSlot() != null && child.getStationSlot().getId().equals(slot)) {
                    module = child;
                    for (WeaponAPI mount : child.getAllWeapons()) {
                        if ("WING_UNIT".equals(mount.getSlot().getId())) { weapon = mount; break; }
                    }
                    break;
                }
            }
        }
        // The wing's own I-field shuts down while its wing unit is knocked out.
        if (module != null)
            Moci_IField.setSuppressed(module, weapon == null || weapon.isDisabled() || weapon.isPermanentlyDisabled());
        int frame = cover.getAnimation().getFrame();
        live = module != null && module.getParentStation() == ship && module.isAlive()
                && module.getHitpoints() > 0 && frame >= 0 && frame < CELLS.length;
        if (!live) return;
        int[] row = CELLS[back ? 8 - frame : frame];
        SpriteAPI sprite = cover.getSprite();
        double angle = Math.toRadians(cover.getCurrAngle() - 90);
        float c = (float) Math.cos(angle), s = (float) Math.sin(angle);
        Vector2f origin = cover.getLocation();
        for (int i = 0; i < cells.length; i++) {
            int x = row[2*i], y = row[2*i+1];
            if (back) { x += 2; y = 245 - y; }
            if (right) x = 209 - x;
            float dx = (x + .5f) * sprite.getWidth() / 210 - sprite.getCenterX();
            float dy = (251.5f - y) * sprite.getHeight() / 252 - sprite.getCenterY();
            cells[i].dock.set(origin.x + dx*c - dy*s, origin.y + dx*s + dy*c);
        }
    }

    Moci_NZ666Funnel takeReady() {
        if (online()) for (int i = 0; i < cells.length; i++) {
            int cell = (next + i) % cells.length;
            if (!cells[cell].ready()) continue;
            next = (cell + 1) % cells.length;
            return cells[cell];
        }
        return null;
    }
}
