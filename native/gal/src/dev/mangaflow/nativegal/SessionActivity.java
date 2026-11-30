// SPDX-License-Identifier: GPL-2.0-or-later
package dev.mangaflow.nativegal;

import android.app.Activity;
import android.app.ActivityManager;
import android.os.SystemClock;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Button;
import java.io.*;
import java.nio.channels.FileLock;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.*;

/** No network or storage permission. POSIX-only engines get exactly one private game tree.
 * Older saves belong to Kayo's separate UID. A failed commit leaves this tree for recovery. */
public final class SessionActivity extends Activity {
    static final String AUTH = "dev.mangaflow.gal.native";
    private static final ExecutorService jobs = Executors.newSingleThreadExecutor();
    private static final int PLAY = 41;
    private static final long MAX_SAVE = 768L << 20;
    private TextView status;
    private Button retry;
    private Uri grant;
    private File work, play, saves;
    private RandomAccessFile lockFile;
    private FileLock lock;
    private volatile boolean cancelled;
    private boolean playing, saving, kiri;

    public void onCreate(Bundle state) {
        super.onCreate(state);
        grant = getIntent().getData();
        if (grant == null || !"content".equals(grant.getScheme()) || !AUTH.equals(grant.getAuthority())
                || grant.getPathSegments().size() != 1 || !grant.getLastPathSegment().matches("[0-9a-f-]{36}")) {
            finish(); return;
        }
        kiri = getPackageName().equals("dev.mangaflow.gal.kirikiri");
        work = new File(getFilesDir(), "active");
        play = new File(work, "game");
        saves = new File(work, "engine");
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setGravity(Gravity.CENTER);
        status = new TextView(this); status.setTextSize(18); layout.addView(status);
        retry = new Button(this); retry.setText("重试"); retry.setVisibility(android.view.View.GONE);
        retry.setOnClickListener(v -> begin()); layout.addView(retry);
        Button close = new Button(this); close.setText("返回 Kayo"); close.setOnClickListener(v -> finish());
        layout.addView(close); setContentView(layout);
        try {
            lockFile = new RandomAccessFile(new File(getFilesDir(), "game.lock"), "rw");
            lock = lockFile.getChannel().tryLock();
            if (lock == null) throw new IOException();
        } catch (Exception busy) { status.setText("已有游戏正在运行，请先退出当前游戏。"); return; }
        playing = state != null && state.getBoolean("playing");
        saving = state != null && state.getBoolean("saving");
        if (!playing) begin(); else status.setText("游戏运行中");
    }
    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out); out.putBoolean("playing", playing); out.putBoolean("saving", saving);
    }
    private void begin() {
        retry.setVisibility(android.view.View.GONE);
        status.setText(saving ? "正在保存并返回作品" : "正在准备这部游戏的文件");
        jobs.execute(() -> {
            try {
                if (saving) { saveAndFinish(); return; }
                String old = getSharedPreferences("session", 0).getString("ready", null);
                if (old != null && !old.equals(grant.toString())) {
                    awaitEngineExit();
                    Uri owner = Uri.parse(old);
                    if (!closed(owner)) { commit(owner); message(owner, "finish", null); }
                    remember(null);
                }
                checkCancelled();
                if (!grant.toString().equals(old)) {
                    removeTree(work);
                    removeTree(new File(getCacheDir(), "outgoing"));
                    if (!play.mkdirs() || !saves.mkdirs()) throw new IOException("无法准备游戏目录。");
                    // A resumed preparation can reclaim only its own active token.
                    message(grant, "claim", null);
                    unpackGame();
                    restore();
                    checkCancelled();
                    remember(grant.toString());
                }
                runOnUiThread(() -> {
                    if (cancelled || isFinishing()) return;
                    try {
                        Intent start = new Intent();
                        if (kiri) {
                            start.setClassName(this, "com.yuri.kirikiri2.MainActivity");
                            start.putExtra("dev.enginehost.runtime.PATH", play.getAbsolutePath());
                            start.putExtra("dev.enginehost.runtime.SAVE_PATH", saves.getAbsolutePath());
                        } else {
                            start.setClassName(this, "com.yuri.onscripter.ONScripter");
                            ArrayList<String> args = new ArrayList<>(Arrays.asList("--root", play.getPath(), "--save-dir", saves.getPath()));
                            if (!new File(play, "default.ttf").isFile()) {
                                for (String name : new String[]{"NotoSansCJK-Regular.ttc", "NotoSerifCJK-Regular.ttc", "Roboto-Regular.ttf"}) {
                                    File fallback = new File("/system/fonts", name);
                                    if (fallback.isFile()) { args.add("--font"); args.add(fallback.getPath()); break; }
                                }
                            }
                            start.putStringArrayListExtra("gameargs", args);
                        }
                        start.putExtra("kayo-session", grant.toString());
                        message(grant, "start", null);
                        playing = true; startActivityForResult(start, PLAY);
                    } catch (Exception e) { playing = false; fail(e); }
                });
            } catch (Exception e) { fail(e); }
        });
    }
    private void checkCancelled() throws IOException { if (cancelled) throw new InterruptedIOException(); }
    private void remember(String token) throws IOException {
        if (!getSharedPreferences("session", 0).edit().putString("ready", token).commit()) throw new IOException("无法写入会话记录。");
    }
    private void fail(Exception e) {
        runOnUiThread(() -> {
            if (isFinishing() || cancelled) return;
            status.setText((saving ? "存档保留在本机，写回失败。" : "无法打开这部游戏。") +
                (e.getLocalizedMessage() == null ? "" : "\n" + e.getLocalizedMessage()));
            retry.setVisibility(android.view.View.VISIBLE);
        });
    }
    private void message(Uri uri, String method, Bundle extra) throws IOException {
        Bundle result = getContentResolver().call(uri, method, uri.getLastPathSegment(), extra);
        if (result == null || !result.getBoolean("ok")) throw new IOException("Kayo 未确认这次操作。");
    }
    private boolean closed(Uri owner) throws IOException {
        Bundle answer = getContentResolver().call(owner, "closed", owner.getLastPathSegment(), null);
        if (answer == null || !answer.getBoolean("ok")) throw new IOException("无法确认旧存档是否已提交。");
        return answer.getBoolean("closed");
    }
    private void unpackGame() throws IOException {
        Uri bundle = grant.buildUpon().appendPath("game").build();
        try (ParcelFileDescriptor fd = getContentResolver().openFileDescriptor(bundle, "r")) {
            if (fd == null) throw new IOException("无法打开游戏数据。");
            DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(fd.getFileDescriptor()), 131072));
            byte[] buf = new byte[98304];
            long total = 0, report = 0;
            while (true) {
                checkCancelled();
                int kind = in.readUnsignedByte(); if (kind == 0) break;
                if (kind != 1 && kind != 2) throw new IOException("无效的游戏数据。");
                String relative = in.readUTF();
                if (!relative.contains("/")) {
                    String lower = relative.toLowerCase(Locale.ROOT);
                    if (Arrays.asList("data.xp3","startup.tjs","0.txt","00.txt","nscript.dat","nscript.___","nscr_sec.dat",
                        "onscript.nt2","onscript.nt3","default.ttf","savedata").contains(lower)) relative = lower;
                } else if (kiri && relative.regionMatches(true, 0, "savedata/", 0, 9)) relative = "savedata/" + relative.substring(9);
                File target = child(play, relative);
                if (kind == 1) {
                    if (!target.mkdir()) throw new IOException("目录重名：" + relative);
                } else {
                    if (!target.createNewFile()) throw new IOException("文件重名：" + relative);
                    try (OutputStream out = new BufferedOutputStream(new FileOutputStream(target))) {
                        int n;
                        while ((n = in.readInt()) != 0) {
                            checkCancelled();
                            if (n < 0 || n > buf.length) throw new IOException("游戏文件数据截断。");
                            in.readFully(buf, 0, n); out.write(buf, 0, n);
                            total += n;
                            if (total - report >= (32L << 20)) {
                                report = total; final long mb = total >> 20;
                                runOnUiThread(() -> status.setText("正在准备游戏，已读取 " + mb + " MB"));
                            }
                        }
                    }
                }
            }
            fd.checkError();
        }
    }
    private void restore() throws IOException {
        Uri uri = grant.buildUpon().appendPath("save").build();
        ParcelFileDescriptor handle;
        try { handle = getContentResolver().openFileDescriptor(uri, "r"); }
        catch (FileNotFoundException noSave) { return; }
        if (handle == null) throw new IOException("无法读取上次存档。");
        try (ZipInputStream zip = new ZipInputStream(new BufferedInputStream(new ParcelFileDescriptor.AutoCloseInputStream(handle)))) {
        // A saved snapshot is authoritative, including deliberately deleted slots. Keep bundled
        // seed saves only on the first launch where Kayo reported that no snapshot exists.
        removeTree(saves); if (!saves.mkdirs()) throw new IOException("无法建立存档目录。");
        if (kiri) removeTree(new File(play, "savedata"));
            long remaining = MAX_SAVE; int count = 0;
            for (ZipEntry entry; (entry = zip.getNextEntry()) != null;) {
                String path = entry.getName();
                File file;
                if (path.startsWith("engine/")) file = child(saves, path.substring(7));
                else if (kiri && path.startsWith("savedata/")) file = child(new File(play, "savedata"), path.substring(9));
                else throw new IOException("存档目录与内核不符。");
                if (++count > 20000 || entry.isDirectory()) throw new IOException("无效的存档索引。");
                file.getParentFile().mkdirs();
                try (OutputStream out = new FileOutputStream(file)) { remaining -= copy(zip, out, remaining); }
            }
        }
    }
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == PLAY) { playing = false; saving = true; begin(); }
    }
    private void awaitEngineExit() throws IOException {
        ActivityManager am = (ActivityManager)getSystemService(ACTIVITY_SERVICE);
        long deadline = SystemClock.elapsedRealtime() + 20000;
        while (true) {
            checkCancelled();
            List<ActivityManager.RunningAppProcessInfo> processes = am.getRunningAppProcesses();
            if (processes == null) throw new IOException("无法确认游戏已停止写入。");
            boolean running = false;
            for (ActivityManager.RunningAppProcessInfo proc : processes)
                if (proc.uid == android.os.Process.myUid() && (getPackageName() + ":game").equals(proc.processName)) running = true;
            if (!running) return;
            if (SystemClock.elapsedRealtime() >= deadline) throw new IOException("核心尚未关闭，请稍后重试写回。");
            SystemClock.sleep(120);
        }
    }
    private void saveAndFinish() throws IOException {
        awaitEngineExit();
        if (!closed(grant)) {
            commit(grant);
            message(grant, "finish", null);
        }
        remember(null);
        removeTree(work);
        runOnUiThread(this::finish);
    }
    private void commit(Uri owner) throws IOException {
        File outgoing = new File(getCacheDir(), "outgoing");
        if (!outgoing.isDirectory() && !outgoing.mkdirs()) throw new IOException("无法创建存档暂存目录。");
        File zip = File.createTempFile("save-", ".zip", outgoing);
        try {
            long[] capacity = {MAX_SAVE, 20000};
            try (ZipOutputStream out = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(zip)))) {
                pack(saves, "engine/", out, capacity);
                if (kiri) pack(new File(play, "savedata"), "savedata/", out, capacity);
            }
            try (ParcelFileDescriptor pfd = ParcelFileDescriptor.open(zip, ParcelFileDescriptor.MODE_READ_ONLY)) {
                Bundle upload = new Bundle(); upload.putParcelable("file", pfd); message(owner, "save", upload);
            }
        } finally { zip.delete(); }
    }
    private static void pack(File base, String prefix, ZipOutputStream out, long[] cap) throws IOException {
        if (!Files.isDirectory(base.toPath(), LinkOption.NOFOLLOW_LINKS)) return;
        Files.walkFileTree(base.toPath(), new SimpleFileVisitor<Path>() {
            @Override public FileVisitResult visitFile(Path p, BasicFileAttributes attr) throws IOException {
                if (!attr.isRegularFile() || attr.isSymbolicLink()) return FileVisitResult.CONTINUE;
                if (--cap[1] < 0 || attr.size() > cap[0]) throw new IOException("游戏存档超过容量。");
                String relative = base.toPath().relativize(p).toString();
                child(base, relative);
                out.putNextEntry(new ZipEntry(prefix + relative));
                try (InputStream in = Files.newInputStream(p, LinkOption.NOFOLLOW_LINKS)) { cap[0] -= copy(in, out, cap[0]); }
                out.closeEntry(); return FileVisitResult.CONTINUE;
            }
        });
    }
    private static long copy(InputStream in, OutputStream out, long max) throws IOException {
        byte[] b = new byte[65536]; long used = 0;
        for (int n; (n = in.read(b)) >= 0;) {
            used += n; if (used > max) throw new IOException("文件超过容量。"); out.write(b, 0, n);
        }
        return used;
    }
    private static File child(File base, String path) throws IOException {
        if (path.isEmpty() || path.length() > 4096) throw new IOException("无效路径");
        for (String part : path.split("/", -1)) {
            if (part.isEmpty() || part.equals(".") || part.equals("..") || part.indexOf('\\') >= 0 || part.indexOf(':') >= 0)
                throw new IOException("资源路径越界");
        }
        File file = new File(base, path);
        if (!file.getCanonicalFile().equals(file) || !file.toPath().startsWith(base.toPath()))
            throw new IOException("游戏资源越界");
        return file;
    }
    private static void removeTree(File dir) throws IOException {
        if (!Files.exists(dir.toPath(), LinkOption.NOFOLLOW_LINKS)) return;
        Files.walkFileTree(dir.toPath(), new SimpleFileVisitor<Path>() {
            public FileVisitResult visitFile(Path f, BasicFileAttributes a) throws IOException {
                Files.delete(f); return FileVisitResult.CONTINUE;
            }
            public FileVisitResult postVisitDirectory(Path f, IOException e) throws IOException {
                if (e != null) throw e; Files.delete(f); return FileVisitResult.CONTINUE;
            }
        });
    }
    protected void onDestroy() {
        cancelled = true;
        jobs.execute(() -> { try {
            if (lock != null && !playing && !saving && grant != null && !grant.toString().equals(getSharedPreferences("session", 0).getString("ready", null)))
                try { message(grant, "abandon", null); } catch (Exception ignored) {}
            if (lock != null) lock.release(); if (lockFile != null) lockFile.close(); } catch (IOException ignored) {} });
        super.onDestroy();
    }
}
