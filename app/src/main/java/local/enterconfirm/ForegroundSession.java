package local.enterconfirm;

import java.util.HashMap;
import java.util.Map;
import java.util.function.LongSupplier;

final class ForegroundSession {
    private final LongSupplier elapsedRealtime;
    private String app;
    private boolean offered;
    private int confirmedReturnMinutes;
    private Map<String, Long> returnDeadlines;

    ForegroundSession(LongSupplier elapsedRealtime) {
        this.elapsedRealtime = elapsedRealtime;
    }

    // 同一次前台停留中的多个窗口事件共用一次确认。
    boolean enter(String packageName) {
        if (packageName.equals(app)) {
            return false;
        }
        leave();
        app = packageName;
        return true;
    }

    boolean offerOnce() {
        if (offered) {
            return false;
        }
        offered = true;
        return true;
    }

    // 每次进入只消费一次凭据，继续后才能开启下一次返回时限。
    boolean takeShortReturn() {
        if (returnDeadlines == null) {
            return false;
        }
        Long deadline = returnDeadlines.remove(app);
        return deadline != null && elapsedRealtime.getAsLong() < deadline;
    }

    void confirm(int returnMinutes) {
        confirmedReturnMinutes = returnMinutes;
    }

    void invalidate(String packageName) {
        if (packageName.equals(app)) {
            confirmedReturnMinutes = 0;
        }
        if (returnDeadlines != null) {
            returnDeadlines.remove(packageName);
        }
    }

    // 确认后以实际离开的时间计算，前台停留再久也不缩短返回时限。
    void leave() {
        if (confirmedReturnMinutes > 0) {
            if (returnDeadlines == null) {
                returnDeadlines = new HashMap<>();
            }
            long deadline = elapsedRealtime.getAsLong() + confirmedReturnMinutes * 60_000L;
            returnDeadlines.put(app, deadline);
        }
        clearForeground();
    }

    void clear() {
        clearForeground();
        returnDeadlines = null;
    }

    private void clearForeground() {
        app = null;
        offered = false;
        confirmedReturnMinutes = 0;
    }
}
