package com.patram.pdf;

import java.io.IOException;
import java.net.URL;
import javax.net.ssl.HttpsURLConnection;

final class ReleaseCheck {
    private ReleaseCheck() {}
    static boolean newer(String remote,String installed) {
        String[] a=version(remote), b=version(installed);
        for(int i=0;i<3;i++){
            int diff=Integer.compare(Integer.parseInt(a[i]),Integer.parseInt(b[i]));
            if(diff!=0)return diff>0;
        }
        return false;
    }

    private static String[] version(String value) {
        if(!value.matches("v?[0-9]{1,8}([.][0-9]{1,8}){2}")) throw new IllegalArgumentException();
        return value.replaceFirst("^v","").split("[.]");
    }

    static String latest() throws IOException {
        var connection=(HttpsURLConnection)new URL("https://api.github.com/repos/NINAVIX/patram/releases/latest").openConnection();
        connection.setConnectTimeout(6500);
        connection.setReadTimeout(8000);
        connection.setInstanceFollowRedirects(false);
        connection.setUseCaches(false);
        connection.setRequestProperty("User-Agent","Patram-Android");
        connection.setRequestProperty("Accept","application/vnd.github+json");
        try {
            if(connection.getResponseCode()!=200)throw new IOException();
            try(var json=new android.util.JsonReader(new java.io.InputStreamReader(connection.getInputStream(),java.nio.charset.StandardCharsets.UTF_8))){
                json.beginObject();
                while(json.hasNext()){
                    if(json.nextName().equals("tag_name"))return json.nextString();
                    json.skipValue();
                }
                throw new IOException();
            }
        } finally { connection.disconnect(); }
    }
}
