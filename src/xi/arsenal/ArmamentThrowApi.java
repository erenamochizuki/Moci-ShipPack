package xi.arsenal;

import com.fs.starfarer.api.combat.ShipAPI;
import java.util.*;
import org.lwjgl.util.vector.Vector2f;

/** Battle-local accessory extension port. Both hand gun and physical left shield have explicit independent ports. */
public final class ArmamentThrowApi {
    public static final String KEY="xi.arsenal.armament.throw.ports";
    public enum Slot { RIGHT_HAND, LEFT_SHIELD }
    public record Result(boolean accepted,String reason) { }
    public interface Port {
        boolean available();
        Result request(Vector2f aim);
        Map<String,Object> status();
    }
    private ArmamentThrowApi() { }
    @SuppressWarnings("unchecked") private static Map<Slot,Port> ports(ShipAPI ship,boolean create) {
        Object data=ship.getCustomData().get(KEY);
        if(data==null&&create){Map<Slot,Port> map=new EnumMap<>(Slot.class);ship.setCustomData(KEY,map);return map;}
        if(data==null)return Map.of();
        if(!(data instanceof Map<?,?>))throw new IllegalStateException("Armament throw port collision");
        return (Map<Slot,Port>)data;
    }
    public static AutoCloseable bind(ShipAPI ship,Slot slot,Port port){
        Objects.requireNonNull(port);Map<Slot,Port> map=ports(ship,true);
        if(map.putIfAbsent(slot,port)!=null)throw new IllegalStateException("Armament slot already owned: "+slot);
        return ()->{if(map.get(slot)==port)map.remove(slot);if(map.isEmpty()&&ship.getCustomData().get(KEY)==map)ship.removeCustomData(KEY);};
    }
    public static Result request(ShipAPI ship,Slot slot,Vector2f aim){
        if(ship==null)return new Result(false,"机体不存在");
        Port port=ports(ship,false).get(slot);
        if(port==null)return new Result(false,slot==Slot.LEFT_SHIELD?"此机体未接入投盾":"此机体未接入主动投枪");
        return port.request(aim==null?null:new Vector2f(aim));
    }
    public static Map<String,Object> capabilities(ShipAPI ship){
        Map<String,Object> result=new LinkedHashMap<>();
        for(Slot slot:Slot.values()){Port port=ship==null?null:ports(ship,false).get(slot);result.put(slot.name(),Map.of("implemented",port!=null,"available",port!=null&&port.available(),"status",port==null?Map.of("reserved",true):port.status()));}
        return Collections.unmodifiableMap(result);
    }
}
