package data.scripts.weapons.units;

import com.fs.starfarer.api.Global;
import data.shipsystems.scripts.Moci_NZ666Psycommu;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.input.InputEventAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import com.fs.starfarer.api.loading.WeaponGroupSpec;
import com.fs.starfarer.api.loading.WeaponGroupType;
import org.lwjgl.util.vector.Vector2f;
import org.lwjgl.opengl.Display;
import org.lazywizard.lazylib.MathUtils;
import org.moci.mechlib.api.FunnelAPI;
import java.util.*;

/** One controller per mother ship. Input requests launch a scan; only wave contacts authorize a sortie. */
public final class Moci_NZ666FunnelControl extends Moci_PsycommuScan {
    static final String KEY = "moci.nz666.funnels";
    final Moci_NZ666FunnelStop stops = new Moci_NZ666FunnelStop();
    final List<Moci_NZ666FunnelBay> firingBays = new ArrayList<>(4);
    final ShipVariantAPI droneVariant;
    final boolean nightingale;
    final SpriteAPI droneSprite;
    final Moci_NZ666FunnelOrbit.Atlas atlas;
    final List<Moci_NZ666FunnelBay> bays = new ArrayList<>(4);
    final List<ShipAPI> contacts = new ArrayList<>();
    final Set<CombatEntityAPI> screen = new LinkedHashSet<>();
    float held, batchTimer, aiTimer;
    boolean pressed, longSent;
    Sortie order;
    int batches;

    // The physical mount on the wing supplies native weapon health and repair.
    // The matching parent slot accepts player groups and mirrors the six cells in the HUD.
    public static final class WingMount implements EveryFrameWeaponEffectPlugin {
        @Override public void advance(float dt, CombatEngineAPI engine, WeaponAPI mount) {
            if (mount.getSlot() == null || !"WING_UNIT".equals(mount.getSlot().getId())) return;
            mount.setForceNoFireOneFrame(true);
        }
    }

    public static final class Mount implements EveryFrameWeaponEffectPlugin {
        private static final Set<String> COMMAND_SLOTS = Set.of(
                "WING_LF_WEAPON", "WING_RF_WEAPON", "WING_LB_WEAPON", "WING_RB_WEAPON");

        @Override public void advance(float dt, CombatEngineAPI engine, WeaponAPI weapon) {
            if (engine == null || weapon == null || weapon.getShip() == null || weapon.getSlot() == null) return;
            String slot = weapon.getSlot().getId();
            boolean night = isNightLauncher(weapon);
            if (!night && !COMMAND_SLOTS.contains(slot)) return;
            weapon.setForceNoFireOneFrame(true);
            // A command slot has no independent damage state. The child weapon owns the hardware.
            if (!night && weapon.isDisabled()) weapon.repair();
            ShipAPI owner = weapon.getShip();
            if (!owner.isAlive() || owner.getCustomData().containsKey(KEY) || !engine.isEntityInPlay(owner)) return;
            Moci_NZ666FunnelControl control = new Moci_NZ666FunnelControl(engine, owner, night);
            owner.setCustomData(KEY, control);
            engine.addPlugin(control);
            engine.addLayeredRenderingPlugin(control.visuals);
        }
    }

    private static boolean isNightLauncher(WeaponAPI mount) {
        String slot = mount.getSlot().getId();
        return ("WING_L".equals(slot) && "Moci_MSN_04_2_wing_left".equals(mount.getId()))
                || ("WING_R".equals(slot) && "Moci_MSN_04_2_wing_right".equals(mount.getId()));
    }

