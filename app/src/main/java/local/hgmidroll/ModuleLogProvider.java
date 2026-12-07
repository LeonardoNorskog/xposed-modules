package local.hgmidroll;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.util.Base64;
import android.util.Log;

import java.text.DateFormat;
import java.util.Date;
import java.util.Objects;

public final class ModuleLogProvider extends ContentProvider {
    static final Uri URI = Uri.parse("content://local.hgmidroll.diagnostics");
    static final String TAG = "HgMidroll";
    static final String LOGS = "logs";
    static final String APPEND = "append";
    static final String LEGACY = "legacy";

    private static final int MAX_ENTRIES = 80;
    private static final byte[] HOST_CERT = Base64.decode(
            "H+AfFCXHLcHNFY4Fy2lsufwXJZpw+dIz/Ejo5C5lEOw=", Base64.DEFAULT);

    @Override
    public boolean onCreate() {
        return true;
    }

    static SharedPreferences local(Context context) {
        return context.getSharedPreferences("diagnostics", Context.MODE_PRIVATE);
    }

    static synchronized void appendLocal(Context context, String message) {
        SharedPreferences prefs = local(context);
        String entry = DateFormat.getTimeInstance(DateFormat.MEDIUM).format(new Date())
                + "  " + message;
        String previous = prefs.getString(LOGS, "");
        if (!previous.isEmpty()) {
            String[] lines = previous.split("\n", MAX_ENTRIES);
            if (lines.length == MAX_ENTRIES) {
                previous = previous.substring(0, previous.length() - lines[MAX_ENTRIES - 1].length() - 1);
            }
            entry += "\n" + previous;
        }
        prefs.edit().putString(LOGS, entry).apply();
    }

    @Override
    public Bundle call(String method, String arg, Bundle data) {
        Context context = Objects.requireNonNull(getContext());
        if (!FilterPreference.HOST_PACKAGE.equals(getCallingPackage())
                || !context.getPackageManager().hasSigningCertificate(
                        FilterPreference.HOST_PACKAGE, HOST_CERT, PackageManager.CERT_INPUT_SHA256)) {
            throw new SecurityException("Caller is not the supported Hongguo app");
        }
        if (APPEND.equals(method) && arg != null && arg.length() <= 240 && arg.indexOf('\n') < 0) {
            appendLocal(context, arg);
        } else if (LEGACY.equals(method) && data != null) {
            SharedPreferences.Editor edit = local(context).edit();
            for (FilterPreference flag : FilterPreference.values()) {
                if (data.containsKey(flag.key)) {
                    edit.putBoolean(flag.key, data.getBoolean(flag.key));
                }
            }
            edit.apply();
        }
        return null;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String order) {
        throw new UnsupportedOperationException();
    }

    @Override
    public String getType(Uri uri) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException();
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException();
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException();
    }
}
