package com.analizis.app;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Datos hora a hora de un año: el consumo de Datadis o el precio de ESIOS.
 *
 * No usa nada de Android, para poder probarlo fuera del móvil. Cada año tiene un fichero de
 * texto en `filesDir/hourly` (`consumo-2026.csv`, `precio-2026.csv`, `excedente-2026.csv`),
 * con una línea por hora con dato: `MM-DD;HH;valor`. La hora es la de inicio (0–23).
 *
 * El consumo y el precio se guardan al descargarlos porque Datadis no deja repetir la misma
 * consulta hasta pasadas 24 horas. Al guardar se mezcla con lo que ya hubiera del año: la
 * descarga de 12 meses puede caer en dos años naturales y no debe borrar meses antiguos.
 */
public class Hourly {

    public static final String CONSUMO = "consumo";
    public static final String PRECIO = "precio";
    public static final String EXCEDENTE = "excedente";

    public final int year;
    /** Horas del año (8.760; 8.784 si es bisiesto). */
    public final int hours;
    private final double[] v;   // NaN = sin dato
    public int points;

    public Hourly(int year) {
        this.year = year;
        this.hours = hoursInYear(year);
        this.v = new double[hours];
        Arrays.fill(v, Double.NaN);
    }

    public static int hoursInYear(int year) {
        return LocalDate.of(year, 1, 1).lengthOfYear() * 24;
    }

    /**
     * Duración de cada lectura de Datadis, en horas: 1 si da una por hora, 0,25 si da cuatro
     * (15 minutos) o 0,5 si da dos. Se mira el hueco más corto entre las horas de fin.
     */
    public static double readingHours(java.util.Collection<Double> endTimes) {
        if (endTimes == null || endTimes.isEmpty()) return 1.0;
        java.util.TreeSet<Double> times = new java.util.TreeSet<>();
        for (Double h : endTimes) {
            // 24:00 es el fin del día, no una hora más.
            if (h != null && h >= 0 && h < 24) times.add(h);
        }
        double dur = 1.0;
        Double prev = null;
        for (double t : times) {
            if (prev != null) {
                double gap = t - prev;
                if (gap > 1e-9 && gap < dur) dur = gap;
            }
            prev = t;
        }
        if (dur >= 0.24 && dur < 0.26) return 0.25;
        if (dur >= 0.49 && dur < 0.51) return 0.5;
        if (dur >= 0.74 && dur < 0.76) return 0.75;
        return 1.0;
    }

    /**
     * Hora (0–23) a la que va una lectura que acaba en {@code end} y dura {@code duration}.
     * Datadis da la hora de fin: la lectura de 12:00 a 12:15 acaba en 12,25 y va a la hora 12.
     */
    public static int hourBucket(double end, double duration) {
        if (duration <= 0) duration = 1.0;
        return (int) Math.floor(Math.max(0, end - duration));
    }

    /** Último día con algún dato, o null si no hay ninguno. */
    public LocalDate lastDay() {
        LocalDate start = LocalDate.of(year, 1, 1);
        for (int i = v.length - 1; i >= 0; i--) {
            if (!Double.isNaN(v[i])) return start.plusDays(i / 24);
        }
        return null;
    }

    private static int index(LocalDate d, int hour) {
        return (d.getDayOfYear() - 1) * 24 + hour;
    }

    /** Suma un valor a esa hora (las lecturas de 15 minutos caen en la misma hora y se suman). */
    public void add(LocalDate d, int hour, double value) {
        if (d == null || d.getYear() != year || hour < 0 || hour > 23) return;
        if (Double.isNaN(value) || Double.isInfinite(value)) return;
        int i = index(d, hour);
        if (Double.isNaN(v[i])) {
            v[i] = value;
            points++;
        } else {
            v[i] += value;
        }
    }

    /** Pone un valor (sustituye lo que hubiera; para precios). */
    public void put(LocalDate d, int hour, double value) {
        if (d == null || d.getYear() != year || hour < 0 || hour > 23) return;
        if (Double.isNaN(value) || Double.isInfinite(value)) return;
        int i = index(d, hour);
        if (Double.isNaN(v[i])) points++;
        v[i] = value;
    }

    /** Valor de esa hora, o NaN si no hay dato. */
    public double get(LocalDate d, int hour) {
        if (d == null || d.getYear() != year || hour < 0 || hour > 23) return Double.NaN;
        return v[index(d, hour)];
    }

    /** Lo de {@code other} pisa lo de este año solo en las horas que trae dato. */
    public void merge(Hourly other) {
        if (other == null || other.year != year) return;
        points = 0;
        for (int i = 0; i < v.length; i++) {
            if (!Double.isNaN(other.v[i])) v[i] = other.v[i];
            if (!Double.isNaN(v[i])) points++;
        }
    }

    /**
     * Perfil por hora del día (24 valores). Con {@code sum} se suma (consumo en kWh); sin él
     * se hace la media (precio en €/kWh). NaN en las horas sin ningún dato.
     */
    public double[] profileByHour(boolean sum) {
        double[] out = new double[24];
        int[] n = new int[24];
        for (int i = 0; i < v.length; i++) {
            if (Double.isNaN(v[i])) continue;
            int h = i % 24;
            out[h] += v[i];
            n[h]++;
        }
        for (int h = 0; h < 24; h++) {
            if (n[h] == 0) out[h] = Double.NaN;
            else if (!sum) out[h] /= n[h];
        }
        return out;
    }

