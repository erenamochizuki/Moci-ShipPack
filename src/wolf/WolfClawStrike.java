package wolf;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import java.awt.Color;
import org.lwjgl.opengl.GL11;
import java.io.IOException;
import java.util.function.BooleanSupplier;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.lwjgl.util.vector.Vector2f;

final class WolfClawStrike {
    static final String ART = "mociWolfClaw";
    static final String ROOT = "graphics/ships/Mobile_Suit/ASW_G_08/combat/";
    private final ShipAPI ship;
    private final WolfClawBlur blur;
    private final WolfDamagedParts damageSkin;
    private final boolean motionBlur;
    private final int exposureStart, exposureEnd;
    private final WolfGrip grip;
    private final WolfLunge lunge;
    private final WolfRushDrive rush;
    private final WolfHammerSwing hammer;
    private final CombatEngineAPI engine;
    private final SpriteAPI[] sprites;
    private final String[] spritePaths, damageRestPaths;
    private final String[] upperPaths=new String[2];
    private final int[] armSide;
    private final int[][] visibility;
    private final int shaftPart, gripPalm, gripLayerStart;
    private final float gripTowardButt, gripTowardHead;
    private final float[] armWorld, armLocal;
    private final int carriedHammerPart;
    private final boolean thrustBrace;
    private float lastThrustSample=Float.NaN, lastThrustSpeed, thrustLoad;
    // Local joint transforms at the moment a live swing is recalled.
    private final int swingRecallFrame;
    private float[] recallStart;
    private float[] handoverStart;
    private float handoverElapsed;
    private float recallElapsed;
    private static final float RECALL_SECONDS = .26f;
    private final int[] frontSides;
    private final boolean[] weaponOverBody;
    private final int[] weaponLayerOrder;
    private final int bodyLayerCount;
    private final WolfFreeRakes freeRakes;
    private final int[][] frontParts=new int[2][];
    private final int[] forearms = {-1, -1}, shoulders = {-1, -1};
    private final SpriteAPI[] upperArms = new SpriteAPI[2];
    private final float[][][] upperArmFrames;
    private final float[][] frames, altFrames;
    private final int altStart;
    private final float[][][] altUpper;
    private final float step;
    private final float[] hullYaw;
    private float attackBearing,entryOffset;
    private final Vector2f priorOrigin=new Vector2f();
    private final int secondStrike, entryFrames, recoveryFrame, chainFrame;
    private final int cannonFrame, finisherFrame;
    private final float[] recoverySpans;
    private final WolfMountedCannons cannons;
    private final WolfPursuit volley;
    private ShipAPI volleyTarget;
    private final WolfTravelLegs travelLegs;
    private final int legTurnStart;
    private int legsPart = -1;

    private int headPart=-1, torsoPart=-1, nozzlePart=-1, tailPart=-1;
    private int frame = -1;
    private int hammerCameraStart = -1;
    private float time, elapsedTime, bodyFacing;
    private final WolfHead head;
    private final boolean authoredHead;
    private float requestedHeadYaw;
    private final Vector2f gaze = new Vector2f();
    private boolean hasGaze, repeated;

    WolfClawStrike(ShipAPI ship) { this(ship, "clip.json", Global.getCombatEngine()); }

    WolfClawStrike(ShipAPI ship, String fileName, CombatEngineAPI engine) {
        this(ship, fileName, engine, "moci_shippack");
    }

    WolfClawStrike(ShipAPI ship, String fileName, CombatEngineAPI engine, String modId) {
        this(ship,fileName,engine,modId,-1);
    }

    WolfClawStrike(ShipAPI ship,String fileName,CombatEngineAPI engine,String modId,int guardHand){
        this(ship,fileName,engine,modId,guardHand,false);
    }
    static WolfClawStrike travelRig(ShipAPI ship,CombatEngineAPI engine){
        return new WolfClawStrike(ship,"evade-front.json",engine,"moci_shippack",-1,true);
    }
    private WolfClawStrike(ShipAPI ship,String fileName,CombatEngineAPI engine,String modId,int guardHand,boolean travelOnly){
        this(ship,fileName,engine,modId,guardHand,travelOnly,false,-1);
    }
    static WolfClawStrike clawCombo(ShipAPI ship,String file,CombatEngineAPI engine,int burstHand){
        return new WolfClawStrike(ship,file,engine,"moci_shippack",-1,false,true,burstHand);
    }
    private WolfClawStrike(ShipAPI ship,String fileName,CombatEngineAPI engine,String modId,int guardHand,boolean travelOnly,boolean clawCombo,int burstHand){
        this.ship = ship;
        head=WolfHead.of(ship);
        this.engine = engine;
        travelLegs = WolfTravelLegs.of(ship);
        damageSkin=new WolfDamagedParts(ship);
        try {
            JSONObject clip = Global.getSettings().loadJSON(ROOT + "strike/" + (WolfArmaments.giant(ship) && fileName.startsWith("mace-") ? "giant/" : "") + fileName, modId);
            if(burstHand>=0)clip=WolfCannonSequence.leadBurst(clip,burstHand);
            if(guardHand>=0){
                JSONObject pounce=Global.getSettings().loadJSON(ROOT+"strike/claw-pounce.json",modId);
                JSONObject inward=Global.getSettings().loadJSON(ROOT+"strike/tail-cast-in.json",modId);
                clip=WolfParry.armTracks(clip,pounce,inward,guardHand);
            }
            JSONArray parts = clip.getJSONArray("parts"), poses = clip.getJSONArray("frames");
            carriedHammerPart=clip.optInt("carriedHammerPart",-1);
            thrustBrace=carriedHammerPart>=0 && clip.optBoolean("thrustBrace",false);
            authoredHead=clip.optBoolean("authoredHead",false);
            legTurnStart = clip.optInt("legTurnStart", Integer.MAX_VALUE);
            step = (float)(clip.getDouble("frameMs") / 1000.0);
            JSONArray yaw=clip.optJSONArray("hullYaw");
            hullYaw=yaw==null?null:new float[poses.length()];
            if(yaw!=null)for(int i=0;i<hullYaw.length;i++)hullYaw[i]=(float)yaw.getDouble(i);
            freeRakes=clip.has("freeRakes")?new WolfFreeRakes(engine,ship,clip):null;
            grip = !clawCombo && clip.has("gripPoints") ? new WolfGrip(engine, ship, clip) : null;
            lunge = !clawCombo && clip.has("lunge") ? new WolfLunge(engine, ship, clip) : null;
            rush = clip.has("rush") ? new WolfRushDrive(engine, ship, clip) : null;
            hammer=clip.has("hammerSwing")?new WolfHammerSwing(clip.getJSONObject("hammerSwing")):null;
            headPlane=hammer==null?null:org.lwjgl.BufferUtils.createDoubleBuffer(4);
            secondStrike = clip.getInt("secondStrikeFrame");
            cannonFrame = clip.optInt("cannonFrame", -1);
            JSONObject mounts=clip;
            if(clawCombo && (fileName.equals("claw-cannon-dash.json") || !clip.has("cannonMounts"))){
                JSONObject deployed=Global.getSettings().loadJSON(ROOT+"strike/cannon-alternating.json",modId);
                JSONArray stages=new JSONArray();
                for(int i=0;i<poses.length();i++){
                    int remaining=poses.length()-1-i;
                    stages.put(fileName.equals("planted-sweep.json")?Math.min(3,remaining/3):3);
                }
                mounts=new JSONObject().put("cannonMounts",deployed.get("cannonMounts")).put("cannonStages",stages);
            }
            cannons = mounts.has("cannonMounts") ? new WolfMountedCannons(mounts, parts) : null;
            volley = grip == null && clip.has("shots") ? new WolfPursuit(engine,ship,clip) : null;
            if(clawCombo && volley!=null)volley.trackCenter=true;
            finisherFrame = clip.optInt("finisherFrame", -1);
            entryFrames = clip.getInt("entryFrames");
            recoveryFrame = clip.getInt("recoveryFrame");
            chainFrame = clip.optInt("chainFrame", clip.getJSONArray("frames").length()-1);
            recoverySpans = recoverySpans(clip, poses.length(), step);
            sprites = new SpriteAPI[parts.length()];
            spritePaths=new String[parts.length()];
            damageRestPaths=new String[parts.length()];
            armSide = new int[parts.length()];
            visibility = new int[parts.length()][];
            for (int part = 0; part < sprites.length; part++) {
                String file = parts.getJSONObject(part).getString("file");
                spritePaths[part]=file.equals("mace-equip/hammer.png") && WolfArmaments.giant(ship)
                        ? WolfArmaments.GIANT_SPRITE : ROOT+file;
                JSONArray span = parts.getJSONObject(part).optJSONArray("visibleFrames");
                if (span != null) visibility[part] = new int[]{span.getInt(0), span.getInt(1)};
                boolean heldWeapon = file.startsWith("mace-right/") || file.startsWith("mace-left/") || file.startsWith("mace-equip/");
                damageRestPaths[part] = spritePaths[part];
                if (heldWeapon) {
                    Global.getSettings().loadTexture(spritePaths[part]);
                    String name=file.substring(file.lastIndexOf('/')+1);
                    damageRestPaths[part]=ROOT+(name.contains("_")?"rig/":"strike/")+name;
                }
                sprites[part] = Global.getSettings().getSprite(spritePaths[part]);
                if (heldWeapon) {
                    JSONArray size = parts.getJSONObject(part).getJSONArray("size");
                    sprites[part].setSize((float)size.getDouble(0),(float)size.getDouble(1));
                }
                SpriteAPI sprite = sprites[part];
                sprite.setCenter(sprite.getWidth()/2f, sprite.getHeight()/2f);
                String name = file.substring(file.lastIndexOf('/') + 1);
                if (name.equals("legs.png")) legsPart = part;
                if (name.equals("torso.png")) torsoPart=part;
                if (name.equals("head.png")) headPart = part;
                if (name.equals("tail.png")) tailPart=part;
                if (name.equals("nozzle1.png")) nozzlePart=part;
                if (name.equals("leftArm.png")) forearms[0] = part;
                if (name.equals("rightArm.png")) forearms[1] = part;
                if (name.equals("leftShoulder.png")) shoulders[0] = part;
                if (name.equals("rightShoulder.png")) shoulders[1] = part;
                armSide[part] = name.equals("leftArm.png") || name.startsWith("left_") ? 0 :
                    name.equals("rightArm.png") || name.startsWith("right_") ? 1 : -1;
            }
            for(int i=0;i<sprites.length;i++)
                if(armSide[i]>=0 && spritePaths[i].endsWith("_palm.png"))ropePalms[armSide[i]]=i;
            JSONObject shaftGrip = clip.optJSONObject("shaftGrip");
            shaftPart = shaftGrip == null ? -1 : shaftGrip.getInt("shaft");
            weaponOverBody = new boolean[poses.length()];
            JSONArray overBody = clip.optJSONArray("weaponOverBodyFrames");
            int[] order = new int[sprites.length+2];
            int count = 0;
            if (overBody != null && shaftPart >= 0) {
                for (int i=0;i<overBody.length();i++) {
                    JSONArray range=overBody.getJSONArray(i);
                    java.util.Arrays.fill(weaponOverBody,range.getInt(0),range.getInt(1)+1,true);
                }
                for (int i=0;i<sprites.length;i++)
                    if (i!=shaftPart && (armSide[i]<0 || i==shoulders[armSide[i]] || i==forearms[armSide[i]]))
                        order[count++]=i;
            }
            bodyLayerCount=count;
            if (count>0) {
                // Preserve the authored order of the distal cuffs, palms, fingers and shaft.
                for (int i=0;i<sprites.length;i++)
                    if (i==shaftPart || (armSide[i]>=0 && i!=shoulders[armSide[i]]))
                        order[count++]=i;
            }
            weaponLayerOrder=java.util.Arrays.copyOf(order,count);
            gripPalm = shaftGrip == null ? -1 : shaftGrip.getInt("palm");
            gripLayerStart = shaftGrip == null ? 0 : shaftGrip.getInt("start");
            swingRecallFrame = clip.optInt("swingRecallFrame",gripLayerStart);
            gripTowardButt = shaftGrip == null ? 0f : (float)shaftGrip.getDouble("towardButt");
            gripTowardHead = shaftGrip == null ? 0f : (float)shaftGrip.getDouble("towardHead");
            motionBlur=!travelOnly && (clip.optBoolean("motionBlur",false) || clip.optBoolean("wholeBodyMotionBlur",false));
            hammerCameraStart = clip.optInt("hammerCameraStart", -1);
            JSONArray window = clip.optJSONArray("exposureFrames");
            exposureStart = window == null ? 0 : window.getInt(0);
            exposureEnd = window == null ? Integer.MAX_VALUE : window.getInt(1);
            int[] tracks=java.util.Arrays.copyOf(armSide,armSide.length+2);
            tracks[armSide.length]=0;
            tracks[armSide.length+1]=1;
            blur = new WolfClawBlur(clip,tracks);
            armWorld = new float[tracks.length*3];
            armLocal = new float[armWorld.length];
            for (int side = 0; side < 2; side++) {
                if (forearms[side] < 0 || shoulders[side] < 0) continue;
                String name = side == 0 ? "leftUpperArm.png" : "rightUpperArm.png";
                upperPaths[side]=ROOT+"strike/"+name;
                upperArms[side] = Global.getSettings().getSprite(upperPaths[side]);
                upperArms[side].setCenter(9f, 12f);
            }
            frontSides=new int[poses.length()];
            java.util.Arrays.fill(frontSides,-1);
            JSONArray passes=clip.optJSONArray("frontPasses");
            if(passes!=null)for(int i=0;i<passes.length();i++){
                var span=passes.getJSONArray(i);
                java.util.Arrays.fill(frontSides,span.getInt(0),span.getInt(1),clip.getInt("frontArm"));
            }
            if(clip.has("frontSides"))for(int i=0;i<frontSides.length;i++)frontSides[i]=clip.getJSONArray("frontSides").getInt(i);
            for(int side=0;side<2;side++){
                final int hand=side;
                frontParts[side]=java.util.stream.IntStream.range(0,sprites.length).filter(i->armSide[i]==hand).toArray();
            }
            frames = new float[poses.length()][parts.length()*3];
            JSONArray connectors = clip.optJSONArray("upperArmFrames");
            upperArmFrames = connectors == null ? null : new float[poses.length()][2][4];
            for (int index = 0; index < frames.length; index++) {
                if (upperArmFrames != null) {
                    JSONArray pair = connectors.getJSONArray(index);
                    for (int side = 0; side < 2; side++) {
                        JSONArray values = pair.getJSONArray(side);
                        for (int axis = 0; axis < 4; axis++) upperArmFrames[index][side][axis] = (float)values.getDouble(axis);
                    }
                }
                JSONArray layers = poses.getJSONArray(index);
                for (int part = 0; part < sprites.length; part++) {
                    JSONArray position = layers.getJSONArray(part);
                    for (int axis = 0; axis < 3; axis++) frames[index][part*3+axis] = (float)position.getDouble(axis);
                }
            }
            if(hammer!=null){
                if(clip.has("alignedArmFrames"))
                    hammer.rig=new WolfHammerRig(clip.getJSONArray("alignedArmFrames"),clip.optJSONArray("rigidGripFrames"),
                            frames,upperArmFrames,shoulders,forearms,armSide,shaftPart);
                hammer.measureStances(frames,shaftPart,forearms[1],gripPalm);
            }
            JSONObject alternative=clip.optJSONObject(rush!=null?"missPose":"throwPose");
            altStart=alternative==null ? frames.length : alternative.getInt("start");
            altFrames=new float[frames.length-altStart][parts.length()*3];
            altUpper=new float[frames.length-altStart][2][4];
            for(int i=0;i<altFrames.length;i++){
                JSONArray layers=alternative.getJSONArray("frames").getJSONArray(i);
                JSONArray upper=alternative.getJSONArray("upper").getJSONArray(i);
                for(int p=0;p<parts.length();p++) for(int a=0;a<3;a++)
                    altFrames[i][p*3+a]=(float)layers.getJSONArray(p).getDouble(a);
                for(int p=0;p<2;p++) for(int a=0;a<4;a++)
                    altUpper[i][p][a]=(float)upper.getJSONArray(p).getDouble(a);
            }
        } catch (IOException | JSONException error) {
            throw new IllegalStateException("Unable to load wolf claw attack", error);
        }
    }

