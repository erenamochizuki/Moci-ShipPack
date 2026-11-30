package wolf;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import com.fs.graphics.particle.DynamicParticleGroup;
import com.fs.starfarer.combat.CombatEngine;
import com.fs.starfarer.combat.entities.CustomCombatEntity;
import java.awt.Color;
import com.fs.starfarer.api.util.Misc;
import java.util.List;
import org.lwjgl.util.vector.Vector2f;

final class WolfGripEffects {
    private static final Color METAL_DUST = new Color(115, 119, 127, 48);
    private static final Color METAL_SPARK = new Color(231, 208, 166);
    private static final Color JOINT_ARC = new Color(119, 173, 199);
    private static final Color BREAK_SMOKE = new Color(112, 113, 119, 118);
    private static final Color BREAK_FLASH = new Color(208, 156, 98);
    private final CombatEngineAPI engine;
    private final WolfMounts.Mount socket;
    private final List<WolfEmpSurface> surfaces;
    private float nextDischarge;
    private int strainStep;

    WolfGripEffects(CombatEngineAPI engine,WolfMounts.Mount socket,List<WolfMounts.Mount> parts){
        this.engine=engine;
        this.socket=socket;
        surfaces=parts.stream().map(WolfEmpSurface::new).toList();
    }

    void charge(ShipAPI pilot,float progress,float duration){
        float elapsed=progress*duration;
        boolean breaking=progress>=1f;
        if(elapsed<nextDischarge && !breaking)return;
        nextDischarge=elapsed+.20f+.12f*Misc.random.nextFloat();
        Vector2f joint=socket.position();
        if (!surfaces.isEmpty()) jointArc(joint, surfaces.get(Misc.random.nextInt(surfaces.size())).contact());
        int step = (int)(3f * progress);
        if (breaking || step > strainStep) {
            Vector2f pull = Vector2f.sub(pilot.getLocation(), joint, null);
            float heading = pull.lengthSquared() < 1f ? pilot.getFacing() + 180f :
                    (float)Math.toDegrees(Math.atan2(pull.y, pull.x));
            metalBurst(engine, joint, socket.owner.getVelocity(), heading, breaking ? 5 : 2);
            strainStep = step;
        }
        if(breaking){
            breakCloud(engine, joint, socket.owner.getVelocity());
            if(Global.getSoundPlayer()!=null)Global.getSoundPlayer().playSound("tachyon_lance_emp_impact",1.15f,.32f,joint,socket.owner.getVelocity());
        }
    }

    private void jointArc(Vector2f joint, Vector2f contact) {
        Vector2f span = Vector2f.sub(contact, joint, null);
        float length = span.length();
        if (length < 1f) return;
        span.scale(Math.min(1f, 9f / length));
        Vector2f end = Vector2f.add(joint, span, null);
        var params = arcParams(JOINT_ARC, .09f);
        params.glowAlphaMult = .38f;
        params.movementDurOverride = .065f;
        var arc = engine.spawnEmpArcVisual(joint, socket.owner, end, socket.owner,
                1.25f, JOINT_ARC, Color.LIGHT_GRAY, params);
        arc.setRenderGlowAtStart(false);
        arc.setSingleFlickerMode(true);
        arc.setCoreWidthOverride(.47f);
        arc.setLayer(CombatEngineLayers.ABOVE_PARTICLES);
    }

    private static void discharge(CombatEngineAPI engine, ShipAPI pilot, ShipAPI target,
                                  Vector2f from, Vector2f to, Color fringe, float progress, boolean breaking){
        var params=arcParams(fringe,breaking?.48f:.20f+.13f*progress);
        discharge(engine,pilot,target,from,to,fringe,params,breaking?3.8f:1.85f+.75f*progress,breaking?1.32f:.75f);
    }

    static EmpArcEntityAPI discharge(CombatEngineAPI engine,ShipAPI pilot,ShipAPI target,Vector2f from,Vector2f to,
                                     Color fringe,EmpArcEntityAPI.EmpArcParams params,float thickness,float core){
        float length=Misc.getDistance(from,to);
        if(length<1f)return null;
        CombatEntityAPI endpoint=new CustomCombatEntity(new BaseCombatLayeredRenderingPlugin() {});
        endpoint.getLocation().set(to);
        var arc=engine.spawnEmpArc(pilot,from,target,endpoint,DamageType.ENERGY,0f,0f,
                length+2f,null,thickness,fringe,Color.WHITE,params);
        arc.setCoreWidthOverride(core);
        arc.setSingleFlickerMode(true);
        arc.setLayer(CombatEngineLayers.ABOVE_PARTICLES);
        return arc;
    }

