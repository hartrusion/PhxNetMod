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
 * Manipulation that moves the concentration of the fluid that flows through an
 * element without a mass by a fraction of the distance towards a target. A
 * fraction of 1.0 reaches the target directly, 0.0 has no effect and 0.5
 * changes a concentration of 10.0 to 7.5 with a target of 5.0. With a target of
 * 0.0, the element is a filter and the fraction is its efficiency, which does
 * not depend on the flow rate.
 *
 * <p>
 * LLM code generated with Claude Opus 5.5.
 */
public class MaterialFraction extends MaterialManipulation {

    /**
     * Part of the distance to the target that is covered, between 0.0 and 1.0.
     */
    private double fraction = 0.0;

    /**
     * Concentration that a fraction of 1.0 reaches.
     */
    private double target = 0.0;

    MaterialFraction(String materialName, int materialIndex) {
        super(materialName, materialIndex);
    }

    /**
     * Sets the part of the distance to the target that is covered. Values
     * outside of 0.0 to 1.0 are limited to that range, because they would lead
     * away from the target or beyond it.
     *
     * @param fraction Fraction between 0.0 and 1.0.
     */
    public void setFraction(double fraction) {
        this.fraction = Math.max(0.0, Math.min(1.0, fraction));
    }

    public double getFraction() {
        return fraction;
    }

    /**
     * Sets the concentration that the fluid is moved towards.
     *
     * @param target Target concentration.
     */
    public void setTarget(double target) {
        this.target = target;
    }

    public double getTarget() {
        return target;
    }

    /**
     * Applies the manipulation to the fluid that flows through the element and
     * updates the exchange rate.
     *
     * @param concentration Concentration of the fluid.
     * @param flow Flow through the element, above zero.
     * @return Concentration of the fluid after the manipulation.
     */
    double applyToFlow(double concentration, double flow) {
        if (!isEnabled()) {
            return concentration;
        }
        double change = fraction * (target - concentration);
        setExchangeRate(change * flow);
        return concentration + change;
    }
}
