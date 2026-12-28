package data.scripts.weapons.mech.vaisaga;

/**
 * 拔刀机.psd 的手绘帧。数字是 pose_NN 的下标，同一帧可用于蓄势或收势。
 * 00~05 共用，06~12 飞刀，13~30 剑气，31~32 乱斩，33~44 爪击。
 * 仅用动作时间触发放招，绝不要求渲染线程刚好画过某一帧。
 */
enum Moci_VaisagaMove {
    KNIFE("knife", 7, new int[] {0,1,2,3,4,5,6,7,8,9,10,11,12,2,1,0}),
    WAVE("wave", 8, new int[] {0,1,2,3,13,14,15,15,16,17,18,19,20,21,22,23,24,25,26,26,27,28,29,30,3,2,1,0}),
    FLURRY("flurry", 9, new int[] {0,1,2,3,13,14,15,15,31,32,31,15,14,13,3,2,1,0}),
    CLAW("claw", 11, new int[] {0,33,34,35,36,37,38,39,40,40,41,42,41,39,38,43,44,0});

    static final String PREFIX = "Moci_Vaisaga_";
    static final int POSES = 45;
    private static final Moci_VaisagaMove[] MOVES = values();
    private static final float FRAME = .05f;
    final String id;
    final int release;
    final int[] poses;

    Moci_VaisagaMove(String suffix, int release, int[] poses) {
        this.id = PREFIX + suffix;
        this.release = release;
        this.poses = poses;
    }

    static Moci_VaisagaMove of(String id) {
        for (Moci_VaisagaMove move : MOVES) if (move.id.equals(id)) return move;
        return null;
    }

    float duration() { return poses.length * FRAME; }

    int tick(float age) { return (int) (age * 20f + .00001f); }

    // 多段剑气相隔三帧；卡顿跨过两次释放时也要各结算一次。
    boolean fires(int tick) { return tick == release || (this == WAVE && tick == release + 3); }

    float turn(float age) {
        return Math.min(1f, Math.min(age * 5f, (duration() - age) * 5f));
    }
}
