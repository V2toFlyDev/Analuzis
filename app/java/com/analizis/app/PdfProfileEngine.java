package com.analizis.app;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Motor de los perfiles de lectura: reconoce de qué comercializadora es un PDF y rellena los
 * campos que el perfil declara.
 *
 * No calcula nada: escribe valores en el mismo `BillData` que el lector genérico, con las
 * mismas unidades y rangos. El cuadre de la factura sigue siendo el que decide si esos precios
 * valen, así que un perfil malo no puede colar un precio: como mucho, no cuadra y se descarta.
 */
public final class PdfProfileEngine {

    /** Caracteres que se miran detrás del ancla. Suficiente para una tabla de tres columnas. */
    private static final int WINDOW = 220;

    private static final Pattern DATE = Pattern.compile(
            "(\\d{1,2})/(\\d{1,2})/(\\d{4})|(\\d{4})-(\\d{2})-(\\d{2})");

    private static final Pattern NUMBER = Pattern.compile("\\d+(?:[.,]\\d+)*");

    private PdfProfileEngine() {
    }

    /**
     * Perfil que reconoce el texto, o null. Se puntúa cuántas firmas aparecen; si ninguna
     * aparece o empatan dos perfiles, no se adivina: lo elige la persona en la revisión.
     */
    public static PdfProfile match(String raw, List<PdfProfile> profiles) {
        if (raw == null || profiles == null || profiles.isEmpty()) return null;
        String t = plain(raw);
        if (t.isEmpty()) return null;

        PdfProfile best = null;
        int bestScore = 0;
        boolean tie = false;
        for (PdfProfile p : profiles) {
            if (p == null) continue;
            int score = 0;
            for (String d : p.detect) {
                String s = plain(d);
                if (!s.isEmpty() && t.contains(s)) score++;
            }
            if (score == 0) continue;
            if (score > bestScore) {
                bestScore = score;
                best = p;
                tie = false;
            } else if (score == bestScore) {
                tie = true;
            }
        }
        return tie ? null : best;
    }

    /**
     * Aplica el perfil sobre una factura ya rellenada por el lector genérico. Un campo sin
     * regla no se toca; un valor fuera de rango tampoco.
     */
    public static void apply(BillData b, String raw, PdfProfile profile) {
        if (b == null || profile == null || profile.rules.isEmpty()) return;
        String t = PdfPrices.norm(raw == null ? "" : raw);
        if (t.trim().isEmpty()) return;

        boolean pe = false, pp1 = false, pp2 = false, tax = false, iee = false;

        for (PdfRule r : profile.rules) {
            if (r == null || !r.valid()) continue;
            if (r.field == PdfField.PERIOD) {
                LocalDate[] d = period(t, r);
                if (d != null) {
                    b.from = d[0].toString();
                    b.to = d[1].toString();
                    b.invoiceDays = (int) ChronoUnit.DAYS.between(d[0], d[1]) + 1;
                }
                continue;
            }
            Double v = value(t, r);
            if (v == null || !r.field.accepts(v)) continue;
            r.field.set(b, v);
            if (r.field == PdfField.PE) pe = true;
            else if (r.field == PdfField.PP1) pp1 = true;
            else if (r.field == PdfField.PP2) pp2 = true;
            else if (r.field == PdfField.TAXKWH) tax = true;
            else if (r.field == PdfField.IEE) iee = true;
        }

        // El perfil declara el concepto («este texto es el precio de la energía»), no una
        // línea concreta: si da la energía, también es el precio vigente. Sin esto, un precio
        // corregido no llegaría al comparador, que reprecia con el vigente. En una factura con
        // el mes partido, el ancla del perfil apunta a la tarifa nueva, que es la que vale.
        if (pe) b.peNow = b.pe;
        if (pp1) b.pp1Now = b.pp1;
        if (pp2) b.pp2Now = b.pp2;
        // «Mínimo comunitario»: el lector genérico deja el impuesto eléctrico a 0 cuando la
        // factura lo cobra por kWh, para no cobrarlo dos veces. Un perfil hace lo mismo.
        if (tax && !iee) b.iee = 0;
    }

