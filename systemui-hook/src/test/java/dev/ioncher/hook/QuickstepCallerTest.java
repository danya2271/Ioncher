package dev.ioncher.hook;

import org.junit.Test;
import static org.junit.Assert.*;

public class QuickstepCallerTest {
    @Test public void acceptsOnlyTheConfiguredQuickstepUid() {
        QuickstepCaller.authenticate(10023, 10023);
        assertThrows(SecurityException.class, () -> QuickstepCaller.authenticate(10023, 10024));
        assertThrows(SecurityException.class, () -> QuickstepCaller.authenticate(-1, 10023));
        assertThrows(SecurityException.class, () -> QuickstepCaller.authenticate(10023, -1));
    }
}
