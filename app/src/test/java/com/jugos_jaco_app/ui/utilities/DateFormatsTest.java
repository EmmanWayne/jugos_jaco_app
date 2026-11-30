package com.jugos_jaco_app.ui.utilities;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Estos tests cambian el Locale y la zona horaria por defecto de la JVM (y los restauran
 * en @After): asumen que los tests de esta clase no corren en paralelo.
 */
public class DateFormatsTest {

    private static final Locale ARABIC = new Locale("ar", "EG");
    private static final TimeZone HONDURAS = TimeZone.getTimeZone("America/Tegucigalpa");

    /** 2026-11-20T00:00:00Z: así entrega MaterialDatePicker el 20 de noviembre. */
    private static final long NOV_20_UTC_MIDNIGHT = 1795132800000L;

    private Locale originalLocale;
    private TimeZone originalTimeZone;

    @Before
    public void setUp() {
        originalLocale = Locale.getDefault();
        originalTimeZone = TimeZone.getDefault();
        TimeZone.setDefault(HONDURAS);
    }

    @After
    public void tearDown() {
        Locale.setDefault(originalLocale);
        TimeZone.setDefault(originalTimeZone);
    }

    @Test
    public void pickerSelectionKeepsTheSameDayInHonduras() {
        // Formateada en hora local (UTC-6) daría 2026-11-19.
        assertEquals("2026-11-20", DateFormats.fromPickerSelection(NOV_20_UTC_MIDNIGHT));
    }

    @Test
    public void pickerSelectionRoundTrips() {
        assertEquals(NOV_20_UTC_MIDNIGHT, DateFormats.toPickerSelection("2026-11-20"));
        assertEquals("2026-11-20",
                DateFormats.fromPickerSelection(DateFormats.toPickerSelection("2026-11-20")));
    }

    @Test
    public void apiDateUsesTheDeviceLocalDayNotUtc() {
        // 2026-11-21T03:00Z son las 21:00 del 20 de noviembre en Honduras.
        Date lateEveningInHonduras = new Date(NOV_20_UTC_MIDNIGHT + 27L * 60 * 60 * 1000);

        assertEquals("2026-11-20", DateFormats.toApiDate(lateEveningInHonduras, HONDURAS));
    }

    @Test
    public void apiDateFromInstantUsesAsciiDigitsWithArabicPhoneLanguage() {
        Locale.setDefault(ARABIC);

        assertEquals("2026-11-20", DateFormats.toApiDate(new Date(NOV_20_UTC_MIDNIGHT + 12L * 60 * 60 * 1000), HONDURAS));
    }

    @Test
    public void apiDateFromDatePickerValuesUsesAsciiDigitsWithArabicPhoneLanguage() {
        Locale.setDefault(ARABIC);

        assertEquals("2026-11-20", DateFormats.toApiDate(2026, 10, 20));
    }

    @Test
    public void pickerSelectionUsesAsciiDigitsWithArabicPhoneLanguage() {
        Locale.setDefault(ARABIC);

        assertEquals("2026-11-20", DateFormats.fromPickerSelection(NOV_20_UTC_MIDNIGHT));
    }

    @Test
    public void apiDateFromDatePickerValuesPadsMonthAndDay() {
        assertEquals("2026-01-05", DateFormats.toApiDate(2026, 0, 5));
    }

    @Test
    public void apiToDisplayFormatsAsDayMonthYear() {
        assertEquals("20/11/2026", DateFormats.apiToDisplay("2026-11-20"));
    }

    @Test
    public void apiToDisplayReturnsInvalidValuesUnchanged() {
        assertEquals("2026-02-30", DateFormats.apiToDisplay("2026-02-30"));
        assertEquals("abc", DateFormats.apiToDisplay("abc"));
    }

    @Test
    public void daysBetweenInclusiveCountsBothEnds() {
        assertEquals(1, DateFormats.daysBetweenInclusive("2026-11-20", "2026-11-20"));
        assertEquals(31, DateFormats.daysBetweenInclusive("2026-10-21", "2026-11-20"));
        assertEquals(32, DateFormats.daysBetweenInclusive("2026-10-20", "2026-11-20"));
    }

    @Test
    public void isValidApiDateAcceptsOnlyRealYearMonthDayDates() {
        assertTrue(DateFormats.isValidApiDate("2026-11-20"));
        assertFalse(DateFormats.isValidApiDate("2026-02-30"));
        assertFalse(DateFormats.isValidApiDate("20/11/2026"));
        assertFalse(DateFormats.isValidApiDate("2026-11-20T10:00"));
        assertFalse(DateFormats.isValidApiDate(null));
    }

    @Test(expected = IllegalArgumentException.class)
    public void toPickerSelectionRejectsInvalidDates() {
        DateFormats.toPickerSelection("20/11/2026");
    }
}
