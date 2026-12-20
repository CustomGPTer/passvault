// SPDX-License-Identifier: GPL-3.0-only
// PassVault – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package com.jonjackson.passvault;

import java.util.*;
import org.json.*;

public final class CsvImport {
  public static JSONArray parse(String text) throws Exception {
    if (text.startsWith("\uFEFF")) text = text.substring(1);
    List<List<String>> rows = rows(text);
    if (rows.isEmpty()) throw new IllegalArgumentException("Empty CSV");
    Map<String, Integer> columns = new HashMap<>();
    for (int i = 0; i < rows.get(0).size(); i++)
      columns.put(rows.get(0).get(i).trim().toLowerCase(Locale.ROOT), i);
    if (index(columns, "password", "login_password") < 0
        || index(columns, "name", "title", "url", "website", "login_uri") < 0)
      throw new IllegalArgumentException("Unrecognised CSV columns");
    JSONArray result = new JSONArray();
    for (int r = 1; r < rows.size(); r++) {
      List<String> row = rows.get(r);
      String type = value(row, columns, "type");
      if (!type.isEmpty() && !type.equals("login")) continue;
      String password = value(row, columns, "password", "login_password"),
          url = value(row, columns, "url", "website", "login_uri");
      String name = value(row, columns, "name", "title");
      if (name.isEmpty()) name = url;
      if (name.isEmpty() && password.isEmpty()) continue;
      if (name.isEmpty()) name = "Imported login";
      JSONObject x =
          new JSONObject()
              .put("id", UUID.randomUUID().toString())
              .put("type", "Login")
              .put("title", name)
              .put("username", value(row, columns, "username", "user name", "login_username"))
              .put("password", password)
              .put("website", url)
              .put("notes", value(row, columns, "notes", "extra"))
              .put("folder", value(row, columns, "folder", "group"))
              .put("tags", "")
              .put("totp", value(row, columns, "totp", "login_totp"))
              .put("favorite", false)
              .put("history", new JSONArray())
              .put("updated", System.currentTimeMillis());
      String otp = x.getString("totp");
      if (!otp.isEmpty()) Passwords.applyTotp(x, otp);
      result.put(x);
      if (result.length() > 20000) throw new IllegalArgumentException("Too many entries");
    }
    return result;
  }

  public static String fingerprint(JSONObject x) {
    try {
      java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
      for (String key :
          new String[] {
            "type",
            "title",
            "username",
            "password",
            "website",
            "notes",
            "folder",
            "tags",
            "totp",
            "totpPeriod",
            "totpDigits",
            "totpAlgorithm",
            "custom",
            "codes"
          }) {
        String value =
            x.optString(
                key,
                key.equals("type")
                    ? "Login"
                    : key.equals("totpPeriod")
                        ? "30"
                        : key.equals("totpDigits")
                            ? "6"
                            : key.equals("totpAlgorithm")
                                ? "SHA1"
                                : key.equals("custom") || key.equals("codes") ? "[]" : "");
        byte[] b = value.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        digest.update(
            new byte[] {
              (byte) (b.length >>> 24),
              (byte) (b.length >>> 16),
              (byte) (b.length >>> 8),
              (byte) b.length
            });
        digest.update(b);
      }
      return Crypto.b64(digest.digest());
    } catch (java.security.NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  private static int index(Map<String, Integer> map, String... names) {
    for (String n : names) if (map.containsKey(n)) return map.get(n);
    return -1;
  }

  private static String value(List<String> row, Map<String, Integer> map, String... names) {
    int i = index(map, names);
    return i < 0 || i >= row.size() ? "" : row.get(i);
  }

  static List<List<String>> rows(String text) {
    List<List<String>> out = new ArrayList<>();
    List<String> row = new ArrayList<>();
    StringBuilder field = new StringBuilder();
    boolean quoted = false, after = false;
    for (int i = 0; i < text.length(); i++) {
      char c = text.charAt(i);
      if (quoted) {
        if (c == '"') {
          if (i + 1 < text.length() && text.charAt(i + 1) == '"') {
            field.append('"');
            i++;
          } else {
            quoted = false;
            after = true;
          }
        } else field.append(c);
      } else if (c == '"' && field.length() == 0 && !after) quoted = true;
      else if (c == ',' || c == '\n' || c == '\r') {
        row.add(field.toString());
        field.setLength(0);
        after = false;
        if (c != ',') {
          if (c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') i++;
          if (!(row.size() == 1 && row.get(0).isEmpty())) out.add(row);
          row = new ArrayList<>();
        }
      } else {
        if (after && !Character.isWhitespace(c))
          throw new IllegalArgumentException("Malformed CSV");
        if (!after) field.append(c);
      }
    }
    if (quoted) throw new IllegalArgumentException("Unclosed CSV quote");
    if (field.length() > 0 || !row.isEmpty()) {
      row.add(field.toString());
      out.add(row);
    }
    return out;
  }
}
