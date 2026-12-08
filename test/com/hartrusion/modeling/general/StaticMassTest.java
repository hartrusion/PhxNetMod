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
package com.hartrusion.modeling.general;

import com.hartrusion.modeling.exceptions.ModelErrorException;
import com.hartrusion.modeling.heatfluid.HeatAbstractVolumizedHandler;
import com.hartrusion.modeling.heatfluid.HeatFlowSource;
import com.hartrusion.modeling.heatfluid.HeatFluidTank;
import com.hartrusion.modeling.heatfluid.HeatNode;
import com.hartrusion.modeling.heatfluid.HeatOrigin;
import com.hartrusion.modeling.heatfluid.HeatVolumizedHandler;
import com.hartrusion.modeling.phasedfluid.PhasedAbstractVolumizedHandler;
import com.hartrusion.modeling.phasedfluid.PhasedClosedSteamedReservoir;
import com.hartrusion.modeling.phasedfluid.PhasedFlowSource;
import com.hartrusion.modeling.phasedfluid.PhasedNode;
import com.hartrusion.modeling.phasedfluid.PhasedOrigin;
import com.hartrusion.modeling.phasedfluid.PhasedThermalVolumeHandler;
import com.hartrusion.modeling.phasedfluid.Water;
import com.hartrusion.modeling.solvers.DomainAnalogySolver;
import com.hartrusion.util.SimpleLogOut;
import static org.testng.Assert.*;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

/**
 * Tests the static mass of the elements with a variable mass, which keeps the
 * mixing calculation of temperature and heat energy alive if such an element
 * is drained below zero. Each test drains an element with a flow source of
 * 5 kg/s from 10 kg to -10 kg, which threw an exception before the static mass
 * was introduced, and then fills it with colder fluid. The first filling step
 * must mix the inflow only with the static mass of 1 kg, because the negative
 * stored mass is ignored and not subtracted from the static mass.
 * <p>
 * LLM code generated with Claude Opus 5.5.
 */
public class StaticMassTest {

    /**
     * Temperature of the fluid inside the element before draining, in K.
     */
    private static final double HOT_TEMPERATURE = 350.0;

    /**
     * Temperature of the fluid that fills the drained element, in K.
     */
    private static final double COLD_TEMPERATURE = 300.0;

    /**
     * Temperature after the first filling step, which mixes the static mass
     * of 1 kg with the hot temperature and 0.5 kg of inflow (5 kg/s for a step
     * time of 0.1 s) with the cold temperature.
     */
    private static final double MIXED_TEMPERATURE
            = (1.0 * HOT_TEMPERATURE + 0.5 * COLD_TEMPERATURE) / 1.5;

    @BeforeClass
    public static void setUpClass() throws Exception {
        // Keep Log out clean during test run
        SimpleLogOut.configureLoggingWarningsOnly();
    }

    @Test
    public void testHeatFluidTankDrainedBelowZero() {
        HeatFluidTank tank = new HeatFluidTank();
        HeatFlowSource flowSource = new HeatFlowSource();
        HeatOrigin origin = new HeatOrigin();
        HeatNode tankNode = new HeatNode();
        HeatNode originNode = new HeatNode();

        tank.setName("Tank");
        tank.connectTo(tankNode);
        flowSource.connectBetween(tankNode, originNode);
        origin.connectTo(originNode);
        tank.setTimeConstant(1.0);
        tank.setInitialMass(10.0);
        tank.getHeatHandler().setInitialTemperature(HOT_TEMPERATURE);
        origin.setOriginTemperature(COLD_TEMPERATURE);

        DomainAnalogySolver solver = new DomainAnalogySolver();
        solver.addNetwork(tankNode);

        flowSource.setFlow(5.0); // drain the tank
        for (int idx = 0; idx < 40; idx++) {
            solver.prepareCalculation();
            solver.doCalculation();
        }
        solver.prepareCalculation();
        assertEquals(tank.getMass(), -10.0, 1e-9);
        assertEquals(tank.getHeatHandler().getTemperature(), HOT_TEMPERATURE,
                1e-12);

        flowSource.setFlow(-5.0); // fill the tank
        solver.doCalculation();
        solver.prepareCalculation();
        assertEquals(tank.getHeatHandler().getTemperature(), MIXED_TEMPERATURE,
                1e-9);
    }

