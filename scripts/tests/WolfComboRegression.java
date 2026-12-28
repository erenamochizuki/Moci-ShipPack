package wolf;

import static wolf.WolfComboGuide.*;
import static wolf.WolfComboGuide.Key.*;
import static wolf.WolfComboGuide.Page.*;

/** Pure UI state only. Rendering, timing against actual clips and key delivery are checked in the Lab. */
public final class WolfComboRegression {
    private static int checks;
    private static void check(boolean condition, String issue) {
        checks++;
        if (!condition) throw new AssertionError(issue);
    }

    private static final int FULL = TARGET | LIGHT | TAIL;
    private static final WolfComboGuide guide = new WolfComboGuide();

    private static void show(Page page, int flags) {
        guide.show(page, flags, null, 0f, .5f);
    }

    private static void route(Page from, Key key, Page expected) {
        show(from, FULL);
        Row row = guide.current.find(key);
        check(row != null && row.next == expected, from + " + " + key + " => " + expected);
    }

    private static void routes() {
        show(MACE, FULL);
        check(guide.current.size == 5, "all five hammer openers");
        Row opener = guide.current.find(W_LEFT);
        check(opener.children.length == 2 && opener.children[0].key() == LEFT
                && opener.children[1].key() == RIGHT, "forward hammer exposes two branches");
        show(MACE, 0);
        check(guide.current.size == 3 && guide.current.find(S_LEFT) == null
                && guide.current.find(SIDE_LEFT) == null, "target-only attacks hidden");
        show(MACE, TARGET);
        check(guide.current.find(SIDE_LEFT) != null && guide.current.find(S_LEFT) == null, "tail busy");
        show(MACE, TARGET | TAIL);
        check(guide.current.find(S_LEFT).children[0].next() == TETHER_HEAVY, "heavy target uses charge");
        show(MACE, FULL | GIANT);
        check(guide.current.find(S_RIGHT) != null && guide.current.find(ONE_HELD) != null, "both giant hammer inputs");
        show(LOOSE, FULL | GIANT | CHASE);
        check(guide.current.find(RIGHT).next == FETCH, "giant hammer retrieves on plain right click");
        check(guide.current.find(S_RIGHT) != null && guide.current.find(S_RIGHT).next == HOOK,
                "a giant hammer hit also offers S + right click to chase");
        check(guide.current.find(S_SPACE).next == FETCH, "chasing must leave cable retrieval available");
        show(LOOSE, FULL | GIANT);
        check(guide.current.find(S_RIGHT) == null && guide.current.find(RIGHT).next == FETCH,
                "a giant hammer miss offers retrieval without chase");
        show(LOOSE, GIANT | CHASE);
        check(guide.current.find(S_RIGHT) == null, "cannot chase while the tail is busy");
        show(CLAW, TARGET);
        check(guide.current.find(W_RIGHT) == null, "cannon rush requires light target");
        show(CLAW, FULL);
        check(guide.current.find(W_RIGHT) != null, "cannon rush available");
        show(LOOSE, TAIL);
        check(guide.current.find(RIGHT) == null && guide.current.find(S_SPACE) != null, "no chasing a miss");
        show(LOOSE, TAIL | CHASE);
        check(guide.current.find(RIGHT) != null, "hooked hammer");
        show(SWORD, 0);
        check(guide.current.size == 6, "six independent sword attacks");
        route(MACE, W_LEFT, ONE);
        route(ONE, LEFT, TWO);
        route(TWO, LEFT, THREE);
        route(THREE, LEFT, FOUR);
        route(ONE, RIGHT, BOOK_ONE);
        route(TWO, RIGHT, BOOK_TWO);
        route(THREE, RIGHT, BOOK_THREE);
        route(BOOK_ONE, AUTO, BOOK_TWO);
        route(BOOK_TWO, AUTO, BOOK_THREE);
        route(BOOK_THREE, AUTO, FINISH_ONE);
        route(MACE, W_RIGHT, HEAVY_ONE);
        route(HEAVY_ONE, AUTO, HEAVY_TWO);
        route(CLAW, W_LEFT, RUSH);
        route(RUSH, S_LEFT, SWEEP);
        route(POUNCE, W_LEFT, CROSS);
        show(RUSH, FULL);
        check(guide.current.rows[0].groupEnd == 2 && guide.current.rows[2].groupStart == 0,
                "three shared direction routes use one preview");
        show(RUSH, NO_LINK);
        check(guide.current.find(W_LEFT) == null, "no continuation after a lost target");
        route(CROSS, W_LEFT, FRENZY);
        route(FRENZY, S_LEFT, POUNCE);
        route(FRENZY, RIGHT, EXTRA_ONE);
        route(EXTRA_ONE, LEFT, EXTRA_TWO);
        route(EXTRA_TWO, RIGHT, EXTRA_THREE);
        show(EXTRA_THREE, FULL);
        check(guide.current.find(LEFT) == null && guide.current.find(RIGHT) == null, "three extras maximum");
        route(GUNS, S_RIGHT, GUN_TAIL);
        show(GUNS, 0);
        check(guide.current.find(S_RIGHT).next == VOLLEY, "cannons skip unavailable tail");
        show(CLAW_LOOP, TOO_EARLY);
        check(guide.current.find(LEFT) == null, "do not claim the repeat buffer is open before it can survive");
        show(FOUR, FULL);
        check(guide.current.find(LEFT) == null, "right-hand followups need no extra left input");
        show(REST, 0);
        check(guide.current.rows[0].children[0].next() == CLAW, "recovering shows a real next stance");
        show(HEAVY_THREE, MACE_MODE);
        check(guide.current.rows[0].children[0].next() == MACE, "automatic hammer recovery returns to hammer");
        for (Page p : Page.values()) {
            show(p, FULL);
            check(guide.current.size > 0, "empty panel " + p);
            for (int i = 0; i < guide.current.size; i++) {
                Row r = guide.current.rows[i];
                check(r.children.length >= 1, "missing preview for " + p);
                for (int j = 0; j < i; j++) {
                    check(!r.key.manual() || guide.current.rows[j].key != r.key, "duplicate chord "+p);
                }
            }
        }
    }

