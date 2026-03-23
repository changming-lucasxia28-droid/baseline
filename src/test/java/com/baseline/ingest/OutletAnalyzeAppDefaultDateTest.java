package com.baseline.ingest;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class OutletAnalyzeAppDefaultDateTest {
    @Test
    void defaultDateUsesToday() {
        assertEquals(LocalDate.now(ZoneId.systemDefault()), OutletAnalyzeApp.defaultDate());
    }
}
