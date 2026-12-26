package com.sesame;

import android.content.Context;
import android.content.ContextWrapper;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.graphics.SurfaceTexture;
import android.view.Surface;

public final class VirtualDisplayTool {

    private static final int FLAG_PUBLIC = 1 << 0;
    private static final int FLAG_OWN_CONTENT_ONLY = 1 << 3;
    private static final int FLAG_TRUSTED = 1 << 10;
    private static final int FLAG_OWN_DISPLAY_GROUP = 1 << 11;
    private static final int FLAG_SUPPORTS_TOUCH = 1 << 6;
    private static final int FLAG_ALWAYS_UNLOCKED = 1 << 12;

    private static SurfaceTexture sTexture;

    public static void main(String[] args) {
        try {
            Looper.prepareMainLooper();
            Object at = Class.forName("android.app.ActivityThread")
                    .getMethod("systemMain").invoke(null);
            Context ctx = (Context) at.getClass().getMethod("getSystemContext").invoke(at);
            Context shellCtx = new ContextWrapper(ctx) {
                @Override
                public String getPackageName() {
                    return "com.android.shell";
                }

                @Override
                public String getOpPackageName() {
                    return "com.android.shell";
                }
            };
            java.lang.reflect.Constructor<DisplayManager> ctor =
                    DisplayManager.class.getDeclaredConstructor(Context.class);
            ctor.setAccessible(true);
            DisplayManager dm = ctor.newInstance(shellCtx);
            DisplayMetrics metrics = shellCtx.getResources().getDisplayMetrics();
            int width = args.length > 0 ? Integer.parseInt(args[0]) : 1080;
            int height = args.length > 1 ? Integer.parseInt(args[1]) : 2400;
            int dpi = args.length > 2 ? Integer.parseInt(args[2]) : metrics.densityDpi;
            int flags = FLAG_PUBLIC | FLAG_OWN_CONTENT_ONLY | FLAG_TRUSTED
                    | FLAG_OWN_DISPLAY_GROUP | FLAG_SUPPORTS_TOUCH | FLAG_ALWAYS_UNLOCKED;
            sTexture = new SurfaceTexture(false);
            Surface surface = new Surface(sTexture);
            new Thread(() -> {
                while (!Thread.currentThread().isInterrupted()) {
                    try {
                        sTexture.updateTexImage();
                        Thread.sleep(16L);
                    } catch (Throwable ignored) {
                    }
                }
            }, "vd-consumer").start();
            VirtualDisplay vd = dm.createVirtualDisplay(
                    "sesame-offscreen", width, height, dpi, surface, flags,
                    new VirtualDisplay.Callback() {
                        @Override
                        public void onStopped() {
                            System.out.println("VIRTUAL_DISPLAY_STOPPED");
                        }
                    }, new Handler(Looper.getMainLooper()));
            int id = vd.getDisplay().getDisplayId();
            System.out.println("VIRTUAL_DISPLAY_ID=" + id);
            System.out.println("VIRTUAL_DISPLAY_SIZE=" + width + "x" + height + "@" + dpi);
            Looper.loop();
        } catch (Throwable t) {
            t.printStackTrace();
            System.exit(1);
        }
    }
}
