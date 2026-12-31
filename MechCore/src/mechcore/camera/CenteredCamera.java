package mechcore.camera;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.combat.CombatState;

import org.lwjgl.opengl.GL11;
import org.lwjgl.util.vector.Vector2f;

/** Coordinates passed to physics and targeting always remain world coordinates. */
public final class CenteredCamera {
    private static java.util.Set<String> cameraMods = java.util.Set.of();
    private static java.util.Set<String> reservedShift = java.util.Set.of();
    private static java.util.Set<String> stabilizedTurnHulls = java.util.Set.of();

    public static void configure(java.util.Set<String> hullMods, java.util.Set<String> shiftHulls) {
        configure(hullMods, shiftHulls, java.util.Set.of());
    }

    public static void configure(java.util.Set<String> hullMods, java.util.Set<String> shiftHulls,
                                 java.util.Set<String> stabilizedHulls) {
        cameraMods = java.util.Set.copyOf(hullMods);
        reservedShift = java.util.Set.copyOf(shiftHulls);
        stabilizedTurnHulls = java.util.Set.copyOf(stabilizedHulls);
        leave();
    }

    private static boolean eligible(ShipAPI ship) {
        for (String id : cameraMods) if (ship.getVariant().hasHullMod(id)) return true;
        return false;
    }

    private static float angle, cos = 1f, sin;
    private static ShipAPI owner;
    private static boolean drawingWorld;
    private static ViewportAPI viewport;
    private static ShipAPI aimShip;
    private static boolean directionSet;
    private static boolean stabilizeTurns;
    private static final PrecisionSteering precision = new PrecisionSteering();
    private static final Vector2f bearing = new Vector2f(), steer = new Vector2f();
    private static int lastMouseX, lastMouseY;
    private static final Vector2f visualPoint = new Vector2f();

    private static ShipAPI poseOwner;
    private static boolean actionTurning;
    private static float viewHeading, lastSampleTime, returnOffset;
    private static boolean offsetRequested, framingAttack, attacking, headingHeld;
    private static final float FLIGHT_RESPONSE = .020f;
    private static final float RETURN_RESPONSE = .095f, MAX_RETURN_RATE = 600f;
    private static float framingWeight, entryWeight, transitionTime;
    private static float focusTime;
    private static final Vector2f focus=new Vector2f();

    // Hold the entry bearing across the full swing, including automatic repositioning.
    public static void updatePose(ShipAPI ship, boolean lockHeading, boolean allowOffset, boolean inAttack) {
        CombatEngineAPI engine = Global.getCombatEngine();
        if (engine == null || ship != engine.getPlayerShip()) return;
        poseOwner=ship;
        attacking=inAttack || allowOffset;
        actionTurning=lockHeading;
        offsetRequested=allowOffset;
    }
    private static float signedAngle(float degrees) {
        return (float)Math.IEEEremainder(degrees, 360.0);
    }

    private static float clamp(float value, float limit) {
        return Math.max(-limit, Math.min(limit, value));
    }

    private static float cameraHeading(ShipAPI ship, float time) {
        float facing = ship.getFacing();
        boolean hold = ship == poseOwner && (actionTurning || offsetRequested || (attacking && framingWeight > 0f));
        if (ship != owner || time < lastSampleTime) {
            viewHeading = facing;
            headingHeld = hold;
            returnOffset = 0f;
            lastSampleTime = time;
            return viewHeading;
        }
        float dt = time - lastSampleTime;
        if (dt <= 0f) return viewHeading;
        lastSampleTime = time;

        if (hold) {
            headingHeld = true;
            returnOffset = 0f;
            return viewHeading;
        }
        if (headingHeld) {
            returnOffset = signedAngle(viewHeading - facing);
            headingHeld = false;
        }
        if (Math.abs(returnOffset) > .1f) {
            // Ease only the heading left over from the attack. New steering acts immediately.
            float fraction = (float)-Math.expm1(-dt / RETURN_RESPONSE);
            returnOffset -= clamp(returnOffset * fraction, MAX_RETURN_RATE * dt);
            viewHeading = signedAngle(facing + returnOffset);
        } else {
            returnOffset = 0f;
            float error = signedAngle(facing - viewHeading);
            float fast = stabilizeTurns ? ramp((Math.abs(ship.getAngularVelocity())-25f)/85f) : 0f;
            float response = stabilizeTurns ? .24f-.16f*fast : FLIGHT_RESPONSE;
            float step = error * (float)-Math.expm1(-dt / response);
            if (stabilizeTurns) {
                float rate = 65f + 155f*fast + Math.min(155f, 1.8f * Math.abs(error));
                step = clamp(step, rate * dt);
            }
            viewHeading = signedAngle(viewHeading + step);
        }
        return viewHeading;
    }

