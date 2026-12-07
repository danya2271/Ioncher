package dev.ioncher.quickstep;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

/** Framework recents-component identity; overview rendering remains in the HOME process. */
public final class RecentsActivity extends Activity {
    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try { startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
        finally { finish(); }
    }
}
