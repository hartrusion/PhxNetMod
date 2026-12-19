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

/**
 * Admixture of a virtual flow with a target concentration, which moves the
 * concentration of the element towards that target. The exchanged amount gets
 * smaller the closer the concentration gets to the target, so this describes
 * effects that saturate, like the corrosion in a pump, or a cleaning with a
 * target of 0.0.
 *
 * <p>
 * An element with a mass m approaches the target exponentially with the time
 * constant m divided by the virtual flow, also without any real flow. An
 * element without a mass mixes the virtual flow instantly with its real inflow
 * Q, so that the concentration moves towards the target by the fraction
 * F / (Q + F) with the virtual flow F.
 *
 * <p>
 * LLM code generated with Claude Opus 5.5.
 */
public class MaterialVirtualFlow extends MaterialAdmixture {

    /**
     * Flow rate of the virtual flow in the unit of the network flows, usually
     * kg/s. A value of zero or below has no effect.
     */
    private double flow = 0.0;

    /**
     * Target concentration, which is the concentration of the virtual flow.
     */
    private double target = 0.0;

    MaterialVirtualFlow(String materialName, int materialIndex) {
        super(materialName, materialIndex);
    }

    /**
     * Sets the flow rate of the virtual flow.
     *
     * @param flow Flow rate, zero or below has no effect.
     */
    public void setFlow(double flow) {
        this.flow = flow;
    }

    public double getFlow() {
        return flow;
    }

    /**
     * Sets the concentration that the element approaches.
     *
     * @param target Target concentration.
     */
    public void setTarget(double target) {
        this.target = target;
    }

    public double getTarget() {
        return target;
    }

    @Override
    double getActiveFlow() {
        if (isEnabled() && flow > 0.0) {
            return flow;
        }
        return 0.0;
    }

    @Override
    double getActiveAmount() {
        return getActiveFlow() * target;
    }
}
