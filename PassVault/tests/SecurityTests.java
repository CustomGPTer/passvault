// SPDX-License-Identifier: GPL-3.0-only
// PassVault – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package com.jonjackson.passvault;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import javax.crypto.Cipher;
import org.bouncycastle.crypto.generators.Argon2BytesGenerator;
import org.bouncycastle.crypto.params.Argon2Parameters;
import org.json.*;

public final class SecurityTests {
  static int checks;

  static void ok(boolean x, String label) {
    checks++;
    if (!x) throw new AssertionError(label);
  }

  interface Throwing {
    void run() throws Exception;
  }

  static void rejects(Throwing r, String label) {
    try {
      r.run();
      throw new AssertionError(label);
    } catch (AssertionError e) {
      throw e;
    } catch (Exception expected) {
      checks++;
    }
  }

  static String hex(byte[] x) {
    StringBuilder s = new StringBuilder();
    for (byte b : x) s.append(String.format("%02x", b & 255));
    return s.toString();
  }

  static byte[] filled(int n, int v) {
    byte[] x = new byte[n];
    Arrays.fill(x, (byte) v);
    return x;
  }

  static String base32(byte[] bytes) {
    StringBuilder s = new StringBuilder();
    int b = 0, bits = 0;
    for (byte x : bytes) {
      b = (b << 8) | (x & 255);
      bits += 8;
      while (bits >= 5) {
        bits -= 5;
        s.append("ABCDEFGHIJKLMNOPQRSTUVWXYZ234567".charAt((b >> bits) & 31));
      }
    }
    if (bits > 0) s.append("ABCDEFGHIJKLMNOPQRSTUVWXYZ234567".charAt((b << (5 - bits)) & 31));
    return s.toString();
  }

