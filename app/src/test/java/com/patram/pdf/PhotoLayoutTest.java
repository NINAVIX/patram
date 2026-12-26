package com.patram.pdf;

import org.junit.Test;
import static org.junit.Assert.*;

public class PhotoLayoutTest {
    @Test public void matchEachPageWithoutBars(){
        var layout=new PhotoLayout(0,0,0,PhotoLayout.Fit.CONTAIN);
        for(int w:new int[]{600,900,1400}){
            var p=layout.place(w,900);
            assertEquals(w/900f,p.width()/p.height(),0.0001);
            assertEquals(p.width(),p.imageWidth(),0);
            assertEquals(p.height(),p.imageHeight(),0);
            assertEquals(0,p.x()+p.y(),0);
        }
    }
    @Test public void fitAndCoverCenterTheImage(){
        var fit=new PhotoLayout(300,300,0,PhotoLayout.Fit.CONTAIN).place(400,200);
        assertEquals(75,fit.y(),0);
        assertEquals(300,fit.imageWidth(),0);
        var fill=new PhotoLayout(300,300,0,PhotoLayout.Fit.COVER).place(400,200);
        assertEquals(-150,fill.x(),0);
        assertEquals(300,fill.imageHeight(),0);
    }
    @Test public void stretchRespectsMargins(){
        var p=new PhotoLayout(360,450,20,PhotoLayout.Fit.STRETCH).place(400,200);
        assertEquals(320,p.imageWidth(),0);
        assertEquals(410,p.imageHeight(),0);
        assertEquals(20,p.x(),0);
        assertEquals(20,p.y(),0);
    }
    @Test public void rejectsInvalidDimensions(){
        assertThrows(IllegalArgumentException.class,()->new PhotoLayout(0,200,0,PhotoLayout.Fit.COVER));
        assertThrows(IllegalArgumentException.class,()->new PhotoLayout(40,200,24,PhotoLayout.Fit.CONTAIN));
    }
}