    private Moci_NZ666FunnelControl(CombatEngineAPI engine, ShipAPI owner, boolean nightingale) {
        super(engine,owner);
        this.nightingale = nightingale;
        Map<String, WeaponAPI> mounts = new HashMap<>();
        for (WeaponAPI weapon : ship.getAllWeapons()) {
            if (nightingale && isNightLauncher(weapon)) bays.add(new Moci_NZ666FunnelBay.Nightingale(weapon));
            if (weapon.getId().equals("Moci_NZ_666_funnel_control"))
                mounts.put(weapon.getSlot().getId(), weapon);
        }
        for (WeaponAPI weapon : ship.getAllWeapons()) {
            String id = weapon.getSlot().getId();
            if (!id.endsWith("_COVER")) continue;
            WeaponAPI wing = mounts.get(id.substring(0, id.length() - "_COVER".length()) + "_WEAPON");
            if (wing != null) bays.add(new Moci_NZ666FunnelBay(weapon, wing));
        }
        String hullId = nightingale ? "Moci_MSN_04_2_bit" : Moci_NZ666Funnel.HULL;
        ShipHullSpecAPI hull = Global.getSettings().getHullSpec(hullId);
        droneSprite = nightingale ? Global.getSettings().getSprite(hull.getSpriteName()) : null;
        atlas = nightingale ? null : new Moci_NZ666FunnelOrbit.Atlas();
        droneVariant = Global.getSettings().createEmptyVariant(hullId + "_sortie", hull);
        String emitter = nightingale ? "WS0001" : "EMITTER";
        if (nightingale) droneVariant.addWeapon(emitter, "Moci_MSN_04_2_bit_beam");
        WeaponGroupSpec group = new WeaponGroupSpec(WeaponGroupType.LINKED);
        group.setAutofireOnByDefault(false);
        group.addSlot(emitter);
        droneVariant.addWeaponGroup(group);
        // Put unassigned built-ins from older fits together in one combat group.
        List<WeaponGroupAPI> groups = ship.getWeaponGroupsCopy();
        WeaponGroupAPI fallback = groups.stream().min(Comparator.comparingInt(g -> g.getWeaponsCopy().size())).orElse(null);
        for (var bay : bays) {
            WeaponGroupAPI existing = ship.getWeaponGroupFor(bay.command);
            if (existing != null) { fallback = existing; break; }
        }
        for (var bay : bays) if (fallback != null && ship.getWeaponGroupFor(bay.command) == null)
            fallback.addWeaponAPI(bay.command);
    }

    boolean hostile(CombatEntityAPI entity) {
        if (entity instanceof MissileAPI m)
            return m.getOwner() == 1-ship.getOwner() && !m.isFlare() && !m.isDecoyFlare() && !m.isFading()
                    && !m.isFizzling() && m.getCollisionClass() != CollisionClass.NONE && engine.isMissileAlive(m);
        if (!(entity instanceof ShipAPI enemy)) return false;
        return enemy.getOwner() == 1-ship.getOwner() && enemy.isAlive() && !enemy.isPhased()
                && !enemy.isPiece() && !enemy.isHulk() && enemy.isTargetable()
                && enemy.getCollisionClass() != CollisionClass.NONE && engine.isEntityInPlay(enemy);
    }
    private boolean manual() {
        CombatUIAPI ui = engine.getCombatUI();
        return engine.getPlayerShip() == ship && ui != null && !ui.isAutopilotOn();
    }
    private boolean selected() {
        WeaponGroupAPI group = ship.getSelectedGroupAPI();
        for (var bay : bays) if (ship.getWeaponGroupFor(bay.command) == group) return true;
        return false;
    }

    private boolean acceptsOrder(Moci_NZ666FunnelBay bay, boolean automatic) {
        if (!manual()) return true;
        WeaponGroupAPI group = ship.getWeaponGroupFor(bay.command);
        if (automatic) return group != null && group != ship.getSelectedGroupAPI() && group.isAutofiring();
        return group == ship.getSelectedGroupAPI() && (group == null || group.getType() != WeaponGroupType.ALTERNATING
                || group.getActiveWeapon() == bay.command);
    }

    private boolean launchAllowed() {
        return !ship.controlsLocked() && !ship.isPhased() && !ship.getFluxTracker().isOverloadedOrVenting();
    }
    private boolean inputOpen() {
        CombatUIAPI ui = engine.getCombatUI();
        return manual() && selected() && !engine.isPaused() && !engine.isUIShowingDialog() && !ship.controlsLocked()
                && !ui.isShowingCommandUI() && !ui.isShowingDeploymentDialog();
    }

    @Override public void processInputPreCoreControls(float dt, List<InputEventAPI> events) {
        if (!inputOpen()) { pressed = false; return; }
        if (events == null) return;
        for (InputEventAPI event : events) {
            if (event.isConsumed() || !event.isLMBEvent()) continue;
            if (event.isLMBDownEvent() && !pressed) {
                pressed = true; longSent = false; held = 0;
            } else if (event.isLMBUpEvent() && pressed) {
                pressed = false;
                if (!longSent) scan(false, ship.getMouseTarget(), false);
            } else continue;
            WeaponGroupAPI group = ship.getSelectedGroupAPI();
            if (group == null || group.getWeaponsCopy().stream().allMatch(w ->
                    "Moci_NZ_666_funnel_control".equals(w.getId()) || isNightLauncher(w))) event.consume();
        }
    }