    private static void transitions() {
        guide.reset();
        show(MACE, FULL);
        guide.show(ONE, FULL, null, 1.21f, .02f);
        check(guide.outgoing != null && guide.outgoing.key == W_LEFT, "highlight only accepted opener");
        check(guide.slide == 0f && guide.remaining == 121, "initial two-decimal timer");
        guide.show(ONE, FULL, LEFT, .746f, .10f);
        check(guide.slide > 0f && guide.slide < 1f && guide.remaining == 75, "live countdown and movement");
        check(guide.current.find(RIGHT) != null && guide.queued == LEFT, "a queued left still allows override");
        float progress = guide.slide;
        guide.show(ONE, FULL, LEFT, .746f, 0f);
        check(guide.slide == progress, "pause freezes transition");
        guide.show(BOOK_ONE, FULL, null, 0f, .02f);
        check(guide.outgoing.key == RIGHT && guide.current.find(LEFT) == null, "reservation prunes normal branch");
        check(guide.remaining == 0 && guide.current.find(AUTO) != null, "no countdown for automatic blows");
        guide.show(BOOK_TWO, FULL, null, 0f, .015f);
        check(guide.outgoing.key == AUTO && guide.previous.page == BOOK_ONE, "interrupt old slide");
        show(CLAW, FULL);
        check(guide.outgoing == null && guide.remaining == 0, "unrelated style must not highlight");
        guide.show(ONE, FULL, null, 2f, .1f);
        guide.show(ONE, FULL, null, .52f, .1f);
        check(Math.abs(guide.fraction - .26f) < .001f, "ring tracks live time");
        guide.show(ONE, FULL, null, 0f, .1f);
        guide.show(ONE, FULL, null, .44f, .1f);
        check(Math.abs(guide.fraction - .22f) < .001f, "hit pause does not refill the same window");
        guide.show(THREE, FULL, null, 2f, .1f);
        guide.show(THREE, FULL, null, 1f, .5f);
        guide.show(RAKE, FULL, null, .92f, .02f);
        check(guide.slide == 1f && guide.fraction < .5f,
                "automatic turn inside a single input window must not reopen or slide the menu");
        guide.show(CROSS, FULL, null, 1.66f, .1f);
        guide.show(CROSS, FULL | SECOND_HAND, null, .82f, .9f);
        check(guide.fraction < .5f, "the two hands share a single opening for the third claw segment");
        guide.show(ONE, FULL, LEFT, 1f, .1f);
        guide.show(ONE, FULL, LEFT, .8f, .2f);
        guide.show(ONE, FULL, LEFT, .71f, .2f);
        check(guide.pulse == 0f && guide.queued == LEFT, "queued input must flash once");
        guide.show(CONTEST, FULL, LEFT, .12f, .05f);
        guide.show(CONTEST, FULL, null, .10f, .02f);
        guide.show(CONTEST, FULL, LEFT, .44f, .02f);
        check(guide.pulse == 1f && guide.fraction == 1f, "successive shield presses each confirm and refill");
        guide.show(RUSH, FULL, null, .005f, .05f);
        check(guide.remaining == 1, "last available fraction still shows 0.01");
        guide.show(RUSH, FULL, null, Float.NaN, .02f);
        check(guide.remaining == 0, "unknown deadline cannot leak NaN");
        guide.reset();
        show(SWORD, FULL);
        check(guide.outgoing == null && guide.slide == 1f, "new pilot has no old animation");
    }

    public static void main(String[] args) {
        routes();
        transitions();
        System.out.println("Wolf combo guide: " + checks + " checks passed");
    }
}
