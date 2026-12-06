package xi.arsenal;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.graphics.SpriteAPI;
import com.fs.starfarer.api.loading.WeaponSlotAPI;
import com.fs.starfarer.settings.OoOO;
import java.awt.Color;
import java.util.*;
import org.lwjgl.util.vector.Vector2f;

/** Generic rigid-rifle / two-hand pose. The owning weapon controller supplies
 * its single local clock; native callbacks only reapply the sampled transform.
 * Arms retain native slot pivots; shoulder and forearm share group movement.
 */
public final class RifleBracedPose implements AutoCloseable {
    public static final String KEY="xi.arsenal.rifle.brace";
    public static final float ENTER_SECONDS=.55f,EXIT_SECONDS=.4f;
    private final Thread owner=Thread.currentThread();
    private final ShipAPI ship;
    private final WeaponAPI gun;
    private final RifleBraceProfile profile;
    private final Map<WeaponAPI,Part> parts=new IdentityHashMap<>();
    private final List<ShieldLink> shields=new ArrayList<>();
    private final Map<WeaponAPI,WingLink> wings=new IdentityHashMap<>();
    private final Map<Object,ForegroundLayer> foregroundLayers=new IdentityHashMap<>();
    private final boolean foreground;
    private final Part body,right,left,leftCover;
    private final Vector2f rightPalm,leftPalm,gunGrip,gunSupport;
    private final Vector2f gunShift=new Vector2f();
    private final boolean originalBitmapHidden;
    private boolean bitmapOwned,closed,requested,previousRequested;
    private float weight,age,startWeight,aim,rightError,leftError,bodyYaw,rightAngle,leftAngle;
    /** 握把标定残差：两个标记点在各自贴图上被假定为同一张 102×360 画布，
     *  实际加载的枪/臂贴图尺寸或旋转中心不同就会留下一个恒定偏差。
     *  它不随动作进度或瞄准角变化，所以 ready() 必须按「残差 + 容差」判断，
     *  否则姿态视觉上已经合拢（weight=1）却永远判不通过，玩家永远打不出这一发。 */
    private final float rightResidual,rightTolerance;
    private LeftArmAttachments attachments;
    private final float leftEntryRelative;
    private final Vector2f leftAttachmentShift=new Vector2f();
    private SpriteAPI paintedGun;private final Vector2f paintedOrigin=new Vector2f();private float paintedAngle;
    private boolean reachable,outOfReach;
    private RifleBraceNativeKinematics.Solution solution,lastReachable;
    private float[] solvedInput;private long solverSamples,applications;

