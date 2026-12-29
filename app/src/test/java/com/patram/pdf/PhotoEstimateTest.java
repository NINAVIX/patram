package com.patram.pdf;

import java.io.*;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class PhotoEstimateTest {
    private final PhotoEstimate cache=new PhotoEstimate();
    private final PhotoLayout fit=new PhotoLayout(0,0,0,PhotoLayout.Fit.CONTAIN);
    private final PhotoEstimate.Page a=new PhotoEstimate.Page(new File("a.png"),ImageEdit.ORIGINAL,fit);
    private final PhotoEstimate.Page b=new PhotoEstimate.Page(new File("b.jpg"),ImageEdit.ORIGINAL,fit);
    private final List<PhotoEstimate.Page> calls=new ArrayList<>();
    private long total(PhotoEstimate.Page... pages) throws IOException {
        calls.clear();
        return cache.total(List.of(pages),page->{
            calls.add(page);
            return page.input().equals(a.input()) ? 9500 : 31000;
        },()->false);
    }

    @Test public void navigatingNeverChangesTheTotalOrMeasuresOtherPagesAgain() throws Exception {
        cache.remember(a,9500);
        long initial=total(a,b);
        assertEquals(List.of(b),calls);
        assertTrue(initial>31000 && initial<40500);
        cache.remember(b,31000);
        assertEquals(initial,total(a,b));
        assertTrue(calls.isEmpty());
        assertEquals(initial,total(b,a));
        assertTrue(calls.isEmpty());
        assertEquals(9500,total(a));
    }

    @Test public void cropRotationAndPaperSettingsInvalidateOnlyAffectedPages() throws Exception {
        total(a,b);
        var crop=new PhotoEstimate.Page(a.input(),new ImageEdit(0,.1f,.2f,.6f,.8f),fit);
        total(crop,b);
        assertEquals(List.of(crop),calls);
        var turn=new PhotoEstimate.Page(a.input(),crop.edit().clockwise(),fit);
        total(turn,b);
        assertEquals(List.of(turn),calls);
        var custom=new PhotoLayout(300,450,24,PhotoLayout.Fit.COVER);
        var resized=new PhotoEstimate.Page(a.input(),turn.edit(),custom);
        var other=new PhotoEstimate.Page(b.input(),b.edit(),custom);
        total(resized,other);
        assertEquals(List.of(resized,other),calls);
        cache.remember(resized,1200);
        long small=total(resized,other);
        cache.remember(resized,2200);
        assertEquals(small+1000,total(resized,other));
    }

    @Test public void canceledOrFailedMeasurementsNeverBecomeFinal() throws Exception {
        boolean[] stop={false};
        assertThrows(InterruptedIOException.class,()->cache.total(List.of(a,b),p->{
            stop[0]=true;
            return 1000;
        },()->stop[0]));
        assertThrows(IOException.class,()->cache.total(List.of(a,b),p->0,()->false));
        total(a,b);
        assertEquals(List.of(a,b),calls);
    }
}
