package local.enterconfirm;

final class ForegroundSession {
    private String app;
    private boolean offered;

    // 同一次前台停留中的多个窗口事件共用一次确认。
    boolean enter(String packageName) {
        if (!packageName.equals(app)) {
            app = packageName;
            offered = false;
            return true;
        }
        return false;
    }

    boolean offerOnce() {
        if (offered) {
            return false;
        }
        offered = true;
        return true;
    }

    void clear() {
        app = null;
        offered = false;
    }
}
