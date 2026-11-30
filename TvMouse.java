package com.kbvision.android.kbone;

import android.app.Activity;
import android.app.Application;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.ActionMode;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.SearchEvent;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;

/**
 * TV virtual mouse.
 *
 * Motion is modelled on the Facebook Watch TV cursor (TV Bro): a short press is
 * one precise 60dp step, holding a direction accelerates up to a capped speed,
 * releasing stops immediately, and reaching the top/bottom edge keeps scrolling
 * while the key is held. Movement runs once per display frame via
 * {@link View#postOnAnimation(Runnable)} and only the cursor's dirty rectangles
 * are invalidated, so it stays light on a TV GPU.
 */
public final class TvMouse {
    /** Distance of one short press, in pixels (not density-scaled). */
    private static final float STEP_PX = 10f;
    /** Hide the cursor after this long without input on the live-view screen. */
    private static final long IDLE_HIDE_MS = 2500L;
    /** Band at the top/bottom edge where holding starts auto-scrolling, in dp. */
    private static final float EDGE_DP = 40f;
    private static final long LONG_PRESS_MS = 500L;
    /** Minimum time between two edge swipes while a direction is held. */
    private static final long EDGE_SCROLL_INTERVAL_MS = 90L;
    private static final float CURSOR_RADIUS = 22f;

    private static float sX = 0f;
    private static float sY = 0f;
    private static int sScreenW = 1920;
    private static int sScreenH = 1080;
    private static float sStepPx = 60f;
    private static float sEdgePx = 140f;
    /** px/s at key-down, px/s cap while held, px/s^2 ramp. */
    private static float sMinSpeed = 1536f;
    private static float sMaxSpeed = 3648f;
    private static float sAccel = 960f;
    private static float sSpeed = 0f;
    private static int sDirX = 0;
    private static int sDirY = 0;
    private static long sLastFrame = 0L;
    private static long sLastEdgeScroll = 0L;
    private static boolean sLoopScheduled = false;
    private static boolean sDragging = false;
    private static boolean sInit = false;
    private static Window.Callback sOrig;
    private static Window.Callback sDragCallback;
    private static Window.Callback sHeldCallback;
    private static View sCursorView;
    private static Handler sLongPressHandler;
    /** Live view: the cursor only appears while the remote is in use. */
    private static boolean sAutoHide = false;
    /** True once the front door has been shown, so a later splash is an app restart. */
    private static boolean sMainSeen = false;
    /** True while BACK is taking the live view back to the front door. */
    private static boolean sLeavingLive = false;
    private static final Handler sHideHandler = new Handler();
    private static final Runnable HIDE_CURSOR = new Runnable() {
        @Override public void run() {
            if (!sAutoHide || sDragging || sDirX != 0 || sDirY != 0) return;
            if (sCursorView != null) sCursorView.setVisibility(View.GONE);
        }
    };

    private static final Runnable FRAME = new Runnable() {
        @Override public void run() {
            sLoopScheduled = false;
            if ((sDirX == 0 && sDirY == 0) || sCursorView == null) return;

            long now = SystemClock.uptimeMillis();
            long dt = sLastFrame == 0L ? 16L : now - sLastFrame;
            if (dt < 1L) dt = 1L;
            if (dt > 64L) dt = 64L;
            sLastFrame = now;

            float oldX = sX, oldY = sY;
            if (sDragging) {
                sX = clamp(sX + sDirX * 14f, 0f, sScreenW - 1f);
                sY = clamp(sY + sDirY * 14f, 0f, sScreenH - 1f);
                invalidateArea(oldX, oldY);
                dragMove(sDragCallback != null ? sDragCallback : sHeldCallback);
            } else {
                sSpeed = Math.min(sMaxSpeed, sSpeed + sAccel * dt / 1000f);
                float distance = sSpeed * dt / 1000f;
                float nx = clamp(sX + sDirX * distance, 0f, sScreenW - 1f);
                float ny = clamp(sY + sDirY * distance, 0f, sScreenH - 1f);
                boolean blockedY = sDirY != 0 && Math.abs(ny - sY) < 0.01f;
                sX = nx;
                sY = ny;
                invalidateArea(oldX, oldY);
                if (blockedY && now - sLastEdgeScroll >= EDGE_SCROLL_INTERVAL_MS) {
                    sLastEdgeScroll = now;
                    if (sDirY < 0) autoScrollUp(sHeldCallback);
                    else autoScrollDown(sHeldCallback);
                }
            }

            if (sDirX != 0 || sDirY != 0) scheduleFrame();
        }
    };