    public RifleBracedPose(ShipAPI ship,WeaponAPI gun){
        this.ship=Objects.requireNonNull(ship);this.gun=Objects.requireNonNull(gun);
        profile=Objects.requireNonNull(RifleBraceProfile.forWeapon(gun),"Measured rifle/arm profile required");
        if(gun.getShip()!=ship||gun.getSlot()==null||!"ARM_R_SOURCE".equals(gun.getSlot().getId()))throw new IllegalArgumentException("Brace requires this ship's visible right rifle");
        if(ship.getCustomData().containsKey(KEY)||ship.getCustomData().containsKey(RifleFiringPose.KEY)||(!profile.scaledRig()&&ship.getCustomData().containsKey(RifleFiringPose.KEY+".releaseRig"))||FullSalvoPose.isBlockingRifle(ship))throw new IllegalStateException("Another upper-body pose owns this ship");
        for(WeaponAPI w:ship.getAllWeapons())if(w.getSlot()!=null){
            String slot=w.getSlot().getId();
            boolean xiLeg="LEGS".equals(slot)&&profile==RifleBraceProfile.XI&&XiRifleLegPose.supports(ship)
                    &&w.isDecorative()&&w.isBeam();
            if(!xiLeg&&!Set.of("BODY","BODY_ARMOR","HEAD","ARM_R","ARM_L","SHOULDER_R","SHOULDER_L","SHOULDER_R_UNDER","SHOULDER_L_UNDER","BACKPACK","SHIELD_L_COVER").contains(slot))continue;
            if(profile==RifleBraceProfile.HINU&&"BACKPACK".equals(slot))continue;
            parts.put(w,new Part(w));
        }
        body=find("BODY");right=find("ARM_R");left=find("ARM_L");leftCover=find("SHIELD_L_COVER");
        if(body==null||right==null||left==null)throw new IllegalStateException("Brace requires real body and both arm bones");
        if(profile==RifleBraceProfile.HINU)for(WeaponAPI w:ship.getAllWeapons())if(w.getSlot()!=null&&Set.of("WING_L","WING_R").contains(w.getSlot().getId()))wings.put(w,new WingLink(w));
        leftEntryRelative=left.baseRelative;
        SpriteAPI rs=right.weapon.getSprite(),ls=left.weapon.getSprite(),gs=RifleScaledMount.sprite(gun);
        rightPalm=profile.rightLocal(rs);
        leftPalm=profile.leftLocal(ls);
        Vector2f center=RifleScaledMount.baseCenter(gun);
        gunGrip=profile.local(gs,profile.gunGripX(),profile.gunGripY(),center.x,center.y);
        gunSupport=profile.local(gs,profile.supportX(),profile.supportY(),center.x,center.y);
        rightResidual=Vector2f.sub(gunGrip,rightPalm,new Vector2f()).length();
        rightTolerance=rightResidual+.75f;
        aim=gun.getCurrAngle();rightAngle=right.weapon.getCurrAngle();leftAngle=left.weapon.getCurrAngle();
        originalBitmapHidden=ship.isDoNotRenderSprite();ship.setCustomData(KEY,this);
        for(ShipAPI module:ship.getChildModulesCopy())if(module.getParentStation()==ship&&module.getStationSlot()!=null&&"SHIELD_L".equals(module.getStationSlot().getId())&&module.isAlive()&&(profile!=RifleBraceProfile.HINU||HiNuShieldCombat.isShield(ship,module)))shields.add(new ShieldLink(module));
        // Keep arms in their native render order. The separately layered
        // shield must sit above the legs but below the held rifle.
        foreground=true;
        if(foreground)Global.getCombatEngine().addLayeredRenderingPlugin(new Foreground());
    }
    private Part find(String id){for(Part p:parts.values())if(id.equals(p.slot))return p;return null;}
    public static RifleBracedPose instance(ShipAPI ship){Object o=ship==null?null:ship.getCustomData().get(KEY);return o instanceof RifleBracedPose p&&!p.closed?p:null;}
    public static boolean hiNuUpperBody(ShipAPI ship){RifleBracedPose p=instance(ship);return p!=null&&p.profile==RifleBraceProfile.HINU&&p.weight>0||HiNuUnarmedPose.instance(ship)!=null;}
    public static float hiNuTorsoFacing(ShipAPI ship){RifleBracedPose p=instance(ship);HiNuUnarmedPose fist=HiNuUnarmedPose.instance(ship);return fist!=null?fist.torsoFacing():ship.getFacing()+(p!=null&&p.profile==RifleBraceProfile.HINU&&p.reachable?p.bodyYaw:0);}
    public static Vector2f hiNuWingOrigin(WeaponAPI wing){RifleBracedPose p=instance(wing.getShip());HiNuUnarmedPose fist=HiNuUnarmedPose.instance(wing.getShip());Vector2f root=wing.getSlot().computePosition(wing.getShip());return fist!=null?fist.wingOrigin(wing):p!=null&&p.profile==RifleBraceProfile.HINU&&p.reachable?BimanualRifleKinematics.orbit(root,p.body.baseOrigin(),p.bodyYaw):root;}
    public static void applyHiNuWing(WeaponAPI wing){RifleBracedPose p=instance(wing.getShip());HiNuUnarmedPose fist=HiNuUnarmedPose.instance(wing.getShip());if(fist!=null){fist.applyWing(wing);return;}if(p==null||p.profile!=RifleBraceProfile.HINU||!p.reachable)return;p.requireOwner();p.writeWing(wing,p.bodyYaw);}
    private void writeWing(WeaponAPI wing,float yaw){WingLink link=wings.get(wing);if(link!=null)link.write(yaw);}
    private void writeWings(float yaw){if(profile==RifleBraceProfile.HINU)for(WeaponAPI w:ship.getAllWeapons())if(w.getSlot()!=null&&Set.of("WING_L","WING_R").contains(w.getSlot().getId()))writeWing(w,yaw);}
    public static boolean blocksGuard(ShipAPI ship){RifleBracedPose p=instance(ship);return HiNuUnarmedPose.instance(ship)!=null||p!=null&&((p.requested&&p.reachable)||p.weight>0);}
    public static Vector2f gunTranslation(WeaponAPI weapon){RifleBracedPose p=instance(weapon.getShip());return p!=null&&p.gun==weapon?new Vector2f(p.gunShift):null;}
    public static Vector2f armTranslation(ShipAPI ship,boolean left){RifleBracedPose p=instance(ship);if(p==null){HiNuUnarmedPose fist=HiNuUnarmedPose.instance(ship);return fist!=null&&left?fist.leftShift():null;}return left?new Vector2f(p.leftAttachmentShift):Vector2f.sub(HiNuGripAnchors.renderOrigin(p.right.weapon),p.right.weapon.getLocation(),null);}
    public static Float shieldAngle(ShipAPI ship) {
        HiNuUnarmedPose fist = HiNuUnarmedPose.instance(ship);
        if (fist != null) return fist.leftAngle();
        RifleBracedPose pose = instance(ship);
        // Out of reach the arm is back in its native one-hand pose and leftAngle is the last braced value.
        if (pose == null || !pose.profile.scaledRig() || !pose.reachable) return null;
        return pose.leftAngle;
    }
    public static void apply(WeaponAPI weapon){RifleBracedPose p=weapon==null?null:instance(weapon.getShip());if(p!=null&&p.parts.containsKey(weapon)){p.requireOwner();Part part=p.parts.get(weapon);if(!p.profile.scaledRig())part.observeNative();p.applyAll();}else if(weapon!=null){HiNuUnarmedPose fist=HiNuUnarmedPose.instance(weapon.getShip());if(fist!=null)fist.applyAll();}}
    public static void applyXiLeg(WeaponAPI weapon){
        RifleBracedPose pose=instance(weapon.getShip());
        if(pose==null)return;
        Part leg=pose.parts.get(weapon);
        if(leg!=null&&"LEGS".equals(leg.slot)&&pose.reachable){
            pose.requireOwner();
            pose.writeXiLeg(leg,pose.body.baseOrigin());
        }
    }

