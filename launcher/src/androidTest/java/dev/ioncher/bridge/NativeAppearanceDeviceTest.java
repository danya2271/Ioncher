package dev.ioncher.bridge;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

/** Explicit JNI parity in each process; fallback alone must not satisfy the tests. */
@RunWith(AndroidJUnit4.class)
public class NativeAppearanceDeviceTest {
    @Test public void nativeIconBlendAndCornersMatchReferenceAcrossReversals() {
        assertTrue("JNI unavailable", NativeMotion.available());
        double[] actual = new double[2], expected = new double[2];
        for (double icon : new double[]{48,140,200}) {
            double[] close = {1080,icon,1080,0,1,0};
            for (int i = 0; i <= 240; i++) {
                double size = 1080+(icon-1080)*i/240;
                NativeMotion.iconMorph(close,size,actual);
                NativeMotion.iconMorphJava(close,size,expected);
                assertArrayEquals(expected,actual,.0000001);
                double[] open = {1080,icon,size,1,actual[0],actual[1]};
                for (double next : new double[]{size,(size+1080)/2,1080}) {
                    NativeMotion.iconMorph(open,next,actual);
                    NativeMotion.iconMorphJava(open,next,expected);
                    assertArrayEquals(expected,actual,.0000001);
                }
            }
        }
        assertTrue("Missing symbol selected fallback",NativeMotion.available());
    }
    @Test public void nativeBlurEnvelopeMatchesReferenceAndKeepsOverviewSharp() {
        assertTrue("JNI unavailable",NativeMotion.available());
        double[] actual = {0,0,0,-1,1}, expected = actual.clone();
        for (int turn=0;turn<8;turn++) {
            for (int i=0;i<=120;i++) sample(actual,expected,0,i/120f,1080-i*4,140,false,false,false);
            for (int i=0;i<=120;i++) sample(actual,expected,1,1-i/120f,600-460*i/120f,140,false,false,false);
            sample(actual,expected,1,.08f,280,140,false,false,false);
            sample(actual,expected,0,.08f,280,140,false,false,false);
            for (int i=0;i<=60;i++) sample(actual,expected,0,.08f+i/120f,280+i*4,140,false,false,false);
            sample(actual,expected,1,.4f,500,140,false,false,false);
            sample(actual,expected,3,.4f,500,140,true,true,true);
            sample(actual,expected,3,.8f,800,140,true,true,true);
            for (int destination : new int[]{2,3}) {
                sample(actual,expected,destination,.4f,600,140,false,false,false);
                assertEquals(-1,actual[4],0);
                sample(actual,expected,destination,.4f,600,140,false,false,true);
                assertEquals(1,actual[4],0);
            }
            for (int i=0;i<=120;i++) sample(actual,expected,3,i/120f,140+940*i/120f,140,true,true,true);
            for (int i=0;i<=120;i++) sample(actual,expected,1,1-i/120f,1080-940*i/120f,140,true,false,true);
            assertEquals(0,actual[0],0);
        }
        assertTrue("Missing symbol selected fallback",NativeMotion.available());
    }
    @Test public void closingBlurUsesTheWholeSettlementInsteadOfOnlyTheIconInterval() {
        assertTrue(NativeMotion.available());
        for (int hz : new int[]{60,90,120}) for (float start : new float[]{1080,800,360,141}) {
            double[] actual={0,0,0,-1,1}, expected=actual.clone();
            sample(actual,expected,1,1,start,140,true,false,true);
            float previous=1;
            int frames=(int)Math.ceil(.260*hz);
            for (int i=1;i<=frames;i++) {
                double t=Math.min(1,i/(hz*.260)), remaining=1-t;
                float size=(float)(140+(start-140)*remaining*remaining);
                sample(actual,expected,1,(float)(remaining*remaining),size,140,true,false,true);
                float opacity=NativeMotion.reveal((float)actual[0],0,1);
                assertTrue(opacity>=0 && opacity<=previous);
                assertTrue("Native closing blur jumped",previous-opacity<.14*60/hz);
                previous=opacity;
            }
            assertEquals(0,previous,0);
        }
        assertTrue("Missing JNI symbol selected fallback",NativeMotion.available());
    }
    private static void sample(double[] actual,double[] expected,int destination,float depth,float size,float icon,
                               boolean window,boolean opening,boolean joined) {
        NativeMotion.backdropFrame(actual,destination,depth,size,icon,window,opening,joined);
        NativeMotion.backdropFrameJava(expected,destination,depth,size,icon,window,opening,joined);
        assertArrayEquals(expected,actual,.0000001);
    }
    @Test public void badAppearanceInputDoesNotDisableJniOrMutateState() {
        assertTrue(NativeMotion.available());
        double[] state = {0,0,0,-1,1}, before = state.clone();
        assertThrows(IllegalArgumentException.class,()->NativeMotion.backdropFrame(state,0,Float.NaN,600,140,false,false,false));
        assertThrows(IllegalArgumentException.class,()->NativeMotion.backdropFrame(state,4,0,600,140,false,false,false));
        assertArrayEquals(before,state,0);
        assertThrows(IllegalArgumentException.class,()->NativeMotion.iconMorph(new double[]{1080,140,1080,0,1,0},Double.NaN,new double[2]));
        NativeMotion.iconMorph(new double[]{1080,140,1080,0,1,0},140,new double[2]);
        assertTrue(NativeMotion.available());
    }
}
