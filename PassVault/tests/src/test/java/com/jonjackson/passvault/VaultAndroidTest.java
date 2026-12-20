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

@RunWith(RobolectricTestRunner.class)
@Config(
    manifest = Config.NONE,
    application = VaultApp.class,
    sdk = {30, 35},
    qualifiers = "w411dp-h891dp-420dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class VaultAndroidTest {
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

  @Test
  public void storeLifecycleAndPortableBackup() throws Exception {
    v.create(pass);
    assertTrue(v.unlocked());
    assertTrue(v.settings().getBoolean("lock"));
    JSONObject x =
        new JSONObject()
            .put("id", "one")
            .put("title", "Test account")
            .put("password", "old password")
            .put("type", "Login");
    v.put(x);
    JSONObject update = new JSONObject(x.toString()).put("password", "new password");
    v.put(update);
    assertEquals(1, v.find("one").getJSONArray("history").length());
    byte[] backup = v.snapshot();
    v.lock();
    assertFalse(v.unlocked());
    v.unlock(pass);
    assertEquals("new password", v.find("one").getString("password"));
    v.remove("one", false);
    assertTrue(v.find("one").getLong("deleted") > 0);
    v.restore(backup, pass);
    assertEquals(0, v.find("one").optLong("deleted"));
    String recovery = v.recovery(pass);
    v.lock();
    v.unlockRecovery(recovery);
    assertEquals(1, v.activeCount());
    v.changeMaster("A different long secure passphrase!".toCharArray());
    v.lock();
    try {
      v.unlock(pass);
      fail("Old password accepted");
    } catch (Exception expected) {
    }
    v.unlock("A different long secure passphrase!".toCharArray());
    assertEquals(1, v.activeCount());
  }

  @Test
  public void failedRestoreKeepsOriginalVault() throws Exception {
    v.create(pass);
    JSONObject x = new JSONObject().put("id", "safe").put("title", "Keep me");
    v.put(x);
    byte[] backup = v.snapshot();
    backup[backup.length / 2] ^= 1;
    try {
      v.restore(backup, pass);
      fail();
    } catch (Exception expected) {
    }
    assertTrue(v.unlocked());
    assertNotNull(v.find("safe"));
    v.lock();
    v.unlock(pass);
    assertNotNull(v.find("safe"));
  }

  @Test
  public void screenOffDestroysSessionKey() throws Exception {
    v.create(pass);
    app.sendBroadcast(new Intent(Intent.ACTION_SCREEN_OFF));
    shadowOf(Looper.getMainLooper()).idle();
    assertFalse(v.unlocked());
    assertNull(v.data);
    assertNull(v.header);
  }

  @Test
  public void timeoutLocksOnReturn() throws Exception {
    v.create(pass);
    v.settings().put("timeout", 15);
    app.background();
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(16));
    app.foreground();
    assertFalse(v.unlocked());
  }

  @Test
  public void screensRenderAndNavigate() throws Exception {
    v.create(pass);
    seed();
    ActivityController<MainActivity> control = Robolectric.buildActivity(MainActivity.class);
    MainActivity a = control.get();
    a.setTheme(android.R.style.Theme_Material_NoActionBar);
    control.create().start().resume().visible();
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600));
    assertTrue(contains(a, "Your digital life."));
    snapshot(a, "vault");
    invoke(a, "detail", new Class[] {String.class}, "example-0");
    assertTrue(contains(a, "Password"));
    snapshot(a, "detail");
    invoke(a, "generator", new Class[] {});
    assertTrue(contains(a, "Generate password"));
    snapshot(a, "generator");
    invoke(a, "settings", new Class[] {});
    assertTrue(contains(a, "App authentication"));
    snapshot(a, "settings");
    invoke(a, "health", new Class[] {});
    assertTrue(contains(a, "A healthier vault."));
    invoke(a, "trash", new Class[] {});
    assertTrue(contains(a, "Your trash is empty"));
    invoke(a, "edit", new Class[] {JSONObject.class, boolean.class}, null, false);
    assertTrue(contains(a, "Save securely"));
    snapshot(a, "quick-add");
    app.lock();
    shadowOf(Looper.getMainLooper()).idle();
    assertTrue(contains(a, "Unlock vault"));
    control.pause().stop().destroy();
  }

  @Test
  public void layoutAndThemeOptionsRender() throws Exception {
    v.create(pass);
    seed();
    ActivityController<MainActivity> c = Robolectric.buildActivity(MainActivity.class);
    MainActivity a = c.get();
    a.setTheme(android.R.style.Theme_Material_NoActionBar);
    c.create().start().resume().visible();
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600));
    for (String theme : new String[] {"Midnight", "Light", "AMOLED"})
      for (String layout : new String[] {"Comfortable", "Compact", "Cards"}) {
        v.settings().put("theme", theme).put("layout", layout);
        invoke(a, "home", new Class[] {});
        assertTrue(contains(a, "Example account 1"));
      }
    v.settings().put("theme", "Light").put("layout", "Cards");
    invoke(a, "home", new Class[] {});
    snapshot(a, "light-cards");
    c.pause().stop().destroy();
  }

  @Test
  public void editorSavesAndMasksLogin() throws Exception {
    v.create(pass);
    ActivityController<MainActivity> c = Robolectric.buildActivity(MainActivity.class);
    MainActivity a = c.get();
    a.setTheme(android.R.style.Theme_Material_NoActionBar);
    c.create().start().resume().visible();
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600));
    invoke(a, "edit", new Class[] {JSONObject.class, boolean.class}, null, false);
    EditText name = (EditText) findDescription(a.findViewById(android.R.id.content), "Name");
    name.setText("Saved through UI");
    EditText p = (EditText) findDescription(a.findViewById(android.R.id.content), "Password");
    p.setText("StrongUiTestPassword!123");
    View save = findText(a.findViewById(android.R.id.content), "Save securely");
    assertNotNull(save);
    save.performClick();
    app.worker.submit(() -> {}).get(10, TimeUnit.SECONDS);
    shadowOf(Looper.getMainLooper()).idle();
    assertEquals(1, v.activeCount());
    assertTrue(contains(a, "Saved through UI"));
    assertFalse(contains(a, "StrongUiTestPassword!123"));
    v.lock();
    v.unlock(pass);
    assertEquals("Saved through UI", v.items().getJSONObject(0).getString("title"));
    c.pause().stop().destroy();
  }

  @Test
  public void recoveryRestoresBackupWithoutMasterPassword() throws Exception {
    v.create(pass);
    String key = v.recovery(pass);
    v.put(new JSONObject().put("id", "recover").put("title", "Recovered entry"));
    byte[] backup = v.snapshot();
    v.changeMaster("A newly created unrelated passphrase!".toCharArray());
    assertNotNull(VaultStore.inspect(backup, key.toCharArray(), true));
    v.restore(backup, key.toCharArray(), true);
    assertNotNull(v.find("recover"));
    assertTrue(v.settings().getBoolean("lock"));
  }

  @Test
  public void onboardingAndRecoveryCodeScreensRender() throws Exception {
    ActivityController<MainActivity> c = Robolectric.buildActivity(MainActivity.class);
    MainActivity a = c.get();
    a.setTheme(android.R.style.Theme_Material_NoActionBar);
    c.create().start().resume().visible();
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600));
    assertTrue(contains(a, "Create my vault"));
    snapshot(a, "welcome");
    v.create(pass);
    seed();
    invoke(a, "detail", new Class[] {String.class}, "example-3");
    assertTrue(contains(a, "Mark as used"));
    snapshot(a, "recovery-codes");
    c.pause().stop().destroy();
  }

  static View findDescription(View v, String s) {
    if (v.getContentDescription() != null && s.contentEquals(v.getContentDescription())) return v;
    if (v instanceof ViewGroup) {
      ViewGroup g = (ViewGroup) v;
      for (int i = 0; i < g.getChildCount(); i++) {
        View found = findDescription(g.getChildAt(i), s);
        if (found != null) return found;
      }
    }
    return null;
  }

  static View findText(View v, String s) {
    if (v instanceof TextView && s.contentEquals(((TextView) v).getText())) return v;
    if (v instanceof ViewGroup) {
      ViewGroup g = (ViewGroup) v;
      for (int i = 0; i < g.getChildCount(); i++) {
        View found = findText(g.getChildAt(i), s);
        if (found != null) return found;
      }
    }
    return null;
  }

  @Test
  public void replacingRecoveryKitRevokesPreviousDataKey() throws Exception {
    v.create(pass);
    String oldKey = v.recovery(pass);
    byte[] old = v.snapshot();
    JSONObject oldHeader = Crypto.parse(old);
    byte[] oldDek = Crypto.recover(oldHeader, oldKey);
    String next = v.recovery(pass);
    JSONObject current = Crypto.parse(v.snapshot());
    try {
      Crypto.payload(current, oldDek);
      fail("Old data key still decrypts current vault");
    } catch (Exception expected) {
    }
    try {
      Crypto.recover(current, oldKey);
      fail("Old recovery key still works");
    } catch (Exception expected) {
    }
    assertNotNull(Crypto.payload(current, Crypto.recover(current, next)));
    Crypto.wipe(oldDek);
  }

  @Test
  public void hostnameMatchingRejectsConfusion() {
    assertEquals("example.com", PassAutofillService.host("https://example.com/login"));
    assertNotEquals(
        PassAutofillService.host("https://example.com.evil.test"),
        PassAutofillService.host("https://example.com"));
    assertEquals("", PassAutofillService.host("javascript:alert(1)"));
    assertEquals("example.com", PassAutofillService.host("EXAMPLE.COM."));
  }

  void seed() throws Exception {
    String[] names = {"Example account 1", "Work email", "Home Wi-Fi", "Recovery codes"};
    for (int i = 0; i < names.length; i++)
      v.put(
          new JSONObject()
              .put("id", "example-" + i)
              .put("title", names[i])
              .put("username", i == 1 ? "jon@example.test" : "personal@example.test")
              .put("password", "ExampleOnly!87uQRqT")
              .put("type", i == 2 ? "Wi-Fi" : i == 3 ? "Recovery codes" : "Login")
              .put("favorite", i == 0 || i == 1)
              .put("website", "https://example.test")
              .put(
                  "codes",
                  new JSONArray()
                      .put(new JSONObject().put("value", "1234-5678").put("used", false))));
  }

  static Object invoke(Object o, String method, Class[] types, Object... args) throws Exception {
    Method m = o.getClass().getDeclaredMethod(method, types);
    m.setAccessible(true);
    return m.invoke(o, args);
  }

  static boolean contains(Activity a, String s) {
    return contains(a.findViewById(android.R.id.content), s);
  }

  static boolean contains(View v, String s) {
    if (v instanceof TextView
        && ((TextView) v).getText().toString().toLowerCase().contains(s.toLowerCase())) return true;
    if (v instanceof ViewGroup) {
      ViewGroup g = (ViewGroup) v;
      for (int i = 0; i < g.getChildCount(); i++) if (contains(g.getChildAt(i), s)) return true;
    }
    return false;
  }

  static void snapshot(Activity a, String name) throws Exception {
    if (Build.VERSION.SDK_INT != 35) return;
    View content = a.findViewById(android.R.id.content);
    int w = 1080, h = 2340;
    content.measure(
        View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
    content.layout(0, 0, w, h);
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(250));
    Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
    content.draw(new Canvas(bitmap));
    File out = new File("../docs/screenshots");
    out.mkdirs();
    try (FileOutputStream f = new FileOutputStream(new File(out, name + ".png"))) {
      bitmap.compress(Bitmap.CompressFormat.PNG, 100, f);
    }
    bitmap.recycle();
  }
}
