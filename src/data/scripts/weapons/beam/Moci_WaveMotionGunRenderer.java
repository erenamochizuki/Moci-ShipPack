package data.scripts.weapons.beam;

import com.fs.starfarer.api.combat.BaseCombatLayeredRenderingPlugin;
import com.fs.starfarer.api.combat.BeamAPI;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatEngineLayers;
import com.fs.starfarer.api.combat.FogOfWarAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.api.combat.WeaponAPI;
import data.scripts.weapons.gravity.Moci_GravityCannonLights;
import data.scripts.weapons.render.Moci_ShaderManager;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GLContext;
import org.lwjgl.util.vector.Vector2f;

import java.awt.Color;
import java.util.EnumSet;
import java.util.List;

/**
 * 波动炮的全部画面，由 data/shaders/Moci_wave_motion_gun 实时绘制，参照机战 V 原作动画：
 * 充能时舰首前方的空间被吸进炮口：一圈越来越大的吸入场里，螺旋流光和星点向炮口汇聚，一道道光环向炮口收缩、
 * 越来越快，颜色从橙红经白色变成青色（旧版的光球、光晕和电弧也保留着，在 Moci_WaveMotionGunChargeFx 里）；
 * 充能最后约 0.85 秒，炮口前
 * 吹起一个装满蓝色能量的泡泡，点火时泡泡撕裂、光束冲出。光束以光束速度向前推进，白热的核心外裹着青蓝色的
 * 等离子流、缠绕的螺旋光丝和闪烁的星点，一道道球面波沿光束扫过；光束前端是一团带气泡外壳、
 * 不断放出闪电的光球；终点每次范围爆炸都扩散出一组同心球壳，正好扫到伤害半径。
 * 收炮时光束从炮口一端开始断开、顺着光路流走，炮口缩成一个渐暗的光点。伤害与本类无关。
 *
 * 双联装（多根炮管）时：吸入场和泡泡只画一份，在各炮口的中点，泡泡大一圈盖住两个炮口；炮口光点每个炮口各一个；
 * 两条光束各自画，宽度和前端光球缩到 TWIN_SCALE，出炮口时是两股，往前渐渐合成一道。
 */
final class Moci_WaveMotionGunRenderer extends BaseCombatLayeredRenderingPlugin {
    private static final EnumSet<CombatEngineLayers> LAYERS = EnumSet.of(CombatEngineLayers.ABOVE_PARTICLES_LOWER);
    private static final String SHADER = "data/shaders/Moci_wave_motion_gun";

    private static final float BEAM_HALF = 125f;       // 光束半宽（着色器在 3.1 倍处已暗透，条带画到 3.3 倍）
    private static final float BUBBLE = 120f;          // 点火前炮口泡泡的最大半径
    private static final float POP_TIME = 0.35f;       // 点火后泡泡撕裂、散开的时间
    // 何时开始吹泡泡由着色器里的 BUBBLE_START 决定：充能到 0.81，即 4.5 秒充能的最后约 0.85 秒
    private static final float CHARGE_FIELD = 440f;    // 充能时吸入场的最大半径（着色器 FIELD_MAX 的 1.05 倍）
    private static final float HEAD = 120f;            // 前端光球的尺寸
    private static final float IGNITION_HALF = 260f, IGNITION_TIME = 0.6f;
    static final float SHOCK_TIME = 0.95f;             // 一组冲击波扩散到伤害半径并淡去的时间
    private static final float TWIN_SCALE = 0.72f;     // 多根炮管时每条光束和前端光球的尺寸倍数
    private static final float TWIN_BUBBLE = 1.3f;     // 多根炮管时泡泡的尺寸倍数（要盖住所有炮口）
    private static final float CORE_HALF = 160f;       // 只画炮口光点时的方块半边长
    // 着色器不可用时，让原生射线显示出来（.wpn 里的颜色是全透明的）
    private static final Color FALLBACK_CORE = new Color(200, 235, 255, 230);
    private static final Color FALLBACK_FRINGE = new Color(80, 170, 255, 200);

    private final CombatEngineAPI engine;
    private final WeaponAPI weapon;
    private final ShipAPI ship;
    private final Moci_WaveMotionGunEffect state;
    private final Moci_GravityCannonLights lights;
    private final Vector2f muzzle = new Vector2f();     // 各炮口的中点
    private float facing;
    private int rays;                                   // 当前光束条数（未点火时为 0）
    private Vector2f[] from = new Vector2f[0];
    private float[] length = new float[0];

    private int program = -1;
    private int modeLoc, timeLoc, seedLoc, levelLoc, pulseLoc, sizeLoc, endLoc, tailLoc, fieldLoc, coreLoc;
    private float renderRadius = 1500f;

