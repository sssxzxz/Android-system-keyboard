package com.sssxzxz.productkeyboard;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Activity;
import android.content.Intent;
import android.graphics.Rect;
import android.os.SystemClock;
import android.test.InstrumentationTestCase;
import android.view.*;
import android.view.accessibility.*;
import android.widget.EditText;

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
    protected Rect key(String text) {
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
    protected void tap(Rect rect) {
        long down = SystemClock.uptimeMillis();
        for (int action : new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP}) {
            MotionEvent event = MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,rect.centerX(),rect.centerY(),0);
            event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            getInstrumentation().getUiAutomation().injectInputEvent(event,true); event.recycle();
        }
    }
    protected String text() {
        String[] value = {""};
        getInstrumentation().runOnMainSync(() -> value[0] = editor.getText().toString()); return value[0];
    }
}
