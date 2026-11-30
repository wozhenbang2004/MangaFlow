// SPDX-License-Identifier: GPL-2.0-or-later
package dev.mangaflow.nativegal;

import android.app.*;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.*;
import android.view.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Observes the actual native SurfaceView. A created Activity, Android window, or clear color
 * is insufficient. No screenshot is retained. Paused, unfocused and obscured games stop accruing time. */
public final class GameApplication extends Application implements Application.ActivityLifecycleCallbacks {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService notices = Executors.newSingleThreadExecutor();
    private Activity owner;
    private Uri route;
    private boolean resumed, foreground, first;
    private int generation;
    private ViewTreeObserver.OnWindowFocusChangeListener focus;
    @Override public void onCreate() { super.onCreate(); registerActivityLifecycleCallbacks(this); }
    @Override public void onActivityCreated(Activity a, Bundle state) {
        String token = a.getIntent().getStringExtra("kayo-session");
        if (token == null || a instanceof SessionActivity) return;
        owner = a; route = Uri.parse(token); first = false; foreground = false;
        focus = value -> update();
        a.getWindow().getDecorView().getViewTreeObserver().addOnWindowFocusChangeListener(focus);
        main.post(() -> {
            if (owner != a || a.isFinishing()) return;
            android.widget.ImageButton leave = new android.widget.ImageButton(a);
            leave.setImageResource(android.R.drawable.ic_menu_close_clear_cancel);
            leave.setContentDescription("退出游戏并返回作品");
            leave.setBackgroundColor(0x99000000);
            leave.setOnClickListener(v -> new AlertDialog.Builder(a)
                .setMessage("游戏内保存完成后即可退出。")
                .setNegativeButton("继续游戏", null).setPositiveButton("返回作品", (dialog, which) -> a.finish()).show());
            int hit = Math.round(44 * a.getResources().getDisplayMetrics().density);
            a.addContentView(leave, new android.widget.FrameLayout.LayoutParams(hit, hit, Gravity.TOP | Gravity.END));
        });
    }
    @Override public void onActivityResumed(Activity a) { if (owner == a) { resumed = true; update(); } }
    @Override public void onActivityPaused(Activity a) { if (owner == a) { resumed = false; update(); } }
    private void update() {
        if (owner == null) return;
        boolean active = resumed && owner.hasWindowFocus();
        if (active == foreground) return;
        foreground = active; final int visit = ++generation;
        emit(active ? "resume" : "pause");
        if (active && !first) main.postDelayed(() -> inspect(visit), 180);
    }
    private void inspect(int visit) {
        if (generation != visit || !foreground || first || owner == null) return;
        SurfaceView game = surface(owner.getWindow().getDecorView());
        if (game == null || game.getWidth() < 2 || game.getHeight() < 2 || !game.getHolder().getSurface().isValid()) {
            main.postDelayed(() -> inspect(visit), 350); return;
        }
        Bitmap sample = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888);
        try {
            PixelCopy.request(game, sample, result -> {
                try {
                    if (generation != visit || !foreground || first) return;
                    if (result == PixelCopy.SUCCESS) {
                        int firstPixel = sample.getPixel(0, 0);
                        for (int y = 0; y < 16 && !first; y++) for (int x = 0; x < 16 && !first; x++) {
                            if (sample.getPixel(x, y) != firstPixel) { first = true; emit("frame"); }
                        }
                    }
                    if (!first) main.postDelayed(() -> inspect(visit), 500);
                } finally { sample.recycle(); }
            }, main);
        } catch (IllegalArgumentException lostSurface) {
            sample.recycle(); main.postDelayed(() -> inspect(visit), 500);
        }
    }
    private static SurfaceView surface(View view) {
        if (view instanceof SurfaceView && view.isShown()) return (SurfaceView)view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup)view;
            for (int i = 0; i < group.getChildCount(); i++) {
                SurfaceView found = surface(group.getChildAt(i)); if (found != null) return found;
            }
        }
        return null;
    }
    private void emit(String method) {
        Uri visit = route;
        notices.execute(() -> {
            try { getContentResolver().call(visit, method, visit.getLastPathSegment(), null); }
            catch (RuntimeException lostOwner) { /* A revoked visit cannot recreate a receipt. */ }
        });
    }
    public void onActivityDestroyed(Activity a) {
        if (owner == a) {
            resumed = false; update();
            ViewTreeObserver observer = a.getWindow().getDecorView().getViewTreeObserver();
            if (observer.isAlive()) observer.removeOnWindowFocusChangeListener(focus);
            owner = null; route = null; generation++;
            // SDL joins its native thread in onDestroy. Terminate this dedicated game process
            // after the framework returns so the broker can prove that every save handle closed.
            if (!a.isChangingConfigurations()) main.post(() -> android.os.Process.killProcess(android.os.Process.myPid()));
        }
    }
    public void onActivityStarted(Activity a) {}
    public void onActivityStopped(Activity a) {}
    public void onActivitySaveInstanceState(Activity a, Bundle b) {}
}
