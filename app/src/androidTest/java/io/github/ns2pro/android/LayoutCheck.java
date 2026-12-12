package io.github.ns2pro.android;

import android.app.Activity;
import io.github.ns2pro.protocol.Access;
import android.app.Presentation;
import android.app.Instrumentation;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.ImageReader;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.PixelCopy;
import android.view.View;
import java.io.File;
import java.io.FileOutputStream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Opt-in screenshot test. Only dispatch inside our own Presentation on a private display. */
public final class LayoutCheck extends Instrumentation {
    @Override public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        start();
    }

    @Override public void onStart() {
        Bundle report = new Bundle();
        int result = Activity.RESULT_CANCELED;
        try {
            inspect("tablet",3040,1904,440,true);
            inspect("phone",1080,2400,480,false);
            report.putString("result","Layout snapshots complete");
            result = Activity.RESULT_OK;
        } catch (Throwable e) {
            report.putString("error",android.util.Log.getStackTraceString(e));
        } finally {
            finish(result,report);
        }
    }

    private void inspect(String name, int width, int height, int dpi, boolean tablet) throws Exception {
        Context ctx = getTargetContext();
        DisplayManager displays = ctx.getSystemService(DisplayManager.class);
        Handler main = new Handler(Looper.getMainLooper());
        try (ImageReader reader = ImageReader.newInstance(width,height,PixelFormat.RGBA_8888,3)) {
            reader.setOnImageAvailableListener(r -> {
                try (android.media.Image ignored = r.acquireLatestImage()) { /* drain surface */ }
            },main);
            VirtualDisplay screen = displays.createVirtualDisplay("NS2ProCon-"+name,width,height,dpi,
                    reader.getSurface(), DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY
                            | DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION);
            if (screen == null) throw new IllegalStateException("Cannot create private display");
            Presentation[] panel = new Presentation[1];
            try {
                int id = screen.getDisplay().getDisplayId();
                if (id <= 0) throw new IllegalStateException("Expected private display");
                runOnMainSync(() -> {
                    panel[0] = new TestPanel(ctx,screen.getDisplay());
                    panel[0].show();
                });
                Presentation activity = panel[0];
                View root = activity.getWindow().getDecorView();
                if (activity.getDisplay().getDisplayId() != id) throw new IllegalStateException("Wrong display");
                waitForIdleSync();
                for (int n = 0; n < 60 && !root.isLaidOut(); n++) SystemClock.sleep(50);
                SystemClock.sleep(400);
                if (root.getWidth()!=width || root.getHeight()!=height) {
                    throw new IllegalStateException("Unexpected size "+root.getWidth()+" x "+root.getHeight());
                }
                snapshot(activity,name+"-overview");
                float unit = dpi / 160f;
                for (int page = 0; page < 2; page++) {
                    float x = tablet ? (640+page*280)*unit : width/2f;
                    float y = tablet ? 374*unit : (579+page*67)*unit;
                    tap(root,x,y);
                    snapshot(activity,name+(page==0 ? "-game" : "-dsu"));
                    if (page==0) {
                        for (Access scenario : new Access[]{Access.STOPPED,Access.REQUEST,Access.MANAGE,Access.GRANTED}) {
                            runOnMainSync(() -> ((TestPanel)activity).showAccess(scenario));
                            snapshot(activity,name+"-"+scenario.name().toLowerCase(java.util.Locale.ROOT));
                        }
                        runOnMainSync(() -> ((TestPanel)activity).showAccess(Access.MISSING));
                    }
                    tap(root,tablet ? 87*unit : width/8f,tablet ? 164*unit : height-24*unit);
                }
                for (int i = 1; i <= 3; i++) {
                    float x = tablet ? 87*unit : (i+0.5f)*width/4;
                    float y = tablet ? (164+i*50)*unit : height-24*unit;
                    tap(root,x,y);
                    snapshot(activity,name+new String[]{"","-test","-mapping","-settings"}[i]);
                    if (i==1 && tablet) {
                        tap(root,345*unit,93*unit);
                        snapshot(activity,name+"-haptics");
                        tap(root,405*unit,93*unit);
                        snapshot(activity,name+"-motion");
                    }
                }
            } finally {
                if (panel[0]!=null) runOnMainSync(panel[0]::dismiss);
                waitForIdleSync();
                screen.release();
                reader.setOnImageAvailableListener(null,null);
            }
        }
    }

    private void tap(View root, float x, float y) {
        long t = SystemClock.uptimeMillis();
        for (int action: new int[]{MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
            runOnMainSync(() -> {
                MotionEvent e = MotionEvent.obtain(t,SystemClock.uptimeMillis(),action,x,y,0);
                try { root.dispatchTouchEvent(e); } finally { e.recycle(); }
            });
            SystemClock.sleep(55);
        }
    }

    private void snapshot(Presentation a, String name) throws Exception {
        waitForIdleSync();
        SystemClock.sleep(350);
        View root = a.getWindow().getDecorView();
        Bitmap image = Bitmap.createBitmap(root.getWidth(),root.getHeight(),Bitmap.Config.ARGB_8888);
        CountDownLatch done = new CountDownLatch(1);
        AtomicInteger status = new AtomicInteger(-1);
        runOnMainSync(() -> PixelCopy.request(a.getWindow(),image,r -> {
            status.set(r);
            done.countDown();
        },new Handler(Looper.getMainLooper())));
        if (!done.await(3,TimeUnit.SECONDS) || status.get()!=PixelCopy.SUCCESS) {
            throw new IllegalStateException("PixelCopy "+status.get());
        }
        File output = new File(getTargetContext().getCacheDir(),"layout-"+name+".png");
        try (FileOutputStream stream = new FileOutputStream(output)) {
            if (!image.compress(Bitmap.CompressFormat.PNG,100,stream)) throw new IllegalStateException(name);
        } finally { image.recycle(); }
    }
}
