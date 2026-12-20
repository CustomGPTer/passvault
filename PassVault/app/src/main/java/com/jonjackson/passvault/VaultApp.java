// SPDX-License-Identifier: GPL-3.0-only
// PassVault – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package com.jonjackson.passvault;

import android.app.Application;
import android.content.*;
import android.os.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;

public final class VaultApp extends Application {
  public VaultStore vault;
  public DeviceKeys device;
  public ClipboardGuard clipboard;
  public final AtomicLong lockEpoch = new AtomicLong();
  private final Map<Object, Runnable> observers = new IdentityHashMap<>();
  private final Set<Object> foregroundOwners = Collections.newSetFromMap(new IdentityHashMap<>());
  public final ExecutorService worker = Executors.newSingleThreadExecutor();
  public final Handler main = new Handler(Looper.getMainLooper());
  public Runnable lockListener;
  public long backgroundAt = -1, failUntil;
  /** Set while PassVault itself has opened Android's file picker or settings screen. */
  private boolean picker;
  private long backgroundLimit = -1;
  /** How long a file pick or settings visit started from PassVault may take before it locks. */
  public static final long PICKER_GRACE_MS = 180000L;
  public int failures;
  private final Runnable timeout = () -> lock();

  @Override
  public void onCreate() {
    super.onCreate();
    vault = new VaultStore(this);
    device = new DeviceKeys(this);
    clipboard = new ClipboardGuard(this, main);
    BroadcastReceiver screen =
        new BroadcastReceiver() {
          public void onReceive(Context c, Intent i) {
            if (Intent.ACTION_SCREEN_OFF.equals(i.getAction())) lock();
          }
        };
    IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_OFF);
    if (Build.VERSION.SDK_INT >= 33) registerReceiver(screen, f, Context.RECEIVER_NOT_EXPORTED);
    else registerReceiver(screen, f);
  }

  public void observe(Object owner, Runnable listener) {
    observers.put(owner, listener);
  }

  public void forget(Object owner) {
    observers.remove(owner);
    foregroundOwners.remove(owner);
  }

  public void foreground(Object owner) {
    foregroundOwners.add(owner);
    foreground();
  }

  public void background(Object owner) {
    foregroundOwners.remove(owner);
    if (foregroundOwners.isEmpty()) background();
  }

  /** Called just before PassVault opens Android's file picker or a settings screen. */
  public void pickerOpened() {
    picker = true;
  }

  private long limit() {
    long chosen = vault.settings().optInt("timeout", 30) * 1000L;
    return picker ? Math.max(chosen, PICKER_GRACE_MS) : chosen;
  }

  public void background() {
    if (!foregroundOwners.isEmpty()) return;
    long now = SystemClock.elapsedRealtime();
    if (backgroundAt < 0) {
      backgroundAt = now;
      backgroundLimit = -1;
    }
    if (vault.unlocked() && vault.settings().optBoolean("lock", true)) {
      main.removeCallbacks(timeout);
      if (backgroundLimit < 0) backgroundLimit = limit();
      long remaining = backgroundLimit - (now - backgroundAt);
      if (remaining <= 0) lock();
      else main.postDelayed(timeout, remaining);
    }
  }

  public void foreground() {
    main.removeCallbacks(timeout);
    clipboard.clearIfExpired();
    if (backgroundAt >= 0
        && vault.unlocked()
        && vault.settings().optBoolean("lock", true)
        && SystemClock.elapsedRealtime() - backgroundAt
            >= (backgroundLimit >= 0 ? backgroundLimit : limit())) lock();
    backgroundAt = -1;
    backgroundLimit = -1;
    picker = false;
  }

  public void lock() {
    lockEpoch.incrementAndGet();
    main.removeCallbacks(timeout);
    vault.lock();
    clipboard.clearOwned();
    for (Runnable observer : new ArrayList<>(observers.values())) observer.run();
    if (lockListener != null) lockListener.run();
  }

  public void failed() {
    failures++;
    if (failures >= 5)
      failUntil =
          SystemClock.elapsedRealtime() + Math.min(60000, 1000L << (Math.min(10, failures - 5)));
  }

  public void authenticated() {
    failures = 0;
    failUntil = 0;
  }
}
