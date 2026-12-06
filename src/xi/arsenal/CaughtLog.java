package xi.arsenal;

import com.fs.starfarer.api.Global;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.apache.log4j.Logger;

/**
 * 接住异常又不再往外抛的地方，用它留一条日志，否则出了问题没有任何痕迹。
 * 同一个位置的同一种错误只记第一次（带完整堆栈），所以可以放在每帧都会走到的 catch 里。
 */
final class CaughtLog {
    private static final Logger LOG = Global.getLogger(CaughtLog.class);
    /** 最多记这么多种不同的错误，防止消息里带数字的错误把日志刷满。 */
    private static final int LIMIT = 512;
    private static final Set<String> SEEN = ConcurrentHashMap.newKeySet();

    private CaughtLog() {
    }

    /** @param where 出错的位置，写成“类名.方法名” */
    static void once(String where, Throwable failure) {
        if (SEEN.size() >= LIMIT || !SEEN.add(where + '|' + failure)) return;
        LOG.warn("[MOCI-CAUGHT] " + where + " 接住了异常，按原有的退路继续运行: " + failure, failure);
    }
}
