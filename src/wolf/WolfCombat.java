package wolf;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;

public final class WolfCombat {
    static final float BUFFER_SECONDS = .48f;
    static final float CHORD_SECONDS = .045f;
    public enum Style { IDLE, CLAW, CANNON, MACE }
    public enum Button { ATTACK, SPECIAL }
    public enum Direction {
        NEUTRAL(0,0), FRONT(1,0), BACK(-1,0), LEFT(0,1), RIGHT(0,-1),
        FRONT_LEFT(1,1), FRONT_RIGHT(1,-1), BACK_LEFT(-1,1), BACK_RIGHT(-1,-1), STRAFE_LEFT(0,1), STRAFE_RIGHT(0,-1);
        public final int forward, left;
        Direction(int forward, int left) { this.forward = forward; this.left = left; }
        public static Direction of(int forward, int left) {
            for (Direction direction : values()) {
                if (direction.forward == Integer.signum(forward) && direction.left == Integer.signum(left)) return direction;
            }
            return NEUTRAL;
        }
    }
    public interface Effect { void run(); }
    public interface AimedEffect { void run(WolfAim aim); }
    interface AimProvider { WolfAim resolve(Style style, float projectileSpeed, Button button); }
    public interface TrainingStep { void show(int step, Style style, Button button, Direction direction); }
    public static final class Move {
        public final String id;
        final float startup, duration, linkWindow;
        final AimedEffect onActive;
        final float projectileSpeed;
        public Move(String id, float startup, float duration, float linkWindow, Effect onActive) {
            this(id, startup, duration, linkWindow, -1f, checked(onActive));
        }
        private static AimedEffect checked(Effect effect) {
            if (effect == null) throw new IllegalArgumentException("Missing move effect");
            return aim -> effect.run();
        }
        public Move(String id, float startup, float duration, float linkWindow, float projectileSpeed, AimedEffect onActive) {
            if (id.isEmpty() || startup < 0 || duration < startup || linkWindow < 0 || !Float.isFinite(projectileSpeed) || onActive == null) throw new IllegalArgumentException(id);
            this.id = id;
            this.startup = startup;
            this.duration = duration;
            this.linkWindow = linkWindow;
            this.onActive = onActive;
            this.projectileSpeed = projectileSpeed;
        }
    }
    private static final class Intent {
        final Style style;
        final Button button;
        Direction direction;
        float life, chordTime;
        Intent(Style style, Button button, Direction direction, float life) {
            this.style = style; this.button = button; this.direction = direction; this.life = life;
            chordTime = direction == Direction.NEUTRAL ? CHORD_SECONDS : 0f;
        }
    }
    private final Map<String, Move> routes = new HashMap<>();
    private final ArrayDeque<Intent> buffer = new ArrayDeque<>();
    private final TrainingStep training;
    private final AimProvider aiming;
    private Style currentStyle;
    private Button currentButton;
    private Style style = Style.IDLE;
    private Move current;
    private float age, remainingLink;
    private boolean active;
    private boolean released;
    private String previous = "";
    private int chainStep;
    public WolfCombat() { this(null); }
    public WolfCombat(TrainingStep training) { this(training, null); }
    WolfCombat(TrainingStep training, AimProvider aiming) { this.training = training; this.aiming = aiming; }
    public Style style() { return style; }
    public boolean released() { return released; }
    public void setReleased(boolean value) {
        released = value;
    }
    public void select(Style selected) {
        if (style != selected) buffer.clear();
        style = selected;
    }
    private static String key(String previous, Style style, Button button, Direction direction) {
        return previous + "/" + style + "/" + button + "/" + direction;
    }
    public void bind(String after, Style style, Button button, Direction direction, Move move) {
        routes.put(key(after, style, button, direction), move);
    }
    public void bindReleased(Style style, Direction direction, Move move) {
        routes.put("released/" + key("", style, Button.ATTACK, direction), move);
    }
    boolean hasRootMove(Button button,Direction direction){
        return routes.containsKey(key("",style,button,direction));
    }
    public void press(Button button, Direction direction) {
        if (style == Style.IDLE) return;
        Intent last=buffer.peekLast();
        if(last!=null && last.button==button && last.style==style && last.direction==direction){
            last.life=BUFFER_SECONDS;
            return;
        }
        if(buffer.size()==3)buffer.removeFirst();
        buffer.addLast(new Intent(style,button,direction,BUFFER_SECONDS));
    }
    public void chord(Direction direction) {
        chord(direction, direction);
    }
    void chord(Direction attackDirection, Direction specialDirection) {
        Intent last = buffer.peekLast();
        if (last == null) return;
        Direction direction = last.button == Button.ATTACK ? attackDirection : specialDirection;
        if (last.chordTime > 0f && direction != Direction.NEUTRAL) {
            last.direction = direction;
            last.chordTime = 0f;
        }
    }
    public void clearInput() { buffer.clear(); }
    boolean hasBodyMove() {
        return current != null;
    }
    Direction bufferedAttack() {
        for (Intent intent : buffer) if (intent.button == Button.ATTACK) return intent.direction;
        return null;
    }
    Button takeMaceFollowup() {
        Button followup = null;
        for (Intent intent : buffer) {
            if (intent.style == Style.MACE && followup != Button.SPECIAL) followup = intent.button;
        }
        buffer.clear();
        return followup;
    }
    void finishSegmentedMove() {
        if (current != null && current.duration == Float.POSITIVE_INFINITY) age = current.duration;
    }
    void finishGrapple() {
        if (current != null && (current.id.equals("clawGrappleRight") || current.id.equals("clawGrappleLeft") || current.id.equals("clawDismemberRight") || current.id.equals("clawDismemberLeft"))) age = current.duration;
    }
    void advanceSweepRecovery(float extra) {
        if(current!=null && current.id.equals("clawSweep"))age+=extra;
    }
    boolean consumeClawRepeat(float cycleDuration) {
        Intent next = buffer.peekFirst();
        if (current == null || !current.id.equals("clawSweep") || next == null || next.chordTime > 0f ||
            next.style != Style.CLAW || next.button != Button.ATTACK || next.direction != Direction.NEUTRAL) return false;
        buffer.removeFirst();
        age -= cycleDuration;
        return true;
    }
    public void interrupt() {
        clearInput(); current = null; previous = ""; remainingLink = 0f; chainStep = 0;
    }
    public void advance(float seconds, boolean equipped) { advance(seconds,equipped,1f); }
    void advance(float seconds, boolean equipped,float attackRate) {
        for (Intent intent : buffer) intent.chordTime -= seconds;
        if (current != null) {
            age += seconds*attackRate;
            if (!active && age >= current.startup) activate();
            if (age >= current.duration) {
                previous = current.id; remainingLink = current.linkWindow; current = null;
            }
        } else if (equipped) {
            remainingLink -= seconds;
            if (remainingLink <= 0f) previous = "";
        }
        if (!equipped) return;
        if (current != null) {
            for (Intent intent : buffer) intent.life -= seconds;
            while (!buffer.isEmpty() && buffer.peekFirst().life <= 0f) buffer.removeFirst();
            return;
        }
        while (!buffer.isEmpty()) {
            if (buffer.peekFirst().chordTime > 0f) return;
            Intent intent = buffer.removeFirst();
            if (intent.style == Style.CLAW && intent.button == Button.SPECIAL &&
                    intent.direction == Direction.BACK) continue;
            Direction route = intent.direction;
            String root = key("", intent.style, intent.button, route);
            boolean special = released && intent.style == Style.CLAW && intent.button == Button.ATTACK && (intent.direction == Direction.FRONT ||
                intent.direction == Direction.BACK || intent.direction == Direction.LEFT || intent.direction == Direction.RIGHT);
            if (special) root = "released/" + root;
            Move move = special || previous.isEmpty() ? null : routes.get(key(previous, intent.style, intent.button, route));
            boolean continues = move != null;
            if (move == null) move = routes.get(root);
            if (move == null && training != null && intent.style != Style.MACE) {
                continues = !previous.isEmpty();
                move = new Move(root, 0f, .18f, .45f, intent.button == Button.ATTACK ? 0f : -1f,
                    aim -> training.show(chainStep, intent.style, intent.button, intent.direction));
            }
            if (move == null) continue;
            chainStep = continues ? chainStep + 1 : 1;
            current = move; currentStyle = intent.style; currentButton = intent.button; age = 0f; active = false;
            if (move.startup == 0f) activate();
            break;
        }
    }
    private void activate() {
        active = true;
        WolfAim aim = aiming == null ? null : aiming.resolve(currentStyle, current.projectileSpeed, currentButton);
        current.onActive.run(aim);
    }
}
