import com.analizis.app.BillData;
import com.analizis.app.PdfField;
import com.analizis.app.PdfPrices;
import com.analizis.app.PdfProfile;
import com.analizis.app.PdfProfileEngine;
import com.analizis.app.PdfRule;

import java.util.ArrayList;
import java.util.List;

/**
 * Comprobaciones del motor de perfiles, con textos sintéticos: no hace falta ningún PDF ni
 * Android. Se ejecuta después de compilar la app (el build borra `build/`):
 *
 *   javac -encoding UTF-8 -source 11 -target 11 -nowarn -classpath "build/classes" \
 *     -d build/t tools/ProfileCheck.java
 *   java -classpath "build/classes;build/t" ProfileCheck
 */
public class ProfileCheck {

    private static int failed = 0;

    public static void main(String[] args) {
        detection();
        tie();
        profileWins();
        fieldWithoutRuleFallsBack();
        outOfRange();
        regexAndPeriod();
        labelFar();
        chargeLine();
        anchor();
        learning();
        jsonRoundTrip();

        System.out.println(failed == 0 ? "TODO OK" : failed + " PRUEBAS FALLIDAS");
        if (failed != 0) System.exit(1);
    }

    // 1. El perfil se detecta por su firma.
    private static void detection() {
        List<PdfProfile> all = new ArrayList<>();
        all.add(profile("Naturgy", "naturgy", "A08180261"));
        all.add(profile("Iberdrola", "iberdrola"));
        PdfProfile got = PdfProfileEngine.match("FACTURA NATURGY A08180261", all);
        check("detección por firma", got != null && got.supplier.equals("Naturgy"));
    }

    // 2. Con empate no se elige perfil.
    private static void tie() {
        List<PdfProfile> all = new ArrayList<>();
        all.add(profile("Uno", "naturgy"));
        all.add(profile("Otro", "naturgy"));
        check("empate sin perfil", PdfProfileEngine.match("factura naturgy", all) == null);
        check("sin firmas, sin perfil", PdfProfileEngine.match("factura de nadie", all) == null);
    }

    // 3. El perfil gana al genérico en el campo que declara.
    private static void profileWins() {
        String text = "Naturgy A08180261. Consumo estimado 0,089000 €/kWh (informativo). "
                + "Coste variable 0,150000 €/kWh. Consumo 312 kWh. Total factura 65,00 €.";
        BillData generic = new BillData();
        PdfPrices.fill(generic, text);

        PdfProfile p = profile("Naturgy", "naturgy");
        p.rules.add(new PdfRule(PdfRule.Kind.LABEL, PdfField.PE, "coste variable"));
        BillData withProfile = new BillData();
        PdfPrices.fill(withProfile, text);
        PdfProfileEngine.apply(withProfile, text, p);

        System.out.println("   genérico=" + generic.pe + " perfil=" + withProfile.pe);
        check("el perfil manda en su campo", Math.abs(withProfile.pe - 0.15) < 1e-9);
        check("el vigente acompaña al precio leído", Math.abs(withProfile.peNow - 0.15) < 1e-9);
    }

    // 4. Un campo sin regla cae al genérico.
    private static void fieldWithoutRuleFallsBack() {
        String text = "Naturgy A08180261. Consumo electricidad 312 kWh x 0,150000 €/kWh. "
                + "Total factura 65,00 €.";
        BillData generic = new BillData();
        PdfPrices.fill(generic, text);

        PdfProfile p = profile("Naturgy", "naturgy");
        p.rules.add(new PdfRule(PdfRule.Kind.LABEL, PdfField.PE, "consumo electricidad"));
        BillData b = new BillData();
        PdfPrices.fill(b, text);
        PdfProfileEngine.apply(b, text, p);

        check("campo sin regla conserva el genérico", b.billed == 312 && b.billed == generic.billed);
    }

    // 5. Un valor fuera de rango se ignora.
    private static void outOfRange() {
        String text = "Naturgy A08180261. Precio energía 9,500000 €/kWh. Total factura 65,00 €.";
        PdfProfile p = profile("Naturgy", "naturgy");
        p.rules.add(new PdfRule(PdfRule.Kind.LABEL, PdfField.PE, "precio energía"));
        BillData b = new BillData();
        PdfPrices.fill(b, text);
        PdfProfileEngine.apply(b, text, p);
        check("valor fuera de rango ignorado", b.pe == 0);
    }

    // 6. Regla regex y regla de periodo.
    private static void regexAndPeriod() {
        String text = "Naturgy A08180261. Periodo del 01/05/2025 al 31/05/2025. "
                + "IVA (21 %) 9,83 €. Total factura 65,00 €.";
        PdfProfile p = profile("Naturgy", "naturgy");
        p.rules.add(new PdfRule(PdfRule.Kind.LABEL, PdfField.PERIOD, "periodo"));
        p.rules.add(new PdfRule(PdfRule.Kind.REGEX, PdfField.IVA, "iva\\s*\\(?([\\d.,]+)\\s*%\\)?"));
        BillData b = new BillData();
        PdfProfileEngine.apply(b, text, p);
        check("periodo con dos fechas", "2025-05-01".equals(b.from) && "2025-05-31".equals(b.to)
                && b.invoiceDays == 31);
        check("regla regex", Math.abs(b.iva - 21) < 1e-9);

        // Un periodo al revés no es un periodo.
        BillData rev = new BillData();
        PdfProfileEngine.apply(rev, "Naturgy. Periodo del 31/05/2025 al 01/05/2025", p);
        check("periodo invertido descartado", rev.from.isEmpty() && rev.to.isEmpty());
    }

