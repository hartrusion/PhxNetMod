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

import com.hartrusion.modeling.ElementType;
import com.hartrusion.modeling.PhysicalDomain;
import com.hartrusion.modeling.general.FlowSource;
import com.hartrusion.modeling.general.GeneralNode;
import com.hartrusion.modeling.general.LinearDissipator;
import com.hartrusion.modeling.general.OpenOrigin;
import com.hartrusion.modeling.general.SelfCapacitance;
import com.hartrusion.modeling.initial.AbstractIC;
import com.hartrusion.modeling.initial.EnergyStorageIC;
import com.hartrusion.modeling.initial.HeatNoMassWallExchangerIC;
import com.hartrusion.modeling.initial.InitialConditions;

/**
 * Heat fluid element without fluid mass that exchanges heat with a wall, which
 * has its own heat capacity, is heated by a constant heat source and loses heat
 * to the ambient. It was made for the housing of a pump, which is heated by the
 * waste heat of its motor and transfers this heat to the pumped fluid, so that
 * the heat accumulates in the housing while no fluid flows and is released as
 * soon as the fluid flows again.
 * <p>
 * The element is a flow-through element of the heat fluid domain without any
 * hydraulic property, so it is bridged like {@link HeatThermalExchanger} and
 * can be placed in series with any other element of a flow path. The wall is
 * modeled by a small network of the thermal domain that each instance owns:
 *
 * <pre>
 *                wallNode (wall temperature)
 *     .-------------o--------------.--------------.
 *     |             |              |              |
 *     X wallTo-    (^) heatSource  X wallToFluid === wallMass
 *     X Ambient     |              |
 *     o-------------'              o fluidNode
 *     | ambientNode                |
 *    _|_ ambientOrigin            _|_ fluidOrigin (inlet temperature)
 * </pre>
 * <p>
 * The element is coupled to fluidOrigin with setCoupledElement, so that the
 * DomainAnalogySolver finds the thermal network while it traverses the heat
 * fluid network and solves both in the same cycle. Because the wall mass is an
 * element of the solver, its temperature is saved and restored with the
 * initial conditions of the solver.
 * The solver cuts the thermal network at all three nodes, as each of them has
 * a forced effort, so that it calculates both dissipators directly by Ohm's
 * law and solves the heat source with OneEffortOneFlowSourceCircle.
 * <p>
 * The solver calculates fluidOrigin at the beginning of each cycle, before the
 * heat handler of this element knows the inlet temperature of this cycle. The
 * heat handler therefore stores the inlet temperature and the conductance
 * between wall and fluid of the current cycle, and {@link #prepareCalculation()}
 * applies them to the thermal network for the next cycle. The heat flow into
 * the fluid is thus based on the inlet temperature and the flow of the
 * previous cycle, whereas the heat handler gives exactly this heat flow to the
 * fluid that flows in the current cycle, so that no energy is lost.
 * <p>
 * The fluid side that was applied in a cycle is therefore a state of this
 * element, which it saves as HeatNoMassWallExchangerIC. A saved state contains
 * the values of the saved cycle and not those determined for the next cycle,
 * because the wall mass also saves the temperature of the saved cycle, so that
 * the network repeats the saved cycle consistently after loading.
 * <p>
 * Because the fluid has no mass, a constant thermal resistance between wall and
 * fluid would let the outlet temperature exceed the wall temperature for small
 * flows. The heat handler therefore uses the effective conductance of a
 * massless fluid along a wall of constant temperature, which approaches the
 * conductance of the wall for large flows. The resistance is open while there
 * is no flow.
 * <p>
 * LLM code generated with Claude Opus 5.5.
 *
 * @author Viktor Alexander Hartung
 */
