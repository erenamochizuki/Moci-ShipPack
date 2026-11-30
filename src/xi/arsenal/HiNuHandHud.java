package xi.arsenal;

import com.fs.starfarer.api.combat.ShipAPI;
import org.magiclib.subsystems.MagicSubsystem;
import org.magiclib.subsystems.MagicSubsystemsManager;
import java.util.*;

/** Read-only view in the existing green subsystem HUD; no extra overlay or input owner. */
final class HiNuHandHud implements AutoCloseable {
    private ShipAPI ship;
    private Display display;private ThrowDisplay throwDisplay;private StabDisplay stabDisplay;private ShieldGuardDisplay shieldGuard;private ShieldThrowDisplay shieldThrow;
    void install(ShipAPI ship,HiNuHandCannon owner){
        this.ship=ship;display=new Display(ship,owner);
        MagicSubsystemsManager.addSubsystemToShip(ship,display);throwDisplay=new ThrowDisplay(ship,owner);MagicSubsystemsManager.addSubsystemToShip(ship,throwDisplay);stabDisplay=new StabDisplay(ship,owner);MagicSubsystemsManager.addSubsystemToShip(ship,stabDisplay);shieldGuard=new ShieldGuardDisplay(ship,owner);shieldThrow=new ShieldThrowDisplay(ship,owner);MagicSubsystemsManager.addSubsystemToShip(ship,shieldGuard);MagicSubsystemsManager.addSubsystemToShip(ship,shieldThrow);
    }
    void render(ShipAPI ship,HiNuPsychoframeCharge charge,HiNuHandGroups groups,float remaining,float held,
                HiNuHandCannon.Phase phase,boolean spent,String reason) { /* MagicLib owns layout and rendering. */ }
    public void close(){
        var entries=MagicSubsystemsManager.getSubsystemsForShipCopy(ship);
        if(entries!=null&&entries.contains(shieldGuard))MagicSubsystemsManager.removeSubsystemFromShip(ship,ShieldGuardDisplay.class);
        if(entries!=null&&entries.contains(shieldThrow))MagicSubsystemsManager.removeSubsystemFromShip(ship,ShieldThrowDisplay.class);
        if(entries!=null&&entries.contains(stabDisplay))MagicSubsystemsManager.removeSubsystemFromShip(ship,StabDisplay.class);
        if(entries!=null&&entries.contains(throwDisplay))MagicSubsystemsManager.removeSubsystemFromShip(ship,ThrowDisplay.class);
        if(entries!=null&&entries.contains(display))MagicSubsystemsManager.removeSubsystemFromShip(ship,Display.class);
    }
    public abstract static class ShieldDisplay extends MagicSubsystem {
        final HiNuHandCannon owner;boolean keyHeld;ShieldDisplay(ShipAPI s,HiNuHandCannon o){super(s);owner=o;}
        public boolean canAssignKey(){return true;}public boolean shouldActivateAI(float dt){return false;}public float getBaseActiveDuration(){return .1f;}public float getBaseCooldownDuration(){return 0;}
        public boolean isKeyDown(){boolean down=super.isKeyDown(),edge=down&&!keyHeld;keyHeld=down;return edge;}public void advance(float dt,boolean paused){if(!super.isKeyDown())keyHeld=false;}
        boolean player(){return ship.getShipAI()==null&&ship==com.fs.starfarer.api.Global.getCombatEngine().getPlayerShip();}
        public String getExtraInfoText(){Map<String,Object> s=owner.shieldStatus();Map<?,?> t=s.get("thrown") instanceof Map<?,?> m&&!m.isEmpty()?m:s;return String.format(Locale.ROOT,"盾牌结构 %.0f / %.0f",(t.get("structure") instanceof Number n?n.floatValue():0),(t.get("maxStructure") instanceof Number n?n.floatValue():0));}
    }
    public static final class ShieldGuardDisplay extends ShieldDisplay {
        ShieldGuardDisplay(ShipAPI s,HiNuHandCannon o){super(s,o);}public String getKey(){return "J";}public int getOrder(){return -30;}public boolean canActivate(){return player()&&owner.canShieldGuard();}public void onActivate(){owner.toggleShieldGuard();}public String getDisplayText(){return "盾冲";}public String getBriefText(){return "切换胸前持盾；按住W推进撞击";}public String getStateText(){return switch(String.valueOf(owner.shieldStatus().get("state"))){case "GUARD"->"持盾中 · W盾冲";case "RAISING"->"举盾";case "LOWERING"->"放下盾牌";case "ATTACHED"->"就绪";default->"盾牌离手或不可用";};}
    }
    public static final class ShieldThrowDisplay extends ShieldDisplay {
        ShieldThrowDisplay(ShipAPI s,HiNuHandCannon o){super(s,o);}public String getKey(){return "K";}public int getOrder(){return -40;}public boolean canActivate(){Object p=ArmamentThrowApi.capabilities(ship).get("LEFT_SHIELD");return player()&&p instanceof Map<?,?> m&&Boolean.TRUE.equals(m.get("available"));}public void onActivate(){ArmamentThrowApi.request(ship,ArmamentThrowApi.Slot.LEFT_SHIELD,ship.getMouseTarget());}public String getDisplayText(){return "投掷盾牌";}public String getBriefText(){return "向准星掷出；擦碰存活盾体即可回收";}public String getStateText(){return switch(String.valueOf(owner.shieldStatus().get("state"))){case "FLOATING"->"盾牌漂浮 · 可回收";case "RETURNING"->"回收归位";case "LOST"->"盾牌已毁";case "THROWING"->"投掷中";default->"就绪";};}
    }
    public static final class StabDisplay extends MagicSubsystem {
        private final HiNuHandCannon owner;private boolean keyHeld;
        StabDisplay(ShipAPI ship,HiNuHandCannon owner){super(ship);this.owner=owner;}
        public boolean canAssignKey(){return true;}
        public boolean canActivate(){return ship.getShipAI()==null&&ship==com.fs.starfarer.api.Global.getCombatEngine().getPlayerShip()&&owner.canGrabStab();}
        public boolean shouldActivateAI(float amount){return false;}
        public boolean isKeyDown(){boolean down=super.isKeyDown(),pressed=down&&!keyHeld;keyHeld=down;return pressed;}
        public void advance(float amount,boolean paused){if(!super.isKeyDown())keyHeld=false;}
        public float getBaseActiveDuration(){return .1f;}
        public float getBaseCooldownDuration(){return 0;}
        public void onActivate(){owner.requestGrabStab();}
        public int getOrder(){return -20;}
        public String getDisplayText(){return "抓取穿刺";}
        public String getStateText(){Object raw=ship.getCustomData().get(HiNuGrabStab.KEY);if(raw instanceof java.util.Map<?,?> m)return switch(String.valueOf(m.get("stage"))){case "REACH"->"伸手抓取";case "PULL"->"抓取回拉";case "ALIGN"->"对准刀轴";case "THRUST"->"直线穿刺";case "WITHDRAW"->"沿轴撤刀";case "DWELL"->"刺入目标";case "RECOVER"->"收刀归位";case "DRAIN"->"军刀冷却";default->"完成";};return owner.canGrabStab()?"就绪":owner.grabStabBlock();}
        public String getBriefText(){return "右手抓取并拉近；左手军刀穿刺";}
    }
    public static final class ThrowDisplay extends MagicSubsystem {
        private final HiNuHandCannon owner;private boolean keyHeld;
        ThrowDisplay(ShipAPI ship,HiNuHandCannon owner){super(ship);this.owner=owner;}
        public boolean canAssignKey(){return true;}
        public boolean canActivate(){return ship.getShipAI()==null&&ship==com.fs.starfarer.api.Global.getCombatEngine().getPlayerShip()&&owner.canThrow();}
        public boolean shouldActivateAI(float amount){return false;}
        public boolean canUseWhileOverloaded(){return true;}
        public boolean canUseWhileVenting(){return true;}
        public boolean isKeyDown(){boolean down=super.isKeyDown(),pressed=down&&!keyHeld;keyHeld=down;return pressed;}
        public void advance(float amount,boolean paused){if(!super.isKeyDown())keyHeld=false;}
        public float getBaseActiveDuration(){return .1f;}
        public float getBaseCooldownDuration(){return 0;}
        public void onActivate(){ArmamentThrowApi.request(ship,ArmamentThrowApi.Slot.RIGHT_HAND,ship.getMouseTarget());}
        public int getOrder(){return -10;}
        public String getDisplayText(){return "丢枪骗锁";}
        public String getStateText(){Map<String,Object> s=owner.status();if(Boolean.TRUE.equals(s.get("weaponLost")))return "武器已毁";Object raw=s.get("thrownWeapon");if(raw instanceof Map<?,?> t&&t.get("decoy") instanceof Map<?,?> d&&Boolean.TRUE.equals(d.get("active")))return "诱骗锁定中";return owner.canThrow()?"就绪":"右手占用或空手";}
        public String getBriefText(){return "向准星掷出武器；存活时靠近拾回";}
        public String getExtraInfoText(){Object raw=owner.status().get("thrownWeapon");if(raw instanceof Map<?,?> t&&!t.isEmpty())return String.format(java.util.Locale.ROOT,"武器结构 %.0f / %.0f",((Number)t.get("structure")).floatValue(),((Number)t.get("maxStructure")).floatValue());return null;}

    }
    public static final class Display extends MagicSubsystem {
        private final HiNuHandCannon owner;
        Display(ShipAPI ship,HiNuHandCannon owner){super(ship);this.owner=owner;}
        public boolean canAssignKey(){return false;}
        public boolean canActivate(){return false;}
        public boolean shouldActivateAI(float amount){return false;}
        public float getBaseActiveDuration(){return 0;}
        public float getBaseCooldownDuration(){return 0;}
        public String getKeyText(){return BLANK_KEY;}
        public int getOrder(){return 90;}
        private Map<String,Object> facts(){return owner.status();}
        private String phase(){return String.valueOf(facts().get("phase"));}
        private float number(String key){return ((Number)facts().get(key)).floatValue();}
        public String getDisplayText(){
            return switch(phase()){
                case "READY","CHARGING","RELEASING","FIRING","RECOVERING" -> "决战重炮";
                case "EMPTY","PICKING_UP" -> "右手武装回收";
                default -> "精神感应框架激活中";
            };
        }
        public String getStateText(){
            return switch(phase()){
                case "CHARGING" -> String.format(Locale.ROOT,"蓄力 %.1f / 3秒",number("heldCharge"));
                case "READY" -> "就绪";
                case "RELEASING" -> "释放中";
                case "FIRING" -> "轰击中 · 1 / 1";
                case "RECOVERING","RETRACTING" -> "收炮中";
                case "THROWING","DEPLOYING" -> "武装展开中";
                case "EMPTY" -> {Object raw=facts().get("unarmed");boolean active=raw instanceof java.util.Map<?,?> m&&Boolean.TRUE.equals(m.get("active"));Object stab=ship.getCustomData().get(HiNuGrabStab.KEY);if(stab instanceof Map<?,?> m&&!Set.of("DRAIN","DONE").contains(String.valueOf(m.get("stage"))))yield "抓取穿刺中";yield active?"挥拳中":Boolean.TRUE.equals(facts().get("weaponLost"))?"武器已毁 · 空手就绪":"空手就绪 · 靠近回收";}
                case "PICKING_UP" -> "正在回收 · 可继续飞行";
                default -> owner.charge().ready()?"就绪 · 选择重炮武器组":String.format(Locale.ROOT,"%.0f / 100",((Number)owner.charge().status().get("value")).floatValue());
            };
        }
        public String getExtraInfoText(){
            if(phase().equals("READY")||phase().equals("CHARGING")){
                String block=String.valueOf(facts().get("fireBlock"));
                return block.isEmpty()?String.format(Locale.ROOT,"剩余 %.0f秒",number("activeRemaining")):block;
            }
            return null;
        }
        public String getBriefText(){return phase().equals("EMPTY")?"点击挥拳；按住W加强推进":"点击蓄力；切组取消";}
        public float getBarFill(){
            return switch(phase()){
                case "CHARGING","RELEASING" -> Math.min(1,number("heldCharge")/3);
                case "READY" -> number("activeRemaining")/60;
                case "PICKING_UP" -> 1;
                case "FIRING","THROWING","DEPLOYING" -> 1;
                default -> ((Number)owner.charge().status().get("value")).floatValue()/100;
            };
        }
    }
}
