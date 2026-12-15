package com.ucad.mobile;

import android.view.Surface;

/**
 * Minimal Java binding for the exported JNI entry points in libucadmobile.so.
 * Native symbols are exported as Java_com_ucad_mobile_NativeBridge_*.
 */
public final class NativeBridge {
    static {
        System.loadLibrary("ucadmobile");
    }

    public native long nativeCreate(float density);
    public native void nativeDestroy(long handle);
    public native void nativeSurfaceCreated(long handle, Surface surface);
    public native void nativeSurfaceChanged(long handle, int width, int height);
    public native void nativeSurfaceDestroyed(long handle);
    public native boolean nativeDrawFrame(long handle);
    public native String nativeOpenDrawingFd(long handle, int fd, String fileName);
    public native boolean nativeFitView(long handle);\n    /** Zoom the current drawing by a multiplicative factor (greater than 1 zooms in). */\n    public native boolean nativeZoomBy(long handle, double factor);
    public native boolean nativeHasDrawing(long handle);
    public native int nativeOpenProgress(long handle);
    public native void nativeReleaseGl(long handle);
    public native void nativeCancelOpen(long handle);
}