    private boolean useAlternate(int i){
        if (i<altStart) return false;
        return rush!=null ? rush.missedDock() : grip!=null && grip.partGrip!=null && grip.partGrip.large();
    }
    private float[] pose(int i){return useAlternate(i)?altFrames[i-altStart]:frames[i];}
    private float[][] upper(int i){return useAlternate(i)?altUpper[i-altStart]:upperArmFrames[i];}
    String finisherLabel(){return grip!=null && grip.partGrip!=null ? (grip.partGrip.large() ? "撕下部件·侧甩" : "撕下部件·掌握捏碎") : "撕裂击飞·双臂展炮";}
    ShipAPI rushTarget(){return rush==null?null:rush.contactTarget();}
    boolean toreShield(){return rush!=null && rush.toreShield;}
    boolean connectedRush() { return rush != null && rush.connected(); }
    boolean connectedGrip() { return grip != null && grip.connected(); }
    boolean atCastFrame(){return frame>=secondStrike;}
    boolean preparingClawCut(){return time>=.20f && time<.44f;}
    float timeToGripFinish() { return Math.max(0f, grip.finishStart() - time); }
    ShipAPI heldTarget() { return grip.heldTarget(); }
    void holdGrip() { grip.holdAt(time / step, bodyFacing); }
    boolean active() { return frame >= 0; }
    boolean drivingRush() { return active() && rush!=null; }
    float duration() { return frames.length * step + (grip==null?0:grip.chargeAllowance()) + (lunge == null ? 0f : lunge.maximumDelay()); }
    boolean approaching() { return active() && lunge != null && lunge.seeking; }
    boolean missed() { return active() && lunge != null && lunge.recovering; }
    boolean grappling() { return active() && grip != null && !approaching() && !missed(); }
    void coast() { if (lunge != null) lunge.coast(); }
    // Keep the last contact sample and the next stroke's anticipation at their authored pace.
    private static float[] recoverySpans(JSONObject clip,int count,float step) throws org.json.JSONException {
        java.util.ArrayList<Float> spans=new java.util.ArrayList<>();
        JSONArray free=clip.optJSONArray("freeRakes"), held=clip.optJSONArray("rakes");
        int end=-1;
        int strokes=free!=null?free.length():held!=null?held.length():0;
        for(int i=0;i<strokes;i++){
            int start, stop;
            if(free!=null){
                JSONObject rake=free.getJSONObject(i);
                start=rake.getInt("start");stop=start+rake.getJSONArray("tips").length();
            }else{
                JSONArray rake=held.getJSONArray(i);
                start=rake.getInt(0);stop=rake.getInt(1);
            }
            if(end>=0 && (start-end)*step>.10f){
                spans.add(end*step+.015f);spans.add(start*step-.075f);
            }
            end=stop;
        }
        if(clip.has("gripPoints"))end=Math.max(end,clip.getInt("releaseFrame"));
        JSONObject part=clip.optJSONObject("partGrip");
        if(part!=null)end=Math.max(end,Math.max(part.getInt("throwFrame"),part.getInt("crushFrame")));
        JSONArray shots=clip.optJSONArray("shots");
        if(shots!=null)for(int i=0;i<shots.length();i++){
            int shot=shots.getJSONArray(i).getInt(0);
            if(i>0){
                int previous=shots.getJSONArray(i-1).getInt(0);
                if((shot-previous)*step>.40f){
                    spans.add(previous*step+.06f);spans.add(shot*step-.12f);
                }
            }
            end=Math.max(end,shot);
        }
        JSONObject rush=clip.optJSONObject("rush");
        if(rush!=null){
            int ms=rush.getInt(rush.getDouble("retreatDistance")>0?"retreatEndMs":"tearMs");
            end=Math.max(end,(int)Math.ceil(ms/(1000f*step)));
        }
        int trigger=clip.getInt("secondStrikeFrame");
        if(trigger<count)end=Math.max(end,trigger);
        if(end>=0 && (count-end)*step>.035f){
            spans.add(end*step+.025f);spans.add(count*step);
        }
        float[] result=new float[spans.size()];
        for(int i=0;i<result.length;i++)result[i]=spans.get(i);
        return result;
    }

    float linkedStep(float amount,boolean queued){
        if(!queued || !active() || recoverySpans.length==0 || approaching() || missed())return amount;
        WolfShieldContest hold=WolfShieldContest.of(ship);
        if(hold!=null && !hold.done)return amount;
        float at=time, left=amount, rate=WolfLimitRelease.linkRate(ship);
        for(int i=0;i<recoverySpans.length && left>0f;i+=2){
            float start=recoverySpans[i],end=recoverySpans[i+1];
            if(at>=end)continue;
            float regular=Math.min(left,Math.max(0f,start-at));
            at+=regular;left-=regular;
            float used=Math.min(left,(end-at)/rate);
            at+=used*rate;left-=used;
        }
        return Math.max(amount,(at-time)+left);
    }

    float cycleDuration() { return (recoveryFrame - entryFrames) * step; }
    float secondStrikeTime() { return secondStrike * step; }
    boolean firing() { return active() && cannonFrame >= 0 && frame >= cannonFrame; }
    boolean finishing() { return active() && finisherFrame >= 0 && frame >= finisherFrame && (cannonFrame<0 || frame < cannonFrame); }
    void lookAt(float worldX, float worldY) {
        if (!active()) bodyFacing = ship.getFacing();
        gaze.set(worldX, worldY);
        hasGaze = true;
    }
    private boolean finishOnLatch;
    void startAtGripFinish(){finishOnLatch=true;}

    void begin() {
        if(thrustBrace)lastThrustSample=Float.NaN;
        clawAimTarget=null;
        clawSource=null;
        finishOnLatch=false;
        if(hammer!=null)hammer.reset(ship);
        sweepTarget=null;
        if (!hasGaze) bodyFacing = ship.getFacing();
        elapsedTime = time = 0f;
        frame = 0;
        blur.clear();
        sampleParts(0f);
        if(freeRakes!=null)freeRakes.reset();
        repeated = false;
    }
    void beginAimed(WolfAim aim, float startFacing) {
        lookAt(aim.pointX, aim.pointY);
        bodyFacing = startFacing;
        attackBearing=aim.heading;
        entryOffset=delta(attackBearing,startFacing);
        priorOrigin.set(ship.getLocation());
        if(volley!=null){volley.reset();volleyTarget=aim.target;}
        if(grip!=null || lunge!=null || rush!=null || freeRakes!=null)WolfSound.CLAW.play(ship);
        if(freeRakes!=null)freeRakes.mark(aim.target);
        if (grip != null) grip.begin(aim.target);
        if (lunge != null) lunge.begin(aim,hullYaw==null?aim.heading:authoredFacing(lunge.contactTick(step)));
        if (rush != null) rush.begin(aim.target, aim.pointX, aim.pointY, aim.heading,startFacing);
        begin();
    }
    private static final float SWEEP_REACH = 150f;
    private static final float PALM_DISTANCE = 26f;
    private ShipAPI sweepTarget;
    private final Vector2f localSweepAim=new Vector2f(),localSweepOut=new Vector2f();
    private float sweepTime, sweepBearing;

    boolean assistingSweep() { return active() && sweepTarget != null; }

