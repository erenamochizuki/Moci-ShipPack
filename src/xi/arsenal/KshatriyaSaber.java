package xi.arsenal;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.graphics.SpriteAPI;
import data.scripts.weapons.Moci_NZ666UpperArm;
import org.lwjgl.util.vector.Vector2f;

import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL13.*;

public final class KshatriyaSaber implements EveryFrameWeaponEffectPlugin {
    private Blade blade;

    @Override public void advance(float dt, CombatEngineAPI engine, WeaponAPI saber) {
        if (engine == null || saber.getSlot() == null || saber.getShip() == null) return;
        boolean left = "SABER_L".equals(saber.getSlot().getId());
        if (!left && !"SABER_R".equals(saber.getSlot().getId())) return;
        saber.setForceNoFireOneFrame(true);
        if (blade != null || !engine.isEntityInPlay(saber.getShip())) return;
        ShipAPI ship = saber.getShip();
        WeaponAPI wrist = ZetaRifleMount.slot(ship, left ? "WRIST_L" : "WRIST_R");
        if (wrist == null) return;
        KshatriyaSaberCombo combo = KshatriyaSaberCombo.attach(engine, ship);
        blade = new Blade(saber, wrist, left, combo, null);
        engine.addLayeredRenderingPlugin(blade).getLocation().set(wrist.getLocation());
        String side = left ? "WING_L" : "WING_R";
        for (String end : new String[]{"F_COVER","B_COVER"}) {
            WeaponAPI cover = ZetaRifleMount.slot(ship, side+end);
            if (cover == null || cover.getAnimation() == null) continue;
            KshatriyaWingSaber wing = new KshatriyaWingSaber(saber, cover, left, end.equals("F_COVER"));
            combo.attachWing(wing);
            engine.addLayeredRenderingPlugin(new Blade(saber, cover, left, combo, wing)).getLocation().set(cover.getLocation());
        }
    }

    private static final class Blade extends BaseCombatLayeredRenderingPlugin {
        private final WeaponAPI saber, wrist, arm;
        private final boolean left;
        private final KshatriyaSaberCombo combo;
        private final KshatriyaWingSaber wing;
        private final SpriteAPI light = Global.getSettings().getSprite("fx", "moci_nz666_saber_blade");
        private final SaberOcclusion occlusion;
        // While the blade is dark the whole blade texture is drawn this short and this much narrower,
        // so the hilt glow keeps the blade's own soft tip.
        private boolean stub;

