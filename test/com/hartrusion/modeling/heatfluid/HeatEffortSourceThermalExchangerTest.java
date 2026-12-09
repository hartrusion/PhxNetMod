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

import com.hartrusion.modeling.assemblies.PumpHousing;
import com.hartrusion.modeling.initial.AbstractIC;
import com.hartrusion.modeling.initial.TemperatureIC;
import com.hartrusion.modeling.solvers.DomainAnalogySolver;
import com.hartrusion.util.SimpleLogOut;
import java.util.List;
import static org.testng.Assert.*;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;

/**
 * Tests the HeatEffortSourceThermalExchanger together with the PumpHousing in
 * a heat fluid network that is solved by the DomainAnalogySolver, which also
 * finds and solves the thermal network of the housing through the coupling of
 * the pump element.
 * <p>
 * The pump element pumps the fluid from the source origin through a suction
 * resistance and a discharge resistance into the sink origin, as in the pump
 * assemblies. Both origins have the same pressure and both resistances have
 * 0.5e5 Pa s/kg, so that a pump effort of 1e5 Pa results in a flow of 1 kg/s
 * and a pump effort of zero in no flow at all.
 *
 * <pre>
 *   source   suction    pumpIn      pump      pumpOut  discharge   sink
 *   Node    Resistance   Node  (fluid mass)    Node   Resistance   Node
 *    o---------[R]--------o--------(|)--------o---------[R]--------o
 *   _|_                                                           _|_
 *  sourceOrigin (0 Pa, 300 K)                         sinkOrigin (0 Pa)
 * </pre>
 * <p>
 * The fluid mass of 10 kg and the wall with 42 kJ/K have the same heat
 * capacity of 42 kJ/K, and the conductance of 4200 W/K between them results in
 * time constants of 10 s for both masses, which is far above the step time of
 * 0.1 s. The wall has no heat loss to the ambient in these tests, so that the
 * whole waste heat of 4200 W ends up in the fluid mass and the wall.
 * <p>
 * LLM code generated with Claude Opus 5.5.
 *
 * @author Viktor Alexander Hartung
 */
public class HeatEffortSourceThermalExchangerTest {

    private static final double SOURCE_TEMPERATURE = 300.0;
    private static final double SPECIFIC_HEAT_CAPACITY = 4200.0;
    private static final double FLUID_MASS = 10.0;
    private static final double WALL_HEAT_CAPACITY = 42000.0;
    private static final double WALL_TO_FLUID_CONDUCTANCE = 4200.0;
    private static final double WASTE_HEAT = 4200.0;
    private static final double STEP_TIME = 0.1;

    /**
     * Pump effort in Pa that results in a flow of 1 kg/s.
     */
    private static final double PUMP_EFFORT_FLOW = 1e5;

    private HeatOrigin sourceOrigin;
    private HeatNode sourceNode;
    private HeatSimpleFlowResistance suctionResistance;
    private HeatNode pumpInNode;
    private HeatEffortSourceThermalExchanger pump;
    private PumpHousing housing;
    private HeatNode pumpOutNode;
    private HeatSimpleFlowResistance resistance;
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
        suctionResistance = new HeatSimpleFlowResistance();
        pumpInNode = new HeatNode();
        pump = new HeatEffortSourceThermalExchanger();
        housing = new PumpHousing(pump);
        pumpOutNode = new HeatNode();
        resistance = new HeatSimpleFlowResistance();
        sinkNode = new HeatNode();
        sinkOrigin = new HeatOrigin();

        sourceOrigin.setName("SourceOrigin");
        sourceNode.setName("SourceNode");
        suctionResistance.setName("SuctionResistance");
        pumpInNode.setName("PumpInNode");
        pump.setName("Pump");
        housing.initName("Housing");
        pumpOutNode.setName("PumpOutNode");
        resistance.setName("Resistance");
        sinkNode.setName("SinkNode");
        sinkOrigin.setName("SinkOrigin");

