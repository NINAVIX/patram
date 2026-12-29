package com.patram.pdf;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.*;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.*;

/** Worker only. Serialize migration and edits across overlapping activity instances. */
final class SignatureLibrary {
    static final class Full extends IOException {}
    private static final Object LOCK=new Object();
    private final File directory;
    interface Legacy {
        Map<String,?> entries();
        boolean remove(String key);
    }
    private final Legacy legacy;

    SignatureLibrary(Context context) {
        this(new File(context.getNoBackupFilesDir(),"signatures"),new Legacy() {
            private final SharedPreferences prefs=context.getSharedPreferences("private_signatures",Context.MODE_PRIVATE);
            public Map<String,?> entries() { return prefs.getAll(); }
            public boolean remove(String key) { return prefs.edit().remove(key).commit(); }
        });
    }

    SignatureLibrary(File directory,Legacy legacy) {
        this.directory=directory;
        this.legacy=legacy;
    }

    private File file(String key) throws IOException {
        try {
            if(!UUID.fromString(key).toString().equals(key)) throw new IOException();
        } catch(IllegalArgumentException e) { throw new IOException(e); }
        return new File(directory,key+".png");
    }

    private void write(String key,byte[] png) throws IOException {
        File target=file(key);
        File temp=File.createTempFile("pending-",".tmp",directory);
        try {
            try(var out=new FileOutputStream(temp)) {
                out.write(png);
                out.getFD().sync();
            }
            Files.move(temp.toPath(),target.toPath(),StandardCopyOption.ATOMIC_MOVE);
        } finally { temp.delete(); }
    }

    List<String> keys() throws IOException {
        synchronized(LOCK) {
            Files.createDirectories(directory.toPath());
            var keys=new TreeSet<String>();
            File[] files=directory.listFiles();
            if(files==null) throw new IOException();
            for(File item:files) {
                String name=item.getName();
                if(name.startsWith("pending-") && name.endsWith(".tmp")) item.delete();
                if(!name.endsWith(".png")) continue;
                String key=name.substring(0,name.length()-4);
                try { if(file(key).isFile()) keys.add(key); }
                catch(IOException ignored) { /* Only library UUIDs are selectable. */ }
            }
            // Keep the original until its replacement has been published and read back.
            for(var entry:legacy.entries().entrySet()) {
                String key=entry.getKey();
                keys.add(key);
                try {
                    if(!(entry.getValue() instanceof String value)) continue;
                    byte[] data=Base64.getDecoder().decode(value);
                    if(data.length==0) continue;
                    if(!file(key).exists()) write(key,data);
                    if(Arrays.equals(data,read(key))) legacy.remove(key);
                } catch(IllegalArgumentException|IOException ignored) {
                    // A damaged entry must not prevent other signatures from opening.
                }
            }
            return new ArrayList<>(keys);
        }
    }

    void save(byte[] png) throws IOException {
        synchronized(LOCK) {
            if(keys().size()>=10) throw new Full();
            write(UUID.randomUUID().toString(),png);
        }
    }

    byte[] read(String key) throws IOException {
        synchronized(LOCK) {
            File input=file(key);
            if(!input.isFile() || input.length()>InputFiles.IMAGE_BYTES) throw new IOException();
            return Files.readAllBytes(input.toPath());
        }
    }

    void delete(String key) throws IOException {
        synchronized(LOCK) {
            boolean old=legacy.entries().containsKey(key);
            if(old && !legacy.remove(key)) throw new IOException();
            File target;
            try { target=file(key); }
            catch(IOException badKey) {
                if(old) return; // Legacy key without a corresponding file.
                throw badKey;
            }
            Files.deleteIfExists(target.toPath());
        }
    }
}
