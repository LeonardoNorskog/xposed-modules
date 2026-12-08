package local.xposed.sample;

import android.util.Log;
import io.github.libxposed.api.XposedModule;

public final class SampleModule extends XposedModule {
    @Override
    public void onModuleLoaded(ModuleLoadedParam param) {
        log(Log.INFO, "SampleModule", "Loaded in " + param.getProcessName());
    }
}