    private static void updateFraming(ShipAPI ship,float time) {
        boolean reset=ship!=owner || time<lastSampleTime;
        float dt=reset?0f:Math.min(.12f,Math.max(0f,time-lastSampleTime));
        boolean requested=ship==poseOwner && offsetRequested;
        if(reset){
            framingAttack=requested;
            framingWeight=entryWeight=requested?1f:0f;
            transitionTime=0f;
            focus.set(ship.getLocation());
            focusTime=time;
        }else{
            if(requested!=framingAttack){
                framingAttack=requested;
                entryWeight=framingWeight;
                transitionTime=0f;
            }
            float seconds=framingAttack?.32f:.48f;
            transitionTime=Math.min(seconds,transitionTime+dt);
            float t=transitionTime/seconds;
            float ease=t*t*t*(10f+t*(-15f+6f*t));
            framingWeight=entryWeight+((framingAttack?1f:0f)-entryWeight)*ease;
            if(transitionTime==seconds)framingWeight=framingAttack?1f:0f;
        }
        angle=90f-cameraHeading(ship,time);
    }

    public static void refresh(CombatState state) {
        CombatEngineAPI engine = Global.getCombatEngine();
        ShipAPI ship = engine == null ? null : engine.getPlayerShip();
        if (!CameraAgent.healthy() || ship == null || !ship.isAlive() || ship.isHulk() || ship.getHullSpec() == null
                || ship.getVariant() == null || !eligible(ship)
                || state.isAutopilotOn() || state.isShowingCommandUI() || state.getCommandUIOpacity() > .001f
                || state.isShowingDialog() || state.isShowingCodex() || state.getEntityToFollowV2() != null
                || engine.getViewport().isExternalControl()
                || (engine.isCombatOver() && (ship.controlsLocked()
                    || !stabilizedTurnHulls.contains(ship.getHullSpec().getHullId())))) ship = null;
        if (ship != owner) {
            aimShip = null;
            directionSet = false;
            precision.initialized = false;
            stabilizeTurns = ship != null && stabilizedTurnHulls.contains(ship.getHullSpec().getHullId());
        }
        viewport = ship == null ? null : engine.getViewport();
        if(ship==null){leave(); angle=0f; cos=1f; sin=0f; return;}
        else updateFraming(ship,engine.getTotalElapsedTime(false));
        owner=ship;
        double r = Math.toRadians(angle);
        cos = (float)Math.cos(r);
        sin = (float)Math.sin(r);
    }

    public static boolean available() { return CameraAgent.healthy(); }

