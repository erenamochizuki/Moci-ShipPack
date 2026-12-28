package wolf;

import static wolf.WolfComboGuide.Key.*;
import static wolf.WolfComboGuide.Page.*;

/**
 * 玩家出招表。只描述可见的两层分支，不接管输入、计时或命中判定。
 * 只在页面或可用条件改变时重排，前一页保留到左移动画结束。
 */
final class WolfComboGuide {
    static final int TARGET = 1, LIGHT = 2, TAIL = 4, CHASE = 8, GIANT = 16, RELEASED = 32,
            SWORD_MODE = 64, MACE_MODE = 128, NO_LINK = 256, HOLDING = 512,
            TOO_EARLY = 1024, SECOND_HAND = 2048, CAST_FIRST = 4096, CAST_SECOND = 8192, CAST_THIRD = 16384;
    static final float SLIDE_SECONDS = .35f;

    enum Key {
        W_LEFT("W",1), W_RIGHT("W",2), SIDE_LEFT("A/D",1), SIDE_RIGHT("A/D",2),
        S_LEFT("S",1), S_RIGHT("S",2), LEFT("",1), RIGHT("",2),
        S_SPACE("S+空格",0), SPACE("空格",0), ONE_HELD("按住 1",0),
        AUTO("自动"), HIT("命中"), END("收招"), WAIT("等待"), NEAR("靠近");

        final String label;
        final int mouse;
        Key(String label) { this(label, -1); }
        Key(String label, int mouse) { this.label = label; this.mouse = mouse; }
        boolean manual() { return mouse >= 0; }
    }

    enum Page {
        MACE("战锤起手"), CLAW("利爪起手"), SWORD("巨剑起手"),
        ONE("左挥与返挥","单手",1,4), TWO("回旋重锤","单手",2,4),
        THREE("锤柄穿刺侧划","单手",3,4), RAKE("转身挥锤","单手",3,4),
        FOUR("右手连砸","单手",4,4), LIFT("右手再砸","单手",4,4), SLAM("外展蓄力重砸","单手",4,4),
        BOOK_ONE("左挥与返挥","单手",1,4), BOOK_TWO("回旋重锤","单手",2,4),
        BOOK_THREE("锤柄穿刺侧划","单手",3,4), BOOK_RAKE("转身挥锤","单手",3,4),
        FINISH_ONE("双手往返挥锤","派生",1,2), FINISH_TWO("右势镜像锤","派生",2,2),
        HEAVY_ONE("往返挥锤","重锤",1,3), HEAVY_TWO("蓄力镜像锤","重锤",2,3),
        HEAVY_THREE("旋身收尾","重锤",3,3),
        CHASE_1("起锤击飞","追击",1,8), CHASE_2("返挥","追击",2,8), CHASE_3("再击飞","追击",3,8),
        CHASE_4("右侧二砸","追击",4,8), CHASE_5("右侧三砸","追击",5,8), CHASE_6("右侧四砸","追击",6,8),
        CHASE_7("双手追击","追击",7,8), CHASE_8("旋身截停","追击",8,8),
        TETHER("尾刃牵引"), TETHER_LIGHT("拖回击飞"), TETHER_HEAVY("蓄力旋身锤"),
        THROW("投锤蓄势"), LOOSE("战锤离手"), HOOK("尾刃追锤"), FETCH("尾刃回收"), CATCH("握住锤柄"),
        RUSH("冲刺抓握","前冲",1,4), CROSS("交替横扫","前冲",2,4),
        FRENZY("疯狂爪击","前冲",3,4), EXTRA_ONE("疯狂爪击","前冲",3,4),
        EXTRA_TWO("疯狂爪击","前冲",3,4), EXTRA_THREE("疯狂爪击","前冲",3,4),
        RIP("飞扑蓄力撕裂","前冲",4,4), POUNCE("纯爪飞扑","后向",1,2), SWEEP("全力挥爪","后向",2,2),
        GRIP("擒拿殴打","侧向",1,2), TEAR("擒拿收尾","侧向",2,2),
        CLAW_LOOP("疯狂爪击"), GUNS("双侧手炮"), GUN_TAIL("尾刃协同"), VOLLEY("交替追射"),
        BURST("手炮展开"), CHARGING("交替突进"), CLOSE("近身截击"), CUT("尾刃穿刺"),
        SWORD_1("疯狂横斩"), SWORD_2("投剑牵引"), SWORD_3("回旋追刺"),
        SWORD_4("蓄力旋身斩"), SWORD_5("双旋投剑"), SWORD_6("双旋追刺"),
        GUARD("横锤架防"), PARRY("偏折炮弹"), EVADE("紧急闪避"), CONTEST("撕开护盾"),
        CAST("尾刃出击"), APPROACH("接近目标"), RECOVERY("收势"), DISABLED("机体受限"),
        CHANGE("切换武装"), MISSED("抓空收势"), REST("恢复架势");

