package com.sssxzxz.productkeyboard;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.Rect;
import android.os.SystemClock;
import android.test.InstrumentationTestCase;
import android.view.*;
import android.view.accessibility.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.LinearLayout;

/** Finds and touches keys in the real input method window. ProductIme must be enabled and selected. */
public abstract class ImeTestCase extends InstrumentationTestCase {
    protected Activity activity;
    protected EditText editor;
    protected void openActivity() {
        AccessibilityServiceInfo info = getInstrumentation().getUiAutomation().getServiceInfo();
        info.flags |= AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS;
        getInstrumentation().getUiAutomation().setServiceInfo(info);
        activity = getInstrumentation().startActivitySync(new Intent(getInstrumentation().getTargetContext(),SetupActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }
    /** Center content with one editor, then keep asking until the keyboard is up and has stopped sliding. */
    protected void openKeyboard() {
        SystemClock.sleep(700);
        getInstrumentation().runOnMainSync(() -> {
            LinearLayout content = new LinearLayout(activity); content.setPadding(24,200,24,0);
            editor = new EditText(activity); editor.setSingleLine(true); content.addView(editor,new LinearLayout.LayoutParams(-1,-2));
            activity.setContentView(content); editor.requestFocus();
        });
        SystemClock.sleep(500);
        show(getInstrumentation(),activity,editor);
    }
    /** After a test process restarts, Android needs a few seconds to rebind the input method. */
    static void show(Instrumentation instrumentation, Activity activity, EditText editor) {
        long deadline = SystemClock.uptimeMillis()+30000;
        do {
            instrumentation.runOnMainSync(() -> {
                editor.requestFocus();
                ((InputMethodManager)activity.getSystemService(Activity.INPUT_METHOD_SERVICE)).showSoftInput(editor,0);
            });
            for (int i=0;i<10;i++) { SystemClock.sleep(200); if (find(instrumentation,"0")!=null) { SystemClock.sleep(1500); return; } }
        } while (SystemClock.uptimeMillis()<deadline);
        fail("Keyboard did not open");
    }
    private static Rect find(Instrumentation instrumentation, String text) {
        // Cached nodes keep coordinates from the middle of the opening animation.
        if (android.os.Build.VERSION.SDK_INT>=34) instrumentation.getUiAutomation().clearCache();
        for (AccessibilityWindowInfo window : instrumentation.getUiAutomation().getWindows()) {
            if (window.getType()!=AccessibilityWindowInfo.TYPE_INPUT_METHOD) continue;
            AccessibilityNodeInfo root = window.getRoot(); if (root==null) continue;
            for (AccessibilityNodeInfo node : root.findAccessibilityNodeInfosByText(text)) {
                String label=node.getText()==null?"":node.getText().toString();
                // Older Android versions append the localized on/off state to a Switch's label.
                if (node.isClickable() && (text.equals(label) || (node.isCheckable() && label.startsWith(text+" ")))) {
                    node.refresh(); Rect rect = new Rect(); node.getBoundsInScreen(rect); return rect;
                }
            }
        }
        return null;
    }
    protected Rect key(String text) {
        long deadline = SystemClock.uptimeMillis()+8000; Rect last = null;
        do {
            Rect now = find(getInstrumentation(),text);
            if (now!=null && now.equals(last)) return now;
            last = now; SystemClock.sleep(80);
        } while (SystemClock.uptimeMillis()<deadline);
        fail("Key not visible: "+text); return null;
    }
    protected void screenshot(String name) throws Exception {
        android.graphics.Bitmap image = getInstrumentation().getUiAutomation().takeScreenshot(); if (image==null) return;
        java.io.File folder = getInstrumentation().getTargetContext().getExternalFilesDir(null); if (folder==null) return;
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(new java.io.File(folder,name+".png"))) {
            image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out);
        }
    }
    protected void tap(Rect rect) {
        touch(rect,0);
    }
    protected void longPress(Rect rect) {
        touch(rect,ViewConfiguration.getLongPressTimeout()+250);
    }
    private void touch(Rect rect,long holdMs) {
        long down = SystemClock.uptimeMillis();
        for (int action : new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP}) {
            if (action==MotionEvent.ACTION_UP && holdMs>0) SystemClock.sleep(holdMs);
            MotionEvent event = MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,rect.centerX(),rect.centerY(),0);
            event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            getInstrumentation().getUiAutomation().injectInputEvent(event,true); event.recycle();
        }
    }
    protected String text() {
        String[] value = {""};
        getInstrumentation().runOnMainSync(() -> value[0] = editor.getText().toString()); return value[0];
    }
    @Override protected void tearDown() throws Exception {
        if (activity!=null) getInstrumentation().runOnMainSync(activity::finish);
        super.tearDown();
    }
}