    public static boolean active() {
        if (owner == null) return false;
        CombatEngineAPI engine = Global.getCombatEngine();
        return engine != null && engine.getPlayerShip() == owner && owner.isAlive() && !owner.isHulk();
    }
    public static void leave() {
        owner=null; viewport=null; aimShip=null; drawingWorld=false; directionSet=false;
        precision.initialized=false; stabilizeTurns=false; keyboardPilot=null;
        headingHeld=attacking=false; returnOffset=0f;
        poseOwner=null; actionTurning=false; offsetRequested=false; framingWeight=0f; framingAttack=false;
    }
    public static void center(Vector2f calculated) {
        if(!active())return;
        Vector2f pilot=owner.getLocation();
        float time=Global.getCombatEngine().getTotalElapsedTime(false);
        float dt=Math.min(.12f,Math.max(0f,time-focusTime));
        focusTime=time;
        if(framingWeight==0f){
            focus.set(pilot);
            calculated.set(pilot);
            return;
        }
        // Ease the stock pan and automatic footwork through a small world-space follow area.
        float halfSpan=.14f*Math.min(viewport.getVisibleWidth(),viewport.getVisibleHeight());
        float dx=calculated.x-pilot.x, dy=calculated.y-pilot.y;
        float limit=Math.min(1f,halfSpan/Math.max(.001f,(float)Math.hypot(dx,dy)));
        float follow=(float)-Math.expm1(-dt/.24f);
        focus.translate((pilot.x+dx*limit-focus.x)*follow,(pilot.y+dy*limit-focus.y)*follow);
        dx=focus.x-pilot.x;dy=focus.y-pilot.y;
        limit=Math.min(1f,halfSpan/Math.max(.001f,(float)Math.hypot(dx,dy)));
        calculated.set(pilot.x+dx*limit*framingWeight,pilot.y+dy*limit*framingWeight);
    }
    public static boolean steeringKey(int key, Object binding, Object strafeBinding) {
        if (!org.lwjgl.input.Keyboard.isKeyDown(key)) return false;
        boolean shift = key == org.lwjgl.input.Keyboard.KEY_LSHIFT || key == org.lwjgl.input.Keyboard.KEY_RSHIFT;
        return !(shift && binding == strafeBinding && active() && reservedShift.contains(owner.getHullSpec().getHullId()));
    }


    // Native Ortho owns its push/pop pair. Rotate that projection only.
    public static void projection(float left, float right, float bottom, float top, float depth, boolean sky) {
        com.fs.graphics.util.B.o00000(left,right,bottom,top,depth);
        if (!active()) return;
        float x = (right+left)*.5f, y = (top+bottom)*.5f;
        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glTranslatef(x,y,0);
        if (sky) {
            float cover = (float)Math.hypot(right-left,top-bottom)/Math.min(right-left,top-bottom);
            GL11.glScalef(cover,cover,1);
        }
        GL11.glRotatef(angle,0,0,1);
        GL11.glTranslatef(-x,-y,0);
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
    }

    public static void render(com.fs.starfarer.combat.CombatEngine engine, boolean hud) {
        drawingWorld = active();
        try { engine.render(hud); } finally { drawingWorld = false; }
    }

    // GraphicsLib rebuilds world projections for each offscreen ship texture.
    public static void shaderOrtho(double left,double right,double bottom,double top,double near,double far) {
        GL11.glOrtho(left,right,bottom,top,near,far);
        if (!active()) return;
        float cx=(float)((left+right)*.5), cy=(float)((bottom+top)*.5);
        GL11.glTranslatef(cx,cy,0);
        GL11.glRotatef(angle,0,0,1);
        GL11.glTranslatef(-cx,-cy,0);
    }
    public static Vector2f shaderWorldPoint(Vector2f point) {
        return active()?forward(point,new Vector2f()):point;
    }
    public static float shaderAngle(float worldAngle) {
        return active()?worldAngle+angle:worldAngle;
    }
    public static org.lwjgl.util.vector.Vector3f shaderDirection(org.lwjgl.util.vector.Vector3f v) {
        if (!active()) return v;
        return new org.lwjgl.util.vector.Vector3f(cos*v.x-sin*v.y,sin*v.x+cos*v.y,v.z);
    }
    public static void normalUniform(int location,float degrees,float flatness,float flipX,float flipY) {
        org.lwjgl.opengl.GL20.glUniform4f(location,shaderAngle(degrees),flatness,flipX,flipY);
    }

    // Temporary viewport coordinates for native world-layer culling only.
    public static Vector2f cullPoint(ViewportAPI view, Vector2f p) {
        if (!drawingWorld || view != viewport || view == null || !active()) return p;
        return forward(p, visualPoint);
    }

