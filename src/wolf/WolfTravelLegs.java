package wolf;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import java.io.IOException;

/** Forward and reverse leg poses, registered at the top edge of the central hip. */
final class WolfTravelLegs {
    static final int STANDING = 4;
    // Relative to leg pose 04 in the remastered PSD.
    // Positive Y is toward the nose. Each entry translates the unmodified source frame.
    static final float OFFSET_X = 0f;
    private static final float[] OFFSET_Y = {
        19.5f, 17.5f, 13.5f, 7.5f, 0f, -9.5f, -18.5f, -29.5f, -34.5f
    };

    float offsetY() { return OFFSET_Y[frame()]; }

    private final SpriteAPI[] sprites = new SpriteAPI[9];
    private final String[] paths = new String[9];
    private float position = STANDING;
    private float actionDistance;

    private static final String KEY = "moci.wolf.travelLegs";

    static WolfTravelLegs of(ShipAPI ship) {
        WolfTravelLegs legs = (WolfTravelLegs) ship.getCustomData().get(KEY);
        if (legs == null) {
            legs = new WolfTravelLegs();
            ship.setCustomData(KEY, legs);
        }
        return legs;
    }

    private WolfTravelLegs() {
        for (int i = 0; i < sprites.length; i++) {
            paths[i] = WolfClawStrike.ROOT + "rig/legs/0" + i + ".png";
            try {
                Global.getSettings().loadTexture(paths[i]);
            } catch (IOException e) {
                throw new IllegalStateException("Could not load " + paths[i], e);
            }
            sprites[i] = Global.getSettings().getSprite(paths[i]);
            sprites[i].setCenter(sprites[i].getWidth()/2f, sprites[i].getHeight()/2f);
        }
    }

    // Positive distance closes on the contact, negative distance is a withdrawal.
    // Only movement authored by the action contributes here. A pinned target can drift.
    void moved(float forwardDistance) {
        actionDistance += forwardDistance;
    }

    void advance(float dt, int movementCommand) {
        float distance = actionDistance;
        actionDistance = 0f;
        if (dt <= 0f) return;
        float speed = distance / dt;
        int direction = movementCommand;
        float frameRate = 10f;
        if (movementCommand == 0 && Math.abs(speed) > 6f) {
            direction = speed > 0f ? 1 : -1;
            frameRate = Math.min(36f, frameRate + Math.abs(speed) * .09f);
        }
        float goal = STANDING + direction * 4;
        float step = frameRate * dt;
        position += Math.max(-step, Math.min(step, goal - position));
    }

    int frame() { return Math.round(position); }
    SpriteAPI sprite() { return sprites[frame()]; }
    String path() { return paths[frame()]; }
}