        final String title, step;
        final int index, count;
        private Edge[] choices = new Edge[0];

        Page(String title) { this(title, "", 0, 0); }
        Page(String title, String chain, int index, int count) {
            this.title = title;
            this.index = index;
            this.count = count;
            step = index == 0 ? "" : chain + " " + index + "/" + count;
        }

        boolean booked() { return this == BOOK_ONE || this == BOOK_TWO || this == BOOK_THREE || this == BOOK_RAKE; }
        boolean root() { return this == MACE || this == CLAW || this == SWORD; }
    }

    record Edge(Key key, String label, Page next) {}
    private static Edge edge(Key key, String name, Page page) { return new Edge(key, name, page); }
    private static Edge follow(Key key, Page page) { return edge(key, page.title, page); }
    private static Edge[] list(Edge... edges) { return edges; }
    private static final Edge[] RECOVER = list(follow(END, REST));
    private static final Edge[] HEAVY_TETHER = list(follow(HIT, TETHER_HEAVY));
    private static final Edge[] NO_TAIL = list(follow(S_RIGHT, VOLLEY));
    private static final Edge[] PICK_UP = list(edge(NEAR, "拾取战锤", CATCH));
    private static final Edge[] REEL_IN = list(edge(S_SPACE, "尾刃回收", FETCH));
    private static final Edge[] GIANT_RETURN = list(edge(RIGHT, "收回巨锤", FETCH), REEL_IN[0]);
    private static final Edge[] GIANT_CHASE = list(GIANT_RETURN[0], follow(S_RIGHT, HOOK), REEL_IN[0]);
    private static final Edge[] CLAW_START = list(follow(W_LEFT, RUSH), follow(S_LEFT, POUNCE), follow(SIDE_LEFT, GRIP));
    private static final Edge[] CLAW_SECOND = list(follow(W_LEFT, CROSS), follow(S_LEFT, SWEEP), follow(SIDE_LEFT, TEAR));
    private static final Edge[] CLAW_THIRD = list(follow(W_LEFT, FRENZY), follow(S_LEFT, POUNCE), follow(SIDE_LEFT, GRIP));
    private static final Edge[] CLAW_LAST = list(edge(W_LEFT, "蓄力撕裂", RIP), CLAW_START[1], CLAW_START[2]);
    private static final Edge[] HAMMER_FOLLOW = list(edge(W_LEFT, "单手挥锤", ONE), edge(SIDE_LEFT, "侧向追击", CHASE_1), follow(S_LEFT, TETHER));
    private static final Edge[] TO_MACE = list(follow(AUTO, MACE));
    private static final Edge[] TO_CLAW = list(follow(AUTO, CLAW));
    private static final Edge[] TO_SWORD = list(follow(AUTO, SWORD));
    private static final Edge[] WAIT_REPEAT = list(edge(WAIT, "等待续击", CLAW_LOOP));