    private static Vector2f forward(Vector2f world, Vector2f out) {
        Vector2f c = viewport.getCenter();
        float dx = world.x-c.x, dy = world.y-c.y;
        out.set(c.x+cos*dx-sin*dy,c.y+sin*dx+cos*dy);
        return out;
    }
    public static void reticle(Vector2f copy) {
        if (active()) forward(copy,copy);
    }
    // A single current-target card follows the hull. Multi-target roster cards retain their list layout.
    public static float cardPosition(float listPosition,ShipAPI target,int count,float width,float height,boolean horizontal) {
        if(!active() || count!=1 || owner.getShipTarget()!=target) return listPosition;
        Vector2f at=forward(target.getLocation(),visualPoint);
        float x=viewport.convertWorldXtoScreenX(at.x);
        float y=viewport.convertWorldYtoScreenY(at.y);
        float padding=4f;
        float hull=viewport.convertWorldWidthToScreenWidth(target.getCollisionRadius());
        float w=org.lwjgl.opengl.Display.getWidth(), h=org.lwjgl.opengl.Display.getHeight();
        if(x<0 || x>w || y<0 || y>h){
            float dx=x-w*.5f,dy=y-h*.5f;
            float fraction=Math.min((w-width-2f*padding)/Math.max(1f,2f*Math.abs(dx)),
                                    (h-height-2f*padding)/Math.max(1f,2f*Math.abs(dy)));
            return horizontal ? (w-width)*.5f+dx*fraction : (h-height)*.5f+dy*fraction;
        }
        float left=x+ hull*.72f +padding;
        if(left+width>w-padding)left=x-hull*.72f-width-padding;
        return horizontal ? Math.max(padding,Math.min(w-width-padding,left))
                          : Math.max(padding,Math.min(h-height-padding,y+Math.min(hull*.55f,65f)-height*.5f));
    }
    public static boolean hideOffscreenDetail(ShipAPI target,boolean fixed) {
        if(fixed || !active() || target==null || target!=owner.getShipTarget())return false;
        Vector2f at=forward(target.getLocation(),visualPoint);
        return at.x<viewport.getLLX() || at.x>viewport.getLLX()+viewport.getVisibleWidth()
            || at.y<viewport.getLLY() || at.y>viewport.getLLY()+viewport.getVisibleHeight();
    }
    public static boolean pinVisibleReticle(boolean clipped,Vector2f adjusted,Vector2f original) {
        if(active() && clipped && original.x>=viewport.getLLX() && original.x<=viewport.getLLX()+viewport.getVisibleWidth()
                && original.y>=viewport.getLLY() && original.y<=viewport.getLLY()+viewport.getVisibleHeight()){
            adjusted.set(original);
            return false;
        }
        if(active() && clipped){
            Vector2f center=viewport.getCenter();
            float dx=original.x-center.x,dy=original.y-center.y;
            float inset=viewport.convertScreenWidthToWorldWidth(36f);
            float fit=Math.min((viewport.getVisibleWidth()*.5f-inset)/Math.max(.001f,Math.abs(dx)),
                               (viewport.getVisibleHeight()*.5f-inset)/Math.max(.001f,Math.abs(dy)));
            adjusted.set(center.x+dx*fit,center.y+dy*fit);
        }
        return clipped;
    }
    private static boolean labelPushed;
    public static void labelStart(float x,float y) {
        labelPushed = drawingWorld && active();
        if (!labelPushed) return;
        GL11.glPushMatrix();
        GL11.glTranslatef(x,y,0);
        GL11.glRotatef(-angle,0,0,1);
        GL11.glTranslatef(-x,-y,0);
    }
    public static void labelEnd() {
        if (labelPushed) GL11.glPopMatrix();
        labelPushed = false;
    }
    public static void chipScissor(int x, int y, int w, int h) {
        if (drawingWorld && active()) {
            float cx = viewport.convertWorldXtoScreenX(viewport.getCenter().x);
            float cy = viewport.convertWorldYtoScreenY(viewport.getCenter().y);
            float dx = x+w*.5f-cx, dy = y+h*.5f-cy;
            float sx = cx+cos*dx-sin*dy, sy = cy+sin*dx+cos*dy;
            float hw = .5f*(Math.abs(cos)*w+Math.abs(sin)*h);
            float hh = .5f*(Math.abs(sin)*w+Math.abs(cos)*h);
            x = (int)Math.floor(sx-hw); y = (int)Math.floor(sy-hh);
            w = (int)Math.ceil(sx+hw)-x; h = (int)Math.ceil(sy+hh)-y;
        }
        GL11.glScissor(x,y,w,h);
    }

