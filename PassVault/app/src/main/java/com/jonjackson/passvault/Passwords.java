// SPDX-License-Identifier: GPL-3.0-only
// PassVault – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package com.jonjackson.passvault;

import java.security.SecureRandom;
import java.util.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

public final class Passwords {
  private static final SecureRandom R = new SecureRandom();

  public static String generate(
      int length, boolean upper, boolean lower, boolean digit, boolean symbol, boolean ambiguous) {
    if (length < 8 || length > 128) throw new IllegalArgumentException("Choose 8–128 characters");
    List<String> groups = new ArrayList<>();
    if (upper) groups.add(ambiguous ? "ABCDEFGHIJKLMNOPQRSTUVWXYZ" : "ABCDEFGHJKLMNPQRSTUVWXYZ");
    if (lower) groups.add(ambiguous ? "abcdefghijklmnopqrstuvwxyz" : "abcdefghijkmnopqrstuvwxyz");
    if (digit) groups.add(ambiguous ? "0123456789" : "23456789");
    if (symbol) groups.add("!@#$%&*+-=?_~");
    if (groups.isEmpty()) throw new IllegalArgumentException("Select at least one character group");
    String pool = String.join("", groups);
    List<Character> chars = new ArrayList<>();
    for (String g : groups) chars.add(g.charAt(R.nextInt(g.length())));
    while (chars.size() < length) chars.add(pool.charAt(R.nextInt(pool.length())));
    Collections.shuffle(chars, R);
    StringBuilder s = new StringBuilder();
    for (char c : chars) s.append(c);
    return s.toString();
  }

  public static String passphrase(String[] words, int count) {
    if (words.length < 4096 || count < 4 || count > 10) throw new IllegalArgumentException();
    StringBuilder s = new StringBuilder();
    for (int i = 0; i < count; i++) {
      if (i > 0) s.append('-');
      s.append(words[R.nextInt(words.length)]);
    }
    return s.toString();
  }

  public static int strength(String p) {
    if (p == null || p.isEmpty()) return 0;
    String l = p.toLowerCase(Locale.ROOT);
    for (String common :
        new String[] {"password", "qwerty", "letmein", "welcome", "123456", "admin", "iloveyou"})
      if (l.contains(common)) return 1;
    if (p.chars().distinct().count() < 4) return 1;
    int groups =
        (p.matches(".*[a-z].*") ? 1 : 0)
            + (p.matches(".*[A-Z].*") ? 1 : 0)
            + (p.matches(".*[0-9].*") ? 1 : 0)
            + (p.matches(".*[^a-zA-Z0-9].*") ? 1 : 0);
    if (p.length() >= 24) return 4;
    if (p.length() >= 16 && groups >= 2) return 4;
    if (p.length() >= 12 && groups >= 3) return 3;
    if (p.length() >= 10 && groups >= 2) return 2;
    return 1;
  }

  public static byte[] base32(String input) {
    String x = input.replaceAll("[\\s=-]", "").toUpperCase(Locale.ROOT);
    if (!x.matches("[A-Z2-7]{16,512}"))
      throw new IllegalArgumentException("Invalid Base32 authenticator secret");
    java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
    int buffer = 0, bits = 0;
    for (char c : x.toCharArray()) {
      int v = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567".indexOf(c);
      buffer = (buffer << 5) | v;
      bits += 5;
      if (bits >= 8) {
        bits -= 8;
        out.write((buffer >> bits) & 255);
      }
    }
    return out.toByteArray();
  }

  public static String totp(
      String secret, long epochSeconds, int period, int digits, String algorithm) throws Exception {
    if (period < 15
        || period > 120
        || (digits != 6 && digits != 8)
        || !Arrays.asList("SHA1", "SHA256", "SHA512").contains(algorithm))
      throw new IllegalArgumentException("Unsupported authenticator parameters");
    byte[] key = base32(secret), data = new byte[8];
    long counter = epochSeconds / period;
    for (int i = 7; i >= 0; i--) {
      data[i] = (byte) counter;
      counter >>>= 8;
    }
    try {
      Mac m = Mac.getInstance("Hmac" + algorithm);
      m.init(new SecretKeySpec(key, "Hmac" + algorithm));
      byte[] h = m.doFinal(data);
      int o = h[h.length - 1] & 15;
      int n =
          ((h[o] & 127) << 24)
              | ((h[o + 1] & 255) << 16)
              | ((h[o + 2] & 255) << 8)
              | (h[o + 3] & 255);
      return String.format(
          Locale.ROOT, "%0" + digits + "d", n % (digits == 8 ? 100000000 : 1000000));
    } finally {
      Crypto.wipe(key);
    }
  }

  public static void applyTotp(org.json.JSONObject entry, String input) throws Exception {
    String secret = input.trim();
    int period = 30, digits = 6;
    String algorithm = "SHA1";
    if (secret.startsWith("otpauth://")) {
      java.net.URI uri = new java.net.URI(secret);
      if (!"totp".equals(uri.getHost()))
        throw new IllegalArgumentException("Unsupported authenticator type");
      Map<String, String> params = new HashMap<>();
      String query = uri.getRawQuery();
      if (query == null) throw new IllegalArgumentException("Missing authenticator parameters");
      for (String part : query.split("&")) {
        String[] pair = part.split("=", 2);
        String key = java.net.URLDecoder.decode(pair[0], "UTF-8");
        String value = pair.length == 2 ? java.net.URLDecoder.decode(pair[1], "UTF-8") : "";
        if (params.put(key, value) != null)
          throw new IllegalArgumentException("Duplicate authenticator parameter");
      }
      secret = params.get("secret");
      if (secret == null || secret.isEmpty())
        throw new IllegalArgumentException("Missing authenticator secret");
      period = Integer.parseInt(params.getOrDefault("period", "30"));
      digits = Integer.parseInt(params.getOrDefault("digits", "6"));
      algorithm = params.getOrDefault("algorithm", "SHA1").toUpperCase(Locale.ROOT);
    } else if (secret.equals(entry.optString("totp"))) {
      period = entry.optInt("totpPeriod", 30);
      digits = entry.optInt("totpDigits", 6);
      algorithm = entry.optString("totpAlgorithm", "SHA1");
    }
    if (!secret.isEmpty()) totp(secret, 59, period, digits, algorithm);
    entry
        .put("totp", secret)
        .put("totpPeriod", period)
        .put("totpDigits", digits)
        .put("totpAlgorithm", algorithm);
  }

  private Passwords() {}
}