    static final class Withdrawal extends BaseCombatLayeredRenderingPlugin {
        private static final float DURATION=1.5f;
        private final CombatEngineAPI engine;
        private final ShipAPI source, target;
        private final Vector2f localEntry;
        private final float localAngle, radius;
        private final Color color;
        private Vector2f previousStart;
        private float elapsed, nextFlash;

        Withdrawal(CombatEngineAPI engine, ShipAPI source, ShipAPI target, Vector2f localEntry, float localAngle){
            this.engine=engine;
            this.source=source;
            this.target=target;
            this.localEntry=new Vector2f(localEntry);
            this.localAngle=localAngle;
            radius=Math.max(12f,Math.min(33f,target.getCollisionRadius()*.40f));
            color=Global.getSettings().getWeaponSpec("ioncannon").getGlowColor();
        }

        private boolean painted(Vector2f point, Vector2f direction){
            return WolfClawSurface.supportsPalm(target,point,direction,0f) || WolfClawSurface.at(target,point)!=null;
        }

        @Override public void advance(float amount){
            if(amount<=0f || engine.isPaused() || isExpired())return;
            elapsed+=amount;
            if(elapsed>=DURATION || elapsed<nextFlash)return;
            nextFlash=elapsed+.065f+.045f*Misc.random.nextFloat();
            float facing=target.getFacing();
            Vector2f entry=WolfGrip.rotate(localEntry.x,localEntry.y,facing);
            Vector2f.add(entry,target.getLocation(),entry);
            Vector2f inward=WolfGrip.rotate(1f,0f,facing+localAngle);
            // Both endpoints must land on artwork inside the local patch around the torn socket.
            for(int attempt=0;attempt<48;attempt++){
                float r=radius*(float)Math.sqrt(Misc.random.nextFloat());
                Vector2f offset=WolfGrip.rotate(r,0f,360f*Misc.random.nextFloat());
                if(previousStart!=null && Vector2f.sub(offset,previousStart,null).lengthSquared()<radius*radius*.12f)continue;
                Vector2f origin=new Vector2f(entry).translate(inward.x*radius*.32f,inward.y*radius*.32f);
                Vector2f start=Vector2f.add(origin,offset,null);
                Vector2f span=WolfGrip.rotate(radius*(.26f+.35f*Misc.random.nextFloat()),0f,360f*Misc.random.nextFloat());
                Vector2f end=Vector2f.add(start,span,null);
                if(Vector2f.sub(end,origin,null).lengthSquared()>radius*radius ||
                        !painted(start,inward) || !painted(end,inward))continue;
                previousStart=offset;
                discharge(engine,source,target,start,end,color,Misc.random.nextFloat(),false);
                break;
            }
        }

        @Override public boolean isExpired(){
            return elapsed>=DURATION || target.isExpired() || !engine.isEntityInPlay(target);
        }
    }

    private static EmpArcEntityAPI.EmpArcParams arcParams(Color fringe,float glow){
        var params=new EmpArcEntityAPI.EmpArcParams();
        params.glowSizeMult=glow;
        params.glowColorOverride=fringe;
        return params;
    }

    static void clawHit(CombatEngineAPI engine,ShipAPI target,Vector2f point,Vector2f direction,float removed){
        clawHit(engine,target,point,direction,removed,3);
    }
    private static boolean onContactSurface(ShipAPI target, WeaponAPI part, boolean shieldHit, Vector2f p) {
        if (shieldHit) {
            ShieldAPI shield = target.getShield();
            return shield != null && shield.isOn() && shield.isWithinArc(p)
                    && Vector2f.sub(p,shield.getLocation(),null).lengthSquared() <= shield.getRadius()*shield.getRadius();
        }
        if (WolfClawSurface.at(target,p) != part) return false;
        if (part != null) return true;
        float ds = Vector2f.sub(p,target.getLocation(),null).lengthSquared();
        return WolfAim.hullGapSquared(target,p,ds,target.getCollisionRadius()) <= 1f;
    }