    // The native functions return UI-scaled pixels. Preserve zoom and pixel scaling.
    private static int rawX, rawY;
    public static int mouseX(int x,int y) { return virtualMouse(x,y,true); }
    public static int mouseY(int x,int y) { return virtualMouse(x,y,false); }
    private static int virtualMouse(int mx,int my,boolean x) {
        rawX = mx; rawY = my;
        if (!active()) return x ? mx : my;
        Vector2f c = viewport.getCenter();
        float dx = viewport.convertScreenXToWorldX(mx)-c.x;
        float dy = viewport.convertScreenYToWorldY(my)-c.y;
        return Math.round(x ? viewport.convertWorldXtoScreenX(c.x+cos*dx+sin*dy)
                            : viewport.convertWorldYtoScreenY(c.y-sin*dx+cos*dy));
    }

    // Latch a visible hull only for the native turn command. Gun aim, right-click and R keep the actual cursor.
    private static ShipAPI keyboardPilot;
    private static float manualYawTime;

    public static void manualYawRequested() {
        if (!stabilizeTurns || !active()) return;
        keyboardPilot = owner;
        manualYawTime = Global.getCombatEngine().getTotalElapsedTime(false);
        precision.initialized = false;
    }

    public static boolean precisionSteering(ShipAPI ship) {
        return ship == owner && stabilizeTurns && active();
    }

    public static boolean useMouseYaw(boolean nativeTurn) {
        if (stabilizeTurns && owner != null && poseOwner == owner && (actionTurning || offsetRequested)) {
            precision.initialized = false;
            return false;
        }
        if (nativeTurn || !stabilizeTurns || !active()) {
            keyboardPilot = null;
            return nativeTurn;
        }
        if (owner.controlsLocked() || Global.getCombatEngine().isPaused()) return false;
        if (keyboardPilot == owner) {
            // Allow a brief hand-off after the last keyboard turn before following the sight again.
            float sinceManual = Global.getCombatEngine().getTotalElapsedTime(false) - manualYawTime;
            if (sinceManual >= 0f && sinceManual < .12f) return false;
            keyboardPilot = null;
        }
        return true;
    }

    public static Vector2f turnTarget(Vector2f cursor) {
        if (!active()) return cursor;
        CombatEngineAPI engine = Global.getCombatEngine();
        if (stabilizeTurns) return precision.turn(engine.getTotalElapsedTime(false));
        ShipAPI selected = owner.getShipTarget();
        int mx = rawX, my = rawY;
        if (!directionSet || (long)(mx-lastMouseX)*(mx-lastMouseX)+(long)(my-lastMouseY)*(my-lastMouseY)>36 || (aimShip!=null && !valid(engine,aimShip))) {
            directionSet=true;
            float dxCursor=cursor.x-owner.getLocation().x;
            float dyCursor=cursor.y-owner.getLocation().y;
            lastMouseX=mx; lastMouseY=my;
            float deadZone=viewport.convertScreenWidthToWorldWidth(18f);
            if (dxCursor*dxCursor+dyCursor*dyCursor<=deadZone*deadZone) {
                aimShip = null;
                double heading=Math.toRadians(owner.getFacing());
                bearing.set((float)Math.cos(heading)*100f,(float)Math.sin(heading)*100f);
                return Vector2f.add(owner.getLocation(),bearing,steer);
            } else {
                bearing.set(dxCursor,dyCursor);
            }
            aimShip = null;
            if(valid(engine,selected) && selected.isPointInBounds(cursor)){
                aimShip=selected;
                return selected.getLocation();
            }
            float nearest = Float.POSITIVE_INFINITY;
            for (ShipAPI enemy : engine.getShips()) {
                if (!valid(engine,enemy)) continue;
                float dx = cursor.x-enemy.getLocation().x, dy = cursor.y-enemy.getLocation().y;
                float d = dx*dx+dy*dy;
                if (d < nearest && d <= enemy.getCollisionRadius()*enemy.getCollisionRadius()
                        && enemy.isPointInBounds(cursor)) {
                    nearest = d; aimShip = enemy;
                }
            }
        }
        return aimShip == null ? Vector2f.add(owner.getLocation(),bearing,steer) : aimShip.getLocation();
    }
    private static float ramp(float t) {
        t=Math.max(0f,Math.min(1f,t));
        return t*t*(3f-2f*t);
    }

