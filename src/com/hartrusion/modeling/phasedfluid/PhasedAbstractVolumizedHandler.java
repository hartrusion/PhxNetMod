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

import java.util.ArrayList;
import java.util.List;
import com.hartrusion.modeling.exceptions.ModelErrorException;
import com.hartrusion.modeling.general.AbstractElement;
import com.hartrusion.util.ArraysExt;

/**
 * Abstract handler class that does basics of assigning a mass with heat energy
 * and providing some common methods. Will be extended to more specialized
 * handler classes.
 * <p>
 * Handles volumized heat energy.
 * <p>
 * Elements with a variable mass, such as reservoirs, can run empty or even get
 * a negative stored mass by an overshoot of the model, for example if a valve
 * closes too slowly. A mixing heat energy can not be calculated for such a
 * mass, so those elements set an additional static mass, which is always part
 * of the mixing calculation. The mass used for mixing is the static mass plus
 * the stored mass, whereas a negative stored mass is ignored instead of being
 * subtracted from the static mass. This produces a calculation error but keeps
 * the model running in such exceptional states. The static mass is zero by
 * default, because elements with a constant mass always have a positive mass
 * and must not be changed by it.
 *
 * @author Viktor Alexander Hartung
 */
public abstract class PhasedAbstractVolumizedHandler implements PhasedHandler {

    /**
     * Contains all nodes that the element which uses this phased handler has.
     */
    protected final List<PhasedNode> phasedNodes = new ArrayList<>();

    /**
     * Nodes that are placed on the upper side of a vessel will always output
     * the steam phase of the phased fluid while the lower nodes will always
     * output liquid. This array is to identify what kind of output there is.
     */
    protected boolean[] isSteamOutput = new boolean[1];

    /**
     * A reference to a phased element which has this handler assigned.
     */
    protected final PhasedElement element; // reference to element assigning this

    /**
     * Heated volume inside the element in the unit of the integral of the flow.
     * This has to be set in kg.
     */
    protected double innerHeatMass = 10;

    /**
     * Minimum mass in kg which is always part of the mixing calculation and
     * which keeps a heat energy even if the stored mass is zero or negative.
     * A value of zero disables it, which is the default for elements with a
     * constant mass.
     */
    protected double staticMass = 0.0;

    /**
     * Heat energy that is present in this element. The default value is for 25
     * deg Celsius with liquid water.
     */
    protected double heatEnergy = 1252230;

    protected double stepTime = 0.1;

    /**
     * The ultimate goal of this handler is to calculate the heat energy which
     * it will have during the next step. The prepareCalculation call will set
     * this as the new heat energy for the upcoming calculation run.
     */
    protected double nextHeatEnergy = 1252230;

    /**
     * Value of nextHeatEnergy is calculated and can be used for next cycle.
     * This will be set to true when the calculation run is complete and mark it
     * as such. When resetting the calculation by calling prepareCalculation,
     * the variable will be reset after the heat energy for the next cycle was
     * set as the current heat energy.
     */
    protected boolean heatEnergyPrepared = false;

    /**
     * Marks the value heatEnergy as valid and updated, which basically means it
     * was either set externally as first initial condition (that's why we
     * initialize it with true) or the heatEnergy was successfully set from the
     * nextHeatEnergy variable in prepareCalculation.
     */
    protected boolean heatEnergyUpdated = true;

    /**
     * To determine the first call of the prepare function, this can be called
     * multiple times by the solver. Will be initialized with false to not
     * trigger the updated/prepared-check on the first call.
     */
    protected boolean firstPrepareCalcCall = false;

    protected PhasedFluidProperties fluidProperties;

    PhasedAbstractVolumizedHandler(
            PhasedFluidProperties fluidProperties,
            PhasedElement parent) {
        this.fluidProperties = fluidProperties;
        this.element = parent;
    }

    @Override
    public boolean registerPhasedNode(PhasedNode pn) {
        if (!phasedNodes.contains(pn)) {
            phasedNodes.add(pn);
            if (isSteamOutput.length != phasedNodes.size()) {
                isSteamOutput = ArraysExt.newArrayLength(
                        isSteamOutput, phasedNodes.size());
            }
            return true;
        }
        return false;
    }

    @Override
    public void preparePhasedCalculation() {
        firstPrepareCalcCall = false;
        if (heatEnergyPrepared) {
            heatEnergy = nextHeatEnergy;
        }
        heatEnergyPrepared = false;
        // reset temperature updated is done by overriding precalculating
        // of GeneralNode in PhasedNode, so no need to do it here again.
    }