  public static void main(String[] args) throws Exception {
    long start = System.nanoTime();
    Argon2Parameters ap =
        new Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
            .withVersion(19)
            .withMemoryAsKB(32)
            .withIterations(3)
            .withParallelism(4)
            .withSalt(filled(16, 2))
            .withSecret(filled(8, 3))
            .withAdditional(filled(12, 4))
            .build();
    Argon2BytesGenerator ag = new Argon2BytesGenerator();
    ag.init(ap);
    byte[] out = new byte[32];
    ag.generateBytes(filled(32, 1), out);
    ok(
        hex(out).equals("0d640df58d78766c08c037a34a8b53c9d01ef0452d75b65eb52520e96b01e659"),
        "RFC 9106 Argon2id vector");
    byte[] aes = Crypto.crypt(Cipher.ENCRYPT_MODE, new byte[32], new byte[12], new byte[16], "");
    ok(
        hex(aes).equals("cea7403d4d606b6e074ec5d3baf39d18d0d1c8a799996bf0265b98b5d48ab919"),
        "AES-256-GCM known answer");
    char[] master = "A very long unique test passphrase!".toCharArray();
    byte[] dek = Crypto.random(32);
    JSONObject header = Crypto.create(master, dek),
        payload =
            new JSONObject()
                .put(
                    "items",
                    new JSONArray()
                        .put(
                            new JSONObject()
                                .put("id", "test-entry")
                                .put("title", "PRIVATE-TITLE-XYZ")
                                .put("password", "PRIVATE-PASSWORD-XYZ")
                                .put("notes", "PRIVATE-NOTE-XYZ")))
                .put("settings", new JSONObject().put("theme", "Midnight"));
    byte[] encoded = Crypto.encode(header, payload, dek);
    String disk = new String(encoded, StandardCharsets.UTF_8);
    ok(!disk.contains("PRIVATE-") && !disk.contains("Midnight"), "Encrypt all private data");
    JSONObject h = Crypto.parse(encoded);
    byte[] unlocked = Crypto.masterKey(h, master);
    ok(Arrays.equals(dek, unlocked), "Master unwrap roundtrip");
    ok(Crypto.payload(h, unlocked).toString().equals(payload.toString()), "Payload roundtrip");
    rejects(() -> Crypto.masterKey(h, "incorrect password".toCharArray()), "Wrong password");
    JSONObject altered = new JSONObject(h.toString());
    byte[] cipher = Crypto.un64(altered.getJSONObject("payload").getString("c"));
    cipher[0] ^= 1;
    altered.getJSONObject("payload").put("c", Crypto.b64(cipher));
    rejects(() -> Crypto.payload(altered, dek), "Payload tamper");
    for (String field : new String[] {"salt", "id"}) {
      JSONObject bad = new JSONObject(h.toString());
      bad.put(
          field,
          field.equals("salt") ? Crypto.b64(Crypto.random(16)) : UUID.randomUUID().toString());
      rejects(() -> Crypto.payload(bad, dek), "Header binding " + field);
    }
    JSONObject wrongKdf = new JSONObject(h.toString()).put("kdf", "Argon2id-v19-1-1-1");
    rejects(
        () -> Crypto.parse(wrongKdf.toString().getBytes(StandardCharsets.UTF_8)),
        "KDF downgrade rejected");
    JSONObject wrongVersion = new JSONObject(h.toString()).put("version", 2);
    rejects(
        () -> Crypto.parse(wrongVersion.toString().getBytes(StandardCharsets.UTF_8)),
        "Unknown version rejected");
    for (int size : new int[] {0, 1, 20, Crypto.MAX_BYTES + 1})
      rejects(() -> Crypto.parse(new byte[size]), "Invalid file size");
    rejects(() -> Crypto.parse(Arrays.copyOf(encoded, encoded.length - 7)), "Truncated backup");
    String recovery = Crypto.addRecovery(header, dek);
    JSONObject recoveredHeader = Crypto.parse(Crypto.encode(header, payload, dek));
    ok(Arrays.equals(dek, Crypto.recover(recoveredHeader, recovery)), "Offline recovery key works");
    ok(
        Crypto.payload(recoveredHeader, Crypto.recover(recoveredHeader, recovery))
                .getJSONArray("items")
                .length()
            == 1,
        "Portable recovery decrypts payload");
    rejects(
        () -> Crypto.recover(recoveredHeader, Crypto.hex(Crypto.random(32))), "Wrong recovery key");
    rejects(() -> Crypto.recover(recoveredHeader, "bad"), "Malformed recovery key");
    Crypto.addRecovery(header, dek);
    JSONObject rotated = Crypto.parse(Crypto.encode(header, payload, dek));
    rejects(() -> Crypto.recover(rotated, recovery), "Recovery rotation retires old key");
    ok(
        Arrays.equals(dek, Crypto.recover(recoveredHeader, recovery)),
        "Old backups retain original recovery route");
    JSONObject removed = new JSONObject(recoveredHeader.toString());
    removed.remove("recovery");
    rejects(() -> Crypto.payload(removed, dek), "Recovery route bound to payload");
    HashSet<String> nonces = new HashSet<>();
    for (int i = 0; i < 1000; i++)
      ok(nonces.add(Crypto.seal(dek, new byte[] {1}, "test").getString("n")), "Fresh nonce");
    ok(
        !Arrays.equals(Crypto.encode(header, payload, dek), Crypto.encode(header, payload, dek)),
        "Fresh ciphertext for repeat saves");
    byte[] wipe = Crypto.random(32);
    Crypto.wipe(wipe);
    ok(Arrays.equals(wipe, new byte[32]), "Key wipe");
    char[] pw = "secret".toCharArray();
    Crypto.wipe(pw);
    ok(Arrays.equals(pw, new char[6]), "Password wipe");
    for (int i = 0; i < 200; i++) {
      String p = Passwords.generate(24, true, true, true, true, false);
      ok(
          p.length() == 24
              && p.matches(".*[A-Z].*")
              && p.matches(".*[a-z].*")
              && p.matches(".*[0-9].*")
              && p.matches(".*[!@#$%&*+\\-=?_~].*")
              && !p.matches(".*[0OlI].*"),
          "Generated password constraints");
    }
    rejects(() -> Passwords.generate(8, false, false, false, false, false), "Empty groups");
    rejects(() -> Passwords.generate(7, true, true, true, true, false), "Too short");
    rejects(() -> Passwords.generate(129, true, true, true, true, false), "Too long");
    ok(Passwords.strength("Password123!") == 1, "Common password detection");
    long[] times = {59, 1111111109, 1111111111, 1234567890, 2000000000L, 20000000000L};
    String[][] vectors = {
      {"94287082", "07081804", "14050471", "89005924", "69279037", "65353130"},
      {"46119246", "68084774", "67062674", "91819424", "90698825", "77737706"},
      {"90693936", "25091201", "99943326", "93441116", "38618901", "47863826"}
    };
    String[] alg = {"SHA1", "SHA256", "SHA512"};
    String seed = "1234567890123456789012345678901234567890123456789012345678901234";
    for (int a = 0; a < 3; a++) {
      int n = new int[] {20, 32, 64}[a];
      String key = base32(seed.substring(0, n).getBytes(StandardCharsets.US_ASCII));
      for (int t = 0; t < times.length; t++)
        ok(
            Passwords.totp(key, times[t], 30, 8, alg[a]).equals(vectors[a][t]),
            "RFC 6238 " + alg[a]);
    }
    rejects(() -> Passwords.totp("INVALID!", 59, 30, 6, "SHA1"), "Malformed TOTP secret");
    rejects(() -> Passwords.totp("GEZDGNBVGY3TQOJQ", 59, 0, 6, "SHA1"), "Invalid TOTP period");
    JSONArray chrome =
        CsvImport.parse(
            "name,url,username,password\r\nExample,https://example.com,user,\"comma,quote\"\r\n");
    ok(
        chrome.length() == 1 && chrome.getJSONObject(0).getString("password").equals("comma,quote"),
        "Chrome CSV");
    JSONArray bitwarden =
        CsvImport.parse(
            "folder,type,name,notes,login_uri,login_username,login_password\n"
                + "Work,login,Test,\"line one\n"
                + "line \"\"two\"\"\",https://example.org,u,p\n"
                + "Work,card,Skip,,,,\n");
    ok(
        bitwarden.length() == 1
            && bitwarden.getJSONObject(0).getString("notes").contains("line \"two\""),
        "Multiline quoted Bitwarden CSV");
    JSONArray keepass =
        CsvImport.parse(
            "\uFEFF\"Group\",\"Title\",\"Username\",\"Password\",\"URL\",\"Notes\"\n"
                + "\"Work\",\"Café\",\"jon\",\"secret\",\"https://example.com\",\"memo\"");
    ok(
        keepass.length() == 1 && keepass.getJSONObject(0).getString("title").equals("Café"),
        "KeePass CSV with UTF-8 BOM");
    rejects(() -> CsvImport.parse("name,password\n\"broken"), "Malformed CSV quote");
    rejects(() -> CsvImport.parse("unknown,fields\nx,y"), "Unknown CSV headers");
    List<String> lines = Files.readAllLines(Paths.get(args[0]), StandardCharsets.UTF_8);
    Set<String> words = new HashSet<>();
    for (String line : lines) {
      String[] p = line.trim().split("\\s+");
      if (p.length == 2) words.add(p[1]);
    }
    ok(words.size() == 7776, "Full EFF wordlist");
    String phrase = Passwords.passphrase(words.toArray(new String[0]), 6);
    ok(phrase.split("-").length == 6, "Six-word passphrase");
    JSONArray otpCsv =
        CsvImport.parse(
            "name,password,login_totp\n"
                + "Test,password,otpauth://totp/Test?secret=GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ&digits=8&period=60&algorithm=SHA256\n");
    JSONObject imported = otpCsv.getJSONObject(0);
    ok(
        imported.getString("totp").equals("GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ"),
        "CSV authenticator URI normalised");
    ok(
        imported.getInt("totpDigits") == 8
            && imported.getInt("totpPeriod") == 60
            && imported.getString("totpAlgorithm").equals("SHA256"),
        "CSV authenticator parameters retained");
    Passwords.applyTotp(imported, imported.getString("totp"));
    ok(imported.getInt("totpPeriod") == 60, "Unchanged authenticator retains its period");
    Passwords.applyTotp(imported, "JBSWY3DPEHPK3PXP");
    ok(
        imported.getInt("totpDigits") == 6
            && imported.getInt("totpPeriod") == 30
            && imported.getString("totpAlgorithm").equals("SHA1"),
        "New bare secret resets previous URI parameters");
    rejects(
        () ->
            Passwords.applyTotp(
                new JSONObject(),
                "otpauth://totp/Test?secret=GEZDGNBVGY3TQOJQ&secret=JBSWY3DPEHPK3PXP"),
        "Ambiguous authenticator parameters rejected");
    rejects(
        () -> Passwords.applyTotp(new JSONObject(), "otpauth://hotp/Test?secret=GEZDGNBVGY3TQOJQ"),
        "Unsupported HOTP rejected");
    rejects(
        () ->
            VaultSchema.validate(
                new JSONObject()
                    .put("items", new JSONArray().put(JSONObject.NULL))
                    .put("settings", new JSONObject())),
        "Null records rejected");
    rejects(
        () ->
            VaultSchema.validate(
                new JSONObject()
                    .put("items", new JSONArray())
                    .put("settings", new JSONObject().put("history", -1))),
        "Negative history rejected");
    rejects(
        () ->
            VaultSchema.validate(
                new JSONObject()
                    .put(
                        "items",
                        new JSONArray()
                            .put(new JSONObject().put("id", "same"))
                            .put(new JSONObject().put("id", "same")))
                    .put("settings", new JSONObject())),
        "Duplicate record IDs rejected");
    JSONObject variantA = chrome.getJSONObject(0),
        variantB =
            new JSONObject(variantA.toString()).put("notes", "Additional recovery information");
    ok(
        !CsvImport.fingerprint(variantA).equals(CsvImport.fingerprint(variantB)),
        "Notes distinguish import variants");

    Crypto.wipe(dek);
    Crypto.wipe(unlocked);
    Crypto.wipe(master);
    System.out.println(
        "PASS: "
            + checks
            + " security, format, generation, TOTP and import checks in "
            + String.format(Locale.ROOT, "%.2f", (System.nanoTime() - start) / 1e9)
            + " seconds.");
  }
}
