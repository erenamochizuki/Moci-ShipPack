package xi.arsenal;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.util.Misc;
import com.fs.starfarer.api.loading.WeaponSlotAPI;
import data.shipsystems.scripts.Moci_NZ666Psycommu;
import data.scripts.weapons.Moci_NZ666UpperArm;
import data.scripts.weapons.melee.Moci_MeleeDamage;
import data.scripts.weapons.melee.Moci_MeleeHitEffects;
import java.awt.Color;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import org.lazywizard.lazylib.CollisionUtils;
import org.lwjgl.util.vector.Vector2f;

/** One contact budget per blade per cut, independent of the render and simulation rates. */
class KshatriyaSaberSweep {
    private static final float SAMPLE_SECONDS = 1f/500f;
    private final WeaponAPI blade;
    private final WeaponSlotAPI joint;
    private final boolean left;
    private final Set<CombatEntityAPI> hit = new HashSet<>();
    private static final Color FRINGE = new Color(105, 245, 206);
    private final Moci_MeleeHitEffects contactEffects = new Moci_MeleeHitEffects();
    private final ArrayList<CombatEntityAPI> nearby = new ArrayList<>();

    KshatriyaSaberSweep(WeaponAPI blade, WeaponSlotAPI joint, boolean left) {
        this.blade = blade;
        this.joint = joint;
        this.left = left;
    }

    void reset() { hit.clear(); nearby.clear(); contactEffects.endSwing(); }

    record Pose(Vector2f root,float angle) {
        Vector2f tip(float reach) {
            double a = Math.toRadians(angle);
            return new Vector2f(root.x+reach*(float)Math.cos(a),root.y+reach*(float)Math.sin(a));
        }
    }

    Pose pose(KshatriyaSaberCombo combo,float t,float x,float y,float facing) {
        float yaw = combo.armYaw(left,joint,t);
        float turn = Moci_NZ666UpperArm.wristTurn(left,combo.wristProgress(left,t));
        float limit = joint.getArc()*.5f + (left ? -1f : 1f)*joint.getAngle();
        Vector2f emitter = Moci_NZ666UpperArm.saberEmitter(left,yaw,turn,limit,combo.armStraight(left,t));
        Vector2f mount = joint.getLocation();
        double a = Math.toRadians(facing);
        float c = (float)Math.cos(a), s = (float)Math.sin(a);
        float forward = mount.x+emitter.y, lateral = mount.y-emitter.x;
        Vector2f root = new Vector2f(x+c*forward-s*lateral,y+s*forward+c*lateral);
        return new Pose(root,facing+yaw+turn+(left ? -53.5f : 53.5f));
    }

    Pose sample(KshatriyaSaberCombo combo,float t,float fraction,float x,float y,float facing) {
        return pose(combo,t,x,y,facing);
    }

    float mountRadius() { return 100f; }

    float visibleLength(Vector2f root, float ux, float uy, float reach) {
        if (nearby.isEmpty()) return reach;
        Vector2f tip=new Vector2f(root.x+ux*reach,root.y+uy*reach);
        float length=reach;
        for (CombatEntityAPI target : nearby) {
            if (!(target instanceof ShipAPI ship) || !ship.isAlive() || ship.isPhased()) continue;
            Vector2f edge=surface(ship,root,tip);
            if (edge!=null) length=Math.min(length,Misc.getDistance(root,edge));
        }
        return length;
    }