    private TvMouse() {}

    public static void install(Application app) {
        app.registerActivityLifecycleCallbacks(new Life());
    }

    public static float cursorX() { return sX; }
    public static float cursorY() { return sY; }

    public static void moveCursor(int dx, int dy) {
        sX = clamp(sX + dx, 0f, sScreenW - 1f);
        sY = clamp(sY + dy, 0f, sScreenH - 1f);
        invalidateArea(sX, sY);
    }

    private static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    private static void scheduleFrame() {
        if (sLoopScheduled || sCursorView == null) return;
        sLoopScheduled = true;
        sCursorView.postOnAnimation(FRAME);
    }

    private static void stopMoving() {
        sDirX = 0;
        sDirY = 0;
        sSpeed = 0f;
        sLastFrame = 0L;
        sLoopScheduled = false;
        if (sCursorView != null) sCursorView.removeCallbacks(FRAME);
        scheduleHide();
    }

    /** Shows the cursor again (live view) and restarts the idle-hide timer. */
    private static void showCursor() {
        if (sCursorView != null && sCursorView.getVisibility() != View.VISIBLE) {
            sCursorView.setVisibility(View.VISIBLE);
            sCursorView.invalidate();
        }
        scheduleHide();
    }

    private static void scheduleHide() {
        sHideHandler.removeCallbacks(HIDE_CURSOR);
        if (sAutoHide) sHideHandler.postDelayed(HIDE_CURSOR, IDLE_HIDE_MS);
    }

    /** Replays a 1px swipe so the list under the cursor scrolls both ways. */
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
        if (ev.getAction() == KeyEvent.ACTION_DOWN) showCursor();

        int key = ev.getKeyCode();
        int action = ev.getAction();
        int dx = 0, dy = 0;
        switch (key) {
            case KeyEvent.KEYCODE_DPAD_LEFT: dx = -1; break;
            case KeyEvent.KEYCODE_DPAD_RIGHT: dx = 1; break;
            case KeyEvent.KEYCODE_DPAD_UP: dy = -1; break;
            case KeyEvent.KEYCODE_DPAD_DOWN: dy = 1; break;
            case KeyEvent.KEYCODE_DPAD_CENTER:
                return handleCenterKey(action, orig);
            default:
                return false;
        }