    static {
        MACE.choices = list(edge(W_LEFT, "单手挥锤", ONE), edge(W_RIGHT, "双手重锤", HEAVY_ONE),
                edge(SIDE_LEFT, "侧向追击", CHASE_1), follow(S_LEFT, TETHER), edge(S_RIGHT, "投锤", THROW),
                edge(ONE_HELD, "投出巨锤", THROW));
        ONE.choices = list(follow(LEFT, TWO), edge(RIGHT, "预约双手", BOOK_ONE));
        TWO.choices = list(edge(LEFT, "锤柄突刺", THREE), edge(RIGHT, "预约双手", BOOK_TWO));
        THREE.choices = RAKE.choices = list(follow(LEFT, FOUR), edge(RIGHT, "双手收尾", BOOK_THREE));
        FOUR.choices = list(follow(AUTO, LIFT));
        LIFT.choices = list(follow(AUTO, SLAM));
        BOOK_ONE.choices = list(follow(AUTO, BOOK_TWO));
        BOOK_TWO.choices = list(edge(AUTO, "锤柄突刺", BOOK_THREE));
        BOOK_THREE.choices = BOOK_RAKE.choices = list(edge(AUTO, "双手收尾", FINISH_ONE));
        FINISH_ONE.choices = list(follow(AUTO, FINISH_TWO));
        HEAVY_ONE.choices = list(follow(AUTO, HEAVY_TWO));
        HEAVY_TWO.choices = list(follow(AUTO, HEAVY_THREE));
        CHASE_1.choices = list(follow(HIT, CHASE_2));
        CHASE_2.choices = list(follow(HIT, CHASE_3));
        CHASE_3.choices = list(follow(HIT, CHASE_4));
        CHASE_4.choices = list(follow(HIT, CHASE_5));
        CHASE_5.choices = list(follow(HIT, CHASE_6));
        CHASE_6.choices = list(follow(HIT, CHASE_7));
        CHASE_7.choices = list(follow(HIT, CHASE_8));
        TETHER.choices = list(follow(HIT, TETHER_LIGHT));
        THROW.choices = list(follow(AUTO, LOOSE));
        LOOSE.choices = list(follow(RIGHT, HOOK), REEL_IN[0]);
        HOOK.choices = list(edge(AUTO, "握锤截击", CATCH));
        FETCH.choices = list(follow(AUTO, CATCH));

        CLAW.choices = list(CLAW_START[0], CLAW_START[1], CLAW_START[2], follow(LEFT, CLAW_LOOP),
                edge(S_RIGHT, "手炮连射", GUNS), edge(W_RIGHT, "手炮突进", BURST));
        RUSH.choices = POUNCE.choices = GRIP.choices = CLAW_SECOND;
        CROSS.choices = SWEEP.choices = TEAR.choices = CLAW_THIRD;
        FRENZY.choices = list(edge(RIGHT, "追加爪击", EXTRA_ONE), CLAW_LAST[0], CLAW_LAST[1], CLAW_LAST[2]);
        EXTRA_ONE.choices = list(edge(LEFT, "追加爪击", EXTRA_TWO), CLAW_LAST[0], CLAW_LAST[1], CLAW_LAST[2]);
        EXTRA_TWO.choices = list(edge(RIGHT, "追加爪击", EXTRA_THREE), CLAW_LAST[0], CLAW_LAST[1], CLAW_LAST[2]);
        EXTRA_THREE.choices = CLAW_LAST;
        RIP.choices = CLAW_START;
        CLAW_LOOP.choices = list(edge(LEFT, "继续爪击", CLAW_LOOP));
        GUNS.choices = list(follow(S_RIGHT, GUN_TAIL));
        GUN_TAIL.choices = NO_TAIL;
        BURST.choices = list(follow(AUTO, CHARGING));
        CHARGING.choices = list(follow(AUTO, CLOSE));
        CLOSE.choices = list(follow(AUTO, CUT));
        SWORD.choices = list(follow(LEFT, SWORD_1), follow(S_LEFT, SWORD_2), follow(SIDE_LEFT, SWORD_3),
                follow(RIGHT, SWORD_4), follow(S_RIGHT, SWORD_5), follow(SIDE_RIGHT, SWORD_6));
        GUARD.choices = list(edge(W_LEFT, "挥锤反击", ONE), edge(SIDE_LEFT, "侧向追击", CHASE_1), follow(S_LEFT, TETHER));
        PARRY.choices = CLAW_START;
        CAST.choices = CLAW_START;
        EVADE.choices = CLAW_START;
        CONTEST.choices = list(edge(LEFT, "连续撕扯", CONTEST), edge(SPACE, "尾刃穿刺", CAST));
        DISABLED.choices = list(edge(WAIT, "恢复控制", REST));
        APPROACH.choices = list(edge(WAIT, "抵达目标", REST));
    }

    private static Edge[] choices(Page page, int flags) {
        if ((flags & NO_LINK) != 0) return RECOVER;
        if (page == CLAW_LOOP && (flags & TOO_EARLY) != 0) return WAIT_REPEAT;
        if (page == CAST) {
            if ((flags & CAST_FIRST) != 0) return CLAW_SECOND;
            if ((flags & CAST_SECOND) != 0) return CLAW_THIRD;
            if ((flags & CAST_THIRD) != 0) return CLAW_LAST;
            if ((flags & MACE_MODE) != 0) return HAMMER_FOLLOW;
        }
        if (page == EVADE && (flags & MACE_MODE) != 0) return RECOVER;
        if (page == TETHER && (flags & LIGHT) == 0) return HEAVY_TETHER;
        if (page == GUNS && (flags & TAIL) == 0) return NO_TAIL;
        if (page == LOOSE) {
            if ((flags & TAIL) == 0) return PICK_UP;
            if ((flags & GIANT) != 0) return (flags & CHASE) != 0 ? GIANT_CHASE : GIANT_RETURN;
            if ((flags & CHASE) == 0) return REEL_IN;
        }
        return page.choices.length == 0 ? RECOVER : page.choices;
    }

