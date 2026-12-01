package com.analizis.app;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * JSON mínimo para guardar los perfiles de lectura: objetos, listas, textos, números y
 * booleanos. No se usa `org.json` porque en el harness de escritorio de `android.jar` es un
 * stub y el motor de perfiles se quedaría sin pruebas; el lector de PDF ya se escribió a mano
 * por el mismo motivo.
 *
 * Lo que entra es lo que se escribió: nada de fechas ni objetos raros, solo los tipos de arriba.
 */
final class Json {

    private Json() {
    }

    static String write(Object value) {
        StringBuilder out = new StringBuilder();
        write(out, value);
        return out.toString();
    }

    /** Devuelve Map, List, String, Double, Boolean o null. Si el texto no es JSON, null. */
    static Object parse(String text) {
        if (text == null || text.trim().isEmpty()) return null;
        try {
            Reader r = new Reader(text);
            Object v = r.value();
            r.skip();
            return v;
        } catch (Exception e) {
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> map(Object v) {
        return v instanceof Map ? (Map<String, Object>) v : new LinkedHashMap<>();
    }

    @SuppressWarnings("unchecked")
    static List<Object> list(Object v) {
        return v instanceof List ? (List<Object>) v : new ArrayList<>();
    }

    static String str(Object v) {
        return v == null ? "" : String.valueOf(v);
    }

    static double num(Object v) {
        if (v instanceof Number) return ((Number) v).doubleValue();
        try {
            return Double.parseDouble(str(v).trim());
        } catch (Exception e) {
            return 0;
        }
    }

    static boolean bool(Object v) {
        return v instanceof Boolean ? (Boolean) v : "true".equals(str(v));
    }

    // ------------------------- escritura -------------------------

    private static void write(StringBuilder out, Object v) {
        if (v == null) {
            out.append("null");
        } else if (v instanceof String) {
            quote(out, (String) v);
        } else if (v instanceof Boolean) {
            out.append(((Boolean) v) ? "true" : "false");
        } else if (v instanceof Number) {
            double d = ((Number) v).doubleValue();
            // Los precios van con seis decimales; un entero se escribe sin «.0».
            if (d == Math.rint(d) && Math.abs(d) < 1e15) out.append((long) d);
            else out.append(d);
        } else if (v instanceof Map) {
            out.append('{');
            boolean first = true;
            for (Map.Entry<?, ?> e : ((Map<?, ?>) v).entrySet()) {
                if (!first) out.append(',');
                first = false;
                quote(out, String.valueOf(e.getKey()));
                out.append(':');
                write(out, e.getValue());
            }
            out.append('}');
        } else if (v instanceof List) {
            out.append('[');
            boolean first = true;
            for (Object o : (List<?>) v) {
                if (!first) out.append(',');
                first = false;
                write(out, o);
            }
            out.append(']');
        } else {
            quote(out, String.valueOf(v));
        }
    }

    private static void quote(StringBuilder out, String s) {
        out.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"':
                    out.append("\\\"");
                    break;
                case '\\':
                    out.append("\\\\");
                    break;
                case '\n':
                    out.append("\\n");
                    break;
                case '\r':
                    out.append("\\r");
                    break;
                case '\t':
                    out.append("\\t");
                    break;
                default:
                    if (c < 0x20) out.append(String.format("\\u%04x", (int) c));
                    else out.append(c);
            }
        }
        out.append('"');
    }

    // ------------------------- lectura -------------------------

    private static final class Reader {
        private final String s;
        private int i;

        Reader(String s) {
            this.s = s;
        }

        void skip() {
            while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++;
        }

        Object value() {
            skip();
            if (i >= s.length()) return null;
            char c = s.charAt(i);
            if (c == '{') return object();
            if (c == '[') return array();
            if (c == '"') return string();
            if (s.startsWith("true", i)) {
                i += 4;
                return Boolean.TRUE;
            }
            if (s.startsWith("false", i)) {
                i += 5;
                return Boolean.FALSE;
            }
            if (s.startsWith("null", i)) {
                i += 4;
                return null;
            }
            return number();
        }

        private Map<String, Object> object() {
            Map<String, Object> out = new LinkedHashMap<>();
            i++;   // {
            while (true) {
                skip();
                if (i >= s.length()) return out;
                if (s.charAt(i) == '}') {
                    i++;
                    return out;
                }
                if (s.charAt(i) == ',') {
                    i++;
                    continue;
                }
                if (s.charAt(i) != '"') return out;
                String key = string();
                skip();
                if (i < s.length() && s.charAt(i) == ':') i++;
                out.put(key, value());
            }
        }

        private List<Object> array() {
            List<Object> out = new ArrayList<>();
            i++;   // [
            while (true) {
                skip();
                if (i >= s.length()) return out;
                char c = s.charAt(i);
                if (c == ']') {
                    i++;
                    return out;
                }
                if (c == ',') {
                    i++;
                    continue;
                }
                out.add(value());
            }
        }

        private String string() {
            StringBuilder out = new StringBuilder();
            i++;   // "
            while (i < s.length()) {
                char c = s.charAt(i++);
                if (c == '"') return out.toString();
                if (c != '\\') {
                    out.append(c);
                    continue;
                }
                if (i >= s.length()) return out.toString();
                char e = s.charAt(i++);
                switch (e) {
                    case 'n':
                        out.append('\n');
                        break;
                    case 'r':
                        out.append('\r');
                        break;
                    case 't':
                        out.append('\t');
                        break;
                    case 'b':
                        out.append('\b');
                        break;
                    case 'f':
                        out.append('\f');
                        break;
                    case 'u':
                        if (i + 4 <= s.length()) {
                            try {
                                out.append((char) Integer.parseInt(s.substring(i, i + 4), 16));
                            } catch (Exception ignored) {
                            }
                            i += 4;
                        }
                        break;
                    default:
                        out.append(e);
                }
            }
            return out.toString();
        }

        private Double number() {
            int start = i;
            while (i < s.length()) {
                char c = s.charAt(i);
                if (c == '-' || c == '+' || c == '.' || c == 'e' || c == 'E'
                        || (c >= '0' && c <= '9')) {
                    i++;
                } else {
                    break;
                }
            }
            if (i == start) {
                i++;   // un carácter inesperado: se salta para no quedarse en bucle
                return null;
            }
            try {
                return Double.parseDouble(s.substring(start, i));
            } catch (Exception e) {
                return null;
            }
        }
    }
}
