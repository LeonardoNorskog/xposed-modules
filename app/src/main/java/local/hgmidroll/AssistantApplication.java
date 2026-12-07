package local.hgmidroll;

import android.app.Activity;
import android.app.Application;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ResultReceiver;
import android.util.Log;

import java.util.HashMap;
import java.util.HashSet;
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
    private final Map<String, Object> confirmed = new HashMap<>();

    @Override
    public void onCreate() {
        super.onCreate();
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
                            notifyConnectionChanged();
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
                        confirmed.clear();
                        notifyConnectionChanged();
                        checkShizuConnection();
                    }
                }));
            }
        });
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
        return ModuleLogProvider.local(this).getBoolean(flag.key, true);
    }

    void requestPanelSettings(FilterPreference flag, boolean enabled, ResultReceiver reply) {
        main.post(() -> {
            if (flag == null) {
                if (!isConnected()) checkShizuConnection();
                reply.send(Activity.RESULT_OK, panelSettings());
            } else {
                save(flag, enabled, saved -> reply.send(
                        saved ? Activity.RESULT_OK : Activity.RESULT_CANCELED, panelSettings()));
            }
        });
    }

    private Bundle panelSettings() {
        Bundle values = new Bundle();
        values.putBoolean(ModuleLogProvider.CONNECTED, isConnected());
        for (FilterPreference flag : FilterPreference.values()) {
            values.putBoolean(flag.key, value(flag));
        }
        return values;
    }

    void save(FilterPreference flag, boolean enabled, Consumer<Boolean> result) {
        SharedPreferences preferences = remote;
        boolean useShizu = preferences == null && shizuConnected;
        if (preferences == null && !useShizu) {
            result.accept(false);
            return;
        }
        binderCalls.execute(() -> {
            boolean saved;
            try {
                if (useShizu) {
                    ShizuModuleConfig.write(this, flag, enabled);
                    saved = true;
                } else {
                    saved = preferences.edit().putBoolean(flag.key, enabled).commit();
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
                    confirmed.put(flag.key, enabled);
                    notifyConnectionChanged();
                }
                result.accept(current);
            });
            ModuleLogProvider.appendLocal(this, "CONFIG " + flag.key + "=" + enabled);
        });
    }
}