    private ShipAPI nearbySweepTarget(float facing){
        ShipAPI best=null;
        float bestScore=Float.POSITIVE_INFINITY;
        Vector2f origin=ship.getLocation(),axis=WolfGrip.rotate(1f,0f,facing);
        var fog=engine.getFogOfWar(ship.getOwner());
        for(ShipAPI other:engine.getShips()){
            if(!WolfAim.attackable(engine,ship,other) ||
                    (fog!=null && !fog.isVisible(other)))continue;
            Vector2f center=other.getLocation();
            float reach=other.getCollisionRadius()+SWEEP_REACH;
            if(other.getShield()!=null && other.getShield().isOn())
                reach=Math.max(reach,SWEEP_REACH+other.getShield().getRadius()+Vector2f.sub(other.getShield().getLocation(),center,null).length());
            if(Vector2f.sub(center,origin,null).lengthSquared()>reach*reach)continue;
            Vector2f point=WolfClawSurface.hullOrShield(other,origin,center);
            if(point==null)continue;
            Vector2f to=Vector2f.sub(point,origin,point);
            float gap=to.length(),alignment=Vector2f.dot(to,axis)/Math.max(.01f,gap);
            if(gap>SWEEP_REACH || alignment<.34f)continue;
            float score=gap+48f*(1-alignment);
            if(score<bestScore){best=other;bestScore=score;}
        }
        return best;
    }

    void beginNeutralSweep(WolfAim aim, float startFacing) {
        if(aim.target==null){
            ShipAPI nearby=nearbySweepTarget(startFacing);
            if(nearby!=null)aim=WolfAim.follow(ship,nearby);
        }
        beginAimed(aim, startFacing);
        ShipAPI target=aim.target;
        if(target==null || target.isPhased() || !target.isTargetable())return;
        Vector2f origin=ship.getLocation(),center=target.getLocation();
        Vector2f sight=new Vector2f(aim.pointX,aim.pointY);
        Vector2f contact=WolfClawSurface.hullOrShield(target,origin,sight);
        if(contact==null)contact=sight;
        Vector2f out=Vector2f.sub(origin,contact,null);
        float gap=out.length();
        if(gap>SWEEP_REACH || gap<.01f)return;
        out.scale(PALM_DISTANCE/gap);
        localSweepOut.set(WolfGrip.rotate(out.x,out.y,-target.getFacing()));
        localSweepAim.set(WolfGrip.rotate(sight.x-center.x,sight.y-center.y,-target.getFacing()));
        sweepTarget=target;sweepTime=0f;sweepBearing=startFacing;
        ship.setFacing(startFacing);
    }

    private void followSweepContact(float dt) {
        ShipAPI target=sweepTarget;
        if(!target.isAlive() || target.isPhased() || !target.isTargetable() || !engine.isEntityInPlay(target)){
            sweepTarget=null;
            return;
        }
        Vector2f origin=ship.getLocation(),center=target.getLocation();
        Vector2f sight=WolfGrip.rotate(localSweepAim.x,localSweepAim.y,target.getFacing());
        sight.translate(center.x,center.y);
        Vector2f contact=WolfClawSurface.hullOrShield(target,origin,sight);
        if(contact==null)contact=sight;
        if(Vector2f.sub(contact,origin,null).lengthSquared()>SWEEP_REACH*SWEEP_REACH*1.44f){
            sweepTarget=null;
            return;
        }
        Vector2f correction=WolfGrip.rotate(localSweepOut.x,localSweepOut.y,target.getFacing());
        correction.translate(contact.x-origin.x,contact.y-origin.y);
        Vector2f velocity=ship.getVelocity(),targetVelocity=target.getVelocity();
        float damping=-(float)Math.expm1(-dt/.085f);
        velocity.translate((targetVelocity.x-velocity.x)*damping,(targetVelocity.y-velocity.y)*damping);
        lookAt(contact.x,contact.y);
        sweepTime += dt;
        float speed = 430f * (1f - (float)Math.exp(-sweepTime / .05f));
        float gain = 1f - (float)Math.exp(-dt / .066f);
        float weight = Math.min(gain, speed * dt / Math.max(.01f, correction.length()));
        float dx = contact.x - origin.x, dy = contact.y - origin.y;
        float range = (float)Math.hypot(dx, dy);
        if (range > .01f) travelLegs.moved(weight * (dx * correction.x + dy * correction.y) / range);
        origin.translate(correction.x * weight, correction.y * weight);
        float goal = (float)Math.toDegrees(Math.atan2(contact.y - origin.y, contact.x - origin.x));
        float turn = delta(sweepBearing, goal) * (1f - (float)Math.exp(-dt / .10f));
        sweepBearing += Math.max(-380f * dt, Math.min(380f * dt, turn));
        sweepBearing = (sweepBearing + 360f) % 360f;
        ship.setFacing(sweepBearing);
        ship.setAngularVelocity(0f);
        bodyFacing = sweepBearing;
    }

    private int guardSide=-1;
    private final Vector2f guardStart=new Vector2f();
    private float[] guardPrevious;

    void guardPose(float tick,int side,float dt,float basis){
        int arm=forearms[side]*3;
        guardStart.set(armWorld[arm],armWorld[arm+1]);
        if(guardPrevious==null)guardPrevious=new float[armWorld.length];
        System.arraycopy(armWorld,0,guardPrevious,0,armWorld.length);
        guardSide=side;
        time=tick*step;
        frame=Math.min(frames.length-1,(int)tick);
        bodyFacing=basis;
        sampleParts(dt);
    }

    private Vector2f cableHand;
    private float cableReach,cableOpen;
    void armCableStrike(boolean light){
        hammer.cableStrike=true;
        hammer.launchWinchedTarget=light;
    }
    void cableWindup(float charge,Vector2f line,float grip,float open,float dt){
        // Play the authored right-hand lift while the free left arm takes the line.
        time=mix(gripLayerStart,117f,charge)*step;
        cableHand=line;cableReach=grip;cableOpen=open;
        sampleMacePose(dt);
    }
    void releaseCableWindup(){
        cableHand=null;
        // Keep the current spin frame and blend the left palm out of its last cable grip.
        handoverStart=armLocal.clone();handoverElapsed=0f;
    }

    private boolean maceGuard;

    void maceGuardPose(float phase,float dt){
        maceGuard=true;
        time=phase;
        sampleMacePose(dt);
    }

    float shaftHalfWidth(){return sprites[shaftPart].getWidth()*.5f;}
    float shaftHalfLength(){return sprites[shaftPart].getHeight()*.5f;}

    Vector2f shaftSurface(float across,float along){
        SpriteAPI shaft=sprites[shaftPart];
        float cx=shaft.getCenterX(),cy=shaft.getCenterY();
        return WolfArmorOutline.closestEdge(spritePaths[shaftPart],across+cx,along+cy).translate(-cx,-cy);
    }

    boolean shaftContains(float across,float along,float radius){
        SpriteAPI shaft=sprites[shaftPart];
        float x=across+shaft.getCenterX(),y=along+shaft.getCenterY();
        return WolfArmorOutline.intersects(spritePaths[shaftPart],x,y,radius);
    }

    private WolfHammerThrow throwMotion;
    private final int[] ropePalms={-1,-1};
    private int ropeSide=-1;
    private Vector2f ropeGoal;
    private float ropeReach,ropeOpen;
    Vector2f ropePalm(int side){
        int i=3*ropePalms[side];
        return new Vector2f(armWorld[i],armWorld[i+1]);
    }
    void ropePose(WolfHammerThrow motion,int side,Vector2f goal,float reach,float open,float dt){
        pinGoal=null;throwMotion=motion;ropeSide=side;ropeGoal=goal;ropeReach=reach;ropeOpen=open;
        time=(frames.length-1)*step;sampleMacePose(dt);
    }
    void equippedPose(){beginMaceAt(frames.length-1,null);}
    void throwPose(WolfHammerThrow motion,float dt){
        pinGoal=null;ropeSide=-1;ropeGoal=null;throwMotion=motion;
        time=(frames.length-1)*step;
        sampleMacePose(dt);
    }
    Vector2f throwPoint(boolean palm){
        int p=3*(palm?gripPalm:shaftPart);
        return new Vector2f(armWorld[p],armWorld[p+1]);
    }
    float throwRestAngle(){return frames[frames.length-1][3*shaftPart+2];}
    float throwAngle(){return armWorld[3*shaftPart+2];}

