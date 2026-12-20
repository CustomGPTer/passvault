// SPDX-License-Identifier: GPL-3.0-only
// PassVault – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package com.jonjackson.passvault;

import static org.robolectric.Shadows.shadowOf;

import android.graphics.*;
import android.os.*;
import android.view.*;
import java.io.*;
import java.lang.reflect.Field;
import java.time.Duration;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;

/** Draws the website's app screens from the real views, with made-up entries. */
@RunWith(RobolectricTestRunner.class)
@Config(
    manifest = Config.NONE,
    application = VaultApp.class,
    sdk = 35,
    qualifiers = "w411dp-h891dp-420dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class SiteShotsTest {
  VaultApp app;
  VaultStore v;

  @After
  public void after() {
    app.worker.shutdownNow();
    v.lock();
  }

  static void shot(android.app.Activity a, String name) throws Exception {
    View content = a.findViewById(android.R.id.content);
    int w = 1080, h = 2340;
    content.measure(
        View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
    content.layout(0, 0, w, h);
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400));
    Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
    content.draw(new Canvas(bitmap));
    File out = new File(System.getProperty("shots", "../docs/site-shots"));
    out.mkdirs();
    try (FileOutputStream f = new FileOutputStream(new File(out, name + ".png"))) {
      bitmap.compress(Bitmap.CompressFormat.PNG, 100, f);
    }
    bitmap.recycle();
  }

  static JSONObject item(String id, String title, String type, String user, String pw)
      throws Exception {
    return new JSONObject()
        .put("id", id)
        .put("title", title)
        .put("type", type)
        .put("username", user)
        .put("password", pw);
  }

  @Test
  public void drawSiteScreens() throws Exception {
    app = (VaultApp) RuntimeEnvironment.getApplication();
    shadowOf(app).grantPermissions("android.permission.HIDE_OVERLAY_WINDOWS");
    v = app.vault;
    ActivityController<MainActivity> c = Robolectric.buildActivity(MainActivity.class);
    MainActivity a = c.get();
    a.setTheme(android.R.style.Theme_Material_NoActionBar);
    c.create().start().resume().visible();
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(800));
    shot(a, "01_welcome");
    v.create("A long made-up passphrase for the pictures!".toCharArray());
    v.put(
        item("mail", "Personal email", "Login", "sam.taylor@example.com", "Rq7!vLm2#Tz9pWx4")
            .put("website", "https://mail.example.com")
            .put("favorite", true)
            .put("notes", "Main account. Recovery codes are stored separately.")
            .put("folder", "Personal")
            .put("tags", "email, important"));
    v.put(
        item("bank", "Online banking", "Login", "sam.taylor", "Kp4$wN8@zQ1&hR6m")
            .put("website", "https://bank.example.com")
            .put("favorite", true)
            .put("folder", "Money"));
    v.put(
        item("codes", "Email recovery codes", "Recovery codes", "sam.taylor@example.com", "")
            .put("favorite", true)
            .put(
                "codes",
                new JSONArray()
                    .put(new JSONObject().put("value", "4821-7730").put("used", true))
                    .put(new JSONObject().put("value", "9032-1176").put("used", false))
                    .put(new JSONObject().put("value", "5568-2049").put("used", false))
                    .put(new JSONObject().put("value", "3317-8840").put("used", false))
                    .put(new JSONObject().put("value", "7205-6613").put("used", false))));
    v.put(item("wifi", "Home Wi-Fi", "Wi-Fi", "HomeNetwork-5G", "correct-horse-river-42").put("favorite", true));
    v.put(item("shop", "Online shop", "Login", "sam.taylor@example.com", "Wt3^nB7*eL5!cY0s"));
    v.put(item("work", "Work laptop", "Login", "staylor", "Hx9&dF2@uJ6#kM1p").put("folder", "Work"));
    v.put(item("notes", "Private notes", "Secure note", "", "").put("notes", "Alarm code and spare key location."));
    v.put(item("card", "Debit card", "Payment card", "S TAYLOR", "4000 1234 5678 9010"));
    v.put(item("licence", "Photo editor licence", "Software licence", "", "PE-7Q2X-9LMN-44RT"));
    v.settings().put("lastBackup", System.currentTimeMillis());
    invoke(a, "home");
    shot(a, "02_vault");
    Field tab = MainActivity.class.getDeclaredField("tab");
    tab.setAccessible(true);
    tab.set(a, "Favourites");
    invoke(a, "home");
    shot(a, "03_favourites");
    tab.set(a, "Vault");
    VaultAndroidTest.invoke(a, "detail", new Class[] {String.class}, "mail");
    shot(a, "04_login");
    VaultAndroidTest.invoke(a, "detail", new Class[] {String.class}, "codes");
    shot(a, "05_recovery_codes");
    VaultAndroidTest.invoke(
        a, "edit", new Class[] {JSONObject.class, boolean.class}, null, false);
    shot(a, "06_quick_add");
    tab.set(a, "Generator");
    invoke(a, "home");
    shot(a, "07_generator");
    tab.set(a, "Vault");
    invoke(a, "backupPage");
    shot(a, "08_backup");
    tab.set(a, "Settings");
    invoke(a, "home");
    shot(a, "09_settings");
    View content = a.findViewById(android.R.id.content);
    ViewGroup scroll = findScroll(content);
    if (scroll != null) {
      scroll.scrollTo(0, 100000);
      shot(a, "11_settings_about");
    }
    invoke(a, "licences");
    shot(a, "12_licences");
    v.settings().put("totp", true);
    v.find("mail").put("totp", "JBSWY3DPEHPK3PXP");
    tab.set(a, "Vault");
    VaultAndroidTest.invoke(a, "detail", new Class[] {String.class}, "mail");
    View sc = findScroll(a.findViewById(android.R.id.content));
    if (sc != null) sc.scrollTo(0, 700);
    shot(a, "13_authenticator");
    v.settings().put("theme", "Light").put("layout", "Cards");
    invoke(a, "home");
    shot(a, "10_light_cards");
    invoke(a, "health");
    shot(a, "14_health");
    c.pause().stop().destroy();
  }

  static ViewGroup findScroll(View v) {
    if (v instanceof android.widget.ScrollView) return (ViewGroup) v;
    if (v instanceof ViewGroup)
      for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) {
        ViewGroup g = findScroll(((ViewGroup) v).getChildAt(i));
        if (g != null) return g;
      }
    return null;
  }

  static void invoke(Object o, String m) throws Exception {
    VaultAndroidTest.invoke(o, m, new Class[] {});
  }
}
