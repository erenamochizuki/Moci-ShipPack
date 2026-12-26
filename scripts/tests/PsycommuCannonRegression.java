package xi.arsenal;

import com.fs.starfarer.api.combat.ShipHullSpecAPI;
import java.lang.reflect.Proxy;
import static xi.arsenal.KshatriyaChestCannon.*;

/** Package-level math checks against the built JAR. No combat engine or simulated damage sink. */
public final class PsycommuCannonRegression {
    private static void close(float actual, float expected, float tolerance) {
        if (!(Math.abs(actual - expected) <= tolerance))
            throw new AssertionError(actual + " should be " + expected);
    }

    static float volley(boolean scatter, float dps, float travel, float offset, boolean interrupted) {
        float hold = 1.15f, fade = .30f;
        float power = scatter ? scatterDps(dps, hold, fade) : dps;
        int beams = scatter ? SCATTER_COUNT : CHARGED_COUNT;
        double total = 0;
        for (int i = 0; i < beams; i++) {
            Ray ray = new Ray();
            // Exercise each wave's phase relative to RC8's independently staggered native ticks.
            float shift = scatter ? .12f * (i % 4) : 0f;
            for (int n = 0; n < 21; n++) {
                float age = n * .1f + offset - shift;
                if (interrupted && age >= .5f && age < .70f) continue;
                float brightness = scatter || age < hold ? 1f : Math.max(.001f, (hold + fade - age) / fade);
                float k = tickScale(ray, scatter, hold, fade, age, travel, .1f, brightness);
                close(tickScale(ray, scatter, hold, fade, age, travel, .1f, brightness), 0f, 0f);
                if (age < travel) close(k, 0f, 0f);
                total += power * k * .1f * brightness / beams;
            }
            if (interrupted && ray.delivered > .99f) throw new AssertionError("Missed contact was repaid");
            if (!interrupted) close(ray.delivered, 1f, .00001f);
        }
        return (float) total;
    }

    private static ShipHullSpecAPI hull(String id) {
        return (ShipHullSpecAPI) Proxy.newProxyInstance(ShipHullSpecAPI.class.getClassLoader(),
                new Class<?>[]{ShipHullSpecAPI.class}, (proxy, method, args) -> switch(method.getName()) {
                    case "getHullId" -> id;
                    case "isDHull" -> false;
                    default -> null;
                });
    }

    public static void main(String[] args) {
        if (coolingDown(false, false, true, .7f) || coolingDown(true, true, true, .98f)
                || !coolingDown(false, false, false, .99f) || coolingDown(false, false, false, 0f))
            throw new AssertionError("RX cannon: active charge, fade or interrupted cooldown confused");
        int scenarios = 0;
        for (float dps : new float[]{8000f, 4700f, 10000f}) {
            for (int i = 0; i < 16; i++) for (float f : new float[]{0f, .2f, .5f, .8f, 1f}) {
                float charged = volley(false, dps, f * .41f, i * .00625f, false);
                float scatter = volley(true, dps, f * .44f, i * .00625f, false);
                close(charged, dps * 1.25f, .03f);
                close(scatter, 2f * charged, .06f);
                scenarios++;
            }
            for (boolean scatter : new boolean[]{true, false}) volley(scatter, dps, .1f, .01f, true);
        }
        if (PsychoSalvoProfile.forHull(hull("Moci_RX_105")) != PsychoSalvoProfile.XI
                || PsychoSalvoProfile.forHull(hull("Moci_RX_104FF")) != PsychoSalvoProfile.PENELOPE
                || PsychoSalvoProfile.forHull(hull("other")) != PsychoSalvoProfile.LEGACY)
            throw new AssertionError("Incorrect missile timing");
        close(DskRifleCurveV2.toPresentation(0).total(), 2.20f, .0001f);
        close(DskRifleCurveV2.anticipate(1), DskRifleCurveV2.whipCurve(0), .0001f);
        close(DskRifleCurveV2.whipCurve(1), DskRifleCurveV2.settleCurve(0), .0001f);
        close(DskRifleCurveV2.settleCurve(1), 1f, .0001f);
        System.out.println("Cannons: " + scenarios + " full-contact pairs, interruption, salvo profiles and Xi beats passed.");
    }
}