    /** Screen position sets a turn rate. Weapon aim keeps the full inverse-projected cursor. */
    private static final class PrecisionSteering {
        boolean initialized;
        private int rearDirection;
        private float lastTick, heading, rate, previousDemand;

        Vector2f turn(float now) {
            float facing = owner.getFacing();
            if (!initialized || now < lastTick || now - lastTick > .35f) {
                initialized = true;
                lastTick = now;
                heading = facing;
                rate = previousDemand = 0f;
                rearDirection = -1;
            }
            float dt = now - lastTick;
            lastTick = now;
            float halfWidth = .5f * viewport.convertWorldWidthToScreenWidth(viewport.getVisibleWidth());
            float halfHeight = .5f * viewport.convertWorldHeightToScreenHeight(viewport.getVisibleHeight());
            Vector2f pilot = forward(owner.getLocation(), steer);
            float x = rawX - viewport.convertWorldXtoScreenX(pilot.x);
            float y = rawY - viewport.convertWorldYtoScreenY(pilot.y);
            float fine = Math.max(10f, Math.min(20f, halfHeight / 30f));
            float lateral = Math.max(0f, (Math.abs(x) - fine) / Math.max(1f, halfWidth - fine));
            float aft = Math.max(0f, (-y - fine) / Math.max(1f, halfHeight - fine));
            float extent = Math.min(1f, Math.max(lateral, aft));
            // Rear-left and rear-right retain their own sign. Directly astern use the last side
            // outside the center strip so small movements across the rear axis cannot flip yaw.
            if (Math.abs(x) > fine) rearDirection = x < 0f ? 1 : -1;
            float outer = ramp((extent-.08f)/.92f);
            float bearingWeight = ramp((float)Math.atan2(Math.abs(x),y)/(float)(Math.PI*.5));
            // A deliberate side or rear pull reaches cruising yaw sooner than an equally wide forward aim.
            float rest = 1f-outer;
            float authority = outer + bearingWeight*rest*(1f-rest*rest);
            float fineFraction = .12f*(float)-Math.expm1(-12f*extent)+.16f*extent;
            float fraction = fineFraction+(1f-fineFraction)*authority;
            // Native hull, flight system, skills, damage and cruise modifiers own the available turn rate.
            float maxRate=Math.max(0f,owner.getMaxTurnRate());
            float demand=rearDirection*maxRate*fraction;
            if (demand==0f || demand*previousDemand<0f) {
                heading=facing;
                rate=0f;
            }
            float response=.19f-.135f*authority;
            float blend=(float)-Math.expm1(-dt/response);
            float change=demand-rate;
            heading=signedAngle(heading+demand*dt-change*response*blend);
            rate=clamp(rate+change*blend,maxRate);
            previousDemand=demand;
            // Lead the native turn controller by the braking angle of the requested yaw.
            // Releasing the helm clears both leads and lets native counter-thrust arrest existing rotation.
            float brakingAngle=rate*Math.abs(rate)/(2f*Math.max(1f,owner.getTurnAcceleration()));
            float lead=clamp(brakingAngle,55f)*authority;
            heading=signedAngle(facing+clamp(signedAngle(heading-facing),20f+25f*authority));
            double radians=Math.toRadians(heading+lead);
            steer.set(owner.getLocation().x + 1000f * (float)Math.cos(radians),
                      owner.getLocation().y + 1000f * (float)Math.sin(radians));
            return steer;
        }
    }

    private static boolean valid(CombatEngineAPI engine, ShipAPI ship) {
        return ship!=null && ship.isAlive() && !ship.isHulk() && ship.isTargetable() && !ship.isPhased()
            && ship.getOwner()==1-owner.getOwner() && engine.isEntityInPlay(ship)
            && (engine.getFogOfWar(owner.getOwner())==null || engine.getFogOfWar(owner.getOwner()).isVisible(ship));
    }
}
