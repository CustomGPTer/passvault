// SPDX-License-Identifier: GPL-3.0-only
// PassVault – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package com.jonjackson.passvault;

import android.content.*;
import android.security.keystore.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import org.json.*;

public final class DeviceKeys {
  private final Context context;

  public DeviceKeys(Context c) {
    context = c;
  }

  private String alias(boolean biometric) {
    return biometric ? "PassVault.biometric.v1" : "PassVault.convenience.v1";
  }

  private SharedPreferences prefs() {
    return context.getSharedPreferences("device_keys", Context.MODE_PRIVATE);
  }

  public boolean has(boolean bio) {
    return prefs().contains(alias(bio));
  }

  public void clear(boolean bio) {
    prefs().edit().remove(alias(bio)).commit();
    try {
      KeyStore s = KeyStore.getInstance("AndroidKeyStore");
      s.load(null);
      s.deleteEntry(alias(bio));
    } catch (Exception ignored) {
    }
  }

  public void clearAll() {
    clear(true);
    clear(false);
  }

  public Cipher encryptCipher(boolean bio) throws Exception {
    clear(bio);
    KeyGenerator g = KeyGenerator.getInstance("AES", "AndroidKeyStore");
    KeyGenParameterSpec.Builder b =
        new KeyGenParameterSpec.Builder(
                alias(bio), KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(256)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE);
    if (bio)
      b.setUserAuthenticationRequired(true)
          .setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
          .setInvalidatedByBiometricEnrollment(true);
    g.init(b.build());
    javax.crypto.SecretKey key = g.generateKey();
    Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
    c.init(Cipher.ENCRYPT_MODE, key);
    return c;
  }

  public void store(boolean bio, Cipher cipher, byte[] dek, String id) throws Exception {
    cipher.updateAAD(("PassVault/device/" + id).getBytes(StandardCharsets.UTF_8));
    String box =
        new JSONObject()
            .put("id", id)
            .put("nonce", Crypto.b64(cipher.getIV()))
            .put("box", Crypto.b64(cipher.doFinal(dek)))
            .toString();
    if (!prefs().edit().putString(alias(bio), box).commit())
      throw new java.io.IOException("Device key could not be saved");
  }

  public Cipher decryptCipher(boolean bio) throws Exception {
    JSONObject box = new JSONObject(prefs().getString(alias(bio), "{}"));
    KeyStore s = KeyStore.getInstance("AndroidKeyStore");
    s.load(null);
    Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
    c.init(
        Cipher.DECRYPT_MODE,
        s.getKey(alias(bio), null),
        new GCMParameterSpec(128, Crypto.un64(box.getString("nonce"))));
    return c;
  }

  public byte[] decrypt(boolean bio, Cipher c) throws Exception {
    JSONObject box = new JSONObject(prefs().getString(alias(bio), "{}"));
    c.updateAAD(("PassVault/device/" + box.getString("id")).getBytes(StandardCharsets.UTF_8));
    return c.doFinal(Crypto.un64(box.getString("box")));
  }

  public String id(boolean bio) throws Exception {
    return new JSONObject(prefs().getString(alias(bio), "{}")).getString("id");
  }
}
