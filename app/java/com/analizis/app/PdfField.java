package com.analizis.app;

/**
 * Los campos que un perfil de lectura puede rellenar, con su unidad y el rango en el que el
 * valor es creíble. Los rangos no son decorativos: son el filtro que evita coger el importe
 * de al lado cuando la maquetación se cruza.
 */
public enum PdfField {

    PE("Energía", Unit.PRICE_KWH, 0.01, 0.90),
    PE1("Energía punta", Unit.PRICE_KWH, 0.01, 0.90),
    PE2("Energía llano", Unit.PRICE_KWH, 0.01, 0.90),
    PE3("Energía valle", Unit.PRICE_KWH, 0.01, 0.90),
    PS("Excedentes €/kWh", Unit.PRICE_KWH, 0.005, 0.90),
    PP1("Potencia P1", Unit.PRICE_KWD, 0.0005, 1.20),
    PP2("Potencia P2", Unit.PRICE_KWD, 0.0005, 1.20),
    TAXKWH("Impuesto mínimo", Unit.PRICE_KWH, 0.00001, 0.05),
    BONO("Bono social", Unit.PRICE_DAY, 0, 3),
    RENT("Alquiler de contador", Unit.PRICE_DAY, 0, 3),
    BILLED("kWh cobrados", Unit.KWH, 1, 50000),
    P1("Potencia contratada P1", Unit.KW, 0.1, 100),
    P2("Potencia contratada P2", Unit.KW, 0.1, 100),
    TOTAL("Total a pagar", Unit.EUR, 0.01, 100000),
    ELEC("Total electricidad", Unit.EUR, 0.01, 100000),
    SURPLUS("Excedentes en €", Unit.EUR, 0.01, 100000),
    IEE("Impuesto eléctrico", Unit.PERCENT, 0, 30),
    IVA("IVA", Unit.PERCENT, 0, 100),
    PERIOD("Periodo", Unit.PERIOD, 0, 0);

    /** Unidades tal y como las deja la normalización del lector (`PdfPrices.norm`). */
    public enum Unit {
        PRICE_KWH("€/kWh", "€?/kWh", null),
        PRICE_KWD("€/kW·día", "€?/kW·día", null),
        PRICE_DAY("€/día", "€?/día", null),
        KWH("kWh", null, "([0-9][0-9.,]*)\\s*kWh"),
        // «kW» a secas: ni «kWh» ni el «kW·» de €/kW·día.
        KW("kW", null, "([0-9][0-9.,]*)\\s*kW(?!h)(?!\\s*·)"),
        // Un importe en euros, no el €/kWh de un precio.
        EUR("€", null, "([0-9][0-9.,]*)\\s*€(?!\\s*/)"),
        PERCENT("%", null, "([0-9][0-9.,]*)\\s*%"),
        PERIOD("", null, null);

        public final String label;
        /** Unidad de un precio: el valor es el número más cercano a ella. */
        public final String unitRegex;
        /** Unidad de una cantidad: el valor es el número que va justo delante. */
        public final String afterRegex;

        Unit(String label, String unitRegex, String afterRegex) {
            this.label = label;
            this.unitRegex = unitRegex;
            this.afterRegex = afterRegex;
        }

        public boolean isPrice() {
            return unitRegex != null;
        }
    }

    public final String label;
    public final Unit unit;
    public final double min;
    public final double max;

    PdfField(String label, Unit unit, double min, double max) {
        this.label = label;
        this.unit = unit;
        this.min = min;
        this.max = max;
    }

    public boolean accepts(double v) {
        return v >= min && v <= max;
    }

    /** Escribe el valor en la factura. El periodo lo resuelve el motor, que necesita dos fechas. */
    public void set(BillData b, double v) {
        if (b == null) return;
        switch (this) {
            case PE:
                b.pe = v;
                break;
            case PE1:
                b.pe1 = v;
                break;
            case PE2:
                b.pe2 = v;
                break;
            case PE3:
                b.pe3 = v;
                break;
            case PS:
                b.ps = v;
                break;
            case PP1:
                b.pp1 = v;
                break;
            case PP2:
                b.pp2 = v;
                break;
            case TAXKWH:
                b.taxKwh = v;
                break;
            case BONO:
                b.bono = v;
                break;
            case RENT:
                b.rent = v;
                break;
            case BILLED:
                b.billed = (int) Math.round(v);
                break;
            case P1:
                b.p1 = v;
                break;
            case P2:
                b.p2 = v;
                break;
            case TOTAL:
                b.invoiceTotal = v;
                break;
            case ELEC:
                b.invoiceElec = v;
                break;
            case SURPLUS:
                b.surplus = v;
                b.surplusEur = v;
                break;
            case IEE:
                b.iee = v;
                break;
            case IVA:
                b.iva = v;
                break;
            default:
                break;
        }
    }

    public static PdfField of(String name) {
        if (name == null) return null;
        for (PdfField f : values()) {
            if (f.name().equalsIgnoreCase(name.trim())) return f;
        }
        return null;
    }
}
