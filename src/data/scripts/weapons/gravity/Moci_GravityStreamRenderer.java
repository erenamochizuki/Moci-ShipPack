package data.scripts.weapons.gravity;

import com.fs.starfarer.api.combat.BaseCombatLayeredRenderingPlugin;
import com.fs.starfarer.api.combat.BeamAPI;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatEngineLayers;
import com.fs.starfarer.api.combat.CombatEntityAPI;
import com.fs.starfarer.api.combat.FogOfWarAPI;
import com.fs.starfarer.api.combat.ShieldAPI;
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
import java.util.EnumSet;
import java.util.Iterator;
import java.util.List;

/**
 * 引力奔流的全部画面：炮口奇点、光束、命中、点火冲击环、收炮坍缩和船体灼痕，
 * 都由 data/shaders/Moci_gravity_stream 实时绘制。伤害与本类无关。
 *
 * 光束终点的处理是这把炮观感的关键：
 * - 五条射线各自有“可见终点”。射线变短（被挡住）时立刻跟上，变长（目标被毁或移开）时
 *   以光束速度向前伸，不会一帧跳到射程尽头。
 * - 命中程度在 0 和 1 之间平滑过渡：命中时很快亮起，离开目标后慢慢淡去，
 *   终点的样子从“命中截止”连续地变成“未命中消散”，没有突变。
 */
final class Moci_GravityStreamRenderer extends BaseCombatLayeredRenderingPlugin {
    private static final EnumSet<CombatEngineLayers> LAYERS =
            EnumSet.of(CombatEngineLayers.BELOW_SHIPS_LAYER, CombatEngineLayers.ABOVE_PARTICLES_LOWER);
    private static final String SHADER = "data/shaders/Moci_gravity_stream";

    static final float FRONT_SPEED = 9000f;          // 光束前沿速度，与 .wpn 的 beam speed 一致
    private static final float HIT_IN = 0.035f;       // 命中亮起的时间常数（秒）
    private static final float HIT_OUT = 0.12f;       // 离开目标后淡去的时间常数（秒）
    private static final float SHIELD_BLEND = 0.05f;  // 护盾/船体样式切换的时间常数（秒）
    private static final float PULSE_TIME = 0.35f;    // 新命中时那一圈冲击的时长（秒）
    private static final float BOW_LENGTH = 160f;     // 炮口到舰首尖端的距离：这一段画在船体下面
    private static final float BODY_HALF = 300f;      // 光束条带的半高，着色器在边界前已经暗透
    private static final float MUZZLE_HALF = 240f;
    private static final float IGNITION_HALF = 380f, IGNITION_TIME = 0.6f;
    private static final float IMPACT_SIZE = 125f;
    private static final float SCAR_LIFE = 1.1f, SCAR_INTERVAL = 0.05f, SCAR_INSET = 10f;
    private static final int MAX_SCARS = 64;
    // 着色器不可用时，让原生射线显示出来（.wpn 里的颜色是全透明的）
    private static final Color FALLBACK_CORE = new Color(191, 217, 255, 210);
    private static final Color FALLBACK_FRINGE = new Color(95, 82, 255, 170);

    private final CombatEngineAPI engine;
    private final WeaponAPI weapon;
    private final ShipAPI ship;
    private final Moci_GravityStreamEffect state;
    private final CollapsePass collapsePass = new CollapsePass();
    private final Moci_GravityCannonLights lights;

    // 射线按横向位置从右到左排序后的槽位，2 是中线。着色器按同样顺序读 uEnds/uHits
    static final int LANES = 5;
    private static final int MIDDLE = LANES / 2;
    private int[] order;
    private final float[] lateral = new float[LANES];
    private final float[] vis = new float[LANES];
    private final float[] hitF = new float[LANES];
    private final float[] shieldF = new float[LANES];
    private final float[] shieldR = new float[LANES];
    private final float[] pulse = {1f, 1f, 1f, 1f, 1f};
    private final FloatBuffer endsBuffer = BufferUtils.createFloatBuffer(LANES);
    private final FloatBuffer hitsBuffer = BufferUtils.createFloatBuffer(LANES);
    private final Vector2f center = new Vector2f();
    private float dirX = 1f, dirY = 0f, facing;
    private float pendingDt;
    private boolean lanesLive;

    private final List<Scar> scars = new ArrayList<>();
    private float scarTimer;

    private int program = -1;
    private int modeLoc, timeLoc, seedLoc, levelLoc, chargeLoc, pulseLoc, sizeLoc, shieldLoc;
    private int endsLoc, hitsLoc, laneLoc, frontLoc, tailLoc;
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

