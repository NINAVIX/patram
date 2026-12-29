package com.patram.pdf;

import android.os.SystemClock;
import android.view.accessibility.AccessibilityNodeInfo;
import java.io.*;

final class QaSupport {
    interface Check { boolean ready() throws Exception; }

    static void await(String label,Check check) throws Exception {
        long deadline=SystemClock.elapsedRealtime()+30000;
        do {
            if(check.ready()) return;
            SystemClock.sleep(75);
        } while(SystemClock.elapsedRealtime()<deadline);
        throw new AssertionError("Timed out waiting for "+label);
    }

    static boolean has(AccessibilityNodeInfo root,String label) {
        if(root==null) return false;
        for(var node:root.findAccessibilityNodeInfosByText(label))
            if(label.equals(String.valueOf(node.getText())) || label.equals(String.valueOf(node.getContentDescription()))) return true;
        return false;
    }

    static boolean printPreview(AccessibilityNodeInfo root,int count) {
        if(root==null || !"com.android.printspooler".equals(String.valueOf(root.getPackageName()))) return false;
        return has(root,count+"/"+count) || has(root,count+" / "+count);
    }

    static byte[] bytes(InputStream input) throws IOException {
        var out=new ByteArrayOutputStream();
        byte[] buf=new byte[8192];
        for(int n;(n=input.read(buf))!=-1;) out.write(buf,0,n);
        return out.toByteArray();
    }
}