    private Vector2f pinGoal;
    private float pinBlend,pinOpen;
    void pinPose(WolfHammerThrow motion,Vector2f goal,float weight,float dt){
        pinPose(motion,goal,weight,1f-weight,dt);
    }
    void pinPose(WolfHammerThrow motion,Vector2f goal,float weight,float open,float dt){
        pinGoal=goal;pinBlend=weight;pinOpen=open;
        throwMotion=motion;ropeSide=-1;time=(frames.length-1)*step;sampleMacePose(dt);
    }
    float cableStation(int side,Vector2f port,Vector2f end){
        int p=3*forearms[side],q=3*shoulders[side];
        Vector2f shoulder=WolfGrip.rotate(side==0?2f:-4f,5.5f,armWorld[q+2]).translate(armWorld[q],armWorld[q+1]);
        Vector2f elbow=WolfGrip.rotate(side==0?6f:-6f,-10.5f,armWorld[p+2]).translate(armWorld[p],armWorld[p+1]);
        Vector2f rest=ropePalm(side);
        float a=Vector2f.sub(shoulder,elbow,null).length(), b=Vector2f.sub(elbow,rest,null).length();
        Vector2f line=Vector2f.sub(end,port,null);
        float len=line.length();line.scale(1f/Math.max(.001f,len));
        float best=Float.POSITIVE_INFINITY,station=12;
        for(int i=5;i<=Math.min(85,len);i+=2){
            Vector2f at=new Vector2f(port).translate(line.x*i,line.y*i);
            float d=Vector2f.sub(at,shoulder,null).length();
            float error=Math.max(0,Math.max(d-(a+b-1),Math.abs(a-b)+1-d));
            float cost=40f*error+Vector2f.sub(at,rest,null).length();
            if(cost<best){best=cost;station=i;}
        }
        return station;
    }
    private void applyThrowArm(int side,Vector2f goal,float reach,float open,float shoulderYaw,float elbowYaw,boolean shaft){
        int arm=3*forearms[side],upper=3*(sprites.length+side),cap=3*shoulders[side],palm=3*ropePalms[side];
        Vector2f socket=WolfGrip.rotate(side==0?2f:-4f,5.5f,armLocal[cap+2]).translate(armLocal[cap],armLocal[cap+1]);
        Vector2f elbow=WolfGrip.rotate(side==0?6f:-6f,-10.5f,armLocal[arm+2]).translate(armLocal[arm],armLocal[arm+1]);
        if(goal!=null){
            Vector2f d=Vector2f.sub(goal,ship.getLocation(),null);
            Vector2f target=WolfGrip.rotate(d.x,d.y,90-bodyFacing);
            double ax=elbow.x-socket.x, ay=elbow.y-socket.y;
            double bx=armLocal[palm]-elbow.x, by=armLocal[palm+1]-elbow.y;
            double a=Math.hypot(ax,ay),b=Math.hypot(bx,by);
            double x=target.x-socket.x,y=target.y-socket.y;
            double cosine=Math.max(-1,Math.min(1,(x*x+y*y-a*a-b*b)/(2*a*b)));
            double bend=Math.copySign(Math.acos(cosine),ax*by-ay*bx);
            double first=Math.atan2(y,x)-Math.atan2(b*Math.sin(bend),a+b*Math.cos(bend));
            shoulderYaw=(float)Math.IEEEremainder(Math.toDegrees(first-Math.atan2(ay,ax)),360)*reach;
            elbowYaw=(float)Math.IEEEremainder(Math.toDegrees(bend-Math.atan2(ax*by-ay*bx,ax*bx+ay*by)),360)*reach;
        }
        if(goal==null && throwMotion!=null && (throwMotion.phase==WolfHammerThrow.Phase.WINDUP
                || throwMotion.phase==WolfHammerThrow.Phase.FOLLOW))
            rotatePart(armLocal,cap,socket.x,socket.y,.38f*shoulderYaw);
        rotatePart(armLocal,upper,socket.x,socket.y,shoulderYaw);
        for(int i=0;i<sprites.length;i++){
            if(armSide[i]!=side && !(i==shaftPart && shaft))continue;
            rotatePart(armLocal,i*3,elbow.x,elbow.y,elbowYaw);
            rotatePart(armLocal,i*3,socket.x,socket.y,shoulderYaw);
        }
        for(int i=0;i<sprites.length;i++){
            if(armSide[i]!=side || i*3==palm || i==forearms[side])continue;
            float spread=spritePaths[i].endsWith("_thumb.png")?-25:17;
            rotatePart(armLocal,i*3,armLocal[palm],armLocal[palm+1],spread*open*(side==0?-1f:1f));
        }
    }
    private void applyThrowPose(){
        var motion=throwMotion;
        if(ropeSide>=0){
            applyThrowArm(ropeSide,ropeGoal,ropeReach,ropeOpen,0,0,false);
            return;
        }
        if(pinGoal!=null){
            applyThrowArm(0,pinGoal,pinBlend,pinOpen,0,0,false);
            if(motion.phase==WolfHammerThrow.Phase.LOOSE){
                Vector2f tucked=WolfGrip.rotate(29,-2,bodyFacing-90).translate(ship.getLocation().x,ship.getLocation().y);
                applyThrowArm(1,tucked,pinBlend,0,0,0,true);return;
            }
        }
        if(motion.phase==WolfHammerThrow.Phase.WINDUP || motion.phase==WolfHammerThrow.Phase.FOLLOW)
            applyThrowArm(0,null,0,.45f,motion.counterUpper,motion.counterFore,false);
        applyThrowArm(1,motion.goal,motion.reach,motion.open,motion.upperTurn,motion.foreTurn,true);
        int palm=gripPalm*3;
        if((motion.phase==WolfHammerThrow.Phase.WINDUP || motion.phase==WolfHammerThrow.Phase.FOLLOW) && motion.wristTurn!=0f){
            for(int i=0;i<sprites.length;i++){
                if(i==shaftPart || (armSide[i]==1 && i!=forearms[1]))
                    rotatePart(armLocal,i*3,armLocal[palm],armLocal[palm+1],motion.wristTurn);
            }
        }
        if(motion.phase==WolfHammerThrow.Phase.WINDUP || motion.phase==WolfHammerThrow.Phase.FOLLOW){
            // Protract the shoulder mount with the entire arm chain and its carried shaft.
            for(int i=0;i<sprites.length;i++){
                if(i==shoulders[1] || armSide[i]==1 || i==shaftPart)
                    armLocal[3*i+1]+=motion.shoulderAdvance;
            }
            armLocal[3*(sprites.length+1)+1]+=motion.shoulderAdvance;
        }
        if(motion.phase==WolfHammerThrow.Phase.RETURN){
            int p=shaftPart*3;
            float u=motion.returnBlend;
            float from=motion.caughtAngle-bodyFacing+90f;
            float yaw=from+(float)Math.IEEEremainder(armLocal[p+2]-from,360)*u;
            if(motion.carryingDraw){
                // Solve the shaft origin from the palm after both arm joints have been posed.
                Vector2f grip=WolfGrip.rotate(armLocal[palm]-armLocal[p],armLocal[palm+1]-armLocal[p+1],-armLocal[p+2]);
                Vector2f offset=WolfGrip.rotate(-u*grip.x,-mix(motion.gripAlong,grip.y,u),yaw);
                armLocal[p]=armLocal[palm]+offset.x;
                armLocal[p+1]=armLocal[palm+1]+offset.y;
            }else{
                Vector2f offset=WolfGrip.rotate(0,-motion.gripAlong,yaw);
                armLocal[p]=mix(armLocal[palm]+offset.x,armLocal[p],u);
                armLocal[p+1]=mix(armLocal[palm+1]+offset.y,armLocal[p+1],u);
            }
            armLocal[p+2]=yaw;
        }
    }

    boolean framesHammerAttack() {
        return hammerCameraStart >= 0 && frame >= hammerCameraStart && frame < frames.length-1;
    }

    void beginMaceEquip() {
        beginMaceAt(0,null);
    }

    private Vector2f launchOrigin;
    private static final float HEAVY_RAISE=.46f, HEAVY_CHARGE=.5f;
    private float chaseAge, followThroughAge, heavyCharge;
    void lightPhase(int phase){
        hammer.selectLightPhase(phase);
        hammer.lightConnected=false;
        launchOrigin=phase==2 && hammerTarget()!=null?new Vector2f(hammerTarget().getLocation()):null;
        chaseAge=followThroughAge=heavyCharge=0f;
    }
    boolean lightConnected(){
        if(hammer.lightPhase==6)return hammer.lightConnected && atLastPose();
        float follow=hammer.lightPhase>=3 && hammer.lightPhase<=5 ? .055f : .14f;
        return hammer.lightConnected && followThroughAge>=Math.max(.04f,follow/hammer.linkRate);
    }
    ShipAPI hammerTarget() { return hammer.stanceTarget(); }

    // Enter the already turned grip. The right wrist still carries the shaft
    // while the left hand closes, before the first two-handed contact window.
    private static final int DOUBLE_GRIP_START=21, DOUBLE_GRIP_END=25;
    private static final float DOUBLE_GRIP_TIME=.28f;
    private float[] gripDestination;
    void takeDoubleGripFrom(WolfClawStrike previous,ShipAPI target){
        takeHammerFrom(previous,target,DOUBLE_GRIP_START);
    }

    private boolean releasingSupport;
    void frontFinisherStroke(boolean releaseLeft){
        hammer.frontChain=true;
        releasingSupport=releaseLeft;
        hammer.frontSingleStroke=hammer.lightPhase==4 || hammer.lightPhase==5;
    }
    int rightHandStroke(){return hammer.lightPhase-3;}
    boolean lastSwingComplete(){return (!hammer.chargedMirror || mirrorCharge>=1f) && hammer.lastSwingComplete(frame);}
    boolean firstSwingComplete(){return hammer.firstSwingComplete(frame);}
    void continueRake(WolfClawStrike cut,ShipAPI target){
        beginMaceAt(gripLayerStart,target);
        hammer.frontChain=true;
        hammer.carryRake=true;
        blur.copyRecent(cut.blur);
        if(cut.hammer.unspentTime>0f)advanceMaceEquip(cut.hammer.unspentTime);
    }

    boolean rakingHaft(){return hammer!=null && hammer.rakeStart>=0;}

    // Authored two-hand poses, sampled backwards to open the shoulder before release.
    private static final float MIRROR_GATHER_FRAME=99.5f, MIRROR_LOADED_FRAME=93f;
    private static final float MIRROR_AIM_TIMEOUT=2f;
    private float mirrorCharge, mirrorRecoveryFrame;
    private float mirrorAimAge;

    void beginChargedMirror(WolfClawStrike previous,ShipAPI target){
        // Rewind the actual right-hand sweep on its own authored skeleton.
        // Frames before 86 belong to the opposite grip and have different palm sprites.
        mirrorRecoveryFrame=previous.time/step;
        mirrorAimAge=0f;
        beginMaceAt(mirrorRecoveryFrame,target);
        hammer.chargedMirror=true;
        hammer.frontChain=true;
        mirrorCharge=0f;
    }
    void beginClosingSpin(WolfClawStrike previous,ShipAPI target){
        beginMaceAt(gripLayerStart,target);
        hammer.frontChain=true;
        hammer.comboSpin=true;
    }

    void beginHeldSwing(ShipAPI target) {
        beginHeldSwing(target,false);
    }

    void beginHeldSwing(ShipAPI target,boolean comboSpin) {
        beginMaceAt(gripLayerStart,target);
        hammer.frontChain=true;
        hammer.comboSpin=comboSpin;
    }

    boolean atMirrorHandoff() { return hammer.atMirrorHandoff(frame); }

    void takeHammerFrom(WolfClawStrike previous, ShipAPI target) {
        takeHammerFrom(previous,target,false);
    }

    void takeHammerFrom(WolfClawStrike previous,ShipAPI target,boolean returnStroke){
        takeHammerFrom(previous,target,returnStroke?140:gripLayerStart);
    }

    private void takeHammerFrom(WolfClawStrike previous,ShipAPI target,int firstFrame){
        // Both passes of the opening swing share this cached clip and its pose array.
        float[] outgoing=previous==this?armLocal.clone():null;
        beginMaceAt(firstFrame,target);
        handoverElapsed = 0f;
        if(outgoing!=null){
            handoverStart=outgoing;
            sampleMacePose(0f);
            return;
        }
        handoverStart = armLocal.clone();
        for (int part=0; part<sprites.length; part++) {
            String name=spritePaths[part].substring(spritePaths[part].lastIndexOf('/'));
            for (int source=0; source<previous.sprites.length; source++) {
                int[] span=previous.visibility[source];
                if (span!=null && (previous.frame<span[0] || previous.frame>span[1])) continue;
                if (previous.spritePaths[source].endsWith(name)) {
                    System.arraycopy(previous.armLocal,source*3,handoverStart,part*3,3);
                    break;
                }
            }
        }
        System.arraycopy(previous.armLocal,previous.sprites.length*3,handoverStart,sprites.length*3,6);
        sampleMacePose(0f);
    }

    static WolfClawStrike maceSprintRig(ShipAPI ship, CombatEngineAPI engine) {
        return new WolfClawStrike(ship,"mace-evade-front.json",engine,"moci_shippack",-1,true);
    }

    void sampleSprint(float amount, float dt) {
        time = .5f * (frames.length-1) * step * amount*amount*(3f-2f*amount);
        sampleMacePose(dt);
    }

    private ShipAPI clawAimTarget;
    void trackClawTarget(ShipAPI target){
        clawAimTarget=target;
        // These poses already follow the ship's continuous turn toward the target.
        entryOffset=0f;
    }
    private float clawSourceFacing;
    private float[] clawSource;
    void enterClawFrom(WolfClawStrike source){
        if(source==null || source==this)return;
        clawSource=armLocal.clone();
        clawSourceFacing=source.bodyFacing;
        for(int dst=0;dst<spritePaths.length;dst++){
            for(int src=0;src<source.spritePaths.length;src++){
                if(!spritePaths[dst].equals(source.spritePaths[src]))continue;
                System.arraycopy(source.armLocal,3*src,clawSource,3*dst,3);
                break;
            }
        }
        if(upperArmFrames!=null && source.upperArmFrames!=null)
            System.arraycopy(source.armLocal,3*source.sprites.length,clawSource,3*sprites.length,6);
        sampleParts(0f);
    }
    float leadShotStep(int hand,ShipAPI target,float requested){
        float shotTime=volley.nextShotFrame()*step;
        if(time+requested<shotTime)return requested;
        int palm=3*ropePalms[hand],other=3*ropePalms[1-hand];
        Vector2f direction=Vector2f.sub(target.getLocation(),ship.getLocation(),null);
        float lead=(armWorld[palm]-armWorld[other])*direction.x+(armWorld[palm+1]-armWorld[other+1])*direction.y;
        if(lead>=18f*direction.length())return requested;
        return Math.min(requested,Math.max(0f,shotTime-.5f*step-time));
    }

    void advanceClawHold(float amount,Runnable fire){
        float remaining=(frames.length-1)*step-time;
        if(remaining>0.00001f)advance(Math.min(amount,remaining),fire,()->false);
        else {
            if(clawAimTarget!=null)bodyFacing=ship.getFacing();
            sampleParts(amount);
        }
    }

