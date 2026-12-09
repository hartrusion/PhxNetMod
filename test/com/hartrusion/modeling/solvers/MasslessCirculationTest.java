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
package com.hartrusion.modeling.solvers;

import com.hartrusion.modeling.automated.HeatFluidPump;
import com.hartrusion.modeling.heatfluid.HeatLinearValve;
import com.hartrusion.modeling.heatfluid.HeatNode;
import com.hartrusion.modeling.heatfluid.HeatOrigin;
import com.hartrusion.modeling.heatfluid.HeatSimpleFlowResistance;
import com.hartrusion.util.SimpleLogOut;
import static org.testng.Assert.*;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;

/**
 * Tests the DomainAnalogySolver with a heat fluid that circulates through
 * elements without any mass, which is a situation that the solver can not
 * handle yet. The temperature of a heat fluid is only known where an element
 * forces it, such as an origin or a tank with its mixed mass, and the elements
 * without mass only pass the mixed temperature of their inflows on to their
 * outflows. If the flow circulates through such elements, the mixing node in
 * front of the circulation waits for the temperature of the flow that returns
 * from the circulation, which itself waits for the mixing node, so that no
 * temperature is calculated in the circulation and behind it.
 * <p>
 * The arrangement is taken from the condensate path of the RBMK simulator, in
 * which this was observed with two save games. A feed pump pumps the fluid from
 * the source origin to the inlet of a booster pump, which pumps it further
 * through an outlet resistance into the sink origin. Both pumps are
 * HeatFluidPump assemblies, so each one consists of a suction valve, an effort
 * source and a discharge valve. A bypass valve is placed in parallel to the
 * booster pump, and as soon as it is open, part of the flow returns through
 * the bypass from the outlet to the inlet of the running booster pump.
 *
 * <pre>
 *                                              bypassValve
 *                               +-----------------[X]-----------------+
 *                               |                                     |
 *     _|_ -------o--- feedPump ---o------------ boosterPump ----------o----[R]----o---- _|_
 *   source    source          boosterIn                          boosterOut  outlet  sink  sink
 *   Origin     Node             Node                                Node  Resistance Node Origin
 * </pre>
 * <p>
 * Both pumps have a total head of 3e5 Pa and two valves of 500 Pa s/kg each,
 * and the bypass valve and the outlet resistance have 1000 Pa s/kg each. With
 * a closed bypass, the flow is 6e5 Pa / 3000 Pa s/kg = 200 kg/s. With an open
 * bypass, the node equations of the two inner nodes give 1.2e5 Pa on the
 * booster inlet and 1.8e5 Pa on the booster outlet, so that 180 kg/s flow
 * through the network and 60 kg/s circulate through the bypass, while the
 * booster pump carries 240 kg/s. No element adds heat, so the fluid must
 * leave into the sink origin with the temperature of the source origin.
 * <p>
 * The test with the open bypass is expected to fail until the solvers support
 * a circulating flow without mass.
 * <p>
 * LLM code generated with Claude Opus 5.5.
 *
 * @author Viktor Alexander Hartung
 */
public class MasslessCirculationTest {

    /**
     * Temperature of the fluid that the source origin provides, in K.
     */
    private static final double SOURCE_TEMPERATURE = 300.0;

    private HeatOrigin sourceOrigin;
    private HeatNode sourceNode;
    private HeatFluidPump feedPump;
    private HeatNode boosterInNode;
    private HeatFluidPump boosterPump;
    private HeatNode boosterOutNode;
    private HeatLinearValve bypassValve;
    private HeatSimpleFlowResistance outletResistance;
    private HeatNode sinkNode;
    private HeatOrigin sinkOrigin;
    private DomainAnalogySolver solver;

    @BeforeClass
    public static void setUpClass() throws Exception {
        SimpleLogOut.configureLoggingWarningsOnly();
    }

