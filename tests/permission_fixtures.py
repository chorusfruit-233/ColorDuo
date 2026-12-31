"""Android permission stubs shared by the JVM tests of the injected SystemUI process."""

PERMISSION_STUBS = {
    "android/Manifest.java": """package android;
public final class Manifest {
    public static final class permission {
        public static final String READ_PHONE_STATE="android.permission.READ_PHONE_STATE";
        public static final String READ_BASIC_PHONE_STATE="android.permission.READ_BASIC_PHONE_STATE";
        public static final String ACCESS_FINE_LOCATION="android.permission.ACCESS_FINE_LOCATION";
        public static final String ACCESS_COARSE_LOCATION="android.permission.ACCESS_COARSE_LOCATION";
        public static final String ACCESS_NETWORK_STATE="android.permission.ACCESS_NETWORK_STATE";
    }
}""",
    "android/content/pm/PackageManager.java": """package android.content.pm;
public class PackageManager { public static final int PERMISSION_GRANTED=0; }""",
    "android/content/PermissionContext.java": """package android.content;
public class PermissionContext {
    public final java.util.Set<String> permissions = new java.util.HashSet<>(java.util.List.of(
        android.Manifest.permission.READ_PHONE_STATE, android.Manifest.permission.ACCESS_NETWORK_STATE));
    public boolean checkFails;
    public int checkSelfPermission(String name) {
        if (checkFails) throw new SecurityException("permission service unavailable");
        return permissions.contains(name) ? 0 : -1;
    }
}""",
    "androidx/annotation/RequiresPermission.java": """package androidx.annotation;
public @interface RequiresPermission {
    String value() default "";
    String[] allOf() default {};
    String[] anyOf() default {};
    boolean conditional() default false;
}""",
}

RECEIVER_STUBS = {
    "androidx/core/content/ContextCompat.java": """package androidx.core.content;
import android.content.*;
public final class ContextCompat {
    public static final int RECEIVER_EXPORTED=2;
    public static void registerReceiver(Context c,BroadcastReceiver r,IntentFilter f,int flags){
        c.registerReceiver(r,f,flags);
    }
}""",
}
