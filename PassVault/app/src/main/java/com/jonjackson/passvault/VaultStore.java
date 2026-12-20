// SPDX-License-Identifier: GPL-3.0-only
// PassVault – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package com.jonjackson.passvault;

import android.content.Context;
import android.util.AtomicFile;
import java.io.*;
import java.util.*;
import org.json.*;

/** Only ciphertext reaches disk. Caller serializes access through the app worker. */
public final class VaultStore {
  private final AtomicFile file;
  public JSONObject header, data;
  private byte[] key;
  private JSONObject committed;

  public VaultStore(Context c) {
    file = new AtomicFile(new File(c.getNoBackupFilesDir(), "passvault.pvault"));
  }

  public synchronized boolean exists() {
    return file.getBaseFile().exists() || new File(file.getBaseFile() + ".bak").exists();
  }

  public synchronized boolean unlocked() {
    return key != null && data != null;
  }

  public synchronized String id() {
    return header == null ? "" : header.optString("id");
  }

  public synchronized byte[] keyCopy() {
    if (!unlocked()) throw new IllegalStateException("Vault is locked");
    return key.clone();
  }

  public synchronized void create(char[] password) throws Exception {
    if (exists()) throw new IOException("A vault already exists");
    byte[] k = Crypto.random(32);
    JSONObject h = Crypto.create(password, k);
    JSONObject p =
        new JSONObject()
            .put("items", new JSONArray())
            .put(
                "settings",
                new JSONObject()
                    .put("theme", "Midnight")
                    .put("layout", "Comfortable")
                    .put("sort", "Recently updated")
                    .put("lock", true)
                    .put("timeout", 30)
                    .put("clipboard", 30)
                    .put("history", 10)
                    .put("trashDays", 30)
                    .put("screenshots", false)
                    .put("biometrics", false)
                    .put("totp", false)
                    .put("motion", true)
                    .put("haptics", true)
                    .put("text", 100)
                    .put("backupReminder", true)
                    .put("lastBackup", 0));
    try {
      write(Crypto.encode(h, p, k));
      adopt(h, p, k);
    } catch (Exception e) {
      Crypto.wipe(k);
      throw e;
    }
  }

  public synchronized void unlock(char[] password) throws Exception {
    JSONObject h = Crypto.parse(read());
    byte[] k = Crypto.masterKey(h, password);
    JSONObject p;
    try {
      p = Crypto.payload(h, k);
    } catch (Exception e) {
      Crypto.wipe(k);
      throw e;
    }
    adopt(h, p, k);
    purge();
  }

  public synchronized void unlockRecovery(String code) throws Exception {
    JSONObject h = Crypto.parse(read());
    byte[] k = Crypto.recover(h, code);
    JSONObject p;
    try {
      p = Crypto.payload(h, k);
    } catch (Exception e) {
      Crypto.wipe(k);
      throw e;
    }
    adopt(h, p, k);
    purge();
  }

  public synchronized void unlockDevice(byte[] k, String id) throws Exception {
    JSONObject h = Crypto.parse(read());
    if (!h.getString("id").equals(id)) throw new IOException("Device key belongs to another vault");
    adopt(h, Crypto.payload(h, k), k.clone());
    purge();
  }

  private void adopt(JSONObject h, JSONObject p, byte[] k) {
    Crypto.wipe(key);
    header = h;
    data = p;
    key = k;
    try {
      committed = new JSONObject(p.toString());
    } catch (JSONException e) {
      throw new IllegalStateException(e);
    }
  }

  public synchronized void lock() {
    Crypto.wipe(key);
    key = null;
    data = null;
    header = null;
    committed = null;
  }

  public synchronized JSONObject settings() {
    if (!unlocked()) throw new IllegalStateException("Vault is locked");
    return data.optJSONObject("settings");
  }

  public synchronized JSONArray items() {
    if (!unlocked()) throw new IllegalStateException("Vault is locked");
    return data.optJSONArray("items");
  }