    private void scan(boolean all, Vector2f aim, boolean automatic) {
        if (scanning || batches > 0 || !launchAllowed() || (!all && aim == null)) return;
        firingBays.clear();
        for (var bay : bays) if (bay.readyCount() > 0 && acceptsOrder(bay, automatic)) firingBays.add(bay);
        if (firingBays.isEmpty()) return;
        contacts.clear(); screen.clear();
        beginWave(all,aim);
        if (!engine.isInFastTimeAdvance()) {
            Global.getSoundPlayer().playSound("moci_wpn_nz666_funnel_command", 1f, 1f, origin, ship.getVelocity());
        }
    }
    int readyCount() {
        int count = 0;
        for (var bay : bays) count += bay.readyCount();
        return count;
    }

    private void advanceWave(float dt) {
        float old = radius;
        float range = scanRange();
        radius = Math.min(range, radius + WAVE_SPEED*dt);
        boolean enhanced = Moci_NZ666Psycommu.level(ship) > 0f;
        ShipAPI nearest = null;
        float nearestGap = Float.POSITIVE_INFINITY;
        for (ShipAPI candidate : engine.getShips()) {
            if (!hostile(candidate)) continue;
            if (candidate.isFighter() && (enhanced || !radial)) continue;
            float gap = contactDistance(candidate, old, radius);
            if (!Float.isFinite(gap)) continue;
            ShipAPI root = candidate.getParentStation();
            ShipAPI enemy = root != null && hostile(root) ? root : candidate;
            if (radial) {
                if (!contacts.contains(enemy)) { contacts.add(enemy); locks.put(enemy, 1.4f); }
            } else if (gap < nearestGap) { nearest = enemy; nearestGap = gap; }
        }
        if (enhanced) {
            float limit = Math.min(radius, nearestGap);
            for (MissileAPI missile : engine.getMissiles()) markScreen(missile,old,limit,dt);
            for (ShipAPI fighter : engine.getShips()) if (fighter.isFighter()) markScreen(fighter,old,limit,dt);
        }
        if (nearest != null) { contacts.add(nearest); locks.put(nearest, 1.4f); }
        if (nearest == null && radius < range) return;
        endWave();
        contacts.removeIf(s -> !hostile(s));
        screen.removeIf(s -> !hostile(s));
        if (contacts.isEmpty() && screen.isEmpty()) return;
        order = new Sortie(contacts, screen, engine.getTotalElapsedTime(false));
        batches = radial ? firingBays.get(0).cells.length : 1;
        batchTimer = 0;
    }

    private void markScreen(CombatEntityAPI target, float inner, float outer, float dt) {
        if (screen.contains(target) || !hostile(target)) return;
        // A fast incoming missile can traverse an entire simulation step between samples.
        float swept = target.getVelocity().length()*dt;
        if (Float.isFinite(contactDistance(target,Math.max(0,inner-swept),outer)) && screen.add(target))
            locks.put(target,1.4f);
    }

    static final class Sortie {
        final List<ShipAPI> targets;
        final Set<CombatEntityAPI> screen;
        final ArrayDeque<CombatEntityAPI> unassignedScreen;
        final Random variation = new Random();
        int retiredAssignments, cursor, launches;
        private final Map<CombatEntityAPI, Integer> positions = new IdentityHashMap<>();
        final float departure, rotation;
        int nextPosition(CombatEntityAPI target) {
            int slot = positions.getOrDefault(target, 0);
            positions.put(target, slot + 1);
            return slot;
        }
        Sortie(List<ShipAPI> contacts, Set<CombatEntityAPI> screen, float departure) {
            this.departure = departure;
            rotation = variation.nextFloat() * 360f;
            targets = new ArrayList<>(contacts);
            this.screen = new HashSet<>(screen);
            unassignedScreen = new ArrayDeque<>(screen);
        }
        CombatEntityAPI nextScreen(Moci_NZ666FunnelControl control) {
            while (!unassignedScreen.isEmpty()) {
                CombatEntityAPI candidate = unassignedScreen.removeFirst();
                if (control.hostile(candidate)) return candidate;
            }
            return null;
        }
        CombatEntityAPI overflow(Moci_NZ666FunnelControl control) {
            while (retiredAssignments < targets.size()) {
                ShipAPI s = targets.get(retiredAssignments++);
                if (control.hostile(s)) return s;
            }
            return nextScreen(control);
        }
        CombatEntityAPI replacement(Moci_NZ666FunnelControl control) {
            // First craft always takes the warship. Alternate the spare craft onto wave contacts.
            if ((launches++ & 1) != 0) {
                CombatEntityAPI threat = nextScreen(control);
                if (threat != null) return threat;
            }
            while (retiredAssignments < targets.size()) {
                ShipAPI s = targets.get(retiredAssignments++);
                if (control.hostile(s)) return s;
            }
            for (int i = 0; i < targets.size(); i++) {
                ShipAPI s = targets.get(cursor);
                cursor = (cursor+1)%targets.size();
                if (control.hostile(s)) return s;
            }
            return nextScreen(control);
        }

    }

