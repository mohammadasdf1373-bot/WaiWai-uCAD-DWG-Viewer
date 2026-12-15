package com.waiwai.cad;

import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.ucad.mobile.NativeBridge;

import java.io.IOException;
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

        Button choose = new Button(this);
        choose.setText("برای آزمایش، اینجا بزنید و فایل DWG را انتخاب کنید");
        choose.setTextSize(16);
        choose.setOnClickListener(v -> chooseDrawing());
        root.addView(choose, new LinearLayout.LayoutParams(-1, 64));

        surfaceView = new SurfaceView(this);
        surfaceView.getHolder().addCallback(this);
        root.addView(surfaceView, new LinearLayout.LayoutParams(-1, 0, 1));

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
                    try { engine.nativeReleaseForOpen(handle); } catch (Throwable ignored) { }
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
