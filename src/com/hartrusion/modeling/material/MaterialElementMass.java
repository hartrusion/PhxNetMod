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
package com.hartrusion.modeling.material;

import com.hartrusion.modeling.general.AbstractElement;
import com.hartrusion.modeling.general.MassedElement;
import com.hartrusion.modeling.initial.AbstractMaterialIC;
import com.hartrusion.modeling.initial.MaterialMassIC;
import java.util.Map;

/**
 * Material part of an element with an own content, like a tank, a reservoir
 * or a flow resistance with a volume, which mixes all inflows ideally with its
 * content. The calculation is the same as the HeatVolumizedHandler does for
 * the temperature: All outflows leave the element with the concentration of
 * the content, and the concentration of the content for the next run is
 * calculated from the content mass and the inflow of the current run, which
 * delays the transport through the element by one time step. The content can be
 * changed by virtual flows and feeds, which are mixed in like additional
 * inflows and also work without any real inflow.
 *
 * <p>
 * A material can decay with a half-life, which reduces its concentration in
 * the content in each run by the factor exp(-ln(2) dt / halfLife) after the
 * mixing, so that the concentration of a closed content halves after each
 * half-life. The decay only takes place in elements with a content, because
 * elements without mass hold no material over time.
 *
 * <p>
 * The mass of the content is read from the element if it implements the
 * MassedElement interface, so the mass that is configured on the element with
 * setMass or setInitialMass is used without setting it again here, and the
 * changing mass of tanks and reservoirs is followed in each run. Only for
 * elements without that interface, like general capacitances, the mass is
 * held by this object and has to be set with its own setMass method.
 *
 * <p>
 * To keep the network stable, a mass of zero or below does not mix at all and
 * the element keeps its last concentration instead of throwing an exception.
 * As the own mass is 0.0 until it is set, elements without the MassedElement
 * interface keep their concentration constant until a mass is assigned.
 *
 * <p>
 * The calculation of the content follows the calculation principle that is
 * described in MaterialElement: it may be called any number of times and from
 * several threads at once, for example because a steam drum belongs to more
 * than one sub network of the DomainAnalogySolver. Each call that finds all
 * flows and inflow concentrations known calculates the next concentration of
 * each material in local variables, only from values that do not change any
 * more in this run, and writes nextConcentration once per material with the
 * finished value. Every call therefore writes the same values, which is why
 * nextConcentration must never be used to accumulate a sum and why there are no
 * fields for intermediate results.
 */
public class MaterialElementMass extends MaterialElement {

    /**
     * Natural logarithm of 2, which converts a half-life into the time
     * constant of the exponential decay.
     */
    private static final double LN2 = Math.log(2.0);

    /**
     * Concentration of each material in the content of the element, which is
     * the state variable and also the concentration of all outflows.
     */
    private double[] concentration = new double[0];

    /**
     * Concentration of each material for the next run, which becomes the
     * current concentration on the next prepareMaterialCalculation call. Each
     * value is only written with its finished result, because a calculation
     * of the content can run more than once and at the same time in one run.
     */
    private double[] nextConcentration = new double[0];

    /**
     * Half-life of each material in seconds, where a value of zero or below
     * means that the material does not decay, which is the default.
     */
    private double[] halfLife = new double[0];

    /**
     * Marks that nextConcentration was calculated in the current run. It
     * prevents a second calculation in the same run and makes repeated
     * prepareMaterialCalculation calls take over the value only once.
     */
    private boolean concentrationPrepared = false;

    /**
     * Mass of the content in the unit of the integral of the flow, so with a
     * flow in kg/s this is a mass in kg and with a volume flow it is a volume.
     * It is only used if the element does not implement MassedElement.
     */
    private double mass = 0.0;

    /**
     * Time step in seconds which is used to integrate the inflow.
     */
    private double stepTime = 0.1;

    public MaterialElementMass(AbstractElement element) {
        super(element);
    }

    @Override
    public boolean addMaterial(String materialName) {
        if (!super.addMaterial(materialName)) {
            return false;
        }
        concentration = MaterialNode.extendArray(concentration,
                getMaterialCount());
        nextConcentration = MaterialNode.extendArray(nextConcentration,
                getMaterialCount());
        halfLife = MaterialNode.extendArray(halfLife, getMaterialCount());
        return true;
    }

