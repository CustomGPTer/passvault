// SPDX-License-Identifier: GPL-3.0-only
// PassVault – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package com.jonjackson.passvault;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.lang.reflect.*;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowAlertDialog;

/** Regression tests for the 1.0.2 corrections and additions. */
@RunWith(RobolectricTestRunner.class)
@Config(
    manifest = Config.NONE,
    application = VaultApp.class,
    sdk = {30, 35},
    qualifiers = "w411dp-h891dp-420dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class PassVault102Test {
  VaultApp app;
  VaultStore v;
  char[] pass = "A long unique Android test passphrase!".toCharArray();

  @Before
  public void before() throws Exception {
    app = (VaultApp) RuntimeEnvironment.getApplication();
    shadowOf(app).grantPermissions("android.permission.HIDE_OVERLAY_WINDOWS");
    v = app.vault;
  }

  @After
  public void after() {
    app.worker.shutdownNow();
    app.lockListener = null;
    v.lock();
  }

  MainActivity start(ActivityController<MainActivity> c) {
    MainActivity a = c.get();
    a.setTheme(android.R.style.Theme_Material_NoActionBar);
    c.create().start().resume().visible();
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600));
    return a;
  }

  @Test
  public void filePickerDoesNotLockAnImmediateTimeoutVault() throws Exception {
    v.create(pass);
    v.settings().put("timeout", 0);
    app.pickerOpened();
    app.background();
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(60));
    assertTrue("a file pick started from PassVault must not lock straight away", v.unlocked());
    app.foreground();
    assertTrue(v.unlocked());
    // An ordinary trip away still locks at once with the Immediately setting.
    app.background();
    shadowOf(Looper.getMainLooper()).idle();
    assertFalse(v.unlocked());
  }

  @Test
  public void filePickerGraceHasALimitAndScreenOffStillLocks() throws Exception {
    v.create(pass);
    v.settings().put("timeout", 0);
    app.pickerOpened();
    app.background();
    shadowOf(Looper.getMainLooper())
        .idleFor(Duration.ofMillis(VaultApp.PICKER_GRACE_MS + 1000));
    assertFalse(v.unlocked());
    app.foreground();
    v.unlock(pass);
    app.pickerOpened();
    app.background();
    app.sendBroadcast(new Intent(Intent.ACTION_SCREEN_OFF));
    shadowOf(Looper.getMainLooper()).idle();
    assertFalse(v.unlocked());
    app.foreground();
  }

  @Test
  public void activityPickerRoundTripKeepsVaultOpen() throws Exception {
    v.create(pass);
    v.settings().put("timeout", 0);
    ActivityController<MainActivity> c = Robolectric.buildActivity(MainActivity.class);
    MainActivity a = start(c);
    Field external = MainActivity.class.getDeclaredField("external");
    external.setAccessible(true);
    external.setBoolean(a, true);
    c.pause().stop();
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(20));
    assertTrue(v.unlocked());
    external.setBoolean(a, false);
    c.start().resume();
    shadowOf(Looper.getMainLooper()).idle();
    assertTrue(v.unlocked());
    c.pause();
    shadowOf(Looper.getMainLooper()).idle();
    assertFalse(v.unlocked());
    c.stop().destroy();
  }

  @Test
  public void backNavigationReturnsToTheRightScreen() throws Exception {
    v.create(pass);
    v.put(
        new JSONObject()
            .put("id", "item")
            .put("title", "Back test")
            .put("type", "Login")
            .put("password", "first"));
    v.put(new JSONObject(v.find("item").toString()).put("password", "second"));
    ActivityController<MainActivity> c = Robolectric.buildActivity(MainActivity.class);
    MainActivity a = start(c);
    VaultAndroidTest.invoke(a, "detail", new Class[] {String.class}, "item");
    VaultAndroidTest.invoke(a, "history", new Class[] {JSONObject.class}, v.find("item"));
    assertTrue(VaultAndroidTest.contains(a, "Password history"));
    a.onBackPressed();
    shadowOf(Looper.getMainLooper()).idle();
    assertTrue("back from history returns to the item", VaultAndroidTest.contains(a, "Duplicate item"));
    VaultAndroidTest.invoke(
        a, "edit", new Class[] {JSONObject.class, boolean.class}, v.find("item"), false);
    assertTrue(VaultAndroidTest.contains(a, "Edit item"));
    a.onBackPressed();
    AlertDialog d = ShadowAlertDialog.getLatestAlertDialog();
    d.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
    shadowOf(Looper.getMainLooper()).idle();
    assertTrue("discarding an edit returns to the item", VaultAndroidTest.contains(a, "Duplicate item"));
    VaultAndroidTest.invoke(a, "settings", new Class[] {});
    VaultAndroidTest.invoke(a, "licences", new Class[] {});
    a.onBackPressed();
    shadowOf(Looper.getMainLooper()).idle();
    assertTrue(VaultAndroidTest.contains(a, "App authentication"));
    app.lock();
    shadowOf(Looper.getMainLooper()).idle();
    VaultAndroidTest.invoke(a, "recoveryUnlock", new Class[] {});
    assertTrue(VaultAndroidTest.contains(a, "Recover your vault"));
    a.onBackPressed();
    shadowOf(Looper.getMainLooper()).idle();
    assertFalse(a.isFinishing());
    assertTrue("back from recovery returns to unlock", VaultAndroidTest.contains(a, "Unlock vault"));
    c.pause().stop().destroy();
  }

  @Test
  public void typeChangeKeepsQuickAddTitle() throws Exception {
    v.create(pass);
    ActivityController<MainActivity> c = Robolectric.buildActivity(MainActivity.class);
    MainActivity a = start(c);
    VaultAndroidTest.invoke(
        a,
        "edit",
        new Class[] {JSONObject.class, boolean.class},
        new JSONObject().put("type", "Wi-Fi"),
        false);
    assertTrue(VaultAndroidTest.contains(a, "Quick add"));
    assertFalse(VaultAndroidTest.contains(a, "Edit item"));
    c.pause().stop().destroy();
  }

  @Test
  public void aboutMoreAppsAndLicencesAreInTheApp() throws Exception {
    v.create(pass);
    ActivityController<MainActivity> c = Robolectric.buildActivity(MainActivity.class);
    MainActivity a = start(c);
    VaultAndroidTest.invoke(a, "settings", new Class[] {});
    assertTrue(VaultAndroidTest.contains(a, "More apps"));
    assertTrue(VaultAndroidTest.contains(a, "Check for a newer version"));
    assertTrue(VaultAndroidTest.contains(a, "Developed by Jonathan Jackson ©"));
    assertTrue(VaultAndroidTest.contains(a, "Version 1.0.4"));
    // More apps, the website, updates and privacy open torusapps.com in the browser.
    View more = VaultAndroidTest.findText(a.findViewById(android.R.id.content), "More apps");
    ((View) more.getParent()).performClick();
    Intent opened = shadowOf(a).getNextStartedActivity();
    assertEquals(Intent.ACTION_VIEW, opened.getAction());
    assertEquals("https://torusapps.com/", opened.getDataString());
    VaultAndroidTest.invoke(a, "licences", new Class[] {});
    assertTrue(VaultAndroidTest.contains(a, "ZXing 3.5.4"));
    assertTrue(VaultAndroidTest.contains(a, "EFF large wordlist"));
    c.pause().stop().destroy();
  }

  @Test
  public void bottomBarShowsTheSelectedTab() throws Exception {
    v.create(pass);
    ActivityController<MainActivity> c = Robolectric.buildActivity(MainActivity.class);
    MainActivity a = start(c);
    assertNotNull(
        VaultAndroidTest.findDescription(a.findViewById(android.R.id.content), "Vault, selected"));
    Field tab = MainActivity.class.getDeclaredField("tab");
    tab.setAccessible(true);
    tab.set(a, "Generator");
    VaultAndroidTest.invoke(a, "home", new Class[] {});
    assertNotNull(
        VaultAndroidTest.findDescription(
            a.findViewById(android.R.id.content), "Generator, selected"));
    c.pause().stop().destroy();
  }
}
