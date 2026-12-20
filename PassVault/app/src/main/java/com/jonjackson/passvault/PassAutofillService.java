// SPDX-License-Identifier: GPL-3.0-only
// PassVault – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package com.jonjackson.passvault;

import android.app.*;
import android.app.assist.AssistStructure;
import android.content.*;
import android.content.pm.*;
import android.os.*;
import android.service.autofill.*;
import android.view.autofill.*;
import android.widget.RemoteViews;
import java.net.IDN;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public final class PassAutofillService extends AutofillService {
  public static final Map<String, Target> REQUESTS = new ConcurrentHashMap<>();

  public static final class Target {
    public AutofillId user, password;
    public String pkg, host = "", cert = "";
    public long created = SystemClock.elapsedRealtime();
    public boolean mixed = false, https = true;
    private String seenHost = "", userHost = "";
    private int visited;
  }

  public static String host(String s) {
    try {
      String x = s.trim();
      if (x.contains("://")) x = new java.net.URI(x).getHost();
      if (x == null || x.isEmpty() || x.contains("/") || x.contains(":")) return "";
      return IDN.toASCII(x, IDN.USE_STD3_ASCII_RULES)
          .toLowerCase(Locale.ROOT)
          .replaceAll("\\.$", "");
    } catch (Exception e) {
      return "";
    }
  }

  public static boolean browser(String p) {
    return Arrays.asList(
            "com.android.chrome",
            "com.chrome.beta",
            "org.mozilla.firefox",
            "org.mozilla.fenix",
            "com.sec.android.app.sbrowser",
            "com.brave.browser",
            "com.microsoft.emmx",
            "com.duckduckgo.mobile.android")
        .contains(p);
  }

  public static String certificate(Context c, String pkg) throws Exception {
    PackageInfo info =
        c.getPackageManager().getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES);
    if (info.signingInfo == null) throw new SecurityException("Cannot verify app identity");
    android.content.pm.Signature[] signatures = info.signingInfo.getApkContentsSigners();
    if (signatures == null || signatures.length == 0)
      throw new SecurityException("Missing app signing identity");
    ArrayList<String> digests = new ArrayList<>();
    for (android.content.pm.Signature sig : signatures)
      digests.add(Crypto.b64(MessageDigest.getInstance("SHA-256").digest(sig.toByteArray())));
    Collections.sort(digests);
    return String.join(",", digests);
  }

  public static Target fields(AssistStructure structure) {
    if (structure == null || structure.getActivityComponent() == null) return null;
    ArrayList<AssistStructure.ViewNode> roots = new ArrayList<>();
    for (int w = 0; w < structure.getWindowNodeCount(); w++)
      roots.add(structure.getWindowNodeAt(w).getRootViewNode());
    return fieldsForNodes(structure.getActivityComponent().getPackageName(), roots);
  }

  static Target fieldsForNodes(String pkg, List<AssistStructure.ViewNode> roots) {
    Target t = new Target();
    t.pkg = pkg;
    for (AssistStructure.ViewNode root : roots) visit(root, t, "", "", 0);
    if (t.password == null || t.mixed || !t.https || pkg.equals("com.jonjackson.passvault"))
      return null;
    if (browser(pkg)) {
      if (t.host.isEmpty() || (t.user != null && !t.userHost.equals(t.host))) return null;
    } else t.host = "";
    return t;
  }

  private static void visit(
      AssistStructure.ViewNode n,
      Target t,
      String inheritedHost,
      String inheritedScheme,
      int depth) {
    if (n == null || depth > 64 || ++t.visited > 4096) {
      t.mixed = true;
      return;
    }
    String site = inheritedHost, scheme = inheritedScheme;
    if (browser(t.pkg) && n.getWebDomain() != null) {
      site = host(n.getWebDomain());
      if (site.isEmpty() || (!t.seenHost.isEmpty() && !site.equals(t.seenHost))) t.mixed = true;
      t.seenHost = site;
    }
    if (n.getWebScheme() != null) scheme = n.getWebScheme();
    String[] hints = n.getAutofillHints();
    boolean pass = false, user = false;
    if (hints != null)
      for (String h : hints) {
        if (h == null) continue;
        String x = h.toLowerCase(Locale.ROOT);
        if (x.equals("password")) pass = true;
        if (x.equals("username") || x.equals("emailaddress")) user = true;
      }
    int v = n.getInputType() & 0xfff;
    if (v == 0x81 || v == 0x91 || v == 0xe1 || v == 0x12) pass = true;
    String id = n.getIdEntry() == null ? "" : n.getIdEntry().toLowerCase(Locale.ROOT);
    if (!pass && (id.contains("username") || id.contains("email"))) user = true;
    if (n.getAutofillId() != null) {
      if (pass && t.password == null) {
        t.password = n.getAutofillId();
        t.host = site;
        if (browser(t.pkg)) t.https = "https".equalsIgnoreCase(scheme);
      }
      if (user && t.user == null) {
        t.user = n.getAutofillId();
        t.userHost = site;
        if (browser(t.pkg) && !"https".equalsIgnoreCase(scheme)) t.mixed = true;
      }
    }
    for (int i = 0; i < n.getChildCount() && !t.mixed; i++)
      visit(n.getChildAt(i), t, site, scheme, depth + 1);
  }

  @Override
  public void onFillRequest(FillRequest request, CancellationSignal cancel, FillCallback callback) {
    try {
      long now = SystemClock.elapsedRealtime();
      REQUESTS.entrySet().removeIf(e -> now - e.getValue().created > 180000);
      if (REQUESTS.size() > 20) REQUESTS.clear();
      List<FillContext> contexts = request.getFillContexts();
      if (contexts.isEmpty()) {
        callback.onSuccess(null);
        return;
      }
      Target t = fields(contexts.get(contexts.size() - 1).getStructure());
      if (t == null) {
        callback.onSuccess(null);
        return;
      }
      t.cert = certificate(this, t.pkg);
      String token = UUID.randomUUID().toString();
      REQUESTS.put(token, t);
      Intent i =
          new Intent(this, MainActivity.class)
              .putExtra("fill_token", token)
              .setAction("android.service.autofill.action.AUTHENTICATE");
      int flags = PendingIntent.FLAG_CANCEL_CURRENT;
      if (Build.VERSION.SDK_INT >= 31) flags |= PendingIntent.FLAG_MUTABLE;
      PendingIntent p = PendingIntent.getActivity(this, token.hashCode(), i, flags);
      RemoteViews row = new RemoteViews(getPackageName(), android.R.layout.simple_list_item_1);
      row.setTextViewText(android.R.id.text1, "Unlock PassVault");
      AutofillId[] ids =
          t.user == null ? new AutofillId[] {t.password} : new AutofillId[] {t.user, t.password};
      callback.onSuccess(
          new FillResponse.Builder().setAuthentication(ids, p.getIntentSender(), row).build());
    } catch (Exception e) {
      callback.onSuccess(null);
    }
  }

  @Override
  public void onSaveRequest(SaveRequest request, SaveCallback callback) {
    callback.onFailure("Use Quick Add in PassVault to save a login.");
  }

  public static Dataset dataset(Context c, Target t, String title, String user, String password) {
    RemoteViews row = new RemoteViews(c.getPackageName(), android.R.layout.simple_list_item_1);
    row.setTextViewText(android.R.id.text1, title);
    Dataset.Builder b = new Dataset.Builder(row);
    if (t.user != null) b.setValue(t.user, AutofillValue.forText(user));
    b.setValue(t.password, AutofillValue.forText(password));
    return b.build();
  }
}
