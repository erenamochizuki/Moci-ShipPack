import com.fs.starfarer.api.combat.AmmoTrackerAPI;
import com.fs.starfarer.combat.entities.ship.trackers.B;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.List;

/**
 * Starsector 0.98a offline only. B is the projectile burst timer. The stock weapon
 * deducts ammo before onFire. Isolate the magazine by disabling regeneration.
 * This does not run weapon effects, ship AI or rendering.
 */
public final class YamatoVolleyRegression implements B.o {
    private final AmmoTrackerAPI ammo;
    private final B timer;
    private final List<Integer> starts = new ArrayList<>();
    private int tick;
    private int fired;

    private YamatoVolleyRegression(String[] values, int remaining) throws Throwable {
        // The engine's ammo tracker class name exceeds the Windows filename limit.
        Class<?> impl = Class.forName(B.class.getPackageName() + ".oo" + "O".repeat(254));
        ammo = (AmmoTrackerAPI) MethodHandles.publicLookup().findConstructor(impl,
                MethodType.methodType(void.class, int.class, float.class, float.class))
                .invoke(Integer.parseInt(values[4]), 0f, 1f);
        ammo.setAmmo(remaining);
        timer = new B(Float.parseFloat(values[0]), Float.parseFloat(values[1]), Integer.parseInt(values[2]),
                Float.parseFloat(values[3]), false, true, Float.parseFloat(values[5]), 0f, this);
    }

    public void fireProjectile(int barrel) {
        if (!ammo.deductOneAmmo()) return;
        if (barrel != fired % 3) throw new AssertionError("Unexpected barrel index " + barrel);
        if (barrel == 0) starts.add(tick);
        fired++;
    }

    public boolean deductEnergy(float amount) { return amount <= 0f || ammo.getAmmo() > 0; }
    public boolean isOverloadedOrVenting() { return false; }
    public float getTimeSpentVentingOrOverloaded() { return 0f; }
    public void startedChargeup() {}
    public void startedFiring() {}
    public void stoppedFiring() {}

    private void check(int hz, float rate) {
        int initial = ammo.getAmmo();
        var idle = timer.oo0000();
        for (tick = 1; tick <= 20 * hz; tick++) {
            // 0.98a does not speed up the idle tick or the 0.012 s intra-burst
            // delay, which is below the stock minRefireDelay of 0.05 s.
            float scale = rate > 1f && (timer.oo0000() == idle || timer.Oo0000()) ? 1f : rate;
            timer.Ô00000(ammo.getAmmo() > 0, scale / hz);
            if (ammo.getAmmo() == 0 && timer.oo0000() == idle) break;
        }
        String trace = hz + " Hz, rate " + rate + ", ammo " + initial + ", starts " + starts;
        if (fired != initial || starts.size() != (initial + 2) / 3 || timer.oo0000() != idle)
            throw new AssertionError("Magazine or burst did not finish: " + trace);
        if (starts.size() > 1) {
            float mean = (starts.get(starts.size() - 1) - starts.get(0)) / (float) hz / (starts.size() - 1);
            // Accelerated fire still spends several simulation ticks in the unscaled states.
            float tolerance = rate > 1f ? 3f / hz : 1f / hz;
            if (Math.abs(mean - 1.45f / rate) > tolerance)
                throw new AssertionError("Unexpected cycle " + mean + " s: " + trace);
            System.out.printf("%d Hz, %.2fx: %.4f s%n", hz, rate, mean);
        }
    }

    public static void main(String[] values) throws Throwable {
        for (int hz : new int[]{30, 60, 120})
            for (float rate : new float[]{.8f, 1f, 1.5f, 2f})
                for (int initial : new int[]{0, 1, 2, 3, Integer.parseInt(values[4])})
                    new YamatoVolleyRegression(values, initial).check(hz, rate);
        System.out.println("Yamato burst timing and ammo checks passed");
    }
}