        sourceOrigin.connectTo(sourceNode);
        suctionResistance.connectBetween(sourceNode, pumpInNode);
        pump.connectBetween(pumpInNode, pumpOutNode);
        resistance.connectBetween(pumpOutNode, sinkNode);
        sinkOrigin.connectTo(sinkNode);

        sourceOrigin.setOriginTemperature(SOURCE_TEMPERATURE);
        sinkOrigin.setOriginTemperature(SOURCE_TEMPERATURE);
        suctionResistance.setResistanceParameter(0.5e5);
        resistance.setResistanceParameter(0.5e5);

        pump.setMass(FLUID_MASS);
        pump.setInitialTemperature(SOURCE_TEMPERATURE);
        housing.setWallHeatCapacity(WALL_HEAT_CAPACITY);
        housing.setWallToFluidConductance(WALL_TO_FLUID_CONDUCTANCE);
        housing.setWallToAmbientConductance(0.0);
        housing.setInitialWallTemperature(SOURCE_TEMPERATURE);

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
     * The sub networks of the housing, which are the heat source and the
     * series of the fluid temperature and the conductance to the wall, must be
     * solved by dedicated solvers, so that a pump does not need a thread of
     * its own. The solver of the same network with an effort source without
     * mass and without housing must therefore have the same number of tasks
     * that it solves in parallel.
     */
    @Test
    public void testHousingNeedsNoParallelSolver() {
        System.out.println("testHousingNeedsNoParallelSolver");
        HeatOrigin compareSourceOrigin = new HeatOrigin();
        HeatNode compareSourceNode = new HeatNode();
        HeatSimpleFlowResistance compareSuctionResistance
                = new HeatSimpleFlowResistance();
        HeatNode comparePumpInNode = new HeatNode();
        HeatEffortSource comparePump = new HeatEffortSource();
        HeatNode comparePumpOutNode = new HeatNode();
        HeatSimpleFlowResistance compareResistance
                = new HeatSimpleFlowResistance();
        HeatNode compareSinkNode = new HeatNode();
        HeatOrigin compareSinkOrigin = new HeatOrigin();
        compareSourceOrigin.connectTo(compareSourceNode);
        compareSuctionResistance.connectBetween(compareSourceNode,
                comparePumpInNode);
        comparePump.connectBetween(comparePumpInNode, comparePumpOutNode);
        compareResistance.connectBetween(comparePumpOutNode, compareSinkNode);
        compareSinkOrigin.connectTo(compareSinkNode);
        compareSuctionResistance.setResistanceParameter(0.5e5);
        compareResistance.setResistanceParameter(0.5e5);
        DomainAnalogySolver compareSolver = new DomainAnalogySolver();
        compareSolver.addNetwork(compareSourceNode);

        assertEquals(solver.getParallelTaskCount(),
                compareSolver.getParallelTaskCount());
        assertTrue(solver.getFlowLoops().isEmpty());
    }

    /**
     * Without flow, the waste heat heats up the wall and, through the wall,
     * the fluid mass that is trapped inside the pump. Because both masses use
     * the same heat flow between them in each cycle, the energy that both
     * masses store must equal the waste heat of all integrated cycles.
     */
    @Test
    public void testDeadHeadConservesEnergy() {
        System.out.println("testDeadHeadConservesEnergy");
        pump.setEffort(0.0);
        housing.setHeatSourcePower(WASTE_HEAT);
        int cycles = 1000;

        runCycles(cycles);
        assertEquals(pumpOutNode.getFlow(resistance), 0.0);
        // The next preparation takes over the values that the last cycle
        // integrated, so that both masses contain all cycles.
        solver.prepareCalculation();

        double storedEnergy = WALL_HEAT_CAPACITY
                * (housing.getWallTemperature() - SOURCE_TEMPERATURE)
                + FLUID_MASS * SPECIFIC_HEAT_CAPACITY
                * (pump.getTemperature() - SOURCE_TEMPERATURE);
        assertEquals(storedEnergy, WASTE_HEAT * cycles * STEP_TIME,
                1e-6 * WASTE_HEAT * cycles * STEP_TIME);
        // The wall is heated directly and must be warmer than the fluid.
        assertTrue(housing.getWallTemperature() > pump.getTemperature());
        assertTrue(pump.getTemperature() > SOURCE_TEMPERATURE);
    }

