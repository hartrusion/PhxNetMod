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
import com.hartrusion.modeling.exceptions.ModelErrorException;
import com.hartrusion.modeling.exceptions.WrongSolverException;
import com.hartrusion.modeling.general.AbstractElement;
import com.hartrusion.modeling.general.FlowSource;
import com.hartrusion.modeling.general.GeneralNode;
import com.hartrusion.modeling.general.LinearDissipator;
import com.hartrusion.modeling.general.OpenOrigin;
import com.hartrusion.modeling.general.SelfCapacitance;
import com.hartrusion.modeling.initial.AbstractIC;
import com.hartrusion.modeling.initial.EnergyStorageIC;
import com.hartrusion.modeling.initial.InitialConditions;
import com.hartrusion.modeling.solvers.DualOriginCenterCapacitanceSolver;
import java.util.List;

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
 * modeled by a small network of the thermal domain that each instance owns
 * completely:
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
 * This thermal network is deliberately not coupled to the heat fluid network
 * with setCoupledElement, so that the DomainAnalogySolver does not find it
 * while it traverses the model. The network is instead prepared in
 * {@link #prepareCalculation()} and solved by a
 * {@link DualOriginCenterCapacitanceSolver} as soon as the heat handler of
 * this element knows the flow and the inlet temperature, which solves it in a
 * single pass without iterations and without any additional thread.
 * <p>
 * Because the fluid has no mass, a constant thermal resistance between wall and
 * fluid would let the outlet temperature exceed the wall temperature for small
 * flows. The heat handler therefore sets the conductance of wallToFluid in
 * every cycle to the effective conductance of a massless fluid along a wall of
 * constant temperature, which uses the inlet temperature on the fluid side.
 * The resistance is open while there is no flow.
 * <p>
 * The wall temperature is the only state of this element and is stored as an
 * initial condition with the name of this element, so that it is saved and
 * restored together with the state of the solver that holds the heat fluid
 * network.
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

    /**
     * All elements of the thermal wall network, used to prepare them and to
     * give them names.
     */
    private final List<AbstractElement> thermalElements;

    private final DualOriginCenterCapacitanceSolver wallSolver;

    private final HeatNoMassWallExchangerHandler heatHandler;

    /**
     * Thermal conductance kA between wall and fluid in W/K, which is the limit
     * of the effective conductance for a large fluid flow.
     */
    private double wallToFluidConductance = DEFAULT_WALL_TO_FLUID_CONDUCTANCE;

    /**
     * Heat flow from the wall into the fluid in W as calculated in the last
     * solved cycle. A negative value means that the fluid heats up the wall.
     */
    private double heatFlowToFluid;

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

        thermalElements = List.of(ambientOrigin, fluidOrigin, wallToAmbient,
                wallToFluid, heatSource, wallMass);
        try {
            wallSolver = new DualOriginCenterCapacitanceSolver(
                    List.of(ambientNode, fluidNode, wallNode),
                    thermalElements);
        } catch (WrongSolverException ex) {
            throw new ModelErrorException("Thermal wall network does not "
                    + "match its dedicated solver.");
        }

        ambientOrigin.setEffort(DEFAULT_AMBIENT_TEMPERATURE);
        fluidOrigin.setEffort(DEFAULT_AMBIENT_TEMPERATURE);
        wallToAmbient.setConductanceParameter(
                DEFAULT_WALL_TO_AMBIENT_CONDUCTANCE);
        heatSource.setFlow(0.0);
        wallMass.setTimeConstant(DEFAULT_WALL_HEAT_CAPACITY);
        forceWallTemperature(DEFAULT_AMBIENT_TEMPERATURE);
    }

    /**
     * Sets the name of this element and derives the names of the elements and
     * nodes of the thermal wall network from it.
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
     * Prepares the heat fluid side and the thermal wall network. Preparing the
     * wall mass applies the temperature change that was integrated in the
     * previous cycle.
     */
    @Override
    public void prepareCalculation() {
        super.prepareCalculation(); // also calls the heat handler
        for (AbstractElement e : thermalElements) {
            e.prepareCalculation();
        }
    }

    @Override
    public void setStepTime(double dt) {
        wallMass.setStepTime(dt);
    }

    /**
     * Solves the thermal wall network with the given fluid side and stores the
     * resulting heat flow into the fluid. Called once per cycle from the heat
     * handler of this element, as soon as it knows flow and inlet temperature.
     *
     * @param fluidTemperature Temperature on the fluid side in K, which is the
     * inlet temperature of the fluid
     * @param fluidConductance Effective conductance between wall and fluid in
     * W/K, a value of zero opens the connection
     */
    void solveWallNetwork(double fluidTemperature, double fluidConductance) {
        fluidOrigin.setEffort(fluidTemperature);
        wallToFluid.setConductanceParameter(fluidConductance);
        wallSolver.solveNetwork();
        heatFlowToFluid = wallNode.getFlow(wallToFluid);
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
     * @param temperature Wall temperature in K
     */
    public void setInitialWallTemperature(double temperature) {
        forceWallTemperature(temperature);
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
     * @return Heat flow from the wall into the fluid in W of the last cycle,
     * negative if the fluid heats up the wall.
     */
    public double getHeatFlowToFluid() {
        return heatFlowToFluid;
    }

    /**
     * Forces a new state value on the wall mass. The initial condition of the
     * capacitance is used instead of setInitialEffort, because it also
     * replaces the value that was already integrated for the next cycle, so
     * that a value set during a running simulation is not overwritten by the
     * next preparation.
     *
     * @param temperature Wall temperature in K
     */
    private void forceWallTemperature(double temperature) {
        EnergyStorageIC wallIc = new EnergyStorageIC();
        wallIc.setElementName(wallMass.toString());
        wallIc.setStateValue(temperature);
        wallMass.setInitialCondition(wallIc);
    }

    @Override
    public AbstractIC getState() {
        EnergyStorageIC ic = new EnergyStorageIC();
        ic.setElementName(toString());
        ic.setStateValue(wallMass.getEffort());
        return ic;
    }

    @Override
    public void setInitialCondition(AbstractIC ic) {
        checkInitialConditionName(ic);
        forceWallTemperature(((EnergyStorageIC) ic).getStateValue());
    }
}
