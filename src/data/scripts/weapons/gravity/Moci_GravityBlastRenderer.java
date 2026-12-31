package data.scripts.weapons.gravity;

import com.fs.starfarer.api.combat.BaseCombatLayeredRenderingPlugin;
import com.fs.starfarer.api.combat.BeamAPI;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatEngineLayers;
import com.fs.starfarer.api.combat.CombatEntityAPI;
import com.fs.starfarer.api.combat.FogOfWarAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.api.combat.WeaponAPI;
import data.scripts.weapons.render.Moci_ShaderManager;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GLContext;
import org.lwjgl.util.vector.Vector2f;

import java.awt.Color;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.Iterator;
import java.util.List;

/**
 * 重力冲击的全部画面：舰首通道里的充能光、锥形光束、横在舰首的引力透镜环、命中和船体灼痕，
 * 都由 data/shaders/Moci_gravity_blast 实时绘制。伤害与本类无关。
 *
 * 观感参照机战 V 的原作动画：光束是一道从炮口张开的白热锥体，边缘缠着不停重新劈下的闪电；
 * 点火时舰首立起一圈透镜环，远半边被船体挡住，近半边压在船体上面。
 *
 * 九条射线各自有“可见终点”：变短（被挡住）时立刻跟上，变长时以光束速度向前伸；
 * 命中程度在 0 和 1 之间平滑过渡，终点从“命中截止”连续地变成“未命中消散”。
 */
final class Moci_GravityBlastRenderer extends BaseCombatLayeredRenderingPlugin {
    private static final EnumSet<CombatEngineLayers> LAYERS =
            EnumSet.of(CombatEngineLayers.BELOW_SHIPS_LAYER, CombatEngineLayers.ABOVE_PARTICLES_LOWER);
    private static final String SHADER = "data/shaders/Moci_gravity_blast";

    static final float FRONT_SPEED = 15000f;          // 光束前沿速度，与 weapon_data.csv 的 beam speed 一致
    private static final float HIT_IN = 0.035f;       // 命中亮起的时间常数（秒）
    private static final float HIT_OUT = 0.12f;       // 离开目标后淡去的时间常数（秒）
    private static final float SHIELD_BLEND = 0.05f;  // 护盾/船体样式切换的时间常数（秒）
    private static final float PULSE_TIME = 0.35f;    // 新命中时那一圈冲击的时长（秒）
    // 抚子号的炮口在两根舰首之间的通道根部，往前 156 是舰首尖端：这一段画在船体下面
    private static final float BOW_LENGTH = 160f;
    private static final float MUZZLE_BACK = 120f, MUZZLE_FRONT = 260f, MUZZLE_SIDE = 170f, MUZZLE_SIZE = 260f;
    // 透镜环：圆心在炮口前方 RING_OFFSET 处，点火后在 RING_TIME 秒内从舰首迅速扩散到约 1.2 倍 RING_RADIUS 并消散
    // （着色器里的 LENS_LIFE 与 RING_TIME 一致）
    private static final float RING_OFFSET = 95f, RING_RADIUS = 240f, RING_TIME = 0.5f;
    private static final float IMPACT_SIZE = 150f;
    private static final float[] IMPACT_SCALE = {1f, 0.85f, 0.72f, 0.62f, 0.54f};
    private static final float SCAR_LIFE = 1.1f, SCAR_INTERVAL = 0.05f, SCAR_INSET = 10f;
    private static final int MAX_SCARS = 64;
    // 光束条带在每个位置向两侧各展开几倍半径；着色器在 3.1 倍处已经暗透
    private static final float STRIP_SPREAD = 3.3f, STRIP_PAD = 20f;
    private static final int[] STRIP_STEPS = {64, 128, 256, 512, 1024};
    // 着色器不可用时，让原生射线显示出来（.wpn 里的颜色是全透明的）
    private static final Color FALLBACK_CORE = new Color(191, 217, 255, 160);
    private static final Color FALLBACK_FRINGE = new Color(95, 82, 255, 110);

    private final CombatEngineAPI engine;
    private final WeaponAPI weapon;
    private final ShipAPI ship;
    private final Moci_GravityBlastEffect state;
    private final Moci_GravityStreamRenderer.CollapsePass collapsePass = new Moci_GravityStreamRenderer.CollapsePass();
    private final Moci_GravityCannonLights lights;

