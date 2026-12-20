// SPDX-License-Identifier: GPL-3.0-only
// PassVault – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package com.jonjackson.passvault;

import android.app.*;
import android.content.*;
import android.content.res.Configuration;
import android.graphics.*;
import android.graphics.drawable.*;
import android.hardware.biometrics.*;
import android.net.Uri;
import android.os.*;
import android.provider.*;
import android.text.*;
import android.text.method.PasswordTransformationMethod;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.text.DateFormat;
import java.util.*;
import java.util.concurrent.Callable;
import javax.crypto.Cipher;
import org.json.*;

public final class MainActivity extends Activity {
  private VaultApp app;
  private VaultStore vault;
  private LinearLayout root, body, nav;
  private ScrollView scroll;
  private LinearLayout listing;
  private int bg, panel, ink, muted, line, accent;
  private String tab = "Vault", filter = "All", query = "", page = "home", detailId = "";
  private final ArrayList<Dialog> dialogs = new ArrayList<>();
  private CancellationSignal biometricCancel;
  private boolean busy = false, external = false, recoverySession = false, resumed = false;
  private String fillToken;
  private PassAutofillService.Target fillTarget;
  private byte[] pendingRestore;
  private char[] restorePassword;
  private Dialog restoreConfirm;
  private EditText qrDestination;
  private final Handler handler = new Handler(Looper.getMainLooper());
  private long lastBack, screenEpoch;
  private boolean pausedOnce, refreshOnResume;
  private Runnable editBack;
  static final String VERSION = "1.0.4";
  static final String SITE = "https://torusapps.com/passvault/";
  static final String HUB = "https://torusapps.com/";
  static final String PRIVACY = "https://torusapps.com/privacy/";
  static final String EMAIL = "hello@torusapps.com";
  static final String SOURCE = "https://github.com/CustomGPTer/passvault";
  private final String[] types = {
    "Login", "Recovery codes", "Secure note", "Payment card", "Wi-Fi", "Software licence"
  };

  private interface Done<T> {
    void accept(T value) throws Exception;
  }

  private interface Action {
    void run() throws Exception;
  }

  @Override
  public void onCreate(Bundle state) {
    super.onCreate(state);
    app = (VaultApp) getApplication();
    vault = app.vault;
    getWindow().setDecorFitsSystemWindows(false);
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    if (Build.VERSION.SDK_INT >= 31) getWindow().setHideOverlayWindows(true);
    fillToken = getIntent().getStringExtra("fill_token");
    if (fillToken != null) {
      fillTarget = PassAutofillService.REQUESTS.get(fillToken);
      if (fillTarget == null || SystemClock.elapsedRealtime() - fillTarget.created > 180000) {
        finish();
        return;
      }
    }
    if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(false);
    applyTheme();
    showOpening();
  }

  @Override
  protected void onResume() {
    super.onResume();
    resumed = true;
    app.observe(
        this,
        () -> {
          if (biometricCancel != null) biometricCancel.cancel();
          handler.removeCallbacksAndMessages(null);
          dismissDialogs();
          pendingRestore = null;
          Crypto.wipe(restorePassword);
          restorePassword = null;
          clearOwnedClip();
          showUnlock();
        });
    app.foreground(this);
    if (root != null) root.setAlpha(1f);
    if (!page.equals("opening") && !vault.unlocked()) {
      if (app.device.has(false) && fillTarget == null) openConvenience();
      else showUnlock();
    } else if (pausedOnce && vault.unlocked() && !external && page.equals("detail"))
      detail(detailId);
    else if (vault.unlocked()) applyTheme();
    if (refreshOnResume && !busy) {
      refreshOnResume = false;
      if (vault.unlocked()) afterUnlock();
      else showUnlock();
    }
    pausedOnce = false;
    app.clipboard.clearIfExpired();
  }

  @Override
  protected void onPause() {
    resumed = false;
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    if (root != null) root.setAlpha(0f);
    pausedOnce = true;
    super.onPause();
    if (external) app.pickerOpened();
    app.background(this);
  }

  @Override
  protected void onStop() {
    super.onStop();
    if (!external) {
      dismissDialogs();
    }
  }

  @Override
  protected void onDestroy() {
    if (biometricCancel != null) biometricCancel.cancel();
    dismissDialogs();
    if (isFinishing() && fillToken != null) PassAutofillService.REQUESTS.remove(fillToken);
    Crypto.wipe(restorePassword);
    app.forget(this);
    handler.removeCallbacksAndMessages(null);
    super.onDestroy();
  }

  @Override
  public void onConfigurationChanged(Configuration c) {
    super.onConfigurationChanged(c);
  }

  private int d(float x) {
    return (int) (getResources().getDisplayMetrics().density * x + .5f);
  }

  private void applyTheme() {
    String t = vault.unlocked() ? vault.settings().optString("theme", "Midnight") : "Midnight";
    boolean light = t.equals("Light");
    bg = Color.parseColor(light ? "#F3F7F8" : t.equals("AMOLED") ? "#000000" : "#0B1220");
    panel = Color.parseColor(light ? "#FFFFFF" : t.equals("AMOLED") ? "#111315" : "#141F30");
    ink = Color.parseColor(light ? "#13243A" : "#EDF4FC");
    muted = Color.parseColor(light ? "#5B6B80" : "#93A6BE");
    line = Color.parseColor(light ? "#DCE5EB" : "#27374B");
    accent = Color.parseColor(light ? "#007F70" : "#54E3C0");
    getWindow().setStatusBarColor(bg);
    getWindow().setNavigationBarColor(bg);
    getWindow()
        .getDecorView()
        .setSystemUiVisibility(
            light
                ? View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
                : 0);
    if (vault.unlocked() && vault.settings().optBoolean("screenshots"))
      getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
    else getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
  }

  private android.graphics.drawable.GradientDrawable shape(int color, int radius) {
    GradientDrawable g = new GradientDrawable();
    g.setColor(color);
    g.setCornerRadius(d(radius));
    return g;
  }

  private Drawable outline(int color, int radius) {
    GradientDrawable g = shape(color, radius);
    g.setStroke(d(1), line);
    return g;
  }

  private TextView text(String s, int size, int color, boolean bold) {
    TextView t = new TextView(this);
    t.setText(s);
    float scale = vault.unlocked() ? vault.settings().optInt("text", 100) / 100f : 1f;
    t.setTextSize(size * scale);
    t.setTextColor(color);
    t.setFontFeatureSettings("kern");
    t.setTypeface(
        Typeface.create(
            bold ? "sans-serif-medium" : "sans-serif", bold ? Typeface.NORMAL : Typeface.NORMAL));
    t.setLineSpacing(d(2), 1);
    t.setIncludeFontPadding(false);
    return t;
  }

  private LinearLayout column() {
    LinearLayout l = new LinearLayout(this);
    l.setOrientation(1);
    return l;
  }

  private LinearLayout row() {
    LinearLayout l = new LinearLayout(this);
    l.setGravity(Gravity.CENTER_VERTICAL);
    return l;
  }

  private void gap(LinearLayout l, int n) {
    View v = new View(this);
    l.addView(v, new LinearLayout.LayoutParams(1, d(n)));
  }

  private void add(LinearLayout l, View v, int margin) {
    LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
    p.bottomMargin = d(margin);
    l.addView(v, p);
  }

  private void flex(LinearLayout l, View v) {
    l.addView(v, new LinearLayout.LayoutParams(0, -2, 1));
  }

