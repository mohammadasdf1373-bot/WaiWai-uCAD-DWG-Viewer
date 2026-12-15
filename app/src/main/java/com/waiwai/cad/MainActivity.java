package com.waiwai.cad;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Build;
import android.util.Base64;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.view.Choreographer;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.ucad.mobile.NativeBridge;

import java.io.IOException;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity implements SurfaceHolder.Callback, Choreographer.FrameCallback {
    private static final int PICK_DWG = 41;

    private final NativeBridge engine = new NativeBridge();
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private long handle = 0L;
    private SurfaceView surfaceView;
    private TextView status;
    private volatile boolean surfaceReady = false;
    private volatile boolean drawingLoaded = false;
    // uCAD may continue reading the descriptor on a native worker after the JNI call returns.
    private volatile ParcelFileDescriptor activeDrawingFd;
    private boolean frameScheduled = false;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xff101820);

        LinearLayout toolbar = new LinearLayout(this);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        toolbar.setPadding(16, 8, 16, 8);
        toolbar.setBackgroundColor(0xff172b3a);

        TextView title = new TextView(this);
        title.setText("WaiWai · uCAD DWG");
        title.setTextColor(0xffffffff);
        title.setTextSize(19);
        toolbar.addView(title, new LinearLayout.LayoutParams(0, 52, 1));

        Button open = new Button(this);
        open.setText("انتخاب فایل DWG");
        toolbar.addView(open, new LinearLayout.LayoutParams(-2, 52));
        open.setOnClickListener(v -> chooseDrawing());

        root.addView(toolbar, new LinearLayout.LayoutParams(-1, -2));

        FrameLayout workArea = new FrameLayout(this);
        surfaceView = new SurfaceView(this);
        surfaceView.getHolder().addCallback(this);
        workArea.addView(surfaceView, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout centerControls = new LinearLayout(this);
        centerControls.setOrientation(LinearLayout.VERTICAL);
        centerControls.setGravity(Gravity.CENTER);
        centerControls.setPadding(24, 24, 24, 24);
        centerControls.setBackgroundColor(0x66202f3b);

        Button choose = new Button(this);
        choose.setText("انتخاب و بازکردن فایل DWG");
        choose.setTextSize(18);
        choose.setAllCaps(false);
        centerControls.addView(choose, new LinearLayout.LayoutParams(-1, 64));
        choose.setOnClickListener(v -> chooseDrawing());

        Button diagnostics = new Button(this);
        diagnostics.setText("گزارش علت بسته‌شدن نسخه قبلی");
        diagnostics.setTextSize(16);
        diagnostics.setAllCaps(false);
        LinearLayout.LayoutParams diagnosticParams =
            new LinearLayout.LayoutParams(-1, 60);
        diagnosticParams.topMargin = 18;
        centerControls.addView(diagnostics, diagnosticParams);
        diagnostics.setOnClickListener(v -> showPreviousExitReport());

        FrameLayout.LayoutParams controlsParams = new FrameLayout.LayoutParams(
            -1, -2, Gravity.CENTER);
        centerControls.setClickable(true);
        centerControls.setFocusable(true);
        centerControls.setElevation(100f);
        workArea.addView(centerControls, controlsParams);
        centerControls.bringToFront();
        choose.bringToFront();
        diagnostics.bringToFront();
        root.addView(workArea, new LinearLayout.LayoutParams(-1, 0, 1));

        status = new TextView(this);
        status.setTextColor(0xffd7e3ed);
        status.setTextSize(14);
        status.setPadding(14, 10, 14, 12);
        status.setText("موتور uCAD در حال راه‌اندازی است…");
        status.setGravity(Gravity.CENTER);
        status.setOnClickListener(v -> chooseDrawing());
        root.addView(status, new LinearLayout.LayoutParams(-1, -2));
        setContentView(root);

        try {
            handle = engine.nativeCreate(getResources().getDisplayMetrics().density);
            status.setText(handle != 0L
                ? "موتور uCAD بارگذاری شد؛ یک فایل DWG انتخاب کنید."
                : "موتور بارگذاری شد اما ساخت نمونه موتور ناموفق بود.");
        } catch (Throwable t) {
            status.setText("خطای بارگذاری موتور: " + t.getClass().getSimpleName() + " — " + t.getMessage());
        }
    }


    // Android 11+ keeps a diagnostic record for the previous process, including
    // native tombstones when the OS makes them available to the app.
    private void showPreviousExitReport() {
        // Historical exit traces may be slow or block in the platform provider.
        // Never read them on the Android main/UI thread.
        status.setText("در حال تهیه گزارش فنی در پس‌زمینه…");
        final android.app.ProgressDialog progress =
            android.app.ProgressDialog.show(this, "گزارش‌گیری", "لطفاً صبر کنید…", true, false);
        Thread worker = new Thread(() -> {
            final String report = buildPreviousExitReport();
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                progress.dismiss();
                TextView body = new TextView(this);
                body.setText(report);
                body.setTextIsSelectable(true);
                body.setPadding(28, 20, 28, 20);
                android.widget.ScrollView scroll = new android.widget.ScrollView(this);
                scroll.addView(body);
                new android.app.AlertDialog.Builder(this)
                    .setTitle("گزارش فنی بسته‌شدن برنامه")
                    .setView(scroll)
                    .setNegativeButton("بستن", null)
                    .setPositiveButton("ارسال گزارش", (dialog, which) -> {
                        Intent share = new Intent(Intent.ACTION_SEND);
                        share.setType("text/plain");
                        share.putExtra(Intent.EXTRA_SUBJECT, "WaiWai crash diagnostic");
                        share.putExtra(Intent.EXTRA_TEXT, report);
                        startActivity(Intent.createChooser(share, "ارسال گزارش خطا"));
                    })
                    .show();
            });
        }, "WaiWai-Diagnostics");
        worker.setDaemon(true);
        worker.start();
    }

    private String buildPreviousExitReport() {
        StringBuilder out = new StringBuilder();
        out.append("WaiWai diagnostic report\\n")
            .append("Android SDK: ").append(Build.VERSION.SDK_INT).append("\\n")
            .append("Device: ").append(Build.MANUFACTURER).append(" ")
            .append(Build.MODEL).append("\\n");
        if (Build.VERSION.SDK_INT < 30) {
            return out.append("ApplicationExitInfo requires Android 11 or newer.").toString();
        }
        try {
            ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
            java.util.List<ApplicationExitInfo> exits =
                am.getHistoricalProcessExitReasons(getPackageName(), 0, 5);
            if (exits == null || exits.isEmpty()) {
                return out.append("No historical process exit record returned by Android.").toString();
            }
            int index = 0;
            for (ApplicationExitInfo info : exits) {
                out.append("\\n--- Exit #").append(++index).append(" ---\\n")
                    .append("Reason: ").append(exitReasonName(info.getReason()))
                    .append(" (").append(info.getReason()).append(")\\n")
                    .append("Timestamp: ").append(info.getTimestamp()).append("\\n")
                    .append("Status: ").append(info.getStatus()).append("\\n")
                    .append("Description: ").append(info.getDescription()).append("\\n")
                    .append("PSS: ").append(info.getPss()).append(" KB; RSS: ")
                    .append(info.getRss()).append(" KB\\n");
                InputStream trace = info.getTraceInputStream();
                if (trace != null) {
                    try (InputStream in = trace; ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
                        byte[] buffer = new byte[8192];
                        int n;
                        while ((n = in.read(buffer)) != -1 && bytes.size() < 1024 * 1024) {
                            bytes.write(buffer, 0, n);
                        }
                        byte[] raw = bytes.toByteArray();
                        String decoded = new String(raw, StandardCharsets.UTF_8);
                        boolean printable = decoded.length() > 0;
                        for (int i = 0; i < Math.min(decoded.length(), 300); i++) {
                            char ch = decoded.charAt(i);
                            if (ch < 9 || (ch > 13 && ch < 32)) { printable = false; break; }
                        }
                        out.append("Trace (").append(raw.length).append(" bytes):\\n");
                        out.append(printable ? decoded : Base64.encodeToString(raw, Base64.NO_WRAP));
                        out.append("\\n");
                    } catch (Exception e) {
                        out.append("Trace read error: ").append(e).append("\\n");
                    }
                } else {
                    out.append("Native/ANR trace unavailable from Android for this exit.\\n");
                }
            }
        } catch (Throwable t) {
            out.append("Diagnostic read failed: ").append(t.getClass().getName())
                .append(": ").append(t.getMessage());
        }
        return out.toString();
    }

    private String exitReasonName(int reason) {
        if (Build.VERSION.SDK_INT < 30) return String.valueOf(reason);
        switch (reason) {
            case ApplicationExitInfo.REASON_CRASH: return "JAVA_CRASH";
            case ApplicationExitInfo.REASON_CRASH_NATIVE: return "NATIVE_CRASH";
            case ApplicationExitInfo.REASON_ANR: return "ANR";
            case ApplicationExitInfo.REASON_LOW_MEMORY: return "LOW_MEMORY";
            case ApplicationExitInfo.REASON_SIGNALED: return "SIGNALED";
            case ApplicationExitInfo.REASON_EXIT_SELF: return "EXIT_SELF";
            case ApplicationExitInfo.REASON_USER_REQUESTED: return "USER_REQUESTED";
            default: return "OTHER";
        }
    }

    private void chooseDrawing() {
        status.setText("در حال باز کردن انتخاب‌گر فایل…");
        try {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            // Many file providers expose DWG as application/octet-stream or */*.
            i.setType("*/*");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            startActivityForResult(i, PICK_DWG);
        } catch (android.content.ActivityNotFoundException | SecurityException first) {
            // Fallback for devices whose document picker is disabled or unavailable.
            try {
                Intent fallback = new Intent(Intent.ACTION_GET_CONTENT);
                fallback.addCategory(Intent.CATEGORY_OPENABLE);
                fallback.setType("*/*");
                fallback.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivityForResult(Intent.createChooser(fallback, "انتخاب فایل DWG"), PICK_DWG);
            } catch (Throwable second) {
                status.setText("باز کردن فایل‌گزین ناموفق بود: " + second.getClass().getSimpleName()
                    + " — " + second.getMessage());
                android.widget.Toast.makeText(this, "فایل‌گزین در گوشی باز نشد", android.widget.Toast.LENGTH_LONG).show();
            }
        } catch (Throwable t) {
            status.setText("خطا در اجرای انتخاب فایل: " + t.getClass().getSimpleName() + " — " + t.getMessage());
            android.widget.Toast.makeText(this, "خطا: " + t.getMessage(), android.widget.Toast.LENGTH_LONG).show();
        }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != PICK_DWG || resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        try {
            getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (SecurityException ignored) { }
        final String name = displayName(uri);
        status.setText("در حال بازکردن " + name + " …");
        io.execute(() -> {
            String result;
            try {
                ParcelFileDescriptor pfd = getContentResolver().openFileDescriptor(uri, "r");
                if (pfd == null) throw new IOException("فایل قابل خواندن نیست");

                // Keep the descriptor alive: the native DWG loader may read it asynchronously.
                ParcelFileDescriptor previous = activeDrawingFd;
                activeDrawingFd = pfd;
                if (previous != null) {
                    try { engine.nativeCancelOpen(handle); } catch (Throwable ignored) { }
                    try { previous.close(); } catch (IOException ignored) { }
                }

                result = engine.nativeOpenDrawingFd(handle, pfd.getFd(), name);

                // Wait for the native loader to finish while retaining the descriptor.
                boolean loaded = false;
                int progress = 0;
                for (int attempt = 0; attempt < 120; attempt++) {
                    loaded = engine.nativeHasDrawing(handle);
                    if (loaded) break;
                    progress = engine.nativeOpenProgress(handle);
                    Thread.sleep(250L);
                }
                if (loaded) engine.nativeFitView(handle);
                final boolean finalLoaded = loaded;
                final int finalProgress = progress;
                final String message = finalLoaded
                    ? "فایل در موتور uCAD بارگذاری شد: " + name + (result == null || result.isEmpty() ? "" : "\n" + result)
                    : "خواندن فایل کامل نشد: " + name + " (پیشرفت موتور: " + finalProgress + ")"
                        + (result == null || result.isEmpty() ? "" : "\n" + result);
                runOnUiThread(() -> {
                    drawingLoaded = finalLoaded;
                    status.setText(message);
                    if (drawingLoaded) scheduleFrame();
                });
            } catch (Throwable t) {
                final String message = "خطا در بازکردن فایل: " + t.getClass().getSimpleName() + " — " + t.getMessage();
                runOnUiThread(() -> status.setText(message));
            }
        });
    }

    private String displayName(Uri uri) {
        try (Cursor c = getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (i >= 0) return c.getString(i);
            }
        } catch (Exception ignored) { }
        return uri.getLastPathSegment() == null ? "drawing.dwg" : uri.getLastPathSegment();
    }

    @Override public void surfaceCreated(SurfaceHolder holder) {
        if (handle == 0L) return;
        try {
            engine.nativeSurfaceCreated(handle, holder.getSurface());
            surfaceReady = true;
            // Do not call the native renderer until a drawing has actually loaded.
            if (drawingLoaded) scheduleFrame();
        } catch (Throwable t) {
            runOnUiThread(() -> status.setText("خطای ایجاد سطح نمایش: " + t.getMessage()));
        }
    }

    @Override public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
        if (handle != 0L) engine.nativeSurfaceChanged(handle, width, height);
    }

    @Override public void surfaceDestroyed(SurfaceHolder holder) {
        surfaceReady = false;
        if (handle != 0L) {
            try { engine.nativeSurfaceDestroyed(handle); } catch (Throwable ignored) { }
        }
    }

    private void scheduleFrame() {
        if (!frameScheduled && surfaceReady && drawingLoaded) {
            frameScheduled = true;
            Choreographer.getInstance().postFrameCallback(this);
        }
    }

    @Override public void doFrame(long frameTimeNanos) {
        frameScheduled = false;
        if (!surfaceReady || handle == 0L || !drawingLoaded) return;
        try { engine.nativeDrawFrame(handle); }
        catch (Throwable t) {
            status.setText("خطای رندر موتور: " + t.getMessage());
            return;
        }
        scheduleFrame();
    }

    @Override protected void onDestroy() {
        surfaceReady = false;
        drawingLoaded = false;
        Choreographer.getInstance().removeFrameCallback(this);
        io.shutdownNow();
        if (handle != 0L) {
            try { engine.nativeCancelOpen(handle); } catch (Throwable ignored) { }
            try { engine.nativeReleaseGl(handle); } catch (Throwable ignored) { }
            try { engine.nativeDestroy(handle); } catch (Throwable ignored) { }
            handle = 0L;
        }
        ParcelFileDescriptor pfd = activeDrawingFd;
        activeDrawingFd = null;
        if (pfd != null) {
            try { pfd.close(); } catch (IOException ignored) { }
        }
        super.onDestroy();
    }
}
