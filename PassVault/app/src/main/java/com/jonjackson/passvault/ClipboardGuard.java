// SPDX-License-Identifier: GPL-3.0-only
// PassVault – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package com.jonjackson.passvault;

import android.content.*;
import android.os.*;
import java.util.UUID;

/** Application-scoped ownership and deadlines survive replacement of an activity. */
public final class ClipboardGuard {
  private final Context context;
  private final Handler handler;
  private String owner = "";
  private long expires;

  public ClipboardGuard(Context context, Handler handler) {
    this.context = context;
    this.handler = handler;
  }

  private ClipboardManager clipboard() {
    return (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
  }

  public void copy(String value, int seconds) {
    String token = UUID.randomUUID().toString();
    ClipData clip = ClipData.newPlainText("PassVault secret", value);
    PersistableBundle meta = new PersistableBundle();
    meta.putString("PassVault.owner", token);
    meta.putBoolean("android.content.extra.IS_SENSITIVE", true);
    clip.getDescription().setExtras(meta);
    clipboard().setPrimaryClip(clip);
    owner = token;
    expires = SystemClock.elapsedRealtime() + seconds * 1000L;
    handler.postDelayed(
        () -> {
          if (owner.equals(token)) clearIfExpired();
        },
        seconds * 1000L);
  }

  public void clearIfExpired() {
    if (expires > 0 && SystemClock.elapsedRealtime() >= expires) clearOwned();
  }

  public void clearOwned() {
    if (owner.isEmpty()) return;
    try {
      ClipDescription description = clipboard().getPrimaryClipDescription();
      if (description != null
          && description.getExtras() != null
          && owner.equals(description.getExtras().getString("PassVault.owner"))) {
        clipboard().clearPrimaryClip();
        owner = "";
        expires = 0;
      }
    } catch (Exception ignored) {
    }
  }
}
