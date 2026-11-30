package wolf;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import java.io.IOException;

/** Forward and reverse leg poses, registered at the top edge of the central hip. */
final class WolfTravelLegs {
    static final int STANDING = 4;
    // Sprite-center offsets from the rig's trimmed 08 pose, in original art pixels.
    // Positive Y is toward the nose. Each entry translates the unmodified source frame.
    static final float OFFSET_X = -.5f;
    private static final float[] OFFSET_Y = {
        4.5f, 4.5f, 4.5f, 4.5f,   // 00-03, reverse
        10.5f,                    // 04, standing
        11.5f, 13.5f, 15.5f, 15.5f  // 05-08, forward
    };

    float offsetY() { return OFFSET_Y[frame()]; }

    // Register the trimmed leg layer to the live hull, independently of torso animation.
    void placeOnHull(float[] pose, int index, float relativeFacing) {
        double angle = Math.toRadians(relativeFacing);
        pose[index] = (float)(-.5 * Math.cos(angle) + 14.5 * Math.sin(angle));
        pose[index+1] = (float)(-.5 * Math.sin(angle) - 14.5 * Math.cos(angle));
        pose[index+2] = relativeFacing;
    }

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
            paths[i] = "graphics/ships/Mobile_Suit/ASW_G_08/legs/ASW_G_08_legs_0" + i + ".png";
            try {
                Global.getSettings().loadTexture(paths[i]);
            } catch (IOException e) {
                throw new IllegalStateException("Could not load " + paths[i], e);
            }
            sprites[i] = Global.getSettings().getSprite(paths[i]);
            sprites[i].setSize(56, 78);
            sprites[i].setCenter(28, 39);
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
        if (Math.abs(speed) > 6f) {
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