    void enterCarryFrom(WolfClawStrike previous) {
        if (carriedHammerPart<0) return;
        handoverStart=null;
        if (previous!=null && previous!=this && previous.carriedHammerPart>=0 && previous.active()) {
            handoverStart=previous.armLocal.clone();
            handoverElapsed=0f;
            sampleParts(0f);
        }
    }

    private void swayCarriedHammer(float tick) {
        float edge=Math.min(1f,Math.max(0f,Math.min(tick,frames.length-1-tick)*step/.085f));
        float envelope=edge*edge*(3f-2f*edge);
        float now=engine.getTotalElapsedTime(false);
        double phase=now*3.7;
        float shoulderYaw=(float)(-1.15+1.45*Math.sin(phase));
        float elbowYaw=(float)(-.45+.85*Math.sin(phase-.65));
        if (thrustBrace) {
            sampleThrustLoad(now);
            // Open at the shoulder. A smaller counterbend at the elbow keeps the wrist relaxed.
            rotateCarryArm(0,15f*envelope,-5f*envelope);
            // Under load the shoulder yields first. A smaller tremor reaches the
            // elbow and the entire closed grip together, then settles at cruise.
            double beat=now*2*Math.PI;
            float shiver=(.12f+1.18f*thrustLoad)*(float)(.74*Math.sin(beat*6.8)+.26*Math.sin(beat*9.3));
            shoulderYaw+=-3.8f-2.3f*thrustLoad+.38f*shiver;
            elbowYaw+=-2.3f-1.5f*thrustLoad+.62f*shiver;
        }
        rotateCarryArm(1,shoulderYaw*envelope,elbowYaw*envelope);
    }

    private void sampleThrustLoad(float now) {
        float dt=now-lastThrustSample;
        if (dt==0f) return;
        float speed=ship.getVelocity().length();
        if (!(dt>0f) || dt>.15f) {
            thrustLoad=0f;
        } else {
            float acceleration=(speed-lastThrustSpeed)/dt;
            float demand=Math.max(0f,Math.min(1f,acceleration/Math.max(1f,ship.getAcceleration())));
            float response=demand>thrustLoad ? .035f : .12f;
            thrustLoad+=(demand-thrustLoad)*(float)-Math.expm1(-dt/response);
        }
        lastThrustSpeed=speed;
        lastThrustSample=now;
    }

    private void rotateCarryArm(int side,float shoulderYaw,float elbowYaw) {
        int cap=3*shoulders[side], fore=3*forearms[side];
        Vector2f socket=WolfGrip.rotate(side==0?2f:-4f,5.5f,armLocal[cap+2]).translate(armLocal[cap],armLocal[cap+1]);
        Vector2f elbow=WolfGrip.rotate(side==0?6f:-6f,-10.5f,armLocal[fore+2]).translate(armLocal[fore],armLocal[fore+1]);
        rotatePart(armLocal,3*(sprites.length+side),socket.x,socket.y,shoulderYaw);
        for (int i=0;i<sprites.length;i++) {
            if (armSide[i]!=side && !(side==1 && i==carriedHammerPart)) continue;
            rotatePart(armLocal,3*i,elbow.x,elbow.y,elbowYaw);
            rotatePart(armLocal,3*i,socket.x,socket.y,shoulderYaw);
        }
    }

    boolean atLastPose() { return frame == frames.length - 1; }

    boolean readyToChain() { return frame >= chainFrame; }
    float recoveryRemaining() { return Math.max(0f,(frames.length-1)*step-time); }
    void joinReversedRecovery(float remaining, ShipAPI target) {
        beginMaceAt(remaining/step,target);
        hammer.frontChain=true;
    }

    private void beginMaceAt(float firstFrame, ShipAPI target) {
        cableHand=null;
        releasingSupport=false;
        if(hammer!=null)hammer.reset(ship,target);
        recallStart = null;
        handoverStart = null;
        blur.clear();
        time = firstFrame * step;
        advanceMaceEquip(0f);
    }

    void advanceMaceLink(float dt,boolean queued){
        if(hammer!=null)hammer.linkRate=queued?WolfLimitRelease.linkRate(ship):1f;
        advanceMaceEquip(dt);
    }
    void advanceMaceEquip(float dt) {
        int last = frames.length - 1;
        bodyFacing=ship.getFacing();
        time = hammer==null ? Math.min(time + dt, last * step) : advanceHammer(dt);
        float shutterDt=hammer!=null && hammer.rakeStart>=0 ? Math.max(0f,dt-hammer.unspentTime) : dt;
        sampleMacePose(shutterDt);
    }

    boolean stowMace(float dt) {
        time = Math.max(0f, time - 1.35f * dt);
        sampleMacePose(dt);
        return time == 0f;
    }

    void recallSwing() {
        if (recallStart != null) return;
        recallStart = armLocal.clone();
        handoverStart = null;
        recallElapsed = 0f;
        hammer.reset(ship);
        time = swingRecallFrame * step;
        sampleMacePose(0f);
    }

    boolean recallingSwing() { return recallStart != null; }

    boolean advanceSwingRecall(float dt) {
        recallElapsed = Math.min(RECALL_SECONDS, recallElapsed + dt);
        sampleMacePose(dt);
        return recallElapsed >= RECALL_SECONDS;
    }

    private void sampleMacePose(float dt) {
        int last = frames.length - 1;
        frame = time >= last * step ? last : (int)(time / step);
        bodyFacing = ship.getFacing();
        if(throwMotion!=null)bodyFacing+=throwMotion.torsoTurn;
        sampleParts(dt);
        if (nozzlePart >= 0) {
            int p = nozzlePart * 3;
            WolfBackpack.pose(ship,armLocal[p],armLocal[p+1],armLocal[p+2],maceGuard?torsoOffset(time/step):0f);
        }
    }
    private float advanceHammer(float dt){
        if(hammer.lightConnected)followThroughAge+=dt;
        hammer.chargeProgress=mirrorCharge;
        bodyFacing=hammer.approach(engine,ship,bodyFacing,time/step,dt,step,travelLegs);
        if(hammer.chargedMirror && mirrorCharge<1f){
            mirrorAimAge+=dt;
            boolean waitForAim=mirrorAimAge<MIRROR_AIM_TIMEOUT && hammerTarget()!=null;
            if(waitForAim && !hammer.chargeAligned)return time;
            float cadence=1f+WolfLimitRelease.CADENCE*WolfLimitRelease.level(ship);
            if(hammer.chargeRaise<1f){
                hammer.chargeRaise=Math.min(1f,hammer.chargeRaise+dt/(.42f*cadence));
                float u=hammer.chargeRaise;
                return mix(mirrorRecoveryFrame,MIRROR_GATHER_FRAME,u*u*(3f-2f*u))*step;
            }
            if(waitForAim && !hammer.chargeSideReady && mirrorCharge==0f)
                return MIRROR_GATHER_FRAME*step;
            float used=Math.min(dt,(1f-mirrorCharge)*cadence);
            mirrorCharge=Math.min(1f,mirrorCharge+used/cadence);
            float u=mirrorCharge;
            float spread=u*u*u*(10f+u*(-15f+6f*u));
            // Oscillate along the same joint trajectory so wrists and shaft stay together.
            float envelope=(float)Math.sin(Math.PI*u);
            float tremor=.085f*envelope*(float)Math.sin(2f*Math.PI*8f*u);
            time=(mix(MIRROR_GATHER_FRAME,MIRROR_LOADED_FRAME,spread)+tremor)*step;
            dt-=used;
            if(dt<=0f)return time;
        }
        if(hammer.lightPhase==6 && heavyCharge<HEAVY_RAISE+HEAVY_CHARGE && hammerTarget()!=null){
            float total=HEAVY_RAISE+HEAVY_CHARGE;
            float used=Math.min(dt,total-heavyCharge);
            heavyCharge=Math.min(total,heavyCharge+dt);
            float u=heavyCharge/total;
            // One continuous clock from the first raised frame to maximum extension.
            time=(gripLayerStart+(104f-gripLayerStart)*u*u*(3f-2f*u))*step;
            dt-=used;
            if(dt<=0f)return time;
        }
        if(hammer.lightPhase==7 && handoverStart!=null){
            float used=Math.min(dt,Math.max(0f,DOUBLE_GRIP_TIME-handoverElapsed)/hammer.linkRate);
            float u=Math.min(1f,(handoverElapsed+used*hammer.linkRate)/DOUBLE_GRIP_TIME);
            time=mix(DOUBLE_GRIP_START,DOUBLE_GRIP_END,u*u)*step;
            dt-=used;
            if(dt<=0f)return time;
        }
        if(launchOrigin!=null && hammerTarget()!=null){
            chaseAge+=dt;
            if(chaseAge<.13f/hammer.linkRate && Vector2f.sub(hammerTarget().getLocation(),launchOrigin,null).lengthSquared()<510f*510f)return time;
            launchOrigin=null;
        }
        return hammer.advanceClock(engine,ship,bodyFacing,frames,shaftPart,time,dt,step);
    }

    void restTravel(){frame=-1;}

    void travelPose(float forward,float left,float phase,float strength,WolfHands hands,WolfPose handPose){
        frame=1;time=step;
        bodyFacing=ship.getFacing();
        float[] rest=frames[0], out=frames[1];
        System.arraycopy(rest,0,out,0,rest.length);
        hands.fingerPose(out,spritePaths,handPose);
        float chest=left*4.6f*strength;
        float waistX=rest[torsoPart*3],waistY=rest[torsoPart*3+1];
        for(int side=0;side<2;side++){
            float sign=side==0?1f:-1f;
            float fold=Math.max(0f,forward)*.20f+Math.max(0f,left*sign)*.30f;
            float open=Math.max(0f,-forward)*.19f+Math.max(0f,-left*sign)*.28f;
            float inhale=(float)Math.sin(phase+.08f*side);
            float foreBreath=(float)Math.sin(phase-.26f+.08f*side);
            float upperTurn=sign*(-21.7f*fold+63f*open+1.8f*inhale)*strength;
            float foreTurn=sign*(-(side==0?46.2f:53.2f)*fold+70.7f*open+2.9f*foreBreath)*strength;
            int shoulder=3*shoulders[side], arm=3*forearms[side];
            float shoulderX=rest[shoulder]+(side==0?2f:-4f),shoulderY=rest[shoulder+1]+5.5f;
            float elbowX=rest[arm]+sign*6f,elbowY=rest[arm+1]-10.5f;
            float[] upper=upperArmFrames[1][side],neutral=upperArmFrames[0][side];
            System.arraycopy(neutral,0,upper,0,4);
            rotatePart(upper,0,shoulderX,shoulderY,upperTurn);
            rotatePart(upper,0,waistX,waistY,chest);
            for(int part:frontParts[side]){
                int j=part*3;
                rotatePart(out,j,elbowX,elbowY,foreTurn-upperTurn);
                rotatePart(out,j,shoulderX,shoulderY,upperTurn);
            }
        }
        for(int i=0;i<sprites.length;i++)rotatePart(out,3*i,waistX,waistY,chest);
        sampleParts(0f);
    }

    private static void rotatePart(float[] row,int index,float cx,float cy,float degrees){
        double r=Math.toRadians(degrees),cos=Math.cos(r),sin=Math.sin(r);
        float dx=row[index]-cx,dy=row[index+1]-cy;
        row[index]=cx+(float)(dx*cos-dy*sin);
        row[index+1]=cy+(float)(dx*sin+dy*cos);
        row[index+2]+=degrees;
    }

    Vector2f receivingArm(float tick,int side){
        int index=(int)tick, p=forearms[side]*3;
        float[] a=pose(index), b=pose(Math.min(index+1,frames.length-1));
        return new Vector2f(mix(a[p],b[p],tick-index),mix(a[p+1],b[p+1],tick-index));
    }
    float guardFacing(){return bodyFacing;}
    Vector2f guardCenter(){
        int p=forearms[guardSide]*3;
        return new Vector2f(armWorld[p],armWorld[p+1]);
    }

