package com.sssxzxz.productkeyboard;

import android.graphics.Rect;
import android.os.SystemClock;
import android.view.inputmethod.InputMethodManager;
import java.util.Arrays;
import java.util.List;

/** Drive the real settings switch, layout editor and keyboard, including a fresh input session. */
public class ClassicLayoutTest extends ImeTestCase {
    private Preferences prefs;
    @Override protected void setUp() throws Exception {
        super.setUp();
        getInstrumentation().getTargetContext().getSharedPreferences("keyboard",0).edit().clear().commit();
        prefs=new Preferences(getInstrumentation().getTargetContext());
    }
    @Override protected void tearDown() throws Exception {
        getInstrumentation().getTargetContext().getSharedPreferences("keyboard",0).edit().clear().commit();
        super.tearDown();
    }
    private void toggle() {
        longPress(key("全清"));
        tap(key("使用老版布局"));
        tap(key("返回"));
        key("1"); // Posted settings clicks are asynchronous. Wait for the keyboard to replace the panel.
    }
    public void testSwitchReopenAndRestoreGrid() throws Exception {
        assertFalse(prefs.classicLayout());
        List<String> modern=KeyLayout.mirror(KeyLayout.defaults());
        prefs.saveGridLayout(modern);
        CustomLibrary library=prefs.customs();
        library.add("甲1"); library.select(0,"甲1"); library.select(9,"c");
        prefs.models(Arrays.asList("0891121-型号"));
        openActivity(); openKeyboard();
        Rect original=key("1");
        assertTrue(key("全清").centerX()>original.centerX());
        toggle();
        assertTrue(new Preferences(activity).classicLayout());
        Rect clear=key("全清"), one=key("1"), three=key("3"), zero=key("0"), search=key("搜索");
        assertTrue(clear.centerX()<one.centerX());
        assertTrue(one.height()>clear.height());
        assertTrue(Math.abs(zero.width()-2*one.width())<=2);
        assertEquals(one.left,zero.left); assertEquals(three.right,search.right);
        assertEquals(zero.right,search.left); assertEquals(zero.top,search.top);
        Rect two=key("2"), eight=key("8"), nine=key("9");
        for (Rect k:new Rect[]{zero,eight,nine,one,one,two,one}) tap(k);
        key("0891121-型号");
        assertEquals("0891121",text());
        assertEquals(one,key("1")); assertEquals(zero,key("0"));
        screenshot("classic-layout");
        tap(clear); tap(key("甲1")); tap(key("c")); SystemClock.sleep(300);
        assertEquals("甲1c",text());

        getInstrumentation().runOnMainSync(() -> activity.getSystemService(InputMethodManager.class)
                .hideSoftInputFromWindow(editor.getWindowToken(),0));
        SystemClock.sleep(600);
        show(getInstrumentation(),activity,editor);
        assertEquals(one,key("1"));
        longPress(key("甲1")); tap(key("c"));
        key("1");
        assertEquals("c",prefs.customs().current(0));
        toggle();
        assertFalse(new Preferences(activity).classicLayout());
        assertEquals(original,key("1")); assertEquals(modern,prefs.gridLayout());
        assertEquals("c",prefs.customs().current(0)); assertEquals("c",prefs.customs().current(9));
        assertEquals("甲1c",text());
    }
    public void testClassicEditorKeepsIndependentOrderAndSide() throws Exception {
        prefs.classicLayout(true);
        openActivity(); openKeyboard();
        longPress(key("全清")); key("使用老版布局"); screenshot("classic-settings");
        tap(key("按键布局")); tap(key("功能列移到右侧"));
        tap(key("全清")); tap(key("zp"));
        key("保存"); screenshot("classic-editor");
        tap(key("保存")); key("1");
        assertTrue(key("全清").centerX()>key("3").centerX());
        assertTrue(key("zp").centerY()<key("全清").centerY());
        List<String> saved=Arrays.asList("combo","clear","letter","minus","delete");
        assertEquals(saved,prefs.functionOrder()); assertTrue(prefs.functionsOnRight());
        longPress(key("全清")); tap(key("按键布局")); tap(key("恢复默认")); tap(key("取消")); tap(key("返回"));
        key("1");
        assertEquals(saved,prefs.functionOrder()); assertTrue(prefs.functionsOnRight());
        toggle();
        assertEquals(KeyLayout.defaults(),prefs.gridLayout());
        assertTrue(key("全清").centerX()<key("1").centerX());
        toggle();
        assertTrue(key("全清").centerX()>key("3").centerX());
        assertTrue(key("zp").centerY()<key("全清").centerY());
        longPress(key("全清")); tap(key("按键布局")); tap(key("恢复默认")); tap(key("保存"));
        key("1");
        assertEquals(Preferences.defaultOrder(),prefs.functionOrder()); assertFalse(prefs.functionsOnRight());
        assertTrue(prefs.classicLayout());
    }
}
