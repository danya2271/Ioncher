package dev.ioncher.bridge;

import org.junit.Test;
import static org.junit.Assert.*;

public class IconMorphTest {
    @Test public void alphaIsOpaqueUntilNearIconAndHasExactComplement() {
        var morph=new IconMorph(1080,140,1080,false,1,0);
        float previous=1;
        for(int n=0;n<=1000;n++){
            double size=1080+(140-1080)*n/1000.0;
            float alpha=morph.alpha(size);
            assertTrue(alpha>=0 && alpha<=previous+.00001);previous=alpha;
            assertEquals(1,alpha+(1-alpha),.000001);
            if(size>=140*2.4)assertEquals(1,alpha,0);
        }
        assertEquals(0,morph.alpha(140),0);
        assertEquals(140,IconMorph.iconScale(140,140),0);
        assertEquals(336,IconMorph.iconScale(336,140),.0001);
    }
    @Test public void cornersFollowSizeAndStayWithinHalfTheCard() {
        var morph=new IconMorph(1080,140,1080,false,1,0);
        assertEquals(0,morph.radius(1080),0);
        assertTrue(morph.radius(900)>0);
        assertEquals(140*.22,morph.radius(140),.00001);
        for(int n=0;n<=1000;n++){
            double size=1080+(140-1080)*n/1000.0;
            assertTrue(morph.radius(size)>=0 && morph.radius(size)<=size/2);
        }
    }
    @Test public void reversalPreservesRenderedAlphaAndRadiusAtZeroTravel() {
        for(double size:new double[]{150,200,330,800}){
            var close=new IconMorph(1080,140,1080,false,1,0);
            var open=new IconMorph(1080,140,size,true,close.alpha(size),close.radius(size));
            assertEquals(close.alpha(size),open.alpha(size),0);
            assertEquals(close.radius(size),open.radius(size),0);
            assertEquals(1,open.alpha(1080),0);assertEquals(0,open.radius(1080),0);
        }
    }
    @Test public void timingConstantsAndInvalidInputsStayBounded() {
        assertEquals(260,WindowTrajectory.CLOSE_MILLIS);assertEquals(380,WindowTrajectory.OPEN_MILLIS);
        assertThrows(IllegalArgumentException.class,()->new IconMorph(Double.NaN,140,1080,false,1,0));
        assertThrows(IllegalArgumentException.class,()->new IconMorph(1080,0,1080,false,1,0));
    }
}
