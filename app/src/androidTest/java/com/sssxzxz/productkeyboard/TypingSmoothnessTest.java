package com.sssxzxz.productkeyboard;

import android.app.Activity;
import android.graphics.Rect;
import android.os.*;
import android.view.*;
import android.view.inputmethod.InputMethodManager;

import java.util.*;

/**
 * End-to-end smoothness on the real input method window with a 20000 model catalog.
 * Uses only APIs shared with 0.2.0 so the same test APK can measure the old version.
 */
public class TypingSmoothnessTest extends ImeTestCase {
    private int resizes, lastIme = -1;
    private Preferences prefs;
    private List<String> oldModels; private boolean oldEnabled;

    /** Times every message on the main thread, which the keyboard and this editor share. */
    private final class Work {
        final List<Long> times = new ArrayList<>(); long began;
        Work() {
            getInstrumentation().runOnMainSync(() -> Looper.getMainLooper().setMessageLogging(line -> {
                if (line.startsWith(">")) began = SystemClock.elapsedRealtimeNanos();
                else if (began!=0) times.add((SystemClock.elapsedRealtimeNanos()-began)/1000);
            }));
        }
        String stop() {
            List<Long> times = new ArrayList<>();
            getInstrumentation().runOnMainSync(() -> { Looper.getMainLooper().setMessageLogging(null); times.addAll(this.times); });
            long max = 0, total = 0; int over8 = 0, over16 = 0;
            for (long t:times) { max = Math.max(max,t); total += t; if (t>8000) over8++; if (t>16000) over16++; }
            return "longest_block_ms="+max/1000f+" blocks_over8ms="+over8+" blocks_over16ms="+over16+" main_thread_total_ms="+total/1000;
        }
    }
    private void report(String text) {
        android.util.Log.i("TypingBench",text);
        Bundle b = new Bundle(); b.putString("bench",text); getInstrumentation().sendStatus(2,b);
    }
    @Override protected void setUp() throws Exception {
        super.setUp();
        prefs = new Preferences(getInstrumentation().getTargetContext());
        oldModels = prefs.models(); oldEnabled = prefs.modelSuggestions();
        List<String> catalog = new ArrayList<>(); for (int i=0;i<20000;i++) catalog.add("MODEL"+i);
        prefs.models(catalog); prefs.modelSuggestions(true);
        openActivity();
        openKeyboard();
        getInstrumentation().runOnMainSync(() -> {
            View content = (View)editor.getParent();
            content.getViewTreeObserver().addOnGlobalLayoutListener(() -> {
                WindowInsets insets = content.getRootWindowInsets(); if (insets==null) return;
                int ime = Build.VERSION.SDK_INT>=30 ? insets.getInsets(WindowInsets.Type.ime()).bottom : insets.getSystemWindowInsetBottom();
                if (lastIme>=0 && ime!=lastIme) resizes++;
                lastIme = ime;
            });
        });
        SystemClock.sleep(300);
    }
    @Override protected void tearDown() throws Exception {
        prefs.models(oldModels); prefs.modelSuggestions(oldEnabled);
        super.tearDown();
    }
    public void testTypingNeverResizesTheAppBehindTheKeyboard() throws Exception {
        Rect one = key("1"), two = key("2"), minus = key("−"), clear = key("全清");
        resizes = 0; Work work = new Work();
        for (int i=0;i<15;i++) {
            tap(one); SystemClock.sleep(220);   // matches
            tap(two); SystemClock.sleep(220);   // matches
            tap(minus); SystemClock.sleep(220); // no match
            tap(clear); SystemClock.sleep(220);
        }
        String result = work.stop();
        int[] seen = {0}; getInstrumentation().runOnMainSync(() -> seen[0]=resizes);
        report("typing "+result+" app_resizes="+seen[0]);
        assertEquals("App resized while typing",0,seen[0]);
    }
    public void testTypingRightAfterSwitchingCellsLosesNothing() throws Exception {
        Rect one = key("1");
        InputMethodManager imm = (InputMethodManager)activity.getSystemService(Activity.INPUT_METHOD_SERVICE);
        Work work = new Work(); int rounds = 25;
        for (int i=0;i<rounds;i++) {
            // Spreadsheet cells restart input on the same editor.
            getInstrumentation().runOnMainSync(() -> imm.restartInput(editor));
            for (int n=0;n<4;n++) { SystemClock.sleep(30); tap(one); }
            SystemClock.sleep(150);
        }
        String result = work.stop(); SystemClock.sleep(500);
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