    // 射线按偏转角从小到大排序后的槽位，4 是中线。着色器按同样顺序读 uEnds/uHits/uAngles
    static final int RAYS = 9;
    private static final int MIDDLE = RAYS / 2;
    private int[] order;
    private final float[] angle = new float[RAYS];
    private final float[] vis = new float[RAYS];
    private final float[] hitF = new float[RAYS];
    private final float[] shieldF = new float[RAYS];
    private final float[] shieldR = new float[RAYS];
    private final float[] pulse = new float[RAYS];
    private final FloatBuffer endsBuffer = BufferUtils.createFloatBuffer(RAYS);
    private final FloatBuffer hitsBuffer = BufferUtils.createFloatBuffer(RAYS);
    private final FloatBuffer anglesBuffer = BufferUtils.createFloatBuffer(RAYS);
    private final Vector2f origin = new Vector2f();
    private float facing;
    private float pendingDt;
    private boolean raysLive;

    private final List<Scar> scars = new ArrayList<>();
    private float scarTimer;

    private int program = -1;
    private int modeLoc, timeLoc, seedLoc, levelLoc, chargeLoc, pulseLoc, sizeLoc, shieldLoc;
    private int endsLoc, hitsLoc, anglesLoc, frontLoc, tailLoc, sideLoc;
    private float renderRadius = 600f;

    private static final class Scar {
        final CombatEntityAPI target;
        final Vector2f local = new Vector2f();
        final float size, seed;
        float age;

        Scar(CombatEntityAPI target, Vector2f world, float size, float seed) {
            this.target = target;
            this.size = size;
            this.seed = seed;
            Moci_GravityStreamEffect.toLocal(target, world, local);
        }
    }

    Moci_GravityBlastRenderer(CombatEngineAPI engine, WeaponAPI weapon, Moci_GravityBlastEffect state) {
        this.engine = engine;
        this.weapon = weapon;
        this.ship = weapon.getShip();
        this.state = state;
        this.lights = new Moci_GravityCannonLights(engine, ship);
        Arrays.fill(pulse, 1f);
    }

    @Override public EnumSet<CombatEngineLayers> getActiveLayers() { return LAYERS; }
    @Override public float getRenderRadius() { return renderRadius; }
    @Override public boolean isExpired() { return !ship.isAlive() || !engine.isEntityInPlay(ship); }
    @Override public void cleanup() { lights.clear(); }

    /** 光束白色主体的半径，和着色器里的 coneRadius() 一致。 */
    static float coneRadius(float x) {
        float xc = Math.max(x, 0f);
        return 12f + 0.075f * xc + 24f * (1f - (float) Math.exp(-xc / 130f));
    }

    // ------------------------------------------------------------ 每帧状态
    @Override
    public void advance(float amount) {
        if (isExpired()) {
            lights.clear();
            return;
        }
        if (engine.isPaused() || amount <= 0f) return;
        pendingDt += amount;

        Iterator<Scar> it = scars.iterator();
        while (it.hasNext()) {
            Scar scar = it.next();
            scar.age += amount / SCAR_LIFE;
            if (scar.age >= 1f || !engine.isEntityInPlay(scar.target)) it.remove();
        }
        recordScars(amount);

        if (program == 0) showNativeRays();
        updateBounds();
        updateLights();
    }

    /** 船体被光束扫过的地方留下一串逐渐冷却的灼痕，跟随目标移动。 */
    private void recordScars(float amount) {
        List<BeamAPI> beams = weapon.getBeams();
        if (state.beamLevel() < 0.3f || beams == null) {
            scarTimer = 0f;
            return;
        }
        scarTimer -= amount;
        if (scarTimer > 0f) return;
        scarTimer += SCAR_INTERVAL;
        if (scarTimer < 0f) scarTimer = 0f;
        // 九条射线太密，隔一条取一条
        for (int i = 0; i < beams.size(); i += 2) {
            BeamAPI ray = beams.get(i);
            CombatEntityAPI target = ray.getDamageTarget();
            if (!(target instanceof ShipAPI)) continue;
            // 武器和渲染插件都在碰撞之前推进：上一帧的终点才与 getDamageTarget() 对应
            Vector2f end = ray.getRayEndPrevFrame();
            if (Moci_GravityStreamRenderer.touchesShield(target, end)) continue;
            Vector2f from = ray.getFrom();
            float dx = end.x - from.x, dy = end.y - from.y;
            float len = (float) Math.hypot(dx, dy);
            if (len < 1f) continue;
            Vector2f at = new Vector2f(end.x + dx / len * SCAR_INSET, end.y + dy / len * SCAR_INSET);
            if (scars.size() >= MAX_SCARS) scars.remove(0);
            scars.add(new Scar(target, at, 30f + 15f * (float) Math.random(), (float) (Math.random() * 97.0)));
        }
    }

