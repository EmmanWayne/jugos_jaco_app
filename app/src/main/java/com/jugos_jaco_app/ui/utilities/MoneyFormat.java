package com.jugos_jaco_app.ui.utilities;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;

/**
 * Formato de montos en lempiras ("L. 1,234.50"). Usa los símbolos de {@link Locale#US}
 * (punto decimal y coma de miles, igual que en Honduras) para que el resultado no
 * cambie con el idioma del teléfono.
 */
public final class MoneyFormat {

    private MoneyFormat() {
    }

    public static String lempiras(double amount) {
        DecimalFormat format = new DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(Locale.US));
        return "L. " + format.format(amount);
    }
}
