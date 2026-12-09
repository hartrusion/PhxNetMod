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
 * Tests the DomainAnalogySolver with a heat fluid that circulates through a
 * pump and a bypass in parallel to it. The temperature of a heat fluid is only
 * known where an element forces it, such as an origin or an element with a
 * mass, and the elements without mass only pass the mixed temperature of
 * their inflows on to their outflows. Before the pumps got a fluid mass, the
 * mixing node in front of such a circulation waited for the temperature of
 * the flow that returns from the circulation, which itself waited for the
 * mixing node, so that no temperature was calculated in the circulation and
 * behind it. The fluid mass of the pump element gives its stored temperature
 * to the outflow, so that the circulation now has a known temperature.
 * <p>
 * The arrangement is taken from the condensate path of the RBMK simulator, in
 * which this was observed with two save games. A feed pump pumps the fluid from
 * the source origin to the inlet of a booster pump, which pumps it further
 * through an outlet resistance into the sink origin. Both pumps are
 * HeatFluidPump assemblies, so each one consists of a suction valve, a pump
 * element with a fluid mass and a discharge valve. A bypass valve is placed in
 * parallel to the booster pump, and as soon as it is open, part of the flow
 * returns through the bypass from the outlet to the inlet of the running
 * booster pump.
 *
 * <pre>
 *                         bypassValve
 *   source            +-------[X]---------+             sink
 *   Node              |                   |             Node
 *    o--- feedPump ---o--- boosterPump ---o----[R]--------o
 *   _|_            boosterIn        boosterOut  outlet   _|_
 *  source            Node              Node   Resistance  sink
 *  Origin                                                 Origin
 * </pre>
 * <p>
 * Both pumps have a total head of 3e5 Pa and two valves of 500 Pa s/kg each,
 * and the bypass valve and the outlet resistance have 1000 Pa s/kg each. With
 * a closed bypass, the flow is 6e5 Pa / 3000 Pa s/kg = 200 kg/s. With an open
 * bypass, the node equations of the two inner nodes give 1.2e5 Pa on the
 * booster inlet and 1.8e5 Pa on the booster outlet, so that 180 kg/s flow
 * through the network and 60 kg/s circulate through the bypass, while the
 * booster pump carries 240 kg/s. The fluid masses and the housings of both
 * pumps start with the temperature of the source origin, which is also the
 * ambient temperature of the housings, and no element adds heat, so the fluid
 * must leave into the sink origin with the temperature of the source origin.
 * <p>
 * LLM code generated with Claude Opus 5.5.
 *
 * @author Viktor Alexander Hartung
 */
public class PumpBypassCirculationTest {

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
        for (HeatFluidPump pump : new HeatFluidPump[]{feedPump, boosterPump}) {
            pump.getPumpEffortSource().setInitialTemperature(
                    SOURCE_TEMPERATURE);
            pump.getPumpHousing().setAmbientTemperature(SOURCE_TEMPERATURE);
            pump.getPumpHousing().setInitialWallTemperature(
                    SOURCE_TEMPERATURE);
        }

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
     * pumps into the sink without any circulation.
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
     * booster pump. The fluid mass of the booster pump gives its temperature
     * to the circulating flow, so that the temperatures in the circulation
     * and behind it are calculated in every cycle.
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
