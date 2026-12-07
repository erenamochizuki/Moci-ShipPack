package xi.arsenal;

import data.scripts.weapons.units.Moci_MsRifleModes;

import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.graphics.SpriteAPI;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import org.lwjgl.util.vector.Vector2f;

/** Align the installed Hi-Nu gun and its native aperture after the arm has moved. */
public final class HiNuRifleBraceEffect implements EveryFrameWeaponEffectPluginWithAdvanceAfter,
        WeaponEffectPluginWithInit {
    private final Map<Vector2f,Vector2f> bazookaOffsets = new IdentityHashMap<>();
    private WeaponAPI gun;
    private boolean prepared, bazooka;
    private float writtenX, writtenY;
    private long reconciliations;

    @Override public void init(WeaponAPI weapon) {
        if (gun != null && gun != weapon) throw new IllegalStateException("Shared Hi-Nu gun callback");
        gun = weapon;
    }

    private void prepare() {
        ZetaRifleMount.detach(gun);
        bazooka = HiNuGripAnchors.BAZOOKA.weaponId().equals(gun.getId());
        if (bazooka) {
            var spec = gun.getSpec();
            for (var offsets : List.of(spec.getTurretFireOffsets(), spec.getHardpointFireOffsets(),
                    spec.getHiddenFireOffsets())) {
                for (Vector2f offset : offsets) bazookaOffsets.put(offset, new Vector2f(offset));
            }
        }
        prepared = true;
    }

    @Override public void advance(float dt, CombatEngineAPI engine, WeaponAPI weapon) {
        if (gun == null) init(weapon);
        if (engine == null || engine.isPaused()) return;
        // 普通海牛：点射 / 蓄力照射控制器由步枪自己惰性登记（右臂展开炮试装型不登记）。
        Moci_MsRifleModes.ensure(weapon.getShip());
        Moci_MsRifleModes.beforeWeapon(weapon);
        reconcile();
    }

    @Override public void advanceAfter(float dt, CombatEngineAPI engine, WeaponAPI weapon) {
        if (engine == null || engine.isPaused()) return;
        Moci_MsRifleModes.afterWeapon(weapon);
        RifleBracedPose pose = RifleBracedPose.instance(weapon.getShip());
        if (pose != null) pose.applyAll();
        else reconcile();
    }

    public void reconcile() {
        // Native init can run before the rest of the hull's weapons are present.
        if (gun == null || HiNuHandCannon.instance(gun.getShip()) == null && Moci_MsRifleModes.instance(gun.getShip()) == null) return;
        if (!prepared) prepare();
        if (HiNuShieldCombat.applyHeld(gun)) return;
        SpriteAPI sprite = HiNuGripAnchors.nativePart(gun);
        Vector2f shift = RifleBracedPose.gunTranslation(gun);
        // 处决甩枪：枪随右臂一起绕躯干转动（没有甩枪姿态时为零位移）。
        if (shift == null && Moci_MsRifleModes.instance(gun.getShip()) != null) shift = RifleFiringPose.gunTranslation(gun);
        Vector2f local = shift == null ? new Vector2f()
                : BimanualRifleKinematics.rotate(shift, -gun.getCurrAngle());
        float forward = local.x - RifleScaledMount.recoil(gun);
        sprite.setCenter(sprite.getWidth() / 2 + local.y, sprite.getHeight() / 2 - forward);
        writtenX = sprite.getCenterX();
        writtenY = sprite.getCenterY();
        SpriteAPI glow = gun.getGlowSpriteAPI();
        if (!bazooka && glow != null) glow.setCenter(writtenX, writtenY);
        reconciliations++;
        if (bazooka) {
            // Preserve the separate turret and hardpoint apertures, including at rest.
            bazookaOffsets.forEach((offset, rest) -> offset.set(rest.x + forward, rest.y + local.y));
        } else {
            Vector2f muzzle = HiNuGripAnchors.pixelToWorld(sprite, 52, 260, 33, 3,
                    gun.getLocation(), gun.getCurrAngle() - 90);
            ZetaRifleMount.setFirePoint(gun, muzzle);
        }
    }

    public Map<String,Object> diagnostics() {
        return Map.of("writtenX", writtenX, "writtenY", writtenY, "reconciliations", reconciliations);
    }
}