  private void ripple(View v, int color) {
    v.setBackground(
        new RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x2254E3C0), shape(color, 16), null));
  }

  private void tap(View v, Runnable r) {
    v.setFilterTouchesWhenObscured(true);
    v.setOnClickListener(
        w -> {
          if (vault.unlocked() && vault.settings().optBoolean("haptics", true))
            w.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
          r.run();
        });
  }

  private TextView button(String label, boolean primary, Runnable action) {
    TextView b = text(label, 15, primary ? bg : accent, true);
    b.setGravity(Gravity.CENTER);
    b.setPadding(d(18), d(16), d(18), d(16));
    ripple(b, primary ? accent : panel);
    b.setMinHeight(d(52));
    b.setFocusable(true);
    b.setContentDescription(label);
    tap(b, action);
    return b;
  }

  private View iconButton(String name, String description, Runnable action) {
    FrameLayout box = new FrameLayout(this);
    box.setMinimumWidth(d(48));
    box.setMinimumHeight(d(48));
    MarkView m = new MarkView(this, name, accent);
    FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(d(24), d(24), Gravity.CENTER);
    box.addView(m, p);
    box.setContentDescription(description);
    box.setFocusable(true);
    tap(box, action);
    ripple(box, panel);
    return box;
  }

  private void base(String newPage, boolean bottom) {
    page = newPage;
    screenEpoch++;
    applyTheme();
    root = column();
    root.setBackgroundColor(bg);
    root.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
    root.setFilterTouchesWhenObscured(true);
    root.setOnApplyWindowInsetsListener(
        (v, insets) -> {
          android.graphics.Insets a =
              insets.getInsets(
                  WindowInsets.Type.systemBars()
                      | WindowInsets.Type.ime()
                      | WindowInsets.Type.displayCutout());
          if (bottom && nav != null) {
            v.setPadding(a.left, a.top, a.right, 0);
            nav.setPadding(d(4), d(8), d(4), d(10) + a.bottom);
          } else v.setPadding(a.left, a.top, a.right, a.bottom);
          return insets;
        });
    scroll = new ScrollView(this);
    scroll.setFillViewport(true);
    scroll.setClipToPadding(false);
    body = column();
    body.setPadding(d(22), d(18), d(22), d(24));
    scroll.addView(body, new ScrollView.LayoutParams(-1, -2));
    root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
    nav = null;
    if (bottom) getWindow().setNavigationBarColor(panel);
    if (bottom) {
      // Full-width bar docked flat to the bottom edge: icon over label, a pill behind the
      // selected tab's icon.
      View divider = new View(this);
      divider.setBackgroundColor(line);
      root.addView(divider, new LinearLayout.LayoutParams(-1, Math.max(1, d(1) / 2 + 1)));
      nav = row();
      nav.setPadding(d(4), d(8), d(4), d(10));
      nav.setBackgroundColor(panel);
      String[] names = {"Vault", "Favourites", "Generator", "Settings"},
          icons = {"vault", "star", "key", "settings"};
      for (int i = 0; i < names.length; i++) {
        final String n = names[i];
        boolean selected = tab.equals(n);
        LinearLayout b = column();
        b.setGravity(Gravity.CENTER_HORIZONTAL);
        b.setPadding(d(2), d(2), d(2), d(2));
        FrameLayout pill = new FrameLayout(this);
        if (selected)
          pill.setBackground(shape((accent & 0x00FFFFFF) | 0x33000000, 16));
        MarkView mark = new MarkView(this, icons[i], selected ? accent : muted);
        pill.addView(mark, new FrameLayout.LayoutParams(d(22), d(22), Gravity.CENTER));
        b.addView(pill, new LinearLayout.LayoutParams(d(60), d(32)));
        gap(b, 5);
        TextView label = text(n, 11, selected ? ink : muted, selected);
        label.setGravity(Gravity.CENTER);
        label.setSingleLine(true);
        b.addView(label, new LinearLayout.LayoutParams(-1, -2));
        b.setContentDescription(n + (selected ? ", selected" : ""));
        b.setFocusable(true);
        b.setBackground(
            new RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x2254E3C0), null, shape(panel, 16)));
        nav.addView(b, new LinearLayout.LayoutParams(0, -2, 1));
        tap(
            b,
            () -> {
              tab = n;
              filter = "All";
              query = "";
              home();
            });
      }
      root.addView(nav);
    }
    setContentView(root);
    root.requestApplyInsets();
    if (vault.unlocked() && motion()) {
      body.setAlpha(0);
      body.setTranslationY(d(8));
      body.animate().alpha(1).translationY(0).setDuration(180).start();
    }
  }

  private boolean motion() {
    return (!vault.unlocked() || vault.settings().optBoolean("motion", true))
        && android.animation.ValueAnimator.areAnimatorsEnabled();
  }

  private void brand(LinearLayout into, int size) {
    LinearLayout r = row();
    MarkView mark = new MarkView(this, "shield", accent);
    r.addView(mark, new LinearLayout.LayoutParams(d(size), d(size)));
    TextView name = text("PassVault", size > 40 ? 32 : 23, ink, true);
    LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
    p.leftMargin = d(12);
    r.addView(name, p);
    add(into, r, 10);
  }

  private void title(String heading, String subtitle, Runnable back) {
    LinearLayout r = row();
    if (back != null) {
      View b = iconButton("back", "Back", back);
      r.addView(b, new LinearLayout.LayoutParams(d(44), d(44)));
    }
    flex(r, text(heading, 28, ink, true));
    add(body, r, 10);
    if (subtitle != null && !subtitle.isEmpty()) add(body, text(subtitle, 14, muted, false), 22);
  }

  private LinearLayout card() {
    LinearLayout c = column();
    c.setPadding(d(18), d(18), d(18), d(18));
    c.setBackground(outline(panel, 20));
    return c;
  }

  private void note(String title, String subtitle) {
    LinearLayout c = card();
    add(c, text(title, 15, accent, true), 7);
    c.addView(text(subtitle, 13, muted, false));
    add(body, c, 16);
  }

  private EditText field(
      LinearLayout l, String label, String value, boolean secret, boolean multiline) {
    add(l, text(label, 12, muted, true), 7);
    EditText e = new EditText(this);
    e.setTextSize(16);
    e.setTextColor(ink);
    e.setHintTextColor(muted);
    e.setPadding(d(14), d(13), d(14), d(13));
    e.setBackground(outline(panel, 12));
    e.setText(value);
    e.setHint(label);
    e.setMinHeight(d(50));
    e.setSingleLine(!multiline);
    e.setInputType(
        multiline
            ? android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
            : android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
    if (secret) {
      e.setInputType(
          android.text.InputType.TYPE_CLASS_TEXT
              | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
      e.setTypeface(Typeface.MONOSPACE);
    }
    if (label.toLowerCase(Locale.ROOT).contains("username") || label.equals("Master password"))
      if (!secret)
        e.setInputType(
            android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
    e.setImeOptions(
        EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            | (multiline ? EditorInfo.IME_ACTION_NONE : EditorInfo.IME_ACTION_NEXT));
    e.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
    e.setFilterTouchesWhenObscured(true);
    e.setSaveEnabled(false);
    e.setContentDescription(label);
    if (multiline) e.setMinLines(3);
    add(l, e, 16);
    return e;
  }

  private void hideKeyboard() {
    ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE))
        .hideSoftInputFromWindow(root.getWindowToken(), 0);
    root.clearFocus();
  }

  private void toast(String message) {
    Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
  }

  private void error(String message) {
    alert("PassVault", message, null);
  }

  private AlertDialog alert(String heading, String message, Runnable ok) {
    AlertDialog a =
        new AlertDialog.Builder(this)
            .setTitle(heading)
            .setMessage(message)
            .setPositiveButton(
                "OK",
                (v, w) -> {
                  if (ok != null) ok.run();
                })
            .create();
    showDialog(a);
    return a;
  }

  private void confirm(String heading, String message, String label, Runnable yes) {
    AlertDialog a =
        new AlertDialog.Builder(this)
            .setTitle(heading)
            .setMessage(message)
            .setNegativeButton("Cancel", null)
            .setPositiveButton(label, (v, w) -> yes.run())
            .create();
    showDialog(a);
  }

  private void showDialog(Dialog dialog) {
    dialogs.add(dialog);
    dialog.setOnDismissListener(
        v -> {
          dialogs.remove(dialog);
          if (dialog == restoreConfirm) {
            Crypto.wipe(restorePassword);
            restorePassword = null;
            pendingRestore = null;
            restoreConfirm = null;
          }
        });
    dialog.show();
    if (dialog.getWindow() != null)
      dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    for (int id : new int[] {android.R.id.button1, android.R.id.button2, android.R.id.button3}) {
      View b = dialog.findViewById(id);
      if (b != null) b.setFilterTouchesWhenObscured(true);
    }
  }

  private void dismissDialogs() {
    for (Dialog x : new ArrayList<>(dialogs)) if (x.isShowing()) x.dismiss();
    dialogs.clear();
  }

  private <T> void work(String message, Callable<T> task, Done<T> done) {
    if (busy) return;
    busy = true;
    long epoch = app.lockEpoch.get();
    hideKeyboard();
    ProgressDialog wait = new ProgressDialog(this);
    wait.setMessage(message);
    wait.setCancelable(false);
    showDialog(wait);
    app.worker.execute(
        () -> {
          try {
            if (epoch != app.lockEpoch.get())
              throw new java.util.concurrent.CancellationException();
            T result = task.call();
            if (epoch != app.lockEpoch.get()) {
              vault.lock();
              Crypto.wipe(restorePassword);
              restorePassword = null;
            }
            app.main.post(
                () -> {
                  busy = false;
                  wait.dismiss();
                  if (epoch != app.lockEpoch.get()) {
                    Crypto.wipe(restorePassword);
                    restorePassword = null;
                    return;
                  }
                  if (isFinishing() || isDestroyed()) {
                    Crypto.wipe(restorePassword);
                    restorePassword = null;
                    app.background(this);
                    return;
                  }
                  if (!resumed) {
                    Crypto.wipe(restorePassword);
                    restorePassword = null;
                    refreshOnResume = true;
                    app.background(this);
                    return;
                  }
                  try {
                    done.accept(result);
                  } catch (Exception e) {
                    error(
                        "The operation could not be completed. Check your details and available"
                            + " storage, then try again.");
                  }
                });
          } catch (Exception e) {
            app.main.post(
                () -> {
                  busy = false;
                  wait.dismiss();
                  if (epoch != app.lockEpoch.get() || isFinishing() || isDestroyed()) return;
                  if (!resumed) {
                    refreshOnResume = true;
                    return;
                  }
                  if (vault.unlocked() && !page.equals("edit")) home();
                  if (page.equals("opening")) {
                    app.device.clear(false);
                    showUnlock();
                  }
                  if (page.equals("unlock") || page.equals("recover")) app.failed();
                  error(
                      page.equals("unlock") || page.equals("recover")
                          ? "Could not unlock. Check your password or recovery key."
                          : "The operation could not be completed. Check the file, available"
                              + " storage and your details, then try again.");
                });
          }
        });
  }

  private void saveThen(Runnable done) {
    work(
        "Encrypting changes…",
        () -> {
          vault.save();
          return true;
        },
        x -> done.run());
  }

  private void showOpening() {
    page = "opening";
    base("opening", false);
    body.setGravity(Gravity.CENTER);
    MarkView m = new MarkView(this, "shield", accent);
    body.addView(m, new LinearLayout.LayoutParams(d(112), d(112)));
    gap(body, 28);
    body.addView(text("PassVault", 40, ink, true));
    gap(body, 10);
    body.addView(text("Privacy by design", 15, accent, false));
    gap(body, 40);
    body.addView(text("Your passwords. Your device. Your control.", 13, muted, false));
    if (motion()) {
      m.setAlpha(0);
      m.setScaleX(.85f);
      m.setScaleY(.85f);
      m.animate().alpha(1).scaleX(1).scaleY(1).setDuration(350).start();
    }
    handler.postDelayed(
        () -> {
          if (isFinishing() || isDestroyed()) return;
          if (!resumed) {
            refreshOnResume = true;
            return;
          }
          if (fillTarget != null) showUnlock();
          else if (vault.unlocked()) home();
          else if (app.device.has(false))
            work(
                "Opening your vault…",
                () -> {
                  Cipher c = app.device.decryptCipher(false);
                  byte[] k = app.device.decrypt(false, c);
                  try {
                    vault.unlockDevice(k, app.device.id(false));
                    return true;
                  } finally {
                    Crypto.wipe(k);
                  }
                },
                x -> home());
          else showUnlock();
        },
        motion() ? 420 : 0);
  }

  private void openConvenience() {
    showUnlock();
    work(
        "Opening your vault…",
        () -> {
          try {
            Cipher c = app.device.decryptCipher(false);
            byte[] k = app.device.decrypt(false, c);
            try {
              vault.unlockDevice(k, app.device.id(false));
              return true;
            } finally {
              Crypto.wipe(k);
            }
          } catch (Exception e) {
            app.device.clear(false);
            throw e;
          }
        },
        x -> home());
  }

  private void showUnlock() {
    dismissDialogs();
    base("unlock", false);
    brand(body, 48);
    add(body, text("PRIVACY BY DESIGN", 11, accent, true), 28);
    gap(body, 24);
    boolean first = !vault.exists();
    add(
        body,
        text(
            first ? "A safer place for\nyour digital life." : "Welcome back.\nYour vault awaits.",
            34,
            ink,
            true),
        15);
    add(
        body,
        text(
            first
                ? "An encrypted home for your passwords, recovery codes and private notes."
                    + " Everything stays on your device."
                : "Unlock your private space. PassVault never connects to the internet.",
            15,
            muted,
            false),
        26);
    LinearLayout form = card();
    EditText password =
        field(form, first ? "Create a master password" : "Master password", "", true, false);
    EditText repeat = first ? field(form, "Confirm master password", "", true, false) : null;
    if (first)
      add(
          form,
          text(
              "Use a unique passphrase of at least 14 characters. Keep it safe: there is no online"
                  + " password reset.",
              12,
              muted,
              false),
          14);
    form.addView(
        button(
            first ? "Create my vault" : "Unlock vault",
            true,
            () -> {
              if (SystemClock.elapsedRealtime() < app.failUntil) {
                toast("Please wait before trying again");
                return;
              }
              char[] p = password.getText().toString().toCharArray();
              if (first
                  && (p.length < 14
                      || !Arrays.equals(p, repeat.getText().toString().toCharArray()))) {
                Crypto.wipe(p);
                error("Use at least 14 characters and make sure both entries match.");
                return;
              }
              password.setText("");
              if (repeat != null) repeat.setText("");
              work(
                  first ? "Creating your encrypted vault…" : "Unlocking securely…",
                  () -> {
                    try {
                      if (first) vault.create(p);
                      else vault.unlock(p);
                      return true;
                    } finally {
                      Crypto.wipe(p);
                    }
                  },
                  x -> {
                    app.authenticated();
                    if (first) onboarding();
                    else afterUnlock();
                  });
            }));
    add(body, form, 16);
    if (!first && app.device.has(true))
      add(body, button("Unlock with biometrics", false, () -> biometric(false)), 12);
    if (!first) add(body, button("Use recovery key", false, this::recoveryUnlock), 10);
    if (first)
      add(body, button("Restore encrypted backup", false, () -> openDocument(102, "*/*")), 10);
    else add(body, button("Restore a backup", false, () -> openDocument(102, "*/*")), 10);
    gap(body, 18);
    note(
        "Offline. Always.",
        "No account. No internet permission. No trackers. Your master password protects the"
            + " encrypted vault and its backups.");
  }

  private void afterUnlock() {
    recoverySession = false;
    applyTheme();
    if (fillTarget != null) fillPicker();
    else home();
  }

  private void onboarding() {
    home();
    confirm(
        "Your offline recovery kit",
        "Create a recovery key to regain access if you forget your master password. Keep it outside"
            + " PassVault, separate from your vault backup. Anyone with both can unlock it.",
        "Create recovery kit",
        this::makeRecovery);
  }

  private void recoveryUnlock() {
    base("recover", false);
    title(
        "Recover your vault",
        "Enter the recovery key you previously saved outside PassVault.",
        this::showUnlock);
    EditText key = field(body, "Recovery key", "", true, true);
    add(
        body,
        button(
            "Unlock with recovery key",
            true,
            () -> {
              String code = key.getText().toString();
              key.setText("");
              work(
                  "Recovering your vault…",
                  () -> {
                    vault.unlockRecovery(code);
                    return true;
                  },
                  v -> {
                    app.authenticated();
                    recoverySession = true;
                    changeMaster(true);
                  });
            }),
        15);
  }

  private void biometric(boolean enable) {
    try {
      if (((BiometricManager) getSystemService(BIOMETRIC_SERVICE))
              .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG)
          != BiometricManager.BIOMETRIC_SUCCESS) {
        error("Set up a supported strong biometric in your phone settings first.");
        return;
      }
      final long biometricEpoch = app.lockEpoch.get();
      Cipher cipher = enable ? app.device.encryptCipher(true) : app.device.decryptCipher(true);
      biometricCancel = new CancellationSignal();
      new BiometricPrompt.Builder(this)
          .setTitle(enable ? "Enable biometric unlock" : "Unlock PassVault")
          .setSubtitle("Your vault stays on this device")
          .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
          .setNegativeButton("Use password", getMainExecutor(), (a, b) -> {})
          .build()
          .authenticate(
              new BiometricPrompt.CryptoObject(cipher),
              biometricCancel,
              getMainExecutor(),
              new BiometricPrompt.AuthenticationCallback() {
                @Override
                public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result) {
                  if (biometricEpoch != app.lockEpoch.get() || isFinishing() || isDestroyed())
                    return;
                  Cipher authenticated = result.getCryptoObject().getCipher();
                  work(
                      enable ? "Enabling biometric unlock…" : "Unlocking securely…",
                      () -> {
                        try {
                          if (enable) {
                            synchronized (vault) {
                              byte[] key = vault.keyCopy();
                              try {
                                app.device.store(true, authenticated, key, vault.id());
                              } finally {
                                Crypto.wipe(key);
                              }
                              vault.settings().put("biometrics", true);
                              vault.save();
                            }
                          } else {
                            byte[] key = app.device.decrypt(true, authenticated);
                            try {
                              vault.unlockDevice(key, app.device.id(true));
                            } finally {
                              Crypto.wipe(key);
                            }
                          }
                          return true;
                        } catch (Exception e) {
                          app.device.clear(true);
                          throw e;
                        }
                      },
                      value -> {
                        app.authenticated();
                        if (enable) {
                          toast("Biometric unlock enabled");
                          settings();
                        } else afterUnlock();
                      });
                }
              });
    } catch (Exception e) {
      error("Biometric unlock is unavailable. Use your master password.");
    }
  }

  private void home() {
    if (!vault.unlocked()) {
      showUnlock();
      return;
    }
    if (fillTarget != null) {
      fillPicker();
      return;
    }
    dismissDialogs();
    if (tab.equals("Generator")) {
      generator();
      return;
    }
    if (tab.equals("Settings")) {
      settings();
      return;
    }
    base("home", true);
    LinearLayout head = row();
    LinearLayout identity = column();
    brand(identity, 26);
    add(identity, text("PRIVATE BY DESIGN  /  ALWAYS OFFLINE", 9, accent, true), 0);
    flex(head, identity);
    head.addView(
        iconButton("lock", "Lock vault", () -> app.lock()),
        new LinearLayout.LayoutParams(d(44), d(44)));
    TextView menu = text("•••", 22, muted, true);
    menu.setPadding(d(12), d(12), d(4), d(12));
    head.addView(menu);
    tap(menu, this::vaultMenu);
    add(body, head, 25);
    boolean fav = tab.equals("Favourites");
    add(
        body,
        text(fav ? "Your favourites." : "Your digital life.\nUnder lock.", 32, ink, true),
        13);
    if (!fav) {
      LinearLayout hero = card();
      GradientDrawable heroBg =
          new GradientDrawable(
              GradientDrawable.Orientation.TL_BR,
              new int[] {Color.parseColor("#173D43"), Color.parseColor("#152A3D")});
      heroBg.setCornerRadius(d(20));
      hero.setBackground(heroBg);
      LinearLayout h = row();
      LinearLayout words = column();
      add(words, text("YOUR PRIVATE VAULT", 10, Color.parseColor("#8DE6D1"), true), 9);
      add(words, text(vault.activeCount() + " protected items", 23, Color.WHITE, true), 7);
      words.addView(
          text("Encrypted. Stored only on this device.", 12, Color.parseColor("#B4D2D7"), false));
      flex(h, words);
      h.addView(
          new MarkView(this, "shield", Color.parseColor("#66E8C5")),
          new LinearLayout.LayoutParams(d(54), d(54)));
      hero.addView(h);
      add(body, hero, 18);
    }
    LinearLayout quick = row();
    flex(quick, button("＋  Quick add", true, () -> edit(null, false)));
    TextView display = button("View", false, this::displayOptions);
    LinearLayout.LayoutParams vp = new LinearLayout.LayoutParams(d(74), -2);
    vp.leftMargin = d(10);
    quick.addView(display, vp);
    add(body, quick, 18);
    EditText search = new EditText(this);
    search.setSingleLine(true);
    search.setTextSize(15);
    search.setTextColor(ink);
    search.setHintTextColor(muted);
    search.setHint("Search names, usernames, folders or tags");
    search.setPadding(d(16), d(12), d(16), d(12));
    search.setBackground(outline(panel, 14));
    search.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
    search.setImeOptions(
        EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING | EditorInfo.IME_ACTION_SEARCH);
    search.setText(query);
    add(body, search, 17);
    HorizontalScrollView categories = new HorizontalScrollView(this);
    categories.setHorizontalScrollBarEnabled(false);
    LinearLayout chips = row();
    ArrayList<String> cats =
        new ArrayList<>(
            Arrays.asList(
                "All", "Logins", "Recovery codes", "Notes", "Cards", "Wi-Fi", "Licences"));
    for (String x : cats) {
      TextView c = text(x, 12, filter.equals(x) ? bg : muted, true);
      c.setPadding(d(15), d(10), d(15), d(10));
      c.setBackground(shape(filter.equals(x) ? accent : panel, 20));
      LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
      p.rightMargin = d(8);
      chips.addView(c, p);
      tap(
          c,
          () -> {
            filter = x;
            home();
          });
    }
    categories.addView(chips);
    add(body, categories, 21);
    LinearLayout sub = row();
    flex(sub, text(fav ? "FAVOURITES" : "VAULT ITEMS", 11, muted, true));
    TextView sort = text("Sort ↕", 12, accent, true);
    tap(sort, this::sortOptions);
    sub.addView(sort);
    add(body, sub, 13);
    listing = column();
    body.addView(listing);
    renderItems();
    search.addTextChangedListener(
        new TextWatcher() {
          public void beforeTextChanged(CharSequence s, int a, int c, int f) {}

          public void onTextChanged(CharSequence s, int a, int b, int c) {
            query = s.toString();
            renderItems();
          }

          public void afterTextChanged(Editable e) {}
        });
    if (!fav
        && vault.settings().optBoolean("backupReminder", true)
        && vault.activeCount() > 0
        && System.currentTimeMillis() - vault.settings().optLong("lastBackup") > 7 * 86400000L) {
      gap(body, 16);
      LinearLayout backup = card();
      add(backup, text("Keep a recovery copy", 15, accent, true), 6);
      add(backup, text("Save an encrypted backup before you need it.", 12, muted, false), 12);
      backup.addView(button("Back up vault", false, this::backupPage));
      add(body, backup, 0);
    }
    body.setFocusableInTouchMode(true);
    body.requestFocus();
  }

  private ArrayList<JSONObject> active(boolean trash) {
    ArrayList<JSONObject> out = new ArrayList<>();
    JSONArray a = vault.items();
    for (int i = 0; i < a.length(); i++) {
      JSONObject x = a.optJSONObject(i);
      if ((x.optLong("deleted") > 0) == trash) out.add(x);
    }
    return out;
  }

  private void renderItems() {
    if (listing == null || !vault.unlocked()) return;
    listing.removeAllViews();
    ArrayList<JSONObject> all = active(false);
    String q = query.trim().toLowerCase(Locale.ROOT);
    all.removeIf(
        x ->
            (tab.equals("Favourites") && !x.optBoolean("favorite"))
                || !matchesType(x)
                || !((x.optString("title")
                        + " "
                        + x.optString("username")
                        + " "
                        + x.optString("folder")
                        + " "
                        + x.optString("tags"))
                    .toLowerCase(Locale.ROOT)
                    .contains(q)));
    String sort = vault.settings().optString("sort", "Recently updated");
    if (sort.equals("Name A–Z"))
      all.sort(Comparator.comparing(x -> x.optString("title").toLowerCase(Locale.ROOT)));
    else if (sort.equals("Type")) all.sort(Comparator.comparing(x -> x.optString("type")));
    else all.sort((a, b) -> Long.compare(b.optLong("updated"), a.optLong("updated")));
    if (all.isEmpty()) {
      LinearLayout empty = card();
      empty.setGravity(Gravity.CENTER);
      gap(empty, 14);
      empty.addView(
          new MarkView(this, tab.equals("Favourites") ? "star" : "vault", accent),
          new LinearLayout.LayoutParams(d(48), d(48)));
      gap(empty, 18);
      add(
          empty,
          text(
              query.isEmpty()
                  ? (tab.equals("Favourites")
                      ? "Keep the essentials close"
                      : "Your vault starts here")
                  : "No matching items",
              19,
              ink,
              true),
          10);
      add(
          empty,
          text(
              query.isEmpty()
                  ? "Add an item, then tap its star to keep it within easy reach."
                  : "Try another name, folder or tag.",
              13,
              muted,
              false),
          12);
      add(listing, empty, 12);
      return;
    }
    String layout = vault.settings().optString("layout", "Comfortable");
    if (layout.equals("Cards")) {
      for (int i = 0; i < all.size(); i += 2) {
        LinearLayout r = row();
        for (int j = i; j < Math.min(i + 2, all.size()); j++) {
          View c = itemCard(all.get(j), true, false);
          LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -1, 1);
          if (j > i) p.leftMargin = d(10);
          r.addView(c, p);
        }
        if (i + 1 == all.size()) r.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        add(listing, r, 10);
      }
    } else for (JSONObject x : all) add(listing, itemCard(x, false, layout.equals("Compact")), 10);
  }

  private boolean matchesType(JSONObject x) {
    String t = x.optString("type");
    return filter.equals("All")
        || filter.equals("Logins") && t.equals("Login")
        || filter.equals("Recovery codes") && t.equals("Recovery codes")
        || filter.equals("Notes") && t.equals("Secure note")
        || filter.equals("Cards") && t.equals("Payment card")
        || filter.equals("Wi-Fi") && t.equals("Wi-Fi")
        || filter.equals("Licences") && t.equals("Software licence");
  }

  private View itemCard(JSONObject x, boolean grid, boolean compact) {
    LinearLayout c = card();
    c.setPadding(
        d(compact ? 13 : 16), d(compact ? 12 : 17), d(compact ? 13 : 16), d(compact ? 12 : 17));
    LinearLayout r = row();
    String name = x.optString("title", "Untitled");
    TextView badge =
        text(
            name.isEmpty() ? "P" : name.substring(0, 1).toUpperCase(Locale.ROOT), 20, accent, true);
    badge.setGravity(Gravity.CENTER);
    badge.setBackground(shape(bg, 12));
    r.addView(badge, new LinearLayout.LayoutParams(d(42), d(42)));
    LinearLayout content = column();
    String secondary = x.optString("username");
    if (secondary.isEmpty()) secondary = x.optString("type");
    if (x.optString("type").equals("Recovery codes")) {
      JSONArray codes = x.optJSONArray("codes");
      int n = 0;
      if (codes != null)
        for (int i = 0; i < codes.length(); i++)
          if (!codes.optJSONObject(i).optBoolean("used")) n++;
      secondary = n + " codes remaining";
    }
    if (grid) {
      r.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
      if (x.optBoolean("favorite")) r.addView(text("★", 17, accent, false));
      add(c, r, 14);
      add(c, text(name, 17, ink, true), 8);
      add(c, text(secondary, 12, muted, false), 7);
      c.addView(text(x.optString("type"), 10, accent, false));
    } else {
      add(content, text(name, 16, ink, true), compact ? 3 : 6);
      content.addView(text(secondary, 12, muted, false));
      LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1);
      p.leftMargin = d(13);
      r.addView(content, p);
      r.addView(
          text(
              x.optBoolean("favorite") ? "★" : "›",
              18,
              x.optBoolean("favorite") ? accent : muted,
              false));
      c.addView(r);
    }
    c.setFocusable(true);
    c.setContentDescription(
        name + ", " + secondary + (x.optBoolean("favorite") ? ", favourite" : ""));
    tap(c, () -> detail(x.optString("id")));
    return c;
  }

  private void vaultMenu() {
    choose(
        "Vault options",
        new String[] {
          "Display options",
          "Vault health",
          "Folders & tags",
          "Trash",
          "Backup & restore",
          "Lock now"
        },
        i -> {
          switch (i) {
            case 0:
              displayOptions();
              break;
            case 1:
              health();
              break;
            case 2:
              folders();
              break;
            case 3:
              trash();
              break;
            case 4:
              backupPage();
              break;
            default:
              app.lock();
          }
        });
  }

  private void choose(String title, String[] options, java.util.function.IntConsumer action) {
    AlertDialog a =
        new AlertDialog.Builder(this)
            .setTitle(title)
            .setItems(options, (v, w) -> action.accept(w))
            .setNegativeButton("Cancel", null)
            .create();
    showDialog(a);
  }

  private void displayOptions() {
    choose(
        "Vault layout",
        new String[] {"Comfortable list", "Compact list", "Card grid"},
        i -> {
          try {
            vault.settings().put("layout", new String[] {"Comfortable", "Compact", "Cards"}[i]);
            saveThen(this::home);
          } catch (Exception e) {
            error("Could not change layout");
          }
        });
  }

  private void sortOptions() {
    choose(
        "Sort your vault",
        new String[] {"Recently updated", "Name A–Z", "Type"},
        i -> {
          try {
            vault.settings().put("sort", new String[] {"Recently updated", "Name A–Z", "Type"}[i]);
            saveThen(this::home);
          } catch (Exception e) {
            error("Could not change sorting");
          }
        });
  }

  private void detail(String id) {
    if (!vault.unlocked()) {
      showUnlock();
      return;
    }
    JSONObject x = vault.find(id);
    if (x == null) {
      home();
      return;
    }
    detailId = id;
    base("detail", false);
    title(x.optString("title"), x.optString("type"), this::home);
    LinearLayout actions = row();
    flex(
        actions,
        button(
            x.optBoolean("favorite") ? "★  Favourite" : "☆  Favourite",
            false,
            () -> {
              try {
                x.put("favorite", !x.optBoolean("favorite"));
                saveThen(() -> detail(id));
              } catch (Exception e) {
                error("Could not update item");
              }
            }));
    TextView edit = button("Edit", false, () -> edit(x, false));
    LinearLayout.LayoutParams ep = new LinearLayout.LayoutParams(d(90), -2);
    ep.leftMargin = d(10);
    actions.addView(edit, ep);
    add(body, actions, 20);
    if (!x.optString("username").isEmpty()) secretRow("Username", x.optString("username"), false);
    if (!x.optString("password").isEmpty())
      secretRow(
          x.optString("type").equals("Wi-Fi")
              ? "Wi-Fi password"
              : x.optString("type").equals("Software licence") ? "Licence key" : "Password",
          x.optString("password"),
          true);
    if (!x.optString("website").isEmpty()) secretRow("Website", x.optString("website"), false);
    if (x.optString("type").equals("Recovery codes")) {
      JSONArray codes = x.optJSONArray("codes");
      int n = codes == null ? 0 : codes.length();
      for (int i = 0; i < n; i++) {
        final int index = i;
        JSONObject code = codes.optJSONObject(i);
        LinearLayout c = card();
        add(
            c,
            text(
                "CODE " + (i + 1) + (code.optBoolean("used") ? "  ·  USED" : "  ·  AVAILABLE"),
                11,
                code.optBoolean("used") ? muted : accent,
                true),
            12);
        TextView value = text("••••  ••••  ••••", 19, ink, true);
        value.setTypeface(Typeface.MONOSPACE);
        add(c, value, 14);
        LinearLayout r = row();
        flex(
            r,
            button(
                "Reveal",
                false,
                () -> {
                  value.setText(code.optString("value"));
                  handler.postDelayed(() -> value.setText("••••  ••••  ••••"), 15000);
                }));
        flex(r, button("Copy", false, () -> copy(code.optString("value"))));
        c.addView(r);
        gap(c, 9);
        c.addView(
            button(
                code.optBoolean("used") ? "Mark available" : "Mark as used",
                false,
                () -> {
                  try {
                    code.put("used", !code.optBoolean("used"));
                    saveThen(() -> detail(id));
                  } catch (Exception e) {
                    error("Could not update code");
                  }
                }));
        add(body, c, 12);
      }
    }
    if (vault.settings().optBoolean("totp") && !x.optString("totp").isEmpty()) {
      LinearLayout c = card();
      add(c, text("AUTHENTICATOR", 11, accent, true), 10);
      TextView code = text("••• •••", 30, ink, true);
      code.setTypeface(Typeface.MONOSPACE);
      add(c, code, 9);
      TextView clock = text("", 12, muted, false);
      add(c, clock, 13);
      c.addView(
          button(
              "Copy current code",
              false,
              () -> {
                try {
                  copy(
                      Passwords.totp(
                          x.optString("totp"),
                          System.currentTimeMillis() / 1000,
                          x.optInt("totpPeriod", 30),
                          x.optInt("totpDigits", 6),
                          x.optString("totpAlgorithm", "SHA1")));
                } catch (Exception e) {
                  error("Check the authenticator secret");
                }
              }));
      add(body, c, 14);
      long epoch = screenEpoch;
      Runnable tick =
          new Runnable() {
            public void run() {
              if (!vault.unlocked()
                  || screenEpoch != epoch
                  || !page.equals("detail")
                  || !detailId.equals(id)) return;
              try {
                long now = System.currentTimeMillis() / 1000;
                int p = x.optInt("totpPeriod", 30);
                code.setText(
                    Passwords.totp(
                        x.optString("totp"),
                        now,
                        p,
                        x.optInt("totpDigits", 6),
                        x.optString("totpAlgorithm", "SHA1")));
                clock.setText((p - now % p) + " seconds remaining · uses your phone’s clock");
                handler.postDelayed(this, 1000);
              } catch (Exception e) {
                clock.setText("Invalid authenticator secret");
              }
            }
          };
      tick.run();
    }
    if (!x.optString("notes").isEmpty()) {
      LinearLayout c = card();
      add(c, text("PRIVATE NOTES", 11, muted, true), 12);
      c.addView(text(x.optString("notes"), 15, ink, false));
      add(body, c, 14);
    }
    JSONArray custom = x.optJSONArray("custom");
    if (custom != null)
      for (int i = 0; i < custom.length(); i++) {
        JSONObject f = custom.optJSONObject(i);
        secretRow(f.optString("label"), f.optString("value"), true);
      }
    if (!x.optString("folder").isEmpty() || !x.optString("tags").isEmpty())
      note(
          "ORGANISATION",
          x.optString("folder")
              + (x.optString("tags").isEmpty() ? "" : "\n" + x.optString("tags")));
    add(body, text("Updated " + date(x.optLong("updated")), 12, muted, false), 20);
    if (x.optJSONArray("history") != null && x.optJSONArray("history").length() > 0)
      add(body, button("Password history", false, () -> history(x)), 10);
    if (!x.optString("appPackage").isEmpty())
      add(
          body,
          button(
              "Manage linked app",
              false,
              () ->
                  confirm(
                      "Linked app",
                      x.optString("appPackage") + "\n\nRemove this association?",
                      "Remove",
                      () -> {
                        x.remove("appPackage");
                        x.remove("appCertificate");
                        saveThen(() -> detail(id));
                      })),
          10);
    add(body, button("Duplicate item", false, () -> edit(x, true)), 10);
    add(
        body,
        button(
            "Move to trash",
            false,
            () ->
                confirm(
                    "Move to trash?",
                    "You can restore this item during your chosen trash-retention period.",
                    "Move to trash",
                    () ->
                        work(
                            "Encrypting changes…",
                            () -> {
                              vault.remove(id, false);
                              return true;
                            },
                            v -> home()))),
        12);
  }

  private void secretRow(String label, String value, boolean secret) {
    LinearLayout c = card();
    add(c, text(label.toUpperCase(Locale.ROOT), 10, muted, true), 12);
    TextView v = text(secret ? "••••••••••••" : value, secret ? 21 : 16, ink, secret);
    if (secret) v.setTypeface(Typeface.MONOSPACE);
    add(c, v, 14);
    LinearLayout r = row();
    if (secret)
      flex(
          r,
          button(
              "Reveal for 15 seconds",
              false,
              () -> {
                v.setText(value);
                handler.postDelayed(() -> v.setText("••••••••••••"), 15000);
              }));
    flex(r, button("Copy", false, () -> copy(value)));
    c.addView(r);
    add(body, c, 13);
  }

  private void copy(String value) {
    if (!vault.unlocked()) return;
    int seconds = vault.settings().optInt("clipboard", 30);
    app.clipboard.copy(value, seconds);
    toast("Copied · clears after " + seconds + " seconds where Android permits");
  }

  private void clearOwnedClip() {
    app.clipboard.clearOwned();
  }

  private String date(long millis) {
    return DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, Locale.UK)
        .format(new Date(millis));
  }

  private void history(JSONObject x) {
    base("history", false);
    title(
        "Password history",
        "Previous passwords remain encrypted inside your vault.",
        () -> detail(x.optString("id")));
    JSONArray a = x.optJSONArray("history");
    for (int i = a.length() - 1; i >= 0; i--) {
      JSONObject h = a.optJSONObject(i);
      secretRow(date(h.optLong("date")), h.optString("password"), true);
    }
  }

  private void edit(JSONObject original, boolean duplicate) {
    if (!vault.unlocked()) {
      showUnlock();
      return;
    }
    base("edit", false);
    boolean saved = original != null && !duplicate && vault.find(original.optString("id")) != null;
    editBack =
        () -> {
          if (saved) detail(original.optString("id"));
          else home();
        };
    title(
        duplicate ? "Duplicate item" : saved ? "Edit item" : "Quick add",
        "The details you save are encrypted on this device.",
        editBack);
    JSONObject x;
    try {
      x = original == null ? new JSONObject() : new JSONObject(original.toString());
      if (duplicate) {
        x.put("id", UUID.randomUUID().toString())
            .put("title", x.optString("title") + " copy")
            .put("history", new JSONArray())
            .put("favorite", false);
        x.remove("appPackage");
        x.remove("appCertificate");
      }
    } catch (Exception e) {
      error("Cannot edit this item");
      return;
    }
    String[] chosen = {x.optString("type", "Login")};
    TextView typeButton = button(chosen[0] + "  ▾", false, () -> {});
    add(body, typeButton, 20);
    EditText name = field(body, "Name", x.optString("title"), false, false);
    boolean recovery = chosen[0].equals("Recovery codes"), note = chosen[0].equals("Secure note");
    EditText username =
        field(
            body,
            chosen[0].equals("Wi-Fi")
                ? "Network name (SSID)"
                : chosen[0].equals("Payment card") ? "Cardholder" : "Username / email",
            x.optString("username"),
            false,
            false);
    EditText pass = null, codes = null;
    if (recovery) {
      StringBuilder vals = new StringBuilder();
      JSONArray c = x.optJSONArray("codes");
      if (c != null)
        for (int i = 0; i < c.length(); i++) {
          if (i > 0) vals.append('\n');
          vals.append(c.optJSONObject(i).optString("value"));
        }
      codes = field(body, "Recovery codes — one per line", vals.toString(), false, true);
      codes.setInputType(
          android.text.InputType.TYPE_CLASS_TEXT
              | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
              | android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
    } else if (!note) {
      pass =
          field(
              body,
              chosen[0].equals("Payment card")
                  ? "Card number"
                  : chosen[0].equals("Software licence") ? "Licence key" : "Password",
              x.optString("password"),
              true,
              false);
      EditText destination = pass;
      LinearLayout r = row();
      flex(
          r,
          button(
              "Generate strong password",
              false,
              () -> destination.setText(Passwords.generate(20, true, true, true, true, false))));
      flex(
          r,
          button(
              "Show / hide",
              false,
              () ->
                  destination.setTransformationMethod(
                      destination.getTransformationMethod() == null
                          ? PasswordTransformationMethod.getInstance()
                          : null)));
      add(body, r, 16);
    }
    EditText notes = field(body, note ? "Secure note" : "Notes", x.optString("notes"), false, true);
    LinearLayout extras = column();
    extras.setVisibility(View.GONE);
    add(
        body,
        button(
            "More details  ▾",
            false,
            () -> {
              extras.setVisibility(
                  extras.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
            }),
        14);
    body.addView(extras);
    EditText website = field(extras, "Website (https://…)", x.optString("website"), false, false);
    website.setInputType(
        android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
    EditText folder = field(extras, "Folder", x.optString("folder"), false, false);
    EditText tags = field(extras, "Tags (comma separated)", x.optString("tags"), false, false);
    StringBuilder customValue = new StringBuilder();
    JSONArray custom = x.optJSONArray("custom");
    if (custom != null)
      for (int i = 0; i < custom.length(); i++) {
        JSONObject f = custom.optJSONObject(i);
        customValue
            .append(f.optString("label"))
            .append(": ")
            .append(f.optString("value"))
            .append('\n');
      }
    EditText customFields =
        field(
            extras,
            "Custom fields — Label: value, one per line",
            customValue.toString(),
            false,
            true);
    EditText otp = null;
    if (vault.settings().optBoolean("totp", false)) {
      otp =
          field(
              extras,
              "Authenticator secret or otpauth:// address",
              x.optString("totp"),
              true,
              false);
      EditText target = otp;
      add(
          extras,
          button(
              "Read QR code from image",
              false,
              () -> {
                qrDestination = target;
                openDocument(104, "image/*");
              }),
          16);
    }
    CheckBox favourite = check(body, "Add to favourites", x.optBoolean("favorite"));
    EditText passwordField = pass, codeField = codes, otpField = otp;
    tap(
        typeButton,
        () ->
            choose(
                "Entry type",
                types,
                i -> {
                  try {
                    x.put("title", name.getText().toString())
                        .put("username", username.getText().toString())
                        .put("notes", notes.getText().toString())
                        .put("website", website.getText().toString())
                        .put("folder", folder.getText().toString())
                        .put("tags", tags.getText().toString())
                        .put("favorite", favourite.isChecked());
                    if (passwordField != null)
                      x.put("password", passwordField.getText().toString());
                    if (otpField != null) Passwords.applyTotp(x, otpField.getText().toString());
                    if (codeField != null)
                      x.put(
                          "codes",
                          parseCodes(codeField.getText().toString(), x.optJSONArray("codes")));
                    x.put("custom", parseCustom(customFields.getText().toString()));
                    x.put("type", types[i]);
                    edit(x, false);
                  } catch (Exception e) {
                    error("Could not change type");
                  }
                }));
    boolean[] addAnother = {false};
    Runnable save =
        () -> {
          try {
            if (name.getText().toString().trim().isEmpty()) {
              error("Give this item a name");
              return;
            }
            if (!x.has("id")) x.put("id", UUID.randomUUID().toString());
            x.put("title", name.getText().toString().trim())
                .put("type", chosen[0])
                .put("username", username.getText().toString())
                .put("notes", notes.getText().toString())
                .put("website", website.getText().toString().trim())
                .put("folder", folder.getText().toString().trim())
                .put("tags", tags.getText().toString().trim())
                .put("favorite", favourite.isChecked());
            if (passwordField != null) x.put("password", passwordField.getText().toString());
            if (codeField != null)
              x.put("codes", parseCodes(codeField.getText().toString(), x.optJSONArray("codes")));
            x.put("custom", parseCustom(customFields.getText().toString()));
            if (otpField != null) Passwords.applyTotp(x, otpField.getText().toString());
            if (x.toString().length() > 500000) {
              error("This item is too large");
              return;
            }
            work(
                "Encrypting your item…",
                () -> {
                  vault.put(x);
                  return true;
                },
                v -> {
                  toast("Saved securely");
                  if (addAnother[0]) edit(null, false);
                  else detail(x.optString("id"));
                });
          } catch (Exception e) {
            error("Check your authenticator secret and entry details.");
          }
        };
    gap(body, 20);
    add(
        body,
        button(
            "Save securely",
            true,
            () -> {
              addAnother[0] = false;
              save.run();
            }),
        12);
    add(
        body,
        button(
            "Save and add another",
            false,
            () -> {
              addAnother[0] = true;
              save.run();
            }),
        10);
    body.setFocusableInTouchMode(true);
    body.requestFocus();
  }

  private JSONArray parseCodes(String input, JSONArray previous) throws Exception {
    JSONArray out = new JSONArray();
    Set<String> seen = new LinkedHashSet<>();
    for (String line : input.split("\\r?\\n")) {
      String value = line.trim();
      if (value.isEmpty() || !seen.add(value)) continue;
      boolean used = false;
      if (previous != null)
        for (int i = 0; i < previous.length(); i++) {
          JSONObject old = previous.getJSONObject(i);
          if (value.equals(old.optString("value"))) used = old.optBoolean("used");
        }
      out.put(new JSONObject().put("value", value).put("used", used));
    }
    return out;
  }

  private JSONArray parseCustom(String input) throws Exception {
    JSONArray out = new JSONArray();
    for (String line : input.split("\\r?\\n")) {
      if (line.trim().isEmpty()) continue;
      int colon = line.indexOf(':');
      if (colon <= 0) throw new IllegalArgumentException("Use Label: value for each custom field");
      out.put(
          new JSONObject()
              .put("label", line.substring(0, colon).trim())
              .put(
                  "value",
                  line.substring(colon + 1).startsWith(" ")
                      ? line.substring(colon + 2)
                      : line.substring(colon + 1)));
    }
    return out;
  }

  private CheckBox check(LinearLayout into, String label, boolean value) {
    CheckBox c = new CheckBox(this);
    c.setText(label);
    c.setTextColor(ink);
    c.setTextSize(14);
    c.setButtonTintList(android.content.res.ColorStateList.valueOf(accent));
    c.setChecked(value);
    c.setPadding(0, d(5), 0, d(5));
    c.setFilterTouchesWhenObscured(true);
    add(into, c, 10);
    return c;
  }

  private void generator() {
    base("generator", true);
    title(
        "Make it unguessable.",
        "Generate strong passwords and memorable passphrases entirely offline.",
        null);
    LinearLayout c = card();
    EditText generated = field(c, "Generated password", "", false, true);
    generated.setTypeface(Typeface.MONOSPACE);
    EditText length = field(c, "Password length (8–128)", "20", false, false);
    length.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
    CheckBox upper = check(c, "Uppercase letters", true),
        lower = check(c, "Lowercase letters", true),
        digits = check(c, "Numbers", true),
        symbols = check(c, "Symbols", true),
        ambiguous = check(c, "Include ambiguous characters (0 O l I)", false);
    TextView score = text("", 12, accent, true);
    add(c, score, 14);
    Runnable make =
        () -> {
          try {
            String p =
                Passwords.generate(
                    Integer.parseInt(length.getText().toString()),
                    upper.isChecked(),
                    lower.isChecked(),
                    digits.isChecked(),
                    symbols.isChecked(),
                    ambiguous.isChecked());
            generated.setText(p);
            score.setText(
                "Local strength estimate: "
                    + new String[] {"Empty", "Weak", "Fair", "Good", "Strong"}
                        [Passwords.strength(p)]);
          } catch (Exception e) {
            error("Choose a length from 8 to 128 and at least one character group.");
          }
        };
    add(c, button("Generate password", true, make), 12);
    add(c, button("Copy password", false, () -> copy(generated.getText().toString())), 12);
    add(
        c,
        button(
            "Use in a new login",
            false,
            () -> {
              try {
                JSONObject x =
                    new JSONObject()
                        .put("password", generated.getText().toString())
                        .put("type", "Login");
                edit(x, false);
              } catch (Exception e) {
                error("Could not create entry");
              }
            }),
        0);
    add(body, c, 20);
    make.run();
    LinearLayout phrase = card();
    add(phrase, text("MEMORABLE PASSPHRASES", 11, accent, true), 12);
    EditText count = field(phrase, "Words (4–10)", "6", false, false);
    count.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
    TextView passphrase = text("", 19, ink, true);
    add(phrase, passphrase, 16);
    add(
        phrase,
        button(
            "Generate passphrase",
            false,
            () -> {
              try {
                ArrayList<String> words = new ArrayList<>();
                try (BufferedReader r =
                    new BufferedReader(
                        new InputStreamReader(
                            getAssets().open("eff_large_wordlist.txt"), StandardCharsets.UTF_8))) {
                  String s;
                  while ((s = r.readLine()) != null) {
                    String[] parts = s.trim().split("\\s+");
                    if (parts.length == 2) words.add(parts[1]);
                  }
                }
                int n = Integer.parseInt(count.getText().toString());
                passphrase.setText(Passwords.passphrase(words.toArray(new String[0]), n));
              } catch (Exception e) {
                error("Choose 4–10 words");
              }
            }),
        10);
    add(
        phrase,
        button(
            "Copy passphrase",
            false,
            () -> {
              if (passphrase.length() > 0) copy(passphrase.getText().toString());
            }),
        0);
    add(body, phrase, 20);
    note(
        "Choose unique passwords",
        "A local strength estimate cannot tell you whether a password has appeared in an online"
            + " breach. PassVault does not contact breach-checking services.");
  }

  private void settingRow(String heading, String description, Runnable action) {
    LinearLayout c = card();
    add(c, text(heading, 16, ink, true), 7);
    c.addView(text(description, 12, muted, false));
    c.setFocusable(true);
    tap(c, action);
    add(body, c, 10);
  }

  private void settingValue(String key, Object value, Runnable next) {
    try {
      vault.settings().put(key, value);
      saveThen(next);
    } catch (Exception e) {
      error("Could not save this setting");
    }
  }

  private void settings() {
    tab = "Settings";
    base("settings", true);
    title("Make it yours.", "A private vault, configured around you.", null);
    add(body, text("SECURITY", 11, accent, true), 13);
    settingRow(
        "App authentication",
        vault.settings().optBoolean("lock", true)
            ? "On · master password or enabled biometrics"
            : "Off · accessible through your unlocked phone",
        () -> {
          if (vault.settings().optBoolean("lock", true))
            reauth(
                () ->
                    confirm(
                        "Turn off app authentication?",
                        "Anyone using your unlocked phone will be able to open PassVault. The vault"
                            + " remains encrypted, but its key will be available through this"
                            + " device. Screen locking still closes the session.",
                        "Turn off",
                        () ->
                            work(
                                "Protecting the device key…",
                                () -> {
                                  byte[] k = vault.keyCopy();
                                  try {
                                    app.device.store(
                                        false, app.device.encryptCipher(false), k, vault.id());
                                    try {
                                      vault.settings().put("lock", false);
                                      vault.save();
                                    } catch (Exception e) {
                                      app.device.clear(false);
                                      vault.settings().put("lock", true);
                                      throw e;
                                    }
                                    return true;
                                  } finally {
                                    Crypto.wipe(k);
                                  }
                                },
                                v -> settings())));
          else {
            app.device.clear(false);
            settingValue("lock", true, this::settings);
          }
        });
    settingRow(
        "Biometric unlock",
        app.device.has(true)
            ? "Enabled · hardware-backed when supported"
            : "Optional · use your phone’s strong biometrics",
        () -> {
          if (app.device.has(true)) {
            app.device.clear(true);
            settingValue("biometrics", false, this::settings);
          } else reauth(() -> biometric(true));
        });
    settingRow(
        "Lock after leaving",
        vault.settings().optInt("timeout", 30) + " seconds · phone locking always closes the vault",
        () ->
            choose(
                "Background lock timeout",
                new String[] {"Immediately", "15 seconds", "30 seconds", "1 minute", "5 minutes"},
                i -> settingValue("timeout", new int[] {0, 15, 30, 60, 300}[i], this::settings)));
    settingRow(
        "Clipboard expiry",
        vault.settings().optInt("clipboard", 30)
            + " seconds · Android restrictions can affect clearing",
        () ->
            choose(
                "Clear copied secrets after",
                new String[] {"15 seconds", "30 seconds", "60 seconds"},
                i -> settingValue("clipboard", new int[] {15, 30, 60}[i], this::settings)));
    settingRow(
        "Screenshots & screen recordings",
        vault.settings().optBoolean("screenshots")
            ? "Allowed while the vault is unlocked"
            : "Blocked · recent-apps preview is concealed",
        () ->
            reauth(
                () -> {
                  if (vault.settings().optBoolean("screenshots"))
                    settingValue("screenshots", false, this::settings);
                  else
                    confirm(
                        "Allow screenshots?",
                        "Screenshots and screen recordings may capture visible vault details."
                            + " Copies can remain outside PassVault.",
                        "Allow",
                        () -> settingValue("screenshots", true, this::settings));
                }));
    settingRow(
        "Change master password",
        "Creates a new vault key and retires the current recovery key",
        () -> reauth(() -> changeMaster(false)));
    settingRow(
        "Offline recovery kit",
        "Create or replace your separate recovery key",
        () ->
            confirm(
                "Create a new recovery key?",
                "This rotates the vault encryption key and resets device unlock settings. Previous"
                    + " recovery keys will stop working for the current vault. Older backup files"
                    + " keep their original recovery keys.",
                "Continue",
                this::makeRecovery));
    settingRow(
        "Android Autofill",
        "Unlock and explicitly choose a login in compatible apps and browsers",
        () -> {
          try {
            external = true;
            startActivityForResult(
                new Intent(
                    Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE,
                    Uri.parse("package:" + getPackageName())),
                106);
          } catch (Exception e) {
            external = false;
            error(
                "Open your phone settings and choose PassVault as the preferred autofill service.");
          }
        });
    settingRow(
        "Offline authenticator",
        vault.settings().optBoolean("totp")
            ? "Enabled · TOTP codes and QR image import"
            : "Off · enable to store TOTP secrets alongside logins",
        () -> {
          if (vault.settings().optBoolean("totp")) settingValue("totp", false, this::settings);
          else
            confirm(
                "Enable offline authenticator?",
                "Passwords and authenticator secrets will share this vault. This is convenient, but"
                    + " keeping them separately provides greater separation.",
                "Enable",
                () -> settingValue("totp", true, this::settings));
        });
    settingRow(
        "Trusted browsers",
        "Review browser identities approved for website autofill",
        this::trustedBrowsers);
    gap(body, 15);
    add(body, text("APPEARANCE", 11, accent, true), 13);
    settingRow(
        "Theme",
        vault.settings().optString("theme", "Midnight"),
        () ->
            choose(
                "Choose a theme",
                new String[] {"Midnight", "Light", "AMOLED"},
                i ->
                    settingValue(
                        "theme", new String[] {"Midnight", "Light", "AMOLED"}[i], this::settings)));
    settingRow(
        "Vault layout", vault.settings().optString("layout", "Comfortable"), this::displayOptions);
    settingRow(
        "Text size",
        vault.settings().optInt("text", 100) + "% · also follows your phone’s font scaling",
        () ->
            choose(
                "Text size",
                new String[] {"Standard · 100%", "Large · 115%", "Extra large · 130%"},
                i -> settingValue("text", new int[] {100, 115, 130}[i], this::settings)));
    settingRow(
        "Motion",
        vault.settings().optBoolean("motion", true)
            ? "Subtle animations · respects system reduced motion"
            : "Reduced motion",
        () -> settingValue("motion", !vault.settings().optBoolean("motion", true), this::settings));
    settingRow(
        "Haptic feedback",
        vault.settings().optBoolean("haptics", true) ? "On" : "Off",
        () ->
            settingValue("haptics", !vault.settings().optBoolean("haptics", true), this::settings));
    gap(body, 15);
    add(body, text("VAULT & BACKUPS", 11, accent, true), 13);
    settingRow(
        "Backup, restore & import", "Portable encrypted backups and CSV import", this::backupPage);
    settingRow(
        "Backup reminders",
        vault.settings().optBoolean("backupReminder", true)
            ? "On · appears when a backup is due"
            : "Off",
        () ->
            settingValue(
                "backupReminder",
                !vault.settings().optBoolean("backupReminder", true),
                this::settings));
    settingRow(
        "Password history",
        vault.settings().optInt("history", 10) + " previous versions per entry",
        () ->
            choose(
                "Keep previous passwords",
                new String[] {"None", "5 versions", "10 versions", "20 versions"},
                i -> {
                  int n = new int[] {0, 5, 10, 20}[i];
                  confirm(
                      "Update history retention?",
                      "Older versions beyond this limit will be removed from the current vault.",
                      "Apply",
                      () ->
                          work(
                              "Updating encrypted history…",
                              () -> {
                                vault.settings().put("history", n);
                                JSONArray a = vault.items();
                                for (int j = 0; j < a.length(); j++) {
                                  JSONArray h = a.getJSONObject(j).optJSONArray("history");
                                  if (h != null) while (h.length() > n) h.remove(0);
                                }
                                vault.save();
                                return true;
                              },
                              v -> settings()));
                }));
    settingRow(
        "Trash retention",
        vault.settings().optInt("trashDays", 30) + " days · purged when the vault is next unlocked",
        () ->
            choose(
                "Keep deleted items for",
                new String[] {"7 days", "30 days", "90 days"},
                i -> settingValue("trashDays", new int[] {7, 30, 90}[i], this::settings)));
    settingRow(
        "Vault health", "Offline checks for weak, reused, old and incomplete logins", this::health);
    settingRow("Trash", "Restore deleted items or permanently remove them", this::trash);
    gap(body, 15);
    add(body, text("HELP & ABOUT", 11, accent, true), 13);
    settingRow(
        "Help & privacy", "Understand each security setting and offline recovery", this::help);
    settingRow(
        "Check for a newer version",
        "Opens the PassVault page on TorusApps.com in your browser. PassVault itself never goes online.",
        () -> openLink(SITE));
    settingRow(
        "PassVault website",
        "torusapps.com/passvault · guide and downloads",
        () -> openLink(SITE));
    settingRow("More apps", "All Jonathan Jackson's apps on torusapps.com", () -> openLink(HUB));
    settingRow("Privacy policy", "torusapps.com/privacy", () -> openLink(PRIVACY));
    settingRow("Email", EMAIL, this::email);
    settingRow("Open source (GPL-3.0)", "View source and licence", () -> openLink(SOURCE));
    settingRow(
        "Open-source licences",
        "Bouncy Castle, ZXing and the EFF wordlist",
        this::licences);
    settingRow(
        "About PassVault",
        "Version " + VERSION + " · Android 11 and above · Developed by Jonathan Jackson ©",
        () ->
            alert(
                "PassVault " + VERSION,
                "Developed by Jonathan Jackson ©\n"
                    + "© Jonathan Jackson 2026.\n"
                    + "PassVault by Jonathan Jackson – torusapps.com. Free software under GPL-3.0.\n\n"
                    + "Privacy by design. No internet permission. No accounts, advertising,"
                    + " analytics or remote logging.\n\n"
                    + "AES-256-GCM; Argon2id (64 MiB, 3 passes). Bouncy Castle 1.87, ZXing 3.5.4"
                    + " and the EFF wordlist are used under their licences, shown in"
                    + " Settings, Open-source licences.\n\n"
                    + "This build has not undergone an independent security audit.",
                null));
    add(body, button("Lock vault now", true, () -> app.lock()), 15);
  }

  private void reauth(Runnable next) {
    LinearLayout form = column();
    form.setPadding(d(22), d(10), d(22), d(6));
    EditText p = field(form, "Master password", "", true, false);
    AlertDialog dialog =
        new AlertDialog.Builder(this)
            .setTitle("Confirm it’s you")
            .setView(form)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Continue", null)
            .create();
    showDialog(dialog);
    dialog
        .getButton(-1)
        .setOnClickListener(
            v -> {
              if (SystemClock.elapsedRealtime() < app.failUntil) {
                toast("Please wait before trying again");
                return;
              }
              char[] pass = p.getText().toString().toCharArray();
              p.setText("");
              work(
                  "Verifying master password…",
                  () -> {
                    try {
                      byte[] k = Crypto.masterKey(vault.header, pass);
                      Crypto.wipe(k);
                      return true;
                    } catch (Exception e) {
                      app.failed();
                      throw e;
                    } finally {
                      Crypto.wipe(pass);
                    }
                  },
                  x -> {
                    app.authenticated();
                    dialog.dismiss();
                    next.run();
                  });
            });
  }

  private void changeMaster(boolean recovery) {
    base("master", false);
    title(
        "A new master password",
        recovery
            ? "Your recovery key worked. Choose a new password to finish restoring access."
            : "A new encryption key will protect the vault. Existing backup files retain their"
                + " previous passwords and recovery keys.",
        recovery ? () -> app.lock() : this::settings);
    EditText first = field(body, "New master password", "", true, false),
        second = field(body, "Confirm master password", "", true, false);
    note(
        "Recovery key replacement",
        "Changing your master password retires the current vault’s recovery key and device unlock"
            + " keys. You can create a new recovery kit immediately afterwards.");
    add(
        body,
        button(
            "Save new master password",
            true,
            () -> {
              char[] p = first.getText().toString().toCharArray();
              if (p.length < 14 || !Arrays.equals(p, second.getText().toString().toCharArray())) {
                Crypto.wipe(p);
                error("Use at least 14 characters and make sure both entries match.");
                return;
              }
              first.setText("");
              second.setText("");
              work(
                  "Replacing vault encryption keys…",
                  () -> {
                    try {
                      vault.changeMaster(p);
                      app.device.clearAll();
                      return true;
                    } finally {
                      Crypto.wipe(p);
                    }
                  },
                  x -> {
                    recoverySession = false;
                    onboarding();
                  });
            }),
        12);
  }

  private void makeRecovery() {
    LinearLayout form = column();
    form.setPadding(d(22), d(12), d(22), 0);
    EditText password = field(form, "Master password", "", true, false);
    AlertDialog prompt =
        new AlertDialog.Builder(this)
            .setTitle("Protect your recovery kit")
            .setMessage(
                "Confirm your master password. Creating this kit rotates the vault key and resets"
                    + " biometric and convenience unlock.")
            .setView(form)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Create kit", null)
            .create();
    showDialog(prompt);
    prompt
        .getButton(-1)
        .setOnClickListener(
            v -> {
              char[] secret = password.getText().toString().toCharArray();
              password.setText("");
              work(
                  "Creating your recovery kit…",
                  () -> {
                    try {
                      String key = vault.recovery(secret);
                      app.device.clearAll();
                      return key;
                    } finally {
                      Crypto.wipe(secret);
                    }
                  },
                  key -> {
                    prompt.dismiss();
                    base("recovery-kit", false);
                    title(
                        "Your recovery kit",
                        "Keep this outside PassVault, separately from your encrypted backup.",
                        this::home);
                    LinearLayout c = card();
                    TextView keyText = text(key, 21, ink, true);
                    keyText.setTypeface(Typeface.MONOSPACE);
                    add(c, keyText, 20);
                    add(
                        c,
                        text(
                            "This key unlocks the current vault and backups made with it. There is"
                                + " no online reset and nobody at PassVault can recover it for"
                                + " you.",
                            13,
                            muted,
                            false),
                        18);
                    CheckBox saved = check(c, "I have recorded this key somewhere safe", false);
                    c.addView(
                        button(
                            "I’ve saved my recovery key",
                            true,
                            () -> {
                              if (!saved.isChecked()) {
                                toast("Record the key separately, then confirm");
                                return;
                              }
                              home();
                            }));
                    add(body, c, 18);
                    note(
                        "A separate, physical copy is recommended",
                        "Write it down and keep it somewhere secure. Saving it only inside this"
                            + " vault would not help if you were locked out. Enable biometric"
                            + " unlock again in Settings if desired.");
                  });
            });
  }

  private void backupPage() {
    base("backup", false);
    title(
        "A safe way back.",
        "Your backups are encrypted and can be restored on another Android phone.",
        this::home);
    note(
        "Protected with your master password",
        "PassVault backups use the current vault password and, if configured, its recovery key."
            + " Remember which password belongs to each backup. Choose an on-device location to"
            + " keep files local; Android’s file picker can also show cloud providers.");
    add(body, button("Export encrypted backup", true, this::beginBackup), 14);
    add(body, button("Restore encrypted backup", false, () -> openDocument(102, "*/*")), 14);
    add(
        body,
        button(
            "Import passwords from CSV",
            false,
            () ->
                confirm(
                    "CSV files contain readable secrets",
                    "PassVault reads your selected file locally and encrypts imported entries. The"
                        + " original CSV remains outside PassVault; remove it yourself when you no"
                        + " longer need it. Supported columns are shown in Help.",
                    "Choose CSV",
                    () -> openDocument(103, "*/*"))),
        20);
    if (vault.unlocked()) {
      long t = vault.settings().optLong("lastBackup");
      note(
          "LAST VERIFIED EXPORT",
          t == 0 ? "No backup has been exported from this installation." : date(t));
    }
    note(
        "Restore safely",
        "Before replacing an existing vault, make a backup. PassVault verifies the selected backup"
            + " and shows an item count before asking you to replace your vault. Restoring requires"
            + " its master password or the recovery key that was active when the backup was"
            + " created.");
  }

  private byte[] exportBytes;
  private String exportId;

  private void beginBackup() {
    if (!vault.unlocked()) {
      showUnlock();
      return;
    }
    work(
        "Preparing encrypted backup…",
        () -> {
          byte[] b = vault.snapshot();
          JSONObject h = Crypto.parse(b);
          byte[] k = vault.keyCopy();
          try {
            Crypto.payload(h, k);
          } finally {
            Crypto.wipe(k);
          }
          return b;
        },
        bytes -> {
          exportBytes = bytes;
          exportId = vault.id();
          Intent i =
              new Intent(Intent.ACTION_CREATE_DOCUMENT)
                  .setType("application/octet-stream")
                  .addCategory(Intent.CATEGORY_OPENABLE)
                  .putExtra(
                      Intent.EXTRA_TITLE,
                      "PassVault_"
                          + new java.text.SimpleDateFormat("yyyy-MM-dd_HHmm", Locale.UK)
                              .format(new Date())
                          + ".pvault");
          external = true;
          startActivityForResult(i, 101);
        });
  }

  private void openDocument(int request, String mime) {
    try {
      external = true;
      Intent i =
          new Intent(Intent.ACTION_OPEN_DOCUMENT)
              .setType(mime)
              .addCategory(Intent.CATEGORY_OPENABLE);
      startActivityForResult(i, request);
    } catch (Exception e) {
      external = false;
      error("No file picker is available on this device.");
    }
  }

  @Override
  protected void onActivityResult(int request, int result, Intent data) {
    super.onActivityResult(request, result, data);
    external = false;
    if (result != RESULT_OK || data == null || data.getData() == null) {
      if (request == 101) exportBytes = null;
      return;
    }
    Uri uri = data.getData();
    if (request == 101) {
      byte[] bytes = exportBytes;
      String sourceId = exportId;
      exportBytes = null;
      if (bytes == null) {
        error("Please export the backup again");
        return;
      }
      work(
          "Saving and verifying backup…",
          () -> {
            try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
              if (out == null) throw new IOException();
              out.write(bytes);
              out.flush();
            }
            byte[] check;
            try (InputStream in = getContentResolver().openInputStream(uri)) {
              check = VaultStore.readBounded(in, Crypto.MAX_BYTES);
            }
            if (!java.security.MessageDigest.isEqual(bytes, check))
              throw new IOException("Backup verification failed");
            if (vault.unlocked() && sourceId.equals(vault.id())) {
              vault.settings().put("lastBackup", System.currentTimeMillis());
              vault.save();
            }
            return true;
          },
          v -> {
            toast("Encrypted backup saved and verified");
            if (vault.unlocked()) backupPage();
            else showUnlock();
          });
    } else if (request == 102)
      work(
          "Reading encrypted backup…",
          () -> {
            try (InputStream in = getContentResolver().openInputStream(uri)) {
              byte[] bytes = VaultStore.readBounded(in, Crypto.MAX_BYTES);
              Crypto.parse(bytes);
              return bytes;
            }
          },
          this::restorePrompt);
    else if (request == 103) {
      if (!vault.unlocked()) {
        error("Unlock PassVault and select the CSV again.");
        return;
      }
      work(
          "Reading CSV locally…",
          () -> {
            try (InputStream in = getContentResolver().openInputStream(uri)) {
              return CsvImport.parse(
                  new String(VaultStore.readBounded(in, 4 * 1024 * 1024), StandardCharsets.UTF_8));
            }
          },
          this::importPreview);
    } else if (request == 104) {
      if (!vault.unlocked() || qrDestination == null) {
        error("Unlock the vault and try QR import again");
        return;
      }
      work(
          "Reading QR image offline…",
          () -> decodeQr(uri),
          value -> {
            if (!value.startsWith("otpauth://totp/")) throw new IOException();
            qrDestination.setText(value);
            toast("Authenticator QR read locally");
          });
    }
  }

  private String decodeQr(Uri uri) throws Exception {
    android.graphics.BitmapFactory.Options bounds = new android.graphics.BitmapFactory.Options();
    bounds.inJustDecodeBounds = true;
    try (InputStream in = getContentResolver().openInputStream(uri)) {
      BitmapFactory.decodeStream(in, null, bounds);
    }
    if (bounds.outWidth < 1 || bounds.outHeight < 1) throw new IOException();
    BitmapFactory.Options options = new BitmapFactory.Options();
    options.inSampleSize = 1;
    while (bounds.outWidth / options.inSampleSize > 2048
        || bounds.outHeight / options.inSampleSize > 2048) options.inSampleSize *= 2;
    Bitmap image;
    try (InputStream in = getContentResolver().openInputStream(uri)) {
      image = BitmapFactory.decodeStream(in, null, options);
    }
    if (image == null) throw new IOException();
    try {
      int w = image.getWidth(), h = image.getHeight();
      int[] pixels = new int[w * h];
      image.getPixels(pixels, 0, w, 0, 0, w, h);
      com.google.zxing.RGBLuminanceSource source =
          new com.google.zxing.RGBLuminanceSource(w, h, pixels);
      Map<com.google.zxing.DecodeHintType, Object> hints =
          new EnumMap<>(com.google.zxing.DecodeHintType.class);
      hints.put(com.google.zxing.DecodeHintType.TRY_HARDER, true);
      hints.put(
          com.google.zxing.DecodeHintType.POSSIBLE_FORMATS,
          Arrays.asList(com.google.zxing.BarcodeFormat.QR_CODE));
      return new com.google.zxing.MultiFormatReader()
          .decode(
              new com.google.zxing.BinaryBitmap(
                  new com.google.zxing.common.HybridBinarizer(source)),
              hints)
          .getText();
    } finally {
      image.recycle();
    }
  }

  private void restorePrompt(byte[] bytes) {
    pendingRestore = bytes;
    LinearLayout c = column();
    c.setPadding(d(22), d(12), d(22), 0);
    EditText p = field(c, "Backup password or recovery key", "", true, false);
    CheckBox useKey = check(c, "Use the backup’s recovery key", false);
    AlertDialog dialog =
        new AlertDialog.Builder(this)
            .setTitle("Verify encrypted backup")
            .setView(c)
            .setNegativeButton("Cancel", (a, b) -> pendingRestore = null)
            .setPositiveButton("Verify", null)
            .create();
    showDialog(dialog);
    dialog
        .getButton(-1)
        .setOnClickListener(
            v -> {
              final boolean recoveryMode = useKey.isChecked();
              char[] password = p.getText().toString().toCharArray();
              p.setText("");
              work(
                  "Verifying backup password and contents…",
                  () -> {
                    try {
                      JSONObject candidate = VaultStore.inspect(bytes, password, recoveryMode);
                      Crypto.wipe(restorePassword);
                      restorePassword = password;
                      return candidate;
                    } catch (Exception e) {
                      Crypto.wipe(password);
                      throw e;
                    }
                  },
                  candidate -> {
                    dialog.dismiss();
                    int n = candidate.getJSONArray("items").length();
                    confirm(
                        "Restore " + n + " items?",
                        "This verified backup will replace the vault on this phone. Export your"
                            + " current vault first if you want to keep it. Device unlock keys will"
                            + " be cleared.",
                        "Replace vault",
                        () -> {
                          char[] secret = restorePassword;
                          restorePassword = null;
                          work(
                              "Restoring encrypted vault…",
                              () -> {
                                try {
                                  vault.restore(bytes, secret, recoveryMode);
                                  app.device.clearAll();
                                  return true;
                                } finally {
                                  Crypto.wipe(secret);
                                  pendingRestore = null;
                                }
                              },
                              x -> {
                                fillTarget = null;
                                fillToken = null;
                                tab = "Vault";
                                toast("Vault restored");
                                if (recoveryMode) {
                                  recoverySession = true;
                                  changeMaster(true);
                                } else home();
                              });
                        });
                    if (!dialogs.isEmpty()) restoreConfirm = dialogs.get(dialogs.size() - 1);
                  });
            });
  }

  private void importPreview(JSONArray entries) {
    if (!vault.unlocked()) {
      error("Unlock your vault and import again");
      return;
    }
    int duplicates = entries.length() - vault.importCount(entries);
    final int dups = duplicates;
    confirm(
        "Import " + (entries.length() - duplicates) + " new entries?",
        dups
            + " exact duplicates will be skipped. Your current entries will be kept. The original"
            + " readable CSV stays at its selected location.",
        "Import",
        () ->
            work(
                "Encrypting imported entries…",
                () -> {
                  return vault.importEntries(entries);
                },
                v -> {
                  tab = "Vault";
                  home();
                  toast("Import complete");
                }));
  }

  private void health() {
    base("health", false);
    title(
        "A healthier vault.",
        "Private checks performed on this device. These estimates do not check online breach"
            + " databases.",
        this::home);
    ArrayList<JSONObject> logins = active(false);
    logins.removeIf(x -> !x.optString("type").equals("Login"));
    int weak = 0, reused = 0, old = 0, incomplete = 0;
    Map<String, Integer> counts = new HashMap<>();
    for (JSONObject x : logins) {
      String p = x.optString("password");
      if (!p.isEmpty()) counts.put(p, counts.getOrDefault(p, 0) + 1);
    }
    for (JSONObject x : logins) {
      String p = x.optString("password");
      if (!p.isEmpty() && Passwords.strength(p) < 3) weak++;
      if (!p.isEmpty() && counts.getOrDefault(p, 0) > 1) reused++;
      if (System.currentTimeMillis() - x.optLong("updated") > 365 * 86400000L) old++;
      if (p.isEmpty() || x.optString("username").isEmpty()) incomplete++;
    }
    note(
        "YOUR LOCAL CHECK",
        weak
            + " weak passwords\n"
            + reused
            + " entries sharing a password\n"
            + incomplete
            + " incomplete logins\n"
            + old
            + " logins not edited in over a year");
    note(
        "Review, then decide",
        "An older password does not automatically need changing. Use a unique password for every"
            + " account and change it when it is weak, reused or known to be compromised.");
    for (JSONObject x : logins)
      if (Passwords.strength(x.optString("password")) < 3
          || counts.getOrDefault(x.optString("password"), 0) > 1
          || x.optString("username").isEmpty()
          || System.currentTimeMillis() - x.optLong("updated") > 365 * 86400000L)
        add(body, itemCard(x, false, false), 10);
  }

  private void folders() {
    base("folders", false);
    title(
        "Everything in its place.",
        "Folders and tags are encrypted with the rest of your vault.",
        this::home);
    TreeSet<String> folders = new TreeSet<>();
    for (JSONObject x : active(false))
      if (!x.optString("folder").isEmpty()) folders.add(x.optString("folder"));
    if (folders.isEmpty())
      note(
          "Create your first folder",
          "Open an item, choose Edit, then More details. Give it a folder name or add"
              + " comma-separated tags.");
    for (String f : folders)
      settingRow(
          f,
          "Show matching items",
          () -> {
            tab = "Vault";
            query = f;
            filter = "All";
            home();
          });
  }

  private void trash() {
    base("trash", false);
    title(
        "A second chance.",
        "Deleted entries remain encrypted for "
            + vault.settings().optInt("trashDays", 30)
            + " days. Backups can retain older copies.",
        this::home);
    ArrayList<JSONObject> a = active(true);
    if (a.isEmpty())
      note(
          "Your trash is empty",
          "Items you delete will appear here during their retention period.");
    for (JSONObject x : a) {
      LinearLayout c = card();
      add(c, text(x.optString("title"), 18, ink, true), 8);
      add(c, text("Deleted " + date(x.optLong("deleted")), 12, muted, false), 12);
      add(
          c,
          button(
              "Restore item",
              false,
              () -> {
                try {
                  x.remove("deleted");
                  saveThen(this::trash);
                } catch (Exception e) {
                  error("Could not restore item");
                }
              }),
          8);
      c.addView(
          button(
              "Delete permanently",
              false,
              () ->
                  confirm(
                      "Delete permanently?",
                      "This removes the entry from the current vault. Previously exported backups"
                          + " may still contain it.",
                      "Delete",
                      () ->
                          work(
                              "Updating encrypted vault…",
                              () -> {
                                vault.remove(x.optString("id"), true);
                                return true;
                              },
                              v -> trash()))));
      add(body, c, 12);
    }
  }

  private void help() {
    base("help", false);
    title(
        "Private, by design.",
        "Know what protects your vault—and how to keep access to it.",
        this::settings);
    note(
        "Master password & encryption",
        "Your master password is processed with Argon2id using 64 MiB of memory and 3 passes. A"
            + " randomly generated 256-bit key encrypts the complete vault with AES-GCM. A strong,"
            + " unique passphrase protects against offline password guessing. No design can protect"
            + " secrets already exposed on a compromised device.");
    note(
        "Optional app authentication",
        "Authentication is on by default. Disabling it stores a device-wrapped vault key for"
            + " convenient opening through your unlocked phone. Enable authentication for stronger"
            + " access protection. Your master password still protects exported backups.");
    note(
        "Biometrics",
        "Strong biometrics unlock a key protected by Android Keystore. Hardware backing depends on"
            + " your device. Changing enrolled biometrics or restoring onto another phone can"
            + " disable biometric unlock; use your master password to set it up again.");
    note(
        "Recovery keys",
        "A PassVault recovery key unlocks the vault without its master password. Store it"
            + " separately, preferably as a physical copy. Regenerating it retires the previous key"
            + " for the current vault, but old backups keep their earlier keys. Website recovery"
            + " codes stored as entries are separate from this PassVault recovery key.");
    note(
        "Backups & moving phones",
        "Export a .pvault file and keep its password or recovery key separately. Choose Restore,"
            + " verify the backup, then confirm replacement. No automatic cloud backup or account"
            + " sync is enabled. Android’s file picker may offer other providers; choose on-device"
            + " storage to stay local. Uninstalling the app removes its private vault and device"
            + " keys.");
    note(
        "Autofill",
        "Enable PassVault in Android’s autofill settings. Each request requires unlocking and"
            + " explicit item selection. Website matching uses exact hostnames from supported"
            + " browsers, after you approve the browser identity. App links pin the package and"
            + " signing certificate. Unsupported forms may require copy and paste. PassVault does"
            + " not use accessibility monitoring or overlays.");
    note(
        "Clipboard, screenshots & keyboards",
        "Copied secrets are marked sensitive and cleared only while PassVault can access the"
            + " clipboard, where Android permits. Copying something else prevents PassVault from"
            + " clearing it. Screenshots and recent-app previews are protected by default. Your"
            + " chosen keyboard and other apps receiving pasted secrets operate outside"
            + " PassVault.");
    note(
        "CSV import",
        "Supports Chrome/Google Password Manager, Firefox, Bitwarden login exports, KeePass CSV and"
            + " generic CSV with title/name, username/login_username, password/login_password,"
            + " url/website/login_uri, notes, folder and totp/login_totp columns. Recognised"
            + " headers are required; unsupported entry types are skipped. KDBX files and"
            + " attachments are not supported in this selected version. The source CSV remains"
            + " readable outside PassVault.");
    note(
        "Offline authenticator",
        "Enable it in Settings, then edit a login and open More details. Paste a Base32 secret or"
            + " otpauth:// address, or select an image of its QR code. Codes use your phone clock,"
            + " with standard SHA-1/SHA-256/SHA-512 options from the QR address. Correct clock"
            + " settings matter. No camera permission is requested.");
    note(
        "History, trash & deletion",
        "Password changes can retain encrypted previous versions. Deleted entries stay in encrypted"
            + " trash until retention expires. Flash storage can retain old encrypted blocks, so"
            + " permanent deletion is a logical removal from the current vault, not a guarantee of"
            + " physical erasure. Exported backups are separate copies.");
    note(
        "Favourites, quick add & layouts",
        "Star an entry to find it in Favourites. Quick Add includes expandable extra fields,"
            + " folders, tags and custom secrets. Choose comfortable list, compact list or cards,"
            + " then sort by name, type or update time. Search covers names, usernames, folders and"
            + " tags; it does not search password contents.");
    note(
        "Motion & accessibility",
        "PassVault respects system font scaling and reduced animation settings. You can also"
            + " increase text size and disable animation or haptics inside Settings. Controls carry"
            + " accessibility labels, and colours are designed for clear contrast.");
    note(
        "No hidden connections",
        "The application declares no INTERNET permission. It has no advertisements, analytics,"
            + " crash-upload service, remote icons, online breach checks or accounts. Vault files"
            + " leave the app only through explicit encrypted backup export. Copy and Autofill send"
            + " your selected credentials to the clipboard or the chosen app. The website, newer-version"
            + " and More apps links in Settings open in your own browser; PassVault itself still"
            + " cannot go online.");
  }

  /** Opens the email app to write to TorusApps. PassVault has no internet permission. */
  private void email() {
    try {
      startActivity(new Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:" + EMAIL)));
    } catch (Exception e) {
      error("No email app is available. Write to " + EMAIL);
    }
  }

  /** Opens a web page in the user's own browser. PassVault has no internet permission. */
  private void openLink(String url) {
    try {
      Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE);
      startActivity(i);
    } catch (Exception e) {
      error("No browser is available to open " + url);
    }
  }

  private static final String[][] LICENCES = {
    {"Bouncy Castle 1.87", "MIT License · encryption (Argon2id)", "Bouncy-Castle-LICENSE.txt"},
    {"ZXing 3.5.4", "Apache License 2.0 · reading QR codes from images", "ZXing-Apache-2.0.txt"},
    {
      "EFF large wordlist",
      "Creative Commons Attribution 3.0 · passphrase words",
      "EFF-wordlist-CC-BY-3.0.txt"
    },
  };

  private void licences() {
    tab = "Settings";
    base("licences", false);
    title(
        "Open-source licences",
        "PassVault is built by Jonathan Jackson with these open-source parts. Tap one to read its"
            + " licence.",
        this::settings);
    for (String[] l : LICENCES) settingRow(l[0], l[1], () -> licence(l));
  }

  private void licence(String[] l) {
    base("licence", false);
    title(l[0], l[1], this::licences);
    String body;
    try (InputStream in = getAssets().open("licences/" + l[2])) {
      body = new String(VaultStore.readBounded(in, 1 << 20), StandardCharsets.UTF_8);
    } catch (Exception e) {
      body = "The licence text could not be read.";
    }
    if (l[2].startsWith("EFF")) {
      try (InputStream in = getAssets().open("licences/EFF-attribution.txt")) {
        body =
            new String(VaultStore.readBounded(in, 1 << 16), StandardCharsets.UTF_8)
                + "\n\n"
                + body;
      } catch (Exception ignored) {
      }
    }
    LinearLayout c = card();
    TextView t = text(body.trim(), 12, ink, false);
    t.setTextIsSelectable(false);
    c.addView(t);
    add(this.body, c, 16);
  }

  private void trustedBrowsers() {
    base("trusted", false);
    title(
        "Trusted browsers",
        "These browser signing identities have been approved for website autofill.",
        this::settings);
    JSONObject b = vault.settings().optJSONObject("browsers");
    if (b == null || b.length() == 0) {
      note(
          "No browser identities approved",
          "Your first supported browser autofill request will ask for confirmation.");
      return;
    }
    Iterator<String> keys = b.keys();
    while (keys.hasNext()) {
      String pkg = keys.next();
      settingRow(
          pkg,
          "Tap to remove trust",
          () ->
              confirm(
                  "Remove browser trust?",
                  pkg,
                  "Remove",
                  () -> {
                    b.remove(pkg);
                    saveThen(this::trustedBrowsers);
                  }));
    }
  }

  private void fillPicker() {
    if (!vault.unlocked()) {
      showUnlock();
      return;
    }
    if (fillTarget == null || SystemClock.elapsedRealtime() - fillTarget.created > 180000) {
      finish();
      return;
    }
    try {
      if (!fillTarget.cert.equals(PassAutofillService.certificate(this, fillTarget.pkg))) {
        error("The requesting app identity changed");
        finish();
        return;
      }
    } catch (Exception e) {
      finish();
      return;
    }
    base("autofill", false);
    title(
        "Choose a login",
        fillTarget.host.isEmpty()
            ? "App: " + fillTarget.pkg
            : "Website: " + fillTarget.host + "\nBrowser: " + fillTarget.pkg,
        () -> finish());
    boolean browser = PassAutofillService.browser(fillTarget.pkg);
    if (browser && fillTarget.host.isEmpty()) {
      note(
          "Website unavailable",
          "This browser did not provide a supported HTTPS website identity. Use copy and paste"
              + " after checking the website yourself.");
      return;
    }
    if (browser) {
      JSONObject trusted = vault.settings().optJSONObject("browsers");
      if (trusted == null || !fillTarget.cert.equals(trusted.optString(fillTarget.pkg))) {
        note(
            "Approve this browser identity",
            "PassVault will use this browser’s reported HTTPS hostname to match your saved logins."
                + " Only approve a browser you recognise and trust.");
        add(
            body,
            button(
                "Trust this browser",
                true,
                () ->
                    confirm(
                        "Trust this browser?",
                        fillTarget.pkg
                            + "\n\n"
                            + "Allow this installed browser identity to report website addresses"
                            + " for autofill?",
                        "Trust",
                        () -> {
                          try {
                            JSONObject b = vault.settings().optJSONObject("browsers");
                            if (b == null) b = new JSONObject();
                            b.put(fillTarget.pkg, fillTarget.cert);
                            vault.settings().put("browsers", b);
                            saveThen(this::fillPicker);
                          } catch (Exception e) {
                            error("Could not save browser trust");
                          }
                        })),
            12);
        return;
      }
    }
    ArrayList<JSONObject> matches = new ArrayList<>();
    for (JSONObject x : active(false)) {
      if (!x.optString("type").equals("Login") || x.optString("password").isEmpty()) continue;
      if (browser) {
        if (PassAutofillService.host(x.optString("website")).equals(fillTarget.host))
          matches.add(x);
      } else if (fillTarget.pkg.equals(x.optString("appPackage"))
          && fillTarget.cert.equals(x.optString("appCertificate"))) matches.add(x);
    }
    if (matches.isEmpty()) {
      note(
          "No linked logins",
          browser
              ? "Add a login whose website exactly matches https://" + fillTarget.host
              : "Choose a saved login below to explicitly link it to this app.");
      if (browser) return;
      for (JSONObject x : active(false))
        if (x.optString("type").equals("Login") && !x.optString("password").isEmpty())
          settingRow(
              x.optString("title"),
              x.optString("username"),
              () ->
                  confirm(
                      "Link and fill this login?",
                      "Send the selected username and password to:\n"
                          + fillTarget.pkg
                          + "\n\nOnly continue if this is the app you intend to sign into.",
                      "Link and fill",
                      () -> {
                        try {
                          x.put("appPackage", fillTarget.pkg)
                              .put("appCertificate", fillTarget.cert);
                          saveThen(() -> finishFill(x));
                        } catch (Exception e) {
                          error("Could not link login");
                        }
                      }));
      return;
    }
    for (JSONObject x : matches)
      settingRow(
          x.optString("title"),
          x.optString("username"),
          () ->
              confirm(
                  "Fill this login?",
                  "Send this login to " + (browser ? fillTarget.host : fillTarget.pkg) + "?",
                  "Fill",
                  () -> finishFill(x)));
  }

  private void finishFill(JSONObject x) {
    try {
      if (fillTarget == null
          || SystemClock.elapsedRealtime() - fillTarget.created > 180000
          || !vault.unlocked()) {
        setResult(RESULT_CANCELED);
        finish();
        return;
      }
      if (!fillTarget.cert.equals(PassAutofillService.certificate(this, fillTarget.pkg)))
        throw new SecurityException();
      android.service.autofill.Dataset dataset =
          PassAutofillService.dataset(
              this,
              fillTarget,
              x.optString("title"),
              x.optString("username"),
              x.optString("password"));
      android.service.autofill.FillResponse response =
          new android.service.autofill.FillResponse.Builder().addDataset(dataset).build();
      Intent result =
          new Intent()
              .putExtra(
                  android.view.autofill.AutofillManager.EXTRA_AUTHENTICATION_RESULT, response);
      setResult(RESULT_OK, result);
      PassAutofillService.REQUESTS.remove(fillToken);
      finish();
    } catch (Exception e) {
      error("Could not complete autofill. Please try again.");
    }
  }

  @Override
  public void onBackPressed() {
    if (busy) return;
    if (page.equals("recover")) {
      showUnlock();
      return;
    }
    if (!vault.unlocked()
        || page.equals("home")
        || page.equals("settings")
        || page.equals("generator")) {
      if (fillTarget != null) {
        finish();
        return;
      }
      if (SystemClock.elapsedRealtime() - lastBack < 2000) {
        app.lock();
        finish();
      } else {
        lastBack = SystemClock.elapsedRealtime();
        toast("Press Back again to lock and close");
      }
    } else if (page.equals("edit"))
      confirm(
          "Discard unsaved changes?",
          "Your saved entries will be kept.",
          "Discard",
          editBack != null ? editBack : this::home);
    else if (page.equals("history")) detail(detailId);
    else if (page.equals("licence")) licences();
    else if (page.equals("licences")) settings();
    else if (page.equals("help") || page.equals("trusted")) settings();
    else if (recoverySession) app.lock();
    else home();
  }
}
