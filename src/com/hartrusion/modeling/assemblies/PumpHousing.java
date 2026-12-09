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
package com.hartrusion.modeling.assemblies;

import com.hartrusion.modeling.PhysicalDomain;
import com.hartrusion.modeling.general.FlowSource;
import com.hartrusion.modeling.general.GeneralNode;
import com.hartrusion.modeling.general.LinearDissipator;
import com.hartrusion.modeling.general.OpenOrigin;
import com.hartrusion.modeling.general.SelfCapacitance;
import com.hartrusion.modeling.heatfluid.HeatEffortSourceThermalExchanger;
import com.hartrusion.modeling.initial.EnergyStorageIC;

/**
 * Thermal model of the housing of a pump, which is a wall with a heat capacity
 * of its own that is heated by the waste heat of the motor, loses heat to the
 * ambient and exchanges heat with the fluid mass inside the pump. While no
 * fluid flows, the heat accumulates in the housing and the fluid mass, and it
 * is carried away as soon as the fluid flows again.
 * <p>
 * The fluid mass is the {@link HeatEffortSourceThermalExchanger} that serves
 * as the pump in the heat fluid network. The assembly connects the thermal
 * effort source of that element, which represents the temperature of the
 * fluid mass, with a dissipator to the wall, so that fluid and wall form a
 * heat exchanger between two masses, in which each mass is represented by an
 * effort of the thermal domain:
 *
 * <pre>
 *                wallNode (wall temperature)
 *     .-------------o--------------.--------------.
 *     |             |              |              |
 *     X wallTo-    (^) heatSource  X wallToFluid === wallMass
 *     X Ambient     |              X
 *     o-------------'              o fluidNode
 *     | ambientNode                |
 *    _|_ ambientOrigin            (|) thermal effort source of the pump
 *                                  |   (fluid temperature)
 *                                  o thermal node of the pump
 *                                 _|_ thermal origin of the pump
 * </pre>
 * <p>
 * The pump element is coupled to its thermal effort source, so that the
 * DomainAnalogySolver finds this network while it traverses the heat fluid
 * network and solves both in the same cycle. The solver cuts the network at
 * the ambient node, the wall node and the thermal node of the pump, as each of
 * them has a forced effort. It solves the dissipator to the ambient directly by
 * Ohm's law, the heat source with OneEffortOneFlowSourceCircle and the series
 * of the thermal effort source of the pump and the dissipator to the wall with
 * DualEffortSeriesResistors, so that no network of a pump needs a nodal
 * analysis or a thread of its own. Because the wall mass is an element of the
 * solver, its temperature is saved and restored with the initial conditions of
 * the solver, as the temperature of the fluid mass is saved by the pump
 * element.
 * <p>
 * The assembly holds no state of its own and only creates, connects and
 * parametrizes the elements of the thermal network. The heat exchange between
 * wall and fluid is calculated with the temperatures of the previous cycle,
 * so that the time constants of both masses, which are their heat capacities
 * divided by the sum of their conductances, have to be larger than the step
 * time of the solver.
 * <p>
 * LLM code generated with Claude Opus 5.5.
 *
 * @author Viktor Alexander Hartung
 */
public class PumpHousing {

    /**
     * Temperature of the ambient and initial temperature of the wall in K,
     * which is used until other values are set.
     */
    private static final double DEFAULT_AMBIENT_TEMPERATURE = 293.15;

    /**
     * Heat capacity of the wall in J/K until a value is set with
     * setWallHeatCapacity. It is a placeholder that only keeps the assembly
     * usable without parametrization.
     */
    private static final double DEFAULT_WALL_HEAT_CAPACITY = 1.0e5;

    /**
     * Thermal conductance between wall and fluid in W/K until a value is set
     * with setWallToFluidConductance.
     */
    private static final double DEFAULT_WALL_TO_FLUID_CONDUCTANCE = 1.0e3;

    /**
     * Thermal conductance between wall and ambient in W/K until a value is
     * set with setWallToAmbientConductance.
     */
    private static final double DEFAULT_WALL_TO_AMBIENT_CONDUCTANCE = 1.0e2;

    private final OpenOrigin ambientOrigin;
    private final GeneralNode ambientNode;
    private final GeneralNode wallNode;
    private final GeneralNode fluidNode;
    private final LinearDissipator wallToAmbient;
    private final LinearDissipator wallToFluid;
    private final FlowSource heatSource;
    private final SelfCapacitance wallMass;

