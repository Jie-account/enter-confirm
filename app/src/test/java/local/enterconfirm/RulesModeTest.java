package local.enterconfirm;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class RulesModeTest {
    @Test
    public void noConfirmationIsOnlyAvailableForShortReturns() {
        assertFalse(Rules.Mode.NONE.availableFor(false));
        assertTrue(Rules.Mode.NONE.availableFor(true));
        assertEquals(Rules.Mode.TAP, Rules.Mode.fromKey("none", false));
        assertEquals(Rules.Mode.NONE, Rules.Mode.fromKey("none", true));
    }
}
