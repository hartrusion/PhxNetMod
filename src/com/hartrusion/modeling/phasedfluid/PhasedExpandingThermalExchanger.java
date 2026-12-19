/*
 * The MIT License
 *
 * Copyright 2025 Viktor Alexander Hartung.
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
package com.hartrusion.modeling.phasedfluid;

import com.hartrusion.modeling.ElementType;
import com.hartrusion.modeling.PhysicalDomain;
import com.hartrusion.modeling.exceptions.ModelErrorException;
import com.hartrusion.modeling.general.AbstractElement;
import com.hartrusion.modeling.general.EffortSource;
import com.hartrusion.modeling.general.GeneralNode;
import com.hartrusion.modeling.general.LinearDissipator;
import com.hartrusion.modeling.general.OpenOrigin;
import com.hartrusion.modeling.general.VariableMassElement;
import com.hartrusion.modeling.initial.AbstractIC;
import com.hartrusion.modeling.initial.InitialConditions;
import com.hartrusion.modeling.initial.PhasedExpandingExchangerIC;
import com.hartrusion.modeling.initial.TemperatureIC;

/**
 * Represents a fixed volume with mass that can be heated up and expand to some
 * limited extend. Designed to be used as an evaporator element with a given
 * flow direction. The solving classes will handle this element in a specific
 * way that only works if there is only one path towards a capacitance or effort
 * forcing element.
 * <p>
 * The primary purpose of this class is to transfer heat from a thermal source
 * to the phased fluid system. It has a very rude density model that allows for
 * a rough estimation of density distribution to have some mass ejected or even
 * to calculate some kind of voiding factor for a positive void coefficient
 * feedback loop (this is what this was designed for).
 * <p>
 * There are two designed operating modes: Forced fluid flow though this element
 * into a reservoir or no flow with expansion by thermal energy being added.
 * There is a so-called reverse flow mode that also allows a flow from the
 * reservoir through the element but this will produce highly inaccurate
 * results, however, it is still providing a solution. The reverse flow was
 * intended to have means to drain the reservoir or keep the model stable during
 * accident simulations.
 * <p>
 * To represent the varying heat transfer, a thermal network part is included in
 * the element which contains a variable thermal resistance. The resistance will
 * get its conductance modified depending on the actual mass in the element,
 * this can be parameterized. Less liquid inside will lead to less thermal
 * conductance.
 *
 * @author Viktor Alexander Hartung
 */