    // ------------------------- valores -------------------------

    private static Double value(String t, PdfRule r) {
        if (r.kind == PdfRule.Kind.REGEX) return regexValue(t, r);
        return labelValue(t, r.field, r.text);
    }

    private static Double labelValue(String t, PdfField field, String label) {
        String anchor = label == null ? "" : label.trim();
        if (anchor.isEmpty()) return null;
        Matcher m = Pattern.compile(Pattern.quote(anchor), Pattern.CASE_INSENSITIVE).matcher(t);
        int from = 0;
        while (from <= t.length() && m.find(from)) {
            int start = m.end();
            int end = Math.min(t.length(), start + WINDOW);
            Double v = field.unit.isPrice()
                    ? priceAfter(t, field, start, end)
                    : amountBefore(t, field.unit, start, end);
            if (v != null && field.accepts(v)) return v;
            from = Math.max(m.end(), m.start() + 1);
        }
        return null;
    }

    /** El primer precio válido que aparece tras el ancla, pegado a su unidad. */
    private static Double priceAfter(String t, PdfField field, int from, int to) {
        for (int[] span : PdfPrices.spans(t, field.unit.unitRegex)) {
            if (span[0] < from || span[0] > to) continue;
            Double v = PdfPrices.closest(t, span[0], span[1]);
            if (v != null && field.accepts(v)) return v;
        }
        return null;
    }

    /** La cantidad que va justo delante de la unidad («312 kWh» → 312). */
    private static Double amountBefore(String t, PdfField.Unit unit, int from, int to) {
        if (unit.afterRegex == null) return null;
        Matcher m = Pattern.compile(unit.afterRegex, Pattern.CASE_INSENSITIVE).matcher(t);
        m.region(Math.max(0, from), Math.min(t.length(), to));
        if (!m.find()) return null;
        return unit == PdfField.Unit.KWH ? PdfPrices.kwhNum(m.group(1)) : PdfPrices.num(m.group(1));
    }

    private static Double regexValue(String t, PdfRule r) {
        try {
            Matcher m = Pattern.compile(r.text, Pattern.CASE_INSENSITIVE).matcher(t);
            if (!m.find() || m.groupCount() < 1) return null;
            String g = m.group(1);
            if (g == null || g.trim().isEmpty()) return null;
            return r.field.unit == PdfField.Unit.KWH
                    ? PdfPrices.kwhNum(g)
                    : PdfPrices.num(g);
        } catch (Exception e) {
            return null;
        }
    }

    private static LocalDate[] period(String t, PdfRule r) {
        String text;
        if (r.kind == PdfRule.Kind.REGEX) {
            try {
                Matcher m = Pattern.compile(r.text, Pattern.CASE_INSENSITIVE).matcher(t);
                if (!m.find()) return null;
                text = m.groupCount() >= 1 && m.group(1) != null
                        ? m.group(1)
                        : t.substring(m.start(), m.end());
            } catch (Exception e) {
                return null;
            }
        } else {
            Matcher l = Pattern.compile(Pattern.quote(r.text.trim()), Pattern.CASE_INSENSITIVE)
                    .matcher(t);
            if (!l.find()) return null;
            text = t.substring(l.end(), Math.min(t.length(), l.end() + WINDOW));
        }
        return dates(text);
    }

    /** Las dos primeras fechas del texto. Si la segunda es anterior, no es un periodo. */
    static LocalDate[] dates(String text) {
        LocalDate first = null;
        Matcher m = DATE.matcher(text);
        while (m.find()) {
            LocalDate d = date(m);
            if (d == null) continue;
            if (first == null) {
                first = d;
                continue;
            }
            if (d.isBefore(first)) return null;
            return new LocalDate[]{first, d};
        }
        return null;
    }

    private static LocalDate date(Matcher m) {
        try {
            if (m.group(4) != null) {
                return LocalDate.of(Integer.parseInt(m.group(4)), Integer.parseInt(m.group(5)),
                        Integer.parseInt(m.group(6)));
            }
            return LocalDate.of(Integer.parseInt(m.group(3)), Integer.parseInt(m.group(2)),
                    Integer.parseInt(m.group(1)));
        } catch (Exception e) {
            return null;
        }
    }