    private void showNativeRays() {
        List<BeamAPI> beams = weapon.getBeams();
        if (beams == null) return;
        for (BeamAPI ray : beams) {
            if (!FALLBACK_CORE.equals(ray.getCoreColor())) ray.setCoreColor(FALLBACK_CORE);
            if (!FALLBACK_FRINGE.equals(ray.getFringeColor())) ray.setFringeColor(FALLBACK_FRINGE);
        }
    }

    private void updateBounds() {
        Vector2f muzzle = weapon.getFirePoint(0);
        float minX = muzzle.x, maxX = muzzle.x, minY = muzzle.y, maxY = muzzle.y;
        if (raysLive) {
            for (int k = 0; k < RAYS; k++) {
                double a = Math.toRadians(facing) + angle[k];
                float ex = origin.x + (float) Math.cos(a) * vis[k], ey = origin.y + (float) Math.sin(a) * vis[k];
                minX = Math.min(minX, ex);
                maxX = Math.max(maxX, ex);
                minY = Math.min(minY, ey);
                maxY = Math.max(maxY, ey);
            }
        }
        for (Moci_GravityCollapse.Burst b : state.collapses()) {
            minX = Math.min(minX, b.point.x);
            maxX = Math.max(maxX, b.point.x);
            minY = Math.min(minY, b.point.y);
            maxY = Math.max(maxY, b.point.y);
        }
        for (Scar scar : scars) {
            Vector2f p = scarPoint(scar);
            minX = Math.min(minX, p.x);
            maxX = Math.max(maxX, p.x);
            minY = Math.min(minY, p.y);
            maxY = Math.max(maxY, p.y);
        }
        entity.getLocation().set((minX + maxX) * 0.5f, (minY + maxY) * 0.5f);
        // 远端的光束包络约为 3.3 倍半径，透镜环和炮口光在近处，取两者的较大值做余量
        float reach = raysLive ? maxVis() : 0f;
        float pad = Math.max(1.6f * RING_RADIUS + RING_OFFSET, STRIP_SPREAD * coneRadius(reach) + STRIP_PAD);
        if (!state.collapses().isEmpty()) pad = Math.max(pad, Moci_GravityCollapse.DRAW_RADIUS);
        renderRadius = 0.5f * (float) Math.hypot(maxX - minX, maxY - minY) + pad;
    }

    private float maxVis() {
        float reach = 0f;
        for (float v : vis) reach = Math.max(reach, v);
        return reach;
    }

    private void updateLights() {
        FogOfWarAPI fog = engine.getFogOfWar(0);
        boolean visible = !ship.isPhased() && (fog == null || fog.isVisible(ship));
        float muzzleLevel = state.isIgnited() ? state.beamLevel() : state.chargeLevel();
        float beamLevel = state.isIgnited() && raysLive ? state.beamLevel() : 0f;
        Vector2f end = null, impact = null;
        float impactLevel = 0f;
        if (beamLevel > 0f) {
            end = rayPoint(MIDDLE, vis[MIDDLE]);
            // 主命中点取离中线最近、正在命中的射线
            for (int off = 0; off <= MIDDLE && impact == null; off++) {
                for (int k : new int[]{MIDDLE - off, MIDDLE + off}) {
                    if (hitF[k] > 0.01f) {
                        impact = rayPoint(k, vis[k]);
                        impactLevel = hitF[k] * beamLevel;
                        break;
                    }
                }
            }
        }
        lights.update(weapon.getFirePoint(0), muzzleLevel, end, beamLevel, impact, impactLevel, visible);
    }

    private Vector2f rayPoint(int k, float distance) {
        double a = Math.toRadians(facing) + angle[k];
        return new Vector2f(origin.x + (float) Math.cos(a) * distance, origin.y + (float) Math.sin(a) * distance);
    }