    /** Valores de un día (24 horas, de 0 a 23); NaN donde no hay dato. */
    public double[] day(LocalDate d) {
        double[] out = new double[24];
        Arrays.fill(out, Double.NaN);
        if (d == null || d.getYear() != year) return out;
        int base = (d.getDayOfYear() - 1) * 24;
        for (int h = 0; h < 24; h++) out[h] = v[base + h];
        return out;
    }

    // ---------------- texto ----------------

    public String toText() {
        StringBuilder s = new StringBuilder();
        LocalDate start = LocalDate.of(year, 1, 1);
        for (int i = 0; i < v.length; i++) {
            if (Double.isNaN(v[i])) continue;
            LocalDate d = start.plusDays(i / 24);
            s.append(String.format(Locale.ROOT, "%02d-%02d;%02d;%.4f\n",
                    d.getMonthValue(), d.getDayOfMonth(), i % 24, v[i]));
        }
        return s.toString();
    }

    public static Hourly parse(int year, String text) {
        Hourly h = new Hourly(year);
        if (text == null || text.isEmpty()) return h;
        for (String line : text.split("\n")) {
            String t = line.trim();
            if (t.isEmpty()) continue;
            String[] p = t.split(";");
            if (p.length < 3) continue;
            try {
                String[] md = p[0].split("-");
                int month = Integer.parseInt(md[0]);
                int day = Integer.parseInt(md[1]);
                int hour = Integer.parseInt(p[1]);
                double val = Double.parseDouble(p[2]);
                LocalDate d = LocalDate.of(year, month, day);
                if (hour < 0 || hour > 23) continue;
                int i = index(d, hour);
                if (Double.isNaN(h.v[i])) h.points++;
                h.v[i] = val;
            } catch (Exception ignored) {
                // Una línea mala no tira el año entero.
            }
        }
        return h;
    }

    // ---------------- ficheros ----------------

    /** Carpeta de los ficheros hora a hora; no se crea hasta que hace falta. */
    public static File dir(File filesDir) {
        return new File(filesDir, "hourly");
    }

    public static File file(File filesDir, String kind, int year) {
        return new File(dir(filesDir), kind + "-" + year + ".csv");
    }

    /** Mezcla lo nuevo con lo que hubiera de ese año y escribe el fichero. */
    public static void save(File filesDir, String kind, Hourly fresh) {
        if (filesDir == null || kind == null || fresh == null || fresh.points == 0) return;
        try {
            Hourly all = new Hourly(fresh.year);
            Hourly old = load(filesDir, kind, fresh.year);
            if (old != null) all.merge(old);
            all.merge(fresh);
            File d = dir(filesDir);
            if (!d.exists()) d.mkdirs();
            File f = file(filesDir, kind, fresh.year);
            OutputStreamWriter w = new OutputStreamWriter(new FileOutputStream(f), "UTF-8");
            try {
                w.write(all.toText());
            } finally {
                w.close();
            }
        } catch (Exception ignored) {
        }
    }

    /** Null si no hay fichero de ese tipo y año. */
    public static Hourly load(File filesDir, String kind, int year) {
        if (filesDir == null || kind == null) return null;
        File f = file(filesDir, kind, year);
        if (!f.isFile() || f.length() <= 0) return null;
        String text = read(f);
        if (text == null) return null;
        Hourly h = parse(year, text);
        return h.points > 0 ? h : null;
    }

    /** Años guardados de ese tipo, del más reciente al más antiguo. */
    public static List<Integer> years(File filesDir, String kind) {
        List<Integer> out = new ArrayList<>();
        if (filesDir == null || kind == null) return out;
        File[] files = dir(filesDir).listFiles();
        if (files == null) return out;
        String prefix = kind + "-";
        for (File f : files) {
            String name = f.getName();
            if (!name.startsWith(prefix) || !name.endsWith(".csv")) continue;
            String n = name.substring(prefix.length(), name.length() - 4);
            if (!n.matches("\\d{4}")) continue;
            try {
                out.add(Integer.parseInt(n));
            } catch (Exception ignored) {
            }
        }
        Collections.sort(out, Collections.reverseOrder());
        return out;
    }

    /** Borra todos los ficheros hora a hora. */
    public static void deleteAll(File filesDir) {
        if (filesDir == null) return;
        File d = dir(filesDir);
        File[] files = d.listFiles();
        if (files != null) for (File f : files) f.delete();
        d.delete();
    }

    private static String read(File f) {
        BufferedReader r = null;
        try {
            r = new BufferedReader(new InputStreamReader(new FileInputStream(f), "UTF-8"));
            StringBuilder s = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null) {
                s.append(line).append('\n');
            }
            return s.toString();
        } catch (Exception e) {
            return null;
        } finally {
            if (r != null) {
                try {
                    r.close();
                } catch (Exception ignored) {
                }
            }
        }
    }
}