    // ------------------------- aprendizaje -------------------------

    /**
     * Ancla que explica un valor corregido: las palabras que tiene delante en el texto del PDF.
     * Devuelve null si el valor no aparece o aparece más de una vez (entonces no se puede
     * aprender sin adivinar).
     */
    public static String locateAnchor(String raw, PdfField field, double value) {
        if (raw == null || field == null || field == PdfField.PERIOD) return null;
        if (countValue(raw, field, value) != 1) return null;
        String t = PdfPrices.norm(raw);
        Matcher m = NUMBER.matcher(t);
        while (m.find()) {
            if (!sameValue(field, number(field, m.group()), value)) continue;
            String anchor = anchorBefore(t, m.start(), 5);
            return anchor.isEmpty() ? null : anchor;
        }
        return null;
    }

    /** Cuántas veces aparece ese valor en el texto. Sirve para explicar por qué no se aprende. */
    public static int countValue(String raw, PdfField field, double value) {
        if (raw == null || field == null) return 0;
        String t = PdfPrices.norm(raw);
        Matcher m = NUMBER.matcher(t);
        int n = 0;
        while (m.find()) {
            if (sameValue(field, number(field, m.group()), value)) n++;
        }
        return n;
    }

    /** Ancla de un periodo: las palabras antes de su primera fecha. */
    public static String locatePeriodAnchor(String raw, String fromIso) {
        if (raw == null || fromIso == null || fromIso.trim().isEmpty()) return null;
        LocalDate want;
        try {
            want = LocalDate.parse(fromIso.trim());
        } catch (Exception e) {
            return null;
        }
        String t = PdfPrices.norm(raw);
        Matcher m = DATE.matcher(t);
        int found = -1;
        while (m.find()) {
            LocalDate d = date(m);
            if (d == null || !d.equals(want)) continue;
            if (found >= 0) return null;
            found = m.start();
        }
        if (found < 0) return null;
        String anchor = anchorBefore(t, found, 3);
        return anchor.isEmpty() ? null : anchor;
    }

    private static double number(PdfField field, String token) {
        return field.unit == PdfField.Unit.KWH ? PdfPrices.kwhNum(token) : PdfPrices.num(token);
    }

    private static boolean sameValue(PdfField field, double a, double b) {
        if (field.unit == PdfField.Unit.KWH) return Math.round(a) == Math.round(b);
        return Math.abs(a - b) <= Math.max(1e-7, Math.abs(b) * 1e-6);
    }

    /** Texto normalizado y en minúsculas, para comparar firmas y anclas. */
    static String plain(String s) {
        return PdfPrices.norm(s == null ? "" : s).toLowerCase(Locale.ROOT);
    }

    /**
     * El ancla que sale de tocar un valor: las últimas palabras no numéricas que tiene delante
     * (hasta cinco; una sola para el periodo, que son dos fechas). Nunca incluye importes, que
     * cambian cada mes y dejarían la regla inservible.
     */
    public static String anchorBefore(String text, int offset, int maxWords) {
        if (text == null || offset <= 0) return "";
        String before = text.substring(0, Math.min(offset, text.length()));
        String[] words = before.split("\\s+");
        List<String> picked = new java.util.ArrayList<>();
        for (int i = words.length - 1; i >= 0 && picked.size() < maxWords; i--) {
            String w = words[i].trim();
            if (w.isEmpty()) continue;
            if (w.matches(".*\\d.*") || w.contains("€") || w.contains("%")
                    || w.contains("/") || w.length() <= 1) {
                break;
            }
            // Un punto final es fin de frase: el ancla no cruza a la anterior.
            if (w.endsWith(".") && !picked.isEmpty()) break;
            w = w.replaceAll("[.,:;]+$", "");
            if (w.isEmpty()) break;
            picked.add(0, w);
        }
        StringBuilder out = new StringBuilder();
        for (String w : picked) {
            if (out.length() > 0) out.append(' ');
            out.append(w);
        }
        return out.toString();
    }
}
