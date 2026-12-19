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

import com.hartrusion.modeling.PhysicalDomain;
import com.hartrusion.modeling.general.ConstantMassElement;
import com.hartrusion.modeling.general.EffortSource;
import com.hartrusion.modeling.general.GeneralNode;
import com.hartrusion.modeling.general.OpenOrigin;
import com.hartrusion.modeling.initial.AbstractIC;
import com.hartrusion.modeling.initial.InitialConditions;
import com.hartrusion.modeling.initial.TemperatureIC;

/**
 * Effort source of the heat fluid domain that contains a fluid mass, which
 * exchanges heat with a thermal network. It was made for pumps, which are
 * modeled as an effort source in series with a resistance, so that the fluid
 * inside the pump has a mass and a temperature of its own and can be heated by
 * the housing of the pump.
 * <p>
 * An effort source without mass passes the mixed temperature of its inflow on
 * to its outflow and therefore needs the temperature of the inflow before it
 * can give a temperature to the outflow. If such effort sources can drive a
 * flow back to themselves, for example through a bypass or through a parallel
 * pump that stands still, the temperature of the circulating flow can not be
 * determined. The fluid mass of this element breaks such loops, because its
 * heat handler gives the stored temperature to every outflow as soon as the
 * flow is known, which delays the temperature by the mass like in every other
 * element with a volume. The DomainAnalogySolver therefore does not count this
 * element as a path without mass when it searches for massless flow loops.
 * <p>
 * The element combines the effort source of the general domain with the
 * {@link HeatThermalVolumeHandler}, which is the same heat handler as in
 * {@link HeatThermalExchanger}. The handler represents the temperature of the
 * fluid mass by an effort source of the thermal domain, which this element
 * creates together with an origin and a node:
 *
 * <pre>
 *        thermalEffortSource (fluid temperature)
 *     o-------(|)-------o  outer node, connected by the user
 *     | thermalNode
 *    _|_ thermalOrigin
 * </pre>
 * <p>
 * The thermal effort source has to be connected to a thermal network with its
 * free node, for example with a dissipator towards a wall with a heat
 * capacitance, so that the fluid mass and the wall form a heat exchanger
 * between two masses. The heat flow through the thermal effort source from
 * the thermal node towards the outer node is the heat that the fluid gives to
 * the thermal network. The element is coupled to the thermal effort source
 * with setCoupledElement, so that the DomainAnalogySolver finds the thermal
 * network while it traverses the heat fluid network and solves both in the
 * same cycle.
 * <p>
 * The thermal network uses the temperature of the fluid mass of the previous
 * cycle, so that the heat exchange is calculated explicitly. The time
 * constant of the heat exchange, which is the heat capacity of the fluid mass
 * divided by the conductance towards the thermal network, has to be larger
 * than the step time. The new temperature of the fluid mass is then a
 * weighted mean of its old temperature, the inflow temperature and the
 * temperature of the thermal network, so that it can not exceed any of them.
 * <p>
 * LLM code generated with Claude Opus 5.5.
 *
 * @author Viktor Alexander Hartung
 */