        Blade(WeaponAPI saber, WeaponAPI wrist, boolean left, KshatriyaSaberCombo combo,KshatriyaWingSaber wing) {
            super(CombatEngineLayers.BELOW_INDICATORS_LAYER);
            this.saber=saber;
            this.wrist=wrist;
            this.arm=ZetaRifleMount.slot(saber.getShip(),left?"ARM_L":"ARM_R");
            this.left=left;
            this.combo=combo;
            this.wing=wing;
            String prefix=left ? "WING_L" : "WING_R";
            // Only the front, rear and underside of this blade's own wing bank are above it.
            ShipAPI ship=saber.getShip();
            occlusion=new SaberOcclusion(ZetaRifleMount.slot(ship,prefix+"F_COVER"),
                    ZetaRifleMount.slot(ship,prefix+"B_COVER"), ZetaRifleMount.slot(ship,prefix+"_UNDER"));
        }
        @Override public boolean isExpired() { return !saber.getShip().isAlive() || saber.getShip().wasRemoved(); }
        @Override public float getRenderRadius() { return wing==null ? 250f : 320f; }
        @Override public void advance(float dt) { entity.getLocation().set(wrist.getLocation()); }
        @Override public void render(CombatEngineLayers layer, ViewportAPI view) {
            ShipAPI ship=saber.getShip();
            if (isExpired() || ship.isDoNotRender() || ship.isPhased() || !Global.getCombatEngine().isAwareOf(0,ship)) return;
            float alpha=ship.getCombinedAlphaMult()*view.getAlphaMult();
            KshatriyaSaberSweep.Pose mount = null;
            if (wing!=null) {
                if (wing.visibleFrame()>=9) return;
                mount=wing.visiblePose();
                wing.drawCap(mount,alpha);
                if (!wing.powered()) return;
            }
            boolean selected = combo.inspecting(left);
            float extension = wing == null ? combo.extension(left, selected) : combo.wingExtension();
            // A dark hand blade keeps only a short glow at the hilt while its group is selected.
            stub = wing == null && extension <= 0f && selected;
            if (stub) extension = SaberSweep.IDLE_GLOW * (1f / 174f);
            if (extension <= 0f) return;
            // The hilt is painted on the wrist. Read its final pose for both the core and halo.
            Vector2f root=mount==null ? ZetaRifleMount.imageMuzzle(wrist,wrist.getSprite(),74,106,left?25.5f:48.5f,6) : mount.root();
            float heading=mount==null ? wrist.getCurrAngle()+(left?-53.5f:53.5f) : mount.angle();
            occlusion.begin();
            try {
                light.bindTexture();
                glBegin(GL_QUADS);
                try {
                    drawExposure(ship,root,heading,extension,alpha);
                    glColor4f(1,1,1,alpha);
                    drawPose(root,heading,extension);
                } finally {
                    glEnd();
                }
            } finally {
                occlusion.end();
            }
        }
        // Sample the painted saber over a short shutter and apply the live wing masks to every exposure.
        private void drawExposure(ShipAPI ship,Vector2f root,float heading,float extension,float alpha) {
            float at, shutter;
            if (wing!=null) {
                if (!combo.spinning()) return;
                at=combo.poseTime();
                shutter=Math.min(.090f,at-.085f);
            } else {
                if (arm==null || !(arm.getEffectPlugin() instanceof Moci_NZ666UpperArm joint)
                        || joint.renderedCut()!=combo.cutIndex()) return;
                at=joint.renderedTime();
                if (!combo.sweeping(left,at)) return;
                shutter=.074f;
            }
            if (shutter<=0f) return;
            Vector2f pos=ship.getLocation(), vel=ship.getVelocity();
            KshatriyaSaberSweep stroke=combo.stroke(left);
            var present=wing!=null ? wing.exposure(0) : stroke.pose(combo,at,pos.x,pos.y,ship.getFacing());
            var oldest=wing!=null ? wing.exposure(shutter) : stroke.pose(combo,at-shutter,pos.x,pos.y,ship.getFacing()-ship.getAngularVelocity()*shutter);
            float sweep=Math.abs((float)Math.IEEEremainder(present.angle()-oldest.angle(),360));
            float opacity=Math.min(1f,sweep/22f);
            if (opacity<.035f) return;
            int samples=Math.min(56,Math.max(3,(int)Math.ceil(sweep/1.2f)));
            for(int i=samples;i>0;i--) {
                float u=(i-.5f)/samples, age=u*shutter;
                if (wing==null && !combo.sweeping(left,at-age)) continue;
                var p=wing!=null ? wing.exposure(age) : stroke.pose(combo,at-age,pos.x-vel.x*age,pos.y-vel.y*age,ship.getFacing()-ship.getAngularVelocity()*age);
                p.root().translate(root.x-present.root().x,root.y-present.root().y);
                glColor4f(.44f,.98f,.82f,alpha*opacity*(1f-u*u)*9f/samples);
                drawPose(p.root(),heading+p.angle()-present.angle(),extension);
            }
        }

        private void drawPose(Vector2f root,float heading,float extension) {
            double radians=Math.toRadians(heading);
            float ux=(float)Math.cos(radians), uy=(float)Math.sin(radians);
            float endV=1f;
            if (!stub && combo.active()) {
                float reach=saber.getSpec().getMaxRange()*extension;
                KshatriyaSaberSweep stroke=wing==null ? combo.stroke(left) : wing;
                float length=stroke.visibleLength(root,ux,uy,reach);
                if (length < .25f) return;
                if (length < reach) endV=(length/extension+4f)/178f;
            }
            for(int i=0;i<4;i++) {
                float u=i==1||i==2?1:0, v=i>=2?endV:0f;
                float across=(left ? u-.5f : .5f-u)*(stub ? 26f*SaberSweep.IDLE_WIDTH : 26f), along=(v*178f-4f)*extension;
                float x=root.x+ux*along+uy*across, y=root.y+uy*along-ux*across;
                glMultiTexCoord2f(GL_TEXTURE0,light.getTexX()+u*light.getTexWidth(),light.getTexY()+v*light.getTexHeight());
                occlusion.coords(x,y);
                glVertex2f(x,y);
            }
        }

    }
}
