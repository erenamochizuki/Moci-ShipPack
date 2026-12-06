package data.hullmods.mobilesuit;

import data.scripts.combat.optics.Moci_OpticalProjectiles;
import data.scripts.combat.optics.Moci_BeamDeflection;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.combat.listeners.DamageTakenModifier;
import com.fs.starfarer.api.graphics.SpriteAPI;
import com.fs.starfarer.api.input.InputEventAPI;
import org.lwjgl.util.vector.Vector2f;
import org.moci.filmshield.api.FilmShield;
import org.moci.filmshield.api.FilmShieldProvider;
import org.moci.filmshield.api.ShieldVisual;
import org.moci.filmshield.ui.FilmShieldUI;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/** RX-105. The native shield owns the switch, upkeep, hit modifiers, flux and overload. */
public final class Moci_XiBeamBarrier extends BaseHullMod implements FilmShieldProvider {
    private static final String KEY = "moci.xi.beamBarrier";
    private static final String GENERATOR = "Moci_XiShieldIField";
    private static final int BODY_PAD = 5, GENERATOR_PAD = 15;

    /** Installed on the shield module variant, so the reinforcement uses the module's armor grid. */
    public static final class ShieldGenerator extends BaseHullMod {
        @Override public void applyEffectsAfterShipCreation(ShipAPI ship,String id) {
            BoundsAPI bounds=ship.getExactBounds();
            if (bounds==null) return;
            bounds.update(ship.getLocation(),ship.getFacing());
            float radius=ship.getCollisionRadius();
            for (BoundsAPI.SegmentAPI edge:bounds.getSegments())
                radius=Math.max(radius,Vector2f.sub(edge.getP1(),ship.getLocation(),null).length()+1);
            ship.setCollisionRadius(radius);
        }
        @Override public void applyEffectsBeforeShipCreation(ShipAPI.HullSize size, MutableShipStatsAPI stats, String id) {
            stats.getArmorBonus().modifyPercent(id, 50);
        }
    }

    @Override public void advanceInCombat(ShipAPI ship, float amount) {
        if (ship.getShield() == null || !ship.isAlive() || ship.getCustomData().containsKey(KEY)) return;
        CombatEngineAPI engine = Global.getCombatEngine();
        Manager manager = (Manager) engine.getCustomData().get(KEY);
        if (manager == null) {
            manager = new Manager(engine);
            engine.getCustomData().put(KEY, manager);
            engine.addPlugin(manager);
            engine.getListenerManager().addListener(manager);
        }
        Field field = new Field(ship);
        manager.fields.add(field);
        if (FilmShield.registerVisual(ship, field, "Moci_XiBeamBarrier")) FilmShieldUI.register();
        engine.addLayeredRenderingPlugin(field.film).getLocation().set(ship.getLocation());
        ship.setCustomData(KEY, field);
        ship.getShield().setRadius(1f);
        ship.getShield().setArc(360f);
        ship.getShield().setSkipRendering(true);
    }

