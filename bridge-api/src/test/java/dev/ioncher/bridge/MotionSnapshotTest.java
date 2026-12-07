package dev.ioncher.bridge;

import org.junit.Test;
import static org.junit.Assert.*;

public class MotionSnapshotTest {
    private double[] valid() { return new double[]{100, -200, 300, 50, 700, 200, 1400, -50, 1, 0, .6, 1, 24, -5}; }
    @Test public void snapshotIsBoundedBeforeTheAnimationWorkerReceivesIt() {
        MotionSnapshot.validate(valid());
        assertThrows(IllegalArgumentException.class, () -> MotionSnapshot.validate(null));
        assertThrows(IllegalArgumentException.class, () -> MotionSnapshot.validate(new double[15]));
        for (int i = 0; i < 14; i++) {
            double[] sample = valid(); sample[i] = Double.NaN;
            assertThrows(IllegalArgumentException.class, () -> MotionSnapshot.validate(sample));
        }
        for (int channel : new int[]{1, 3, 5, 7, 9, 11, 13}) {
            double[] sample = valid(); sample[channel] = 100001;
            assertThrows(IllegalArgumentException.class, () -> MotionSnapshot.validate(sample));
        }
        for (int channel : new int[]{8, 10, 12}) {
            double[] sample = valid(); sample[channel] = -1;
            assertThrows(IllegalArgumentException.class, () -> MotionSnapshot.validate(sample));
        }
        double[] empty = valid(); empty[4] = empty[0];
        assertThrows(IllegalArgumentException.class, () -> MotionSnapshot.validate(empty));
    }
}
