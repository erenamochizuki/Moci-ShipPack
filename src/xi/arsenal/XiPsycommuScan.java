package xi.arsenal;

import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.input.InputEventAPI;
import data.scripts.weapons.units.Moci_PsycommuScan;
import org.lwjgl.util.vector.Vector2f;
import java.util.*;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.graphics.SpriteAPI;
import java.awt.Color;
import static org.lwjgl.opengl.GL11.*;

/** A contact authorizes native launchers. Guidance only receives ships hit by this sortie's wave. */
public final class XiPsycommuScan extends Moci_PsycommuScan {
    static final String KEY = "xi.arsenal.psycommuScan";
    private final PsychoSalvoCoordinator launchers;
    private final List<ShipAPI> contacts = new ArrayList<>();
    private float held, aiDelay;
    private boolean pressed, sent, automaticScan;
    private int next;
    private final List<XiMissileWake> wakes=new ArrayList<>();
    private final SpriteAPI missileGhost=Global.getSettings().getSprite("graphics/missiles/missile_SRM.png");
    private ShipAPI tapTarget;
    private final Set<ShipAPI> assignedFighters=Collections.newSetFromMap(new IdentityHashMap<>());
    private final Map<ShipAPI, Double> approachPhases = new IdentityHashMap<>();
    private final Map<ShortWave,List<ShipAPI>> sweptFighters=new IdentityHashMap<>();
    private final ArrayDeque<ShipAPI> fighterQueue=new ArrayDeque<>();
    private boolean primaryIssued;

