package dev.ioncher.hook;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class QuickSwitchControllerTest {
    private static final class Fixture implements QuickSwitchController.Tasks {
        List<Integer> recent = List.of(10,20,30,40);
        final List<Integer> launched = new ArrayList<>(), directions = new ArrayList<>();
        final ArrayDeque<Runnable> scheduled = new ArrayDeque<>();
        int foreground = 10;
        long now = 100;
        boolean allowed = true;
        final QuickSwitchController controller = new QuickSwitchController(this,
            (action, delay) -> scheduled.addLast(action), () -> now);
        @Override public boolean allowed() { return allowed; }
        @Override public List<Integer> recent() { return recent; }
        @Override public int foreground() { return foreground; }
        @Override public boolean launch(int task, int direction) {
            launched.add(task); directions.add(direction); return true;
        }
        void focused(int task, List<Integer> mru) {
            foreground = task; recent = mru; now += 16;
            assertFalse(scheduled.isEmpty()); scheduled.removeFirst().run();
        }
    }
    @Test public void oppositeGestureBeforeFocusChangeReturnsToOriginalNeighbour() {
        var f = new Fixture();
        f.controller.request(1); f.controller.request(-1);
        assertEquals(List.of(20), f.launched);
        f.focused(20,List.of(20,10,30,40));
        assertEquals(List.of(20,10), f.launched);
        assertEquals(List.of(1,-1), f.directions);
        f.focused(10,List.of(10,20,30,40));
        f.now += 60000; f.controller.request(1);
        assertEquals(List.of(20,10,20), f.launched);
    }
    @Test public void repeatedSameDirectionWalksOlderCardsAndReverseWalksBack() {
        var f = new Fixture();
        f.controller.request(1); f.controller.request(1); f.controller.request(-1);
        f.focused(20,List.of(20,10,30,40));
        assertEquals(List.of(20,30), f.launched);
        f.focused(30,List.of(30,20,10,40));
        assertEquals(List.of(20,30,20), f.launched);
        f.focused(20,List.of(20,30,10,40));
        f.now += 120000; f.controller.request(-1);
        assertEquals(List.of(20,30,20,10), f.launched);
    }
    @Test public void timeoutForegroundInterventionAndClientLossDiscardQueuedGestures() {
        for (int mode=0;mode<3;mode++) {
            var f = new Fixture(); f.controller.request(1); f.controller.request(1);
            if(mode==0)f.now+=1100;
            else if(mode==1)f.foreground=40;
            else f.allowed=false;
            f.scheduled.removeFirst().run();
            assertEquals(List.of(20), f.launched);
            f.allowed=true; f.foreground=10; f.controller.request(1);
            assertEquals(List.of(20,20),f.launched);
        }
    }
    @Test public void resetInvalidatesOldAcknowledgementAndQueueIsBounded() {
        var f = new Fixture(); f.controller.request(1);
        Runnable stale=f.scheduled.removeFirst();
        for(int i=0;i<100;i++)f.controller.request(1);
        f.controller.reset();f.controller.request(1);stale.run();
        assertEquals(List.of(20,20),f.launched);
        f.focused(20,List.of(20,10,30,40));
        assertEquals(List.of(20,20),f.launched);
        assertThrows(IllegalArgumentException.class,()->f.controller.request(0));
    }
}
