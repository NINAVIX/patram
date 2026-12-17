package com.patram.pdf;

import org.junit.Test;
import static org.junit.Assert.*;

public class MarkLayoutTest {
    @Test public void rotatedCornersStayInsidePortraitAndLandscapePages() {
        for (int angle=-180;angle<=180;angle++) {
            double c=Math.cos(Math.toRadians(angle)),s=Math.sin(Math.toRadians(angle));
            for(int w : new int[]{300,800}) {
                int h=1100-w;
                var box=MarkLayout.contain(w,h,w,0,720,80,angle);
                for(int x:new int[]{-360,360}) for(int y:new int[]{-40,40}) {
                    double px=box.x()+box.scale()*(x*c-y*s);
                    double py=box.y()+box.scale()*(x*s+y*c);
                    assertTrue(px>=-.001 && px<=w+.001 && py>=-.001 && py<=h+.001);
                }
            }
        }
    }

    @Test public void rotatedTextPivotsAroundVisualCenter() {
        var mark=MarkLayout.fit(600,800,3,.7f,-.2f,.25f,.75f,20,45);
        assertEquals(150,mark.x()+mark.width()/2,.001);
        assertEquals(200,mark.baseline()+.25f*mark.size(),.001);
    }

    @Test public void centeredTextUsesPdfBaselineAndFontMetrics() {
        var mark=MarkLayout.fit(600,800,3,.7f,-.2f,.25f,.75f,20);
        assertEquals(120,mark.x(),.001);
        assertEquals(195,mark.baseline(),.001);
        assertEquals(60,mark.width(),.001);
    }

    @Test public void clampKeepsAscendersAndDescendersInsidePage() {
        var top=MarkLayout.fit(400,300,2,.7f,-.2f,0,0,20);
        var bottom=MarkLayout.fit(400,300,2,.7f,-.2f,1,1,20);
        assertEquals(0,top.x(),.001);
        assertEquals(286,top.baseline(),.001);
        assertEquals(360,bottom.x(),.001);
        assertEquals(4,bottom.baseline(),.001);
    }

    @Test public void longMarkFitsShortAndWidePages() {
        for(int width:new int[]{200,600}) {
            var layout=MarkLayout.fit(width,400,100,.7f,-.2f,.5f,.5f,120);
            assertEquals(width-48,layout.width(),.001);
            assertEquals(24,layout.x(),.001);
        }
    }

    @Test public void historyClonesSettingsAndDropsRedoAfterNewEdit() {
        var history=new MarkLayout.History();
        float[] initial={.1f,.2f,18,.25f};
        float[] state=initial.clone();
        history.record(state);
        state[0]=.6f; state[2]=36; state[3]=.5f;
        history.record(state);
        history.record(state);
        history.step(-1,state);
        assertArrayEquals(initial,state,0);
        assertFalse(history.canUndo());
        history.step(1,state);
        assertArrayEquals(new float[]{.6f,.2f,36,.5f},state,0);
        history.step(-1,state);
        state[1]=.8f;
        history.record(state);
        assertFalse(history.canRedo());
    }

    @Test public void historyLimitsMemoryToFiftyUndoSteps() {
        var history=new MarkLayout.History();
        float[] state={0,0,6,1};
        for(int i=0;i<100;i++) {state[2]=6+i; history.record(state);}
        int count=0;
        while(history.canUndo()){history.step(-1,state);count++;}
        assertEquals(50,count);
        assertEquals(55,state[2],0);
    }
}