public class PhasedExpandingThermalExchanger extends AbstractElement
        implements PhasedElement, InitialConditions, VariableMassElement {

    private OpenOrigin thermalOrigin;
    private EffortSource thermalEffortSource;
    private GeneralNode thermalGroundNode;
    private LinearDissipator thermalResistance;
    private GeneralNode thermalNode;

    private final PhasedExpandingThermalVolumeHandler phasedHandler;

    public PhasedExpandingThermalExchanger(PhasedFluidProperties fluidProperties) {
        super(PhysicalDomain.PHASEDFLUID);
        elementType = ElementType.BRIDGED;
        phasedHandler = new PhasedExpandingThermalVolumeHandler(
                fluidProperties, this);
        // Default static mass which keeps the mixing calculation alive if the
        // element runs empty, usually overwritten by setThermalDimension.
        phasedHandler.setStaticMass(1.0);
    }

    /**
     * Creates a minimum set of elements with a thermal effort source and a
     * resistance element. It will create and connect:
     * <ul>
     * <li>Thermal open Origin</li>
     * <li>General Port</li>
     * <li>Thermal Effort Source</li>
     * <li>General Port</li>
     * <li>Thermal Resistance</li>
     * </ul>
     * <p>
     * The thermal effort source will be used as a connection to a thermal
     * network from the heat domain.
     * <p>
     * Use of this method is optional, it just makes network setup easier as
     * thermal networks usually are very small. You can also do a full network
     * build yourself and use the setInnerThermalEffortSource instead.
     */
    public void initComponent() {
        // Create thermal elements. This is a fixed structure inside 
        thermalOrigin = new OpenOrigin(PhysicalDomain.THERMAL);
        thermalEffortSource = new EffortSource(PhysicalDomain.THERMAL);
        thermalGroundNode = new GeneralNode(PhysicalDomain.THERMAL);
        thermalResistance = new LinearDissipator(PhysicalDomain.THERMAL);
        thermalNode = new GeneralNode(PhysicalDomain.THERMAL);

        setCoupledElement(thermalEffortSource);
        if (thermalEffortSource.getCoupledElement() == null) {
            thermalEffortSource.setCoupledElement(this);
        }

        // connect thermal elements
        thermalOrigin.connectTo(thermalGroundNode);
        thermalEffortSource.connectBetween(thermalGroundNode, thermalNode);
        thermalResistance.connectTo(thermalNode);

        // make source known to the thermal handler
        phasedHandler.setThermalEffortSource(thermalEffortSource);
        phasedHandler.setThermalResistanceElement(thermalResistance);
    }

    @Override
    public void prepareCalculation() {
        // thermalEffortSource.resetEffortUpdated();
        super.prepareCalculation(); // also calls heathandler prepare calc
        phasedHandler.preparePhasedCalculation();
        if (thermalOrigin != null) {
            thermalOrigin.prepareCalculation();
        }
        thermalEffortSource.prepareCalculation();
    }

    @Override
    public boolean doCalculation() {
        boolean didSomething = false;
        PhasedNode pn;
        boolean pressureKnown = false;
        double pressure = 0.0;
        // This is an isobaric process and no pressure loss occurs with flow.
        // Pass any existing pressure.
        for (GeneralNode p : nodes) {
            if (p.effortUpdated()) {
                pressure = p.getEffort();
                pressureKnown = true;
                break;
            }
        }
        if (pressureKnown) { // set pressure to all nodes 
            for (GeneralNode p : nodes) {
                if (!p.effortUpdated()) {
                    p.setEffort(pressure);
                }
            }
        }

        // Call phasedHandler calculation
        didSomething = phasedHandler.doPhasedCalculation() || didSomething;

        for (GeneralNode p : nodes) {
            pn = (PhasedNode) p;
            didSomething = pn.doCalculateHeatEnergy() || didSomething;
        }

        if (thermalOrigin != null) {
            didSomething = thermalOrigin.doCalculation() || didSomething;
            didSomething = thermalEffortSource.doCalculation() || didSomething;
        } else {
            didSomething = thermalEffortSource.doCalculation() || didSomething;
        }

        didSomething = doMaterialCalculation() || didSomething;
        return didSomething;
    }

    @Override
    public boolean isCalculationFinished() {
        // Add call for thermalHandler calculationFinished
        return super.isCalculationFinished()
                && phasedHandler.isPhasedCalulationFinished();
    }

    /**
     * Sets the parameters of the element. To disable the adaptive thermal
     * conductance, set fullMass to 0.0 or less, this will always make the
     * fullConductance value being used.
     *
     * @param totalVolume Volume of the element
     * @param staticMass additional mass that is passive but counts to dynamics
     * @param fullConductance Thermal resistance value if the inner mass is
     * greater or equals the given fullMass
     * @param fullMass Mass on which the element is considered to be full
     * @param emptyConductance Thermal resistance when element is empty. This
     * should not happen as the model gets horribly inaccurate in that case but
     * is used as a point to describe the behavior.
     * @param emptyMass Mass on which the element is considered to be empty
     */
    public void setThermalDimension(double totalVolume, double staticMass,
            double fullConductance, double fullMass,
            double emptyConductance, double emptyMass) {
        phasedHandler.setVolume(totalVolume);
        phasedHandler.setStaticMass(staticMass);
        phasedHandler.setConductances(fullConductance, fullMass, emptyConductance, emptyMass);
    }

    /**
     * Sets the initial state of the element.
     *
     * @param pressure current pressure (for getting rho)
     * @param temperatureIn Temperature at the inlet (for distribution)
     * @param temperatureState Temperature inside the element
     */
    public void setInitialState(double pressure,
            double temperatureIn, double temperatureState) {

        PhasedFluidProperties fp = phasedHandler.getPhasedFluidProperties();

        double rho = fp.getAvgDensity(
                fp.getSpecificHeatCapacity() * temperatureIn,
                fp.getSpecificHeatCapacity() * temperatureState,
                pressure);

        setInitialMass(phasedHandler.getVolume() * rho);
        phasedHandler.setInitialHeatEnergy(
                temperatureState * fp.getSpecificHeatCapacity());
        phasedHandler.setInitialInHeatEnergy(
                temperatureIn * fp.getSpecificHeatCapacity());
    }

    /**
     * Sets the initial mass of the fluid inside the element. The static mass
     * that is set with setThermalDimension is not part of this mass. Usually,
     * the initial mass is calculated from the volume and the density by
     * setInitialState, so this is only needed to overwrite that value.
     *
     * @param mass Mass in kg
     */
    @Override
    public void setInitialMass(double mass) {
        phasedHandler.setInnerHeatedMass(mass);
    }

    /**
     * Sets the static mass of the phased handler, which always takes part in
     * the mixing of the heat energy but not in the density or volume of the
     * fluid. It is also set by setThermalDimension, and its default value is
     * 1 kg.
     * <p>
     * LLM code generated with Claude Opus 5.5.
     *
     * @param staticMass Mass in kg
     */
    @Override
    public void setStaticMass(double staticMass) {
        phasedHandler.setStaticMass(staticMass);
    }

    /**
     * Returns a reference to the instance of the used thermal effort source
     * element.
     *
     * @return
     */
    public EffortSource getInnerThermalEffortSource() {
        return thermalEffortSource;
    }

    /**
     * This element serves as a connection to a thermal network. For setting up
     * the heat exchanger, connect this to a port in the thermal domain.
     *
     * @return LinearDissipator the thermal resistance of this element where
     * heat can flow into.
     */
    public LinearDissipator getInnerThermalResistanceElement() {
        return thermalResistance;
    }

    public GeneralNode getInnerThermalNode() {
        return thermalNode;
    }

    public OpenOrigin getInnerThermalOrigin() {
        return thermalOrigin;
    }

    public void setInnerThermalEffortSource(EffortSource s) {
        thermalEffortSource = s;
        setCoupledElement(s);
    }

    public void setThermalResistanceElement(LinearDissipator r) {
        phasedHandler.setThermalResistanceElement(r);
    }

    @Override
    public void setStepTime(double dt) {
        phasedHandler.setStepTime(dt);
    }

    @Override
    public void registerNode(GeneralNode p) {
        if (nodes.size() > 2) {
            throw new ModelErrorException("This element only supports exactly"
                    + " 2 connected nodeds!");
        }
        super.registerNode(p);
        phasedHandler.registerPhasedNode((PhasedNode) p);
    }

    @Override
    public void setEffort(double effort, GeneralNode source) {
        // there is no change in effort, therefore just pass it through directly
        int idx = nodes.indexOf(source);
        idx = -idx + 1; // switch 0 and 1
        nodes.get(idx).setEffort(effort, this, true);
    }

    @Override
    public void setEffort(double effort, PhasedNode source) {
        // there is no change in effort, therefore just pass it through directly
        int idx = nodes.indexOf(source);
        idx = -idx + 1; // switch 0 and 1
        nodes.get(idx).setEffort(effort, this, true);
    }

    @Override
    public void setFlow(double flow, GeneralNode source) {
        // Nothing will happen.
    }

    @Override
    public void setFlow(double flow, PhasedNode source) {
        // Nothing will happen.
    }

    @Override
    public AbstractIC getState() {
        PhasedExpandingExchangerIC ic = new PhasedExpandingExchangerIC();
        ic.setElementName(toString());
        phasedHandler.writeToIcStateObject(ic);
        saveMaterialState(ic);
        return ic;
    }

    @Override
    public void setInitialCondition(AbstractIC ic) {
        checkInitialConditionName(ic);
        loadMaterialState(ic);
        phasedHandler.applyIcState((PhasedExpandingExchangerIC) ic);
    }

    @Override
    public PhasedHandler getPhasedHandler() {
        return phasedHandler;
    }

    @Override
    public PhasedFluidProperties getPhasedFluidProperties() {
        return phasedHandler.getPhasedFluidProperties();
    }

    /**
     * Calculates a voiding based on a reference effort value, the voiding will
     * be the volume in percent that is present compared with the volume that
     * would be there on the referenceEffort at boiling temperature.
     *
     * @param referenceEffort Pressure in Pa defining the saturation point. This
     * can be 1e5 for ambient pressure.
     *
     * @return Value between 0 and 100 % with 0 % being solid filled, 100 %
     * being completely empty.
     */
    public double getVoiding(double referenceEffort) {
        return phasedHandler.getVoiding(referenceEffort);
    }

    /**
     * Returns the temperature inside the element.
     *
     * @return Temperature in Kelvin
     */
    public double getTemperature() {
        return phasedHandler.getTemperature();
    }

    /**
     * Returns the current amount of mass inside the element.
     *
     * @return mass in kg
     */
    @Override
    public double getMass() {
        return phasedHandler.getInnerHeatedMass();
    }
}
