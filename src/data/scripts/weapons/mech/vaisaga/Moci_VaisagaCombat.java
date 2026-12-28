package data.scripts.weapons.mech.vaisaga;

import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.EveryFrameWeaponEffectPlugin;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.WeaponAPI;

/** BODY 独占上半身姿态。四个原生武器组共用这一个动作时钟，推进器、移动和护盾仍由游戏控制。 */
public final class Moci_VaisagaCombat implements EveryFrameWeaponEffectPlugin {
    private static final String KEY = "moci.vaisaga.combat";
    private WeaponAPI torso, legs, source;
    private final WeaponAPI[] techniques = new WeaponAPI[4];
    private Moci_VaisagaMove move;
    private int tick, pose = -1;
    private float age, bearing;
    private boolean coversLegs;

    public static Moci_VaisagaCombat get(ShipAPI ship) {
        return ship.getCustomData().get(KEY) instanceof Moci_VaisagaCombat state ? state : null;
    }

    private void bind(ShipAPI ship, WeaponAPI body) {
        if (body.getAnimation() == null || body.getAnimation().getNumFrames() != Moci_VaisagaMove.POSES) {
            throw new IllegalStateException("Vaisaga BODY: expected 45 upper body frames");
        }
        torso = body;
        torso.setSuspendAutomaticTurning(true);
        torso.getAnimation().pause();
        for (WeaponAPI w : ship.getAllWeapons()) {
            if ("Moci_Vaisaga_legs".equals(w.getId())) legs = w;
            Moci_VaisagaMove skill = Moci_VaisagaMove.of(w.getId());
            if (skill != null) techniques[skill.ordinal()] = w;
        }
        ship.setCustomData(KEY, this);
        apply(0, ship.getFacing());
    }

    static void start(WeaponAPI weapon) {
        ShipAPI ship = weapon.getShip();
        Moci_VaisagaMove next = Moci_VaisagaMove.of(weapon.getId());
        if (next == null || ship == null || !ship.isAlive() || ship.isHulk()) return;
        Moci_VaisagaCombat state = get(ship);
        // 舰船入场第一帧若先开火，再推进装饰槽，也从本舰 BODY 取得同一个控制器。
        if (state == null) {
            for (WeaponAPI w : ship.getAllWeapons()) {
                if (w.getEffectPlugin() instanceof Moci_VaisagaCombat body) {
                    body.bind(ship, w);
                    state = body;
                    break;
                }
            }
        }
        if (state == null || state.move != null || state.techniques[next.ordinal()] != weapon) return;
        state.begin(next, weapon);
    }

    private void begin(Moci_VaisagaMove next, WeaponAPI weapon) {
        move = next;
        source = weapon;
        age = 0f;
        tick = -1;
        bearing = weapon.getCurrAngle();
        // 同一双手不能同时挥剑和飞刀。先拦本帧稍后结算的其他组，不改它们自己的冷却。
        blockOtherMoves();
    }

    private void blockOtherMoves() {
        for (WeaponAPI other : techniques) {
            if (other != null) other.setForceNoFireOneFrame(true);
        }
    }

    private void apply(int frame, float heading) {
        if (pose != frame) {
            pose = frame;
            torso.getAnimation().setFrame(frame);
            // 拔刀上挑超出常规画布上缘，在导出时下移了 32 像素。坐标原点在左下角。
            torso.getSprite().setCenter(112f, frame >= 16 && frame <= 21 ? 80f : 112f);
            boolean bakedLegs = frame >= 40 && frame <= 42;
            if (legs != null && legs.getAnimation() != null && coversLegs != bakedLegs) {
                legs.getAnimation().setAlphaMult(bakedLegs ? 0f : 1f);
                coversLegs = bakedLegs;
            }
        }
        torso.setCurrAngle(heading);
    }

    @Override
    public void advance(float amount, CombatEngineAPI engine, WeaponAPI weapon) {
        if (engine == null || weapon == null || weapon.getSlot() == null || !"BODY".equals(weapon.getSlot().getId())) return;
        ShipAPI ship = weapon.getShip();
        if (ship == null || !engine.isEntityInPlay(ship) || engine.isPaused()) return;
        if (torso == null) bind(ship, weapon);
        if (move == null) {
            apply(0, ship.getFacing());
            return;
        }
        if (!ship.isAlive() || ship.isHulk() || ship.isPhased() || ship.isLanding()
                || source.isDisabled() || ship.getFluxTracker().isOverloadedOrVenting()) {
            finish(ship);
            return;
        }
        if (!(amount > 0f)) return;
        age += amount;
        int target = move.tick(age);
        // 开火帧可能先于炮塔对准。起手期间继续跟随原武器的瞄准，换组或第一次释放后锁定，
        // 使拔刀与横斩沿同一方向飞出。转身只让腰部在射界内补偿，不能牵引舰体。
        if (tick < move.release && (ship.getShipAI() != null
                || ship.getSelectedGroupAPI() == ship.getWeaponGroupFor(source))) {
            bearing = source.getCurrAngle();
        }
        float facing = ship.getFacing();
        float delta = (float) Math.IEEEremainder(bearing - facing, 360.0);
        float limit = source.getArc() * .5f;
        float aim = facing + Math.max(-limit, Math.min(limit, delta));
        while (tick < target && tick + 1 < move.poses.length) {
            if (move.fires(++tick)) Moci_VaisagaStrike.release(engine, source, aim, move, tick);
        }
        if (target >= move.poses.length) {
            finish(ship);
            return;
        }
        blockOtherMoves();
        apply(move.poses[tick], facing + (aim - facing) * move.turn(age));
    }

    private void finish(ShipAPI ship) {
        move = null;
        source = null;
        apply(0, ship.getFacing());
    }

    /** 仅向布料提供姿态信号，不读写机体速度。 */
    public float gather() {
        if (move == null) return 0f;
        float until = move.release * .05f - age;
        return Math.max(0f, Math.min(1f, Math.min(age * 5f, until * 7f))) * .78f;
    }

    public float flare() {
        if (move == null) return 0f;
        float since = age - move.release * .05f;
        float amount = Math.max(0f, Math.min(1f, Math.min((since + .08f) * 7f, (.47f - since) * 3f)));
        return amount * (move == Moci_VaisagaMove.KNIFE ? .55f : 1f);
    }

    public float shoulderAngle() {
        return torso == null ? 0f : (float) Math.IEEEremainder(torso.getCurrAngle() - torso.getShip().getFacing(), 360.0);
    }
}
