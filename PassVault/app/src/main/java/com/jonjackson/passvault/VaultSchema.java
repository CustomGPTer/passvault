// SPDX-License-Identifier: GPL-3.0-only
// PassVault – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package com.jonjackson.passvault;

import java.util.*;
import org.json.*;

/** Reject structurally invalid authenticated files before they can replace a working vault. */
public final class VaultSchema {
  public static void validate(JSONObject p) throws Exception {
    JSONArray items = p.getJSONArray("items");
    JSONObject settings = p.getJSONObject("settings");
    if (items.length() > 20000) bad();
    Set<String> ids = new HashSet<>();
    for (int i = 0; i < items.length(); i++) {
      JSONObject x = items.getJSONObject(i);
      String id = x.getString("id");
      if (id.isEmpty() || id.length() > 128 || !ids.add(id) || x.toString().length() > 500000)
        bad();
      for (String key :
          new String[] {
            "title",
            "type",
            "username",
            "password",
            "notes",
            "website",
            "folder",
            "tags",
            "totp",
            "appPackage",
            "appCertificate",
            "totpAlgorithm"
          }) string(x, key);
      if (x.has("type")
          && !Arrays.asList(
                  "Login",
                  "Recovery codes",
                  "Secure note",
                  "Payment card",
                  "Wi-Fi",
                  "Software licence")
              .contains(x.getString("type"))) bad();
      bool(x, "favorite");
      number(x, "deleted", 0, Long.MAX_VALUE);
      number(x, "updated", 0, Long.MAX_VALUE);
      number(x, "totpPeriod", 15, 120);
      number(x, "totpDigits", 6, 8);
      if (x.has("totpDigits") && x.getInt("totpDigits") != 6 && x.getInt("totpDigits") != 8) bad();
      if (x.has("totpAlgorithm")
          && !Arrays.asList("SHA1", "SHA256", "SHA512").contains(x.getString("totpAlgorithm")))
        bad();
      if (x.has("codes")) {
        JSONArray codes = x.getJSONArray("codes");
        for (int j = 0; j < codes.length(); j++) {
          JSONObject c = codes.getJSONObject(j);
          requiredString(c, "value");
          bool(c, "used");
        }
      }
      if (x.has("custom")) {
        JSONArray fields = x.getJSONArray("custom");
        for (int j = 0; j < fields.length(); j++) {
          JSONObject f = fields.getJSONObject(j);
          requiredString(f, "label");
          requiredString(f, "value");
        }
      }
      if (x.has("history")) {
        JSONArray h = x.getJSONArray("history");
        if (h.length() > 100) bad();
        for (int j = 0; j < h.length(); j++) {
          JSONObject f = h.getJSONObject(j);
          requiredString(f, "password");
          number(f, "date", 0, Long.MAX_VALUE);
        }
      }
    }
    for (String key :
        new String[] {
          "lock", "screenshots", "biometrics", "totp", "motion", "haptics", "backupReminder"
        }) bool(settings, key);
    choice(settings, "theme", new String[] {"Midnight", "Light", "AMOLED"});
    choice(settings, "layout", new String[] {"Comfortable", "Compact", "Cards"});
    choice(settings, "sort", new String[] {"Recently updated", "Name A–Z", "Type"});
    number(settings, "timeout", 0, 300);
    number(settings, "clipboard", 5, 600);
    number(settings, "history", 0, 100);
    number(settings, "trashDays", 1, 3650);
    number(settings, "text", 75, 200);
    number(settings, "lastBackup", 0, Long.MAX_VALUE);
    if (settings.has("browsers")) {
      JSONObject b = settings.getJSONObject("browsers");
      if (b.length() > 1000) bad();
      Iterator<String> keys = b.keys();
      while (keys.hasNext()) {
        String k = keys.next();
        if (k.isEmpty() || k.length() > 255) bad();
        requiredString(b, k);
        if (b.getString(k).isEmpty()) bad();
      }
    }
  }

  private static void requiredString(JSONObject o, String k) throws Exception {
    if (!(o.get(k) instanceof String)) bad();
  }

  private static void string(JSONObject o, String k) throws Exception {
    if (o.has(k)) requiredString(o, k);
  }

  private static void bool(JSONObject o, String k) throws Exception {
    if (o.has(k) && !(o.get(k) instanceof Boolean)) bad();
  }

  private static void number(JSONObject o, String k, long min, long max) throws Exception {
    if (!o.has(k)) return;
    Object v = o.get(k);
    if (!(v instanceof Byte || v instanceof Short || v instanceof Integer || v instanceof Long))
      bad();
    long n = ((Number) v).longValue();
    if (n < min || n > max) bad();
  }

  private static void choice(JSONObject o, String k, String[] options) throws Exception {
    if (o.has(k)) {
      requiredString(o, k);
      if (!Arrays.asList(options).contains(o.getString(k))) bad();
    }
  }

  private static void bad() {
    throw new IllegalArgumentException("Invalid vault contents");
  }

  private VaultSchema() {}
}
