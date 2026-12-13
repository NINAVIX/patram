package android.util;

/** Only intercept PDFBox logging on the test JVM. No Android graphics or file APIs are mocked. */
public final class Log {
    private Log() {}
public static int d(String tag,String msg){return 0;} public static int d(String tag,String msg, Throwable e){return 0;}
public static int v(String tag,String msg){return 0;} public static int v(String tag,String msg, Throwable e){return 0;}
public static int e(String tag,String msg){return 0;} public static int e(String tag,String msg, Throwable e){return 0;}
public static int i(String tag,String msg){return 0;} public static int i(String tag,String msg, Throwable e){return 0;}
public static int w(String tag,String msg){return 0;} public static int w(String tag,String msg, Throwable e){return 0;}
}
