package uz.karnod.shashka;

import android.content.Context;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;

import java.util.ArrayList;
import java.util.List;

/**
 * The built-in screen reader. While active it takes over all touches: a touch reads the item,
 * a double tap activates it, swipes move between items, two fingers stop the speech.
 */
class ReaderLayout extends FrameLayout {
    interface Listener {
        void onFocus(View item);
        /** direction: -1 up, 1 down. Returns the item to move to, or -1. */
        int onSwipeVertical(int direction, int focus);
        void onSilence();
    }

    private static final long DOUBLE_TAP = 400;

    boolean active;
    Listener listener;
    final List<View> items = new ArrayList<>();

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final float density;
    private final int slop;
    private float downX, downY, lastX, lastY;
    private long lastTapTime;
    private boolean exploring, cancelled;
    private int focus = -1;
    private Runnable pendingTap;

    private final Runnable startExploring = () -> {
        exploring = true;
        focus = -1;
        explore(lastX, lastY);
    };

    ReaderLayout(Context context) {
        super(context);
        density = context.getResources().getDisplayMetrics().density;
        slop = ViewConfiguration.get(context).getScaledTouchSlop() * 2;
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent event) {
        return active;
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!active) return super.onTouchEvent(event);
        lastX = event.getRawX();
        lastY = event.getRawY();
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = lastX;
                downY = lastY;
                exploring = false;
                cancelled = false;
                handler.postDelayed(startExploring, 500);
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
                cancelled = true;
                cancelPending();
                if (listener != null) listener.onSilence();
                break;
            case MotionEvent.ACTION_MOVE:
                if (Math.abs(lastX - downX) > slop || Math.abs(lastY - downY) > slop) {
                    if (!exploring) handler.removeCallbacks(startExploring);
                }
                if (exploring && !cancelled) explore(lastX, lastY);
                break;
            case MotionEvent.ACTION_UP:
                handler.removeCallbacks(startExploring);
                if (!exploring && !cancelled) finishGesture(event.getEventTime());
                break;
            case MotionEvent.ACTION_CANCEL:
                handler.removeCallbacks(startExploring);
                break;
            default:
                break;
        }
        return true;
    }

    private void finishGesture(long time) {
        float dx = lastX - downX, dy = lastY - downY;
        float minSwipe = 40 * density;
        if (Math.abs(dx) > minSwipe || Math.abs(dy) > minSwipe) {
            cancelTap();
            if (Math.abs(dx) > Math.abs(dy)) {
                step(dx > 0 ? 1 : -1);
            } else if (listener != null) {
                int next = listener.onSwipeVertical(dy < 0 ? -1 : 1, focus);
                if (next >= 0) setFocus(next);
            }
        } else if (pendingTap != null && time - lastTapTime < DOUBLE_TAP) {
            cancelTap();
            activate();
        } else {
            cancelTap();
            lastTapTime = time;
            final float x = lastX, y = lastY;
            // Wait briefly: a double tap must not move the focus first.
            pendingTap = () -> {
                pendingTap = null;
                explore(x, y);
            };
            handler.postDelayed(pendingTap, DOUBLE_TAP);
        }
    }

    private void cancelTap() {
        if (pendingTap != null) handler.removeCallbacks(pendingTap);
        pendingTap = null;
    }

    void cancelPending() {
        cancelTap();
        handler.removeCallbacks(startExploring);
    }

    private void explore(float rawX, float rawY) {
        int[] at = new int[2];
        Rect visible = new Rect();
        for (int i = 0; i < items.size(); i++) {
            View item = items.get(i);
            if (!item.isShown() || !item.getGlobalVisibleRect(visible)) continue;
            item.getLocationOnScreen(at);
            if (rawX >= at[0] && rawX < at[0] + item.getWidth() && rawY >= at[1] && rawY < at[1] + item.getHeight()) {
                // While sliding, do not repeat the item under the finger.
                if (i != focus || !exploring) setFocus(i);
                return;
            }
        }
    }

    private void step(int direction) {
        if (items.isEmpty()) return;
        if (focus < 0) setFocus(0);
        else setFocus((focus + direction + items.size()) % items.size());
    }

    private void activate() {
        if (focus >= 0 && focus < items.size()) items.get(focus).performClick();
    }

    void setFocus(int index) {
        focus = index;
        highlight();
        View item = items.get(index);
        item.requestRectangleOnScreen(new Rect(0, 0, item.getWidth(), item.getHeight()), true);
        if (listener != null) listener.onFocus(item);
    }

    /** Call after the items change. */
    void refresh(boolean newScreen) {
        cancelPending();
        if (newScreen) focus = -1;
        else if (focus >= items.size()) focus = items.size() - 1;
        highlight();
    }

    private void highlight() {
        for (int i = 0; i < items.size(); i++) items.get(i).setSelected(active && i == focus);
    }
}
