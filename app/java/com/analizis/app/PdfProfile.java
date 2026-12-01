package com.analizis.app;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Un perfil de lectura de una comercializadora: unas firmas para reconocer sus PDFs y una
 * lista de reglas que dicen, para cada campo, qué texto lo precede.
 *
 * Se guarda como datos, no como código: añadir una comercializadora nueva no obliga a tocar
 * el lector ni a publicar una versión. Sin reglas para un campo, ese campo se queda como lo
 * dejó el lector genérico.
 */
public final class PdfProfile {

    public String id = "";
    public String supplier = "";
    /** Cadenas que aparecen siempre en ese formato (nombre, NIF, web, un texto fijo). */
    public final List<String> detect = new ArrayList<>();
    public final List<PdfRule> rules = new ArrayList<>();
    public long createdAt;
    public long updatedAt;

    public PdfProfile() {
    }

    public PdfProfile(String supplier) {
        this.id = newId();
        this.supplier = supplier == null ? "" : supplier.trim();
        this.createdAt = System.currentTimeMillis();
        this.updatedAt = this.createdAt;
    }

    public static String newId() {
        return "pdf-" + System.currentTimeMillis() + "-" + (int) (Math.random() * 1000);
    }

    /**
     * Aprende un dato: añade la regla o sustituye la que hubiera de ese campo. Aprender un dato
     * no borra los demás.
     */
    public void learn(PdfField field, String anchor) {
        if (field == null || anchor == null || anchor.trim().isEmpty()) return;
        for (PdfRule r : rules) {
            if (r.field == field) {
                r.kind = PdfRule.Kind.LABEL;
                r.text = anchor.trim();
                return;
            }
        }
        rules.add(new PdfRule(PdfRule.Kind.LABEL, field, anchor.trim()));
    }

    // ------------------------- JSON -------------------------

    public String toJson() {
        return Json.write(toMap());
    }

    private Map<String, Object> toMap() {
        Map<String, Object> o = new LinkedHashMap<>();
        o.put("id", id);
        o.put("supplier", supplier);
        List<Object> sig = new ArrayList<>();
        for (String d : detect) sig.add(d);
        o.put("detect", sig);
        List<Object> rs = new ArrayList<>();
        for (PdfRule r : rules) {
            if (r == null || r.field == null) continue;
            Map<String, Object> m = new LinkedHashMap<>();
            boolean regex = r.kind == PdfRule.Kind.REGEX;
            m.put("kind", regex ? "regex" : "label");
            m.put("field", r.field.name().toLowerCase(Locale.ROOT));
            m.put(regex ? "pattern" : "label", r.text);
            rs.add(m);
        }
        o.put("rules", rs);
        o.put("createdAt", createdAt);
        o.put("updatedAt", updatedAt);
        return o;
    }

    public static PdfProfile fromJson(String json) {
        Map<String, Object> m = Json.map(Json.parse(json));
        if (m.isEmpty()) return null;
        PdfProfile p = new PdfProfile();
        p.id = Json.str(m.get("id"));
        p.supplier = Json.str(m.get("supplier"));
        for (Object d : Json.list(m.get("detect"))) {
            String s = Json.str(d).trim();
            if (!s.isEmpty()) p.detect.add(s);
        }
        for (Object o : Json.list(m.get("rules"))) {
            Map<String, Object> r = Json.map(o);
            PdfField field = PdfField.of(Json.str(r.get("field")));
            if (field == null) continue;
            boolean regex = "regex".equalsIgnoreCase(Json.str(r.get("kind")));
            String text = regex ? Json.str(r.get("pattern")) : Json.str(r.get("label"));
            if (text.trim().isEmpty()) continue;
            p.rules.add(new PdfRule(regex ? PdfRule.Kind.REGEX : PdfRule.Kind.LABEL, field, text));
        }
        p.createdAt = (long) Json.num(m.get("createdAt"));
        p.updatedAt = (long) Json.num(m.get("updatedAt"));
        if (p.id.isEmpty()) p.id = newId();
        return p;
    }

    public static List<PdfProfile> listFromJson(String json) {
        List<PdfProfile> out = new ArrayList<>();
        for (Object o : Json.list(Json.parse(json))) {
            PdfProfile p = o instanceof Map ? fromJson(Json.write(o)) : null;
            if (p != null && !p.supplier.trim().isEmpty()) out.add(p);
        }
        return out;
    }

    public static String listToJson(List<PdfProfile> all) {
        List<Object> out = new ArrayList<>();
        if (all != null) {
            for (PdfProfile p : all) {
                if (p != null) out.add(p.toMap());
            }
        }
        return Json.write(out);
    }
}