    @Test
    public void testPhasedClosedSteamedReservoirDrainedBelowZero() {
        double specificHeatCapacity = Water.INSTANCE.getSpecificHeatCapacity();
        PhasedClosedSteamedReservoir reservoir
                = new PhasedClosedSteamedReservoir(Water.INSTANCE);
        PhasedFlowSource flowSource = new PhasedFlowSource();
        PhasedOrigin origin = new PhasedOrigin();
        PhasedNode reservoirNode = new PhasedNode();
        PhasedNode originNode = new PhasedNode();

        reservoir.setName("Reservoir");
        reservoir.connectTo(reservoirNode);
        flowSource.connectBetween(reservoirNode, originNode);
        origin.connectTo(originNode);
        reservoir.setInitialMass(10.0);
        reservoir.setInitialTemperature(HOT_TEMPERATURE);
        origin.setOriginHeatEnergy(COLD_TEMPERATURE * specificHeatCapacity);

        DomainAnalogySolver solver = new DomainAnalogySolver();
        solver.addNetwork(reservoirNode);

        flowSource.setFlow(5.0); // drain the reservoir
        for (int idx = 0; idx < 40; idx++) {
            solver.prepareCalculation();
            solver.doCalculation();
        }
        solver.prepareCalculation();
        assertEquals(reservoir.getMass(), -10.0, 1e-9);
        assertEquals(reservoir.getTemperature(), HOT_TEMPERATURE, 1e-9);

        flowSource.setFlow(-5.0); // fill the reservoir
        solver.doCalculation();
        solver.prepareCalculation();
        assertEquals(reservoir.getTemperature(), MIXED_TEMPERATURE, 1e-9);
    }

    /**
     * An empty reservoir with a flow of 1 kg per step through it and a static
     * mass of only 0.1 kg must approach the inlet temperature without any
     * overshoot. If the mixing mass after the step was only the static mass,
     * because in and out flow cancel each other, each step would overshoot
     * the difference to the inlet temperature tenfold.
     */
    @Test
    public void testEmptyReservoirWithFlowThroughIsStable() {
        double specificHeatCapacity = Water.INSTANCE.getSpecificHeatCapacity();
        PhasedClosedSteamedReservoir reservoir
                = new PhasedClosedSteamedReservoir(Water.INSTANCE);
        PhasedOrigin inOrigin = new PhasedOrigin();
        PhasedOrigin outOrigin = new PhasedOrigin();
        PhasedFlowSource inFlowSource = new PhasedFlowSource();
        PhasedFlowSource outFlowSource = new PhasedFlowSource();
        PhasedNode inOriginNode = new PhasedNode();
        PhasedNode outOriginNode = new PhasedNode();
        PhasedNode inNode = new PhasedNode();
        PhasedNode outNode = new PhasedNode();

        reservoir.setName("Reservoir");
        inOrigin.connectTo(inOriginNode);
        inFlowSource.connectBetween(inOriginNode, inNode);
        reservoir.connectTo(inNode);
        reservoir.connectTo(outNode);
        outFlowSource.connectBetween(outNode, outOriginNode);
        outOrigin.connectTo(outOriginNode);
        reservoir.setStaticMass(0.1);
        reservoir.setInitialMass(0.0);
        reservoir.setInitialTemperature(HOT_TEMPERATURE);
        inOrigin.setOriginHeatEnergy(COLD_TEMPERATURE * specificHeatCapacity);
        inFlowSource.setFlow(10.0);
        outFlowSource.setFlow(10.0);

        DomainAnalogySolver solver = new DomainAnalogySolver();
        solver.addNetwork(inNode);

        double previousTemperature = HOT_TEMPERATURE;
        for (int idx = 0; idx < 20; idx++) {
            solver.prepareCalculation();
            assertTrue(reservoir.getTemperature() <= previousTemperature);
            assertTrue(reservoir.getTemperature() >= COLD_TEMPERATURE);
            previousTemperature = reservoir.getTemperature();
            solver.doCalculation();
        }
        assertEquals(reservoir.getMass(), 0.0, 1e-9);
        assertEquals(reservoir.getTemperature(), COLD_TEMPERATURE, 1e-9);
    }

    /**
     * Handlers of elements with a constant mass have no static mass, so they
     * must still reject a negative mass, while a static mass allows it.
     */
    @Test
    public void testNegativeMassNeedsStaticMass() {
        HeatAbstractVolumizedHandler handler = new HeatVolumizedHandler(null);
        assertThrows(ModelErrorException.class,
                () -> handler.setInnerThermalMass(-1.0));
        handler.setStaticMass(1.0);
        handler.setInnerThermalMass(-1.0);
        assertEquals(handler.getInnerThermalMass(), -1.0);
    }

    /**
     * Replacing the phased handler of the reservoir, as the condenser
     * assemblies do, must keep the static mass that was set before.
     */
    @Test
    public void testReplacedPhasedHandlerKeepsStaticMass() {
        PhasedClosedSteamedReservoir reservoir
                = new PhasedClosedSteamedReservoir(Water.INSTANCE);
        reservoir.setStaticMass(500.0);
        PhasedAbstractVolumizedHandler handler
                = new PhasedThermalVolumeHandler(Water.INSTANCE, reservoir);
        reservoir.setPhasedHandler(handler);
        assertEquals(handler.getStaticMass(), 500.0);
    }
}
