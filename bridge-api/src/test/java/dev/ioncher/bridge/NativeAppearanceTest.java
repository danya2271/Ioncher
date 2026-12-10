package dev.ioncher.bridge;

import org.junit.Test;
import static org.junit.Assert.*;

public class NativeAppearanceTest {
    @Test public void malformedMorphInputsAreRejectedBeforeBackendDispatch() {
        double[] spec={1080,140,1080,0,1,0}, out=new double[2];
        assertThrows(IllegalArgumentException.class,()->NativeMotion.iconMorph(spec,Double.NaN,out));
        assertThrows(IllegalArgumentException.class,()->NativeMotion.iconMorph(spec,0,out));
        assertThrows(IllegalArgumentException.class,()->NativeMotion.iconMorph(null,140,out));
        assertThrows(IllegalArgumentException.class,()->NativeMotion.iconMorph(spec,140,new double[1]));
        for (int i=0;i<spec.length;i++) {
            double[] malformed=spec.clone(); malformed[i]=Double.POSITIVE_INFINITY;
            assertThrows(IllegalArgumentException.class,()->NativeMotion.iconMorph(malformed,140,out));
        }
        assertArrayEquals(new double[2],out,0);
    }
    @Test public void backdropRejectsUnboundedStateWithoutPartialWrites() {
        double[] state={0,0,0,-1,1}, before=state.clone();
        assertThrows(IllegalArgumentException.class,()->NativeMotion.backdropFrame(state,4,0,600,140,false,false,false));
        assertThrows(IllegalArgumentException.class,()->NativeMotion.backdropFrame(state,0,0,600,0,false,false,false));
        assertThrows(IllegalArgumentException.class,()->NativeMotion.backdropFrame(state,0,Float.NaN,600,140,false,false,false));
        assertArrayEquals(before,state,0);
        for (int i=0;i<state.length;i++) {
            double[] malformed=state.clone(); malformed[i]=Double.NaN;
            assertThrows(IllegalArgumentException.class,()->NativeMotion.backdropFrame(malformed,0,0,600,140,false,false,false));
        }
        state[3]=1.5;
        assertThrows(IllegalArgumentException.class,()->NativeMotion.backdropFrame(state,0,0,600,140,false,false,false));
    }
}
