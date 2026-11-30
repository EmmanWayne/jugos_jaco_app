package com.jugos_jaco_app.ui.utilities;

import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.TimeUnit;

/**
 * Conversión de fechas entre la API, la pantalla y el MaterialDatePicker.
 *
 * <ul>
 *   <li><b>Locale</b>: solo decide los dígitos y los nombres de mes/día, nunca la hora.
 *       Las fechas que van a la API usan {@link Locale#US} para que siempre salgan con
 *       dígitos ASCII (yyyy-MM-dd), sin importar el idioma del teléfono.</li>
 *   <li><b>Zona horaria</b>: decide qué día es "hoy". Se usa la del dispositivo
 *       ({@link TimeZone#getDefault()}) de forma explícita.</li>
 *   <li><b>MaterialDatePicker</b>: entrega y recibe cada día como medianoche UTC; esas
 *       conversiones se hacen en UTC para que el día no se corra (en Honduras, UTC-6,
 *       formatear en hora local devolvería el día anterior).</li>
 * </ul>
 */
public final class DateFormats {

    /** Locale para mostrar fechas al usuario (español de Honduras, dígitos ASCII). */
    public static final Locale DISPLAY_LOCALE = new Locale("es", "HN");

    private static final String API_PATTERN = "yyyy-MM-dd";
    private static final String DISPLAY_PATTERN = "dd/MM/yyyy";
    private static final TimeZone UTC = TimeZone.getTimeZone("UTC");

    private DateFormats() {
    }

    /** Fecha de hoy en el dispositivo, en formato de la API (yyyy-MM-dd). */
    public static String todayApiDate() {
        return toApiDate(new Date(), TimeZone.getDefault());
    }

    /** Fecha local de un instante en la zona indicada, en formato de la API. */
    public static String toApiDate(Date instant, TimeZone timeZone) {
        return format(API_PATTERN, Locale.US, timeZone, instant);
    }

    /** Fecha de la API a partir de los valores de un DatePickerDialog (mes base 0). */
    public static String toApiDate(int year, int monthZeroBased, int dayOfMonth) {
        return String.format(Locale.US, "%04d-%02d-%02d", year, monthZeroBased + 1, dayOfMonth);
    }

    /** Día seleccionado en un MaterialDatePicker (medianoche UTC) → yyyy-MM-dd. */
    public static String fromPickerSelection(long utcMidnightMillis) {
        return format(API_PATTERN, Locale.US, UTC, new Date(utcMidnightMillis));
    }

    /** yyyy-MM-dd → medianoche UTC, el formato que espera un MaterialDatePicker. */
    public static long toPickerSelection(String apiDate) {
        Date date = parseApiDate(apiDate);
        if (date == null) {
            throw new IllegalArgumentException("Fecha inválida: " + apiDate);
        }
        return date.getTime();
    }

    /** yyyy-MM-dd → dd/MM/yyyy. Si el valor no es válido se devuelve tal cual. */
    public static String apiToDisplay(String apiDate) {
        Date date = parseApiDate(apiDate);
        if (date == null) {
            return apiDate;
        }
        return format(DISPLAY_PATTERN, DISPLAY_LOCALE, UTC, date);
    }

    /** true si el valor es una fecha válida en formato de la API (yyyy-MM-dd). */
    public static boolean isValidApiDate(String apiDate) {
        return parseApiDate(apiDate) != null;
    }

    /** Cantidad de días entre dos fechas de la API, contando ambos extremos. */
    public static int daysBetweenInclusive(String startApiDate, String endApiDate) {
        long start = toPickerSelection(startApiDate);
        long end = toPickerSelection(endApiDate);
        return (int) TimeUnit.MILLISECONDS.toDays(end - start) + 1;
    }

    /** yyyy-MM-dd interpretado como día calendario (medianoche UTC); null si no es válido. */
    private static Date parseApiDate(String apiDate) {
        if (apiDate == null) {
            return null;
        }
        SimpleDateFormat parser = new SimpleDateFormat(API_PATTERN, Locale.US);
        parser.setTimeZone(UTC);
        parser.setLenient(false);
        // parse(String) ignora texto sobrante ("2026-11-20T10:00"); se exige el valor completo.
        ParsePosition position = new ParsePosition(0);
        Date date = parser.parse(apiDate, position);
        if (date == null || position.getIndex() != apiDate.length()) {
            return null;
        }
        return date;
    }

    private static String format(String pattern, Locale locale, TimeZone timeZone, Date date) {
        SimpleDateFormat formatter = new SimpleDateFormat(pattern, locale);
        formatter.setTimeZone(timeZone);
        return formatter.format(date);
    }
}