    // Walk across the same plate so a flash shortens where the claw skims an edge.
    private static Vector2f surfaceOffset(ShipAPI target, WeaponAPI part, boolean shieldHit, Vector2f start,
                                          float dx, float dy) {
        int steps = (int)Math.ceil(Math.hypot(dx,dy));
        Vector2f result = new Vector2f(start), sample = new Vector2f();
        for (int i=1; i<=steps; i++) {
            float t = i/(float)steps;
            sample.set(start.x+t*dx,start.y+t*dy);
            if (!onContactSurface(target,part,shieldHit,sample)) break;
            result.set(sample);
        }
        return result;
    }

    static void sweepFlash(CombatEngineAPI engine, ShipAPI target, Vector2f point, Vector2f otherTip,
                           Vector2f travel, boolean shieldHit, float removed) {
        WeaponAPI part = shieldHit ? null : WolfClawSurface.at(target,point);
        Vector2f tangent = new Vector2f(travel);
        if (tangent.lengthSquared() > .0001f) tangent.normalise();
        Vector2f spread = Vector2f.sub(otherTip,point,null);
        float weight = Math.min(.2f + .6f*Misc.random.nextFloat(), 4.5f/Math.max(1f,spread.length()));
        float along = 3f*Misc.random.nextFloat()-1.5f;
        Vector2f peak = surfaceOffset(target,part,shieldHit,point,
                weight*spread.x+along*tangent.x,weight*spread.y+along*tangent.y);
        float length = 4f + 5f*Misc.random.nextFloat();
        float cross = 3.6f*(Misc.random.nextFloat()-.5f);
        Vector2f tail = surfaceOffset(target,part,shieldHit,peak,
                -length*tangent.x-cross*tangent.y,-length*tangent.y+cross*tangent.x);
        Color fringe = Global.getSettings().getWeaponSpec("ioncannon").getGlowColor();
        var params = arcParams(fringe,.12f+.12f*Misc.random.nextFloat());
        params.glowAlphaMult = .54f+.35f*Misc.random.nextFloat();
        params.movementDurOverride = .055f+.045f*Misc.random.nextFloat();
        if (Vector2f.sub(peak,tail,null).lengthSquared() >= 1f) {
            var arc = engine.spawnEmpArcVisual(tail,target,peak,target,1.9f,fringe,Color.WHITE,params);
            arc.setRenderGlowAtStart(false);
            arc.setSingleFlickerMode(true);
            arc.setCoreWidthOverride(.65f);
            arc.setLayer(CombatEngineLayers.ABOVE_PARTICLES);
        } else {
            engine.addHitParticle(peak,target.getVelocity(),4f,.8f,params.movementDurOverride,fringe);
        }
        float heading=(float)Math.toDegrees(Math.atan2(travel.y,travel.x));
        clawDebris(engine,target,point,heading,removed,1);
    }

    static void clawHit(CombatEngineAPI engine,ShipAPI target,Vector2f point,Vector2f direction,float removed,int arcs){
        Color fringe=arcs>0?Global.getSettings().getWeaponSpec("ioncannon").getGlowColor():null;
        float heading=(float)Math.toDegrees(Math.atan2(direction.y,direction.x));
        float radius=Math.min(14f,Math.max(4f,.32f*target.getCollisionRadius()));
        for(int i=0;i<arcs;i++){
            float spacing=120f;
            float angle=heading+spacing*(i+.45f*(Misc.random.nextFloat()-.5f));
            Vector2f tip=WolfGrip.rotate(radius*(.60f+.4f*Misc.random.nextFloat()),0f,angle);
            tip.translate(point.x,point.y);
            var arc=engine.spawnEmpArcVisual(point,target,tip,target,2f,fringe,Color.WHITE,arcParams(fringe,.24f));
            arc.setSingleFlickerMode(true);
            arc.setCoreWidthOverride(.72f);
            arc.setLayer(CombatEngineLayers.ABOVE_PARTICLES);
        }
        clawDebris(engine,target,point,heading,removed,Math.max(1,arcs));
    }

    private static void clawDebris(CombatEngineAPI engine,ShipAPI target,Vector2f point,float heading,float removed,int basePieces){
        if(removed>0f){
            int pieces=Math.min(17,basePieces+Math.round(removed*18f));
            engine.spawnDebrisSmall(point,target.getVelocity(),pieces,heading,95f,22f,60f,380f);
        }
    }

