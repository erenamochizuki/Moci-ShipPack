package mechcore.camera;
import java.util.*;
import jdk.internal.org.objectweb.asm.*;
import jdk.internal.org.objectweb.asm.tree.*;
import static jdk.internal.org.objectweb.asm.Opcodes.*;

/** Build-time adapter for this exact game release. Abort if any audited call site changes. */
final class CameraHooks {
    static final String HOOK="mechcore/camera/CenteredCamera", VEC="Lorg/lwjgl/util/vector/Vector2f;";
    static final String STATE="com/fs/starfarer/combat/CombatState", ENGINE="com/fs/starfarer/combat/CombatEngine";
    static MethodInsnNode hook(String name,String desc){return new MethodInsnNode(INVOKESTATIC,HOOK,name,desc,false);}
    static void refresh(MethodNode m, AbstractInsnNode at) {
        InsnList l=new InsnList(); l.add(new VarInsnNode(ALOAD,0)); l.add(hook("refresh","(L"+STATE+";)V"));
        m.instructions.insertBefore(at,l);
    }
    static void redirect(MethodNode m,MethodInsnNode at,String name,String desc) {
        m.instructions.set(at,hook(name,desc));
    }
    static void check(int got,int want,String site) {
        if(got!=want) throw new IllegalStateException(site+" expected "+want+", found "+got);
    }

    // Keep the game's input map and native turn controller, including alternate key bindings.
    // Only the final mouse-turn predicate changes; the earlier predicate also remaps strafe keys.
    private static void installPilotTurnGate(MethodNode m, MethodInsnNode turn) {
        FieldInsnNode finalGate = null;
        int manualKeys = 0;
        for (var n : m.instructions.toArray()) {
            if (n == turn) break;
            if (!(n instanceof FieldInsnNode f)) continue;
            if (f.getOpcode() == GETFIELD && f.owner.equals(STATE) && f.name.equals("strafeAutoturnOn")) {
                finalGate = f;
            }
            // The two native enum constants are TURN_LEFT and TURN_RIGHT in 0.98a-RC8.
            if (f.getOpcode() == GETSTATIC && f.owner.equals("com/fs/starfarer/combat/entities/Ship$oo")
                    && (f.name.equals("for") || f.name.equals("return"))) {
                m.instructions.insert(f, hook("manualYawRequested", "()V"));
                manualKeys++;
            }
        }
        check(manualKeys, 2, "manual turn commands");
        if (finalGate == null || finalGate.getNext().getOpcode() != IFEQ)
            throw new IllegalStateException("Missing mouse turn gate");
        m.instructions.insert(finalGate, hook("useMouseYaw", "(Z)Z"));
    }

    // Adapt only offscreen world buffers; pixel-space passes have their own projection.
    static void shaderCoordinates(ClassNode c) {
        int ortho=0, points=0, normals=0, arcs=0, directions=0;
        boolean light=c.name.equals("org/dark/shaders/light/LightShader");
        String vec3="Lorg/lwjgl/util/vector/Vector3f;";
        for(MethodNode m:c.methods) {
            if(!light && m.name.equals("transformWorldToScreen") && m.desc.equals("("+VEC+")"+VEC)){
                InsnList setup=new InsnList();
                setup.add(new VarInsnNode(ALOAD,0));
                setup.add(hook("shaderWorldPoint","("+VEC+")"+VEC));
                setup.add(new VarInsnNode(ASTORE,0));
                m.instructions.insert(setup);points++;
            }
            for(var n:m.instructions.toArray()){
                if(!(n instanceof MethodInsnNode call))continue;
                if((m.name.equals("renderForeground") || m.name.equals("drawNormalMaps") || m.name.equals("drawSurfaceMaps"))
                        && call.owner.equals("org/lwjgl/opengl/GL11") && call.name.equals("glOrtho")){
                    redirect(m,call,"shaderOrtho",call.desc);ortho++;
                }else if(m.name.equals("drawNormalMaps") && call.owner.equals("org/lwjgl/opengl/GL20") && call.name.equals("glUniform4f")){
                    redirect(m,call,"normalUniform",call.desc);normals++;
                }else if(m.name.equals("drawLights") && call.owner.equals("org/dark/shaders/light/LightAPI")){
                    if(call.name.equals("getArcStart") || call.name.equals("getArcEnd")){
                        m.instructions.insert(call,hook("shaderAngle","(F)F"));arcs++;
                    }else if(call.name.equals("getDirection")){
                        m.instructions.insert(call,hook("shaderDirection","("+vec3+")"+vec3));directions++;
                    }
                }
            }
        }
        check(ortho,light?2:1,"map projections");check(points,light?0:1,"light origins");
        check(normals,light?10:0,"normal directions");check(arcs,light?2:0,"light arcs");
        check(directions,light?3:0,"directional light axes");
    }

