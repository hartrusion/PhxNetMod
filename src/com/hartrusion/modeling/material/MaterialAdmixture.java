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
 * Base class of the manipulations that act like an additional inflow into a
 * material element, which is described by a virtual flow and the amount of
 * material per second that it carries. This common description allows the
 * material elements to use a single list and a single mixing formula for all
 * types of admixtures: The flow is added to the sum of the inflows and the
 * amount is added to the sum of the products of inflow and concentration.
 *
 * <p>
 * LLM code generated with Claude Opus 5.5.
 */
public abstract class MaterialAdmixture extends MaterialManipulation {

    MaterialAdmixture(String materialName, int materialIndex) {
        super(materialName, materialIndex);
    }

    /**
     * Returns the virtual flow that dilutes the content in the current run,
     * which is 0.0 if the admixture has no effect.
     *
     * @return Virtual flow in the unit of the network flows.
     */
    abstract double getActiveFlow();

    /**
     * Returns the amount of material per second that the admixture carries in
     * the current run, which is 0.0 if the admixture has no effect.
     *
     * @return Amount per second, zero or above.
     */
    abstract double getActiveAmount();

    /**
     * Calculates the exchange rate from the concentration that the mixing
     * resulted in. As the virtual flow does not change the mass, the fluid that
     * it would displace leaves with the mixed concentration.
     *
     * @param mixedConcentration Concentration after the mixing.
     */
    void updateExchangeRate(double mixedConcentration) {
        setExchangeRate(getActiveAmount()
                - getActiveFlow() * mixedConcentration);
    }
}
