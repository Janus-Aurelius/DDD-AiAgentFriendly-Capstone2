package com.retail.pim.localization.domain.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class UomConverterTest {

    private final UomConverter converter = new UomConverter();

    @Test
    @DisplayName("convertForRegion should convert imperial lbs and inches to kg and cm for CA and MX")
    void shouldConvertImperialToMetricForMetricRegions() {
        assertEquals("22.68 kg", converter.convertForRegion("weight", "50 lbs", "CA"));
        assertEquals("25.40 cm", converter.convertForRegion("length", "10 in", "MX"));
        assertEquals("50 lbs", converter.convertForRegion("weight", "50 lbs", "US"));
        assertEquals("12 kg", converter.convertForRegion("weight", "12 kg", "CA"));
    }
}