    Vector2f guardTravel(){
        return Vector2f.sub(guardCenter(),guardStart,null);
    }

    float guardSweepBearing(int sign){
        int p=forearms[guardSide]*3;
        Vector2f fromElbow=WolfGrip.rotate(guardSide==0?-6f:6f,10.5f,armWorld[p+2]);
        return (float)Math.toDegrees(Math.atan2(fromElbow.y,fromElbow.x))+sign*90;
    }

    boolean guardContains(Vector2f point,float radius){return guardContains(point,radius,1f);}
    boolean guardContains(Vector2f point,float radius,float fraction){
        for(int part:frontParts[guardSide])
            if(guardPartContains(part,point,radius,fraction))return true;
        return false;
    }

    private boolean guardPartContains(int part,Vector2f point,float radius,float fraction){
        int p=part*3;
        float angle=guardPrevious[p+2]+delta(guardPrevious[p+2],armWorld[p+2])*fraction;
        Vector2f local=WolfGrip.rotate(point.x-mix(guardPrevious[p],armWorld[p],fraction),
                point.y-mix(guardPrevious[p+1],armWorld[p+1],fraction),-angle);
        SpriteAPI sprite=sprites[part];
        float x=local.x+sprite.getCenterX(),y=local.y+sprite.getCenterY();
        String path=spritePaths[part];
        return WolfArmorOutline.contains(path,x,y) || WolfArmorOutline.contains(path,x-radius,y) ||
            WolfArmorOutline.contains(path,x+radius,y) || WolfArmorOutline.contains(path,x,y-radius) ||
            WolfArmorOutline.contains(path,x,y+radius);
    }

    void cancel() {
        WolfShieldContest contest=WolfShieldContest.of(ship);
        if(contest!=null && (contest.owner==rush || contest.owner==grip))contest.cancel();
        recallStart = null;
        guardSide=-1;
        maceGuard=false;
        cableHand=null;
        sweepTarget=null;
        WolfBackpack.finishPose(ship);
        frame = -1;
        if (lunge != null) lunge.stop();
        if (grip != null) grip.clear();
    }

    private static float delta(float from, float to) { return (to - from + 540f) % 360f - 180f; }
    private static float mix(float first, float second, float weight) { return first + (second-first)*weight; }
    private static float follow(float from, float to, float elapsed, float response) {
        float turn = delta(from, to) * (1f - (float)Math.exp(-elapsed / response));
        float limit = 1500f * elapsed;
        return (from + Math.max(-limit, Math.min(limit, turn)) + 360f) % 360f;
    }

    private float torsoOffset(float tick){
        if(torsoPart<0)return 0f;
        float at=Math.max(0,Math.min(frames.length-1,tick));
        int frame=(int)at, joint=torsoPart*3+2;
        float a=pose(frame)[joint], b=pose(Math.min(frame+1,frames.length-1))[joint];
        return a+delta(a,b)*(at-frame);
    }
    float torsoFacing(){return bodyFacing+torsoOffset(time/step);}
    private float authoredFacing(float tick){
        float at=Math.max(0f,Math.min(hullYaw.length-1,tick));
        int i=(int)at;
        float yaw=mix(hullYaw[i],hullYaw[Math.min(i+1,hullYaw.length-1)],at-i);
        float u=Math.min(1f,at/27f);
        return attackBearing+yaw+entryOffset*(1f-u*u*(3f-2f*u));
    }

    void advanceGripBeat(float amount,boolean queued) {
        // Sample the accelerated claw sweep closely enough to test the moving fingertips.
        while (amount > 0f && grappling() && timeToGripFinish() > .000001f) {
            float dt = Math.min(amount, .012f);
            float ramp = Math.min(1f, Math.max(0f, (time - grip.contactTime()) / .09f));
            float rate = 1f + .5f * ramp * ramp * (3f - 2f * ramp);
            advance(dt,Math.min(linkedStep(dt * rate,queued), timeToGripFinish()), () -> {}, () -> false);
            amount -= dt;
        }
    }

    void advance(float amount, Runnable aimSecond, BooleanSupplier repeat) {
        advance(amount,amount,aimSecond,repeat);
    }

    void advance(float amount,float poseAmount,Runnable aimSecond,BooleanSupplier repeat) {
        if (!active()) return;
        WolfShieldContest contest=WolfShieldContest.of(ship);
        if(contest!=null && (contest.owner==rush || contest.owner==grip)){
            if(contest.resume<0)contest.resume=time;
            if(!contest.done){
                time=rush!=null?rush.shieldHoldTime():grip.finishStart();
                frame=Math.min(frames.length-1,(int)(time/step));
                bodyFacing=ship.getFacing();sampleParts(amount);return;
            }
            time=contest.resume;frame=Math.min(frames.length-1,(int)(time/step));
            if(rush!=null)rush.finishShield(contest.won);
            contest.cancel();
            if(!contest.won){cancel();return;}
        }
        float previousTime=time;
        float previousFacing=bodyFacing;
        bodyFacing=hullYaw==null?follow(bodyFacing,ship.getFacing(),amount,.026f):authoredFacing(time/step);
        if (approaching() || missed()) {
            time = lunge.advance(amount, bodyFacing, grip);
            travelLegs.moved(lunge.forwardStep);
            if (time < 0f) { cancel(); return; }
            if(finishOnLatch && grip.heldTarget()!=null){
                time=grip.finishStart();
                clawAimTarget=null;
        clawSource=null;
        finishOnLatch=false;
                blur.clear();
            }
            elapsedTime=time;
        } else if(grip!=null){
            elapsedTime=grip.forwardThrow ? grip.forwardClock(elapsedTime,poseAmount,amount) : elapsedTime+poseAmount;
            if(elapsedTime<0f){cancel();return;}
            time=grip.authoredTime(elapsedTime);
        } else if(hammer!=null){
            time=advanceHammer(amount);
            if(time>=(frames.length-1)*step){cancel();return;}
        } else time += poseAmount;
        ShipAPI facingTarget=clawAimTarget!=null?clawAimTarget:WolfAim.facingTarget(ship);
        if(hullYaw!=null && facingTarget==null){
            bodyFacing=authoredFacing(time/step);
            ship.setFacing(bodyFacing);
            ship.setAngularVelocity(0f);
        }
        if(rush!=null){
            bodyFacing=rush.facing(time*1000f,bodyFacing);
            if(facingTarget!=null)bodyFacing=WolfAim.bearingTo(ship,facingTarget);
            travelLegs.moved(rush.advance(time*1000f,bodyFacing));
        }
        if (sweepTarget != null) followSweepContact(amount);
        else if(facingTarget!=null){
            float twist=hullYaw==null?0f:delta(attackBearing,authoredFacing(time/step));
            float bearing=WolfAim.bearingTo(ship,facingTarget);
            if(clawAimTarget!=null){
                if(grip!=null && grip.forwardThrow && grip.heldTarget()!=null)WolfRushDrive.turnToward(ship,grip.latchHeading());
                else WolfRushDrive.faceTarget(ship,facingTarget);
                bearing=ship.getFacing();
            }
            else ship.setFacing(bearing);
            // Track the target with the animation root. The torso and both arm chains
            // already carry their own rotations in the authored frames.
            bodyFacing=bearing+twist;
        }
        if(volley!=null){
            if(volleyTarget!=null && (!volleyTarget.isAlive() || volleyTarget.isExpired() || volleyTarget.isPhased()))
                volleyTarget=null;
            volley.advance(time/step,bodyFacing,volleyTarget);
        }
        int next = (int)((time + .000001f) / step);
        if (grip == null && frame < secondStrike && next >= secondStrike) {
            if(freeRakes!=null || lunge!=null || rush!=null)WolfSound.CLAW.play(ship);
            aimSecond.run();
        }
        boolean loop = grip == null && frame < recoveryFrame && next >= recoveryFrame && repeat.getAsBoolean();
        if (grappling() && !grip.forwardThrow) grip.advance(Math.min(frames.length-1,time / step), bodyFacing, gaze);
        if(freeRakes!=null){
            freeRakes.advance(previousTime/step,time/step,previousFacing,bodyFacing,priorOrigin);
            priorOrigin.set(ship.getLocation());
            freeRakes.advancePush(amount);
        }
        if (loop) { time -= cycleDuration(); next -= recoveryFrame - entryFrames; repeated = true; }
        if (next >= frames.length) { cancel(); return; }
        frame = next;
        if(nozzlePart>=0){
            float[] from=pose(frame),to=pose(following());
            float f=fraction(); int j=nozzlePart*3;
            WolfBackpack.pose(ship,mix(from[j],to[j],f),mix(from[j+1],to[j+1],f),
                from[j+2]+delta(from[j+2],to[j+2])*f,bodyFacing-ship.getFacing());
        }
        if(grip==null || grip.partGrip==null || frame<grip.partGrip.select)
            blur.submit(ship, bodyFacing, frame, following(), fraction(), repeated && frame == entryFrames);
        
        sampleParts(amount);
        if(grip!=null && grip.forwardThrow)
            grip.advanceForward(time/step,bodyFacing,armWorld,ropePalms[0],gaze);
    }

    private int following() { return Math.min(frame + 1, frames.length - 1); }
    private float fraction() { return Math.max(0f, Math.min(1f, time/step-frame)); }