  public synchronized void save() throws Exception {
    if (!unlocked()) throw new IOException("Vault is locked");
    try {
      write(Crypto.encode(header, data, key));
      committed = new JSONObject(data.toString());
    } catch (Exception e) {
      if (committed != null) data = new JSONObject(committed.toString());
      throw e;
    }
  }

  public synchronized byte[] snapshot() throws Exception {
    if (!unlocked()) throw new IOException("Vault is locked");
    return Crypto.encode(header, data, key);
  }

  public synchronized String recovery(char[] password) throws Exception {
    byte[] check = Crypto.masterKey(header, password);
    Crypto.wipe(check);
    byte[] next = Crypto.random(32);
    JSONObject h = Crypto.create(password, next);
    JSONObject p = new JSONObject(data.toString());
    p.getJSONObject("settings").put("lock", true).put("biometrics", false);
    try {
      String recovery = Crypto.addRecovery(h, next);
      write(Crypto.encode(h, p, next));
      adopt(h, p, next);
      return recovery;
    } catch (Exception e) {
      Crypto.wipe(next);
      throw e;
    }
  }

  public synchronized void changeMaster(char[] password) throws Exception {
    byte[] next = Crypto.random(32);
    JSONObject h = Crypto.create(password, next);
    JSONObject p = new JSONObject(data.toString());
    p.getJSONObject("settings").put("lock", true).put("biometrics", false);
    try {
      write(Crypto.encode(h, p, next));
      adopt(h, p, next);
    } catch (Exception e) {
      Crypto.wipe(next);
      throw e;
    }
  }

  public synchronized JSONObject find(String id) {
    JSONArray a = items();
    for (int i = 0; i < a.length(); i++) {
      JSONObject x = a.optJSONObject(i);
      if (x != null && id.equals(x.optString("id"))) return x;
    }
    return null;
  }

  public synchronized void put(JSONObject entry) throws Exception {
    JSONObject before = new JSONObject(data.toString());
    try {
      JSONArray a = items();
      JSONObject old = find(entry.getString("id"));
      if (old != null) {
        JSONArray history =
            new JSONArray(
                old.optJSONArray("history") == null
                    ? "[]"
                    : old.getJSONArray("history").toString());
        if (!old.optString("password").isEmpty()
            && !old.optString("password").equals(entry.optString("password")))
          history.put(
              new JSONObject()
                  .put("password", old.optString("password"))
                  .put("date", System.currentTimeMillis()));
        int max = settings().optInt("history", 10);
        while (history.length() > max) history.remove(0);
        entry.put("history", history);
        for (int i = 0; i < a.length(); i++)
          if (entry.getString("id").equals(a.getJSONObject(i).optString("id"))) {
            a.put(i, entry);
            break;
          }
      } else a.put(entry);
      entry.put("updated", System.currentTimeMillis());
      save();
    } catch (Exception e) {
      data = before;
      throw e;
    }
  }

  public synchronized void remove(String id, boolean permanently) throws Exception {
    JSONObject before = new JSONObject(data.toString());
    try {
      JSONArray a = items();
      for (int i = a.length() - 1; i >= 0; i--)
        if (id.equals(a.getJSONObject(i).optString("id"))) {
          if (permanently) a.remove(i);
          else a.getJSONObject(i).put("deleted", System.currentTimeMillis());
          break;
        }
      save();
    } catch (Exception e) {
      data = before;
      throw e;
    }
  }

  public synchronized int importCount(JSONArray entries) {
    Set<String> seen = activeFingerprints();
    int n = 0;
    for (int i = 0; i < entries.length(); i++)
      if (seen.add(CsvImport.fingerprint(entries.optJSONObject(i)))) n++;
    return n;
  }

