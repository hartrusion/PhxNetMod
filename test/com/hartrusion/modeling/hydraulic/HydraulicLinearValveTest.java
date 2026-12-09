/*
 * The MIT License
 *
 * Copyright 2026 Viktor Alexander Hartung.
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in
 * all copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN
 * THE SOFTWARE.
 */
package com.hartrusion.modeling.hydraulic;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.Test;

/**
 * Checks the advanced characteristic of the HydraulicLinearValve with an
 * exponent, which a valve in series to other valves uses to shift its flow to
 * larger openings. The flow of the design system is calculated from the
 * resistance of the valve, because the characteristic is defined by the flow
 * that the design effort drives through the design resistance and the valve.
 *
 * <p>
 * LLM code generated with Claude Opus 5.5.
 *
 * @author Viktor Alexander Hartung
 */
public class HydraulicLinearValveTest {

    private static final double FLOW_OPEN = 59.454;
    private static final double EFFORT = 64.5e5;
    private static final double SYSTEM_RESISTANCE = 94400;

    private double getDesignFlow(HydraulicLinearValve valve) {
        return EFFORT / (SYSTEM_RESISTANCE + valve.getResistance());
    }

    /**
     * An exponent of 1 must give exactly the resistances of the linear
     * advanced characteristic, so that existing models do not change.
     */
    @Test
    public void testExponentOneIsLinearCharacteristic() {
        HydraulicLinearValve linear = new HydraulicLinearValve();
        HydraulicLinearValve exponent = new HydraulicLinearValve();
        linear.setAdvancedCharacteristic(FLOW_OPEN, EFFORT, SYSTEM_RESISTANCE);
        exponent.setAdvancedCharacteristic(FLOW_OPEN, EFFORT,
                SYSTEM_RESISTANCE, 1.0);
        for (double opening : new double[]{0.2, 4.0, 40.0, 77.7, 100.0}) {
            linear.setOpening(opening);
            exponent.setOpening(opening);
            assertEquals(exponent.getResistance(), linear.getResistance());
        }
    }

    /**
     * With exponent 2, the full open valve keeps the resistance of the linear
     * characteristic, the design flow at 40 % is 0.16 of the full flow, and
     * the valve stays finite just above its closed position.
     */
    @Test
    public void testExponentTwoInDesignSystem() {
        HydraulicLinearValve valve = new HydraulicLinearValve();
        valve.setAdvancedCharacteristic(FLOW_OPEN, EFFORT, SYSTEM_RESISTANCE,
                2.0);
        valve.setOpening(100.0);
        assertEquals(valve.getResistance(),
                EFFORT / FLOW_OPEN - SYSTEM_RESISTANCE);
        assertEquals(getDesignFlow(valve), FLOW_OPEN, 1e-9);

        valve.setOpening(40.0);
        assertEquals(getDesignFlow(valve), FLOW_OPEN * 0.16, 1e-9);

        valve.setOpening(0.16);
        assertTrue(Double.isFinite(valve.getResistance()));
        assertEquals(getDesignFlow(valve), FLOW_OPEN * 0.0016 * 0.0016, 1e-9);
    }

    @Test(expectedExceptions = IllegalArgumentException.class)
    public void testExponentMustBePositive() {
        HydraulicLinearValve valve = new HydraulicLinearValve();
        valve.setAdvancedCharacteristic(FLOW_OPEN, EFFORT, SYSTEM_RESISTANCE,
                0.0);
    }
}