    /** Already ship-local combat time. Render/late reapply never changes this clock. */
    public void advance(float dt,boolean wanted,float rawAim){
        requireOwner();if(closed)return;
        if(!Float.isFinite(dt)||dt<0||!Float.isFinite(rawAim))throw new IllegalArgumentException("Invalid brace sample");
        requested=wanted;aim=rawAim;
        // Out of reach eases the hands apart like a normal exit instead of snapping to the one-hand pose.
        boolean engage=requested&&!outOfReach;
        if(engage!=previousRequested){age=0;startWeight=weight;previousRequested=engage;}
        age+=dt;float t=smoother(age/(engage?ENTER_SECONDS:EXIT_SECONDS));weight=startWeight+((engage?1:0)-startWeight)*t;
        applyAll();
    }
    public boolean ready(){return !closed&&requested&&reachable&&weight>.99999f&&rightError<=rightTolerance&&leftError<.75f;}
    public float weight(){return weight;}
    public float rightError(){return rightError;}
    public float leftError(){return leftError;}
    public float rightTolerance(){return rightTolerance;}
    public float gripResidual(){return rightResidual;}
    /** Actual private HiNu barrel drawn above native shields; native render resets its own barrel centre. */
    public Vector2f renderedGunPoint(float x,float y){requireOwner();if(paintedGun==null)throw new IllegalStateException("No native frame drawn yet");return HiNuGripAnchors.pixelToWorld(paintedGun,profile.width(),profile.height(),x,y,paintedOrigin,paintedAngle);}
    /** An unreachable extreme angle safely uses the native one-hand shot. */
    public boolean canRelease(){return ready()||!closed&&requested&&!reachable&&weight==0;}
    public boolean finished(){return closed||!requested&&weight<.00001f;}
    public void applyAll(){
        requireOwner();if(closed)return;if(ship.getCustomData().get(KEY)!=this)throw new IllegalStateException("Brace ownership replaced");
        applications++;
        if(profile.scaledRig())aim=gun.getCurrAngle();
        float facing=ship.getFacing();Vector2f b=body.baseOrigin();
        float restRight=aim,restLeft=profile.scaledRig()?facing:facing+left.baseRelative;
        Vector2f nativeRight=right.baseOrigin(),nativeLeft=left.baseOrigin();
        float[] input={b.x,b.y,nativeRight.x,nativeRight.y,nativeLeft.x,nativeLeft.y,facing,aim,restLeft};
        if(!Arrays.equals(input,solvedInput)){Part head=find("HEAD");solution=RifleBraceNativeKinematics.solve(b,nativeRight,nativeLeft,leftPalm,gunSupport,rightPalm,gunGrip,head==null?b:head.baseOrigin(),facing,aim,restLeft,profile);solvedInput=input;solverSamples++;}
        outOfReach=!solution.reachable();
        if(!outOfReach)lastReachable=solution;
        // While the hands are still closed, keep posing from the last reachable solution so they ease apart.
        RifleBraceNativeKinematics.Solution current=outOfReach&&weight>0?lastReachable:solution;
        boolean previouslyReachable=reachable;reachable=current!=null&&current.reachable();
        if(!reachable){
            // At the limits of the native firing arc, an anatomically valid
            // two-hand solution may not exist. Restore the native single-hand
            // pose rather than fold a limb or prevent the actual shot.
            for(Part p:parts.values())p.restore();
            for(ShieldLink shield:shields)shield.restore();
            if(attachments!=null){attachments.close();attachments=null;}
            leftAttachmentShift.set(0,0);
            writeWings(0);
            for(ForegroundLayer layer:foregroundLayers.values())layer.restore();
            if(bitmapOwned&&ship.isDoNotRenderSprite())ship.setDoNotRenderSprite(originalBitmapHidden);
            bitmapOwned=false;gunShift.set(0,0);rightError=leftError=100000;
            weight=0;startWeight=0;age=0;if(profile.scaledRig())RifleScaledMount.reconcile(gun);return;
        }
        if(profile.scaledRig()&&attachments==null)attachments=new LeftArmAttachments(ship,()->left.weapon.getCurrAngle(),()->new Vector2f(leftAttachmentShift),()->instance(ship)==this,true);
        if(!previouslyReachable&&requested){weight=0;startWeight=0;age=0;}
        bodyYaw=current.bodyYaw()*weight;
        float reach=smoother((weight-.2f)/.8f);
        rightAngle=restRight;
        leftAngle=restLeft+bodyYaw+BimanualRifleKinematics.shortest(restLeft+current.bodyYaw(),current.leftAngle())*reach;
        if(profile.scaledRig())leftAngle=facing+leftEntryRelative+bodyYaw+BimanualRifleKinematics.shortest(facing+leftEntryRelative+current.bodyYaw(),current.leftAngle())*reach;
        float clearance=smoother(weight/.55f);
        Vector2f moveR=rotate(new Vector2f(current.rightForward()*clearance,0),facing+bodyYaw);
        Vector2f moveL=rotate(new Vector2f(current.leftForward()*clearance,-current.leftInward()*clearance),facing+bodyYaw);
        Vector2f rightOrigin=Vector2f.add(BimanualRifleKinematics.orbit(nativeRight,b,bodyYaw),moveR,null);
        Vector2f leftOrigin=Vector2f.add(BimanualRifleKinematics.orbit(nativeLeft,b,bodyYaw),moveL,null);
        Vector2f handR=Vector2f.add(rightOrigin,rotate(rightPalm,rightAngle),null),handL=Vector2f.add(leftOrigin,rotate(leftPalm,leftAngle),null);
        Vector2f gunOrigin=profile.scaledRig()?Vector2f.sub(handR,rotate(gunGrip,aim),null):rightOrigin;
        gunShift.set(Vector2f.sub(gunOrigin,gun.getLocation(),null));
        // Native weapon-only recoil cannot slide a rigid rifle out of two closed hands.
        // Blend that independent slide out as the bimanual constraint closes.
        Vector2f compensation=rotate(new Vector2f(RifleScaledMount.recoil(gun)*weight,0),aim);
        Vector2f.add(gunShift,compensation,gunShift);
        for(Part p:parts.values()){
            if(p==right){p.write(rightAngle,rightOrigin);continue;}
            // 盾牌装饰与左臂同槽，跟左臂一起动
            if(p==left||p==leftCover){p.write(leftAngle,leftOrigin);continue;}
            if("LEGS".equals(p.slot)){writeXiLeg(p,b);continue;}
            float angle=facing+p.baseRelative+bodyYaw;Vector2f origin=BimanualRifleKinematics.orbit(p.baseOrigin(),b,bodyYaw);
            if("HEAD".equals(p.slot))angle=facing+p.baseRelative+BimanualRifleKinematics.shortest(facing+p.baseRelative,aim)*weight;
            // Keep the authored shoulder/forearm joint covered, but retain the
            // native half-angle shoulder articulation instead of locking the
            // cap to the forearm's full support-hand rotation.
            if(profile==RifleBraceProfile.HINU&&p.slot.startsWith("SHOULDER_")){
                boolean isLeft=p.slot.startsWith("SHOULDER_L");Part arm=isLeft?left:right;float armAngle=isLeft?leftAngle:rightAngle;
                Vector2f nativeDelta=Vector2f.sub(p.baseOrigin(),arm.baseOrigin(),null);
                Vector2f local=rotate(nativeDelta,-facing);
                origin=Vector2f.add(isLeft?leftOrigin:rightOrigin,rotate(local,armAngle),null);
                float torso=facing+bodyYaw,entryArm=isLeft?leftEntryRelative:right.baseRelative;
                float shoulderTurn=.5f*BimanualRifleKinematics.shortest(torso+entryArm,armAngle);
                angle=torso+p.baseRelative+Math.max(-25,Math.min(25,shoulderTurn));
            }
            else if(p.slot.startsWith("SHOULDER_R"))Vector2f.add(origin,moveR,origin);
            else if(p.slot.startsWith("SHOULDER_L"))Vector2f.add(origin,moveL,origin);
            p.write(angle,origin);
        }
        leftAttachmentShift.set(Vector2f.sub(leftOrigin,left.weapon.getLocation(),null));
        if(attachments!=null)attachments.applyAll();
        writeWings(bodyYaw);
        if(profile.scaledRig())RifleScaledMount.reconcile(gun);
        Vector2f shieldShift=rotate(Vector2f.sub(leftOrigin,left.baseOrigin(),null),-facing);for(ShieldLink shield:shields)shield.apply(shieldShift);
        if(profile==RifleBraceProfile.ZETA)ZetaShieldCoverEffect.reconcile(ship);
        if(weight>0&&!bitmapOwned){ship.setDoNotRenderSprite(true);bitmapOwned=true;}
        Vector2f displayedGrip=Vector2f.add(gun.getLocation(),gunShift,null),displayedSupport=new Vector2f(displayedGrip);
        Vector2f recoil=rotate(new Vector2f(-RifleScaledMount.recoil(gun),0),aim);
        Vector2f.add(displayedGrip,rotate(gunGrip,aim),displayedGrip);Vector2f.add(displayedGrip,recoil,displayedGrip);
        Vector2f.add(displayedSupport,rotate(gunSupport,aim),displayedSupport);Vector2f.add(displayedSupport,recoil,displayedSupport);
        rightError=Vector2f.sub(displayedGrip,handR,null).length();leftError=Vector2f.sub(displayedSupport,handL,null).length();
        if(foreground)hideForeground();
    }
    private void writeXiLeg(Part leg,Vector2f bodyOrigin){
        float yaw=XiRifleLegPose.yaw(ship,bodyYaw);
        leg.write(ship.getFacing()+leg.baseRelative+yaw,
                BimanualRifleKinematics.orbit(leg.baseOrigin(),bodyOrigin,yaw));
    }
    public Map<String,Object> status(){
        Map<String,Object> r=new LinkedHashMap<>();r.put("active",!closed);r.put("profile",profile.id());r.put("requested",requested);r.put("weight",weight);r.put("ready",ready());r.put("reachable",reachable);
        r.put("bodyYaw",bodyYaw);r.put("gunAngle",aim);r.put("rightArmAngle",rightAngle);r.put("leftArmAngle",leftAngle);r.put("rightGripError",rightError);r.put("leftSupportError",leftError);r.put("rightGripResidual",rightResidual);r.put("rightGripTolerance",rightTolerance);r.put("gunShiftX",gunShift.x);r.put("gunShiftY",gunShift.y);
        r.put("rightArmLength",rightPalm.length());r.put("leftArmLength",leftPalm.length());r.put("foregroundArms",false);r.put("foregroundGun",foreground);r.put("solverSamples",solverSamples);r.put("lateApplications",applications);r.put("rightForward",solution==null?0:solution.rightForward());r.put("leftForward",solution==null?0:solution.leftForward());r.put("limbPolicy","NATIVE_SLOT_PIVOTS; shoulder and arm use the same rigid group movement");r.put("clock","CALLER_LOCAL_TIME_ONCE");return Collections.unmodifiableMap(r);
    }
    @Override public void close(){
        requireOwner();if(closed)return;
        if(attachments!=null)attachments.close();
        for(Part p:parts.values())p.restore();
        for(ShieldLink shield:shields)shield.restore();
        writeWings(0);
        for(ForegroundLayer layer:foregroundLayers.values())layer.restore();
        if(bitmapOwned&&ship.isDoNotRenderSprite())ship.setDoNotRenderSprite(originalBitmapHidden);
        if(ship.getCustomData().get(KEY)==this)ship.removeCustomData(KEY);gunShift.set(0,0);closed=true;
        if(profile.scaledRig())RifleScaledMount.reconcile(gun);
    }
    private void requireOwner(){if(Thread.currentThread()!=owner)throw new IllegalStateException("Brace belongs to native combat thread");}
    private static Vector2f rotate(Vector2f v,float a){return BimanualRifleKinematics.rotate(v,a);}
    private static Vector2f mix(Vector2f a,Vector2f b,float t){return new Vector2f(a.x+(b.x-a.x)*t,a.y+(b.y-a.y)*t);}
    private static float smoother(float value){float t=Math.max(0,Math.min(1,value));return t*t*t*(t*(t*6-15)+10);}
    private List<ForegroundLayer> currentForeground(){
        List<ForegroundLayer> result=new ArrayList<>();
        // Draw only the exact native rifle layers above the physical shield.
        // Both arms remain on the engine's original weapon layers.
        List<WeaponAPI> drawn=new ArrayList<>();
        if(profile.scaledRig()){Part cap=find("SHOULDER_L");if(cap!=null)drawn.add(cap.weapon);if(profile==RifleBraceProfile.HINU){cap=find("SHOULDER_R");if(cap!=null)drawn.add(cap.weapon);}}
        drawn.add(gun);Part head=find("HEAD");if(profile.scaledRig()&&head!=null)drawn.add(head.weapon);
        for(WeaponAPI w:drawn){
            Set<Object> seen=Collections.newSetFromMap(new IdentityHashMap<>());
            for(SpriteAPI s:new SpriteAPI[]{w.getUnderSpriteAPI(),w.getSprite(),w.getBarrelSpriteAPI(),w.getGlowSpriteAPI()})if(s!=null){
                Object identity=s instanceof OoOO n?n.getSprite():s;if(!seen.add(identity))continue;
                ForegroundLayer layer=foregroundLayers.get(identity);
                if(layer==null){if(foregroundLayers.size()>256)throw new IllegalStateException("Too many brace image frames");layer=new ForegroundLayer(w,s instanceof OoOO n?new OoOO(n.getSprite()):s);foregroundLayers.put(identity,layer);}
                result.add(layer);
            }
        }
        return result;
    }
    private void hideForeground(){for(ForegroundLayer layer:currentForeground())layer.hide();}
    private final class ForegroundLayer {
        final WeaponAPI weapon;final SpriteAPI sprite,privatePaint;final boolean barrel,glow;Color base;boolean hidden;
        ForegroundLayer(WeaponAPI w,SpriteAPI s){weapon=w;sprite=s;base=s.getColor();SpriteAPI b=profile==RifleBraceProfile.HINU&&w==gun?HiNuGripAnchors.nativePart(gun):null,g=w.getGlowSpriteAPI();barrel=profile==RifleBraceProfile.HINU&&w==gun&&b!=null&&b.getTextureId()==s.getTextureId();glow=profile==RifleBraceProfile.HINU&&w==gun&&g!=null&&g.getTextureId()==s.getTextureId();
            if(barrel||glow){privatePaint=Global.getSettings().getSprite(glow?HiNuGripAnchors.profile(gun).spritePath().replace(".png","_glow.png"):HiNuGripAnchors.profile(gun).spritePath());privatePaint.setSize(s.getWidth(),s.getHeight());privatePaint.setCenter(s.getWidth()/2,s.getHeight()/2);}else privatePaint=null;
        }
        void hide(){Color c=sprite.getColor();if(!hidden||c.getAlpha()!=0)base=c;sprite.setColor(new Color(base.getRed(),base.getGreen(),base.getBlue(),0));hidden=true;}
        void draw(){
            if(privatePaint!=null){Vector2f origin=Vector2f.add(gun.getLocation(),gunShift,null);Vector2f.add(origin,rotate(new Vector2f(-RifleScaledMount.recoil(gun),0),aim),origin);privatePaint.setColor(base);privatePaint.setAlphaMult(glow?Math.min(1,RifleScaledMount.recoil(gun)/6):1);privatePaint.setAngle(aim-90);privatePaint.renderAtCenter(origin.x,origin.y);if(barrel){paintedGun=privatePaint;paintedOrigin.set(origin);paintedAngle=aim-90;}return;}
            Color before=sprite.getColor();float angle=sprite.getAngle();try{sprite.setColor(base);sprite.setAngle(weapon.getCurrAngle()-90);Vector2f origin=new Vector2f(weapon.getLocation());if(weapon.isDecorative()&&weapon.isBeam()&&weapon.getRenderOffsetForDecorativeBeamWeaponsOnly()!=null)Vector2f.add(origin,rotate(weapon.getRenderOffsetForDecorativeBeamWeaponsOnly(),ship.getFacing()),origin);sprite.renderAtCenter(origin.x,origin.y);}finally{sprite.setColor(before);sprite.setAngle(angle);}
        }
        void reveal(){if(hidden)sprite.setColor(base);}
        void restore(){Color c=sprite.getColor();if(hidden&&c.getAlpha()==0&&c.getRed()==base.getRed()&&c.getGreen()==base.getGreen()&&c.getBlue()==base.getBlue())sprite.setColor(base);}
    }
    private final class Foreground extends BaseCombatLayeredRenderingPlugin {
        // The film shield shares the layer above the missiles and outlines the hull from its native sprites.
        // Paint one layer lower and show it those sprites so it covers these parts too, then hide them again.
        // HiNu paints its rifle from a private sprite the shield cannot outline, so it stays on top as before.
        private boolean underFilm(){return profile!=RifleBraceProfile.HINU;}
        @Override public EnumSet<CombatEngineLayers> getActiveLayers(){return underFilm()?EnumSet.of(CombatEngineLayers.ABOVE_SHIPS_LAYER,CombatEngineLayers.ABOVE_PARTICLES_LOWER):EnumSet.of(CombatEngineLayers.ABOVE_SHIPS_AND_MISSILES_LAYER);}
        @Override public float getRenderRadius(){return 4000;}
        @Override public boolean isExpired(){return closed||!ship.isAlive()||ship.isHulk()||ship.wasRemoved();}
        @Override public void advance(float amount){if(entity!=null)entity.getLocation().set(ship.getLocation());}
        @Override public void render(CombatEngineLayers layer,ViewportAPI viewport){
            if(isExpired()||!reachable||weight<=0)return;
            boolean rehide=layer==CombatEngineLayers.ABOVE_PARTICLES_LOWER;
            for(ForegroundLayer part:currentForeground()){
                if(rehide){part.hide();continue;}
                part.draw();
                if(underFilm())part.reveal();
            }
        }
    }
    private final class Part {
        final WeaponAPI weapon;final String slot;final boolean offsetBased;final Vector2f originalOffset,baseOffset;
        final List<Layer> layers=new ArrayList<>();float baseRelative,writtenAngle;boolean angleWritten;Vector2f writtenOffset;
        Part(WeaponAPI weapon){this.weapon=weapon;slot=weapon.getSlot().getId();baseRelative="LEGS".equals(slot)?weapon.getSlot().getAngle():BimanualRifleKinematics.shortest(ship.getFacing(),weapon.getCurrAngle());
            offsetBased=weapon.isDecorative()&&weapon.isBeam();originalOffset=offsetBased?weapon.getRenderOffsetForDecorativeBeamWeaponsOnly():null;baseOffset=originalOffset==null?new Vector2f():new Vector2f(originalOffset);
            if(!offsetBased){Set<Object> seen=Collections.newSetFromMap(new IdentityHashMap<>());for(SpriteAPI s:new SpriteAPI[]{weapon.getSprite(),weapon.getBarrelSpriteAPI(),weapon.getUnderSpriteAPI(),weapon.getGlowSpriteAPI()})if(s!=null){Object identity=s instanceof OoOO n?n.getSprite():s;if(seen.add(identity))layers.add(new Layer(s instanceof OoOO n?new OoOO(n.getSprite()):s));}}
        }
        Vector2f baseOrigin(){return Vector2f.add(weapon.getLocation(),rotate(baseOffset,ship.getFacing()),null);}
        void observeNative(){if(!"LEGS".equals(slot)&&angleWritten&&Math.abs(BimanualRifleKinematics.shortest(writtenAngle,weapon.getCurrAngle()))>.001f&&this!=right)baseRelative=BimanualRifleKinematics.shortest(ship.getFacing(),weapon.getCurrAngle());}
        void write(float angle,Vector2f origin){weapon.setCurrAngle(angle);writtenAngle=weapon.getCurrAngle();angleWritten=true;
            Vector2f shift=Vector2f.sub(origin,weapon.getLocation(),null);
            if(offsetBased){writtenOffset=rotate(shift,-ship.getFacing());weapon.setRenderOffsetForDecorativeBeamWeaponsOnly(writtenOffset);}
            else for(Layer layer:layers)layer.write(shift,angle);
        }
        void restore(){if(angleWritten&&Math.abs(BimanualRifleKinematics.shortest(writtenAngle,weapon.getCurrAngle()))<.01f)weapon.setCurrAngle(this==right?gun.getCurrAngle():ship.getFacing()+baseRelative);
            if(offsetBased&&weapon.getRenderOffsetForDecorativeBeamWeaponsOnly()==writtenOffset)weapon.setRenderOffsetForDecorativeBeamWeaponsOnly(originalOffset);
            for(Layer layer:layers)layer.restore();}
    }
    private static final class Layer {
        final SpriteAPI sprite;final float baseX,baseY;float writtenX,writtenY;boolean written;
        Layer(SpriteAPI s){sprite=s;baseX=s.getCenterX();baseY=s.getCenterY();}
        void write(Vector2f world,float angle){Vector2f local=rotate(world,-angle);boolean automatic=baseX==-1||baseY==-1;writtenX=(automatic?sprite.getWidth()/2:baseX)+local.y;writtenY=(automatic?sprite.getHeight()/2:baseY)-local.x;sprite.setCenter(writtenX,writtenY);written=true;}
        void restore(){if(written&&Math.abs(sprite.getCenterX()-writtenX)<.001f&&Math.abs(sprite.getCenterY()-writtenY)<.001f)sprite.setCenter(baseX,baseY);}
    }
    /** Native weapon getLocation computes a fresh slot position on every call.
     * Preserve the rigid root translation in each actual image frame; the
     * native drone docking hook reads hiNuWingOrigin, without changing slots. */
    private final class WingLink {
        final WeaponAPI weapon;final Map<Object,Layer> layers=new IdentityHashMap<>();
        WingLink(WeaponAPI w){weapon=w;}
        void write(float yaw){
            Vector2f nativeRoot=weapon.getSlot().computePosition(ship),posed=BimanualRifleKinematics.orbit(nativeRoot,body.baseOrigin(),yaw);
            float angle=ship.getFacing()+yaw;Vector2f delta=Vector2f.sub(posed,nativeRoot,null);
            for(SpriteAPI s:new SpriteAPI[]{weapon.getSprite(),weapon.getUnderSpriteAPI(),weapon.getBarrelSpriteAPI(),weapon.getGlowSpriteAPI()})if(s!=null){Object id=s instanceof OoOO n?n.getSprite():s;Layer layer=layers.get(id);if(layer==null){layer=new Layer(s instanceof OoOO n?new OoOO(n.getSprite()):s);layers.put(id,layer);}layer.write(delta,angle);}
            weapon.setCurrAngle(angle);
            if(yaw==0)for(Layer layer:layers.values())layer.restore();
        }
    }
    private final class ShieldLink {
        final ShipAPI module;final WeaponSlotAPI slot;final Vector2f original;final float originalAngle;Vector2f written;float writtenAngle;
        ShieldLink(ShipAPI module){this.module=module;module.ensureClonedStationSlotSpec();slot=module.getStationSlot();RifleFiringPose.detachLocation(slot);original=new Vector2f(slot.getLocation());originalAngle=slot.getAngle();}
        void apply(Vector2f shift){if(!module.isAlive()||module.wasRemoved()||module.getParentStation()!=ship||module.getStationSlot()!=slot){restore();return;}written=Vector2f.add(original,shift,null);slot.getLocation().set(written);if(profile.scaledRig()){
            Vector2f socket=Vector2f.add(left.weapon.getLocation(),leftAttachmentShift,null);
            if(profile==RifleBraceProfile.HINU){writtenAngle=BimanualRifleKinematics.shortest(ship.getFacing(),leftAngle);slot.setAngle(writtenAngle);module.getLocation().set(Vector2f.sub(socket,rotate(module.getModuleOffset(),leftAngle),null));}
            else module.getLocation().set(socket);
            module.setFacing(leftAngle);
        }}
        void restore(){if(written!=null&&Vector2f.sub(slot.getLocation(),written,null).lengthSquared()<.0001f){slot.getLocation().set(original);if(profile==RifleBraceProfile.HINU&&Math.abs(BimanualRifleKinematics.shortest(slot.getAngle(),writtenAngle))<.001f)slot.setAngle(originalAngle);}written=null;}
    }
}