    // Etiqueta lejos del valor y con otros números en medio.
    private static void labelFar() {
        String text = "Naturgy A08180261. Precio energía: potencia 5,75 kW, contador 0,026667 €/día, "
                + "alquiler 1,20 €, lectura 1.234 kWh, y al final de la línea 0,150000 €/kWh.";
        PdfProfile p = profile("Naturgy", "naturgy");
        p.rules.add(new PdfRule(PdfRule.Kind.LABEL, PdfField.PE, "precio energía"));
        BillData b = new BillData();
        PdfProfileEngine.apply(b, text, p);
        check("etiqueta lejos del valor", Math.abs(b.pe - 0.15) < 1e-9);
    }

    // «300 kWh x 0,15 €/kWh»: la unidad desempata consumo y precio.
    private static void chargeLine() {
        String text = "Naturgy A08180261. Consumo electricidad 300 kWh x 0,15 €/kWh. "
                + "Total factura 45,00 €.";
        PdfProfile p = profile("Naturgy", "naturgy");
        p.rules.add(new PdfRule(PdfRule.Kind.LABEL, PdfField.BILLED, "consumo electricidad"));
        p.rules.add(new PdfRule(PdfRule.Kind.LABEL, PdfField.PE, "consumo electricidad"));
        BillData b = new BillData();
        PdfProfileEngine.apply(b, text, p);
        check("kWh cobrados de la línea de cargo", b.billed == 300);
        check("precio de la línea de cargo", Math.abs(b.pe - 0.15) < 1e-9);
    }

    // El ancla que sale de tocar un valor en el texto.
    private static void anchor() {
        String text = "Naturgy A08180261. Coste variable 0,150000 €/kWh. Consumo 312 kWh.";
        int price = text.indexOf("0,150000");
        check("ancla de cinco palabras",
                PdfProfileEngine.anchorBefore(text, price, 5).equals("Coste variable"));
        check("ancla de una palabra (periodo)",
                PdfProfileEngine.anchorBefore(text, price, 1).equals("variable"));
        check("el ancla no cruza números",
                PdfProfileEngine.anchorBefore(text, text.indexOf("312"), 5).equals("Consumo"));
    }

    // Lo que la app aprende cuando corriges un dato.
    private static void learning() {
        String text = "Naturgy A08180261. Coste variable 0,150000 €/kWh. Consumo 312 kWh. "
                + "Total 65,00 €.";
        check("aprende el ancla del precio",
                "Coste variable".equals(PdfProfileEngine.locateAnchor(text, PdfField.PE, 0.15)));
        check("0,15 encuentra 0,150000",
                PdfProfileEngine.countValue(text, PdfField.PE, 0.15) == 1);
        check("aprende el ancla del consumo",
                "Consumo".equals(PdfProfileEngine.locateAnchor(text, PdfField.BILLED, 312)));

        String repeated = "Naturgy. A 21 %. B 21 %. C 21 %.";
        check("no aprende un valor repetido",
                PdfProfileEngine.locateAnchor(repeated, PdfField.IVA, 21) == null);
        check("explica cuántas veces aparece",
                PdfProfileEngine.countValue(repeated, PdfField.IVA, 21) == 3);

        String period = "Naturgy. Periodo del 01/05/2025 al 31/05/2025.";
        check("aprende el ancla del periodo",
                "Periodo del".equals(PdfProfileEngine.locatePeriodAnchor(period, "2025-05-01")));
        check("un valor que no está no se aprende",
                PdfProfileEngine.locateAnchor(text, PdfField.PS, 0.07) == null);

        PdfProfile p = new PdfProfile("Naturgy");
        p.learn(PdfField.PE, "coste variable");
        p.learn(PdfField.PE, "precio energía");
        check("un dato tiene una sola regla", p.rules.size() == 1
                && "precio energía".equals(p.rules.get(0).text));
        p.learn(PdfField.IVA, "iva");
        check("aprender un dato no borra los demás", p.rules.size() == 2);
    }

    private static void jsonRoundTrip() {
        PdfProfile p = profile("Naturgy", "naturgy", "A08180261");
        p.rules.add(new PdfRule(PdfRule.Kind.LABEL, PdfField.PE, "precio energía"));
        p.rules.add(new PdfRule(PdfRule.Kind.REGEX, PdfField.IVA, "iva\\s*([\\d.,]+)\\s*%"));
        String json = PdfProfile.listToJson(java.util.Collections.singletonList(p));
        List<PdfProfile> back = PdfProfile.listFromJson(json);
        boolean ok = back.size() == 1
                && back.get(0).supplier.equals("Naturgy")
                && back.get(0).detect.contains("A08180261")
                && back.get(0).rules.size() == 2
                && back.get(0).rules.get(1).kind == PdfRule.Kind.REGEX
                && back.get(0).rules.get(1).field == PdfField.IVA;
        check("ida y vuelta JSON", ok);
        check("JSON inválido no rompe", PdfProfile.listFromJson("no soy json").isEmpty());
    }

    private static PdfProfile profile(String supplier, String... detect) {
        PdfProfile p = new PdfProfile(supplier);
        for (String d : detect) p.detect.add(d);
        return p;
    }

    private static void check(String name, boolean ok) {
        if (!ok) failed++;
        System.out.println((ok ? "ok   " : "FALLA") + "  " + name);
    }
}