    Moci_GravityStreamRenderer(CombatEngineAPI engine, WeaponAPI weapon, Moci_GravityStreamEffect state) {
        this.engine = engine;
        this.weapon = weapon;
        this.ship = weapon.getShip();
        this.state = state;
        this.lights = new Moci_GravityCannonLights(engine, ship);
    }

    @Override public EnumSet<CombatEngineLayers> getActiveLayers() { return LAYERS; }
    @Override public float getRenderRadius() { return renderRadius; }
    @Override public boolean isExpired() { return !ship.isAlive() || !engine.isEntityInPlay(ship); }
    @Override public void cleanup() { lights.clear(); }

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
        double angle = Math.toRadians(weapon.getCurrAngle());
        float fx = (float) Math.cos(angle), fy = (float) Math.sin(angle);
        for (BeamAPI ray : beams) {
            CombatEntityAPI target = ray.getDamageTarget();
            if (!(target instanceof ShipAPI)) continue;
            // 武器和渲染插件都在碰撞之前推进：上一帧的终点才与 getDamageTarget() 对应
            Vector2f end = ray.getRayEndPrevFrame();
            if (touchesShield(target, end)) continue;
            Vector2f at = new Vector2f(end.x + fx * SCAR_INSET, end.y + fy * SCAR_INSET);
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
        Vector2f muzzle = Moci_GravityStreamEffect.muzzleCenter(weapon);
        float reach = lanesLive ? maxVis() : 0f;
        float minX = muzzle.x, maxX = muzzle.x, minY = muzzle.y, maxY = muzzle.y;
        if (reach > 0f) {
            float ex = center.x + dirX * reach, ey = center.y + dirY * reach;
            minX = Math.min(minX, ex);
            maxX = Math.max(maxX, ex);
            minY = Math.min(minY, ey);
            maxY = Math.max(maxY, ey);
        }
        for (Moci_GravityCollapse.Burst c : state.collapses()) {
            minX = Math.min(minX, c.point.x);
            maxX = Math.max(maxX, c.point.x);
            minY = Math.min(minY, c.point.y);
            maxY = Math.max(maxY, c.point.y);
        }
        for (Scar scar : scars) {
            Vector2f p = scarPoint(scar);
            minX = Math.min(minX, p.x);
            maxX = Math.max(maxX, p.x);
            minY = Math.min(minY, p.y);
            maxY = Math.max(maxY, p.y);
        }
        entity.getLocation().set((minX + maxX) * 0.5f, (minY + maxY) * 0.5f);
        float pad = IGNITION_HALF + 50f;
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
        float beamLevel = state.isIgnited() && lanesLive ? state.beamLevel() : 0f;
        Vector2f end = null, impact = null;
        float impactLevel = 0f;
        if (beamLevel > 0f) {
            end = new Vector2f(center.x + dirX * vis[MIDDLE], center.y + dirY * vis[MIDDLE]);
            if (hitF[MIDDLE] > 0.01f) {
                impact = end;
                impactLevel = hitF[MIDDLE] * beamLevel;
            }
        }
        lights.update(Moci_GravityStreamEffect.muzzleCenter(weapon), muzzleLevel, end, beamLevel, impact, impactLevel, visible);
    }

    /** 渲染之前碰撞已经结算，这里读到的终点和命中目标是本帧的。每帧只在第一次渲染时更新一次。 */
    private void updateLanes() {
        float dt = Math.min(pendingDt, 0.1f);
        pendingDt = 0f;
        facing = weapon.getCurrAngle();
        double angle = Math.toRadians(facing);
        dirX = (float) Math.cos(angle);
        dirY = (float) Math.sin(angle);
        List<BeamAPI> beams = weapon.getBeams();
        if (!state.isIgnited() || beams == null || beams.isEmpty()) {
            center.set(Moci_GravityStreamEffect.muzzleCenter(weapon));
            for (int k = 0; k < LANES; k++) {
                vis[k] = 0f;
                hitF[k] = 0f;
                pulse[k] = 1f;
            }
            lanesLive = false;
            return;
        }
        center.set(0f, 0f);
        for (BeamAPI ray : beams) Vector2f.add(center, ray.getFrom(), center);
        center.scale(1f / beams.size());
        if (order == null || !lanesLive) sortLanes(beams);
        lanesLive = true;

        for (int k = 0; k < LANES; k++) {
            BeamAPI ray = beams.get(order[k]);
            Vector2f from = ray.getFrom(), to = ray.getTo();
            lateral[k] = (from.x - center.x) * -dirY + (from.y - center.y) * dirX;
            float along = Math.max(0f, (to.x - center.x) * dirX + (to.y - center.y) * dirY);
            vis[k] = along < vis[k] ? along : Math.min(along, vis[k] + FRONT_SPEED * dt);

            CombatEntityAPI target = ray.getDamageTarget();
            float goal = target != null && ray.getBrightness() > 0f ? 1f : 0f;
            if (goal > 0f && hitF[k] < 0.2f) pulse[k] = 0f;
            hitF[k] = approach(hitF[k], goal, dt, goal > hitF[k] ? HIT_IN : HIT_OUT);
            pulse[k] = Math.min(1f, pulse[k] + dt / PULSE_TIME);

            boolean onShield = target != null && touchesShield(target, to);
            if (onShield) shieldR[k] = target.getShield().getRadius();
            if (target != null) shieldF[k] = approach(shieldF[k], onShield ? 1f : 0f, dt, SHIELD_BLEND);
        }
    }