    /** 渲染之前碰撞已经结算，这里读到的终点和命中目标是本帧的。每帧只在第一次渲染时更新一次。 */
    private void updateRays() {
        float dt = Math.min(pendingDt, 0.1f);
        pendingDt = 0f;
        facing = weapon.getCurrAngle();
        List<BeamAPI> beams = weapon.getBeams();
        if (!state.isIgnited() || beams == null || beams.isEmpty()) {
            origin.set(weapon.getFirePoint(0));
            Arrays.fill(vis, 0f);
            Arrays.fill(hitF, 0f);
            Arrays.fill(pulse, 1f);
            raysLive = false;
            return;
        }
        origin.set(0f, 0f);
        for (BeamAPI ray : beams) Vector2f.add(origin, ray.getFrom(), origin);
        origin.scale(1f / beams.size());
        if (order == null || !raysLive) sortRays(beams.size());
        raysLive = true;

        for (int k = 0; k < RAYS; k++) {
            BeamAPI ray = beams.get(order[k]);
            Vector2f from = ray.getFrom(), to = ray.getTo();
            float length = (float) Math.hypot(to.x - from.x, to.y - from.y);
            vis[k] = length < vis[k] ? length : Math.min(length, vis[k] + FRONT_SPEED * dt);

            CombatEntityAPI target = ray.getDamageTarget();
            float goal = target != null && ray.getBrightness() > 0f ? 1f : 0f;
            if (goal > 0f && hitF[k] < 0.2f) pulse[k] = 0f;
            hitF[k] = approach(hitF[k], goal, dt, goal > hitF[k] ? HIT_IN : HIT_OUT);
            pulse[k] = Math.min(1f, pulse[k] + dt / PULSE_TIME);

            boolean onShield = target != null && Moci_GravityStreamRenderer.touchesShield(target, to);
            if (onShield) shieldR[k] = target.getShield().getRadius();
            if (target != null) shieldF[k] = approach(shieldF[k], onShield ? 1f : 0f, dt, SHIELD_BLEND);
        }
    }

    /** 按 .wpn 里的偏转角排序；射线数不是九条时按比例把槽位映射到排好序的射线上（两端对齐两端）。 */
    private void sortRays(int count) {
        List<Float> offsets = weapon.getSlot().isHardpoint()
                ? weapon.getSpec().getHardpointAngleOffsets() : weapon.getSpec().getTurretAngleOffsets();
        int n = Math.min(count, offsets == null ? 0 : offsets.size());
        Integer[] idx = new Integer[Math.max(n, 1)];
        float[] deg = new float[Math.max(n, 1)];
        for (int i = 0; i < idx.length; i++) {
            idx[i] = i;
            deg[i] = n > 0 ? offsets.get(i) : 0f;
        }
        Arrays.sort(idx, (a, b) -> Float.compare(deg[a], deg[b]));
        order = new int[RAYS];
        for (int k = 0; k < RAYS; k++) {
            int slot = idx[Math.round(k * (idx.length - 1) / (float) (RAYS - 1))];
            order[k] = slot;
            angle[k] = (float) Math.toRadians(deg[slot]);
        }
        // 着色器按角度插值，相邻两条不能重合
        for (int k = 1; k < RAYS; k++) angle[k] = Math.max(angle[k], angle[k - 1] + 1e-4f);
    }

    private static float approach(float value, float goal, float dt, float tau) {
        return value + (goal - value) * (1f - (float) Math.exp(-dt / tau));
    }

    private Vector2f scarPoint(Scar scar) {
        Vector2f out = new Vector2f();
        Moci_GravityStreamEffect.toWorld(scar.target, scar.local, out);
        return out;
    }

    // ------------------------------------------------------------ 着色器
    private boolean shaderReady() {
        if (program < 0) {
            if (!GLContext.getCapabilities().OpenGL20) {
                program = 0;
                return false;
            }
            program = Moci_ShaderManager.getInstance().createShader(SHADER + ".vert", SHADER + ".frag", "Moci_gravity_blast");
            if (program > 0) {
                modeLoc = GL20.glGetUniformLocation(program, "uMode");
                timeLoc = GL20.glGetUniformLocation(program, "uTime");
                seedLoc = GL20.glGetUniformLocation(program, "uSeed");
                levelLoc = GL20.glGetUniformLocation(program, "uLevel");
                chargeLoc = GL20.glGetUniformLocation(program, "uCharge");
                pulseLoc = GL20.glGetUniformLocation(program, "uPulse");
                sizeLoc = GL20.glGetUniformLocation(program, "uSize");
                shieldLoc = GL20.glGetUniformLocation(program, "uShield");
                endsLoc = GL20.glGetUniformLocation(program, "uEnds");
                hitsLoc = GL20.glGetUniformLocation(program, "uHits");
                anglesLoc = GL20.glGetUniformLocation(program, "uAngles");
                frontLoc = GL20.glGetUniformLocation(program, "uFront");
                tailLoc = GL20.glGetUniformLocation(program, "uTail");
                sideLoc = GL20.glGetUniformLocation(program, "uSide");
            }
        }
        return program > 0;
    }

