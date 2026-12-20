// SPDX-License-Identifier: GPL-3.0-only
// PassVault – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package com.jonjackson.passvault;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.*;
import android.app.assist.AssistStructure;
import android.content.*;
import android.os.*;
import android.view.*;
import android.view.autofill.AutofillId;
import android.widget.*;
import java.io.*;
import java.lang.reflect.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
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
    sdk = {30, 35})
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class PassVaultReviewTest {
  VaultApp app;
  VaultStore vault;
  char[] password = "Review-only unique master passphrase!".toCharArray();

  @Before
  public void setup() {
    app = (VaultApp) RuntimeEnvironment.getApplication();
    vault = app.vault;
    shadowOf(app).grantPermissions("android.permission.HIDE_OVERLAY_WINDOWS");
  }

  @After
  public void cleanup() {
    app.worker.shutdownNow();
    vault.lock();
  }

  ActivityController<MainActivity> activity() {
    ActivityController<MainActivity> c = Robolectric.buildActivity(MainActivity.class);
    c.get().setTheme(android.R.style.Theme_Material_NoActionBar);
    c.create().start().resume().visible();
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600));
    return c;
  }

  void finish(ActivityController<MainActivity> c) {
    c.pause().stop().destroy();
  }

  void drain() throws Exception {
    app.worker.submit(() -> {}).get(10, TimeUnit.SECONDS);
    shadowOf(Looper.getMainLooper()).idle();
  }

  static JSONObject entry(String id) throws Exception {
    return new JSONObject()
        .put("id", id)
        .put("title", "Keep this entry")
        .put("type", "Login")
        .put("password", "ReviewTest!93213");
  }

  @Test
  public void malformedAuthenticatedBackupCannotReplaceVault() throws Exception {
    vault.create(password);
    vault.put(entry("safe"));
    byte[] key = Crypto.random(32);
    JSONObject h = Crypto.create(password, key);
    List<JSONObject> invalid =
        Arrays.asList(
            new JSONObject()
                .put("items", new JSONArray().put(JSONObject.NULL))
                .put("settings", new JSONObject()),
            new JSONObject()
                .put("items", new JSONArray().put(entry("same")).put(entry("same")))
                .put("settings", new JSONObject()),
            new JSONObject()
                .put("items", new JSONArray())
                .put("settings", new JSONObject().put("history", -1)),
            new JSONObject()
                .put(
                    "items",
                    new JSONArray()
                        .put(entry("bad").put("custom", new JSONArray().put("not an object"))))
                .put("settings", new JSONObject()));
    Method aad = Crypto.class.getDeclaredMethod("aad", JSONObject.class);
    aad.setAccessible(true);
    for (JSONObject p : invalid) {
      JSONObject candidate = new JSONObject(h.toString());
      candidate.put(
          "payload",
          Crypto.seal(
              key,
              p.toString().getBytes(StandardCharsets.UTF_8),
              (String) aad.invoke(null, candidate)));
      byte[] bytes = candidate.toString().getBytes(StandardCharsets.UTF_8);
      try {
        vault.restore(bytes, password);
        fail("Malformed backup was accepted");
      } catch (Exception expected) {
      }
      assertTrue(vault.unlocked());
      assertNotNull(vault.find("safe"));
      vault.lock();
      vault.unlock(password);
      assertNotNull(vault.find("safe"));
    }
    Crypto.wipe(key);
  }

  @Test
  public void failedSaveRollsBackInMemorySettings() throws Exception {
    vault.create(password);
    File conflict = new File(app.getNoBackupFilesDir(), "passvault.pvault.new");
    assertTrue(conflict.mkdir());
    File child = new File(conflict, "block");
    try (FileOutputStream out = new FileOutputStream(child)) {
      out.write(1);
    }
    vault.settings().put("layout", "Cards");
    try {
      vault.save();
      fail("Save should fail");
    } catch (IOException expected) {
    }
    assertEquals("Comfortable", vault.settings().getString("layout"));
    assertTrue(child.delete());
    assertTrue(conflict.delete());
    vault.lock();
    vault.unlock(password);
    assertEquals("Comfortable", vault.settings().getString("layout"));
  }

  @Test
  public void repeatedBackgroundEventsDoNotExtendLockDeadline() throws Exception {
    vault.create(password);
    vault.settings().put("timeout", 30);
    app.background();
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(20));
    app.background();
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(11));
    assertFalse(vault.unlocked());
  }

  @Test
  public void pausedWithoutStoppedActivityStillLocks() throws Exception {
    vault.create(password);
    ActivityController<MainActivity> c = activity();
    c.pause();
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(31));
    assertFalse(vault.unlocked());
    assertTrue(VaultAndroidTest.contains(c.get(), "Unlock vault"));
    c.stop().destroy();
  }

  @Test
  public void queuedUnlockCannotReopenVaultAfterLock() throws Exception {
    vault.create(password);
    vault.lock();
    ActivityController<MainActivity> c = activity();
    CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
    app.worker.submit(
        () -> {
          entered.countDown();
          try {
            release.await(5, TimeUnit.SECONDS);
          } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
          }
        });
    assertTrue(entered.await(2, TimeUnit.SECONDS));
    EditText field =
        (EditText)
            VaultAndroidTest.findDescription(
                c.get().findViewById(android.R.id.content), "Master password");
    field.setText(new String(password));
    VaultAndroidTest.findText(c.get().findViewById(android.R.id.content), "Unlock vault")
        .performClick();
    app.lock();
    release.countDown();
    drain();
    assertFalse(vault.unlocked());
    assertNull(vault.data);
    assertTrue(VaultAndroidTest.contains(c.get(), "Unlock vault"));
    finish(c);
  }

  @Test
  public void backgroundUnlockCompletionRespectsOriginalDeadline() throws Exception {
    vault.create(password);
    vault.lock();
    ActivityController<MainActivity> c = activity();
    CountDownLatch gate = new CountDownLatch(1);
    app.worker.submit(
        () -> {
          try {
            gate.await(5, TimeUnit.SECONDS);
          } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
          }
        });
    EditText field =
        (EditText)
            VaultAndroidTest.findDescription(
                c.get().findViewById(android.R.id.content), "Master password");
    field.setText(new String(password));
    VaultAndroidTest.findText(c.get().findViewById(android.R.id.content), "Unlock vault")
        .performClick();
    c.pause();
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(31));
    gate.countDown();
    drain();
    assertFalse(vault.unlocked());
    c.stop().destroy();
  }

  @Test
  public void lockClearsEveryLiveActivity() throws Exception {
    vault.create(password);
    ActivityController<MainActivity> first = activity();
    first.pause();
    ActivityController<MainActivity> second = activity();
    app.lock();
    assertTrue(VaultAndroidTest.contains(first.get(), "Unlock vault"));
    assertTrue(VaultAndroidTest.contains(second.get(), "Unlock vault"));
    assertFalse(vault.unlocked());
    finish(second);
    first.stop().destroy();
  }

  @Test
  public void oldClipboardTimerCannotClearANewerCopyOrOtherAppText() throws Exception {
    ClipboardManager cm = (ClipboardManager) app.getSystemService(Context.CLIPBOARD_SERVICE);
    app.clipboard.copy("first", 30);
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(20));
    app.clipboard.copy("second", 30);
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(11));
    assertEquals("second", cm.getPrimaryClip().getItemAt(0).getText().toString());
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(19));
    assertNull(cm.getPrimaryClip());
    app.clipboard.copy("secret", 30);
    cm.setPrimaryClip(ClipData.newPlainText("Other app", "keep this"));
    app.lock();
    assertEquals("keep this", cm.getPrimaryClip().getItemAt(0).getText().toString());
  }

  @Test
  public void csvKeepsNotesAndAuthenticatorVariantsAndCountsInternalDuplicates() throws Exception {
    vault.create(password);
    JSONArray variants =
        CsvImport.parse(
            "name,url,username,password,notes,login_totp\n"
                + "Same,https://example.test,u,p,one,\n"
                + "Same,https://example.test,u,p,two,\n"
                + "Same,https://example.test,u,p,two,\n"
                + "Same,https://example.test,u,p,two,GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ\n");
    assertEquals(3, vault.importCount(variants));
    assertEquals(3, vault.importEntries(variants));
    assertEquals(3, vault.activeCount());
    assertEquals(0, vault.importCount(variants));
    assertEquals(0, vault.importEntries(variants));
  }

  @Test
  public void templateChangesPreserveRecoveryCodesAndCustomDraft() throws Exception {
    vault.create(password);
    ActivityController<MainActivity> c = activity();
    JSONObject draft =
        entry("draft")
            .put("type", "Recovery codes")
            .put(
                "codes",
                new JSONArray().put(new JSONObject().put("value", "used-code").put("used", true)));
    VaultAndroidTest.invoke(
        c.get(), "edit", new Class[] {JSONObject.class, boolean.class}, draft, false);
    EditText codes =
        (EditText)
            VaultAndroidTest.findDescription(
                c.get().findViewById(android.R.id.content), "Recovery codes — one per line");
    codes.setText("used-code\nnew-code");
    EditText custom =
        (EditText)
            VaultAndroidTest.findDescription(
                c.get().findViewById(android.R.id.content),
                "Custom fields — Label: value, one per line");
    custom.setText("PIN: 2468  ");
    VaultAndroidTest.findText(c.get().findViewById(android.R.id.content), "Recovery codes  ▾")
        .performClick();
    selectOption(0);
    VaultAndroidTest.findText(c.get().findViewById(android.R.id.content), "Login  ▾")
        .performClick();
    selectOption(1);
    assertTrue(VaultAndroidTest.contains(c.get(), "new-code"));
    assertTrue(VaultAndroidTest.contains(c.get(), "PIN: 2468  "));
    VaultAndroidTest.findText(c.get().findViewById(android.R.id.content), "Save securely")
        .performClick();
    drain();
    JSONObject saved = vault.find("draft");
    assertEquals(2, saved.getJSONArray("codes").length());
    assertTrue(saved.getJSONArray("codes").getJSONObject(0).getBoolean("used"));
    assertEquals("2468  ", saved.getJSONArray("custom").getJSONObject(0).getString("value"));
    finish(c);
  }

  void selectOption(int i) {
    AlertDialog dialog = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
    ListView list = dialog.getListView();
    list.performItemClick(list.getChildAt(i), i, list.getAdapter().getItemId(i));
  }

  @Test
  public void opensVaultEncryptedByOriginal100Code() throws Exception {
    byte[] bytes;
    try (InputStream in = getClass().getResourceAsStream("/legacy-v1.pvault")) {
      bytes = VaultStore.readBounded(in, Crypto.MAX_BYTES);
    }
    char[] legacyPassword = "Legacy fixture only, never a real vault!".toCharArray();
    vault.restore(bytes, legacyPassword);
    assertEquals("LegacyFictional!123", vault.find("legacy-v1").getString("password"));
    assertTrue(vault.find("legacy-v1").getBoolean("favorite"));
    vault.lock();
    vault.unlock(legacyPassword);
    assertEquals(1, vault.activeCount());
    Crypto.wipe(legacyPassword);
  }

  @Test
  public void pausingDuringOpeningDoesNotLeaveTheOpeningScreenStuck() {
    ActivityController<MainActivity> c = Robolectric.buildActivity(MainActivity.class);
    c.get().setTheme(android.R.style.Theme_Material_NoActionBar);
    c.create().start().resume().visible();
    c.pause();
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600));
    c.resume();
    assertTrue(VaultAndroidTest.contains(c.get(), "Create my vault"));
    finish(c);
  }

  static class Node extends AssistStructure.ViewNode {
    String domain, scheme;
    String[] hints;
    int input;
    List<AssistStructure.ViewNode> children = new ArrayList<>();
    AutofillId id = new AutofillId(123);

    Node(String domain, String scheme, String... hints) {
      this.domain = domain;
      this.scheme = scheme;
      this.hints = hints;
    }

    Node child(Node c) {
      children.add(c);
      return this;
    }

    @Override
    public String getWebDomain() {
      return domain;
    }

    @Override
    public String getWebScheme() {
      return scheme;
    }

    @Override
    public String[] getAutofillHints() {
      return hints;
    }

    @Override
    public AutofillId getAutofillId() {
      return id;
    }

    @Override
    public int getInputType() {
      return input;
    }

    @Override
    public int getChildCount() {
      return children.size();
    }

    @Override
    public AssistStructure.ViewNode getChildAt(int i) {
      return children.get(i);
    }
  }

  @Test
  public void autofillBindsFieldsToTheirOwnHttpsAncestor() {
    Node good =
        new Node("example.test", "https")
            .child(new Node(null, null, "username"))
            .child(new Node(null, null, "password"));
    assertNotNull(PassAutofillService.fieldsForNodes("com.android.chrome", Arrays.asList(good)));
    Node unrelated =
        new Node(null, null)
            .child(new Node("example.test", "https"))
            .child(new Node(null, null, "password"));
    assertNull(PassAutofillService.fieldsForNodes("com.android.chrome", Arrays.asList(unrelated)));
    Node http = new Node("example.test", "http").child(new Node(null, null, "password"));
    assertNull(PassAutofillService.fieldsForNodes("com.android.chrome", Arrays.asList(http)));
    Node missingScheme = new Node("example.test", null).child(new Node(null, null, "password"));
    assertNull(
        PassAutofillService.fieldsForNodes("com.android.chrome", Arrays.asList(missingScheme)));
    Node crossed =
        new Node("example.test", "https")
            .child(new Node("evil.test", "https", "username"))
            .child(new Node(null, null, "password"));
    assertNull(PassAutofillService.fieldsForNodes("com.android.chrome", Arrays.asList(crossed)));
    Node nativeVisible = new Node(null, null);
    nativeVisible.input = 0x91;
    assertNotNull(
        PassAutofillService.fieldsForNodes("example.native.app", Arrays.asList(nativeVisible)));
  }
}
