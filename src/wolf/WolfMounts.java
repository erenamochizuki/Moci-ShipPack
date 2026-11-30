package wolf;

import com.fs.starfarer.api.combat.*;
import java.util.*;
import java.util.regex.Pattern;
import org.lwjgl.util.vector.Vector2f;

/** Infer mount ownership from the live assembly, in each hull's own coordinates. */
final class WolfMounts {
    enum Role { SHOULDER, SHIELD, ARM, HEAD, EQUIPMENT, OTHER }
    private static final Pattern ARM = Pattern.compile("^(UPPERARM|ARM|FOREARM|LOWERARM|HAND|WRIST)$");
    private static final Pattern SHOULDER = Pattern.compile("^(SHOULDER|SOULDER|PAULDRON)$");
    private static final Pattern FIXED = Pattern.compile("^(HEAD|HIPS|TORSO|BODY|BACK|BACKPACK|LEG|LEGS|WING|WINGS|CHEST|ENGINE)$");
    private static final String LOST="moci.wolf.lostMount.";
    static final class Mount {
        final ShipAPI owner, module;
        final WeaponAPI weapon;
        final String id, side;
        final Role role;
        final Vector2f local;
        final boolean attachedGear, fixed, auxiliary;
        Mount parent;
        Mount(ShipAPI owner, WeaponAPI weapon, ShipAPI module) {
            this.owner=owner;this.weapon=weapon;this.module=module;
            var slot=weapon==null?module.getStationSlot():weapon.getSlot();
            id=slot.getId();
            local=new Vector2f(slot.getLocation());
            String[] slotWords=words(id);
            String path=weapon==null?module.getHullSpec().getSpriteName():weapon.getSpec().getTurretSpriteName();
            String asset=path==null?"":path.substring(path.lastIndexOf('/')+1).replaceFirst("\\.\\w+$","");
            String[] artWords=words(asset);
            String s=sideOf(slotWords);
            if(s.isEmpty())s=sideOf(artWords);
            side=s.isEmpty()?(Math.abs(local.y)<.25f?"":local.y>0?"L":"R"):s;
            boolean functional=weapon!=null && !weapon.isDecorative() && !slot.isDecorative();
            boolean gearName=has(slotWords,"SOURCE","FOLLOW","WEAPON","GUN","RIFLE","SNIPER","CANNON","LAUNCHER","GRENADE","GLOW");
            fixed=matches(slotWords,FIXED) || (!gearName && matches(artWords,FIXED) && !matches(slotWords,ARM));
            boolean arm=matches(slotWords,ARM), shoulder=matches(slotWords,SHOULDER), shield=has(slotWords,"SHIELD","BUCKLER");
            boolean artArm=matches(artWords,ARM),artShoulder=matches(artWords,SHOULDER),artShield=has(artWords,"SHIELD","BUCKLER");
            attachedGear=arm || artArm || has(slotWords,"GUN","RIFLE","CANNON","WRIST","HAND","WEAPON");
            auxiliary=has(slotWords,"WRIST","HAND","FOREARM","LOWERARM") || has(artWords,"FOREARM","LOWERARM");
            boolean head=has(slotWords,"HEAD") || (!functional && has(artWords,"HEAD") && !matches(slotWords,FIXED));
            if(!gearName && head)role=Role.HEAD;
            else if(!gearName && shoulder)role=Role.SHOULDER;
            else if(!gearName && shield)role=Role.SHIELD;
            else if(!gearName && arm)role=Role.ARM;
            else if(!fixed && !gearName && !functional && artShoulder)role=Role.SHOULDER;
            else if(!fixed && !gearName && !functional && artShield)role=Role.SHIELD;
            else if(!fixed && !gearName && !functional && artArm)role=Role.ARM;
            else role=functional || gearName || attachedGear?Role.EQUIPMENT:Role.OTHER;
        }
        boolean active(){return !owner.getCustomData().containsKey(LOST+id) && (weapon!=null ?
            !weapon.isPermanentlyDisabled() : module.isAlive() && !module.isHulk());}
        Vector2f position(){return weapon==null?module.getLocation():weapon.getSlot().computePosition(owner);}
        float angle(){return (weapon==null?module.getFacing():weapon.getCurrAngle())-90;}
        boolean structural(){return role.ordinal()<Role.EQUIPMENT.ordinal();}
        boolean selectable(){return active() && (structural() || weapon!=null && !weapon.isDecorative()
            && !weapon.getSlot().isSystemSlot() && !weapon.getSlot().isHidden() && !fixed);}
    }
    private static String[] words(String text){
        // Both separated labels and compact labels such as C_ARMR and RShoulder occur in shipped hulls.
        return text.replaceAll("([a-z])([A-Z])","$1_$2").toUpperCase(Locale.ROOT)
            .replaceAll("(LEFT|RIGHT)","_$1_")
            .replaceAll("(UPPERARM|FOREARM|LOWERARM|ARM|HAND|WRIST|SHOULDER|SOULDER|PAULDRON|SHIELD)([LR])(?=[^A-Z]|$)","_$1_$2_")
            .replaceAll("(^|[^A-Z])([LR])(SHOULDER|PAULDRON|ARM|HAND|SHIELD)","$1$2_$3")
            .split("[^A-Z]+");
    }
    private static boolean has(String[] words,String... names){for(String w:words)for(String n:names)if(w.equals(n))return true;return false;}
    private static boolean matches(String[] words,Pattern pattern){for(String w:words)if(pattern.matcher(w).matches())return true;return false;}
    private static String sideOf(String[] words){return has(words,"RIGHT","R")?"R":has(words,"LEFT","L")?"L":"";}