    Moci_WaveMotionGunRenderer(CombatEngineAPI engine, WeaponAPI weapon, Moci_WaveMotionGunEffect state) {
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

    @Override
    public void advance(float amount) {
        if (isExpired()) {
            lights.clear();
            return;
        }
        if (engine.isPaused()) return;
        updateBeam();
        if (program == 0) showNativeRay();
        updateBounds();
        FogOfWarAPI fog = engine.getFogOfWar(0);
        boolean visible = !ship.isPhased() && (fog == null || fog.isVisible(ship));
        float muzzleLevel = state.isIgnited() ? state.beamLevel() : state.chargeLevel();
        float beamLevel = state.isIgnited() ? state.beamLevel() : 0f;
        Vector2f end = beamLevel > 0f && rays > 0 ? endCenter() : null;
        lights.update(new Vector2f(muzzle), muzzleLevel, end, beamLevel, end, beamLevel, visible);
    }

    /** 炮口中点、朝向，以及每条光束的起点和当前长度。 */
    private void updateBeam() {
        facing = weapon.getCurrAngle();
        muzzle.set(Moci_WaveMotionGunEffect.muzzleCenter(weapon));
        List<BeamAPI> beams = weapon.getBeams();
        rays = beams == null || !state.isIgnited() ? 0 : beams.size();
        if (from.length < rays) {
            from = new Vector2f[rays];
            length = new float[rays];
            for (int i = 0; i < rays; i++) from[i] = new Vector2f();
        }
        for (int i = 0; i < rays; i++) {
            BeamAPI beam = beams.get(i);
            from[i].set(beam.getFrom());
            length[i] = (float) Math.hypot(beam.getTo().x - from[i].x, beam.getTo().y - from[i].y);
        }
    }

    private int barrels() {
        List<Vector2f> offsets = weapon.getSlot().isHardpoint()
                ? weapon.getSpec().getHardpointFireOffsets() : weapon.getSpec().getTurretFireOffsets();
        return offsets == null ? 1 : Math.max(1, offsets.size());
    }

    private Vector2f point(Vector2f origin, float distance) {
        double a = Math.toRadians(facing);
        return new Vector2f(origin.x + (float) Math.cos(a) * distance, origin.y + (float) Math.sin(a) * distance);
    }

    private Vector2f endCenter() {
        Vector2f out = new Vector2f();
        for (int i = 0; i < rays; i++) Vector2f.add(out, point(from[i], length[i]), out);
        out.scale(1f / rays);
        return out;
    }

    private void showNativeRay() {
        if (weapon.getBeams() == null) return;
        for (BeamAPI ray : weapon.getBeams()) {
            if (!FALLBACK_CORE.equals(ray.getCoreColor())) ray.setCoreColor(FALLBACK_CORE);
            if (!FALLBACK_FRINGE.equals(ray.getFringeColor())) ray.setFringeColor(FALLBACK_FRINGE);
        }
    }

    private void updateBounds() {
        float minX = muzzle.x, maxX = muzzle.x, minY = muzzle.y, maxY = muzzle.y;
        for (int i = 0; i < rays; i++) {
            Vector2f end = point(from[i], length[i]);
            minX = Math.min(minX, Math.min(from[i].x, end.x));
            maxX = Math.max(maxX, Math.max(from[i].x, end.x));
            minY = Math.min(minY, Math.min(from[i].y, end.y));
            maxY = Math.max(maxY, Math.max(from[i].y, end.y));
        }
        for (Moci_WaveMotionGunEffect.Shock s : state.shocks()) {
            minX = Math.min(minX, s.point.x);
            maxX = Math.max(maxX, s.point.x);
            minY = Math.min(minY, s.point.y);
            maxY = Math.max(maxY, s.point.y);
        }
        entity.getLocation().set((minX + maxX) * 0.5f, (minY + maxY) * 0.5f);
        renderRadius = 0.5f * (float) Math.hypot(maxX - minX, maxY - minY)
                + Math.max(Moci_WaveMotionGunEffect.BLAST_RADIUS, 3.3f * BEAM_HALF) + 50f;
    }

    // ------------------------------------------------------------ 着色器
    private boolean shaderReady() {
        if (program < 0) {
            if (!GLContext.getCapabilities().OpenGL20) {
                program = 0;
                return false;
            }
            program = Moci_ShaderManager.getInstance().createShader(SHADER + ".vert", SHADER + ".frag", "Moci_wave_motion_gun");
            if (program > 0) {
                modeLoc = GL20.glGetUniformLocation(program, "uMode");
                timeLoc = GL20.glGetUniformLocation(program, "uTime");
                seedLoc = GL20.glGetUniformLocation(program, "uSeed");
                levelLoc = GL20.glGetUniformLocation(program, "uLevel");
                pulseLoc = GL20.glGetUniformLocation(program, "uPulse");
                sizeLoc = GL20.glGetUniformLocation(program, "uSize");
                endLoc = GL20.glGetUniformLocation(program, "uEnd");
                tailLoc = GL20.glGetUniformLocation(program, "uTail");
                fieldLoc = GL20.glGetUniformLocation(program, "uField");
                coreLoc = GL20.glGetUniformLocation(program, "uCore");
            }
        }
        return program > 0;
    }

    @Override
    public void render(CombatEngineLayers layer, ViewportAPI viewport) {
        if (isExpired()) return;
        boolean ignited = state.isIgnited();
        float beamLevel = ignited ? state.beamLevel() : 0f;
        float chargeLevel = state.chargeLevel();
        List<Moci_WaveMotionGunEffect.Shock> shocks = state.shocks();
        if (chargeLevel <= 0f && beamLevel <= 0f && shocks.isEmpty()) return;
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
            GL20.glUniform1f(timeLoc, state.shotTime());

            if (seeShip && shipAlpha > 0f) {
                if (ignited ? beamLevel > 0f : chargeLevel > 0f) drawCharge(alpha * shipAlpha, ignited, beamLevel, chargeLevel);
                GL11.glColor4f(1f, 1f, 1f, alpha * shipAlpha);
                if (beamLevel > 0f) drawBeams(beamLevel);
                if (ignited && state.sinceIgnition() < IGNITION_TIME) drawIgnition();
            }
            GL11.glColor4f(1f, 1f, 1f, alpha);
            drawShocks(fog);
        } finally {
            GL20.glUseProgram(previous);
            GL11.glPopAttrib();
        }
    }

