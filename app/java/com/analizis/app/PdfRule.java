package com.analizis.app;

import java.util.regex.Pattern;

/**
 * Una regla de un perfil de lectura: qué texto (o expresión regular) dice el valor de un campo.
 *
 * En las reglas de texto la unidad la pone el campo, no la regla: el ancla solo dice dónde
 * mirar. En las de expresión regular, el valor es el grupo 1, para las facturas que no tienen
 * una etiqueta clara.
 */
public final class PdfRule {

    public enum Kind {
        LABEL,
        REGEX
    }

    public Kind kind = Kind.LABEL;
    public PdfField field = PdfField.PE;
    /** Texto del ancla (sin distinguir mayúsculas) o expresión regular con el grupo 1. */
    public String text = "";

    public PdfRule() {
    }

    public PdfRule(Kind kind, PdfField field, String text) {
        this.kind = kind;
        this.field = field;
        this.text = text == null ? "" : text;
    }

    /** Una regla sin campo, sin texto o con una expresión que no compila no se aplica. */
    public boolean valid() {
        if (field == null || text == null || text.trim().isEmpty()) return false;
        if (kind != Kind.REGEX) return true;
        try {
            Pattern.compile(text);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public String describe() {
        return field.label + " · " + (kind == Kind.REGEX ? "regex " : "«") + text
                + (kind == Kind.REGEX ? "" : "»");
    }
}
