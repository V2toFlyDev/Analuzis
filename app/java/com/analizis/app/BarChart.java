package com.analizis.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.TextPaint;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Gráficos de barras con los datos que ya guarda la app. Se dibujan aquí mismo, sin librerías.
 *
 * Dos usos:
 *  - {@link #setSolar}: una barra apilada por mes (autoconsumo, vertido y consumo de la red).
 *    Al tocar una barra se enseñan las cifras exactas de ese mes.
 *  - {@link #setSplit}: una barra horizontal con el reparto P1 · P2 · P3.
 */
public class BarChart extends View {

    private final float d;
    private final float sp;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);

    private final List<SolarMonth> solar = new ArrayList<>();
    private int selected = -1;
    private boolean split;
    private double k1, k2, k3;
    // Modo por horas: 24 valores (uno por hora del día), NaN donde no hay dato.
    private boolean hourMode;
    private double[] hourVals;
    private int hourDecimals = 2;
    private String hourUnit = "";
    private int cHours;

    private final int cAccent, cExport, cWarn, cMuted, cText, cLine;

    public BarChart(Context c) {
        super(c);
        d = c.getResources().getDisplayMetrics().density;
        sp = c.getResources().getDisplayMetrics().scaledDensity;
        cAccent = c.getColor(R.color.accent);
        cExport = c.getColor(R.color.chart_export);
        cWarn = c.getColor(R.color.warn);
        cMuted = c.getColor(R.color.muted);
        cText = c.getColor(R.color.text);
        cLine = c.getColor(R.color.line);
        setFocusable(true);
    }

    /** Meses de placas: se ordenan del más antiguo al más reciente (máximo 12). */
    public void setSolar(List<SolarMonth> months) {
        split = false;
        hourMode = false;
        solar.clear();
        if (months != null) solar.addAll(months);
        Collections.sort(solar, (a, b) -> a.month.compareTo(b.month));
        if (solar.size() > SolarMonth.YEAR_MONTHS) {
            List<SolarMonth> tail = new ArrayList<>(solar.subList(
                    solar.size() - SolarMonth.YEAR_MONTHS, solar.size()));
            solar.clear();
            solar.addAll(tail);
        }
        selected = -1;
        double self = 0, exp = 0, grid = 0;
        for (SolarMonth m : solar) {
            self += m.selfKwh;
            exp += m.exportKwh;
            grid += m.gridKwh;
        }
        setContentDescription(solar.isEmpty()
                ? "Sin meses guardados."
                : "Gráfico por mes: autoconsumo " + Fmt.kwhDec(self)
                + ", a la red " + Fmt.kwhDec(exp)
                + (grid > 0 ? ", de la red " + Fmt.kwhDec(grid) : "")
                + ". Toca una barra para ver las cifras de ese mes.");
        invalidate();
    }

    /** Reparto P1 · P2 · P3 de un consumo. */
    public void setSplit(double p1, double p2, double p3) {
        split = true;
        hourMode = false;
        k1 = Math.max(0, p1);
        k2 = Math.max(0, p2);
        k3 = Math.max(0, p3);
        solar.clear();
        selected = -1;
        double t = k1 + k2 + k3;
        setContentDescription("Reparto P1, P2 y P3: P1 " + pct(k1, t) + " %, "
                + Fmt.dec(k1, 0) + " kWh; P2 " + pct(k2, t) + " %, " + Fmt.dec(k2, 0)
                + " kWh; P3 " + pct(k3, t) + " %, " + Fmt.dec(k3, 0) + " kWh.");
        invalidate();
    }

    /** 24 valores, uno por hora del día (0–23); NaN donde no hay dato. */
    public void setHours(double[] values, int decimals, String unit, int color) {
        split = false;
        hourMode = true;
        hourVals = new double[24];
        for (int i = 0; i < 24; i++) {
            hourVals[i] = values != null && i < values.length ? values[i] : Double.NaN;
        }
        hourDecimals = decimals;
        hourUnit = unit == null ? "" : unit;
        cHours = color;
        solar.clear();
        selected = -1;
        setContentDescription("Gráfico por horas. Toca una barra para ver la cifra de esa hora.");
        invalidate();
    }

    private static int pct(double v, double total) {
        return total > 0 ? (int) Math.round(v / total * 100) : 0;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        if (split) drawSplit(canvas, w, h);
        else if (hourMode) drawHours(canvas, w, h);
        else drawSolar(canvas, w, h);
    }

    // ---------------- meses de placas ----------------

    private void drawSolar(Canvas canvas, int w, int h) {
        float detailH = 30 * d;          // dos líneas con las cifras del mes tocado
        float labelH = 24 * d;           // mes y año debajo de cada barra
        float chartBottom = h - detailH - labelH;
        float chartTop = 8 * d;
        float chartH = chartBottom - chartTop;

        double max = 0;
        for (SolarMonth m : solar) {
            max = Math.max(max, m.selfKwh + m.exportKwh + m.gridKwh);
        }
        if (solar.isEmpty() || max <= 0 || chartH < 20 * d) {
            drawSolarDetail(canvas, h, detailH);
            return;
        }

        int n = solar.size();
        float slot = (float) w / n;
        float barW = Math.min(slot * 0.62f, 26 * d);

        // Línea base.
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f, d));
        paint.setColor(cLine);
        canvas.drawLine(0, chartBottom, w, chartBottom, paint);

        paint.setStyle(Paint.Style.FILL);
        RectF r = new RectF();
        for (int i = 0; i < n; i++) {
            SolarMonth m = solar.get(i);
            float cx = slot * i + slot / 2f;
            float x0 = cx - barW / 2f;
            float y = chartBottom;
            y = stack(canvas, r, x0, barW, y, m.selfKwh, max, chartH, cAccent);
            y = stack(canvas, r, x0, barW, y, m.exportKwh, max, chartH, cExport);
            stack(canvas, r, x0, barW, y, m.gridKwh, max, chartH, cWarn);

            if (i == selected) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(1.5f * d);
                paint.setColor(cText);
                canvas.drawRect(x0 - 2 * d, chartTop - 2 * d, x0 + barW + 2 * d, chartBottom, paint);
                paint.setStyle(Paint.Style.FILL);
            }

            text.setTextAlign(Paint.Align.CENTER);
            text.setColor(i == selected ? cText : cMuted);
            text.setTextSize(9 * sp);
            text.setTypeface(i == selected ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            canvas.drawText(SolarMonth.monthName(monthOf(m.month)), cx, chartBottom + 10 * d, text);
            text.setTypeface(Typeface.DEFAULT);
            canvas.drawText(year2(m.month), cx, chartBottom + 20 * d, text);
        }
        drawSolarDetail(canvas, h, detailH);
    }

    private float stack(Canvas canvas, RectF r, float x0, float barW, float yBase,
                        double value, double max, float chartH, int color) {
        if (value <= 0) return yBase;
        float segH = (float) (value / max * chartH);
        if (segH < 1) segH = 1;
        r.set(x0, yBase - segH, x0 + barW, yBase);
        paint.setColor(color);
        canvas.drawRect(r, paint);
        return yBase - segH;
    }

    private void drawSolarDetail(Canvas canvas, int h, float detailH) {
        float y1 = h - detailH + 12 * d;
        float y2 = h - detailH + 26 * d;
        text.setTextAlign(Paint.Align.LEFT);
        text.setTypeface(Typeface.DEFAULT);
        text.setTextSize(11 * sp);
        if (selected < 0 || selected >= solar.size()) {
            text.setColor(cMuted);
            text.setTextSize(11 * sp);
            canvas.drawText(solar.isEmpty()
                    ? "Sin meses guardados."
                    : "Toca una barra para ver las cifras del mes.", 0, y1, text);
            return;
        }
        SolarMonth m = solar.get(selected);
        text.setColor(cText);
        canvas.drawText(SolarMonth.monthLabel(m.month) + " · autoconsumo " + Fmt.kwhDec(m.selfKwh),
                0, y1, text);
        String second = "a la red " + Fmt.kwhDec(m.exportKwh);
        if (m.gridKwh > 0) second += " · de la red " + Fmt.kwhDec(m.gridKwh);
        text.setColor(cMuted);
        canvas.drawText(second, 0, y2, text);
    }

    private static int monthOf(String month) {
        if (month == null || month.length() < 7) return 0;
        try {
            return Integer.parseInt(month.substring(5, 7));
        } catch (Exception e) {
            return 0;
        }
    }

    /** «2026-11» → «26». */
    private static String year2(String month) {
        return month != null && month.length() >= 4 ? month.substring(2, 4) : "";
    }

    // ---------------- reparto P1 · P2 · P3 ----------------

    private void drawSplit(Canvas canvas, int w, int h) {
        double total = k1 + k2 + k3;
        float barH = 18 * d;
        float top = 2 * d;
        int[] colors = {cWarn, cExport, cAccent};
        double[] vals = {k1, k2, k3};
        String[] names = {"P1", "P2", "P3"};

        RectF r = new RectF();
        paint.setStyle(Paint.Style.FILL);
        if (total > 0) {
            float x = 0;
            for (int i = 0; i < 3; i++) {
                float seg = (float) (vals[i] / total * w);
                if (seg <= 0) continue;
                r.set(x, top, x + seg, top + barH);
                paint.setColor(colors[i]);
                canvas.drawRect(r, paint);
                x += seg;
            }
        } else {
            paint.setColor(cLine);
            canvas.drawRect(0, top, w, top + barH, paint);
        }

        float col = (float) w / 3;
        text.setTextAlign(Paint.Align.LEFT);
        float dot = 7 * d;
        for (int i = 0; i < 3; i++) {
            float cx = col * i;
            float cy = top + barH + 12 * d;
            paint.setColor(colors[i]);
            canvas.drawCircle(cx + dot / 2, cy, dot / 2, paint);

            text.setColor(cText);
            text.setTextSize(11 * sp);
            text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            canvas.drawText(names[i] + " " + pct(vals[i], total) + "%", cx + dot + 4 * d,
                    cy + 4 * d, text);

            text.setTypeface(Typeface.DEFAULT);
            text.setColor(cMuted);
            text.setTextSize(10 * sp);
            canvas.drawText(Fmt.dec(vals[i], 0) + " kWh", cx + dot + 4 * d,
                    cy + 16 * d, text);
        }
    }

    // ---------------- por horas ----------------

    private void drawHours(Canvas canvas, int w, int h) {
        float detailH = 18 * d;
        float labelH = 16 * d;
        float chartBottom = h - detailH - labelH;
        float chartTop = 6 * d;
        float chartH = chartBottom - chartTop;

        double max = 0;
        boolean any = false;
        for (double v : hourVals) {
            if (Double.isNaN(v)) continue;
            any = true;
            if (v > max) max = v;
        }
        if (!any || max <= 0 || chartH < 10 * d) {
            drawHoursDetail(canvas, h, detailH);
            return;
        }

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f, d));
        paint.setColor(cLine);
        canvas.drawLine(0, chartBottom, w, chartBottom, paint);

        float slot = (float) w / 24f;
        float barW = slot * 0.66f;
        RectF r = new RectF();
        for (int i = 0; i < 24; i++) {
            double v = hourVals[i];
            if (Double.isNaN(v) || v <= 0) continue;
            float bh = (float) (v / max * chartH);
            if (bh < 1) bh = 1;
            float x0 = slot * i + (slot - barW) / 2f;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(cHours);
            r.set(x0, chartBottom - bh, x0 + barW, chartBottom);
            canvas.drawRect(r, paint);
            if (i == selected) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(1.5f * d);
                paint.setColor(cText);
                canvas.drawRect(x0 - 1 * d, chartTop - 2 * d, x0 + barW + 1 * d, chartBottom, paint);
            }
        }

        text.setTextAlign(Paint.Align.CENTER);
        text.setTextSize(9 * sp);
        text.setTypeface(Typeface.DEFAULT);
        for (int i = 0; i < 24; i += 3) {
            text.setColor(i == selected ? cText : cMuted);
            canvas.drawText(String.valueOf(i), slot * i + slot / 2f, chartBottom + 11 * d, text);
        }
        drawHoursDetail(canvas, h, detailH);
    }

    private void drawHoursDetail(Canvas canvas, int h, float detailH) {
        float y = h - detailH + 12 * d;
        text.setTextAlign(Paint.Align.LEFT);
        text.setTypeface(Typeface.DEFAULT);
        text.setTextSize(11 * sp);
        text.setColor(cMuted);
        if (selected < 0 || selected > 23) {
            canvas.drawText("Toca una barra para ver esa hora.", 0, y, text);
            return;
        }
        double v = hourVals[selected];
        text.setColor(cText);
        canvas.drawText("Hora " + selected + " · " + (Double.isNaN(v) ? "sin dato"
                : Fmt.dec(v, hourDecimals) + " " + hourUnit), 0, y, text);
    }

    // ---------------- toque en una barra ----------------

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (split) return super.onTouchEvent(e);
        int n = hourMode ? 24 : solar.size();
        if (n == 0) return super.onTouchEvent(e);
        if (e.getAction() == MotionEvent.ACTION_UP) {
            if (getWidth() > 0) {
                int i = (int) (e.getX() / ((float) getWidth() / n));
                if (i < 0) i = 0;
                if (i >= n) i = n - 1;
                if (i != selected) {
                    selected = i;
                    invalidate();
                }
                performClick();
            }
            return true;
        }
        return e.getAction() == MotionEvent.ACTION_DOWN || super.onTouchEvent(e);
    }

    @Override
    public boolean performClick() {
        super.performClick();
        return true;
    }
}
