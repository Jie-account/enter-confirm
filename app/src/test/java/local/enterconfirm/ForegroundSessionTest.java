package local.enterconfirm;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class ForegroundSessionTest {
    private static final String APP = "example.app";
    private static final String OTHER_APP = "example.other";
    private static final String HOME = "example.home";
    private static final long MINUTE = 60_000L;

    private long now;
    private int clockReads;
    private final ForegroundSession session = new ForegroundSession(() -> {
        clockReads++;
        return now;
    });

    @Test
    public void firstEntryAndExistingRulesDoNotReadClock() {
        assertTrue(session.enter(APP));
        assertTrue(session.offerOnce());
        assertFalse(session.takeShortReturn());
        assertFalse(session.enter(APP));
        assertFalse(session.offerOnce());
        session.enter(HOME);
        assertFalse(enterForConfirmation(APP));
        assertEquals(0, clockReads);
    }

    @Test
    public void shortReturnStartsWhenLeavingConfirmedApp() {
        assertFalse(enterForConfirmation(APP));
        session.confirm(5);
        now += 20 * MINUTE;
        assertFalse(session.enter(APP));
        assertFalse(session.offerOnce());
        session.enter(HOME);
        now += 5 * MINUTE - 1;
        assertTrue(enterForConfirmation(APP));
    }

    @Test
    public void reachingDeadlineUsesInitialRule() {
        enterForConfirmation(APP);
        session.confirm(1);
        session.enter(HOME);
        now += MINUTE;
        assertFalse(enterForConfirmation(APP));
    }

    @Test
    public void leavingWithoutConfirmingDoesNotGrantAnotherShortReturn() {
        assertFalse(enterForConfirmation(APP));
        session.enter(HOME);
        assertFalse(enterForConfirmation(APP));
        session.confirm(5);
        session.enter(HOME);
        assertTrue(enterForConfirmation(APP));
        session.enter(HOME);
        assertFalse(enterForConfirmation(APP));
    }

    @Test
    public void confirmingShortReturnGrantsNewWindowOnNextLeave() {
        enterForConfirmation(APP);
        session.confirm(1);
        session.enter(HOME);
        now += MINUTE - 1;
        assertTrue(enterForConfirmation(APP));
        session.confirm(1);
        session.enter(HOME);
        now += MINUTE - 1;
        assertTrue(enterForConfirmation(APP));
    }

    @Test
    public void appsKeepIndependentDeadlines() {
        enterForConfirmation(APP);
        session.confirm(1);
        assertFalse(enterForConfirmation(OTHER_APP));
        session.confirm(5);
        session.enter(HOME);
        now += 2 * MINUTE;
        assertFalse(enterForConfirmation(APP));
        assertTrue(enterForConfirmation(OTHER_APP));
    }

    @Test
    public void screenOffEndsStayWithoutClearingOtherDeadlines() {
        enterForConfirmation(OTHER_APP);
        session.confirm(5);
        enterForConfirmation(APP);
        session.confirm(1);
        session.leave();
        now += MINUTE - 1;
        session.leave();
        now++;
        assertFalse(enterForConfirmation(APP));
        assertTrue(enterForConfirmation(OTHER_APP));
    }

    @Test
    public void clearingSessionDiscardsDeadlinesAndCurrentConfirmation() {
        enterForConfirmation(APP);
        session.confirm(5);
        enterForConfirmation(OTHER_APP);
        session.confirm(5);
        session.clear();
        assertFalse(enterForConfirmation(APP));
        assertFalse(enterForConfirmation(OTHER_APP));
    }

    @Test
    public void changedRulesInvalidateOnlyTheChangedApp() {
        enterForConfirmation(APP);
        session.confirm(5);
        enterForConfirmation(OTHER_APP);
        session.confirm(5);
        session.invalidate(APP);
        assertFalse(enterForConfirmation(APP));
        assertTrue(enterForConfirmation(OTHER_APP));
        session.confirm(5);
        session.invalidate(OTHER_APP);
        session.enter(HOME);
        assertFalse(enterForConfirmation(OTHER_APP));
    }

    private boolean enterForConfirmation(String packageName) {
        assertTrue(session.enter(packageName));
        assertTrue(session.offerOnce());
        return session.takeShortReturn();
    }
}
