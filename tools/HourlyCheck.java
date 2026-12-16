import com.analizis.app.Hourly;

import java.io.File;
import java.time.LocalDate;
import java.util.List;

/**
 * Comprobaciones del guardado hora a hora, sin Android ni datos reales. Se ejecuta después de
 * compilar la app (el build borra `build/`):
 *
 *   javac -encoding UTF-8 -source 11 -target 11 -nowarn -classpath "build/classes" \
 *     -d build/t tools/HourlyCheck.java
 *   java -classpath "build/classes;build/t" HourlyCheck
 */
public class HourlyCheck {

    private static int failed = 0;

    public static void main(String[] args) {
        roundTrip();
        quarterHours();
        leapYear();
        profile();
        day();
        saveAndMerge();

        System.out.println(failed == 0 ? "TODO OK" : failed + " PRUEBAS FALLIDAS");
        if (failed != 0) System.exit(1);
    }

    private static void check(String name, boolean ok) {
        System.out.println((ok ? "ok     " : "FALLA  ") + name);
        if (!ok) failed++;
    }

    private static boolean near(double a, double b) {
        return !Double.isNaN(a) && Math.abs(a - b) < 1e-6;
    }

    // 1. Lo escrito se lee igual.
    private static void roundTrip() {
        Hourly h = new Hourly(2026);
        LocalDate d = LocalDate.of(2026, 11, 15);
        h.put(d, 0, 0.5);
        h.put(d, 13, 0.1234);
        h.put(LocalDate.of(2026, 12, 31), 23, 1.0);
        Hourly r = Hourly.parse(2026, h.toText());
        check("ida y vuelta", r.points == 3
                && near(r.get(d, 0), 0.5)
                && near(r.get(d, 13), 0.1234)
                && near(r.get(LocalDate.of(2026, 12, 31), 23), 1.0));
        check("hora sin dato es NaN", Double.isNaN(r.get(d, 14)));
        check("el texto es MM-DD;HH;valor", h.toText().contains("11-15;13;0.1234"));
    }

    // 2. Cuatro lecturas de 15 minutos caen en la misma hora y se suman.
    private static void quarterHours() {
        Hourly h = new Hourly(2026);
        LocalDate d = LocalDate.of(2026, 6, 1);
        for (int q = 0; q < 4; q++) h.add(d, 10, 0.125);
        check("15 minutos suman en su hora", near(h.get(d, 10), 0.5) && h.points == 1);
        h.add(d, 10, 0.25);
        check("sumar de nuevo sigue sumando", near(h.get(d, 10), 0.75));
        h.put(d, 10, 2.0);
        check("put sustituye", near(h.get(d, 10), 2.0));
        h.add(LocalDate.of(2025, 6, 1), 10, 1.0);
        check("otro año no entra", h.points == 1);
    }

    // 3. Año bisiesto: 2024 tiene 8.784 horas.
    private static void leapYear() {
        check("bisiesto 8784", Hourly.hoursInYear(2024) == 8784);
        check("normal 8760", Hourly.hoursInYear(2026) == 8760);
        Hourly h = new Hourly(2024);
        LocalDate feb29 = LocalDate.of(2024, 2, 29);
        LocalDate last = LocalDate.of(2024, 12, 31);
        h.put(feb29, 12, 0.25);
        h.put(last, 23, 1.5);
        Hourly r = Hourly.parse(2024, h.toText());
        check("29 de febrero y 31 de diciembre", near(r.get(feb29, 12), 0.25)
                && near(r.get(last, 23), 1.5));
    }

    // 4. Perfil por hora del día: suma para consumo, media para precio.
    private static void profile() {
        Hourly c = new Hourly(2026);
        c.add(LocalDate.of(2026, 1, 1), 8, 1.0);
        c.add(LocalDate.of(2026, 1, 2), 8, 2.0);
        c.add(LocalDate.of(2026, 1, 1), 23, 0.5);
        double[] sum = c.profileByHour(true);
        check("perfil suma consumo", near(sum[8], 3.0) && near(sum[23], 0.5));
        check("perfil sin datos es NaN", Double.isNaN(sum[0]));

        Hourly p = new Hourly(2026);
        p.put(LocalDate.of(2026, 1, 1), 8, 0.10);
        p.put(LocalDate.of(2026, 1, 2), 8, 0.30);
        double[] avg = p.profileByHour(false);
        check("perfil media precio", near(avg[8], 0.20));
    }

    // 5. Valores de un día: 24 horas, NaN donde no hay dato.
    private static void day() {
        Hourly h = new Hourly(2026);
        LocalDate d = LocalDate.of(2026, 11, 15);
        h.put(d, 0, 0.4);
        h.put(d, 23, 0.9);
        double[] day = h.day(d);
        check("día de 24 horas", day.length == 24 && near(day[0], 0.4) && near(day[23], 0.9));
        check("hueco del día es NaN", Double.isNaN(day[12]));
        check("día de otro año vacío", Double.isNaN(h.day(LocalDate.of(2025, 11, 15))[0]));
    }

    // 6. Guardar mezcla con lo que había del año y lista los años.
    private static void saveAndMerge() {
        File root = new File(System.getProperty("java.io.tmpdir"),
                "analizis-hourly-check-" + System.nanoTime());
        try {
            Hourly a = new Hourly(2026);
            a.put(LocalDate.of(2026, 10, 5), 9, 0.13);
            Hourly.save(root, Hourly.PRECIO, a);

            Hourly b = new Hourly(2026);
            b.put(LocalDate.of(2026, 11, 6), 9, 0.15);
            b.put(LocalDate.of(2026, 10, 5), 9, 0.14);   // pisa el valor anterior
            Hourly.save(root, Hourly.PRECIO, b);

            Hourly all = Hourly.load(root, Hourly.PRECIO, 2026);
            check("mezcla conserva lo antiguo y lo nuevo", all != null
                    && near(all.get(LocalDate.of(2026, 10, 5), 9), 0.14)
                    && near(all.get(LocalDate.of(2026, 11, 6), 9), 0.15));

            Hourly c = new Hourly(2025);
            c.add(LocalDate.of(2025, 5, 1), 1, 1.0);
            Hourly.save(root, Hourly.CONSUMO, c);
            List<Integer> years = Hourly.years(root, Hourly.CONSUMO);
            check("años de un tipo", years.size() == 1 && years.get(0) == 2025);
            check("otro tipo no aparece", Hourly.load(root, Hourly.CONSUMO, 2026) == null);

            Hourly.deleteAll(root);
            check("borrar lo deja limpio", Hourly.load(root, Hourly.PRECIO, 2026) == null
                    && !Hourly.dir(root).exists());
        } finally {
            Hourly.deleteAll(root);
            root.delete();
        }
    }
}
