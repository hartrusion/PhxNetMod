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
package com.hartrusion.modeling.heatfluid;

import com.hartrusion.modeling.initial.AbstractIC;
import com.hartrusion.modeling.solvers.DomainAnalogySolver;
import com.hartrusion.util.SimpleLogOut;
import static org.testng.Assert.*;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;

/**
 * Tests the HeatNoMassWallExchanger in a heat fluid network that is solved by
 * the DomainAnalogySolver, which also triggers the dedicated solver of the
 * thermal wall network inside the element.
 *
 * <pre>
 *   srcOrigin    srcNode   flow     midNode  instance  sinkNode   sinkOrigin
 *     _|_ ----------o-------(-)-------o-------===-------o------- _|_
 * </pre>
 * <p>
 * LLM code generated with Claude Opus 5.5.
 *
 * @author Viktor Alexander Hartung
 */
public class HeatNoMassWallExchangerTest {

    /**
     * Specific heat capacity of water as used by the heat handler in J/kg/K.
     */
    private static final double SPEC_HEAT_CAP = 4200;

    private HeatNoMassWallExchanger instance;
    private HeatOrigin srcOrigin;
    private HeatOrigin sinkOrigin;
    private HeatNode srcNode;
    private HeatNode midNode;
    private HeatNode sinkNode;
    private HeatFlowSource flow;
    private DomainAnalogySolver solver;

    @BeforeClass
    public static void setUpClass() throws Exception {
        SimpleLogOut.configureLoggingWarningsOnly();
    }

    @BeforeMethod
    public void setUpMethod() {
        instance = new HeatNoMassWallExchanger();
        srcOrigin = new HeatOrigin();
        sinkOrigin = new HeatOrigin();
        srcNode = new HeatNode();
        midNode = new HeatNode();
        sinkNode = new HeatNode();
        flow = new HeatFlowSource();

        instance.setName("Exchanger");
        srcOrigin.setName("SrcOrigin");
        sinkOrigin.setName("SinkOrigin");
        srcNode.setName("SrcNode");
        midNode.setName("MidNode");
        sinkNode.setName("SinkNode");
        flow.setName("Flow");

        srcOrigin.connectToVia(flow, srcNode);
        flow.connectToVia(instance, midNode);
        instance.connectToVia(sinkOrigin, sinkNode);

        instance.setWallHeatCapacity(1000.0);
        instance.setWallToFluidConductance(8400.0);
        instance.setWallToAmbientConductance(0.0);
        instance.setAmbientTemperature(293.15);
        instance.setHeatSourcePower(0.0);

        solver = new DomainAnalogySolver();
        solver.addNetwork(srcNode);
    }

    private void runCycles(int cycles) {
        for (int idx = 0; idx < cycles; idx++) {
            solver.prepareCalculation();
            solver.doCalculation();
        }
    }

    /**
     * Without flow, the heat source heats up the wall with P / C, which is
     * 1 K/s here. The temperature that was integrated in a cycle becomes active
     * with the next cycle, so 301 cycles result in 30 s of heating.
     */
    @Test
    public void testHeatupWithoutFlow() {
        flow.setFlow(0.0);
        instance.setInitialWallTemperature(293.15);
        instance.setHeatSourcePower(1000.0);

        runCycles(301);

        assertTrue(instance.isCalculationFinished());
        assertEquals(instance.getHeatFlowToFluid(), 0.0, 1e-12);
        assertEquals(instance.getWallTemperature(), 323.15, 1e-9);
    }

    /**
     * With 2 kg/s, the capacity rate equals the conductance of 8400 W/K, so the
     * effectiveness is 1 - exp(-1) and the fluid leaves with 300 K plus this
     * fraction of the 50 K difference to the wall.
     */
    @Test
    public void testOutletTemperatureWithFlow() {
        flow.setFlow(2.0);
        srcOrigin.setOriginTemperature(300.0);
        instance.setInitialWallTemperature(350.0);

        runCycles(1);

        double effectiveness = 1.0 - Math.exp(-1.0);
        double outletTemperature = sinkNode.getTemperature(sinkOrigin);
        assertTrue(instance.isCalculationFinished());
        assertEquals(outletTemperature, 300.0 + effectiveness * 50.0, 1e-9);
        assertEquals(instance.getHeatFlowToFluid(),
                2.0 * SPEC_HEAT_CAP * (outletTemperature - 300.0), 1e-6);
        // The wall loses exactly this heat flow in the next cycle.
        runCycles(1);
        assertEquals(instance.getWallTemperature(),
                350.0 - 0.1 * 8400.0 * effectiveness * 50.0 / 1000.0, 1e-9);
    }

    /**
     * Reversed flow enters the element from the sink side and leaves it
     * towards the flow source with the same heat transfer.
     */
    @Test
    public void testReversedFlow() {
        flow.setFlow(-2.0);
        srcOrigin.setOriginTemperature(280.0);
        sinkOrigin.setOriginTemperature(300.0);
        instance.setInitialWallTemperature(350.0);

        runCycles(1);

        double effectiveness = 1.0 - Math.exp(-1.0);
        assertTrue(instance.isCalculationFinished());
        assertEquals(midNode.getTemperature(flow),
                300.0 + effectiveness * 50.0, 1e-9);
    }

    /**
     * Without heat source and flow, the wall cools down towards the ambient
     * with a time constant of C / G = 10 s, which leaves less than 0.01 K of
     * the initial 100 K after 100 s.
     */
    @Test
    public void testCooldownToAmbient() {
        flow.setFlow(0.0);
        instance.setWallToAmbientConductance(100.0);
        instance.setInitialWallTemperature(393.15);

        runCycles(1001);

        assertEquals(instance.getWallTemperature(), 293.15, 0.01);
    }

    /**
     * A flow that stops must not leave any heat transfer to the fluid, while
     * the network is still solved completely.
     */
    @Test
    public void testFlowStops() {
        flow.setFlow(2.0);
        srcOrigin.setOriginTemperature(300.0);
        instance.setInitialWallTemperature(350.0);
        runCycles(1);
        assertTrue(instance.getHeatFlowToFluid() > 0.0);

        flow.setFlow(0.0);
        runCycles(1);

        assertTrue(instance.isCalculationFinished());
        assertEquals(instance.getHeatFlowToFluid(), 0.0, 1e-12);
    }

    /**
     * The wall temperature is stored and restored as initial condition.
     */
    @Test
    public void testInitialCondition() {
        instance.setInitialWallTemperature(333.0);
        AbstractIC state = instance.getState();
        instance.setInitialWallTemperature(300.0);

        instance.setInitialCondition(state);

        assertEquals(instance.getWallTemperature(), 333.0, 1e-12);
    }
}