    private void renderUpperArm(WolfArmorOutline outline,int side, float x, float y, float angle, float weight,
                                float basis, float cosine, float sine, float alpha, Color color) {
        SpriteAPI sprite = upperArms[side];
        if (sprite == null) return;
        if(outline==null)sprite=damageSkin.compose(sprite,WolfDamagedParts.rest(upperPaths[side]),0,0);
        Vector2f origin = ship.getLocation();
        if (upperArmFrames != null) {
            float[] first = upper(frame)[side], second = upper(following())[side];
            float opacity = mix(first[3], second[3], weight);
            if (opacity <= 0f) return;
            int upper=(sprites.length+side)*3;
            float localX=armLocal[upper], localY=armLocal[upper+1];
            float worldX=origin.x+localX*cosine-localY*sine, worldY=origin.y+localX*sine+localY*cosine;
            float worldAngle=basis+armLocal[upper+2];
            if(outline!=null){
                if(opacity>=.5f)outline.addWorld(upperPaths[side],sprite,worldX,worldY,worldAngle);
                return;
            }
            sprite.setColor(color);
            sprite.setAlphaMult(alpha * opacity);
            if(blur.drawMovingPart(sprite,sprites.length+side,0f,1f,color,alpha*opacity))return;
            sprite.setAngle(worldAngle);
            sprite.renderAtCenter(worldX,worldY);
            return;
        }
        int shoulder = shoulders[side] * 3;
        float[] current = frames[frame], next = frames[following()];
        float socketX = mix(current[shoulder], next[shoulder], weight);
        float socketY = mix(current[shoulder+1], next[shoulder+1], weight);
        float socketAngle = current[shoulder+2] + delta(current[shoulder+2], next[shoulder+2])*weight;
        int sign = side == 0 ? -1 : 1;
        Vector2f socket = WolfGrip.rotate(side == 0 ? 2f : -4f, 5.5f, socketAngle);
        Vector2f lug = WolfGrip.rotate(-6f*sign, -10.5f, angle);
        float elbowX = x+lug.x, elbowY = y+lug.y;
        float dx = elbowX-socketX-socket.x, dy = elbowY-socketY-socket.y;
        float phase = Math.min(1f, ((float)Math.hypot(dx,dy)-4.5f)/4f);
        if (phase <= 0f) return;
        float direction = (float)Math.toDegrees(Math.atan2(dy, dx)-Math.atan2(9, sign*3));
        Vector2f center = WolfGrip.rotate(-.5f*sign, -4.5f, direction);
        float centerX = elbowX+center.x, centerY = elbowY+center.y;
        if(outline!=null){
            if(phase>=.5f)outline.addWorld(upperPaths[side],sprite,origin.x+centerX*cosine-centerY*sine,
                    origin.y+centerX*sine+centerY*cosine,basis+direction);
            return;
        }
        sprite.setColor(color);
        sprite.setAlphaMult(alpha*phase*phase*(3f-2f*phase));
        sprite.setAngle(basis+direction);
        sprite.renderAtCenter(origin.x+centerX*cosine-centerY*sine, origin.y+centerX*sine+centerY*cosine);
    }
    private void sampleParts(float dt){
        float[] pose=pose(frame), nextPose=pose(following());
        float weight=fraction();
        double basis=Math.toRadians(bodyFacing-90f);
        float cosine=(float)Math.cos(basis), sine=(float)Math.sin(basis);
        Vector2f origin=ship.getLocation();
        for(int part=0;part<sprites.length;part++){
            int side=armSide[part], p=part*3;
            float localX=mix(pose[p],nextPose[p],weight);
            float localY=mix(pose[p+1],nextPose[p+1],weight);
            float localAngle=pose[p+2]+delta(pose[p+2],nextPose[p+2])*weight;
            if (side>=0 && rush != null) {
                float[] mount = rush.socket(time*1000f, side);
                float turn = rush.elbowAim[side];
                Vector2f rotated = WolfGrip.rotate(localX-mount[0], localY-mount[1], turn);
                localX = mount[0]+rotated.x;
                localY = mount[1]+rotated.y;
                localAngle += turn;
            }
            WolfPursuit gunAim = grip == null ? volley : grip.pursuit;
            boolean bracedShoulder=grip!=null && grip.forwardThrow && side==0 && part==shoulders[0];
            if (side>=0 && !bracedShoulder && gunAim != null && gunAim.correction[side] != 0f) {
                Vector2f pivot = gunAim.pivots[side];
                float turn = gunAim.correction[side];
                Vector2f rotated = WolfGrip.rotate(localX-pivot.x, localY-pivot.y, turn);
                localX = pivot.x+rotated.x; localY = pivot.y+rotated.y;
                localAngle += turn;
            }
            armLocal[p]=localX; armLocal[p+1]=localY; armLocal[p+2]=localAngle;
        }
        int count=sprites.length;
        if(upperArmFrames!=null){
            for(int side=0;side<2;side++){
                float[] first=upper(frame)[side],second=upper(following())[side];
                int p=3*count++;
                armLocal[p]=mix(first[0],second[0],weight);
                armLocal[p+1]=mix(first[1],second[1],weight);
                armLocal[p+2]=first[2]+delta(first[2],second[2])*weight;
            }
        }

        if(carriedHammerPart>=0)swayCarriedHammer(frame+weight);
        if(hammer!=null && hammer.rig!=null)hammer.rig.apply(frame+weight,armLocal);
        float forearmBend=hammer==null?0f:hammer.forearmDeflection();
        if(forearmBend!=0f){
            int fore=3*forearms[1];
            Vector2f elbow=WolfGrip.rotate(-6f,-10.5f,armLocal[fore+2]);
            elbow.translate(armLocal[fore],armLocal[fore+1]);
            for(int part=0;part<sprites.length;part++){
                if(part==shaftPart || (armSide[part]==1 && part!=shoulders[1]))
                    rotatePart(armLocal,3*part,elbow.x,elbow.y,forearmBend);
            }
        }
        if(hammer!=null && hammer.shoulderRoll()!=0f && gripPalm>=0){
            int hand=armSide[gripPalm];
            int mount=3*shoulders[hand];
            Vector2f pivot=WolfGrip.rotate(hand==0?2f:-4f,5.5f,armLocal[mount+2]);
            pivot.translate(armLocal[mount],armLocal[mount+1]);
            for(int part=0;part<count;part++){
                int side=part<sprites.length?armSide[part]:part-sprites.length;
                if(part!=shaftPart && (side!=hand || part==shoulders[hand]))
                    rotatePart(armLocal,3*part,pivot.x,pivot.y,hammer.shoulderRoll());
            }
        }
        if(hammer!=null && hammer.lightPhase==6 && heavyCharge>HEAVY_RAISE && heavyCharge<HEAVY_RAISE+HEAVY_CHARGE){
            float loaded=heavyCharge-HEAVY_RAISE;
            float tremor=.70f*(float)(Math.sin(loaded*38f)*Math.pow(Math.sin(loaded*Math.PI/HEAVY_CHARGE),2));
            int pivot=3*shoulders[1];
            for(int i=0;i<count;i++)
                if(i==shaftPart || (i<sprites.length && armSide[i]==1 && i!=shoulders[1]) || i==sprites.length+1)
                    rotatePart(armLocal,3*i,armLocal[pivot],armLocal[pivot+1],tremor);
        }
        WolfShieldContest hold=WolfShieldContest.of(ship);
        if(hold!=null && !hold.done && (hold.owner==rush || hold.owner==grip)){
            for(int part=0;part<count;part++){
                int side=part<sprites.length?armSide[part]:part-sprites.length;
                if(side<0 || shoulders[side]<0 || part==shoulders[side])continue;
                int cap=3*shoulders[side];
                rotatePart(armLocal,3*part,armLocal[cap],armLocal[cap+1],(side==0?1f:-1f)*(48f*hold.armSpread(hold.owner==rush)-6f));
            }
        }
        if(clawSource!=null){
            float progress=time/.18f;
            if(progress>=1f)clawSource=null;
            else {
                float[] from=clawSource.clone();
                if(grip==null || !grip.forwardThrow)
                    for(int j=0;j<count;j++)rotatePart(from,3*j,0f,0f,delta(bodyFacing,clawSourceFacing));
                blendSwingPose(count,from,progress);
            }
        }
        if (handoverStart != null) {
            boolean doubleGrip=hammer!=null && hammer.lightPhase==7;
            handoverElapsed += doubleGrip ? dt*hammer.linkRate : dt;
            float duration = carriedHammerPart>=0 ? .11f : doubleGrip ? DOUBLE_GRIP_TIME : .22f;
            if (hammer != null && hammer.lightPhase == 6) duration = HEAVY_RAISE;
            float progress = handoverElapsed / duration;
            if (progress >= 1f) handoverStart = null;
            else if(doubleGrip || releasingSupport || carriedHammerPart>=0)blendDoubleGrip(progress);
            else {
                blendSwingPose(count,handoverStart,progress);
                if(hammer!=null && (hammer.lightPhase==4 || hammer.lightPhase==5))
                    liftHammerAtElbow(progress);
            }
        }
        if (recallStart != null) blendSwingPose(count,recallStart,recallElapsed / RECALL_SECONDS);
        if(hammer!=null && hammer.chargedMirror){
            float follow=hammer.chargedFollowThrough(time/step);
            if(follow!=0f)for(int i=0;i<count;i++){
                if(i!=legsPart)rotatePart(armLocal,3*i,0f,0f,follow);
            }
        }
        if(throwMotion!=null)applyThrowPose();
        if(cableHand!=null)applyThrowArm(0,cableHand,cableReach,cableOpen,0f,0f,false);
        // The spin carries the live leg sprite around the authored waist pivot.
        if (legsPart >= 0 && frame < legTurnStart)
            travelLegs.placeOnHull(armLocal, legsPart*3, throwMotion!=null &&
                    (throwMotion.phase==WolfHammerThrow.Phase.WINDUP || throwMotion.phase==WolfHammerThrow.Phase.FOLLOW)
                    ? throwMotion.hipLag : delta(bodyFacing,ship.getFacing()));
        if(headPart>=0 && torsoPart>=0){
            if(authoredHead)requestedHeadYaw=delta(armLocal[torsoPart*3+2],armLocal[headPart*3+2]);
            head.place(armLocal,headPart*3,torsoPart*3);
        }
        WolfShieldContest visualGrip=WolfShieldContest.visibleGrip(ship);
        for(int i=0;i<count;i++){
            int p=3*i;
            armWorld[p]=origin.x+armLocal[p]*cosine-armLocal[p+1]*sine;
            armWorld[p+1]=origin.y+armLocal[p]*sine+armLocal[p+1]*cosine;
            armWorld[p+2]=bodyFacing-90f+armLocal[p+2];
            if(visualGrip!=null && !visualGrip.done && (visualGrip.owner==rush || visualGrip.owner==grip) &&
                    i<sprites.length && armSide[i]>=0 && spritePaths[i].endsWith("_palm.png"))
                visualGrip.palm(armSide[i],armWorld[p],armWorld[p+1]);
        }
        if(motionBlur && !(hammer!=null && hammer.chargedMirror && mirrorCharge<1f) && ((frame >= exposureStart && (frame < exposureEnd || (hammer!=null && hammer.rakeStart>=0 && frame==exposureEnd))) || (hammer!=null && hammer.lightPhase==7 && handoverStart!=null)))
            blur.capture(dt,ship,armWorld,hammer==null?Float.POSITIVE_INFINITY:hammer.exposureAge(),
                    hammer==null?0f:hammer.contactLoad(),hammer!=null && hammer.chargedMirror && mirrorCharge>=1f);
        else blur.clear();
    }

    void advanceHead(float dt){
        if(headPart<0 || torsoPart<0)return;
        int p=headPart*3,t=torsoPart*3;
        head.advance(dt,bodyFacing+armLocal[t+2],authoredHead,requestedHeadYaw);
        head.place(armLocal,p,t);
        double basis=Math.toRadians(bodyFacing-90f);
        float c=(float)Math.cos(basis),s=(float)Math.sin(basis);
        armWorld[p]=ship.getLocation().x+c*armLocal[p]-s*armLocal[p+1];
        armWorld[p+1]=ship.getLocation().y+s*armLocal[p]+c*armLocal[p+1];
        armWorld[p+2]=bodyFacing-90f+armLocal[p+2];
        blur.finishHeadSample(p, armWorld);
    }

    // Give the hand a tucked return path while the shoulder is lifting.
    // Corrections vanish at both ends of the handoff, before the active strike.
    private void liftHammerAtElbow(float progress){
        float arc=(float)Math.sin(Math.PI*progress);
        float tuck=38f*arc*arc;
        int forearm=forearms[1]*3;
        Vector2f elbow=WolfGrip.rotate(-6f,-10.5f,armLocal[forearm+2]);
        elbow.translate(armLocal[forearm],armLocal[forearm+1]);
        int upper=(sprites.length+1)*3;
        Vector2f anchor=WolfGrip.rotate(.5f,4.5f,armLocal[upper+2]);
        float dx=(armLocal[upper]+anchor.x-elbow.x)*arc*arc;
        float dy=(armLocal[upper+1]+anchor.y-elbow.y)*arc*arc;
        for(int i=0;i<sprites.length;i++){
            if(i!=shaftPart && (armSide[i]!=1 || i==shoulders[1]))continue;
            int p=i*3;
            rotatePart(armLocal,p,elbow.x,elbow.y,tuck);
            armLocal[p]+=dx;
            armLocal[p+1]+=dy;
        }
    }

    private void blendDoubleGrip(float u){
        if(gripDestination==null)gripDestination=new float[armLocal.length];
        System.arraycopy(armLocal,0,gripDestination,0,armLocal.length);
        float weight=u*u*(3f-2f*u);
        int root=3*torsoPart;
        armLocal[root]=mix(handoverStart[root],gripDestination[root],weight);
        armLocal[root+1]=mix(handoverStart[root+1],gripDestination[root+1],weight);
        armLocal[root+2]=handoverStart[root+2]+weight*delta(handoverStart[root+2],gripDestination[root+2]);
        for(int i=0;i<sprites.length;i++){
            if(i!=torsoPart && i!=shaftPart && armSide[i]<0)blendAttachment(i,torsoPart,weight);
        }
        for(int side=0;side<2;side++){
            int upper=sprites.length+side;
            blendAttachment(upper,shoulders[side],weight);
            blendAttachment(forearms[side],upper,weight);
            for(int i:frontParts[side]){
                if(i!=forearms[side])blendAttachment(i,forearms[side],weight);
            }
        }
        if(carriedHammerPart>=0)blendAttachment(carriedHammerPart,ropePalms[1],weight);
        else blendAttachment(shaftPart,gripPalm,weight);
    }