    XiPsycommuScan(CombatEngineAPI engine, ShipAPI ship, PsychoSalvoCoordinator launchers) {
        super(engine,ship);
        this.launchers = launchers;
        ship.setCustomData(KEY,this);
        engine.addPlugin(this);
        installVisuals();
    }
    void track(MissileAPI missile) { wakes.add(new XiMissileWake(missile)); }
    @Override protected void drawPayloadTrails(CombatEngineLayers layer,SpriteAPI flame) {
        if (layer!=CombatEngineLayers.BELOW_INDICATORS_LAYER || wakes.isEmpty()) return;
        float w=missileGhost.getWidth(),h=missileGhost.getHeight(),angle=missileGhost.getAngle(),alpha=missileGhost.getAlphaMult();
        Color color=missileGhost.getColor();
        missileGhost.setNormalBlend();missileGhost.setSize(8.1f,18.9f);
        missileGhost.setColor(new Color(175,220,249));
        for (var wake:wakes) if (engine.isAwareOf(0,wake.missile)) wake.ghosts(missileGhost);
        missileGhost.setSize(w,h);missileGhost.setAngle(angle);missileGhost.setColor(color);missileGhost.setAlphaMult(alpha);
        glEnable(GL_BLEND);glEnable(GL_TEXTURE_2D);glDisable(GL_ALPHA_TEST);glDisable(GL_CULL_FACE);
        glBlendFunc(GL_SRC_ALPHA,GL_ONE);flame.bindTexture();
        for (var wake:wakes) if (engine.isAwareOf(0,wake.missile)) wake.flame(ship,flame);
    }
    @Override protected float lockLifetime() { return 8f; }
    private boolean manual() {
        return engine.getPlayerShip() == ship && ship.getShipAI() == null && engine.getCombatUI() != null;
    }
    private boolean launchGroup(WeaponGroupAPI group) {
        return group != null && group.getWeaponsCopy().stream().anyMatch(w -> PsychoSalvoProfile.ownsWeapon(w.getId()));
    }
    private boolean inputOpen() {
        return manual() && launchGroup(ship.getSelectedGroupAPI()) && !engine.isPaused() && !ship.controlsLocked()
                && !engine.isUIShowingDialog() && !engine.getCombatUI().isShowingCommandUI()
                && !engine.getCombatUI().isShowingDeploymentDialog();
    }
    @Override public void processInputPreCoreControls(float dt,List<InputEventAPI> events) {
        if (!inputOpen()) { pressed = false; return; }
        if (events == null) return;
        for (InputEventAPI event : events) {
            if (event.isConsumed()) continue;
            boolean down = event.isLMBDownEvent() || event.isControlDownEvent("SHIP_FIRE");
            boolean up = event.isLMBUpEvent() || event.isControlUpEvent("SHIP_FIRE");
            if (down && !pressed) { held=0; pressed=true; sent=false; }
            else if (up && pressed) { pressed=false; if (!sent) scan(false,ship.getMouseTarget()); }
            else continue;
            if (ship.getSelectedGroupAPI().getWeaponsCopy().stream().allMatch(w -> PsychoSalvoProfile.ownsWeapon(w.getId())))
                event.consume();
        }
    }
    private void scan(boolean full, Vector2f aim) { scan(full,aim,false); }
    private void scan(boolean full, Vector2f aim, boolean automatic) {
        if (scanning || launchers.pending()) return;
        if (!full) {
            if (aim!=null && shortWaves.size()<6 && (launchers.tapVolley() || (!PsychoSalvoCoordinator.isActive(ship) && launchers.ready())))
                beginShortWave(aim);
            return;
        }
        if (!shortWaves.isEmpty() || PsychoSalvoCoordinator.isActive(ship) || !launchers.ready()) return;
        automaticScan = automatic;
        tapTarget=null;
        contacts.clear();
        beginWave(full,aim);
    }
    private boolean hostile(ShipAPI s) {
        return s != null && s.getOwner()==1-ship.getOwner() && s.isAlive() && !s.isPhased() && s.isTargetable()
                && !s.isPiece() && s.getCollisionClass()!=CollisionClass.NONE && engine.isEntityInPlay(s);
    }
    @Override public void advance(float dt,List<InputEventAPI> events) {
        if (expired()) { engine.removePlugin(this); ship.removeCustomData(KEY); return; }
        if (engine.isPaused() || dt<=0) return;
        wakes.removeIf(w -> !engine.isMissileAlive(w.missile) || w.missile.isFading());
        for (var wake:wakes) wake.advance(dt);
        locks.replaceAll((s,time) -> time-dt);
        locks.entrySet().removeIf(e -> e.getValue()<=0 || !hostile((ShipAPI)e.getKey()));
        assignedFighters.removeIf(s -> !locked(s));
        approachPhases.keySet().removeIf(s -> !locks.containsKey(s));
        if (launchers.invalidReason()!=null || ship.controlsLocked()) {
            pressed=false;
            shortWaves.clear(); sweptFighters.clear();
            if (scanning) endWave();
            return;
        }
        if (pressed) {
            if (!inputOpen()) pressed=false;
            else if (!sent && (held+=dt)>=HOLD) { sent=true; scan(true,null); }
        }
        if (!scanning && !launchers.pending() && (aiDelay-=dt)<=0) {
            aiDelay=.45f;
            boolean autonomous = !manual() && ship.getShipAI()!=null;
            if (autonomous || (manual() && backgroundEnabled())) {
                ShipAPI target=ship.getShipTarget();
                if (!hostile(target)) {
                    float closest=Float.POSITIVE_INFINITY;
                    for (ShipAPI enemy : engine.getShips()) {
                        if (!hostile(enemy) || assignedFighters.contains(enemy)) continue;
                        float gap=Vector2f.sub(enemy.getLocation(),ship.getLocation(),null).length()-enemy.getCollisionRadius();
                        if (gap<closest && gap<=RANGE) { target=enemy; closest=gap; }
                    }
                }
                if (hostile(target)) {
                    Vector2f at = ship.getLocation(), there = target.getLocation();
                    float dx = there.x - at.x, dy = there.y - at.y;
                    float reach = RANGE + target.getCollisionRadius();
                    if (dx * dx + dy * dy <= reach * reach) scan(true, null, true);
                }
            }
        }
        advanceShortWaves(dt);
        if (!scanning) return;
        float inner=radius;
        radius=Math.min(RANGE,radius+WAVE_SPEED*dt);
        for (ShipAPI candidate : engine.getShips()) {
            if (!hostile(candidate) || !Float.isFinite(contactDistance(candidate,inner,radius))) continue;
            ShipAPI target=hostile(candidate.getParentStation()) ? candidate.getParentStation() : candidate;
            mark(target);
        }
        if (radius<RANGE) return;
        endWave();
        prepareOrder(true);
    }
    private void prepareOrder(boolean all) {
        contacts.removeIf(s -> !hostile(s));
        fighterQueue.clear();
        contacts.removeIf(s -> {
            if (!s.isFighter()) return false;
            if (!assignedFighters.contains(s)) fighterQueue.addLast(s);
            return true;
        });
        next=0; primaryIssued=false;
        int limit=contacts.isEmpty()?fighterQueue.size():Integer.MAX_VALUE;
        if (limit>0) launchers.submitScan(all,limit,all && automaticScan);
    }

