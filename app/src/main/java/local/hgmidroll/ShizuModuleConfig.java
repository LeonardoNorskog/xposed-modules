package local.hgmidroll;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.os.IBinder;

final class ShizuModuleConfig {
    private static final String MODULE = "local.hgmidroll";
    static final Uri URI = Uri.parse("content://com.shizuposed.manager.module-config")
            .buildUpon().appendPath(MODULE).appendPath(FilterPreference.REMOTE_GROUP).build();

    private ShizuModuleConfig() {}

    static Bundle read(Context context) {
        return call(context, "read", new Bundle());
    }

    static void connect(Context context) {
        IBinder service = call(context, "connect", new Bundle()).getBinder("binder");
        if (service == null) throw new IllegalStateException("ShizuPosed service is unavailable");
        Bundle args = new Bundle();
        args.putBinder("binder", service);
        context.getContentResolver().call(
                Uri.parse("content://" + MODULE + ".XposedService"), "SendBinder", null, args);
    }

    static void write(Context context, FilterPreference flag, boolean enabled) {
        Bundle args = new Bundle();
        args.putString("key", flag.key);
        args.putBoolean("value", enabled);
        call(context, "writeBoolean", args);
    }

    private static Bundle call(Context context, String method, Bundle args) {
        args.putString("group", FilterPreference.REMOTE_GROUP);
        Bundle result = context.getContentResolver().call(URI, method, MODULE, args);
        if (result == null) {
            throw new IllegalStateException("ShizuPosed module config is unavailable");
        }
        return result;
    }
}
