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

import com.hartrusion.modeling.general.AbstractElement;

/**
 * Splits the phased fluid according to the set kind of node, either steam or
 * liquid. The assumption is that the stored fluid has no energy stored in steam
 * phase, it is a liquid.
 *
 * @author Viktor Alexander Hartung
 */
public class PhasedVolumeSeparationHandler
        extends PhasedAbstractVolumizedHandler {

    public PhasedVolumeSeparationHandler(PhasedFluidProperties fluidProperties,
            PhasedElement parent) {
        super(fluidProperties, parent);
    }

    @Override
    public boolean doPhasedCalculation() {
        double flow, heatedVolumeFlowIn, flowIn, inflowMass, nextMixingMass;
        boolean didSomething = super.doPhasedCalculation();
        boolean flowPresent = false;

        // all flows leaving will get the heat energy assigned.
        for (PhasedNode pn : phasedNodes) { // all nodes connected to element
            if (pn.flowUpdated((AbstractElement) element)
                    & !pn.heatEnergyUpdated((AbstractElement) element)) {
                flow = pn.getFlow((AbstractElement) element);
                if (flow == 0.0) {
                    // special: flow is exactly zero
                    pn.setNoHeatEnergy((AbstractElement) element);
                    didSomething = true;
                } else if (flow < 0.0) {
                    // negative: flow is leaving this element
                    if (isSteamOutput[phasedNodes.indexOf(pn)]) {
                        pn.setHeatEnergy(
                                heatEnergy
                                + fluidProperties.getVaporizationHeatEnergy(),
                                (AbstractElement) element);
                    } else {
                        pn.setHeatEnergy(heatEnergy,
                                (AbstractElement) element);
                    }

                    didSomething = true;
                }
            }
        }

        if (!heatEnergyPrepared
                && allHeatEnergiesUpdated() && allFlowsUpdated()) {
            heatedVolumeFlowIn = 0.0;
            flowIn = 0.0;
            inflowMass = 0.0;
            // sum up thermal energy going into element
            for (PhasedNode pn : phasedNodes) {
                flow = pn.getFlow((AbstractElement) element);
                // It is possible that a flow exists in terms of double
                // precision issues but the heat energy is in a non-present
                // state. Simply skip these values and accept
                // that there will always be uncertainties.
                if (pn.noHeatEnergy((AbstractElement) element)) {
                    continue;
                }
                flowIn = flowIn + flow * stepTime; // sum up flows
                if (flow > 0.0) {
                    inflowMass = inflowMass + flow * stepTime;
                }
                // and energ, in both directions
                heatedVolumeFlowIn = heatedVolumeFlowIn + flow * stepTime
                        * (pn.getHeatEnergy((AbstractElement) element));
                flowPresent = true;
            }
            if (flowPresent) {
                // As the out flows are part of the balance, the mass after
                // this step can become zero or negative if more fluid leaves
                // than is stored. The balance is therefore written as a change
                // of the current heat energy, which is divided by the mixing
                // mass after this step. As long as the out flow of this step
                // does not exceed the stored mass, this is equal to the energy
                // of the mixing mass and the flows, divided by the mixing mass
                // and the flows. Otherwise, the mixing mass is limited to the
                // static mass and the in flow of this step, because an out
                // flow can only take the stored mass and a negative stored
                // mass is ignored. This keeps the mixing stable for an empty
                // element with a flow through it.
                nextMixingMass = staticMass + Math.max(inflowMass,
                        Math.max(0.0, innerHeatMass) + flowIn);
                nextHeatEnergy = heatEnergy
                        + (heatedVolumeFlowIn - flowIn * heatEnergy)
                        / nextMixingMass;
            } else {
                nextHeatEnergy = heatEnergy;
            }

            heatEnergyPrepared = true;
            didSomething = true;
        }
        return didSomething;
    }
}
