package dev.ioncher.hook;

import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Parcel;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class ConfiguredEndpointTest {
    private static final class Events implements ConfiguredEndpoint.Events {
        final List<Integer> commands = new ArrayList<>();
        int initialized, authentications;
        IBinder unbound;
        @Override public void authenticate() { authentications++; }
        @Override public void initialized() { initialized++; }
        @Override public void overview(int action, boolean home) { commands.add(action); }
        @Override public void unbind(IBinder reply) { unbound = reply; }
    }
    private static void send(IBinder endpoint, int sdk, int number, java.util.function.Consumer<Parcel> write) throws Exception {
        Parcel data = Parcel.obtain();
        try {
            data.writeInterfaceToken("com.android.systemui.shared.recents." + (sdk >= 36 ? "ILauncherProxy" : "IOverviewProxy"));
            write.accept(data);
            assertTrue(endpoint.transact(IBinder.FIRST_CALL_TRANSACTION + number, data, null, IBinder.FLAG_ONEWAY));
        } finally { data.recycle(); }
    }
    @Test public void versionedWireContractsDispatchInitializeOverviewAndExactFlagWidths() throws Exception {
        for (int sdk : new int[]{34, 35, 36, 37}) {
            var events = new Events();
            IBinder endpoint = ConfiguredEndpoint.create(sdk, events);
            send(endpoint, sdk, 12, data -> data.writeTypedObject(new Bundle(), 0));
            send(endpoint, sdk, 6, data -> {});
            send(endpoint, sdk, 7, data -> data.writeBoolean(false));
            send(endpoint, sdk, 8, data -> { data.writeBoolean(false); data.writeBoolean(true); });
            send(endpoint, sdk, 16, data -> {
                if (sdk == 34) data.writeInt(7); else data.writeLong(1L << 40);
                if (sdk >= 36) data.writeInt(0);
            });
            assertEquals(1, events.initialized);
            assertEquals(List.of(0, 1, 2), events.commands);
            assertTrue(events.authentications >= 10);
            if (sdk >= 36) {
                Binder reply = new Binder();
                send(endpoint, sdk, 35, data -> data.writeStrongBinder(reply));
                assertSame(reply, events.unbound);
            }
        }
    }
    @Test public void ownershipProofRefusesUnknownTruncatedOrCompetingInput() {
        String empty = "Input Dispatcher State:\n Connections:\n Gesture Monitors (implemented as spy windows):\n";
        assertTrue(InputOwnershipProof.released(empty, true));
        assertFalse(InputOwnershipProof.released(empty, false));
        assertFalse(InputOwnershipProof.released("", true));
        for (String competing : List.of("[Gesture Monitor] swipe-up", "recents_animation_input_consumer", "Ioncher Quickstep"))
            assertFalse(InputOwnershipProof.released(empty + competing, true));
    }
}
