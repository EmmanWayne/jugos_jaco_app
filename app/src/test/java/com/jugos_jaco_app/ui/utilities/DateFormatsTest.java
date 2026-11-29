package com.jugos_jaco_app.ui.utilities;

import static org.junit.Assert.assertEquals;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

public class DateFormatsTest {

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
    public void apiDateAlwaysUsesAsciiDigitsWhateverThePhoneLanguage() {
        Locale.setDefault(new Locale("ar", "EG"));

        assertEquals("2026-11-20", DateFormats.toApiDate(new Date(NOV_20_UTC_MIDNIGHT + 12L * 60 * 60 * 1000), HONDURAS));
        assertEquals("2026-11-20", DateFormats.toApiDate(2026, 10, 20));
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

    @Test(expected = IllegalArgumentException.class)
    public void toPickerSelectionRejectsInvalidDates() {
        DateFormats.toPickerSelection("20/11/2026");
    }
}