public class HeatEffortSourceThermalExchanger extends EffortSource
        implements HeatElement, InitialConditions, ConstantMassElement {

    private final HeatThermalVolumeHandler heatHandler;

    private final OpenOrigin thermalOrigin;
    private final GeneralNode thermalNode;
    private final EffortSource thermalEffortSource;

    public HeatEffortSourceThermalExchanger() {
        super(PhysicalDomain.HEATFLUID);
        heatHandler = new HeatThermalVolumeHandler(this);

        thermalOrigin = new OpenOrigin(PhysicalDomain.THERMAL);
        thermalNode = new GeneralNode(PhysicalDomain.THERMAL);
        thermalEffortSource = new EffortSource(PhysicalDomain.THERMAL);

        // The thermal node is node 0 of the thermal effort source, so that the
        // effort of the outer node is the fluid temperature and a flow from
        // node 0 to node 1 is a heat flow out of the fluid.
        thermalOrigin.connectTo(thermalNode);
        thermalEffortSource.connectTo(thermalNode);

        // The coupling is set in both directions, so that the solver finds the
        // other network, no matter from which network the traversal starts.
        setCoupledElement(thermalEffortSource);

        heatHandler.setThermalEffortSource(thermalEffortSource);
    }

    /**
     * Sets the name of this element and derives the names of the thermal
     * origin, the thermal node and the thermal effort source from it.
     *
     * @param name Name of this element
     */
    @Override
    public void setName(String name) {
        super.setName(name);
        thermalOrigin.setName(name + "ThermalOrigin");
        thermalNode.setName(name + "ThermalNode");
        thermalEffortSource.setName(name + "ThermalEffortSource");
    }

    /**
     * Prepares the effort source, the heat handler and the thermal elements of
     * this element. The heat handler sets the temperature of the fluid mass on
     * the thermal effort source, so that the thermal network calculates the
     * heat flow of this cycle with it.
     */
    @Override
    public void prepareCalculation() {
        super.prepareCalculation();
        heatHandler.prepareHeatCalculation();
        thermalOrigin.prepareCalculation();
        thermalEffortSource.prepareCalculation();
    }

    /**
     * Calculates the effort source, the heat handler and the temperatures on
     * the heat nodes. The thermal origin and the thermal effort source are
     * calculated first, so that the efforts of the thermal network are known
     * early, which matters if the element is used without a solver that
     * calculates the thermal network.
     *
     * @return true if anything was calculated
     */
    @Override
    public boolean doCalculation() {
        boolean didSomething = thermalOrigin.doCalculation();
        didSomething = thermalEffortSource.doCalculation() || didSomething;
        didSomething = super.doCalculation() || didSomething;
        didSomething = heatHandler.doThermalCalculation() || didSomething;

        // Contrary to the flow, the temperature can not be set on the nodes
        // by the set methods, as it is unknown when its calculation will be
        // possible.
        for (GeneralNode p : nodes) {
            didSomething = ((HeatNode) p).doCalculateTemperature()
                    || didSomething;
        }
        return didSomething;
    }

    @Override
    public boolean isCalculationFinished() {
        return super.isCalculationFinished()
                && heatHandler.isHeatCalulationFinished();
    }

    @Override
    public void registerNode(GeneralNode n) {
        super.registerNode(n);
        // Only heat nodes can be connected to this element, so the cast
        // fails during the setup of the model if a different node is used.
        heatHandler.registerHeatNode((HeatNode) n);
    }

    @Override
    public HeatHandler getHeatHandler() {
        return heatHandler;
    }

    @Override
    public void setEffort(double effort, HeatNode source) {
        setEffort(effort, (GeneralNode) source);
    }

    @Override
    public void setFlow(double flow, HeatNode source) {
        setFlow(flow, (GeneralNode) source);
    }

    @Override
    public void setStepTime(double dt) {
        heatHandler.setStepTime(dt);
    }

    /**
     * Returns the effort source of the thermal domain that represents the
     * temperature of the fluid mass. Its free node 1 has to be connected to
     * the thermal network that exchanges heat with the fluid.
     *
     * @return Thermal effort source of this element
     */
    public EffortSource getInnerThermalEffortSource() {
        return thermalEffortSource;
    }

    public GeneralNode getInnerThermalNode() {
        return thermalNode;
    }

    public OpenOrigin getInnerThermalOrigin() {
        return thermalOrigin;
    }

    /**
     * Sets the specific heat capacity of the fluid, which is the value of
     * water (4200 J/kg/K) by default.
     *
     * @param c Specific heat capacity in J/kg/K
     */
    public void setSpecificHeatCapacity(double c) {
        heatHandler.setSpecificHeatCapacity(c);
    }

    /**
     * Sets the mass of the fluid inside the element, which is mixed ideally
     * with the inflow and heated or cooled by the thermal network. The mass
     * has to be positive, because the heat flow of the thermal network is
     * divided by it while there is no flow.
     *
     * @param mass Mass in kg
     */
    @Override
    public void setMass(double mass) {
        if (mass <= 0.0) {
            throw new IllegalArgumentException(
                    "The fluid mass has to be a positive value.");
        }
        heatHandler.setInnerThermalMass(mass);
    }

    @Override
    public double getMass() {
        return heatHandler.getInnerThermalMass();
    }

    /**
     * Sets the temperature of the fluid mass before the simulation starts.
     *
     * @param temperature Temperature in K
     */
    public void setInitialTemperature(double temperature) {
        heatHandler.setInitialTemperature(temperature);
    }

    /**
     * Get the temperature of the fluid mass that is used for the calculation
     * of the current cycle, which is also the temperature of all outflows.
     *
     * @return Temperature in K
     */
    public double getTemperature() {
        return heatHandler.getTemperature();
    }

    @Override
    public AbstractIC getState() {
        TemperatureIC ic = new TemperatureIC();
        ic.setElementName(toString());
        ic.setTemperature(heatHandler.getTemperature());
        saveMaterialState(ic);
        return ic;
    }

    @Override
    public void setInitialCondition(AbstractIC ic) {
        checkInitialConditionName(ic);
        loadMaterialState(ic);
        heatHandler.setInitialTemperature(
                ((TemperatureIC) ic).getTemperature());
    }
}
