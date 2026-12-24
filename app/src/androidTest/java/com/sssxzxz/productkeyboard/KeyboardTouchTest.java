package com.sssxzxz.productkeyboard;

import android.os.SystemClock;
import android.test.InstrumentationTestCase;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

public class KeyboardTouchTest extends InstrumentationTestCase {
    private void event(KeyboardButton button, int action, float x, float y) {
        long now = SystemClock.uptimeMillis();
        MotionEvent event = MotionEvent.obtain(now, now, action, x, y, 0);
        button.onTouchEvent(event);
        event.recycle();
    }
    private KeyboardButton key(Runnable click) {
        KeyboardButton button = new KeyboardButton(getInstrumentation().getTargetContext());
        button.layout(0,0,100,100);
        button.setOnClickListener(v -> click.run());
        return button;
    }
    public void testRapid1121CommitsEveryTapAndReleasesHighlightImmediately() {
        getInstrumentation().runOnMainSync(() -> {
            StringBuilder received = new StringBuilder();
            KeyboardButton one = key(() -> received.append('1'));
            KeyboardButton two = key(() -> received.append('2'));
            StringBuilder expected = new StringBuilder();
            for (int i = 0; i < 100; i++) {
                for (char c : "1121".toCharArray()) {
                    KeyboardButton button = c == '1' ? one : two;
                    event(button,MotionEvent.ACTION_DOWN,50,50);
                    assertTrue(button.isPressed());
                    event(button,MotionEvent.ACTION_UP,50,50);
                    expected.append(c);
                    assertEquals(expected.toString(),received.toString());
                    assertFalse(button.isPressed());
                }
            }
        });
    }
    public void testDigitDownSurvivesDriftAndCancelWithoutDuplicates() {
        getInstrumentation().runOnMainSync(() -> {
            int[] clicks = {0}; KeyboardButton button = key(() -> clicks[0]++);
            button.setCommitOnDown(true);
            event(button,MotionEvent.ACTION_DOWN,50,50);
            assertEquals(1,clicks[0]);
            event(button,MotionEvent.ACTION_MOVE,110,50);
            event(button,MotionEvent.ACTION_UP,110,50);
            assertEquals(1,clicks[0]); assertFalse(button.isPressed());
            event(button,MotionEvent.ACTION_DOWN,50,50);
            event(button,MotionEvent.ACTION_CANCEL,50,50);
            assertEquals(2,clicks[0]); assertFalse(button.isPressed());
        });
    }
    public void testCancelAndMoveOutsideDoNotInputOrLeaveHighlight() {
        getInstrumentation().runOnMainSync(() -> {
            int[] clicks = {0}; KeyboardButton button = key(() -> clicks[0]++);
            event(button,MotionEvent.ACTION_DOWN,50,50);
            event(button,MotionEvent.ACTION_CANCEL,50,50);
            assertFalse(button.isPressed()); assertEquals(0,clicks[0]);
            event(button,MotionEvent.ACTION_DOWN,50,50);
            event(button,MotionEvent.ACTION_MOVE,400,50);
            event(button,MotionEvent.ACTION_UP,50,50);
            assertFalse(button.isPressed()); assertEquals(0,clicks[0]);
            button.performClick(); assertEquals(1,clicks[0]); // Accessibility click still works.
        });
    }
    private void multi(View target, long down, int action, float[][] points) {
        MotionEvent.PointerProperties[] ids = new MotionEvent.PointerProperties[points.length];
        MotionEvent.PointerCoords[] at = new MotionEvent.PointerCoords[points.length];
        for (int i=0;i<points.length;i++) {
            ids[i] = new MotionEvent.PointerProperties(); ids[i].id = (int)points[i][0];
            at[i] = new MotionEvent.PointerCoords(); at[i].x = points[i][1]; at[i].y = points[i][2]; at[i].pressure = 1; at[i].size = 1;
        }
        MotionEvent event = MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,points.length,ids,at,0,0,1,1,0,0,InputDevice.SOURCE_TOUCHSCREEN,0);
        target.dispatchTouchEvent(event); event.recycle();
    }
    private KeyboardGrid grid(KeyboardButton left, KeyboardButton right) {
        KeyboardGrid grid = new KeyboardGrid(getInstrumentation().getTargetContext());
        grid.put(left,0,1); grid.put(right,1,1);
        grid.measure(View.MeasureSpec.makeMeasureSpec(1000,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(1000,View.MeasureSpec.EXACTLY));
        grid.layout(0,0,1000,1000); return grid;
    }
    public void testRollingFromCustomKeyToDigitKeepsOrder() {
        getInstrumentation().runOnMainSync(() -> {
            StringBuilder received = new StringBuilder();
            KeyboardButton custom = key(() -> received.append("zp")), digit = key(() -> received.append('1'));
            digit.setCommitOnDown(true); KeyboardGrid grid = grid(custom,digit);
            int second = 1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT;
            for (int i=0;i<20;i++) {
                long down = SystemClock.uptimeMillis();
                multi(grid,down,MotionEvent.ACTION_DOWN,new float[][]{{0,100,100}});
                multi(grid,down,MotionEvent.ACTION_POINTER_DOWN|second,new float[][]{{0,100,100},{1,300,100}});
                multi(grid,down,MotionEvent.ACTION_POINTER_UP,new float[][]{{0,100,100},{1,300,100}});
                multi(grid,down,MotionEvent.ACTION_UP,new float[][]{{1,300,100}});
                assertFalse(custom.isPressed()); assertFalse(digit.isPressed());
            }
            assertEquals(String.join("",java.util.Collections.nCopies(20,"zp1")),received.toString());
        });
    }
    public void testTwoThumbsOnSameCustomKeyCountTwice() {
        getInstrumentation().runOnMainSync(() -> {
            int[] clicks = {0}; KeyboardButton custom = key(() -> clicks[0]++); KeyboardGrid grid = grid(custom,key(() -> { }));
            int second = 1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT; long down = SystemClock.uptimeMillis();
            multi(grid,down,MotionEvent.ACTION_DOWN,new float[][]{{0,80,100}});
            multi(grid,down,MotionEvent.ACTION_POINTER_DOWN|second,new float[][]{{0,80,100},{1,120,100}});
            multi(grid,down,MotionEvent.ACTION_POINTER_UP,new float[][]{{0,80,100},{1,120,100}});
            multi(grid,down,MotionEvent.ACTION_UP,new float[][]{{1,120,100}});
            assertEquals(2,clicks[0]);
        });
    }
    public void testGapBetweenKeysAndSmallDriftStillType() {
        getInstrumentation().runOnMainSync(() -> {
            int[] left = {0}, right = {0}; KeyboardGrid grid = grid(key(() -> left[0]++),key(() -> right[0]++));
            long down = SystemClock.uptimeMillis();
            multi(grid,down,MotionEvent.ACTION_DOWN,new float[][]{{0,199,1}}); multi(grid,down,MotionEvent.ACTION_UP,new float[][]{{0,199,1}});
            assertEquals(1,left[0]);
            multi(grid,down,MotionEvent.ACTION_DOWN,new float[][]{{0,201,100}});
            multi(grid,down,MotionEvent.ACTION_MOVE,new float[][]{{0,196,100}}); multi(grid,down,MotionEvent.ACTION_UP,new float[][]{{0,196,100}});
            assertEquals(1,left[0]); assertEquals(1,right[0]);
        });
    }
    public void testLongPressDoesNotAlsoClick() {
        int[] clicks = {0}, holds = {0}; KeyboardButton[] key = new KeyboardButton[1];
        getInstrumentation().runOnMainSync(() -> {
            key[0] = key(() -> clicks[0]++);
            key[0].setOnLongClickListener(v -> { holds[0]++; return true; });
            event(key[0],MotionEvent.ACTION_DOWN,50,50);
        });
        SystemClock.sleep(ViewConfiguration.getLongPressTimeout() + 100);
        getInstrumentation().runOnMainSync(() -> {
            event(key[0],MotionEvent.ACTION_UP,50,50);
            assertEquals(1,holds[0]); assertEquals(0,clicks[0]); assertFalse(key[0].isPressed());
            event(key[0],MotionEvent.ACTION_DOWN,50,50);
            event(key[0],MotionEvent.ACTION_UP,50,50);
            assertEquals(1,clicks[0]);
        });
    }
}
