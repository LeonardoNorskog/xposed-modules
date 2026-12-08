package local.hgmidroll;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

public final class AssistantLauncherActivity extends Activity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        // Give Settings its own task so disabling the launcher alias leaves it open.
        startActivity(new Intent(this, AssistantSettingsActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP));
        finish();
    }
}