    static byte[] apply(byte[] original) {
        ClassNode c=new ClassNode();new ClassReader(original).accept(c,0);
        int orthos=0,mice=0,turns=0,world=0,other=0,centers=0;
        for(MethodNode m:c.methods){
            if(c.name.equals("com/fs/starfarer/renderers/A/null") && m.desc.equals("(FF"+VEC+"Z"+VEC+")V")){
                // Keep the stock offscreen direction pointer and balanced GL/profiler cleanup.
                AbstractInsnNode draw=null,cleanup=null;
                for(var node:m.instructions.toArray())if(node instanceof MethodInsnNode gl && gl.owner.equals("org/lwjgl/opengl/GL11")){
                    if(gl.name.equals("glScalef"))draw=node.getPrevious().getPrevious().getPrevious();
                    if(gl.name.equals("glPopMatrix"))cleanup=node;
                }
                if(draw==null || cleanup==null)throw new IllegalStateException("reticle layout");
                while(draw.getPrevious()!=null && !(draw.getPrevious() instanceof LabelNode))draw=draw.getPrevious();
                while(draw.getOpcode()<0)draw=draw.getNext();
                AbstractInsnNode label=cleanup.getPrevious();
                while(label!=null && !(label instanceof LabelNode))label=label.getPrevious();
                if(label==null)throw new IllegalStateException("reticle cleanup");
                InsnList test=new InsnList();
                test.add(new VarInsnNode(ALOAD,0));
                test.add(new MethodInsnNode(INVOKEVIRTUAL,c.name,"int","()Lcom/fs/starfarer/combat/entities/Ship;",false));
                test.add(new VarInsnNode(ILOAD,4));
                test.add(hook("hideOffscreenDetail","(Lcom/fs/starfarer/api/combat/ShipAPI;Z)Z"));
                test.add(new JumpInsnNode(IFNE,(LabelNode)label));
                m.instructions.insertBefore(draw,test);other++;
            }
            boolean usesMouse=false;
            for(var n:m.instructions.toArray())
                if(n instanceof MethodInsnNode call && call.name.equals("convertScreenXToWorldX")) usesMouse=true;
            if(c.name.equals(STATE) && usesMouse && !m.name.equals("traverse")) refresh(m,m.instructions.getFirst());
            for(var n:m.instructions.toArray()){
                if(c.name.equals(STATE) && m.name.equals("traverse") && n.getOpcode()==ARETURN)
                    m.instructions.insertBefore(n,hook("leave","()V"));
                if(c.name.equals(STATE) && m.name.equals("traverse") && centers==0
                        && n instanceof FieldInsnNode field && field.name.equals("llxBG") && n.getOpcode()==PUTFIELD){
                    var local=n;
                    while(!(local instanceof VarInsnNode v && v.getOpcode()==ALOAD && v.var==22))local=local.getPrevious();
                    refresh(m,local);m.instructions.insertBefore(local,new VarInsnNode(ALOAD,22));
                    m.instructions.insertBefore(local,hook("center","("+VEC+")V"));centers++;
                }
                if(c.name.equals("com/fs/starfarer/combat/CombatViewport") && m.name.equals("isNearViewport") && n==m.instructions.getFirst()){
                    InsnList l=new InsnList();l.add(new VarInsnNode(ALOAD,0));l.add(new VarInsnNode(ALOAD,1));
                    l.add(hook("cullPoint","(Lcom/fs/starfarer/api/combat/ViewportAPI;"+VEC+")"+VEC));l.add(new VarInsnNode(ASTORE,1));
                    m.instructions.insertBefore(n,l);other++;
                }
                if(!(n instanceof MethodInsnNode call))continue;
                if(c.name.startsWith("com/fs/starfarer/title/") && c.name.endsWith("$Oo")
                        && call.owner.equals("org/lwjgl/input/Keyboard") && call.name.equals("isKeyDown")){
                    // Filter only the keyboard binding for the stock strafe modifier. Its
                    // secondary binding, mouse bindings, menus and other ships stay native.
                    String actionOwner = c.name.substring(0,c.name.length()-3)+"$oo";
                    String desc = "L"+actionOwner+";";
                    FieldNode action = c.fields.stream().filter(f -> f.desc.equals(desc)).findFirst().orElseThrow();
                    InsnList argsForKey = new InsnList();
                    argsForKey.add(new VarInsnNode(ALOAD,0));
                    argsForKey.add(new FieldInsnNode(GETFIELD,c.name,action.name,desc));
                    argsForKey.add(new FieldInsnNode(GETSTATIC,actionOwner,"private.super",desc));
                    m.instructions.insertBefore(n,argsForKey);
                    redirect(m,call,"steeringKey","(ILjava/lang/Object;Ljava/lang/Object;)Z");
                    other++;
                    continue;
                }
                if(c.name.equals(STATE)){
                    if(m.name.equals("traverse") && call.owner.equals("com/fs/graphics/util/B") && call.desc.equals("(FFFFF)V")){
                        refresh(m,n);m.instructions.insertBefore(n,new InsnNode(orthos++==0?ICONST_1:ICONST_0));
                        redirect(m,call,"projection","(FFFFFZ)V");
                    }else if(usesMouse && call.owner.equals("com/fs/starfarer/util/A/C") && (call.name.equals("getMouseX")||call.name.equals("getMouseY"))){
                        if(m.name.equals("traverse") && call.name.endsWith("X")) refresh(m,n);
                        m.instructions.insertBefore(n,new MethodInsnNode(INVOKESTATIC,call.owner,"getMouseX","()I",false));
                        m.instructions.insertBefore(n,new MethodInsnNode(INVOKESTATIC,call.owner,"getMouseY","()I",false));
                        redirect(m,call,call.name.endsWith("X")?"mouseX":"mouseY","(II)I");mice++;
                    }else if(call.owner.equals(ENGINE)&&call.name.equals("render")&&call.desc.equals("(Z)V")){
                        redirect(m,call,"render","(L"+ENGINE+";Z)V");world++;
                    }else if(call.owner.equals("com/fs/starfarer/combat/ai/OO0O") && call.desc.equals("(Lcom/fs/starfarer/combat/ai/o0oO;"+VEC+")Z") && n.getPrevious() instanceof MethodInsnNode prev && prev.name.equals("getMouseTarget")){
                        installPilotTurnGate(m,call);
                        m.instructions.insertBefore(n,hook("turnTarget","("+VEC+")"+VEC));turns++;
                    }
                } else if(c.name.equals("host/runtime/TargetLockHud") && m.name.equals("render")
                        && call.owner.equals("host/runtime/TargetLockHudLayout$Card") && (call.name.equals("x") || call.name.equals("y"))){
                    InsnList pos=new InsnList();
                    pos.add(new VarInsnNode(ALOAD,19)); // target from the current card
                    pos.add(new VarInsnNode(ILOAD,7)); // visible lock count
                    for(String dimension:new String[]{"width","height"}){
                        pos.add(new VarInsnNode(ALOAD,18));
                        pos.add(new MethodInsnNode(INVOKEVIRTUAL,call.owner,dimension,"()F",false));
                    }
                    pos.add(new InsnNode(call.name.equals("x")?ICONST_1:ICONST_0));
                    pos.add(hook("cardPosition","(FLcom/fs/starfarer/api/combat/ShipAPI;IFFZ)F"));
                    m.instructions.insert(n,pos);
                    other++;
                } else if ((c.name.equals("com/fs/starfarer/class/C/OOoO") || c.name.equals("com/fs/starfarer/class/C/oOoO"))
                        && m.desc.equals("()"+VEC) && call.owner.equals("org/lwjgl/util/vector/Vector2f")
                        && call.name.equals("<init>") && n.getPrevious() instanceof MethodInsnNode source
                        && source.owner.equals(c.name) && source.desc.equals("()"+VEC)
                        && n.getNext() instanceof FieldInsnNode field && field.getOpcode()==PUTFIELD) {
                    // Rotate the UI's private copy before native edge clipping, direction arrows and distance labels.
                    InsnList position=new InsnList();
                    position.add(new InsnNode(DUP));
                    position.add(hook("reticle","("+VEC+")V"));
                    m.instructions.insert(n,position);
                    other++;
                } else if(c.name.equals("com/fs/starfarer/renderers/A/null") && m.desc.equals("(FF"+VEC+"Z"+VEC+")V") && call.name.equals("<init>") && n.getNext() instanceof VarInsnNode v && v.getOpcode()==ASTORE && v.var==8){
                    m.instructions.insertBefore(v,new InsnNode(DUP));m.instructions.insertBefore(v,hook("reticle","("+VEC+")V"));other++;
                } else if(c.name.equals("com/fs/starfarer/renderers/A/null") && m.desc.equals("(FF"+VEC+"Z"+VEC+")V")
                        && call.owner.equals(c.name) && call.desc.equals("("+VEC+"FF)Z")){
                    InsnList pin=new InsnList();
                    pin.add(new VarInsnNode(ALOAD,8));
                    pin.add(new VarInsnNode(ALOAD,11));
                    pin.add(hook("pinVisibleReticle","(Z"+VEC+VEC+")Z"));
                    m.instructions.insert(n,pin);other++;
                } else if(c.name.equals("com/fs/starfarer/renderers/O00O") && m.name.equals("o00000") && m.desc.equals("(F)V") && call.name.equals("oO0000") && call.desc.equals("(FF)V")){
                    m.instructions.insertBefore(n,new InsnNode(DUP2));
                    m.instructions.insertBefore(n,hook("labelStart","(FF)V"));
                    m.instructions.insert(n,hook("labelEnd","()V"));other++;
                }
            }
        }
        if(c.name.startsWith("org/dark/shaders/"))shaderCoordinates(c);
        else if(c.name.equals(STATE)){check(orthos,4,"projection");check(mice,8,"mouse");check(turns,1,"turn");check(world,1,"render");check(centers,1,"center");}
        else check(other,c.name.equals("com/fs/starfarer/renderers/A/null")?3:(c.name.equals("com/fs/starfarer/renderers/O00O") || c.name.equals("host/runtime/TargetLockHud"))?2:1,c.name);
        ClassWriter writer=new ClassWriter(ClassWriter.COMPUTE_MAXS);c.accept(writer);
        return writer.toByteArray();
    }
}