    /**
     * With a flow of 1 kg/s and a waste heat of 4200 W, the fluid must leave
     * the pump 1 K above its inlet temperature in the steady state, and the
     * wall must be another 1 K warmer, so that the conductance of 4200 W/K
     * transfers the whole waste heat into the fluid.
     */
    @Test
    public void testSteadyStateWithFlow() {
        System.out.println("testSteadyStateWithFlow");
        pump.setEffort(PUMP_EFFORT_FLOW);
        housing.setHeatSourcePower(WASTE_HEAT);

        runCycles(10000);

        assertEquals(pumpOutNode.getFlow(resistance), 1.0, 1e-9);
        assertTrue(sinkNode.temperatureUpdated(sinkOrigin));
        assertEquals(sinkNode.getTemperature(sinkOrigin),
                SOURCE_TEMPERATURE + 1.0, 1e-6);
        assertEquals(housing.getWallTemperature(),
                SOURCE_TEMPERATURE + 2.0, 1e-6);
        assertEquals(housing.getHeatFlowToFluid(), WASTE_HEAT, 1e-3);
    }

    /**
     * A hot wall heats up the fluid that flows through the pump, but the
     * outlet temperature must never exceed the wall temperature, which a
     * fluid without mass could do with a constant conductance. The fluid mass
     * is at least as large as the conductance multiplied by the step time and
     * divided by the specific heat capacity, so that each new fluid temperature
     * is a weighted mean of the old one, the inlet and the wall temperature.
     */
    @Test
    public void testOutletStaysBelowWallTemperature() {
        System.out.println("testOutletStaysBelowWallTemperature");
        pump.setEffort(PUMP_EFFORT_FLOW);
        housing.setInitialWallTemperature(400.0);

        for (int idx = 0; idx < 2000; idx++) {
            solver.prepareCalculation();
            solver.doCalculation();
            assertTrue(sinkNode.temperatureUpdated(sinkOrigin));
            assertTrue(sinkNode.getTemperature(sinkOrigin)
                    <= housing.getWallTemperature());
            assertTrue(sinkNode.getTemperature(sinkOrigin)
                    >= SOURCE_TEMPERATURE);
        }
    }

    /**
     * The temperature of the fluid mass is part of the network condition of
     * the solver under the name of the pump element, together with the wall
     * temperature under the name of the wall mass, and both are restored.
     */
    @Test
    public void testStateIsSavedAndRestored() {
        System.out.println("testStateIsSavedAndRestored");
        pump.setEffort(0.0);
        housing.setHeatSourcePower(WASTE_HEAT);
        runCycles(100);
        List<AbstractIC> saved = solver.getCurrentNetworkCondition();
        double savedFluidTemperature = pump.getTemperature();
        double savedWallTemperature = housing.getWallTemperature();

        boolean pumpFound = false;
        boolean wallFound = false;
        for (AbstractIC ic : saved) {
            if (ic.getElementName().equals("Pump")) {
                pumpFound = true;
                assertEquals(((TemperatureIC) ic).getTemperature(),
                        savedFluidTemperature);
            } else if (ic.getElementName().equals("HousingWallMass")) {
                wallFound = true;
            }
        }
        assertTrue(pumpFound);
        assertTrue(wallFound);

        runCycles(100);
        assertNotEquals(pump.getTemperature(), savedFluidTemperature);
        solver.setNetworkInitialCondition(saved);
        assertEquals(pump.getTemperature(), savedFluidTemperature);
        assertEquals(housing.getWallTemperature(), savedWallTemperature);
    }
}
