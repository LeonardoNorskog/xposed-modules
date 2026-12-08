package local.hgmidroll;

import android.app.Application;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

import io.github.libxposed.service.XposedService;
import io.github.libxposed.service.XposedServiceHelper;

public final class AssistantApplication extends Application {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Executor binderCalls = Executors.newSingleThreadExecutor();
    private final Set<Runnable> connectionListeners = new HashSet<>();
    private XposedService connectedService;
    private SharedPreferences remote;
    private boolean shizuConnected;
    private String frameworkName;
    private Boolean hostInScope;
    private final Map<String, Object> confirmed = new HashMap<>();

    @Override
    public void onCreate() {
        super.onCreate();
        revokeTrialSettingsAccess();
        XposedServiceHelper.registerListener(new XposedServiceHelper.OnServiceListener() {
            @Override
            public void onServiceBind(XposedService service) {
                binderCalls.execute(() -> {
                    try {
                        SharedPreferences preferences = service.getRemotePreferences(FilterPreference.REMOTE_GROUP);
                        Map<String, ?> values = preferences.getAll();
                        main.post(() -> {
                            connectedService = service;
                            remote = preferences;
                            confirmed.clear();
                            confirmed.putAll(values);
                            refreshFrameworkScope();
                        });
                    } catch (RuntimeException error) {
                        Log.w(ModuleLogProvider.TAG, "Unable to read framework preferences", error);
                    }
                });
            }

            @Override
            public void onServiceDied(XposedService service) {
                binderCalls.execute(() -> main.post(() -> {
                    if (connectedService == service) {
                        connectedService = null;
                        remote = null;
                        frameworkName = null;
                        hostInScope = null;
                        confirmed.clear();
                        notifyConnectionChanged();
                        checkShizuConnection();
                    }
                }));
            }
        });
    }

    private void revokeTrialSettingsAccess() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return;
        // Remove the narrow grant used by the temporary in-app settings build.
        Uri access = ModuleLogProvider.URI.buildUpon().appendPath("settings-access").build();
        try {
            revokeUriPermission(FilterPreference.HOST_PACKAGE, access,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (RuntimeException error) {
            Log.w(ModuleLogProvider.TAG, "Unable to clear the trial settings grant", error);
        }
    }

    void addConnectionListener(Runnable listener) {
        connectionListeners.add(listener);
    }

    void removeConnectionListener(Runnable listener) {
        connectionListeners.remove(listener);
    }

    private void notifyConnectionChanged() {
        for (Runnable listener : connectionListeners) {
            listener.run();
        }
    }

    boolean isConnected() {
        return remote != null || shizuConnected;
    }

    String frameworkName() {
        return frameworkName != null ? frameworkName : shizuConnected ? "ShizuPosed" : "Xposed";
    }

    Boolean hostInScope() {
        return hostInScope;
    }

    void refreshFrameworkScope() {
        XposedService service = connectedService;
        if (service == null) return;
        binderCalls.execute(() -> {
            String name = null;
            Boolean scoped = null;
            try {
                name = service.getFrameworkName();
                scoped = service.getScope().contains(FilterPreference.HOST_PACKAGE);
            } catch (RuntimeException error) {
                Log.w(ModuleLogProvider.TAG, "Unable to read framework scope", error);
            }
            String currentName = name;
            Boolean currentScope = scoped;
            main.post(() -> {
                if (connectedService != service) return;
                frameworkName = currentName;
                hostInScope = currentScope;
                notifyConnectionChanged();
            });
        });
    }

    void checkShizuConnection() {
        if (remote != null) {
            return;
        }
        binderCalls.execute(() -> {
            try {
                ShizuModuleConfig.connect(this);
            } catch (RuntimeException unavailable) {
                // Previous versions of the provider only support the boolean bridge.
            }
            Bundle snapshot;
            try {
                snapshot = ShizuModuleConfig.read(this);
            } catch (RuntimeException unavailable) {
                snapshot = null;
            }
            Bundle loaded = snapshot;
            main.post(() -> {
                if (remote != null) {
                    return;
                }
                shizuConnected = loaded != null;
                confirmed.clear();
                if (loaded != null) {
                    for (FilterPreference flag : FilterPreference.values()) {
                        if (loaded.containsKey(flag.key)) {
                            confirmed.put(flag.key, loaded.getBoolean(flag.key));
                        }
                    }
                }
                notifyConnectionChanged();
            });
        });
    }

    boolean value(FilterPreference flag) {
        if (confirmed.get(flag.key) instanceof Boolean enabled) {
            return enabled;
        }
        return ModuleLogProvider.local(this).getBoolean(flag.key, flag.defaultValue);
    }

    void save(FilterPreference flag, boolean enabled, Consumer<Boolean> result) {
        save(flag.key, enabled, result);
    }

    boolean supportsPlaybackSettings() {
        return remote != null;
    }

    PlaybackPreference.Option value(PlaybackPreference preference) {
        return preference.selected(confirmed.get(preference.key));
    }

    void save(PlaybackPreference preference, PlaybackPreference.Option option, Consumer<Boolean> result) {
        save(preference.key, option.value, result);
    }

    private void save(String key, Object value, Consumer<Boolean> result) {
        saveAll(Collections.singletonMap(key, value), result);
    }

    void saveAll(Map<String, Object> values, Consumer<Boolean> result) {
        SharedPreferences preferences = remote;
        boolean useShizu = preferences == null && shizuConnected && values.size() == 1
                && values.values().iterator().next() instanceof Boolean;
        if (preferences == null && !useShizu) {
            result.accept(false);
            return;
        }
        binderCalls.execute(() -> {
            boolean saved;
            try {
                if (useShizu) {
                    var entry = values.entrySet().iterator().next();
                    ShizuModuleConfig.write(this, entry.getKey(), (Boolean) entry.getValue());
                    saved = true;
                } else {
                    SharedPreferences.Editor edit = preferences.edit();
                    values.forEach((key, value) -> {
                        if (value instanceof Boolean enabled) {
                            edit.putBoolean(key, enabled);
                        } else {
                            edit.putString(key, (String) value);
                        }
                    });
                    saved = edit.commit();
                }
            } catch (RuntimeException error) {
                Log.w(ModuleLogProvider.TAG, "Unable to save framework preferences", error);
                saved = false;
            }
            if (!saved) {
                main.post(() -> result.accept(false));
                return;
            }
            main.post(() -> {
                boolean current = useShizu ? remote == null && shizuConnected : remote == preferences;
                if (current) {
                    confirmed.putAll(values);
                    notifyConnectionChanged();
                }
                result.accept(current);
            });
            if (values.size() == 1) {
                var entry = values.entrySet().iterator().next();
                ModuleLogProvider.appendLocal(this, "CONFIG " + entry.getKey() + "=" + entry.getValue());
            } else {
                ModuleLogProvider.appendLocal(this, "CONFIG import settings=" + values.size());
            }
        });
    }
}
