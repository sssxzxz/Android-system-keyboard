package com.sssxzxz.productkeyboard;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Activity;
import android.content.Intent;
import android.graphics.Rect;
import android.os.*;
import android.test.InstrumentationTestCase;
import android.view.*;
import android.view.accessibility.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import java.util.*;

/**
 * End-to-end smoothness on the real input method window with a 20000 model catalog.
 * Uses only APIs shared with 0.2.0 so the same test APK can measure the old version.
 */
public class TypingSmoothnessTest extends InstrumentationTestCase {
    private Activity activity;
    private EditText editor;
    private int resizes, lastIme = -1;
    private Preferences prefs;
    private List<String> oldModels; private boolean oldEnabled;

    /** Pings the main thread, which the keyboard and this editor share, and records how late it answers. */
    private static final class Stalls {
        final List<Long> delays = Collections.synchronizedList(new ArrayList<>());
        final Handler main = new Handler(Looper.getMainLooper());
        volatile boolean running = true;
        final Thread thread = new Thread(() -> {
            while (running) {
                long sent = SystemClock.elapsedRealtimeNanos();
                java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
                main.post(() -> { delays.add((SystemClock.elapsedRealtimeNanos()-sent)/1000); done.countDown(); });
                try { done.await(); Thread.sleep(2); } catch (InterruptedException e) { return; }
            }
        });
        Stalls() { thread.start(); }
        String stop() throws InterruptedException {
            running = false; thread.join();
            List<Long> sorted = new ArrayList<>(delays); Collections.sort(sorted);
            int over16 = 0, over32 = 0; for (long d:sorted) { if (d>16000) over16++; if (d>32000) over32++; }
            return "max_ms="+sorted.get(sorted.size()-1)/1000f+" p99_ms="+sorted.get(sorted.size()*99/100)/1000f+" over16ms="+over16+" over32ms="+over32;
        }
    }
    private void report(String text) {
        android.util.Log.i("TypingBench",text);
        Bundle b = new Bundle(); b.putString("bench",text); getInstrumentation().sendStatus(2,b);
    }
    private Rect key(String text) {
        long deadline = SystemClock.uptimeMillis()+8000;
        do {
            for (AccessibilityWindowInfo window : getInstrumentation().getUiAutomation().getWindows()) {
                if (window.getType()!=AccessibilityWindowInfo.TYPE_INPUT_METHOD || window.getRoot()==null) continue;
                for (AccessibilityNodeInfo node : window.getRoot().findAccessibilityNodeInfosByText(text))
                    if (text.contentEquals(node.getText()==null?"":node.getText()) && node.isClickable()) {
                        Rect rect = new Rect(); node.getBoundsInScreen(rect); return rect;
                    }
            }
            SystemClock.sleep(50);
        } while (SystemClock.uptimeMillis()<deadline);
        fail("Key not visible: "+text); return null;
    }
    private void tap(Rect rect) {
        long down = SystemClock.uptimeMillis();
        for (int action : new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP}) {
            MotionEvent event = MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,rect.centerX(),rect.centerY(),0);
            event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            getInstrumentation().getUiAutomation().injectInputEvent(event,true); event.recycle();
        }
    }
    private String text() {
        String[] value = {""};
        getInstrumentation().runOnMainSync(() -> value[0] = editor.getText().toString()); return value[0];
    }
    @Override protected void setUp() throws Exception {
        super.setUp();
        prefs = new Preferences(getInstrumentation().getTargetContext());
        oldModels = prefs.models(); oldEnabled = prefs.modelSuggestions();
        List<String> catalog = new ArrayList<>(); for (int i=0;i<20000;i++) catalog.add("MODEL"+i);
        prefs.models(catalog); prefs.modelSuggestions(true);
        AccessibilityServiceInfo info = getInstrumentation().getUiAutomation().getServiceInfo();
        info.flags |= AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS;
        getInstrumentation().getUiAutomation().setServiceInfo(info);
        activity = getInstrumentation().startActivitySync(new Intent(getInstrumentation().getTargetContext(),SetupActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        SystemClock.sleep(700);
        getInstrumentation().runOnMainSync(() -> {
            LinearLayout content = new LinearLayout(activity); content.setPadding(24,200,24,0);
            editor = new EditText(activity); editor.setSingleLine(true); content.addView(editor,new LinearLayout.LayoutParams(-1,-2));
            activity.setContentView(content);
            content.setOnApplyWindowInsetsListener((v,insets) -> {
                int ime = insets.getInsets(WindowInsets.Type.ime()).bottom;
                if (lastIme>=0 && ime!=lastIme) resizes++;
                lastIme = ime; return insets;
            });
            editor.requestFocus();
        });
        SystemClock.sleep(500);
        getInstrumentation().runOnMainSync(() -> ((InputMethodManager)activity.getSystemService(Activity.INPUT_METHOD_SERVICE)).showSoftInput(editor,0));
        key("1"); SystemClock.sleep(1500);
    }
    @Override protected void tearDown() throws Exception {
        getInstrumentation().runOnMainSync(activity::finish);
        prefs.models(oldModels); prefs.modelSuggestions(oldEnabled);
        super.tearDown();
    }
    public void testTypingNeverResizesTheAppBehindTheKeyboard() throws Exception {
        Rect one = key("1"), two = key("2"), minus = key("−"), clear = key("全清");
        resizes = 0; Stalls stalls = new Stalls();
        for (int i=0;i<15;i++) {
            tap(one); SystemClock.sleep(220);   // matches
            tap(two); SystemClock.sleep(220);   // matches
            tap(minus); SystemClock.sleep(220); // no match
            tap(clear); SystemClock.sleep(220);
        }
        String result = stalls.stop();
        int[] seen = {0}; getInstrumentation().runOnMainSync(() -> seen[0]=resizes);
        report("typing "+result+" app_resizes="+seen[0]);
        assertEquals("App resized while typing",0,seen[0]);
    }
    public void testTypingRightAfterSwitchingCellsLosesNothing() throws Exception {
        Rect one = key("1");
        InputMethodManager imm = (InputMethodManager)activity.getSystemService(Activity.INPUT_METHOD_SERVICE);
        Stalls stalls = new Stalls(); int rounds = 25;
        for (int i=0;i<rounds;i++) {
            // Spreadsheet cells restart input on the same editor.
            getInstrumentation().runOnMainSync(() -> imm.restartInput(editor));
            for (int n=0;n<4;n++) { SystemClock.sleep(30); tap(one); }
            SystemClock.sleep(150);
        }
        String result = stalls.stop(); SystemClock.sleep(500);
        int lost = rounds*4-text().length();
        report("cell_switch "+result+" lost_taps="+lost);
        assertEquals("Lost taps",0,lost);
    }
    public void testBackspaceDeletesSelectionOrOneCharacter() {
        Rect one = key("1"), delete = key("退格");
        tap(one); tap(one); tap(one); tap(one); SystemClock.sleep(300); assertEquals("1111",text());
        tap(delete); SystemClock.sleep(200); assertEquals("111",text());
        getInstrumentation().runOnMainSync(() -> editor.setText("abcdef"));
        getInstrumentation().runOnMainSync(() -> editor.setSelection(1,4)); SystemClock.sleep(300);
        tap(delete); SystemClock.sleep(300); assertEquals("aef",text());
        tap(delete); SystemClock.sleep(300); assertEquals("ef",text());
    }
}