        if (action == KeyEvent.ACTION_DOWN) {
            boolean fresh = ev.getRepeatCount() == 0;
            if (fresh) {
                // Short press: one fixed step, then accelerate while held.
                sX = clamp(sX + dx * sStepPx, 0f, sScreenW - 1f);
                sY = clamp(sY + dy * sStepPx, 0f, sScreenH - 1f);
                sSpeed = sMinSpeed;
                sLastFrame = 0L;
                sLastEdgeScroll = 0L;
                invalidateArea(sX, sY);
            }
            sDirX = dx;
            sDirY = dy;
            sHeldCallback = orig;
            scheduleFrame();
            return true;
        }
        if (action == KeyEvent.ACTION_UP) {
            stopMoving();
            return true;
        }
        if (action == KeyEvent.ACTION_MULTIPLE) {
            sDirX = dx;
            sDirY = dy;
            sHeldCallback = orig;
            scheduleFrame();
            return true;
        }
        return true;
    }

    private static boolean handleCenterKey(int action, Window.Callback orig) {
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
            if (sDragging) {
                dragEnd(orig);
                sDragging = false;
                sDragCallback = null;
            } else {
                tap(orig);
            }
        }
        return true;
    }

    private static MotionEvent ev(int action, float x, float y) {
        long now = SystemClock.uptimeMillis();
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

    /** Invalidate only the union of the old and the new cursor disc. */
    private static void invalidateArea(float oldX, float oldY) {
        View v = sCursorView;
        if (v == null) return;
        float r = CURSOR_RADIUS + 4f;
        int left = (int) Math.max(0f, Math.min(oldX, sX) - r);
        int top = (int) Math.max(0f, Math.min(oldY, sY) - r);
        int right = (int) Math.min(v.getWidth(), Math.max(oldX, sX) + r + 1f);
        int bottom = (int) Math.min(v.getHeight(), Math.max(oldY, sY) + r + 1f);
        if (right > left && bottom > top) v.invalidate(left, top, right, bottom);
    }

    private static void updateMetrics(Activity activity) {
        DisplayMetrics dm = activity.getResources().getDisplayMetrics();
        sStepPx = STEP_PX;
        sEdgePx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, EDGE_DP, dm);
        // Scale the motion with the TV width, like the Facebook Watch cursor.
        sMinSpeed = sScreenW * 0.80f;
        sMaxSpeed = sScreenW * 1.90f;
        sAccel = sScreenW * 0.50f;
    }

    private static void installOn(final Activity activity) {
        final Window window = activity.getWindow();
        if (window == null) return;
        Window.Callback orig = window.getCallback();
        if (orig == null || orig instanceof MouseCallback) return;
        sOrig = orig;
        window.setCallback(new MouseCallback(orig, activity));
        // No window fades: every transition here is white-to-white, and a fade
        // would cross-fade through the black backdrop behind the windows.
        window.setWindowAnimations(0);
        View decor = window.getDecorView();
        sScreenW = decor.getWidth() > 0 ? decor.getWidth()
                : activity.getResources().getDisplayMetrics().widthPixels;
        sScreenH = decor.getHeight() > 0 ? decor.getHeight()
                : activity.getResources().getDisplayMetrics().heightPixels;
        updateMetrics(activity);
        if (!sInit) {
            sInit = true;
            sX = sScreenW / 2f;
            sY = sScreenH / 2f;
        } else {
            sX = clamp(sX, 0f, sScreenW - 1f);
            sY = clamp(sY, 0f, sScreenH - 1f);
        }
        String activityName = activity.getClass().getName();
        if (activityName.contains("SplashActivity") && sMainSeen) {
            // Leaving live makes the app restart itself through SplashActivity
            // (CLEAR_TASK). Cover its portrait layout with white instead of hiding
            // the decor view: an INVISIBLE decor makes some TVs show the black
            // window underneath.
            whiteOut(activity);
        }
        if (activityName.contains("easy4ip.MainActivity")) {
            sMainSeen = true;
            // The front door is white; keep the window itself white behind it.
            window.setBackgroundDrawable(new ColorDrawable(Color.WHITE));
            coverFrontDoor(activity);
            decor.postDelayed(new Runnable() {
                @Override public void run() { fitCameraItems(activity); }
            }, 800L);
        }
        sAutoHide = activityName.contains("MediaPlay");
        if (!sAutoHide) {
            sHideHandler.removeCallbacks(HIDE_CURSOR);
            if (sCursorView != null) sCursorView.setVisibility(View.VISIBLE);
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

    /**
     * Opaque white cover over a window whose content (a video surface) goes black.
     * The surfaces are hidden too, so the released video layer cannot punch a black
     * hole through the cover on TVs that composite video in a separate plane.
     */
    private static void whiteOut(Activity activity) {
        Window window = activity.getWindow();
        if (window == null) return;
        window.setBackgroundDrawable(new ColorDrawable(Color.WHITE));
        View decor = window.getDecorView();
        if (!(decor instanceof FrameLayout)) return;
        FrameLayout root = (FrameLayout) decor;
        hideSurfaces(root);
        if (root.findViewWithTag("tv_exit_cover") != null) return;
        View cover = new View(activity);
        cover.setTag("tv_exit_cover");
        cover.setBackgroundColor(Color.WHITE);
        root.addView(cover, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        cover.bringToFront();
    }

    /**
     * The camera preview surface was disconnected while the live view was open.
     * Cover the first resumed frames so the black surface is never visible, then
     * uncover the front door.
     */
    private static void coverFrontDoor(Activity activity) {
        if (!sLeavingLive) return;
        sLeavingLive = false;
        whiteOut(activity);
        activity.getWindow().getDecorView().postDelayed(new Runnable() {
            @Override public void run() { removeCover(activity); }
        }, 700L);
    }

    private static void removeCover(Activity activity) {
        Window window = activity.getWindow();
        if (window == null) return;
        View decor = window.getDecorView();
        if (!(decor instanceof FrameLayout)) return;
        View cover = decor.findViewWithTag("tv_exit_cover");
        if (cover != null) ((FrameLayout) decor).removeView(cover);
    }

    private static void hideSurfaces(View v) {
        if (v instanceof SurfaceView || v instanceof TextureView) {
            v.setVisibility(View.INVISIBLE);
            return;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) hideSurfaces(g.getChildAt(i));
        }
    }

    /**
     * The camera card is sized for a phone and runs past the bottom of the TV.
     * Clamp each card's content to the visible area of the device list.
     */
    private static void fitCameraItems(final Activity activity) {
        View decor = activity.getWindow().getDecorView();
        int listId = activity.getResources().getIdentifier("device_list", "id", activity.getPackageName());
        View list = decor.findViewById(listId);
        if (!(list instanceof ViewGroup)) return;
        final ViewGroup rv = (ViewGroup) list;
        if ("tv_fit_attached".equals(rv.getTag())) {
            shrinkCardContents(activity, rv);
            return;
        }
        rv.setTag("tv_fit_attached");
        rv.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(View v, int left, int top, int right, int bottom,
                                                 int oldLeft, int oldTop, int oldRight, int oldBottom) {
                shrinkCardContents(activity, rv);
            }
        });
        shrinkCardContents(activity, rv);
    }

    private static void shrinkCardContents(Activity activity, ViewGroup rv) {
        int contentId = activity.getResources().getIdentifier("content", "id", activity.getPackageName());
        if (contentId == 0 || rv.getHeight() <= 0) return;
        int[] rvLoc = new int[2];
        rv.getLocationInWindow(rvLoc);
        int visibleBottom = rvLoc[1] + rv.getHeight();
        for (int i = 0; i < rv.getChildCount(); i++) {
            View item = rv.getChildAt(i);
            View content = item.findViewById(contentId);
            if (content == null) continue;
            int[] cLoc = new int[2];
            content.getLocationInWindow(cLoc);
            // Keep a small margin so the card's rounded bottom edge stays visible.
            int maxHeight = visibleBottom - cLoc[1] - 16;
            if (maxHeight > 0 && content.getHeight() > maxHeight + 1) {
                ViewGroup.LayoutParams lp = content.getLayoutParams();
                if (lp != null) {
                    lp.height = maxHeight;
                    content.setLayoutParams(lp);
                }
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
                        updateMetrics(activity);
                        sX = clamp(sX, 0f, sScreenW - 1f);
                        sY = clamp(sY, 0f, sScreenH - 1f);
                        sAutoHide = activity.getClass().getName().contains("MediaPlay");
                        if (activity.getClass().getName().contains("easy4ip.MainActivity")) {
                            coverFrontDoor(activity);
                        }
                        showCursor();
                        cursor.invalidate();
                    } else {
                        installOn(activity);
                    }
                }
            });
        }
        @Override public void onActivityPaused(Activity activity) { stopMoving(); }
        @Override public void onActivityStopped(Activity activity) {}
        @Override public void onActivitySaveInstanceState(Activity activity, Bundle outState) {}
        @Override public void onActivityDestroyed(Activity activity) {
            stopMoving();
            View decor = activity.getWindow().getDecorView();
            View cursor = decor.findViewWithTag("tv_mouse_cursor");
            if (cursor != null && cursor.getParent() instanceof ViewGroup) {
                ((ViewGroup) cursor.getParent()).removeView(cursor);
            }
            if (cursor == sCursorView) sCursorView = null;
            sDragging = false;
            sDragCallback = null;
            sHeldCallback = null;
        }
    }

    private static final class MouseCallback implements Window.Callback {
        private final Window.Callback orig;
        private final Activity activity;
        MouseCallback(Window.Callback o, Activity a) { orig = o; activity = a; }

        @Override public boolean dispatchKeyEvent(KeyEvent ev) {
            if (ev.getKeyCode() == KeyEvent.KEYCODE_BACK) {
                String cls = activity.getClass().getName();
                if (cls.contains("MediaPlay")) {
                    // Consume BACK on DOWN as well: if the app sees the key it runs its
                    // own leave-live routine, which restarts the process through
                    // SplashActivity (CLEAR_TASK) and flashes the portrait splash.
                    // A plain finish lets the MainActivity underneath resume, but its
                    // camera surface was disconnected and starts black. Cover this
                    // window in white, let the cover actually reach the screen, then
                    // finish so the front door is revealed under the white frame.
                    if (ev.getAction() == KeyEvent.ACTION_DOWN) {
                        stopMoving();
                        sLeavingLive = true;
                        whiteOut(activity);
                    }
                    if (ev.getAction() == KeyEvent.ACTION_UP) {
                        final Activity leaving = activity;
                        leaving.getWindow().getDecorView().postDelayed(new Runnable() {
                            @Override public void run() {
                                leaving.overridePendingTransition(0, 0);
                                leaving.finish();
                            }
                        }, 180L);
                    }
                    return true;
                }
                if (cls.contains("easy4ip.MainActivity") && ev.getAction() == KeyEvent.ACTION_UP) {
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