public class HeatNoMassWallExchanger extends HeatPassive
        implements InitialConditions {

    /**
     * Temperature of the ambient and initial temperature of the wall in K,
     * which is used until other values are set.
     */
    private static final double DEFAULT_AMBIENT_TEMPERATURE = 293.15;

    /**
     * Heat capacity of the wall in J/K until a value is set with
     * setWallHeatCapacity. It is a placeholder that only keeps the element
     * usable without parametrization.
     */
    private static final double DEFAULT_WALL_HEAT_CAPACITY = 1.0e5;

    /**
     * Thermal conductance between wall and fluid in W/K until a value is set
     * with setWallToFluidConductance.
     */
    private static final double DEFAULT_WALL_TO_FLUID_CONDUCTANCE = 1.0e4;

    /**
     * Thermal conductance between wall and ambient in W/K until a value is
     * set with setWallToAmbientConductance.
     */
    private static final double DEFAULT_WALL_TO_AMBIENT_CONDUCTANCE = 1.0e2;

    private final OpenOrigin ambientOrigin;
    private final OpenOrigin fluidOrigin;
    private final GeneralNode ambientNode;
    private final GeneralNode fluidNode;
    private final GeneralNode wallNode;
    private final LinearDissipator wallToAmbient;
    private final LinearDissipator wallToFluid;
    private final FlowSource heatSource;
    private final SelfCapacitance wallMass;

    private final HeatNoMassWallExchangerHandler heatHandler;

    /**
     * Thermal conductance kA between wall and fluid in W/K, which is the limit
     * of the effective conductance for a large fluid flow.
     */
    private double wallToFluidConductance = DEFAULT_WALL_TO_FLUID_CONDUCTANCE;

    /**
     * Inlet temperature of the fluid in K that is applied to fluidOrigin in
     * the current cycle, which is part of the saved state.
     */
    private double fluidTemperature = DEFAULT_AMBIENT_TEMPERATURE;

    /**
     * Effective conductance between wall and fluid in W/K that is applied to
     * wallToFluid in the current cycle, which is part of the saved state.
     */
    private double fluidConductance = 0.0;

    /**
     * Inlet temperature of the fluid in K that the heat handler determined in
     * the current cycle and that is applied to fluidOrigin for the next cycle.
     */
    private double nextFluidTemperature = DEFAULT_AMBIENT_TEMPERATURE;

    /**
     * Effective conductance between wall and fluid in W/K that the heat
     * handler determined in the current cycle and that is applied to
     * wallToFluid for the next cycle. Zero opens the connection, which is the
     * state until the first flow occurs.
     */
    private double nextFluidConductance = 0.0;

    public HeatNoMassWallExchanger() {
        elementType = ElementType.BRIDGED;
        heatHandler = new HeatNoMassWallExchangerHandler(this);
        // HeatPassive requires to have this interface used with the used
        // heat handler instance.
        heatHandlerInterface = heatHandler;

        ambientOrigin = new OpenOrigin(PhysicalDomain.THERMAL);
        fluidOrigin = new OpenOrigin(PhysicalDomain.THERMAL);
        ambientNode = new GeneralNode(PhysicalDomain.THERMAL);
        fluidNode = new GeneralNode(PhysicalDomain.THERMAL);
        wallNode = new GeneralNode(PhysicalDomain.THERMAL);
        wallToAmbient = new LinearDissipator(PhysicalDomain.THERMAL);
        wallToFluid = new LinearDissipator(PhysicalDomain.THERMAL);
        heatSource = new FlowSource(PhysicalDomain.THERMAL);
        wallMass = new SelfCapacitance(PhysicalDomain.THERMAL);

        ambientOrigin.connectTo(ambientNode);
        fluidOrigin.connectTo(fluidNode);
        wallToAmbient.connectBetween(ambientNode, wallNode);
        // The wall node is node 0, so the flow from the wall node towards this
        // dissipator is the heat flow into the fluid.
        wallToFluid.connectBetween(wallNode, fluidNode);
        // Node 0 of a flow source is the node where the flow is taken from.
        heatSource.connectBetween(ambientNode, wallNode);
        wallMass.connectTo(wallNode);

        // The fluid origin is the interface between the heat fluid domain and
        // the thermal network, so the solver finds the network through it.
        setCoupledElement(fluidOrigin);

        ambientOrigin.setEffort(DEFAULT_AMBIENT_TEMPERATURE);
        fluidOrigin.setEffort(fluidTemperature);
        wallToAmbient.setConductanceParameter(
                DEFAULT_WALL_TO_AMBIENT_CONDUCTANCE);
        wallToFluid.setConductanceParameter(fluidConductance);
        heatSource.setFlow(0.0);
        wallMass.setTimeConstant(DEFAULT_WALL_HEAT_CAPACITY);
        setInitialWallTemperature(DEFAULT_AMBIENT_TEMPERATURE);
    }

    /**
     * Sets the name of this element and derives the names of the elements and
     * nodes of the thermal wall network from it. The name of the wall mass
     * identifies the wall temperature in the saved initial conditions.
     *
     * @param name Name of this element
     */
    @Override
    public void setName(String name) {
        super.setName(name);
        ambientOrigin.setName(name + "AmbientOrigin");
        fluidOrigin.setName(name + "FluidOrigin");
        ambientNode.setName(name + "AmbientNode");
        fluidNode.setName(name + "FluidNode");
        wallNode.setName(name + "WallNode");
        wallToAmbient.setName(name + "WallToAmbient");
        wallToFluid.setName(name + "WallToFluid");
        heatSource.setName(name + "HeatSource");
        wallMass.setName(name + "WallMass");
    }

    /**
     * Prepares the heat fluid side and applies the fluid side of the previous
     * cycle to the thermal network. The elements of the thermal network are
     * prepared by the solver itself, and the order of both preparations does
     * not matter, because the preparation of origin and dissipator does not
     * change the values that are set here.
     */
    @Override
    public void prepareCalculation() {
        super.prepareCalculation(); // also calls the heat handler
        fluidTemperature = nextFluidTemperature;
        fluidConductance = nextFluidConductance;
        fluidOrigin.setEffort(fluidTemperature);
        wallToFluid.setConductanceParameter(fluidConductance);
    }

    @Override
    public void setStepTime(double dt) {
        wallMass.setStepTime(dt);
    }

    /**
     * Stores the fluid side of the current cycle, which prepareCalculation
     * applies to the thermal network for the next cycle. Called once per cycle
     * from the heat handler of this element.
     *
     * @param inletTemperature Inlet temperature of the fluid in K
     * @param effectiveConductance Effective conductance between wall and fluid
     * in W/K, a value of zero opens the connection
     */
    void setFluidSideForNextCycle(double inletTemperature,
            double effectiveConductance) {
        nextFluidTemperature = inletTemperature;
        nextFluidConductance = effectiveConductance;
    }

    /**
     * Checks if the solver has already calculated the heat flow between wall
     * and fluid in the current cycle, which the heat handler waits for before
     * it sets the outlet temperature.
     *
     * @return true if the heat flow of the current cycle is known
     */
    boolean isHeatFlowToFluidCalculated() {
        return wallNode.flowUpdated(wallToFluid);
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
     * Sets the thermal conductance kA between wall and fluid. The heat handler
     * uses it to calculate the effective conductance for the current flow,
     * which approaches this value for large flows.
     *
     * @param conductance Thermal conductance in W/K
     */
    public void setWallToFluidConductance(double conductance) {
        if (conductance < 0.0) {
            throw new IllegalArgumentException(
                    "Conductance must not be a negative value.");
        }
        wallToFluidConductance = conductance;
    }

    /**
     * Get the thermal conductance between wall and fluid that was set with
     * setWallToFluidConductance. Used by the heat handler of this element.
     *
     * @return Thermal conductance in W/K
     */
    double getWallToFluidConductance() {
        return wallToFluidConductance;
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
     * @return Heat flow from the wall into the fluid in W of the last
     * calculated cycle, negative if the fluid heats up the wall.
     */
    public double getHeatFlowToFluid() {
        return wallNode.getFlow(wallToFluid);
    }

    /**
     * Returns the fluid side that was applied in the current cycle. The wall
     * temperature is not part of it, because the wall mass saves it itself.
     *
     * @return HeatNoMassWallExchangerIC with the name of this element
     */
    @Override
    public AbstractIC getState() {
        HeatNoMassWallExchangerIC ic = new HeatNoMassWallExchangerIC();
        ic.setElementName(toString());
        ic.setFluidTemperature(fluidTemperature);
        ic.setFluidConductance(fluidConductance);
        return ic;
    }

    /**
     * Restores the fluid side of a saved cycle, which the next preparation
     * applies to the thermal network, so that the saved cycle is repeated.
     *
     * @param ic HeatNoMassWallExchangerIC with the name of this element
     */
    @Override
    public void setInitialCondition(AbstractIC ic) {
        checkInitialConditionName(ic);
        HeatNoMassWallExchangerIC exchangerIc = (HeatNoMassWallExchangerIC) ic;
        fluidTemperature = exchangerIc.getFluidTemperature();
        fluidConductance = exchangerIc.getFluidConductance();
        nextFluidTemperature = fluidTemperature;
        nextFluidConductance = fluidConductance;
    }
}