    static void metalBurst(CombatEngineAPI engine, Vector2f point, Vector2f carry, float heading, int pieces) {
        engine.spawnDebrisSmall(point, carry, pieces, heading, 68f, 22f, 54f, 300f);
        for (int i = 0; i < pieces; i++) {
            float angle = heading + 78f * (Misc.random.nextFloat() - .5f);
            Vector2f drift = WolfGrip.rotate(28f + 33f * Misc.random.nextFloat(), 0f, angle);
            Vector2f.add(drift, carry, drift);
            engine.addHitParticle(point, drift, 1.5f + Misc.random.nextFloat(), .65f,
                    .08f + .06f * Misc.random.nextFloat(), METAL_SPARK);
        }
        Vector2f drift = WolfGrip.rotate(16f, 0f, heading);
        Vector2f.add(drift, carry, drift);
        engine.addNebulaSmokeParticle(point, drift, 4f + pieces, 1.45f, .2f, .42f, .34f, METAL_DUST);
    }

    private static void breakCloud(CombatEngineAPI engine, Vector2f joint, Vector2f carry) {
        engine.spawnExplosion(joint, carry, BREAK_FLASH, 12f, .19f);
        for (int i = 0; i < 8; i++) {
            float angle = (i + Misc.random.nextFloat()) * 45f;
            Vector2f offset = WolfGrip.rotate(2f + 5f * Misc.random.nextFloat(), 0f, angle);
            Vector2f position = Vector2f.add(joint, offset, null);
            offset.scale(2.4f);
            engine.addNebulaSmokeParticle(position, Vector2f.add(carry, offset, null),
                    9f + 6f * Misc.random.nextFloat(), 1.65f, .10f, .36f, .68f, BREAK_SMOKE);
        }
    }

    static void contactGlow(CombatEngineAPI engine,ShipAPI ship,Vector2f point) {
        engine.addHitParticle(point,ship.getVelocity(),12f,.55f,.085f,METAL_SPARK);
    }

    static final class PalmWake {
        private final CombatEngine nativeEngine;
        private final Vector2f previous = new Vector2f(), previousHull = new Vector2f();
        private boolean sampled;

        PalmWake(CombatEngine engine) {
            nativeEngine = engine;

        }

        void advance(Vector2f palm, Vector2f hull, Vector2f carry, float dt) {
            if (dt <= 0f) return;
            // Only the arm's motion relative to the moving body drives the wake.
            float dx = palm.x - previous.x - (hull.x - previousHull.x);
            float dy = palm.y - previous.y - (hull.y - previousHull.y);
            float length = (float)Math.hypot(dx, dy);
            if (sampled && length > 14f * dt && length < 64f &&
                    nativeEngine.getViewport().isNearViewport(palm, 48f)) {
                float gain = (1f - (float)Math.exp(-18f * dt)) * Math.min(240f, length/dt);
                push(nativeEngine.getNebulaSmokeParticles(), palm, dx, dy, length, gain, carry);
                push(nativeEngine.getSmokeParticles(), palm, dx, dy, length, gain, carry);
            }
            previous.set(palm);
            previousHull.set(hull);
            sampled = true;
        }

        private void push(DynamicParticleGroup group, Vector2f palm, float dx, float dy,
                          float length, float gain, Vector2f carry) {
            float ux = dx / length, uy = dy / length;
            for (var p : group.getParticles()) {
                float x = p.getX() - palm.x, y = p.getY() - palm.y;
                float along = Math.max(-length, Math.min(0f, x*ux + y*uy));
                float ax = x - along*ux, ay = y - along*uy;
                float falloff = 1f - (ax*ax + ay*ay) / (17f*17f);
                if (falloff <= 0f) continue;
                float side = Math.signum(ux*y - uy*x);
                float impulse = gain * falloff * falloff;
                float vx = p.getDx() - carry.x, vy = p.getDy() - carry.y;
                float lateral = side * Math.max(0f, Math.min(impulse, 110f - side*(-vx*uy + vy*ux)));
                float forward = Math.max(0f, Math.min(.55f*impulse, 92f - (vx*ux + vy*uy)));
                p.setVel(p.getDx() + forward*ux - lateral*uy, p.getDy() + forward*uy + lateral*ux);
            }
        }
    }
}