    private void sendBatch() {
        for (var bay : firingBays) {
            var craft = bay.takeReady();
            if (craft == null) continue;
            CombatEntityAPI enemy = order.replacement(this);
            if (enemy == null) { batches = 0; return; }
            craft.launch(this, order, enemy);
        }
        batches--;
    }

    @Override public void advance(float dt, List<InputEventAPI> events) {
        if (expired()) {
            for (var bay : bays) for (var f : bay.cells) if (f.drone != null) f.remove(engine);
            ship.removeCustomData(KEY);
            engine.removePlugin(this);
            return;
        }
        if (engine.isPaused() || dt <= 0) return;
        for (var bay : bays) {
            // A wing shares one command weapon. Refresh once before launching or charging its cells.
            bay.sortieStats = FunnelAPI.getSortieStats(bay.command);
            bay.update(ship, dt);
        }
        locks.replaceAll((s,life) -> life-dt);
        locks.entrySet().removeIf(e -> e.getValue() <= 0 || !hostile(e.getKey()));
        if (pressed) {
            if (!inputOpen() || (Display.isCreated() && !Display.isActive())) pressed = false;
            else if (!longSent && (held += dt) >= HOLD) { longSent = true; scan(true, null, false); }
        }
        if (!launchAllowed()) { scanning = false; batches = 0; pressed = false; }
        if (scanning) advanceWave(dt);
        batchTimer -= dt;
        while (batches > 0 && batchTimer <= 0) { sendBatch(); batchTimer += .095f; }
        for (var bay : bays) for (var f : bay.cells) f.advance(dt, this);
        int ready = readyCount();
        for (var bay : bays) {
            int ammo = bay.readyCount();
            bay.command.setAmmo(ammo);
            if (bay.weapon != null) bay.weapon.setAmmo(ammo);
        }
        if (manual() && selected()) {
            int capacity = 0;
            for (var bay : bays) if (bay.online()) capacity += bay.cells.length;
            engine.maintainStatusForPlayerShip(this, null, "浮游炮", "就绪 " + ready + " / " + capacity, false);
        }
        aiTimer -= dt;
        if (!scanning && batches == 0 && ready > 0 && aiTimer <= 0 && !ship.controlsLocked()
                && !ship.isHoldFire() && !ship.isHoldFireOneFrame()) {
            aiTimer = .5f;
            if (bays.stream().noneMatch(b -> b.readyCount() > 0 && acceptsOrder(b, true))) return;
            for (ShipAPI enemy : engine.getShips()) {
                float reach = scanRange() + enemy.getCollisionRadius();
                if (hostile(enemy) && engine.isAwareOf(ship.getOwner(), enemy)
                        && MathUtils.getDistanceSquared(ship.getLocation(), enemy.getLocation()) <= reach*reach) {
                    scan(true, null, true);
                    return;
                }
            }
            if (Moci_NZ666Psycommu.level(ship) > 0f)
                for (MissileAPI m : engine.getMissiles()) if (hostile(m) && engine.isAwareOf(ship.getOwner(),m)
                        && Vector2f.sub(m.getLocation(),ship.getLocation(),null).lengthSquared() <= RANGE*RANGE) {
                    scan(true,null,true);
                    break;
                }
        }
    }

    private float scanRange() { return nightingale ? bays.get(0).command.getRange() : RANGE; }
}
