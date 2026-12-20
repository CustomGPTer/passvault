// SPDX-License-Identifier: GPL-3.0-only
// PassVault – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package com.jonjackson.passvault;

import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.*;
import org.bouncycastle.crypto.generators.Argon2BytesGenerator;
import org.bouncycastle.crypto.params.Argon2Parameters;
import org.json.*;

/** Versioned, authenticated, portable vault encryption. No Android dependencies. */
public final class Crypto {
  public static final int MEMORY_KIB = 65536, ITERATIONS = 3, MAX_BYTES = 16 * 1024 * 1024;
  private static final SecureRandom RNG = new SecureRandom();

  public static byte[] random(int n) {
    byte[] b = new byte[n];
    RNG.nextBytes(b);
    return b;
  }

  public static String b64(byte[] b) {
    return Base64.getEncoder().encodeToString(b);
  }

  public static byte[] un64(String s) {
    return Base64.getDecoder().decode(s);
  }

  public static byte[] derive(char[] password, byte[] salt) {
    if (salt.length != 16) throw new IllegalArgumentException("Invalid salt");
    Argon2Parameters params =
        new Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
            .withVersion(Argon2Parameters.ARGON2_VERSION_13)
            .withMemoryAsKB(MEMORY_KIB)
            .withIterations(ITERATIONS)
            .withParallelism(1)
            .withSalt(salt)
            .build();
    Argon2BytesGenerator g = new Argon2BytesGenerator();
    g.init(params);
    byte[] out = new byte[32];
    try {
      g.generateBytes(password, out);
      return out;
    } finally {
      params.clear();
    }
  }

  public static byte[] crypt(int mode, byte[] key, byte[] nonce, byte[] data, String aad)
      throws Exception {
    if (key.length != 32 || nonce.length != 12)
      throw new GeneralSecurityException("Invalid key or nonce");
    Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
    c.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
    c.updateAAD(aad.getBytes(StandardCharsets.UTF_8));
    return c.doFinal(data);
  }

  public static JSONObject seal(byte[] key, byte[] data, String purpose) throws Exception {
    byte[] n = random(12);
    return new JSONObject()
        .put("n", b64(n))
        .put("c", b64(crypt(Cipher.ENCRYPT_MODE, key, n, data, purpose)));
  }

  public static byte[] open(byte[] key, JSONObject box, String purpose) throws Exception {
    return crypt(
        Cipher.DECRYPT_MODE, key, un64(box.getString("n")), un64(box.getString("c")), purpose);
  }

  public static JSONObject create(char[] password, byte[] dek) throws Exception {
    byte[] salt = random(16), k = derive(password, salt);
    try {
      return new JSONObject()
          .put("format", "PassVault")
          .put("version", 1)
          .put("id", UUID.randomUUID().toString())
          .put("kdf", "Argon2id-v19-65536-3-1")
          .put("salt", b64(salt))
          .put("master", seal(k, dek, "PassVault/master/v1"));
    } finally {
      wipe(k);
    }
  }

  public static JSONObject parse(byte[] bytes) throws Exception {
    if (bytes.length < 64 || bytes.length > MAX_BYTES)
      throw new GeneralSecurityException("Invalid vault size");
    JSONObject h = new JSONObject(new String(bytes, StandardCharsets.UTF_8));
    if (!"PassVault".equals(h.optString("format"))
        || h.optInt("version") != 1
        || !"Argon2id-v19-65536-3-1".equals(h.optString("kdf"))
        || un64(h.getString("salt")).length != 16)
      throw new GeneralSecurityException("Unsupported vault format");
    UUID.fromString(h.getString("id"));
    h.getJSONObject("master");
    h.getJSONObject("payload");
    return h;
  }

  public static byte[] masterKey(JSONObject h, char[] password) throws Exception {
    byte[] k = derive(password, un64(h.getString("salt")));
    try {
      byte[] dek = open(k, h.getJSONObject("master"), "PassVault/master/v1");
      if (dek.length != 32) throw new GeneralSecurityException();
      return dek;
    } finally {
      wipe(k);
    }
  }

  public static byte[] encode(JSONObject header, JSONObject payload, byte[] dek) throws Exception {
    VaultSchema.validate(payload);
    // Authenticate immutable identity and both wrapping routes as well as the payload.
    JSONObject h = new JSONObject(header.toString());
    h.put("payload", seal(dek, payload.toString().getBytes(StandardCharsets.UTF_8), aad(h)));
    byte[] bytes = h.toString().getBytes(StandardCharsets.UTF_8);
    if (bytes.length > MAX_BYTES) throw new GeneralSecurityException("Vault exceeds 16 MiB limit");
    return bytes;
  }

  private static String aad(JSONObject h) throws Exception {
    return "PassVault/payload/v1/"
        + h.getString("id")
        + "/"
        + h.getString("salt")
        + "/"
        + h.getJSONObject("master").getString("n")
        + "/"
        + h.getJSONObject("master").getString("c")
        + "/"
        + (h.has("recovery")
            ? h.getJSONObject("recovery").getString("n")
                + "/"
                + h.getJSONObject("recovery").getString("c")
            : "none");
  }

  public static JSONObject payload(JSONObject h, byte[] dek) throws Exception {
    byte[] b = open(dek, h.getJSONObject("payload"), aad(h));
    try {
      JSONObject p = new JSONObject(new String(b, StandardCharsets.UTF_8));
      VaultSchema.validate(p);
      return p;
    } finally {
      wipe(b);
    }
  }

  public static String addRecovery(JSONObject h, byte[] dek) throws Exception {
    byte[] r = random(32);
    try {
      h.put("recovery", seal(r, dek, "PassVault/recovery/v1"));
      return hex(r);
    } finally {
      wipe(r);
    }
  }

  public static byte[] recover(JSONObject h, String code) throws Exception {
    byte[] k = fromHex(code);
    try {
      return open(k, h.getJSONObject("recovery"), "PassVault/recovery/v1");
    } finally {
      wipe(k);
    }
  }

  public static String hex(byte[] b) {
    StringBuilder s = new StringBuilder();
    for (int i = 0; i < b.length; i++) {
      if (i > 0 && i % 4 == 0) s.append('-');
      s.append(String.format(Locale.ROOT, "%02X", b[i] & 255));
    }
    return s.toString();
  }

  public static byte[] fromHex(String s) {
    String x = s.replaceAll("[\\s-]", "");
    if (!x.matches("[0-9a-fA-F]{64}"))
      throw new IllegalArgumentException("Recovery key must contain 64 hexadecimal characters");
    byte[] r = new byte[32];
    for (int i = 0; i < 32; i++) r[i] = (byte) Integer.parseInt(x.substring(i * 2, i * 2 + 2), 16);
    return r;
  }

  public static void wipe(byte[] b) {
    if (b != null) Arrays.fill(b, (byte) 0);
  }

  public static void wipe(char[] b) {
    if (b != null) Arrays.fill(b, '\0');
  }

  private Crypto() {}
}