    private void blendAttachment(int part,int parent,float t){
        int p=3*part, q=3*parent;
        float[] a=handoverStart, b=gripDestination;
        float oldAngle=a[p+2]-a[q+2], newAngle=b[p+2]-b[q+2];
        armLocal[p+2]=armLocal[q+2]+oldAngle+delta(oldAngle,newAngle)*t;
        // During the slide, keep the driving palm on the shaft's own axis.
        int axis=part==shaftPart?p:q;
        Vector2f from=WolfGrip.rotate(a[p]-a[q],a[p+1]-a[q+1],armLocal[axis+2]-a[axis+2]);
        Vector2f to=WolfGrip.rotate(b[p]-b[q],b[p+1]-b[q+1],armLocal[axis+2]-b[axis+2]);
        armLocal[p]=armLocal[q]+mix(from.x,to.x,t);
        armLocal[p+1]=armLocal[q+1]+mix(from.y,to.y,t);
    }

    private void blendSwingPose(int count,float[] fromPose,float u) {
        float weight = u*u*(3f-2f*u);
        // Blend the hand and the sliding shaft in forearm space before moving the forearm.
        // This keeps the handle in the fingers even when the interrupted swing spans the chest.
        for (int part = 0; part < sprites.length; part++) {
            int side = part == shaftPart ? armSide[gripPalm] : armSide[part];
            if (side < 0 || part == forearms[side] || part == shoulders[side]) continue;
            int p = part*3, f = forearms[side]*3;
            float turn = delta(fromPose[f+2], armLocal[f+2]);
            Vector2f from = WolfGrip.rotate(fromPose[p]-fromPose[f],
                    fromPose[p+1]-fromPose[f+1], turn*weight);
            Vector2f to = WolfGrip.rotate(armLocal[p]-armLocal[f],
                    armLocal[p+1]-armLocal[f+1], -turn*(1f-weight));
            armLocal[p] = mix(fromPose[f],armLocal[f],weight) + mix(from.x,to.x,weight);
            armLocal[p+1] = mix(fromPose[f+1],armLocal[f+1],weight) + mix(from.y,to.y,weight);
        }
        for (int part = 0; part < count; part++) {
            int p = part*3;
            int side = part < sprites.length ? armSide[part] : -1;
            if (part != shaftPart && (side < 0 || part == forearms[side] || part == shoulders[side])) {
                armLocal[p] = mix(fromPose[p],armLocal[p],weight);
                armLocal[p+1] = mix(fromPose[p+1],armLocal[p+1],weight);
            }
            armLocal[p+2] = fromPose[p+2] + delta(fromPose[p+2],armLocal[p+2])*weight;
        }
    }

    // Only the head enters the underlying ship layer. Keep the shaft in the approved hand stack.
    private final java.nio.DoubleBuffer headPlane;
    private float headStartRow(){return 1f-65f/sprites[shaftPart].getHeight();}

    void renderEmbeddedHead(){
        if(hammer!=null && hammer.headUnderArmor())
            drawHeadSlice(headStartRow(),1f,ship.getSpriteAPI().getColor(),ship.getCombinedAlphaMult(),true);
    }

    private void drawHeadSlice(float low,float high,Color color,float alpha,boolean buried){
        if(high<=low)return;
        if(hammer.layerHeadBehindHull()){
            // The live hull and mount alpha determine which part of the steel is occluded.
            if(buried)drawWeaponRows(low,high,color,alpha);
            return;
        }
        hammer.headPlane(armWorld,shaftPart*3,buried,headPlane);
        GL11.glPushAttrib(GL11.GL_TRANSFORM_BIT | GL11.GL_ENABLE_BIT);
        try{
            GL11.glClipPlane(GL11.GL_CLIP_PLANE0,headPlane);
            GL11.glEnable(GL11.GL_CLIP_PLANE0);
            drawWeaponRows(low,high,color,alpha);
        }finally{GL11.glPopAttrib();}
    }

    private void drawShaftRows(float low, float high, Color color, float alpha) {
        if(hammer!=null && hammer.headUnderArmor()){
            float head=headStartRow();
            drawWeaponRows(low,Math.min(head,high),color,alpha);
            drawHeadSlice(Math.max(head,low),high,color,alpha,false);
        }else drawWeaponRows(low,high,color,alpha);
    }

    private void drawWeaponRows(float low, float high, Color color, float alpha) {
        if (high <= low) return;
        SpriteAPI shaft = sprites[shaftPart];
        int offset = shaftPart * 3;
        float x = armWorld[offset], y = armWorld[offset+1];
        shaft.setColor(color);
        shaft.setAlphaMult(alpha);
        shaft.setAngle(armWorld[offset+2]);
        shaft = damageSkin.compose(shaft, WolfDamagedParts.rest(damageRestPaths[shaftPart]), 0, 0);
        if (!blur.drawMovingPart(shaft, shaftPart, low, high, color, alpha))
            shaft.renderRegionAtCenter(x, y, 0f, low, 1f, high-low);
    }

    void render() { layout(null); }
    void layout(WolfArmorOutline outline) {
        if (!active()) return;
        Vector2f origin = ship.getLocation();
        float basis = bodyFacing - 90f;
        double radians = Math.toRadians(basis);
        float cosine = (float)Math.cos(radians), sine = (float)Math.sin(radians);
        float alpha = ship.getCombinedAlphaMult();
        Color color = ship.getSpriteAPI().getColor();
        float weight = fraction();
        int frontSide=frontSides[frame];
        boolean crossing = outline==null && frontSide>=0;
        boolean drawGrip = crossing && shaftPart >= 0 && frame >= gripLayerStart
                && armSide[gripPalm] == frontSide;
        float gripLow = 0f, gripHigh = 0f;
        if (drawGrip) {
            int shaft = shaftPart * 3, palm = gripPalm * 3;
            double yaw = Math.toRadians(armWorld[shaft+2]);
            float height = sprites[shaftPart].getHeight();
            float offset = (float)((armWorld[palm]-armWorld[shaft]) * -Math.sin(yaw)
                                 + (armWorld[palm+1]-armWorld[shaft+1]) * Math.cos(yaw));
            gripLow = Math.max(0f, Math.min(1f, .5f + (offset-gripTowardButt)/height));
            gripHigh = Math.max(0f, Math.min(1f, .5f + (offset+gripTowardHead)/height));
        }
        boolean overBody = outline==null && !crossing && weaponOverBody[frame];
        int count = overBody ? weaponLayerOrder.length : sprites.length + (crossing ? frontParts[frontSide].length : 0);
        for (int order = 0; order < count; order++) {
            boolean inFront = overBody ? order>=bodyLayerCount : order>=sprites.length;
            int part = overBody ? weaponLayerOrder[order] : inFront ? frontParts[frontSide][order-sprites.length] : order;
            // Only the parry tests this weapon. Adding it to the hull bounds would stop beams on empty space.
            if(maceGuard && outline!=null && part==shaftPart)continue;
            if(throwMotion!=null && part==shaftPart && throwMotion.loose())continue;
            if(spritePaths[part].endsWith("/stowed.png") && WolfHammerThrow.outside(ship))continue;
            if(part==tailPart && WolfTailBlade.deployedOn(ship))continue;
            boolean crossingArm = crossing && armSide[part] == frontSide;
            if (crossingArm && !inFront && part != forearms[frontSide]) continue;
            float localX = armLocal[part*3], localY = armLocal[part*3+1];
            float localAngle = armLocal[part*3+2];
            int side = armSide[part];
            float worldX = origin.x + localX*cosine - localY*sine;
            float worldY = origin.y + localX*sine + localY*cosine;
            float angle = basis + localAngle;
            int[] span = visibility[part];
            if (span != null && (frame < span[0] || frame > span[1])) {
                if (side >= 0 && part == forearms[side] && !inFront)
                    renderUpperArm(outline,side,localX,localY,localAngle,weight,basis,cosine,sine,alpha,color);
                continue;
            }
            if (drawGrip && part == shaftPart) {
                drawShaftRows(0f, gripLow, color, alpha);
                drawShaftRows(gripHigh, 1f, color, alpha);
                continue;
            }
            if(outline==null && part==shaftPart && hammer!=null && hammer.headUnderArmor()){
                drawShaftRows(0f,1f,color,alpha);
                continue;
            }
            // Restore the grip's authored order in the foreground pass: four fingers, shaft, cuff, palm, thumb.
            if (drawGrip && inFront && part == forearms[frontSide])
                drawShaftRows(gripLow, gripHigh, color, alpha);
            // Apply the current movement frame's trim offset to the live hull mount.
            boolean movingLegs = part == legsPart;
            float artX = movingLegs ? WolfTravelLegs.OFFSET_X : 0f;
            float artY = movingLegs ? travelLegs.offsetY() : 0f;
            if (movingLegs) {
                double radiansLeg = Math.toRadians(angle);
                worldX += artX*Math.cos(radiansLeg) - artY*Math.sin(radiansLeg);
                worldY += artX*Math.sin(radiansLeg) + artY*Math.cos(radiansLeg);
            }
            SpriteAPI sprite = movingLegs ? travelLegs.sprite() : sprites[part];
            if(outline!=null){
                outline.addWorld(movingLegs ? travelLegs.path() : spritePaths[part],sprite,worldX,worldY,angle);
                if(cannons!=null)cannons.render(outline,blur,part,frame,worldX,worldY,angle,alpha,color);
                if(side>=0 && part==forearms[side])
                    renderUpperArm(outline,side,localX,localY,localAngle,weight,basis,cosine,sine,alpha,color);
                continue;
            }
            sprite.setColor(color);
            sprite.setAlphaMult(alpha);
            sprite.setAngle(angle);
            // Seat the carried assembly beneath the cuff and all original finger layers.
            // Render once, before the rear slice too when the forearm crosses the chest.
            if (!inFront && side>=0 && part==forearms[side] && grip!=null &&
                grip.partGrip!=null && grip.partGrip.hand==side)
                grip.partGrip.render(frame+weight,bodyFacing,ship,alpha,blur);
            sprite=damageSkin.compose(sprite,WolfDamagedParts.rest(damageRestPaths[part]),artX,artY);
            if ((crossingArm || overBody) && side>=0 && part == forearms[side]) {
                // The distal 18 source rows pass over the chest. The elbow stays under its cap.
                float boundary = 1f - 18f/sprite.getHeight();
                float low = inFront ? boundary : 0f, high = inFront ? 1f : boundary;
                if (!blur.drawMovingPart(sprite,part,low,high,color,alpha))
                    sprite.renderRegionAtCenter(worldX,worldY,0f,low,1f,high-low);
            } else {
                boolean exposed = blur.drawOffset(sprite,part,artX,artY,0f,1f,color,alpha);
                if (!exposed) sprite.renderAtCenter(worldX, worldY);
                if (part == headPart) {
                    WolfLimitEyes fx = WolfLimitEyes.current(ship);
                    if (fx != null) fx.lenses(worldX,worldY,angle,exposed ? blur.exposurePath() : null);
                }
            }
            if (part == nozzlePart) WolfBackpack.renderOverStowedWeapon(ship);
            if (!inFront && side >= 0 && part == forearms[side]) {
                renderUpperArm(null,side, localX, localY, localAngle, weight, basis, cosine, sine, alpha, color);
            }
            if (!inFront && cannons != null) cannons.render(null,blur,part, frame, worldX, worldY, angle, alpha, color,damageSkin,WolfDamagedParts.rest(damageRestPaths[part]));
        }
    }
}