    @BeforeMethod
    public void setUpMethod() {
        sourceOrigin = new HeatOrigin();
        sourceNode = new HeatNode();
        feedPump = new HeatFluidPump();
        boosterInNode = new HeatNode();
        boosterPump = new HeatFluidPump();
        boosterOutNode = new HeatNode();
        bypassValve = new HeatLinearValve(false);
        outletResistance = new HeatSimpleFlowResistance();
        sinkNode = new HeatNode();
        sinkOrigin = new HeatOrigin();

        sourceOrigin.setName("SourceOrigin");
        sourceNode.setName("SourceNode");
        feedPump.initName("FeedPump");
        boosterInNode.setName("BoosterInNode");
        boosterPump.initName("BoosterPump");
        boosterOutNode.setName("BoosterOutNode");
        bypassValve.setName("BypassValve");
        outletResistance.setName("OutletResistance");
        sinkNode.setName("SinkNode");
        sinkOrigin.setName("SinkOrigin");

        sourceOrigin.connectTo(sourceNode);
        feedPump.getSuctionValve().connectTo(sourceNode);
        feedPump.getDischargeValve().connectTo(boosterInNode);
        boosterPump.getSuctionValve().connectTo(boosterInNode);
        boosterPump.getDischargeValve().connectTo(boosterOutNode);
        bypassValve.connectBetween(boosterOutNode, boosterInNode);
        outletResistance.connectBetween(boosterOutNode, sinkNode);
        sinkOrigin.connectTo(sinkNode);

        sourceOrigin.setOriginTemperature(SOURCE_TEMPERATURE);
        sinkOrigin.setOriginTemperature(SOURCE_TEMPERATURE);

        // A working point of 2e5 Pa at 100 kg/s results in two valves with
        // (3e5 Pa - 2e5 Pa) / 100 kg/s * 0.5 = 500 Pa s/kg each.
        feedPump.initCharacteristic(3e5, 2e5, 100.0);
        boosterPump.initCharacteristic(3e5, 2e5, 100.0);
        feedPump.setInitialCondition(true, true, true);
        boosterPump.setInitialCondition(true, true, true);
        // The pump assemblies apply their valve openings only when they run.
        feedPump.run();
        boosterPump.run();

        bypassValve.setResistanceFullOpen(1000.0);
        outletResistance.setResistanceParameter(1000.0);

        solver = new DomainAnalogySolver();
        solver.addNetwork(sourceNode);
    }

    private void runCycles(int cycles) {
        for (int idx = 0; idx < cycles; idx++) {
            solver.prepareCalculation();
            solver.doCalculation();
        }
    }

    /**
     * With a closed bypass valve, the fluid flows from the source through both
     * pumps into the sink without any circulation, which the solver already
     * handles. This test shows that the network itself is valid and that only
     * the circulation causes the failure of the test with the open bypass.
     */
    @Test
    public void testFlowWithClosedBypass() {
        bypassValve.setOpening(0.0);

        runCycles(5);

        assertEquals(sinkNode.getFlow(sinkOrigin), 200.0, 1e-6);
        assertTrue(boosterPump.getDischargeValve().isCalculationFinished());
        assertTrue(outletResistance.isCalculationFinished());
        assertTrue(sinkNode.temperatureUpdated(sinkOrigin));
        assertEquals(sinkNode.getTemperature(sinkOrigin),
                SOURCE_TEMPERATURE, 1e-9);
    }

    /**
     * With an open bypass valve, 60 kg/s circulate through the bypass and the
     * booster pump, which the solver resolves correctly for the flows, while
     * the temperatures in the circulation and behind it are not calculated.
     * This test reproduces the situation of the simulator and fails until the
     * solvers support a circulating flow without mass.
     */
    @Test
    public void testCirculationThroughOpenBypass() {
        bypassValve.setOpening(100.0);

        runCycles(5);

        // The flows are solved, so that the circulation exists.
        assertEquals(sinkNode.getFlow(sinkOrigin), 180.0, 1e-6);
        assertEquals(boosterOutNode.getFlow(bypassValve), 60.0, 1e-6);
        assertEquals(boosterInNode.getFlow(boosterPump.getSuctionValve()),
                240.0, 1e-6);

        // The temperatures of the circulation and behind it must be known.
        assertTrue(bypassValve.isCalculationFinished(),
                "The bypass valve that closes the circulation has no full "
                + "solution.");
        assertTrue(boosterPump.getSuctionValve().isCalculationFinished(),
                "The suction valve of the booster pump has no full solution.");
        assertTrue(outletResistance.isCalculationFinished(),
                "The outlet resistance behind the circulation has no full "
                + "solution.");
        assertTrue(sinkNode.temperatureUpdated(sinkOrigin),
                "The temperature of the fluid that flows into the sink origin "
                + "was not calculated.");
        assertEquals(sinkNode.getTemperature(sinkOrigin),
                SOURCE_TEMPERATURE, 1e-9);
    }
}