    /**
     * Creates the thermal network of the housing and connects it to the
     * thermal effort source of the given pump element.
     *
     * @param pump Pump element whose fluid mass exchanges heat with the wall
     */
    public PumpHousing(HeatEffortSourceThermalExchanger pump) {
        ambientOrigin = new OpenOrigin(PhysicalDomain.THERMAL);
        ambientNode = new GeneralNode(PhysicalDomain.THERMAL);
        wallNode = new GeneralNode(PhysicalDomain.THERMAL);
        fluidNode = new GeneralNode(PhysicalDomain.THERMAL);
        wallToAmbient = new LinearDissipator(PhysicalDomain.THERMAL);
        wallToFluid = new LinearDissipator(PhysicalDomain.THERMAL);
        heatSource = new FlowSource(PhysicalDomain.THERMAL);
        wallMass = new SelfCapacitance(PhysicalDomain.THERMAL);

        ambientOrigin.connectTo(ambientNode);
        wallToAmbient.connectBetween(ambientNode, wallNode);
        // Node 0 of a flow source is the node where the flow is taken from.
        heatSource.connectBetween(ambientNode, wallNode);
        wallMass.connectTo(wallNode);
        // The wall node is node 0, so the flow from the wall node towards this
        // dissipator is the heat flow into the fluid.
        wallToFluid.connectBetween(wallNode, fluidNode);
        pump.getInnerThermalEffortSource().connectTo(fluidNode);

        ambientOrigin.setEffort(DEFAULT_AMBIENT_TEMPERATURE);
        wallToAmbient.setConductanceParameter(
                DEFAULT_WALL_TO_AMBIENT_CONDUCTANCE);
        wallToFluid.setConductanceParameter(DEFAULT_WALL_TO_FLUID_CONDUCTANCE);
        heatSource.setFlow(0.0);
        wallMass.setTimeConstant(DEFAULT_WALL_HEAT_CAPACITY);
        setInitialWallTemperature(DEFAULT_AMBIENT_TEMPERATURE);
    }

    /**
     * Names the elements and nodes of the thermal network with the given
     * prefix. The name of the wall mass identifies the wall temperature in
     * the saved initial conditions.
     *
     * @param name Prefix for the names of all elements and nodes
     */
    public void initName(String name) {
        ambientOrigin.setName(name + "AmbientOrigin");
        ambientNode.setName(name + "AmbientNode");
        wallNode.setName(name + "WallNode");
        fluidNode.setName(name + "FluidNode");
        wallToAmbient.setName(name + "WallToAmbient");
        wallToFluid.setName(name + "WallToFluid");
        heatSource.setName(name + "HeatSource");
        wallMass.setName(name + "WallMass");
    }

    /**
     * Sets the heat capacity of the wall, which is the product of the wall mass
     * and its specific heat capacity.
     *
     * @param heatCapacity Heat capacity in J/K
     */
    public void setWallHeatCapacity(double heatCapacity) {
        if (heatCapacity <= 0.0) {
            throw new IllegalArgumentException(
                    "Heat capacity of the wall has to be a positive value.");
        }
        wallMass.setTimeConstant(heatCapacity);
    }

    /**
     * Sets the thermal conductance kA between wall and fluid mass. It has to be
     * positive, because a dissipator without conductance would be an open
     * connection, which the solver of this part of the network does not
     * support.
     *
     * @param conductance Thermal conductance in W/K
     */
    public void setWallToFluidConductance(double conductance) {
        if (conductance <= 0.0) {
            throw new IllegalArgumentException(
                    "Conductance between wall and fluid has to be a positive "
                    + "value.");
        }
        wallToFluid.setConductanceParameter(conductance);
    }

    /**
     * Sets the thermal conductance between wall and ambient, which defines how
     * fast the wall cools down to the ambient temperature.
     *
     * @param conductance Thermal conductance in W/K, zero for no heat loss
     */
    public void setWallToAmbientConductance(double conductance) {
        if (conductance < 0.0) {
            throw new IllegalArgumentException(
                    "Conductance must not be a negative value.");
        }
        wallToAmbient.setConductanceParameter(conductance);
    }

    /**
     * @param temperature Ambient temperature in K
     */
    public void setAmbientTemperature(double temperature) {
        ambientOrigin.setEffort(temperature);
    }

    /**
     * Sets the power of the heat source which heats up the wall, for a pump
     * this is the waste heat of the motor while it is running.
     *
     * @param power Heat flow into the wall in W
     */
    public void setHeatSourcePower(double power) {
        heatSource.setFlow(power);
    }

    /**
     * Sets the wall temperature before the simulation starts. The initial
     * condition of the capacitance is used instead of setInitialEffort,
     * because it also replaces the value that was already integrated for the
     * next cycle.
     *
     * @param temperature Wall temperature in K
     */
    public void setInitialWallTemperature(double temperature) {
        EnergyStorageIC wallIc = new EnergyStorageIC();
        wallIc.setElementName(wallMass.toString());
        wallIc.setStateValue(temperature);
        wallMass.setInitialCondition(wallIc);
    }

    /**
     * Get the current temperature of the wall, which is the state value of the
     * wall mass that is used for the calculation of the current cycle.
     *
     * @return Wall temperature in K
     */
    public double getWallTemperature() {
        return wallMass.getEffort();
    }

    /**
     * @return Heat flow from the wall into the fluid mass in W of the last
     * calculated cycle, negative if the fluid heats up the wall.
     */
    public double getHeatFlowToFluid() {
        return wallNode.getFlow(wallToFluid);
    }
}
