package wolf;

import java.util.ArrayList;
import java.util.List;

/** A negative entry encodes the base of a split finger as ~part. Other entries
 * draw the normal sprite, a gold tip, or the assembled thumb. */
final class WolfHandLayers {
    private static final List<String> FINGER_ORDER = List.of("little.png","ring.png","middle.png","index.png");

    // Keep every non-arm slot and each arm's internal paint order.
    static int[] rightArmInFront(int[] layers, int[] sides, int[] shoulders) {
        int[] ordered = layers.clone();
        int slot = 0;
        for (int side = 0; side < 2; side++) {
            for (int layer : layers) {
                if (sideOf(layer,sides,shoulders) != side) continue;
                while (sideOf(layers[slot],sides,shoulders) < 0) slot++;
                ordered[slot++] = layer;
            }
        }
        return ordered;
    }

    private static int sideOf(int layer, int[] sides, int[] shoulders) {
        int part = layer < 0 ? ~layer : layer;
        if (part == shoulders[0]) return 0;
        if (part == shoulders[1]) return 1;
        return sides[part];
    }

    static int[] order(int[] authored, String[] paths) {
        List<Integer> draws = new ArrayList<>(authored.length);
        for (int part : authored) draws.add(part);
        for (String side : new String[]{"left","right"}) {
            List<Integer> slots = new ArrayList<>(), nails = new ArrayList<>();
            List<Integer> palms = new ArrayList<>(), thumbs = new ArrayList<>();
            String prefix = "/rig/"+side+"_";
            for (int i=0;i<draws.size();i++) {
                int part=draws.get(i);
                if (part<0) continue;
                String path="/"+paths[part];
                int start=path.lastIndexOf(prefix);
                if(start<0) continue;
                String name = path.substring(start+prefix.length());
                if (FINGER_ORDER.contains(name)) nails.add(part);
                else if (name.equals("palm.png")) palms.add(part);
                else if (name.equals("thumb.png")) thumbs.add(part);
                else continue;
                slots.add(i);
            }
            if (slots.isEmpty()) continue;
            // A foreground pass may enumerate the index before the middle finger.
            nails.sort(java.util.Comparator.comparingInt(part ->
                    FINGER_ORDER.indexOf(paths[part].substring(paths[part].lastIndexOf('_')+1))));
            // The palm covers the four sockets. The thumb sits above its side socket.
            List<Integer> hand = new ArrayList<>(nails);
            hand.addAll(palms);
            hand.addAll(thumbs);
            // Fill backwards so inserting a base cannot shift a pending hand slot.
            for (int i = slots.size() - 1; i >= 0; i--) {
                int slot = slots.get(i);
                int part = hand.get(i);
                draws.set(slot, part);
                if (nails.contains(part)) draws.add(slot, ~part);
            }
        }
        return draws.stream().mapToInt(Integer::intValue).toArray();
    }
}
