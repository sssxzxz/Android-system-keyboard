package com.sssxzxz.productkeyboard;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.widget.Button;

/** Keyboard taps must not wait for View's posted click or pressed-state timeout. */
final class KeyboardButton extends Button {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final float slop;
    private int pointer = -1;
    private boolean tracking;
    private boolean held;
    private boolean commitOnDown;
    void setCommitOnDown(boolean enabled) { commitOnDown = enabled; }
    private final Runnable longPress = () -> {
        if (tracking && isPressed() && isLongClickable()) held = performLongClick();
    };

    KeyboardButton(Context context) {
        super(context);
        // A fast thumb rolls a little; only a deliberate slide away cancels a key.
        slop = 12 * context.getResources().getDisplayMetrics().density;
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (!isEnabled()) return false;
        int index = event.getActionIndex();
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                cancelTouch();
                begin(event.getPointerId(index));
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
                // Second thumb on the same key: finish the first tap, then start another.
                flushTap();
                begin(event.getPointerId(index));
                return true;
            case MotionEvent.ACTION_MOVE:
                int active = event.findPointerIndex(pointer);
                if (active >= 0 && !near(event,active)) cancelTouch();
                return true;
            case MotionEvent.ACTION_POINTER_UP:
            case MotionEvent.ACTION_UP:
                if (event.getPointerId(index) == pointer) {
                    if (near(event,index)) flushTap(); else cancelTouch();
                }
                return true;
            case MotionEvent.ACTION_CANCEL:
                cancelTouch();
                return true;
            default:
                return true;
        }
    }
    private boolean near(MotionEvent event, int index) {
        float x = event.getX(index), y = event.getY(index);
        return x >= -slop && y >= -slop && x < getWidth() + slop && y < getHeight() + slop;
    }
    private void begin(int id) {
        pointer = id;
        tracking = true;
        held = false;
        setPressed(true);
        if (commitOnDown) performClick();
        else if (isLongClickable()) handler.postDelayed(longPress, ViewConfiguration.getLongPressTimeout());
    }
    /** Commit a tap still waiting for release, so rolling onto the next key keeps typing order. */
    void flushTap() {
        boolean click = !commitOnDown && tracking && !held;
        cancelTouch();
        if (click) performClick();
    }
    @Override public boolean performClick() { return super.performClick(); }
    void cancelTouch() {
        handler.removeCallbacks(longPress);
        pointer = -1;
        tracking = false;
        setPressed(false);
    }
    @Override protected void onDetachedFromWindow() {
        cancelTouch();
        super.onDetachedFromWindow();
    }
}