  private Set<String> activeFingerprints() {
    Set<String> seen = new HashSet<>();
    JSONArray a = items();
    for (int i = 0; i < a.length(); i++) {
      JSONObject x = a.optJSONObject(i);
      if (x.optLong("deleted") == 0) seen.add(CsvImport.fingerprint(x));
    }
    return seen;
  }

  public synchronized int importEntries(JSONArray entries) throws Exception {
    JSONObject before = new JSONObject(data.toString());
    Set<String> seen = activeFingerprints();
    int imported = 0;
    try {
      for (int i = 0; i < entries.length(); i++) {
        JSONObject entry = entries.getJSONObject(i);
        if (seen.add(CsvImport.fingerprint(entry))) {
          items().put(new JSONObject(entry.toString()));
          imported++;
        }
      }
      save();
      return imported;
    } catch (Exception e) {
      data = before;
      throw e;
    }
  }

  private void purge() throws Exception {
    JSONObject before = new JSONObject(data.toString());
    JSONArray a = items();
    long now = System.currentTimeMillis(),
        retention = settings().optInt("trashDays", 30) * 86400000L;
    boolean changed = false;
    for (int i = a.length() - 1; i >= 0; i--) {
      JSONObject x = a.getJSONObject(i);
      if (x.optLong("deleted") > 0 && now - x.optLong("deleted") >= retention) {
        a.remove(i);
        changed = true;
      }
    }
    if (changed)
      try {
        save();
      } catch (Exception e) {
        data = before;
      }
  }

  public synchronized int activeCount() {
    int n = 0;
    JSONArray a = items();
    for (int i = 0; i < a.length(); i++) if (a.optJSONObject(i).optLong("deleted") == 0) n++;
    return n;
  }

  public synchronized void restore(byte[] bytes, char[] password) throws Exception {
    restore(bytes, password, false);
  }

  public synchronized void restore(byte[] bytes, char[] password, boolean recovery)
      throws Exception {
    JSONObject h = Crypto.parse(bytes);
    byte[] k = recovery ? Crypto.recover(h, new String(password)) : Crypto.masterKey(h, password);
    JSONObject p;
    try {
      p = Crypto.payload(h, k);
      p.getJSONObject("settings").put("lock", true).put("biometrics", false);
      write(Crypto.encode(h, p, k));
    } catch (Exception e) {
      Crypto.wipe(k);
      throw e;
    }
    adopt(h, p, k);
    purge();
  }

  public static JSONObject inspect(byte[] bytes, char[] password) throws Exception {
    return inspect(bytes, password, false);
  }

  public static JSONObject inspect(byte[] bytes, char[] password, boolean recovery)
      throws Exception {
    JSONObject h = Crypto.parse(bytes);
    byte[] k = recovery ? Crypto.recover(h, new String(password)) : Crypto.masterKey(h, password);
    try {
      return Crypto.payload(h, k);
    } finally {
      Crypto.wipe(k);
    }
  }

  private byte[] read() throws Exception {
    try (InputStream in = file.openRead()) {
      return readBounded(in, Crypto.MAX_BYTES);
    }
  }

  public static byte[] readBounded(InputStream in, int max) throws IOException {
    if (in == null) throw new IOException("Cannot open file");
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    byte[] b = new byte[8192];
    int n;
    while ((n = in.read(b)) != -1) {
      if (out.size() + n > max) throw new IOException("File is too large");
      out.write(b, 0, n);
    }
    return out.toByteArray();
  }

  private void write(byte[] bytes) throws IOException {
    FileOutputStream out = null;
    try {
      out = file.startWrite();
      out.write(bytes);
      out.flush();
      out.getFD().sync();
      file.finishWrite(out);
      out = null;
      try (InputStream in = file.openRead()) {
        if (!java.security.MessageDigest.isEqual(bytes, readBounded(in, Crypto.MAX_BYTES)))
          throw new IOException("Vault commit verification failed");
      }
    } catch (IOException e) {
      if (out != null) file.failWrite(out);
      throw e;
    }
  }
}
