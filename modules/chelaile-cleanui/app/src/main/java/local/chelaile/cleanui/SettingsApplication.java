package local.chelaile.cleanui;

import android.app.Application;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.util.EnumSet;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

import io.github.libxposed.service.XposedService;
import io.github.libxposed.service.XposedServiceHelper;

public final class SettingsApplication extends Application {
    private static final String TAG = "ChelaileSettings";
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Executor binderCalls = Executors.newSingleThreadExecutor();
    private final Set<Runnable> listeners = new HashSet<>();
    private final EnumSet<Feature> pending = EnumSet.noneOf(Feature.class);
    private EnumSet<Feature> confirmed = EnumSet.allOf(Feature.class);
    private XposedService service;
    private SharedPreferences preferences;
    private String frameworkName;
    private Boolean targetScoped;

    @Override
    public void onCreate() {
        super.onCreate();
        ModuleRunLog.add(getString(R.string.settings_started));
        XposedServiceHelper.registerListener(new XposedServiceHelper.OnServiceListener() {
            @Override
            public void onServiceBind(XposedService connected) {
                main.post(() -> loadPreferences(connected));
            }

            @Override
            public void onServiceDied(XposedService disconnected) {
                main.post(() -> {
                    if (service == disconnected) setService(null);
                });
            }
        });
    }

    private void loadPreferences(XposedService connected) {
        setService(connected);
        binderCalls.execute(() -> {
            try {
                SharedPreferences loaded = connected.getRemotePreferences(Feature.PREFERENCE_GROUP);
                EnumSet<Feature> values = Feature.enabledIn(loaded.getAll());
                String name = connected.getFrameworkName();
                Boolean scoped = readScope(connected);
                main.post(() -> {
                    if (service != connected) return;
                    preferences = loaded;
                    confirmed = values;
                    frameworkName = name;
                    targetScoped = scoped;
                    ModuleRunLog.add(getString(R.string.framework_ready, name));
                    notifyChanged();
                });
            } catch (RuntimeException error) {
                Log.w(TAG, "Unable to read framework preferences", error);
                main.post(() -> {
                    if (service == connected) {
                        ModuleRunLog.add(getString(R.string.framework_settings_unavailable));
                        notifyChanged();
                    }
                });
            }
        });
    }

    private void setService(XposedService current) {
        if (current == null) ModuleRunLog.add(getString(R.string.framework_disconnected));
        service = current;
        preferences = null;
        frameworkName = null;
        targetScoped = null;
        pending.clear();
        notifyChanged();
    }

    void refreshScope() {
        XposedService current = service;
        if (current == null || preferences == null) return;
        binderCalls.execute(() -> {
            Boolean scoped = readScope(current);
            main.post(() -> {
                if (service == current && !Objects.equals(targetScoped, scoped)) {
                    targetScoped = scoped;
                    notifyChanged();
                }
            });
        });
    }

    private static Boolean readScope(XposedService service) {
        try {
            return service.getScope().contains(Feature.TARGET);
        } catch (RuntimeException error) {
            Log.w(TAG, "Unable to read framework scope", error);
            return null;
        }
    }

    boolean isConnected() { return preferences != null; }
    String frameworkName() { return frameworkName; }
    Boolean targetScoped() { return targetScoped; }
    boolean isEnabled(Feature feature) { return confirmed.contains(feature); }
    boolean canEdit(Feature feature) { return preferences != null && !pending.contains(feature); }

    void addListener(Runnable listener) { listeners.add(listener); }
    void removeListener(Runnable listener) { listeners.remove(listener); }

    private void notifyChanged() {
        for (Runnable listener : listeners) listener.run();
    }

    void save(Feature feature, boolean enabled, Consumer<Boolean> completion) {
        if (!canEdit(feature)) {
            completion.accept(false);
            return;
        }
        SharedPreferences current = preferences;
        pending.add(feature);
        binderCalls.execute(() -> {
            boolean result;
            try {
                result = current.edit().putBoolean(feature.key, enabled).commit();
            } catch (RuntimeException error) {
                Log.w(TAG, "Unable to save " + feature.key, error);
                result = false;
            }
            boolean saved = result;
            main.post(() -> {
                if (preferences != current) {
                    completion.accept(false);
                    return;
                }
                pending.remove(feature);
                if (saved) {
                    if (enabled) confirmed.add(feature);
                    else confirmed.remove(feature);
                }
                notifyChanged();
                completion.accept(saved);
            });
        });
    }
}