    final List<Mount> mounts=new ArrayList<>();
    final boolean mobileSuit;
    WolfMounts(ShipAPI hull){
        collect(hull,null);
        mobileSuit=hull.getHullSpec().getBuiltInMods().contains("Moci_MobileSuits") ||
            hull.getVariant()!=null && hull.getVariant().hasHullMod("Moci_MobileSuits") ||
            hull.getHullSpec().getSpriteName().replace((char)92,'/').contains("/Mobile_Suit/") ||
            mounts.stream().anyMatch(m->m.role==Role.ARM || m.role==Role.SHOULDER);
    }

    Mount randomSuitPart(){
        // Each remaining category gets one vote, regardless of its number of sprites.
        Map<String,Mount> choices=new LinkedHashMap<>();
        for(Mount m:mounts){
            if(!m.selectable())continue;
            String key;
            switch(m.role){
                case HEAD, SHIELD -> {
                    if(m.parent!=null && m.parent.role==m.role && m.parent.active())continue;
                    key=m.role.name();
                }
                case ARM, SHOULDER -> {
                    if(m.side.isEmpty())continue;
                    key=m.side;
                    Mount previous=choices.get(key);
                    if(previous!=null && armRank(previous)>=armRank(m))continue;
                }
                default -> {continue;}
            }
            choices.put(key,m);
        }
        if(choices.isEmpty())return null;
        List<Mount> available=new ArrayList<>(choices.values());
        return available.get(java.util.concurrent.ThreadLocalRandom.current().nextInt(available.size()));
    }
    private int armRank(Mount m){
        if(m.role==Role.ARM)return m.auxiliary?0:2;
        return subtree(m).stream().anyMatch(child->child.role==Role.ARM)?3:1;
    }
    private void collect(ShipAPI hull,Mount station){
        List<Mount> local=new ArrayList<>();
        for(WeaponAPI w:hull.getAllWeapons())local.add(new Mount(hull,w,null));
        for(ShipAPI child:hull.getChildModulesCopy())if(child.getStationSlot()!=null && child.isAlive())local.add(new Mount(hull,null,child));
        for(Mount child:local){
            child.parent=station;
            Mount best=null;float bestDistance=Float.POSITIVE_INFINITY;
            for(Mount root:local){
                if(child==root || !root.structural() || root.auxiliary || root.weapon!=null && child.module!=null && child.role==root.role && root.id.startsWith(child.id+"_"))continue;
                if(child.id.startsWith(root.id+"_") && (!child.structural() || child.role==root.role)){
                    best=root;break;
                }
                if(child.fixed || child.structural() && !(child.role==Role.ARM && child.auxiliary))continue;
                if(root.role!=Role.ARM || !child.side.equals(root.side) || child.side.isEmpty())continue;
                float d=Vector2f.sub(child.local,root.local,null).length();
                float reach=child.attachedGear?Math.max(6,hull.getCollisionRadius()*.37f):2f;
                if(d>reach || d>=bestDistance)continue;
                // A nearby independent body/back/head mount takes precedence over proximity to a limb.
                boolean otherOwner=false;
                for(Mount fixed:local)if(fixed!=child && fixed.fixed && Vector2f.sub(child.local,fixed.local,null).length()+.5f<d){otherOwner=true;break;}
                if(!otherOwner){best=root;bestDistance=d;}
            }
            if(best!=null)child.parent=best;
        }
        // The shoulder carries the main arm; the arm already carries its wrist and armament.
        for(Mount arm:local){
            if(arm.role!=Role.ARM || arm.auxiliary || arm.parent!=station || arm.side.isEmpty())continue;
            float nearest=Float.POSITIVE_INFINITY;
            for(Mount cap:local){
                if(cap.role!=Role.SHOULDER || cap.parent!=station || !cap.side.equals(arm.side))continue;
                float d=Vector2f.sub(cap.local,arm.local,null).lengthSquared();
                if(d<nearest){nearest=d;arm.parent=cap;}
            }
        }
        // Wrist-mounted shields may have both an independently targetable hull and a decorative cover.
        for(Mount shield:local){
            if(shield.role!=Role.SHIELD || shield.parent!=station || shield.side.isEmpty())continue;
            float maxDistance=Math.max(4f,hull.getCollisionRadius()*.38f);
            float best=maxDistance*maxDistance;
            for(Mount arm:local){
                if(arm.role!=Role.ARM || arm.auxiliary || !arm.side.equals(shield.side))continue;
                float d=Vector2f.sub(arm.local,shield.local,null).lengthSquared();
                if(d<=best){best=d;shield.parent=arm;}
            }
        }
        mounts.addAll(local);
        for(Mount m:local)if(m.module!=null)collect(m.module,m);
    }
    Mount underCursor(Vector2f cursor){
        if(cursor==null)return null;
        Mount best=null;
        float gap=36f;
        for(Mount m:mounts){
            if(!m.selectable())continue;
            if(m.role==Role.SHIELD && m.parent!=null && m.parent.role==Role.SHIELD)continue;
            Vector2f point=m.position();
            Vector2f offset=Vector2f.sub(cursor,point,null);
            if(m.role==Role.EQUIPMENT && m.weapon!=null && !m.weapon.isDecorative()){
                // A gun and a wrist can share the same pivot. Aim along the exposed barrel.
                Vector2f barrel=Vector2f.sub(m.weapon.getFirePoint(0),point,null);
                float length=barrel.lengthSquared();
                if(length>1f){
                    float t=Math.max(.32f,Math.min(1f,Vector2f.dot(offset,barrel)/length));
                    offset.translate(-t*barrel.x,-t*barrel.y);
                }
            }
            if(m.role==Role.SHIELD && m.parent!=null && m.parent.role==Role.ARM &&
                Vector2f.sub(point,m.parent.position(),null).lengthSquared()<9f){
                Vector2f away=Vector2f.sub(point,m.owner.getLocation(),null);
                if(away.lengthSquared()>1f){
                    away.normalise();away.scale(Math.max(5f,Math.min(12f,m.owner.getCollisionRadius()*.16f)));
                    Vector2f.sub(offset,away,offset);
                }
            }
            float d=offset.lengthSquared();
            if(d<gap || (d==gap && best!=null && m.role.ordinal()<best.role.ordinal())){gap=d;best=m;}
        }
        return best;
    }
    Mount nearest(ShipAPI hull,Vector2f pick){
        String flank="";
        float nearest=Float.POSITIVE_INFINITY;
        for(Mount m:mounts)if(m.owner==hull && m.role==Role.ARM && m.active()){
            float d=Vector2f.sub(m.position(),pick,null).lengthSquared();
            if(d<nearest){flank=m.side;nearest=d;}
        }
        Mount best=null;int priority=Integer.MAX_VALUE;float gap=Float.POSITIVE_INFINITY;
        for(Mount m:mounts){
            if(!m.selectable() || m.owner!=hull)continue;
            if(m.structural() && !flank.isEmpty() && !m.side.isEmpty() && !m.side.equals(flank))continue;
            if(m.parent!=null && m.parent.structural() && m.parent.active())continue;
            int rank=m.role.ordinal();
            float d=Vector2f.sub(m.position(),pick,null).lengthSquared();
            if(rank<priority || rank==priority && d<gap){best=m;priority=rank;gap=d;}
        }
        return best;
    }
    List<Mount> dischargeSurface(Mount grip){
        if(grip.role!=Role.ARM && grip.role!=Role.SHOULDER)return List.of(grip);
        Mount root=grip;
        while(root.parent!=null && (root.parent.role==Role.SHOULDER || root.parent.role==Role.ARM))root=root.parent;
        return subtree(root).stream().filter(m->m.role==Role.ARM || m.role==Role.SHOULDER).toList();
    }

    List<Mount> subtree(Mount root){
        List<Mount> result=new ArrayList<>();
        for(Mount m:mounts)if(m.active()){
            for(Mount p=m;p!=null;p=p.parent)if(p==root){result.add(m);break;}
        }
        return result;
    }
}