    @Override
    public boolean doPhasedCalculation() {
        firstPrepareCalcCall = true; // reset this
        return false;
    }

    /**
     * Checks if all heat energy values from nodes connected to the element
     * which is assigned to this handler are updated.
     *
     * @return true if all nodes have updated heat energies.
     */
    protected boolean allHeatEnergiesUpdated() {
        for (PhasedNode pn : phasedNodes) {
            if (!pn.heatEnergyUpdated((AbstractElement) element)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Checks if all heat energy properties on flows that come into this element
     * are updated.
     *
     * @return true if flows are updated and all incoming heat energies are also
     * in an updated state.
     */
    protected boolean allInboundHeatEnergiesUpdated() {
        for (PhasedNode pn : phasedNodes) {
            if (!pn.flowUpdated((AbstractElement) element)) {
                return false; // prevent exception if flow is not updated
            }
            if (pn.getFlow((AbstractElement) element) <= 0.0) {
                continue; // zero or outgoing flows irrelevant here
            }
            if (!pn.heatEnergyUpdated((AbstractElement) element)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Checks if all flow values from nodes toward the element which is assigned
     * to this handler are updated. This private method just provides a small
     * shortcut that is used internally.
     *
     * @return true if all nodes have their flows updated towards the assigned
     * element.
     */
    protected boolean allFlowsUpdated() {
        for (PhasedNode pn : phasedNodes) {
            if (!pn.flowUpdated((AbstractElement) element)) {
                return false;
            }
        }
        return true;
    }

    @Override
    public boolean isPhasedCalulationFinished() {
        return heatEnergyPrepared && allHeatEnergiesUpdated();
    }

    @Override
    public void setInitialHeatEnergy(double q) {
        heatEnergy = q;
        nextHeatEnergy = q;
        heatEnergyPrepared = false;
    }

    @Override
    public double getHeatEnergy() {
        return heatEnergy;
    }

    /**
     * Sets the stored mass of the element. A zero or negative value is only
     * accepted if a static mass is set, because the negative part is then
     * ignored by the mixing calculation.
     *
     * @param heatedMass Mass in kg
     */
    @Override
    public void setInnerHeatedMass(double heatedMass) {
        if (heatedMass <= 0.0 && staticMass <= 0.0) {
            throw new ModelErrorException("Heated mass must never be a "
                    + "negative value, this is physically impossible.");
        }
        this.innerHeatMass = heatedMass;
    }

    /**
     * Sets the static mass, which is always part of the mixing calculation in
     * addition to the stored mass and which keeps a heat energy if the stored
     * mass becomes zero or negative.
     * <p>
     * LLM code generated with Claude Opus 5.5.
     *
     * @param staticMass Mass in kg, zero disables the static mass.
     */
    public void setStaticMass(double staticMass) {
        if (staticMass < 0.0) {
            throw new IllegalArgumentException("Static mass must not be "
                    + "negative.");
        }
        this.staticMass = staticMass;
    }

    /**
     * Returns the static mass, which is always part of the mixing calculation.
     * <p>
     * LLM code generated with Claude Opus 5.5.
     *
     * @return Mass in kg
     */
    public double getStaticMass() {
        return staticMass;
    }

    /**
     * Returns the mass which takes part in the mixing calculation of the heat
     * energy. It consists of the static mass and the stored mass, whereas a
     * negative stored mass is ignored so that the static mass is never reduced
     * by it.
     * <p>
     * LLM code generated with Claude Opus 5.5.
     *
     * @return Mass in kg
     */
    protected double getMixingMass() {
        return staticMass + Math.max(0.0, innerHeatMass);
    }

    /**
     * Returns the current amount of heated mass inside the element, which is
     * constant for most handlers but changes with the flows for handlers that
     * model an expanding fluid.
     *
     * @return Mass in kg
     */
    public double getInnerHeatedMass() {
        return innerHeatMass;
    }

    public void setStepTime(double dt) {
        stepTime = dt;
    }

    public PhasedFluidProperties getPhasedFluidProperties() {
        return fluidProperties;
    }

    public void setSteamOutput(PhasedNode pn, boolean isSteamOut) {
        if (!phasedNodes.contains(pn)) {
            throw new ModelErrorException("Provided node is not registered "
                    + "with this Element.");
        }
        isSteamOutput[phasedNodes.indexOf(pn)] = isSteamOut;
    }

    public boolean getSteamOutput(PhasedNode pn) {
        if (!phasedNodes.contains(pn)) {
            throw new ModelErrorException("Provided node is not registered "
                    + "with this Element.");
        }
        return isSteamOutput[phasedNodes.indexOf(pn)];
    }
}
