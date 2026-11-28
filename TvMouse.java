package com.kbvision.android.kbone;

import android.app.Activity;
import android.app.Application;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Bundle;
import android.os.Handler;
import android.view.ActionMode;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.SearchEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;

/** TV virtual mouse: DPAD moves a cursor, OK taps at the cursor position. */
public final class TvMouse {
    private static final float STEP = 120f;
    private static final float EDGE = 140f;
    private static final long LONG_PRESS_MS = 500L;

    private static float sX = 0f;
    private static float sY = 0f;
    private static float sTargetX = 0f;
    private static float sTargetY = 0f;
    private static int sScreenW = 1920;
    private static int sScreenH = 1080;
    private static Window.Callback sOrig;
    private static View sCursorView;
    private static boolean sDragging = false;
    private static Handler sLongPressHandler;
    private static Handler sAnimHandler;
    private static boolean sAnimating = false;
    private static boolean sInit = false;
    private static Window.Callback sDragCallback;
    private static final Runnable ANIM = new Runnable() {
        @Override public void run() {
            float dx = sTargetX - sX, dy = sTargetY - sY;
            if (Math.abs(dx) < 1f && Math.abs(dy) < 1f) {
                sX = sTargetX; sY = sTargetY; sAnimating = false;
                if (sCursorView != null) sCursorView.invalidate();
                return;
            }
            sX += dx * 0.35f;
            sY += dy * 0.35f;
            if (sCursorView != null) sCursorView.invalidate();
            if (sDragging && sDragCallback != null) dragMove(sDragCallback);
            sAnimHandler.postDelayed(this, 16L);
        }
    };

    private TvMouse() {}

    public static void install(Application app) {
        app.registerActivityLifecycleCallbacks(new Life());
    }

    public static float cursorX() { return sX; }
    public static float cursorY() { return sY; }

    public static void moveCursor(int dx, int dy) {
        sTargetX = Math.max(0f, Math.min(sScreenW - 1, sTargetX + dx));
        sTargetY = Math.max(0f, Math.min(sScreenH - 1, sTargetY + dy));
        if (sCursorView == null) { // host stub test
            sX = sTargetX; sY = sTargetY;
            return;
        }
        if (!sAnimating) {
            sAnimating = true;
            sAnimHandler = new Handler();
            sAnimHandler.post(ANIM);
        }
    }

    /** Swipe gesture: swipe up scrolls content down, swipe down scrolls it up. */
    private static void autoScroll(boolean down, Window.Callback cb) {
        if (cb == null) return;
        int cx = sScreenW / 2;
        int y1 = (int) (sScreenH * (down ? 0.85f : 0.15f));
        int y2 = (int) (sScreenH * (down ? 0.20f : 0.80f));
        MotionEvent downEv = ev(MotionEvent.ACTION_DOWN, cx, y1);
        cb.dispatchTouchEvent(downEv);
        downEv.recycle();
        for (int i = 1; i <= 8; i++) {
            MotionEvent move = ev(MotionEvent.ACTION_MOVE, cx, y1 + (y2 - y1) * i / 8);
            cb.dispatchTouchEvent(move);
            move.recycle();
        }
        MotionEvent up = ev(MotionEvent.ACTION_UP, cx, y2);
        cb.dispatchTouchEvent(up);
        up.recycle();
    }

    private static void autoScrollDown(Window.Callback cb) { autoScroll(true, cb); }
    private static void autoScrollUp(Window.Callback cb) { autoScroll(false, cb); }

    /** Kept for the compile-time test; real dispatch uses the proxy's saved callback. */
    public static boolean handleKey(Activity activity, KeyEvent ev) {
        if (activity == null || ev == null) return false;
        return handleKeyInternal(activity, ev, sOrig);
    }

