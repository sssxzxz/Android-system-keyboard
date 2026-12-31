package com.sssxzxz.productkeyboard;

import android.content.Context;
import android.graphics.Rect;
import android.os.SystemClock;
import java.util.*;

/**
 * Data written by an old APK must survive installing the new APK over it.
 * scripts/device-test.sh runs testSeed on the old version, upgrades, then runs testVerify.
 * In an ordinary test run both do nothing.
 */
public class UpgradeTest extends ImeTestCase {
    private Context context() { return getInstrumentation().getTargetContext(); }
    private int version() throws Exception { return context().getPackageManager().getPackageInfo(context().getPackageName(),0).versionCode; }
    private static List<String> models() {
        List<String> values = new ArrayList<>(Arrays.asList("0013-旧","0891121","C-1357","a,b","\"引号\"","000"));
        for (int i=0;i<19000;i++) values.add("OLD-"+i);
        return values;
    }
    public void testSeed() throws Exception {
        int version = version(); if (version>=14) return;
        context().getSharedPreferences("keyboard",0).edit().clear().commit();
        Preferences p = new Preferences(context());
        p.models(models()); p.scale(.8f); p.vibration(true); p.hideOnOutsideTouch(false);
        // A 0.2.x installation may still contain the original function strip from 0.1.x.
        p.saveLayout(true,Arrays.asList("combo","clear","minus","letter","delete"));
        if (version<12) {
            p.save(true,Arrays.asList("zp","甲1","a,b")); p.select(true,"甲1");
            p.save(false,Arrays.asList("c","zp","×÷")); p.select(false,"×÷");
        } else {
            CustomLibrary library = p.customs();
            library.add("甲1"); library.add("a,b"); library.add("×÷"); library.select(0,"甲1"); library.select(9,"×÷");
            p.saveGridLayout(KeyLayout.mirror(KeyLayout.defaults()));
        }
        context().getSharedPreferences("keyboard",0).edit().putInt("upgradeTest.from",version).commit();
    }
    public void testVerify() throws Exception {
        int from = context().getSharedPreferences("keyboard",0).getInt("upgradeTest.from",0);
        if (from==0) return;
        assertTrue(version()>from);
        Preferences p = new Preferences(context()); CustomLibrary library = p.customs();
        assertFalse(p.classicLayout());
        assertTrue(p.functionsOnRight());
        assertEquals(Arrays.asList("combo","clear","minus","letter","delete"),p.functionOrder());
        assertEquals("Model library",models(),p.models());
        assertEquals(.8f,p.scale()); assertTrue(p.vibration()); assertFalse(p.hideOnOutsideTouch()); assertTrue(p.modelSuggestions());
        assertEquals("甲1",library.current(0));
        if (from<12) {
            assertEquals(Arrays.asList("zp","甲1","a,b","c","×÷"),library.items()); assertEquals("×÷",library.current(1));
        } else {
            assertEquals(Arrays.asList("zp","c","甲1","a,b","×÷"),library.items()); assertEquals("×÷",library.current(9));
            assertEquals("c",library.current(1)); assertEquals(KeyLayout.mirror(KeyLayout.defaults()),p.gridLayout());
        }
        // And the new keyboard really uses the old libraries.
        openActivity(); openKeyboard();
        Rect zero = key("0");
        tap(key("甲1")); SystemClock.sleep(200); assertEquals("甲1",text());
        tap(key("全清")); SystemClock.sleep(200); assertEquals("",text());
        tap(zero); tap(zero); tap(key("1")); tap(key("3"));
        SystemClock.sleep(600); assertEquals("0013",text()); screenshot("upgrade-from-"+from);
        tap(key("0013-旧")); SystemClock.sleep(300); assertEquals("0013-旧",text());
        longPress(key("全清")); tap(key("使用老版布局")); tap(key("返回"));
        assertTrue(key("甲1").centerX()>key("3").centerX());
        assertTrue(key("甲1").centerY()<key("全清").centerY());
        assertTrue(p.classicLayout());
        tap(key("全清")); tap(key("甲1")); SystemClock.sleep(200); assertEquals("甲1",text());
        screenshot("classic-from-"+from);
        context().getSharedPreferences("keyboard",0).edit().clear().commit();
        android.os.Bundle b = new android.os.Bundle(); b.putString("bench","upgrade from versionCode "+from+" OK"); getInstrumentation().sendStatus(2,b);
    }
}
