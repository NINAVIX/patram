package com.patram.pdf;

import org.junit.Test;
import static org.junit.Assert.*;

public class OverlayGestureTest {
    @Test public void twistKeepsPositionWhenFingersLandAndLiftSeparately() {
        for (boolean signature : new boolean[]{true,false}) {
            float[] state = {.3f,.4f,.2f,.1f,15};
            OverlayGesture g = new OverlayGesture(state,signature);
            g.begin();
            g.move(.7f,.8f);
            g.pair();
            g.twist(80,0,16);
            g.twist(0,80,16);
            g.pair();
            g.move(.9f,.1f);
            assertArrayEquals(new float[]{.3f,.4f,.2f,.1f,105},state,.001f);
            g.begin();
            g.move(.5f,.5f);
            assertEquals(signature?.4f:.5f,state[0],.001f);
            assertEquals(signature?.45f:.5f,state[1],.001f);
        }
    }

    @Test public void crossingAngleBoundaryAndCancel() {
        float[] state = {.5f,.5f,20,1,179};
        OverlayGesture g = new OverlayGesture(state,false);
        g.begin();
        g.pair();
        g.twist(-100,5,16);
        g.twist(-100,-5,16);
        assertEquals(-175,state[4],0);
        g.cancel(179);
        assertEquals(179,state[4],0);
    }

    @Test public void closeFingersDoNotFlipTheMark() {
        float[] state = {.5f,.5f,20,1,0};
        OverlayGesture g = new OverlayGesture(state,false);
        g.begin();
        g.pair();
        g.twist(80,0,16);
        g.twist(1,1,16);
        g.twist(-80,0,16);
        assertEquals(0,state[4],0);
        g.twist(0,80,16);
        assertEquals(-90,state[4],0);
    }
}