    private static boolean handleKeyInternal(Activity activity, KeyEvent ev, Window.Callback orig) {
        View focus = activity.getCurrentFocus();
        if (focus instanceof EditText) return false; // let the IME receive DPAD/keys

        int key = ev.getKeyCode();
        int action = ev.getAction();
        switch (key) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
                if (action == KeyEvent.ACTION_DOWN || action == KeyEvent.ACTION_MULTIPLE) {
                    moveCursor((int) -STEP, 0);
                    if (sDragging) dragMove(orig);
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (action == KeyEvent.ACTION_DOWN || action == KeyEvent.ACTION_MULTIPLE) {
                    moveCursor((int) STEP, 0);
                    if (sDragging) dragMove(orig);
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
                if (action == KeyEvent.ACTION_DOWN || action == KeyEvent.ACTION_MULTIPLE) {
                    moveCursor(0, (int) -STEP);
                    if (sDragging) dragMove(orig);
                    if (sTargetY <= EDGE) autoScrollUp(orig);
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (action == KeyEvent.ACTION_DOWN || action == KeyEvent.ACTION_MULTIPLE) {
                    moveCursor(0, (int) STEP);
                    if (sDragging) dragMove(orig);
                    if (sTargetY >= sScreenH - EDGE) autoScrollDown(orig);
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
                if (action == KeyEvent.ACTION_DOWN) {
                    sDragCallback = orig;
                    sLongPressHandler = new Handler();
                    sLongPressHandler.postDelayed(new Runnable() {
                        @Override public void run() {
                            sDragging = true;
                            dragStart(sDragCallback);
                        }
                    }, LONG_PRESS_MS);
                } else if (action == KeyEvent.ACTION_UP) {
                    if (sLongPressHandler != null) sLongPressHandler.removeCallbacksAndMessages(null);
                    if (sDragging) { dragEnd(orig); sDragging = false; sDragCallback = null; }
                    else tap(orig);
                }
                return true;
            default:
                return false;
        }
    }

    private static MotionEvent ev(int action, float x, float y) {
        long now = android.os.SystemClock.uptimeMillis();
        return MotionEvent.obtain(now, now, action, x, y, 0);
    }

    public static void tap(Window.Callback cb) {
        if (cb == null) return;
        MotionEvent down = ev(MotionEvent.ACTION_DOWN, sX, sY);
        cb.dispatchTouchEvent(down);
        down.recycle();
        MotionEvent up = ev(MotionEvent.ACTION_UP, sX, sY);
        cb.dispatchTouchEvent(up);
        up.recycle();
    }

    public static void dragStart(Window.Callback cb) {
        if (cb == null) return;
        MotionEvent down = ev(MotionEvent.ACTION_DOWN, sX, sY);
        cb.dispatchTouchEvent(down);
        down.recycle();
    }

    public static void dragMove(Window.Callback cb) {
        if (cb == null) return;
        MotionEvent move = ev(MotionEvent.ACTION_MOVE, sX, sY);
        cb.dispatchTouchEvent(move);
        move.recycle();
    }

    public static void dragEnd(Window.Callback cb) {
        if (cb == null) return;
        MotionEvent up = ev(MotionEvent.ACTION_UP, sX, sY);
        cb.dispatchTouchEvent(up);
        up.recycle();
    }

    private static void installOn(final Activity activity) {
        final Window window = activity.getWindow();
        if (window == null) return;
        Window.Callback orig = window.getCallback();
        if (orig == null || orig instanceof MouseCallback) return;
        sOrig = orig;
        window.setCallback(new MouseCallback(orig, activity));
        View decor = window.getDecorView();
        sScreenW = decor.getWidth() > 0 ? decor.getWidth()
                : activity.getResources().getDisplayMetrics().widthPixels;
        sScreenH = decor.getHeight() > 0 ? decor.getHeight()
                : activity.getResources().getDisplayMetrics().heightPixels;
        if (!sInit) {
            sInit = true;
            sTargetX = sScreenW / 2f;
            sTargetY = sScreenH / 2f;
            sX = sTargetX;
            sY = sTargetY;
        }
        if (activity.getClass().getName().contains("MediaPlay")) {
            decor.postDelayed(new Runnable() {
                @Override public void run() { expandLiveVideo(decor); }
            }, 500L);
        }
        if (activity.getClass().getName().contains("SplashActivity")) {
            for (int i = 1; i <= 4; i++) {
                final int delay = i * 400;
                decor.postDelayed(new Runnable() {
                    @Override public void run() { fixDeclareDialog(activity); }
                }, delay);
            }
        }
        if (decor instanceof FrameLayout) {
            View existing = decor.findViewWithTag("tv_mouse_cursor");
            if (existing != null) {
                sCursorView = existing;
            } else {
                CursorView cursor = new CursorView(activity);
                cursor.setTag("tv_mouse_cursor");
                sCursorView = cursor;
                cursor.setLayoutParams(new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT));
                cursor.setZ(10000f);
                ((FrameLayout) decor).addView(cursor);
            }
        }
    }

    /** Move the terms dialog button bar into the visible TV area. */
    private static void fixDeclareDialog(Activity activity) {
        View decor = activity.getWindow().getDecorView();
        String pkg = activity.getPackageName();
        int barId = activity.getResources().getIdentifier("bottom_layout", "id", pkg);
        View bar = decor.findViewById(barId);
        if (bar == null) return;
        bar.setVisibility(View.VISIBLE);
        bar.setX(40f);
        bar.setY(760f);
        int leftId = activity.getResources().getIdentifier("tv_left_btn", "id", pkg);
        int rightId = activity.getResources().getIdentifier("tv_right_btn", "id", pkg);
        View left = decor.findViewById(leftId);
        View right = decor.findViewById(rightId);
        if (left != null) { left.setVisibility(View.VISIBLE); left.setAlpha(1f); }
        if (right != null) { right.setVisibility(View.VISIBLE); right.setAlpha(1f); }
    }

    /** Make the LCVideoView fill the whole TV screen in live view. */
    private static void expandLiveVideo(View v) {
        if (v == null) return;
        if ("com.lechange.videoview.LCVideoView".equals(v.getClass().getName())) {
            ViewGroup.LayoutParams lp = v.getLayoutParams();
            if (lp != null) {
                lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
                lp.height = ViewGroup.LayoutParams.MATCH_PARENT;
                v.setLayoutParams(lp);
            }
            return;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) expandLiveVideo(g.getChildAt(i));
        }
    }

    private static final class Life implements Application.ActivityLifecycleCallbacks {
        @Override public void onActivityCreated(final Activity activity, Bundle savedInstanceState) {
            activity.getWindow().getDecorView().post(new Runnable() {
                @Override public void run() { installOn(activity); }
            });
        }
        @Override public void onActivityStarted(Activity activity) {}
        @Override public void onActivityResumed(final Activity activity) {
            activity.getWindow().getDecorView().post(new Runnable() {
                @Override public void run() {
                    View decor = activity.getWindow().getDecorView();
                    View cursor = decor.findViewWithTag("tv_mouse_cursor");
                    Window.Callback cb = activity.getWindow().getCallback();
                    if (cursor != null && cb instanceof MouseCallback) {
                        sCursorView = cursor;
                        sOrig = ((MouseCallback) cb).orig;
                        sScreenW = decor.getWidth() > 0 ? decor.getWidth() : sScreenW;
                        sScreenH = decor.getHeight() > 0 ? decor.getHeight() : sScreenH;
                        sTargetX = Math.min(sTargetX, sScreenW - 1);
                        sTargetY = Math.min(sTargetY, sScreenH - 1);
                        cursor.invalidate();
                    } else {
                        installOn(activity);
                    }
                }
            });
        }
        @Override public void onActivityPaused(Activity activity) {}
        @Override public void onActivityStopped(Activity activity) {}
        @Override public void onActivitySaveInstanceState(Activity activity, Bundle outState) {}
        @Override public void onActivityDestroyed(Activity activity) {
            View decor = activity.getWindow().getDecorView();
            View cursor = decor.findViewWithTag("tv_mouse_cursor");
            if (cursor != null && cursor.getParent() instanceof ViewGroup) {
                ((ViewGroup) cursor.getParent()).removeView(cursor);
            }
            if (cursor == sCursorView) sCursorView = null;
            sDragging = false;
            sDragCallback = null;
        }
    }

    private static final class MouseCallback implements Window.Callback {
        private final Window.Callback orig;
        private final Activity activity;
        MouseCallback(Window.Callback o, Activity a) { orig = o; activity = a; }

        @Override public boolean dispatchKeyEvent(KeyEvent ev) {
            if (ev.getKeyCode() == KeyEvent.KEYCODE_BACK && ev.getAction() == KeyEvent.ACTION_UP) {
                String cls = activity.getClass().getName();
                if (cls.contains("MediaPlay") || cls.contains("easy4ip.MainActivity")) {
                    activity.finish();
                    return true;
                }
            }
            if (handleKeyInternal(activity, ev, orig)) return true;
            return orig.dispatchKeyEvent(ev);
        }
        @Override public boolean dispatchKeyShortcutEvent(KeyEvent ev) { return orig.dispatchKeyShortcutEvent(ev); }
        @Override public boolean dispatchTouchEvent(MotionEvent ev) { return orig.dispatchTouchEvent(ev); }
        @Override public boolean dispatchTrackballEvent(MotionEvent ev) { return orig.dispatchTrackballEvent(ev); }
        @Override public boolean dispatchGenericMotionEvent(MotionEvent ev) { return orig.dispatchGenericMotionEvent(ev); }
        @Override public boolean dispatchPopulateAccessibilityEvent(android.view.accessibility.AccessibilityEvent ev) {
            return orig.dispatchPopulateAccessibilityEvent(ev);
        }
        @Override public View onCreatePanelView(int featureId) { return orig.onCreatePanelView(featureId); }
        @Override public boolean onCreatePanelMenu(int featureId, Menu menu) { return orig.onCreatePanelMenu(featureId, menu); }
        @Override public boolean onPreparePanel(int featureId, View view, Menu menu) { return orig.onPreparePanel(featureId, view, menu); }
        @Override public boolean onMenuOpened(int featureId, Menu menu) { return orig.onMenuOpened(featureId, menu); }
        @Override public boolean onMenuItemSelected(int featureId, MenuItem item) { return orig.onMenuItemSelected(featureId, item); }
        @Override public void onWindowAttributesChanged(WindowManager.LayoutParams attrs) { orig.onWindowAttributesChanged(attrs); }
        @Override public void onContentChanged() { orig.onContentChanged(); }
        @Override public void onWindowFocusChanged(boolean hasFocus) { orig.onWindowFocusChanged(hasFocus); }
        @Override public void onAttachedToWindow() { orig.onAttachedToWindow(); }
        @Override public void onDetachedFromWindow() { orig.onDetachedFromWindow(); }
        @Override public void onPanelClosed(int featureId, Menu menu) { orig.onPanelClosed(featureId, menu); }
        @Override public boolean onSearchRequested() { return orig.onSearchRequested(); }
        @Override public boolean onSearchRequested(SearchEvent ev) { return orig.onSearchRequested(ev); }
        @Override public ActionMode onWindowStartingActionMode(ActionMode.Callback cb) { return orig.onWindowStartingActionMode(cb); }
        @Override public ActionMode onWindowStartingActionMode(ActionMode.Callback cb, int type) { return orig.onWindowStartingActionMode(cb, type); }
        @Override public void onActionModeStarted(ActionMode mode) { orig.onActionModeStarted(mode); }
        @Override public void onActionModeFinished(ActionMode mode) { orig.onActionModeFinished(mode); }
    }

    private static final class CursorView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        CursorView(Activity a) {
            super(a);
            setWillNotDraw(false);
            setClickable(false);
            setFocusable(false);
            paint.setColor(Color.WHITE);
            paint.setStyle(Paint.Style.FILL);
        }
        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            paint.setColor(Color.DKGRAY);
            canvas.drawCircle(sX, sY, 22f, paint);
            paint.setColor(Color.WHITE);
            canvas.drawCircle(sX, sY, 18f, paint);
        }
        @Override public boolean onTouchEvent(MotionEvent ev) { return false; }
    }
}
