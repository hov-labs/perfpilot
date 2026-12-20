package com.sic.proto.domain.engineering;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * Unit tests for {@link CurrentCalculator}: IPC-2221 external-layer 1 oz / ΔT=10°C trace width,
 * 0.40 mm DIY etching floor, and perfboard AWG selection.
 */
public class CurrentCalculatorTest {

    @Test
    public void calculate_20mA_clampsToMinTraceWidthAndSelectsAwg28() {
        CurrentCalculator.CurrentSpec spec = CurrentCalculator.calculate(20.0);

        assertEquals(20.0, spec.currentMa, 1e-6);
        assertTrue(spec.theoreticalTraceWidthMm < 0.40);
        assertEquals(0.40, spec.recommendedTraceWidthMm, 1e-6);
        assertEquals(40, spec.recommendedTraceWidthUnits);
        assertEquals(28, spec.recommendedAwg);
        assertEquals(0.081, spec.recommendedAwgAreaMm2, 1e-6);
    }

    @Test
    public void calculate_500mA_clampsToMinTraceWidthAndSelectsAwg24() {
        CurrentCalculator.CurrentSpec spec = CurrentCalculator.calculate(500.0);

        assertEquals(500.0, spec.currentMa, 1e-6);
        // IPC-2221 1oz external ΔT=10°C at 0.5A is ~0.116 mm -> clamped to 0.40 mm DIY floor
        assertTrue(spec.theoreticalTraceWidthMm > 0.10 && spec.theoreticalTraceWidthMm < 0.15);
        assertEquals(0.40, spec.recommendedTraceWidthMm, 1e-6);
        assertEquals(40, spec.recommendedTraceWidthUnits);
        // 0.5 A / 3.0 A/mm2 = 0.167 mm2 -> AWG 24 (0.205 mm2)
        assertEquals(0.5 / 3.0, spec.minWireCrossSectionMm2, 1e-4);
        assertEquals(24, spec.recommendedAwg);
    }

    @Test
    public void calculate_1500mA_exceedsFloorAndSelectsAwg20() {
        CurrentCalculator.CurrentSpec spec = CurrentCalculator.calculate(1500.0);

        assertEquals(1500.0, spec.currentMa, 1e-6);
        // IPC-2221 1oz external ΔT=10°C at 1.5A is ~0.525 mm -> 53 board units (> 40 floor)
        assertTrue("Expected > 0.45 mm at 1500 mA, got " + spec.recommendedTraceWidthMm,
                spec.recommendedTraceWidthMm > 0.45 && spec.recommendedTraceWidthMm < 0.65);
        assertTrue(spec.recommendedTraceWidthUnits > 40);
        // 1.5 A / 3.0 A/mm2 = 0.500 mm2 -> AWG 20 (0.518 mm2)
        assertEquals(0.50, spec.minWireCrossSectionMm2, 1e-4);
        assertEquals(20, spec.recommendedAwg);
    }

    @Test
    public void calculate_highCurrentAndNegativeInput_behaveMonotonically() {
        CurrentCalculator.CurrentSpec zero = CurrentCalculator.calculate(-50.0);
        assertEquals(0.0, zero.currentMa, 1e-6);
        assertEquals(40, zero.recommendedTraceWidthUnits);
        assertEquals(28, zero.recommendedAwg);

        CurrentCalculator.CurrentSpec high = CurrentCalculator.calculate(2500.0);
        assertTrue(high.recommendedTraceWidthMm > 1.0);
        assertEquals(18, high.recommendedAwg);
    }
}