    /**
     * Adds a feed, which adds a constant amount of material per second to the
     * content and has no effect until its rate is set.
     *
     * @param materialName Unique name of the material.
     * @return The new manipulation, which is used to set its values.
     */
    public MaterialFeed addFeed(String materialName) {
        MaterialFeed feed = new MaterialFeed(materialName,
                getMaterialIndex(materialName));
        admixtures.add(feed);
        return feed;
    }

    @Override
    public void prepareMaterialCalculation() {
        super.prepareMaterialCalculation();
        if (concentrationPrepared) {
            System.arraycopy(nextConcentration, 0, concentration, 0,
                    concentration.length);
        }
        concentrationPrepared = false;
    }

    /**
     * Sets the concentration of the content on all outflows and calculates the
     * concentration for the next run as soon as all flows and inflow
     * concentrations are known. Without them, it calculates nothing and is
     * called again later in the same run.
     *
     * @return true if something was calculated.
     */
    @Override
    protected boolean calculateElementConcentrations() {
        boolean didSomething = false;
        double flow;
        // Outflows leave the element with the current concentration, which
        // does not depend on the inflows of this run.
        for (int idx = 0; idx < materialNodes.length; idx++) {
            if (!materialNodes[idx].getNode().flowUpdated(element)) {
                continue;
            }
            flow = getInflow(idx);
            if (flow == 0.0) {
                didSomething = setOutflowNoConcentration(idx) || didSomething;
            } else if (flow < 0.0) {
                didSomething = setOutflowConcentrations(idx,
                        getOutflowConcentrations(idx)) || didSomething;
            }
        }
        if (concentrationPrepared || !allFlowsUpdated()
                || !allConcentrationsUpdated()) {
            return didSomething;
        }
        double contentMass = getMass();
        double inflowAmount = 0.0;
        for (int idx = 0; idx < materialNodes.length; idx++) {
            flow = getInflow(idx);
            if (flow > 0.0 && !materialNodes[idx].hasNoConcentration(
                    connectionIndex[idx])) {
                inflowAmount = inflowAmount + flow * stepTime;
            }
        }
        double mixedConcentration;
        for (int mdx = 0; mdx < nextConcentration.length; mdx++) {
            mixedConcentration = calculateMixedConcentration(mdx, contentMass,
                    inflowAmount);
            // The exchange rates are calculated before the decay, which is not
            // caused by the admixtures. Nothing is exchanged without a mass.
            if (contentMass > 0.0) {
                for (MaterialAdmixture admixture : admixtures) {
                    if (admixture.getMaterialIndex() == mdx) {
                        admixture.updateExchangeRate(mixedConcentration);
                    }
                }
            }
            if (contentMass > 0.0 && halfLife[mdx] > 0.0) {
                mixedConcentration = mixedConcentration
                        * Math.exp(-LN2 * stepTime / halfLife[mdx]);
            }
            nextConcentration[mdx] = mixedConcentration;
        }
        concentrationPrepared = true;
        return true;
    }