    static final class Layer {
        final ShipAPI owner;
        final WeaponAPI weapon;
        final Moci_NZ666FieldShape[] masks;
        float cx, cy, cos, sin, sx, sy, originX, originY;
        Moci_NZ666FieldShape mask;
        Layer(ShipAPI owner, WeaponAPI weapon, String path, int padding) {
            this.owner = owner; this.weapon = weapon;
            int frames = weapon == null || weapon.getAnimation() == null || !path.endsWith("_00.png")
                    ? 1 : weapon.getAnimation().getNumFrames();
            masks = new Moci_NZ666FieldShape[Math.max(1, frames)];
            for (int i = 0; i < masks.length; i++) {
                String png = i == 0 ? path : path.substring(0, path.length()-6) + (i < 10 ? "0" : "") + i + ".png";
                masks[i] = Moci_NZ666FieldShape.load(png, padding);
            }
        }
        void update(int pad) {
            SpriteAPI sprite = weapon == null ? owner.getSpriteAPI() : weapon.getSprite();
            mask = null;
            if (sprite == null || sprite.getWidth() <= 0 || sprite.getHeight() <= 0) return;
            if (weapon == null && owner.getParentStation() == null && owner.isDoNotRenderSprite()) return;
            Vector2f at = weapon == null ? owner.getLocation() : weapon.getLocation();
            cx = at.x; cy = at.y;
            if (weapon != null && weapon.isDecorative()) {
                Vector2f offset = weapon.getRenderOffsetForDecorativeBeamWeaponsOnly();
                if (offset != null) { cx += offset.x; cy += offset.y; }
            }
            double a = Math.toRadians((weapon == null ? owner.getFacing() : weapon.getCurrAngle()) - 90);
            cos = (float)Math.cos(a); sin = (float)Math.sin(a);
            int frame = masks.length == 1 ? 0 : weapon.getAnimation().getFrame();
            mask = masks[Math.min(masks.length-1, Math.max(0, frame))];
            sx = (mask.width - pad*2) / sprite.getWidth(); sy = (mask.height - pad*2) / sprite.getHeight();
            float pivotX = sprite.getCenterX() < 0 ? sprite.getWidth()*.5f : sprite.getCenterX();
            float pivotY = sprite.getCenterY() < 0 ? sprite.getHeight()*.5f : sprite.getCenterY();
            originX = pivotX*sx + pad; originY = mask.height - pad - pivotY*sy;
        }
        void intersect(Vector2f from, float wx, float wy, Hit hit, Field field, boolean free) {
            if (mask == null) return;
            float ox = from.x-cx, oy = from.y-cy;
            float x = (ox*cos+oy*sin)*sx + originX, y = (ox*sin-oy*cos)*sy + originY;
            float dx = (wx*cos+wy*sin)*sx, dy = (wx*sin-wy*cos)*sy;
            float t = mask.entry(x,y,dx,dy);
            if (!Float.isFinite(t) || t > hit.t || (t == hit.t && !free)) return;
            hit.t = t; hit.field = field; hit.free = free; hit.surface = owner;
            hit.incidence = mask.incidence(x+t*dx,y+t*dy,dx,dy);
        }
    }

    static final class Field implements ShieldVisual {
        final ShipAPI ship;
        final Moci_BeamDeflection scatter;
        final List<Layer> body = new ArrayList<>();
        ShipAPI module;
        Layer mini, plate;
        final Moci_XiSurfaceFilm film;
        float updated = Float.NaN;
        Field(ShipAPI ship) {
            this.ship = ship; scatter = Moci_BeamDeflection.forSurface(ship); film = new Moci_XiSurfaceFilm(this);
            body.add(new Layer(ship,null,ship.getHullSpec().getSpriteName(),BODY_PAD));
            for (WeaponAPI w : ship.getAllWeapons()) {
                String slot = w.getSlot().getId();
                // ARM_R is the armored arm. Its independently aimed rifle contributes no field.
                if (w.isDecorative() && !"SHIELD_L_COVER".equals(slot) && !"ARM_R_SOURCE".equals(slot)) {
                    String path = w.getSpec().getTurretSpriteName();
                    if (path != null && path.startsWith("graphics/ships/Mobile_Suit/RX_105/"))
                        body.add(new Layer(ship,w,path,BODY_PAD));
                }
            }
        }
        void update(float time) {
            if (updated == time) return;
            updated = time;
            for (Layer layer : body) layer.update(BODY_PAD);
            if (module == null || !module.isAlive() || module.getParentStation() != ship) {
                module = null; mini = null; plate = null;
                for (ShipAPI child : ship.getChildModulesCopy()) {
                    if (!child.isAlive() || child.getStationSlot() == null || !"SHIELD_L".equals(child.getStationSlot().getId())) continue;
                    module = child;
                    String path = child.getHullSpec().getSpriteName();
                    plate = new Layer(child,null,path,0);
                    if (child.getVariant().hasHullMod(GENERATOR)) mini = new Layer(child,null,path,GENERATOR_PAD);
                    break;
                }
            }
            if (plate != null) plate.update(0);
            if (mini != null) mini.update(GENERATOR_PAD);
        }
        @Override public boolean isActive() { return raised(); }
        @Override public boolean showStatus() { return true; }
        @Override public String getStatusText() { return raised() ? "I-FIELD: ON" : "I-FIELD: OFF"; }
        // The shared UI draws the square. The separate renderer follows the animated body parts.
        @Override public boolean shouldRender(ShipAPI ship, int fighters) { return false; }
        boolean raised() {
            return ship.isAlive() && !ship.isPhased() && ship.getShield().isOn() && !ship.getFluxTracker().isOverloadedOrVenting();
        }
        void trace(Vector2f from, float dx, float dy, boolean beam, Hit hit) {
            if (ship.isPhased() || !ship.isAlive()) return;
            boolean solid = module != null && module.isAlive() && !module.isPhased() && module.getParentStation()==ship;
            if (beam && solid && mini != null && !module.getFluxTracker().isOverloaded()) mini.intersect(from,dx,dy,hit,this,true);
            if (!raised()) return;
            for (Layer layer : body) layer.intersect(from,dx,dy,hit,this,false);
        }
    }