    /** 吸入场、泡泡和炮口的光；点火后泡泡撕裂散开，只剩随光束亮度变暗的炮口光点。 */
    private void drawCharge(float alpha, boolean ignited, float beamLevel, float chargeLevel) {
        GL11.glColor4f(1f, 1f, 1f, alpha * (ignited ? (float) Math.pow(beamLevel, 0.7) : 1f));
        GL20.glUniform1i(modeLoc, 0);
        GL20.glUniform1f(levelLoc, ignited ? 1f : chargeLevel);
        // 着色器以 uPulse > 0 判断已点火，点火那一帧也要大于 0
        GL20.glUniform1f(pulseLoc, ignited ? Math.max(0.001f, Math.min(1f, state.sinceIgnition() / POP_TIME)) : 0f);
        int barrels = barrels();
        float bubble = barrels > 1 ? BUBBLE * TWIN_BUBBLE : BUBBLE;
        GL20.glUniform1f(sizeLoc, bubble);
        // 点火后只剩泡泡碎片和炮口光点，不必再画整个吸入场
        float half = ignited ? 2f * bubble : CHARGE_FIELD;
        GL20.glUniform1f(fieldLoc, 1f);
        GL20.glUniform1f(coreLoc, barrels > 1 ? 0f : 1f);
        quad(muzzle, facing, -half, half, -half, half);
        if (barrels <= 1) return;
        // 多根炮管：每个炮口各一个光点
        GL20.glUniform1f(fieldLoc, 0f);
        GL20.glUniform1f(coreLoc, 1f);
        for (int i = 0; i < barrels; i++) {
            quad(weapon.getFirePoint(i), facing, -CORE_HALF, CORE_HALF, -CORE_HALF, CORE_HALF);
        }
    }

    private void drawBeams(float level) {
        float scale = rays > 1 ? TWIN_SCALE : 1f;
        float halfWidth = BEAM_HALF * scale;
        for (int i = 0; i < rays; i++) {
            if (length[i] <= 1f) continue;
            // 收炮时尾部随亮度下降加速离开炮口，残余能量顺着光路流走
            float tail = state.isShuttingDown() ? length[i] * (float) Math.pow(1f - level, 1.5) : -1f;
            GL20.glUniform1i(modeLoc, 1);
            GL20.glUniform1f(levelLoc, level);
            GL20.glUniform1f(sizeLoc, halfWidth);
            GL20.glUniform1f(endLoc, length[i]);
            GL20.glUniform1f(tailLoc, tail);
            quad(from[i], facing, -10f, length[i] + 40f, -3.3f * halfWidth, 3.3f * halfWidth);
            if (tail >= length[i]) continue;
            GL20.glUniform1i(modeLoc, 2);
            float size = HEAD * scale * (float) Math.sqrt(level);
            GL20.glUniform1f(sizeLoc, size);
            float half = 2.3f * size;
            quad(point(from[i], length[i]), facing, -half, half, -half, half);
        }
    }

    private void drawIgnition() {
        GL20.glUniform1i(modeLoc, 4);
        GL20.glUniform1f(pulseLoc, state.sinceIgnition() / IGNITION_TIME);
        float size = barrels() > 1 ? IGNITION_HALF * TWIN_BUBBLE : IGNITION_HALF;
        GL20.glUniform1f(sizeLoc, size);
        quad(muzzle, facing, -size, size, -size, size);
    }

    private void drawShocks(FogOfWarAPI fog) {
        List<Moci_WaveMotionGunEffect.Shock> shocks = state.shocks();
        if (shocks.isEmpty()) return;
        GL20.glUniform1i(modeLoc, 3);
        float size = Moci_WaveMotionGunEffect.BLAST_RADIUS;
        for (Moci_WaveMotionGunEffect.Shock s : shocks) {
            if (fog != null && !fog.isVisible(s.point)) continue;
            GL20.glUniform1f(pulseLoc, s.age / SHOCK_TIME);
            GL20.glUniform1f(seedLoc, s.seed);
            quad(s.point, s.facing, -size, size, -size, size);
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
