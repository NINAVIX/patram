package com.patram.pdf;

import java.io.*;
import java.nio.file.Files;
import java.util.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class SignatureLibraryTest {
    @Rule public TemporaryFolder tmp=new TemporaryFolder();
    private final Map<String,String> old=new HashMap<>();
    private final String key=UUID.randomUUID().toString();
    private final byte[] data={1,2,3,4};
    private boolean canRemove=true;
    private File dir;
    private SignatureLibrary library;

    @Before public void setup() throws IOException {
        dir=tmp.newFolder();
        library=new SignatureLibrary(dir,new SignatureLibrary.Legacy(){
            public Map<String,?> entries() { return new HashMap<>(old); }
            public boolean remove(String id) {
                if(canRemove) old.remove(id);
                return canRemove;
            }
        });
    }

    @Test public void retriesInterruptedMigrationWithoutDuplicateOrLoss() throws Exception {
        old.put(key,Base64.getEncoder().encodeToString(data));
        canRemove=false;
        assertEquals(List.of(key),library.keys());
        assertTrue(old.containsKey(key));
        assertArrayEquals(data,library.read(key));
        canRemove=true;
        assertEquals(List.of(key),library.keys());
        assertTrue(old.isEmpty());
        assertEquals(1,dir.list().length);
        library.delete(key);
        assertTrue(library.keys().isEmpty());
        assertEquals(0,dir.list().length);
    }

    @Test public void invalidEntryDoesNotBlockOthersOrEscapeDirectory() throws Exception {
        old.put(key,"#broken");
        library.save(data);
        assertEquals(2,library.keys().size());
        assertTrue(old.containsKey(key));
        assertThrows(IOException.class,()->library.delete("../outside"));
        library.delete(key);
        assertEquals(1,library.keys().size());
    }

    @Test public void onlyDeletesLegacyAfterMatchingReadback() throws Exception {
        old.put(key,Base64.getEncoder().encodeToString(data));
        Files.write(new File(dir,key+".png").toPath(),new byte[]{9});
        library.keys();
        assertTrue(old.containsKey(key));
        assertArrayEquals(new byte[]{9},library.read(key));
    }

    @Test public void enforcesLimitAndReclaimsInterruptedWrites() throws Exception {
        File orphan=File.createTempFile("pending-",".tmp",dir);
        for(int i=0;i<10;i++) library.save(data);
        assertFalse(orphan.exists());
        assertThrows(SignatureLibrary.Full.class,()->library.save(data));
        library.delete(library.keys().get(0));
        library.save(data);
        assertEquals(10,library.keys().size());
    }
}
