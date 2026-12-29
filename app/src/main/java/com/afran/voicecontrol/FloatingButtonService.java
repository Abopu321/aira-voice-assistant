package com.afran.voicecontrol;

import android.app.Service;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.IBinder;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.ImageView;

/** A draggable floating mic button shown over other apps. Tap = listen. */
public class FloatingButtonService extends Service {

    private static FloatingButtonService instance;

    public static boolean isRunning() {
        return instance != null;
    }

    private WindowManager wm;
    private ImageView button;
    private WindowManager.LayoutParams params;

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        instance = this;
        if (button != null) return START_STICKY;
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);

        button = new ImageView(this);
        button.setImageResource(R.drawable.aira_logo);
        button.setScaleType(ImageView.ScaleType.CENTER_CROP);
        button.setElevation(12f);

        int size = (int) (64 * getResources().getDisplayMetrics().density);
        params = new WindowManager.LayoutParams(
                size, size,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START;
        params.x = 24;
        params.y = 400;

        button.setOnTouchListener(new View.OnTouchListener() {
            private int startX, startY;
            private float touchX, touchY;
            private boolean moved;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        startX = params.x;
                        startY = params.y;
                        touchX = e.getRawX();
                        touchY = e.getRawY();
                        moved = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        int dx = (int) (e.getRawX() - touchX);
                        int dy = (int) (e.getRawY() - touchY);
                        if (Math.abs(dx) > 12 || Math.abs(dy) > 12) moved = true;
                        android.util.DisplayMetrics dm =
                                getResources().getDisplayMetrics();
                        params.x = Math.max(0, Math.min(startX + dx,
                                dm.widthPixels - button.getWidth()));
                        params.y = Math.max(0, Math.min(startY + dy,
                                dm.heightPixels - button.getHeight()));
                        try {
                            wm.updateViewLayout(button, params);
                        } catch (Exception ignored) { }
                        return true;
                    case MotionEvent.ACTION_CANCEL:
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (!moved) {
                            Intent i = new Intent(FloatingButtonService.this, MainActivity.class);
                            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                                    | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                            MainActivity.autostartRequested = true;
                            startActivity(i);
                        }
                        return true;
                }
                return false;
            }
        });

        try {
            wm.addView(button, params);
        } catch (Exception e) {
            // Overlay permission revoked between check and start.
            button = null;
            stopSelf();
            return START_NOT_STICKY;
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        if (instance == this) instance = null;
        if (button != null && wm != null) {
            try {
                wm.removeView(button);
            } catch (Exception ignored) { }
            button = null;
        }
        super.onDestroy();
    }
}
