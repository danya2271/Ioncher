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
    @Test public void homeAnchorIsBoundedAndEndpointAtIconIsAlwaysZero() {
        double[] state={1,1,32768,1,1};
        NativeMotion.backdropFrame(state,1,0,140,140,true,false,true);
        assertEquals(0,state[0],0);
        state[2]=32769;
        double[] before=state.clone();
        assertThrows(IllegalArgumentException.class,()->NativeMotion.backdropFrame(state,1,0,500,140,true,false,true));
        assertArrayEquals(before,state,0);
        state[2]=2;state[3]=0;
        assertThrows(IllegalArgumentException.class,()->NativeMotion.backdropFrame(state,0,0,500,140,false,false,false));
        state[2]=0;state[3]=1;
        NativeMotion.backdropFrame(state,1,0,140,140,true,false,true);
        assertEquals(0,state[0],0);
    }

}
