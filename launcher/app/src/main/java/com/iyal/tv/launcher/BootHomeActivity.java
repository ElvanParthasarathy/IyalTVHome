package com.iyal.tv.launcher;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.UserManager;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.ImageView;

/**
 * Direct-boot-aware pure-black Jai splash that beats FallbackHome (priority -1000) during boot,
 * touches zero credential-encrypted storage, and hands off immediately to MainActivity once unlocked.
 */
public class BootHomeActivity extends Activity {
    private static final float MARK_WIDTH_FRACTION = 360f / 1920f;
    private static final float MARK_ASPECT = 98.556f / 208f;

    private boolean registered;
    private final BroadcastReceiver unlockReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_USER_UNLOCKED.equals(intent.getAction())) launchMainIfUnlocked();
        }
    };

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (launchMainIfUnlocked()) return;

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        int widthPx = getResources().getDisplayMetrics().widthPixels;
        int markW = Math.round(widthPx * MARK_WIDTH_FRACTION);
        int markH = Math.round(markW * MARK_ASPECT);

        ImageView mark = new ImageView(this);
        mark.setImageResource(R.drawable.ic_jai_mark);
        mark.setScaleType(ImageView.ScaleType.FIT_CENTER);
        root.addView(mark, new FrameLayout.LayoutParams(markW, markH, Gravity.CENTER));
        setContentView(root);

        IntentFilter filter = new IntentFilter(Intent.ACTION_USER_UNLOCKED);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(unlockReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(unlockReceiver, filter);
        }
        registered = true;
    }

    @Override protected void onResume() {
        super.onResume();
        launchMainIfUnlocked();
    }

    @Override protected void onDestroy() {
        if (registered) {
            unregisterReceiver(unlockReceiver);
            registered = false;
        }
        super.onDestroy();
    }

    private boolean launchMainIfUnlocked() {
        UserManager um = getSystemService(UserManager.class);
        if (um != null && !um.isUserUnlocked()) return false;
        startActivity(new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP));
        overridePendingTransition(0, 0);
        finish();
        return true;
    }
}
