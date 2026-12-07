package data.scripts.weapons.units;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BoundsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import org.lwjgl.util.vector.Vector2f;

import java.util.List;

/** Each hull instance owns its sprites and mutable collision segments. */
final class Moci_NZ666HullPose {
    static final String ACTIVE_SPRITE = "moci.nz666.wingSpritePath";

    // Torso frames 01-03, in the same (forward, left) coordinates as the exported .ship bounds.
    // The base hull supplies frame 00 and the common sprite pivot.
    private static final float[][] BODY = {
            {-22.5f, -6, -19.5f, -20.5f, -16.5f, -22.5f, -6.5f, -26.5f, 15.5f, -26.5f, 26.5f, -21.5f, 34.5f, -6.5f,
                    34.5f, 6.5f, 26.5f, 21.5f, 15.5f, 26.5f, -6.5f, 26.5f, -16.5f, 22.5f, -19.5f, 20.5f, -22.5f, 6},
            {-22.5f, -6, -19.5f, -20.5f, -16.5f, -22.5f, -6.5f, -26.5f, 15.5f, -26.5f, 24.5f, -22.5f, 35.5f, -4.5f,
                    35.5f, 4.5f, 24.5f, 22.5f, 15.5f, 26.5f, -6.5f, 26.5f, -16.5f, 22.5f, -19.5f, 20.5f, -22.5f, 6},
            {-28.5f, -5.5f, -25.5f, -21.5f, -15.5f, -24.5f, -9.5f, -26.5f, 13.5f, -26.5f, 20.5f, -21.5f, 29.5f, -2.5f,
                    29.5f, 2.5f, 20.5f, 21.5f, 13.5f, 26.5f, -9.5f, 26.5f, -15.5f, 24.5f, -25.5f, 21.5f, -28.5f, 5.5f}
    };

    private final float[][] frames;
    private final boolean mirrored;
    private final String spritePrefix;
    private final SpriteAPI[] sprites;
    private List<BoundsAPI.SegmentAPI> edges;
    private float[] restBounds;
    private int appliedFrame = 0;

    static Moci_NZ666HullPose forBody() {
        return new Moci_NZ666HullPose("graphics/ships/Mobile_Suit/NZ_666/body/NZ_666_body_0", BODY, false);
    }

    Moci_NZ666HullPose(String spritePrefix, float[][] frames, boolean mirrored) {
        this.spritePrefix = spritePrefix;
        this.frames = frames;
        this.mirrored = mirrored;
        sprites = new SpriteAPI[frames.length + 1];
    }

    int apply(ShipAPI ship, int frame) {
        if (frame == appliedFrame || frame < 0 || frame >= sprites.length) return appliedFrame;
        BoundsAPI bounds = ship.getExactBounds();
        if (bounds == null) return appliedFrame;

        if (edges == null) {
            sprites[0] = ship.getSpriteAPI();
            List<BoundsAPI.SegmentAPI> original = bounds.getOrigSegments();
            if (sprites[0] == null || original.size() < 3) return appliedFrame;
            restBounds = new float[original.size() * 2];
            for (int index = 0; index < original.size(); index++) {
                Vector2f point = original.get(index).getP1();
                restBounds[2 * index] = point.x;
                restBounds[2 * index + 1] = point.y;
            }
            edges = original;
        }
        float[] points = frame == 0 ? restBounds : frames[frame - 1];

        SpriteAPI sprite = sprites[frame];
        if (sprite == null) {
            sprite = Global.getSettings().getSprite(spritePrefix + frame + ".png");
            if (sprite == null) return appliedFrame;
            sprite.setSize(sprites[0].getWidth(), sprites[0].getHeight());
            sprite.setCenter(sprites[0].getCenterX(), sprites[0].getCenterY());
            sprites[frame] = sprite;
        }

        boolean rebuild = edges.size() * 2 != points.length;
        if (rebuild) bounds.clear();
        float lateralSign = mirrored && frame != 0 ? -1f : 1f;
        for (int start = 0; start < points.length; start += 2) {
            int end = (start + 2) % points.length;
            float startY = lateralSign * points[start + 1], endY = lateralSign * points[end + 1];
            if (rebuild) {
                bounds.addSegment(points[start], startY, points[end], endY);
            } else {
                edges.get(start / 2).set(points[start], startY, points[end], endY);
            }
        }
        if (rebuild) edges = bounds.getOrigSegments();
        bounds.update(ship.getLocation(), ship.getFacing());
        ship.setSprite(sprite);
        ship.setCustomData(ACTIVE_SPRITE, frame == 0 ? ship.getHullSpec().getSpriteName() : spritePrefix + frame + ".png");
        appliedFrame = frame;
        return appliedFrame;
    }
}
