// SPDX-License-Identifier: GPL-3.0-only
// PassVault – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package com.jonjackson.passvault;

import android.content.Context;
import android.graphics.*;
import android.view.View;

public final class MarkView extends View {
  private final Paint p = new Paint(3);
  private final String kind;
  private final int color;

  public MarkView(Context c, String kind, int color) {
    super(c);
    this.kind = kind;
    this.color = color;
    setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
  }

  @Override
  protected void onDraw(Canvas canvas) {
    super.onDraw(canvas);
    canvas.save();
    canvas.scale(getWidth() / 100f, getHeight() / 100f);
    p.setStrokeWidth(5);
    p.setStrokeCap(Paint.Cap.ROUND);
    p.setStrokeJoin(Paint.Join.ROUND);
    p.setColor(color);
    p.setStyle(Paint.Style.STROKE);
    if (kind.equals("shield")) {
      Path s = new Path();
      s.moveTo(50, 10);
      s.lineTo(82, 23);
      s.lineTo(82, 49);
      s.cubicTo(82, 70, 68, 84, 50, 92);
      s.cubicTo(32, 84, 18, 70, 18, 49);
      s.lineTo(18, 23);
      s.close();
      canvas.drawPath(s, p);
      canvas.drawCircle(50, 44, 9, p);
      canvas.drawLine(50, 53, 50, 68, p);
    } else if (kind.equals("vault")) {
      canvas.drawRoundRect(15, 15, 85, 85, 17, 17, p);
      canvas.drawCircle(50, 50, 18, p);
      for (int i = 0; i < 4; i++) {
        double a = Math.PI * i / 2;
        canvas.drawLine(
            (float) (50 + Math.cos(a) * 18),
            (float) (50 + Math.sin(a) * 18),
            (float) (50 + Math.cos(a) * 29),
            (float) (50 + Math.sin(a) * 29),
            p);
      }
    } else if (kind.equals("star")) {
      Path s = new Path();
      for (int i = 0; i < 10; i++) {
        double a = Math.PI * i / 5 - Math.PI / 2;
        float r = i % 2 == 0 ? 37 : 17;
        float x = 50 + (float) Math.cos(a) * r, y = 50 + (float) Math.sin(a) * r;
        if (i == 0) s.moveTo(x, y);
        else s.lineTo(x, y);
      }
      s.close();
      canvas.drawPath(s, p);
    } else if (kind.equals("key")) {
      canvas.drawCircle(34, 35, 20, p);
      canvas.drawLine(49, 50, 82, 83, p);
      canvas.drawLine(66, 67, 77, 56, p);
      canvas.drawLine(75, 76, 86, 65, p);
    } else if (kind.equals("settings")) {
      canvas.drawCircle(50, 50, 14, p);
      canvas.drawCircle(50, 50, 29, p);
      for (int i = 0; i < 8; i++) {
        double a = Math.PI * i / 4;
        canvas.drawLine(
            50 + (float) Math.cos(a) * 29,
            50 + (float) Math.sin(a) * 29,
            50 + (float) Math.cos(a) * 40,
            50 + (float) Math.sin(a) * 40,
            p);
      }
    } else if (kind.equals("plus")) {
      canvas.drawLine(50, 22, 50, 78, p);
      canvas.drawLine(22, 50, 78, 50, p);
    } else if (kind.equals("search")) {
      canvas.drawCircle(42, 42, 24, p);
      canvas.drawLine(59, 59, 82, 82, p);
    } else if (kind.equals("lock")) {
      canvas.drawRoundRect(24, 43, 76, 85, 8, 8, p);
      canvas.drawArc(32, 14, 68, 66, 180, 180, false, p);
      canvas.drawLine(50, 60, 50, 69, p);
    } else if (kind.equals("copy")) {
      canvas.drawRoundRect(34, 30, 82, 85, 7, 7, p);
      canvas.drawLine(66, 18, 20, 18, p);
      canvas.drawLine(20, 18, 20, 68, p);
    } else if (kind.equals("back")) {
      canvas.drawLine(63, 20, 32, 50, p);
      canvas.drawLine(32, 50, 63, 80, p);
    }
    canvas.restore();
  }
}