    /**
     * Calculates the concentration of one material after the content was mixed
     * with the inflows, the admixtures and the material that the outflows hold
     * back, without the decay. It only reads values that do not change any
     * more in the current run, so that each call returns the same value.
     *
     * @param mdx Index of the material.
     * @param contentMass Mass of the content in the current run.
     * @param inflowAmount Sum of all real inflows with a concentration,
     * integrated over the time step.
     * @return Mixed concentration, or the current concentration if there is
     * nothing to mix with.
     */
    private double calculateMixedConcentration(int mdx, double contentMass,
            double inflowAmount) {
        double flow;
        double amount = contentMass * concentration[mdx];
        for (int idx = 0; idx < materialNodes.length; idx++) {
            flow = getInflow(idx);
            if (flow <= 0.0 || materialNodes[idx].hasNoConcentration(
                    connectionIndex[idx])) {
                continue;
            }
            amount = amount + flow * stepTime * materialNodes[idx]
                    .getConcentration(connectionIndex[idx], mdx);
        }
        // An outflow with a lower concentration than the content leaves the
        // difference of the material inside the element, which enriches it.
        double retainedAmount = 0.0;
        for (int idx = 0; idx < materialNodes.length; idx++) {
            flow = getInflow(idx);
            if (flow < 0.0) {
                retainedAmount = retainedAmount - flow * stepTime
                        * (concentration[mdx]
                        - getOutflowConcentrations(idx)[mdx]);
            }
        }
        double admixedAmount = 0.0;
        double admixedMass = 0.0;
        for (MaterialAdmixture admixture : admixtures) {
            if (admixture.getMaterialIndex() == mdx) {
                admixedAmount = admixedAmount
                        + admixture.getActiveAmount() * stepTime;
                admixedMass = admixedMass
                        + admixture.getActiveFlow() * stepTime;
            }
        }
        if (contentMass > 0.0 && (inflowAmount + admixedMass > 0.0
                || admixedAmount != 0.0 || retainedAmount != 0.0)) {
            return (amount + admixedAmount + retainedAmount)
                    / (contentMass + inflowAmount + admixedMass);
        }
        // No mass to mix with or nothing flows in, keep the value.
        return concentration[mdx];
    }

    /**
     * Returns the concentrations of the flow that leaves the element through
     * a node, which is the concentration of the content. Subclasses override
     * this to let an outflow leave with a different concentration, the
     * difference then stays inside the element.
     *
     * @param idx Index of the node on the element.
     * @return Concentration of each material, must not be modified.
     */
    protected double[] getOutflowConcentrations(int idx) {
        return concentration;
    }

    @Override
    public boolean isMaterialCalculationFinished() {
        return concentrationPrepared && allConcentrationsUpdated();
    }

    /**
     * Sets the mass of the content which the inflows are mixed with, which is
     * only used for elements that do not implement MassedElement, as the mass
     * of the element itself is used otherwise. A mass of zero or below makes
     * the element keep its concentration.
     *
     * @param mass Mass in the unit of the integral of the flow.
     */
    public void setMass(double mass) {
        this.mass = mass;
    }

    /**
     * Returns the mass of the content which the inflows are mixed with. This
     * is the current mass of the element if it implements MassedElement and
     * the mass set on this object otherwise.
     *
     * @return Mass in the unit of the integral of the flow.
     */
    public double getMass() {
        if (element instanceof MassedElement massedElement) {
            return massedElement.getMass();
        }
        return mass;
    }

    public void setStepTime(double dt) {
        stepTime = dt;
    }

    /**
     * Sets the concentration of a material in the content, which is used to
     * define initial conditions.
     *
     * @param materialName Unique name of the material.
     * @param value Concentration value.
     */
    public void setConcentration(String materialName, double value) {
        int idx = getMaterialIndex(materialName);
        concentration[idx] = value;
        nextConcentration[idx] = value;
    }

    public double getConcentration(String materialName) {
        return concentration[getMaterialIndex(materialName)];
    }

    @Override
    public AbstractMaterialIC getState() {
        MaterialMassIC ic = new MaterialMassIC();
        for (int mdx = 0; mdx < concentration.length; mdx++) {
            ic.setConcentration(materialNames.get(mdx), concentration[mdx]);
        }
        return ic;
    }

    @Override
    public void setInitialCondition(AbstractMaterialIC ic) {
        for (Map.Entry<String, Double> entry
                : ((MaterialMassIC) ic).getConcentrations().entrySet()) {
            setConcentration(entry.getKey(), entry.getValue());
        }
    }

    /**
     * Sets the half-life of a material, after which the concentration of a
     * content without any inflow or outflow is reduced to one half. The
     * value can be changed at any time between two runs.
     *
     * @param materialName Unique name of the material.
     * @param halfLife Half-life in seconds, zero or below disables the decay.
     */
    public void setHalfLife(String materialName, double halfLife) {
        this.halfLife[getMaterialIndex(materialName)] = halfLife;
    }

    public double getHalfLife(String materialName) {
        return halfLife[getMaterialIndex(materialName)];
    }
}