    @Override
    public void render(CombatEngineLayers layer, ViewportAPI viewport) {
        if (isExpired()) return;
        if (pendingDt > 0f) updateRays();
        boolean underHull = layer == CombatEngineLayers.BELOW_SHIPS_LAYER;
        boolean ignited = state.isIgnited();
        float beamLevel = ignited && raysLive ? state.beamLevel() : 0f;
        float muzzleLevel = ignited ? state.beamLevel() : state.chargeLevel();
        boolean ring = ignited && beamLevel > 0f && state.sinceIgnition() < RING_TIME;
        if (muzzleLevel <= 0f && beamLevel <= 0f && scars.isEmpty() && state.collapses().isEmpty()) return;
        float alpha = viewport.getAlphaMult();
        if (alpha <= 0f || !shaderReady()) return;
        float shipAlpha = ship.getAlphaMult() * ship.getExtraAlphaMult() * ship.getExtraAlphaMult2();
        FogOfWarAPI fog = engine.getFogOfWar(0);
        boolean seeShip = (fog == null || fog.isVisible(ship)) && !ship.isPhased();

        int previous = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_CURRENT_BIT | GL11.GL_TRANSFORM_BIT);
        try {
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glDisable(GL11.GL_TEXTURE_2D);
            GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glDisable(GL11.GL_ALPHA_TEST);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
            GL20.glUseProgram(program);
            GL20.glUniform1f(seedLoc, state.seed());
            anglesBuffer.clear();
            anglesBuffer.put(angle).flip();
            GL20.glUniform1(anglesLoc, anglesBuffer);

            if (seeShip && shipAlpha > 0f) {
                GL11.glColor4f(1f, 1f, 1f, alpha * shipAlpha);
                if (underHull && muzzleLevel > 0f) drawMuzzle(muzzleLevel);
                if (beamLevel > 0f) drawCone(underHull, beamLevel);
                if (ring) drawLens(underHull, beamLevel);
            }
            if (underHull) return;
            GL11.glColor4f(1f, 1f, 1f, alpha);
            if (beamLevel > 0f && seeShip) drawImpacts(beamLevel, fog);
            drawScars(fog);
            collapsePass.draw(state.collapses(), fog, program);
        } finally {
            GL20.glUseProgram(previous);
            GL11.glPopAttrib();
        }
    }

    private void drawMuzzle(float muzzleLevel) {
        boolean ignited = state.isIgnited();
        GL20.glUniform1i(modeLoc, 0);
        GL20.glUniform1f(timeLoc, state.shotTime());
        GL20.glUniform1f(chargeLoc, state.chargeLevel());
        GL20.glUniform1f(levelLoc, muzzleLevel);
        GL20.glUniform1f(pulseLoc, ignited ? Math.min(1f, state.sinceIgnition() / 0.25f) : 0f);
        GL20.glUniform1f(sizeLoc, MUZZLE_SIZE);
        Vector2f at = raysLive ? origin : weapon.getFirePoint(0);
        quad(at, weapon.getCurrAngle(), -MUZZLE_BACK, MUZZLE_FRONT, -MUZZLE_SIDE, MUZZLE_SIDE);
    }

    private void drawCone(boolean underHull, float level) {
        float reach = maxVis();
        float far = reach + 40f;
        float first = underHull ? -10f : BOW_LENGTH;
        float last = underHull ? Math.min(BOW_LENGTH, far) : far;
        if (last <= first) return;
        // 收炮时尾部随亮度下降加速离开炮口，残余能量顺着光路流走
        float tail = state.isShuttingDown() ? reach * (float) Math.pow(1f - level, 1.5) : -1f;
        GL20.glUniform1i(modeLoc, 1);
        GL20.glUniform1f(timeLoc, state.shotTime());
        GL20.glUniform1f(levelLoc, level);
        endsBuffer.clear();
        endsBuffer.put(vis).flip();
        hitsBuffer.clear();
        hitsBuffer.put(hitF).flip();
        GL20.glUniform1(endsLoc, endsBuffer);
        GL20.glUniform1(hitsLoc, hitsBuffer);
        GL20.glUniform1f(frontLoc, state.sinceIgnition() * FRONT_SPEED);
        GL20.glUniform1f(tailLoc, tail);
        GL11.glPushMatrix();
        try {
            GL11.glTranslatef(origin.x, origin.y, 0f);
            GL11.glRotatef(facing, 0f, 0f, 1f);
            // 条带宽度跟着锥体张开，远处不必画一大块空矩形
            GL11.glBegin(GL11.GL_TRIANGLE_STRIP);
            stripSection(first);
            for (int x : STRIP_STEPS) {
                if (x > first && x < last) stripSection(x);
            }
            stripSection(last);
            GL11.glEnd();
        } finally {
            GL11.glPopMatrix();
        }
    }

    private static void stripSection(float x) {
        float half = STRIP_SPREAD * coneRadius(x) + STRIP_PAD;
        vertex(x, -half);
        vertex(x, half);
    }

    /** 远半边画在船体下面（被舰首挡住），近半边画在船体上面。 */
    private void drawLens(boolean underHull, float level) {
        GL20.glUniform1i(modeLoc, 3);
        GL20.glUniform1f(pulseLoc, state.sinceIgnition());
        GL20.glUniform1f(levelLoc, level);
        GL20.glUniform1f(sizeLoc, RING_RADIUS);
        GL20.glUniform1f(sideLoc, underHull ? -1f : 1f);
        float half = 1.75f * RING_RADIUS;
        double a = Math.toRadians(facing);
        Vector2f center = new Vector2f(origin.x + (float) Math.cos(a) * RING_OFFSET,
                origin.y + (float) Math.sin(a) * RING_OFFSET);
        // 环是扁椭圆（短轴沿光束，约为半径的 0.28 倍），沿光束方向不必画满
        quad(center, facing, -0.75f * RING_RADIUS, 0.75f * RING_RADIUS, -half, half);
    }

    private void drawImpacts(float level, FogOfWarAPI fog) {
        float reach = maxVis();
        float tail = state.isShuttingDown() ? reach * (float) Math.pow(1f - level, 1.5) : -1f;
        GL20.glUniform1i(modeLoc, 2);
        GL20.glUniform1f(timeLoc, state.shotTime());
        for (int k = 0; k < RAYS; k++) {
            if (hitF[k] <= 0.01f || tail >= vis[k]) continue;
            Vector2f at = rayPoint(k, vis[k]);
            if (fog != null && !fog.isVisible(at)) continue;
            // 中线的溅射最大，越靠两侧越小、越暗，九团叠在一起像一整片
            float scale = IMPACT_SCALE[Math.min(Math.abs(k - MIDDLE), IMPACT_SCALE.length - 1)];
            float size = IMPACT_SIZE * scale * (float) Math.sqrt(level);
            GL20.glUniform1f(levelLoc, hitF[k] * Math.min(1f, level * 1.5f) * (0.45f + 0.55f * scale) * 0.7f);
            GL20.glUniform1f(pulseLoc, pulse[k]);
            GL20.glUniform1f(sizeLoc, size);
            GL20.glUniform1f(shieldLoc, shieldF[k]);
            GL20.glUniform1f(frontLoc, shieldR[k]);
            float half = 1.6f * size;
            quad(at, facing + (float) Math.toDegrees(angle[k]), -half, half, -half, half);
        }
    }

    private void drawScars(FogOfWarAPI fog) {
        if (scars.isEmpty()) return;
        GL20.glUniform1i(modeLoc, 5);
        for (Scar scar : scars) {
            Vector2f at = scarPoint(scar);
            if (fog != null && !fog.isVisible(at)) continue;
            GL20.glUniform1f(pulseLoc, scar.age);
            GL20.glUniform1f(sizeLoc, scar.size);
            GL20.glUniform1f(seedLoc, scar.seed);
            float half = 1.6f * scar.size;
            quad(at, scar.target.getFacing(), -half, half, -half, half);
        }
        GL20.glUniform1f(seedLoc, state.seed());
    }

    /** 以 origin 为原点、朝 angle 方向的矩形；纹理坐标就是局部世界坐标。 */
    private static void quad(Vector2f origin, float angle, float x0, float x1, float y0, float y1) {
        GL11.glPushMatrix();
        try {
            GL11.glTranslatef(origin.x, origin.y, 0f);
            GL11.glRotatef(angle, 0f, 0f, 1f);
            GL11.glBegin(GL11.GL_QUADS);
            vertex(x0, y0);
            vertex(x1, y0);
            vertex(x1, y1);
            vertex(x0, y1);
            GL11.glEnd();
        } finally {
            GL11.glPopMatrix();
        }
    }

    private static void vertex(float x, float y) {
        GL11.glTexCoord2f(x, y);
        GL11.glVertex2f(x, y);
    }
}
