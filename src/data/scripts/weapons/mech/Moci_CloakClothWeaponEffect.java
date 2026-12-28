package data.scripts.weapons.mech;

import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.EveryFrameWeaponEffectPlugin;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.WeaponAPI;
import data.scripts.visual.Moci_CloakClothRenderer;

/** CLOAK 保留装配界面的静态图，进入战斗后只绘制肩后的动态布面。 */
public final class Moci_CloakClothWeaponEffect implements EveryFrameWeaponEffectPlugin {
    @Override
    public void advance(float amount, CombatEngineAPI engine, WeaponAPI weapon) {
        if (engine == null || weapon == null || weapon.getSlot() == null || !"CLOAK".equals(weapon.getSlot().getId())) return;
        ShipAPI ship = weapon.getShip();
        if (ship == null || !ship.isAlive() || ship.isHulk() || !engine.isEntityInPlay(ship)) return;
        if (Moci_CloakClothRenderer.attach(engine, ship)) {
            var sprite = weapon.getSprite();
            if (sprite != null) sprite.setSize(0f, 0f);
        }
    }
}
