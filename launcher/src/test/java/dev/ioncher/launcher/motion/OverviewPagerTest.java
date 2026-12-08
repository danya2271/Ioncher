package dev.ioncher.launcher.motion;
import org.junit.Test;
import static org.junit.Assert.*;
public class OverviewPagerTest {
    @Test public void snappingUsesDirectionVelocityAndNeverEscapesInventory() {
        var pager = OverviewPager.INSTANCE;
        assertEquals(1, pager.destination(.7f, 0f, 4));
        assertEquals(1, pager.destination(.1f, 2f, 4));
        assertEquals(0, pager.destination(.9f, -2f, 4));
        assertEquals(3, pager.destination(3.1f, 8f, 4));
        assertEquals(0, pager.destination(-.1f, -8f, 4));
        assertEquals(0, pager.destination(0f, 0f, 0));
        assertTrue(pager.stride(1080) < 1080);
    }
    @Test public void rubberBandIsBoundedAndDismissRejectsDownwardAndTinyFlicks() {
        var pager = OverviewPager.INSTANCE;
        assertTrue(pager.drag(-5f, 4) > -.11f);
        assertTrue(pager.drag(8f, 4) < 3.11f);
        assertFalse(pager.dismiss(400, 2000, 1400));
        assertFalse(pager.dismiss(-10, -2000, 1400));
        assertTrue(pager.dismiss(-400, 0, 1400));
        assertTrue(pager.dismiss(-100, -1500, 1400));
    }
    @Test public void olderCardsStackOnLeftAndRetreatWithDepth() {
        var pager = OverviewPager.INSTANCE;
        assertEquals(0, pager.offset(0, 1080), 0);
        assertTrue(pager.offset(1, 1080) < 0);
        assertTrue(pager.offset(-1, 1080) > 0);
        assertTrue(Math.abs(pager.offset(1, 1080)) < 1080 * .76f);
        assertTrue("First neighbor must overlap at least half the centered card",
            Math.abs(pager.offset(1, 1080)) < 1080 * .38f);
        assertTrue(pager.offset(2, 1080) < pager.offset(1, 1080));
        assertTrue(Math.abs(pager.offset(2, 1080) - pager.offset(1, 1080)) < 1080 * .1f);
        assertTrue(pager.scale(2) < pager.scale(1));
        assertTrue(pager.layer(0) > pager.layer(1));
        assertTrue(pager.offset(1.001f, 1080) < pager.offset(1, 1080));
        assertTrue(pager.homeSwipe(-150, 0, 1920));
        assertFalse(pager.homeSwipe(-5, -2000, 1920));
        assertFalse(pager.homeSwipe(300, 2000, 1920));
    }
    @Test public void newerRightCardsAreLargerInFrontAndFollowTheFinger() {
        var pager = OverviewPager.INSTANCE;
        assertTrue(pager.scale(-1) > pager.scale(0));
        assertTrue(pager.scale(0) > pager.scale(1));
        assertTrue(pager.layer(-1) > pager.layer(0));
        assertTrue(pager.layer(0) > pager.layer(1));
        assertTrue(pager.offset(-1,1080) > Math.abs(pager.offset(1,1080)));
        for (float distance = -2; distance < 2; distance += .1f)
            assertTrue("Card moved against the finger", pager.offset(distance-.05f,1080) > pager.offset(distance,1080));
        assertEquals(pager.scale(-.001f), pager.scale(.001f), .001f);
        assertEquals(1, pager.destination(pager.drag(.8f,4),0,4));
    }
}