    static final class Row {
        Key key;
        String label;
        Page next;
        Edge[] children;
        int y, firstChild, groupStart, groupEnd;
    }

    static final class Menu {
        Page page;
        int flags, size;
        final Row[] rows = new Row[6];
        Menu() {
            for (int i = 0; i < rows.length; i++) rows[i] = new Row();
        }
        Row find(Key key) {
            for (int i = 0; i < size; i++) if (rows[i].key == key) return rows[i];
            return null;
        }
        void fill(Page next, int conditions) {
            page = next;
            flags = conditions;
            size = 0;
            for (Edge choice : choices(next, flags)) {
                if (choice.next == CHASE_1 && (flags & TARGET) == 0) continue;
                if (choice.next == TETHER && (flags & (TARGET | TAIL)) != (TARGET | TAIL)) continue;
                if (choice.next == BURST && (flags & LIGHT) == 0) continue;
                if (choice.next == CAST && (flags & TAIL) == 0) continue;
                if (choice.key == ONE_HELD && (flags & GIANT) == 0) continue;
                Row row = rows[size++];
                row.key = choice.key;
                row.label = choice.label;
                row.next = choice.next;
                row.children = switch (choice.next) {
                    case REST -> (flags & SWORD_MODE) != 0 ? TO_SWORD : (flags & MACE_MODE) != 0 ? TO_MACE : TO_CLAW;
                    case THROW -> (flags & GIANT) != 0 ? GIANT_RETURN : LOOSE.choices;
                    case CLAW_LOOP -> CLAW_LOOP.choices;
                    default -> choices(choice.next, flags);
                };
            }
            // 共用派生只画一次。三种方向的爪击在命中后能互相换向。
            int top = 0;
            for (int start = 0; start < size;) {
                int end = start;
                while (end + 1 < size && rows[end + 1].children == rows[start].children) end++;
                int links = rows[start].children.length;
                int height = Math.max((end - start + 1) * 42 - 6, links * 29 - 3);
                int middle = top + height / 2;
                for (int i = start; i <= end; i++) {
                    Row row = rows[i];
                    row.y = middle + (i - start) * 42 - (end - start) * 21;
                    row.firstChild = middle - (links - 1) * 29 / 2;
                    row.groupStart = start;
                    row.groupEnd = end;
                }
                top += height + 6;
                start = end + 1;
            }
        }
    }

    Menu current = new Menu(), previous = new Menu();
    Row outgoing;
    Key queued;
    int remaining;
    float slide = 1f, pulse, fraction;
    private float window;

    void reset() {
        current.page = previous.page = null;
        current.size = previous.size = 0;
        queued = null;
        outgoing = null;
        slide = 1f;
        window = fraction = pulse = 0;
        remaining = 0;
    }

    void show(Page page, int flags, Key input, float seconds, float dt) {
        boolean sameWindow = (current.page == THREE && page == RAKE)
                || (current.page == BOOK_THREE && page == BOOK_RAKE);
        boolean changed = current.page != page && !sameWindow;
        if (changed) {
            Menu old = current;
            current = previous;
            previous = old;
            outgoing = null;
            for (int i = 0; i < old.size; i++) {
                Row row = old.rows[i];
                if (row.next == page || row.next == BOOK_THREE && page == BOOK_RAKE) {
                    outgoing = row;
                    break;
                }
            }
            if (page == THROW && queued == ONE_HELD) outgoing = old.find(ONE_HELD);
            slide = old.page == null ? 1f : 0f;
            window = 0f;
        } else {
            slide = Math.min(1f, slide + dt * (1f / SLIDE_SECONDS));
            if (slide >= 1f) outgoing = null;
        }
        if (sameWindow || changed || flags != current.flags) current.fill(page, flags);
        pulse = input != null && (changed || input != queued) ? 1f : Math.max(0, pulse - dt * 4f);
        queued = input;
        if (seconds > 0 && Float.isFinite(seconds)) {
            window = Math.max(window, seconds);
            fraction = seconds / window;
            remaining = Math.max(1, (int)Math.ceil(seconds * 100f - .0001f));
        } else {
            remaining = 0;
            fraction = 0;
        }
    }
}