    boolean validOrder(boolean automatic) {
        if (automatic) {
            if (manual()) {
                if (!backgroundEnabled()) return false;
            } else if (ship.getShipAI() == null) return false;
        } else if (!inputOpen()) return false;
        for (int i=0; i<contacts.size(); i++) if (locked(contacts.get(i))) return true;
        for (ShipAPI fighter : fighterQueue) if (locked(fighter)) return true;
        return false;
    }

    private boolean backgroundEnabled() {
        var groups = ship.getWeaponGroupsCopy();
        for (int i=0; i<groups.size(); i++) {
            WeaponGroupAPI g = groups.get(i);
            if (g != ship.getSelectedGroupAPI() && g.isAutofiring() && launchGroup(g)) return true;
        }
        return false;
    }
    private void advanceShortWaves(float dt) {
        for (var it=shortWaves.iterator();it.hasNext();) {
            ShortWave wave=it.next();
            float inner=wave.radius, nearest=Float.POSITIVE_INFINITY;
            wave.radius=Math.min(RANGE,inner+WAVE_SPEED*dt);
            ShipAPI first=null;
            for (ShipAPI candidate : engine.getShips()) {
                if (!hostile(candidate) || candidate.isFighter()) continue;
                float gap=contactDistance(candidate,inner,wave.radius,wave.origin,wave.direction,false);
                if (gap<nearest) { nearest=gap; first=hostile(candidate.getParentStation())?candidate.getParentStation():candidate; }
            }
            for (ShipAPI fighter : engine.getShips()) {
                if (!fighter.isFighter() || !hostile(fighter)) continue;
                float gap=contactDistance(fighter,inner,wave.radius,wave.origin,wave.direction,false);
                if (Float.isFinite(gap) && gap<=nearest) {
                    var seen=sweptFighters.computeIfAbsent(wave,k->new ArrayList<>());
                    if (!seen.contains(fighter)) seen.add(fighter);
                    locks.put(fighter,lockLifetime());
                }
            }
            if (first==null && wave.radius<RANGE) continue;
            it.remove();
            releaseShortWave(wave);
            var fighters=sweptFighters.remove(wave);
            if (first==null && fighters==null) continue;
            if (launchers.tapVolley()) {
                if (first!=null && first==tapTarget) {
                    locks.put(first,lockLifetime());
                    if (fighters!=null) for (ShipAPI f:fighters)
                        if (!assignedFighters.contains(f) && !fighterQueue.contains(f)) fighterQueue.addLast(f);
                    launchers.requestTap();
                }
            } else if (!PsychoSalvoCoordinator.isActive(ship) && launchers.ready()) {
                contacts.clear(); tapTarget=first;
                if (first!=null) mark(first);
                if (fighters!=null) for (ShipAPI f:fighters) mark(f);
                prepareOrder(false);
            }
        }
    }
    boolean primaryLockAlive() { return locked(tapTarget); }
    // Start at a random bearing, then spread consecutive missiles around this same contact.
    float nextApproachFraction(ShipAPI target) {
        double phase = approachPhases.computeIfAbsent(target, ignored -> Math.random());
        approachPhases.put(target, (phase + .61803398875) % 1.0);
        return (float) ((1.0 + phase + (Math.random() - .5) * .045) % 1.0);
    }
    private void mark(ShipAPI target) {
        if (!contacts.contains(target)) { contacts.add(target); locks.put(target,lockLifetime()); }
    }
    boolean locked(ShipAPI target) { return locks.containsKey(target) && hostile(target); }
    ShipAPI assign() {
        // Give the primary warship the first missile, then at most one per scanned fighter.
        if (!primaryIssued && !contacts.isEmpty()) {
            primaryIssued=true;
            if (locked(contacts.get(0))) { next=1; return contacts.get(0); }
        }
        while (!fighterQueue.isEmpty()) {
            ShipAPI f=fighterQueue.removeFirst();
            if (locked(f) && assignedFighters.add(f)) return f;
        }
        for (int i=0;i<contacts.size();i++) {
            ShipAPI s=contacts.get(next++ % contacts.size());
            if (locked(s)) return s;
        }
        return null;
    }
}
