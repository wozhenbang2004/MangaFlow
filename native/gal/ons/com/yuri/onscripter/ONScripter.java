// SPDX-License-Identifier: GPL-2.0-or-later
package com.yuri.onscripter;

import android.app.Dialog;
import android.media.MediaPlayer;
import android.os.Bundle;
import android.view.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import org.libsdl.app.SDLActivity;

/** The JNI class/method names belong to OnscripterYuri 0.7.7. Its SDL2 frontend supplies
 * the real EGL surface, Android audio and touch/key/gamepad dispatch. */
public final class ONScripter extends SDLActivity {
    private native int nativeInitJavaCallbacks();
    private String[] args = {};
    @Override protected String[] getArguments() { return args; }
    @Override protected String[] getLibraries() {
        return new String[]{"SDL2", "SDL2_image", "SDL2_mixer", "SDL2_ttf", "lua", "jpeg", "bz2", "onsyuri"};
    }
    @Override protected void onCreate(Bundle state) {
        ArrayList<String> values = getIntent().getStringArrayListExtra("gameargs");
        if (values != null) args = values.toArray(new String[0]);
        super.onCreate(state);
        nativeInitJavaCallbacks();
    }
    // JNI asks for a SAF fallback only after normal POSIX fopen/mkdir fails. This build has
    // an already-resolved game directory and no additional document grant to pass to the engine.
    public int getFD(byte[] path, int mode) { return -1; }
    public int mkdir(byte[] path) { return -1; }
    public void playVideo(byte[] bytes) {
        try {
            final File root = new File(getFilesDir(), "active/game").getCanonicalFile();
            String path = new String(bytes, StandardCharsets.UTF_8).replace('\\','/');
            final File movie = (new File(path).isAbsolute() ? new File(path) : new File(root, path)).getCanonicalFile();
            if (!movie.toPath().startsWith(root.toPath()) || !movie.isFile()) return;
            runOnUiThread(() -> play(movie));
        } catch (IOException ignored) { }
    }
    private void play(File file) {
        if (isFinishing()) return;
        Dialog dialog = new Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        SurfaceView surface = new SurfaceView(this);
        dialog.setContentView(surface);
        MediaPlayer player = new MediaPlayer();
        dialog.setOnDismissListener(d -> player.release());
        surface.setOnClickListener(v -> dialog.dismiss());
        surface.getHolder().addCallback(new SurfaceHolder.Callback() {
            public void surfaceCreated(SurfaceHolder holder) {
                try (FileInputStream stream = new FileInputStream(file)) {
                    player.setDataSource(stream.getFD()); player.setDisplay(holder);
                    player.setOnPreparedListener(MediaPlayer::start);
                    player.setOnCompletionListener(p -> dialog.dismiss());
                    player.setOnErrorListener((p, what, extra) -> { dialog.dismiss(); return true; });
                    player.prepareAsync();
                } catch (IOException | RuntimeException e) { dialog.dismiss(); }
            }
            public void surfaceChanged(SurfaceHolder h, int f, int w, int t) {}
            public void surfaceDestroyed(SurfaceHolder h) {}
        });
        dialog.show();
    }
}
