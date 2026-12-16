package com.patram.pdf;

import org.junit.Test;
import static org.junit.Assert.*;

public class TextMapTest {
    private TextMap sample() throws Exception {
        TextMap map = new TextMap();
        for (int i=0; i<11; i++) map.add("hello world".substring(i,i+1),i*10,20,10,10,0,120,100);
        map.separator("\n");
        map.add("A",0,45,10,10,0,120,100);
        return map;
    }

    @Test public void usesTouchPointAtAnyZoom() throws Exception {
        TextMap map=sample();
        for (float zoom : new float[]{1,2.5f,5}) {
            map.selectWord(map.nearest(75f/120,.16f,120*zoom,100*zoom,3));
            assertEquals("world",map.selected());
            map.selectWord(map.nearest(15f/120,.16f,120*zoom,100*zoom,3));
            assertEquals("hello",map.selected());
        }
    }

    @Test public void handlesSelectOnlyRequestedRange() throws Exception {
        TextMap map=sample();
        map.first=3;
        map.last=6;
        assertEquals("lo wo",map.selected());
        map.first=8;
        map.last=10;
        assertEquals("ld\nA",map.selected());
    }

    @Test public void blankAreaDoesNotSelectText() throws Exception {
        assertEquals(-1,sample().nearest(.4f,.8f,120,100,7));
    }

    @Test public void rotatedTextUsesDisplayedAxes() throws Exception {
        TextMap map=new TextMap();
        map.add("A",20,10,10,8,90,100,100);
        map.add("B",60,60,10,8,180,100,100);
        map.add("C",90,90,10,8,270,100,100);
        assertEquals(0,map.nearest(.24f,.15f,100,100,1));
        assertEquals(1,map.nearest(.55f,.64f,100,100,1));
        assertEquals(2,map.nearest(.86f,.85f,100,100,1));
    }
}