    void contact(KshatriyaSaberCombo combo, CombatEngineAPI engine, float first,float last,
                 float tickStart,float dt,Vector2f previous,float previousFacing) {
        if (joint == null || blade == null) return;
        ShipAPI ship = blade.getShip();
        Vector2f now = ship.getLocation();
        float reach = blade.getSpec().getMaxRange();
        float travel = Misc.getDistance(now,previous) + mountRadius();
        boolean spin = combo.spinning();
        nearby.clear();
        for (ShipAPI target : engine.getShips()) {
            if (target.getOwner()!=1-ship.getOwner() || !target.isAlive() || target.isPiece() || target.isPhased()
                    || target.getCollisionClass()==CollisionClass.NONE) continue;
            float radius = target.getCollisionRadius();
            if (target.getShield()!=null && target.getShield().isOn())
                radius = Math.max(radius,target.getShield().getRadius()+Misc.getDistance(target.getLocation(),target.getShield().getLocation()));
            if (Misc.getDistance(target.getLocation(),now) <= reach+radius+travel+target.getVelocity().length()*dt)
                nearby.add(target);
        }
        if (Moci_NZ666Psycommu.level(ship) > 0f) for (MissileAPI m : engine.getMissiles()) {
            if (m.getOwner()==1-ship.getOwner() && !m.isFlare() && !m.isFizzling() && !m.isFading()
                    && m.getCollisionClass()!=CollisionClass.NONE && !hit.contains(m) && engine.isMissileAlive(m)
                    && Misc.getDistance(m.getLocation(),now)<=reach+m.getCollisionRadius()+travel+m.getVelocity().length()*dt)
                nearby.add(m);
        }
        if (nearby.isEmpty()) { contactEffects.endSwing(); return; }
        float rotation = (float)Math.IEEEremainder(ship.getFacing()-previousFacing,360);
        int steps = Math.max(1,(int)Math.ceil((last-first)/SAMPLE_SECONDS));
        Vector2f prevRoot=null, prevTip=null;
        float prevAge=0f;
        for(int i=0;i<=steps && !nearby.isEmpty();i++) {
            float t = first + (last-first)*i/steps;
            float fraction = Math.max(0f,Math.min(1f,(tickStart+t)/dt));
            Pose p = sample(combo,t,fraction,previous.x+(now.x-previous.x)*fraction,
                    previous.y+(now.y-previous.y)*fraction,previousFacing+rotation*fraction);
            float length = spin ? reach*KshatriyaSaberCombo.spinExtensionAt(t) : reach;
            if (length < 1f) continue;
            Vector2f tip = p.tip(length);
            float age = (1f-fraction)*dt / ship.getMutableStats().getTimeMult().getModifiedValue();
            CombatEntityAPI nearest = null;
            Vector2f nearestPoint = null;
            float nearestRange = Float.POSITIVE_INFINITY;
            for (int j=nearby.size()-1;j>=0;j--) {
                CombatEntityAPI target = nearby.get(j);
                Vector2f rootNow = inTargetFrame(p.root,target,age), tipNow = inTargetFrame(tip,target,age);
                Vector2f point = surface(target,rootNow,tipNow);
                if (point == null && prevRoot != null) {
                    Vector2f lastTip = inTargetFrame(prevTip,target,prevAge);
                    Vector2f lastRoot = inTargetFrame(prevRoot,target,prevAge);
                    point = surface(target,lastTip,tipNow);
                    if (point == null) point = surface(target,lastRoot,rootNow);
                    if (point == null) point = surface(target,lastRoot,tipNow);
                }
                if (point == null) continue;
                float range = Misc.getDistance(rootNow,point);
                if (range < nearestRange) {
                    nearest=target; nearestRange=range; nearestPoint=point;
                }
            }
            if (i>0) {
                Vector2f from = nearest==null ? p.root : inTargetFrame(p.root, nearest, age);
                boolean hullContact = nearest instanceof ShipAPI && !shieldCovers(nearest,nearestPoint);
                contactEffects.advanceContact((last-first)/steps, engine, from,
                        nearest==null ? tip : nearestPoint, nearest, hullContact, FRINGE, combo.strokeProgress(t));
            }
            if (nearest!=null && !hit.contains(nearest)) strike(engine,nearest,nearestPoint);
            prevRoot=p.root; prevTip=tip; prevAge=age;
        }
    }

    private void strike(CombatEngineAPI engine, CombatEntityAPI target, Vector2f point) {
        hit.add(target);
        float damage = Moci_MeleeDamage.calculateFullDamage(blade,1f);
        float emp = target instanceof ShipAPI ? damage : 0f;
        engine.applyDamage(blade,target,point,damage,blade.getDamageType(),emp,false,false,blade.getShip(),true);
        if (!engine.isInFastTimeAdvance()) {
            Global.getSoundPlayer().playSound("moci_wpn_beam_sabre_hit", 1f, .5f, point, target.getVelocity());
        }
    }

    private static Vector2f inTargetFrame(Vector2f point,CombatEntityAPI target,float age) {
        Vector2f v=target.getVelocity();
        Vector2f now=new Vector2f(point.x+v.x*age,point.y+v.y*age);
        if (age>0f && target.getAngularVelocity()!=0f) {
            Vector2f center=target.getLocation();
            float x=now.x-center.x, y=now.y-center.y;
            double a=Math.toRadians(target.getAngularVelocity()*age);
            now.set(center.x+(float)(x*Math.cos(a)-y*Math.sin(a)),center.y+(float)(x*Math.sin(a)+y*Math.cos(a)));
        }
        return now;
    }

    private static boolean shieldCovers(CombatEntityAPI target, Vector2f point) {
        ShieldAPI shield=target.getShield();
        return shield!=null && shield.isOn() && shield.isWithinArc(point)
                && Misc.getDistance(point,shield.getLocation())<=shield.getRadius()+1f;
    }

    static Vector2f surface(CombatEntityAPI target,Vector2f from,Vector2f to) {
        if (target instanceof MissileAPI)
            return Misc.intersectSegmentAndCircle(from,to,target.getLocation(),target.getCollisionRadius());
        Vector2f hull;
        if (target.getExactBounds()!=null) {
            target.getExactBounds().update(target.getLocation(),target.getFacing());
            hull=CollisionUtils.getCollisionPoint(from,to,target);
        } else {
            hull=Misc.getDistance(from,target.getLocation())<=target.getCollisionRadius() ? from :
                    Misc.intersectSegmentAndCircle(from,to,target.getLocation(),target.getCollisionRadius());
        }
        ShieldAPI shield = target.getShield();
        if (shield==null || !shield.isOn()) return hull;
        Vector2f edge = Misc.intersectSegmentAndCircle(from,to,shield.getLocation(),shield.getRadius());
        if (edge!=null && shield.isWithinArc(edge)
                && (hull==null || Misc.getDistance(from,edge)<=Misc.getDistance(from,hull))) return edge;
        return hull;
    }
}