    private void sortLanes(List<BeamAPI> beams) {
        int n = beams.size();
        Integer[] idx = new Integer[n];
        final float[] lat = new float[n];
        for (int i = 0; i < n; i++) {
            idx[i] = i;
            Vector2f from = beams.get(i).getFrom();
            lat[i] = (from.x - center.x) * -dirY + (from.y - center.y) * dirX;
        }
        java.util.Arrays.sort(idx, (a, b) -> Float.compare(lat[a], lat[b]));
        // 正常是五条；条数不同时按比例把槽位映射到排好序的射线上（两端对齐两端）
        order = new int[LANES];
        for (int k = 0; k < LANES; k++) order[k] = idx[Math.round(k * (n - 1) / (float) (LANES - 1))];
    }

    private static float approach(float value, float goal, float dt, float tau) {
        return value + (goal - value) * (1f - (float) Math.exp(-dt / tau));
    }

    static boolean touchesShield(CombatEntityAPI target, Vector2f point) {
        ShieldAPI shield = target.getShield();
        if (shield == null || !shield.isOn() || !shield.isWithinArc(point)) return false;
        float dx = point.x - shield.getLocation().x, dy = point.y - shield.getLocation().y;
        return Math.abs(Math.hypot(dx, dy) - shield.getRadius()) <= 12f;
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
            program = streamShader();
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
                laneLoc = GL20.glGetUniformLocation(program, "uLane");
                frontLoc = GL20.glGetUniformLocation(program, "uFront");
                tailLoc = GL20.glGetUniformLocation(program, "uTail");
            }
        }
        return program > 0;
    }

    @Override
    public void render(CombatEngineLayers layer, ViewportAPI viewport) {
        if (isExpired()) return;
        if (pendingDt > 0f) updateLanes();
        boolean underHull = layer == CombatEngineLayers.BELOW_SHIPS_LAYER;
        boolean ignited = state.isIgnited();
        float beamLevel = ignited && lanesLive ? state.beamLevel() : 0f;
        float muzzleLevel = ignited ? state.beamLevel() : state.chargeLevel();
        boolean anything = muzzleLevel > 0f || beamLevel > 0f || !state.collapses().isEmpty() || !scars.isEmpty()
                || (ignited && state.sinceIgnition() < IGNITION_TIME);
        if (!anything) return;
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
            GL20.glUniform1f(laneLoc, Math.max(1f, (lateral[LANES - 1] - lateral[0]) / (LANES - 1)));

            if (seeShip && shipAlpha > 0f) {
                GL11.glColor4f(1f, 1f, 1f, alpha * shipAlpha);
                if (underHull && muzzleLevel > 0f) drawMuzzle(muzzleLevel);
                if (beamLevel > 0f) drawBody(underHull, beamLevel);
                if (!underHull && ignited && state.sinceIgnition() < IGNITION_TIME) drawIgnition();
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
        GL20.glUniform1f(pulseLoc, ignited ? Math.min(1f, state.sinceIgnition() / 0.35f) : 0f);
        GL20.glUniform1f(sizeLoc, MUZZLE_HALF);
        Vector2f at = lanesLive ? center : Moci_GravityStreamEffect.muzzleCenter(weapon);
        quad(at, weapon.getCurrAngle(), -MUZZLE_HALF, MUZZLE_HALF, -MUZZLE_HALF, MUZZLE_HALF);
    }

    private void drawBody(boolean underHull, float level) {
        float reach = maxVis();
        float far = reach + 40f;
        float first = underHull ? -10f : BOW_LENGTH;
        float last = underHull ? Math.min(BOW_LENGTH, far) : far;
        if (last <= first) return;
        // 收炮时尾部随亮度下降加速离开炮口，残余能量顺着光路流走
        float tail = state.isShuttingDown() ? reach * (float) Math.pow(1f - level, 1.5) : -1f;
        float front = state.sinceIgnition() * FRONT_SPEED;
        GL20.glUniform1i(modeLoc, 1);
        GL20.glUniform1f(timeLoc, state.shotTime());
        GL20.glUniform1f(levelLoc, level);
        GL20.glUniform1f(sizeLoc, BODY_HALF);
        endsBuffer.clear();
        endsBuffer.put(vis).flip();
        hitsBuffer.clear();
        hitsBuffer.put(hitF).flip();
        GL20.glUniform1(endsLoc, endsBuffer);
        GL20.glUniform1(hitsLoc, hitsBuffer);
        GL20.glUniform1f(frontLoc, front);
        GL20.glUniform1f(tailLoc, tail);
        quad(center, facing, first, last, -BODY_HALF, BODY_HALF);
    }

    private void drawIgnition() {
        GL20.glUniform1i(modeLoc, 3);
        GL20.glUniform1f(pulseLoc, state.sinceIgnition() / IGNITION_TIME);
        GL20.glUniform1f(sizeLoc, IGNITION_HALF);
        quad(center, facing, -IGNITION_HALF, IGNITION_HALF, -IGNITION_HALF, IGNITION_HALF);
    }

    private void drawImpacts(float level, FogOfWarAPI fog) {
        float reach = maxVis();
        float tail = state.isShuttingDown() ? reach * (float) Math.pow(1f - level, 1.5) : -1f;
        GL20.glUniform1i(modeLoc, 2);
        GL20.glUniform1f(timeLoc, state.shotTime());
        Vector2f at = new Vector2f();
        for (int k = 0; k < LANES; k++) {
            if (hitF[k] <= 0.01f || tail >= vis[k]) continue;
            at.set(center.x + dirX * vis[k] - dirY * lateral[k], center.y + dirY * vis[k] + dirX * lateral[k]);
            if (fog != null && !fog.isVisible(at)) continue;
            // 中线的溅射最大，越靠两侧越小、越暗，五团叠在一起像一整片
            int offCenter = Math.abs(k - MIDDLE);
            float scale = offCenter == 0 ? 1f : offCenter == 1 ? 0.8f : 0.65f;
            float size = IMPACT_SIZE * scale * (float) Math.sqrt(level);
            GL20.glUniform1f(levelLoc, hitF[k] * Math.min(1f, level * 1.5f) * (0.55f + 0.45f * scale));
            GL20.glUniform1f(pulseLoc, pulse[k]);
            GL20.glUniform1f(sizeLoc, size);
            GL20.glUniform1f(shieldLoc, shieldF[k]);
            GL20.glUniform1f(frontLoc, shieldR[k]);
            float half = 1.6f * size;
            quad(at, facing, -half, half, -half, half);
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

    private static int streamShader() {
        return Moci_ShaderManager.getInstance().createShader(SHADER + ".vert", SHADER + ".frag", "Moci_gravity_stream");
    }

    /** 两种主炮共用引力奔流的第 4 个绘制模式。放在各自上层绘制的最后，由调用者恢复 GL 状态。 */
    static final class CollapsePass {
        private int shader = -1;
        private int mode, pulse, size, seed;

        void draw(List<Moci_GravityCollapse.Burst> bursts, FogOfWarAPI fog, int boundProgram) {
            if (bursts.isEmpty()) return;
            if (shader < 0) {
                shader = streamShader();
                if (shader > 0) {
                    mode = GL20.glGetUniformLocation(shader, "uMode");
                    pulse = GL20.glGetUniformLocation(shader, "uPulse");
                    size = GL20.glGetUniformLocation(shader, "uSize");
                    seed = GL20.glGetUniformLocation(shader, "uSeed");
                }
            }
            if (shader <= 0) return;
            if (shader != boundProgram) GL20.glUseProgram(shader);
            GL20.glUniform1i(mode, 4);
            for (Moci_GravityCollapse.Burst b : bursts) {
                if (fog != null && !fog.isVisible(b.point)) continue;
                GL20.glUniform1f(pulse, b.pulse());
                GL20.glUniform1f(size, b.radius);
                GL20.glUniform1f(seed, b.seed);
                float half = Moci_GravityCollapse.DRAW_RADIUS;
                quad(b.point, 0f, -half, half, -half, half);
            }
        }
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