    private static final class Hit {
        float t = Float.POSITIVE_INFINITY, incidence;
        Field field;
        ShipAPI surface;
        boolean free;
        Vector2f point(Vector2f from, float dx, float dy) { return new Vector2f(from.x+t*dx,from.y+t*dy); }
    }

    private static final class Manager extends BaseEveryFrameCombatPlugin implements DamageTakenModifier {
        final CombatEngineAPI engine;
        final List<Field> fields = new ArrayList<>();
        final Map<DamagingProjectileAPI,Vector2f> previous = new IdentityHashMap<>();
        boolean paying;
        Manager(CombatEngineAPI engine) { this.engine = engine; }
        Hit trace(ShipAPI source, CollisionClass collision, Vector2f from, float dx, float dy, boolean beam) {
            Hit hit = new Hit();
            for (Field f : fields) {
                if (source == f.ship || (source != null && (source.getParentStation()==f.ship ||
                        (source.getOwner()==f.ship.getOwner() && collision != CollisionClass.PROJECTILE_FF && collision != CollisionClass.MISSILE_FF && collision != CollisionClass.RAY && collision != CollisionClass.HITS_SHIPS_ONLY_FF)))) continue;
                float ox=f.ship.getLocation().x-from.x, oy=f.ship.getLocation().y-from.y;
                float along=Math.min(1,Math.max(0,(ox*dx+oy*dy)/Math.max(.00001f,dx*dx+dy*dy)));
                // All RX-105 animated parts lie within this conservative broad phase; the hit uses actual pixels.
                if (Math.hypot(ox-along*dx,oy-along*dy)>450f) continue;
                f.update(engine.getTotalElapsedTime(false));
                f.trace(from,dx,dy,beam,hit);
            }
            return hit;
        }
        void pay(Field f, Object attack, Vector2f point, float amount, DamageAPI damage, ShipAPI source, boolean beam) {
            if (amount<=0 || !f.raised()) return;
            f.film.contact(point);
            boolean soft = !damage.isForceHardFlux() && (damage.isSoftFlux() || beam);
            // The API routes this impact through the native shield arc and its normal damage/overload pipeline.
            paying = true;
            try { engine.applyDamage(attack,f.ship,point,amount,damage.getType(),0,false,soft,source,false); }
            finally { paying = false; }
        }
        @Override public void advance(float dt,List<InputEventAPI> events) {
            if (engine.isPaused() || dt<=0) return;
            fields.removeIf(f->!f.ship.isAlive() || !engine.isEntityInPlay(f.ship));
            previous.keySet().removeIf(p->!engine.isEntityInPlay(p));
            if (fields.isEmpty()) { previous.clear(); return; }
            for (BeamAPI beam : engine.getBeams()) {
                if (beam.getBrightness()<=0 || beam.getWeapon()==null) continue;
                Vector2f from=beam.getFrom(), to=beam.getTo();
                float dx=to.x-from.x, dy=to.y-from.y, len=(float)Math.hypot(dx,dy);
                if (len<.001f) continue;
                Hit hit=trace(beam.getSource(),rayCollision(beam),from,dx,dy,true);
                if (hit.field==null) continue;
                Vector2f point=hit.point(from,dx,dy);
                float dps = hit.field.scatter.intercept(beam, point.x, point.y, dx/len, dy/len,
                        hit.incidence, Moci_NZ666IField.RIGID_DPS, hit.surface);
                if (!hit.free) pay(hit.field,beam,point,dps*dt,beam.getDamage(),beam.getSource(),true);
            }
            // Both collections are independent in the combat API. Process only active, travelling ordnance.
            for (DamagingProjectileAPI p : new ArrayList<>(engine.getProjectiles())) intercept(p,dt);
            for (MissileAPI m : new ArrayList<>(engine.getMissiles())) intercept(m,dt);
        }
        private CollisionClass rayCollision(BeamAPI beam) {
            var spec = (com.fs.starfarer.api.loading.BeamWeaponSpecAPI)beam.getWeapon().getSpec();
            return beam.getSource()!=null && beam.getSource().isFighter() ? spec.getCollisionClassIfByFighter() : spec.getCollisionClass();
        }
        void intercept(DamagingProjectileAPI p,float dt) {
            if (!engine.isEntityInPlay(p)) return;
            if (Moci_OpticalProjectiles.spent(p)) { engine.removeEntity(p); previous.remove(p); return; }
            if (p.didDamage() || p.isFading() || p.getCollisionClass()==CollisionClass.NONE || p.getExplosionSpecIfExplosion()!=null) return;
            Vector2f to=p.getLocation(), from=previous.computeIfAbsent(p, shot->Moci_OpticalProjectiles.start(shot,dt));
            boolean optical=Moci_OpticalProjectiles.qualifies(p);
            float dx=to.x-from.x,dy=to.y-from.y;
            Hit hit=trace(p.getSource(),p.getCollisionClass(),from,dx,dy,optical);
            if (hit.field==null) { from.set(to); return; }
            resolve(p,hit,hit.point(from,dx,dy),p.getDamageAmount(),p.getDamage(),optical);
            engine.removeEntity(p); previous.remove(p);
        }
        void resolve(DamagingProjectileAPI p,Hit hit,Vector2f point,float amount,DamageAPI damage,boolean optical) {
            if (!hit.free) pay(hit.field,p,point,amount,damage,p.getSource(),false);
            if (optical) Moci_OpticalProjectiles.refract(p,new Moci_OpticalProjectiles.Contact(hit.surface,point,hit.incidence));
        }
        @Override public String modifyDamageTaken(Object param,CombatEntityAPI target,DamageAPI damage,Vector2f point,boolean shieldHit) {
            if (paying || point==null) return null;
            // A native tick may hit before advance, including hits on a passed-through target behind the shield.
            if (param instanceof BeamAPI b && b.getWeapon()!=null) {
                Vector2f from=b.getFrom();
                Hit hit=trace(b.getSource(),rayCollision(b),from,point.x-from.x,point.y-from.y,true);
                if (hit.field==null) return null;
            } else if (param instanceof DamagingProjectileAPI p) {
                if (Moci_OpticalProjectiles.spent(p)) { damage.getModifier().modifyMult(KEY,0f); return KEY; }
                Vector2f from=previous.get(p);
                if (from==null) from=p.getSpawnLocation();
                if (from==null || p.getExplosionSpecIfExplosion()!=null) return absorbArea(param,target,damage,point,shieldHit);
                boolean optical=Moci_OpticalProjectiles.qualifies(p);
                Hit hit=trace(p.getSource(),p.getCollisionClass(),from,point.x-from.x,point.y-from.y,optical);
                if (hit.field==null) return null;
                resolve(p,hit,hit.point(from,point.x-from.x,point.y-from.y),damage.getDamage(),damage,optical);
            } else return absorbArea(param,target,damage,point,shieldHit);
            damage.getModifier().modifyMult(KEY,0f);
            return KEY;
        }
        private String absorbArea(Object param,CombatEntityAPI target,DamageAPI damage,Vector2f point,boolean shieldHit) {
            if (shieldHit) return null;
            for (Field f : fields) {
                if (!f.raised() || target!=f.ship) continue;
                f.update(engine.getTotalElapsedTime(false));
                Hit hit=new Hit(); f.trace(point,0,0,false,hit);
                if (hit.field==null) return null;
                ShipAPI source=param instanceof DamagingProjectileAPI p ? p.getSource() : param instanceof ShipAPI s ? s : null;
                pay(f,param,point,damage.getDamage()*(damage.isDps()?damage.getDpsDuration():1f),damage,source,false);
                damage.getModifier().modifyMult(KEY,0f);
                return KEY;
            }
            return null;
        }
    }
}
