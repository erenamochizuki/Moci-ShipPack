package xi.arsenal;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.input.InputEventAPI;
import data.scripts.combat.Moci_CombatBus;
import data.scripts.combat.Moci_CombatSink;

import java.util.List;

/**
 * 光束步枪模式的所有者：由步枪武器自己的每帧效果惰性创建，取代原来全局扫描全场的战斗插件。
 *
 * <p>每艘船一份，挂在舰船 customData 上，随舰船销毁或战斗结束自行注销。</p>
 */
public final class BeamRifleHost implements Moci_CombatSink {

    private static final String KEY = "xi.arsenal.rifle.host";
    private static final String UNAVAILABLE = KEY + ".unavailable";

    private final ShipAPI ship;
    private final CombatEngineAPI engine;
    private BeamRifleModes modes;
    private boolean closed;

    private BeamRifleHost(ShipAPI ship, CombatEngineAPI engine) {
        this.ship = ship;
        this.engine = engine;
    }

    /**
     * 两种驾驶模式均按舰注册；下一次总线更新才安装控制器，避免在武器迭代期间重排玩家武器组。
     * 缺少配对武器等安装失败只报告一次，AI 的原生分组继续由引擎管理。
     */
    public static BeamRifleHost ensure(ShipAPI ship) {
        if (Global.getCurrentState() != com.fs.starfarer.api.GameState.COMBAT) return null;
        if (ship == null) return null;
        CombatEngineAPI engine = Global.getCombatEngine();
        if (engine == null || engine.isPaused() || engine.isCombatOver()) return null;
        Object existing = ship.getCustomData().get(KEY);
        if (existing instanceof BeamRifleHost host) return host.closed ? null : host;
        if (Boolean.TRUE.equals(ship.getCustomData().get(UNAVAILABLE))) return null;
        // P1 修复点 1：装配门槛只问「装没装齐」；这条船该走哪套语义由控制器自己决定
        // （本地驾驶机体 = xi 语义；AI 载机 = 只做禁火/放行的原生语义）。
        if (!BeamRifleModes.hostEligible(ship)) return null;
        BeamRifleHost created = new BeamRifleHost(ship, engine);
        // Native Ship.advance is iterating weapon groups here. Queue ownership only;
        // construct the controller (which separates native groups) at the next bus phase.
        ship.getCustomData().put(KEY, created);
        Moci_CombatBus.register(created);
        return created;
    }

    /** While a safe bus-phase install is pending, prevent a cold-start uncharged beam; failed installs retain native fallback. */
    static boolean pending(ShipAPI ship){
        Object value=ship==null?null:ship.getCustomData().get(KEY);
        return value instanceof BeamRifleHost host&&!host.closed&&host.modes==null;
    }

    /** 日志用的稳定短标识：船体 id + 舰船名。 */
    private static String describe(ShipAPI ship) {
        return ship.getHullSpec().getHullId() + " (" + ship.getName() + ")";
    }

    @Override
    public void advance(float amount, List<InputEventAPI> events) {
        if (closed) return;
        if (Global.getCombatEngine() != engine || !ship.isAlive() || ship.isHulk()
                || !engine.isEntityInPlay(ship) || engine.isCombatOver()) {
            close();
            return;
        }
        // 所有权契约：控制权相对建号时翻转（玩家换乘走 / 远程接管失效）就立刻卸载，
        // 下一帧由武器回调按新语义重建控制器 —— 旧舰不会留着上一套状态机继续否决原生开火。
        if(modes==null){
            try{modes=new BeamRifleModes(ship);}
            catch(RuntimeException|LinkageError failure){
                ship.setCustomData(UNAVAILABLE,Boolean.TRUE);
                Global.getLogger(BeamRifleHost.class).warn("[MOCI-RIFLE] deferred install failed for "+describe(ship),failure);
                close();return;
            }
        }
        boolean owned = BeamRifleModes.controlOwned(ship, engine);
        if (modes.aiMode() == owned) {
            // 语义翻转（玩家按 U 自动驾驶 / 重新接管 / 远程接管失效）：卸载旧状态机，
            // 下一帧武器回调按新语义重建。
            close();
            return;
        }
        float time = ship.getMutableStats() == null ? 1f : ship.getMutableStats().getTimeMult().getModifiedValue();
        modes.advance(amount * (Float.isFinite(time) ? time : 1f));
    }

    @Override
    public void processInput(float amount, List<InputEventAPI> events) {
        if (closed || modes == null || events == null) return;
        modes.processInput(events);
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        Moci_CombatBus.unregister(this);
        if (modes != null) {
            try {
                modes.close();
            } catch (RuntimeException | LinkageError ignored) {CaughtLog.once("BeamRifleHost.close",ignored);
                // 武器已被回收时关闭可能失败，忽略即可。
            }
            modes = null;
        }
        if (ship.getCustomData().get(KEY) == this) ship.getCustomData().remove(KEY);
    }
}
