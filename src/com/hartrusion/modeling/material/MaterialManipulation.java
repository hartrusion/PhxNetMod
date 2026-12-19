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
 * Change of the concentration of one material inside a material element, which
 * goes beyond the plain transport along the flows of the network. It is
 * created by one of the add methods of the material element or the
 * MaterialLayer, which keep it in a list, so that an element only calculates
 * the manipulations that it really has.
 *
 * <p>
 * The component that causes the change, like a pump that corrodes or a filter,
 * keeps the returned object as a reference and sets its values between two
 * calculation runs. As each cause has its own object, several components can
 * manipulate the same material in the same element without overwriting each
 * other, and each of them can read the amount of material that it exchanged
 * with getExchangeRate.
 *
 * <p>
 * A manipulation only exists in the material balance and never changes any
 * mass, effort or flow of the network. Its values are not part of the initial
 * conditions, because the component that owns it has to set them anyway.
 *
 * <p>
 * LLM code generated with Claude Opus 5.5.
 */
public abstract class MaterialManipulation {

    /**
     * Name of the material that is manipulated.
     */
    private final String materialName;

    /**
     * Index of the material in the concentration arrays of the material
     * element, which never changes because materials are only appended.
     */
    private final int materialIndex;

    /**
     * Marks whether the manipulation has an effect. It is switched on from the
     * beginning, as a new manipulation has no effect until its values are set.
     */
    private boolean enabled = true;

    /**
     * Amount of material per second that the last calculation run added to the
     * fluid, which is negative if material was removed.
     */
    private double exchangeRate = 0.0;

    /**
     * Creates a manipulation, which is only called by the material elements.
     *
     * @param materialName Name of the material.
     * @param materialIndex Index of the material in the material element.
     */
    MaterialManipulation(String materialName, int materialIndex) {
        this.materialName = materialName;
        this.materialIndex = materialIndex;
    }

    public String getMaterialName() {
        return materialName;
    }

    int getMaterialIndex() {
        return materialIndex;
    }

    /**
     * Switches the manipulation on or off without changing its values. This is
     * allowed while the model is running, the change takes effect with the
     * next calculation run.
     *
     * @param enabled true to let the manipulation have an effect.
     */
    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public boolean isEnabled() {
        return enabled;
    }

    /**
     * Returns the amount of material per second that this manipulation added to
     * the fluid in the last calculation run, in the unit of the concentration
     * multiplied by the unit of the flow. A negative value is a removal, so a
     * filter integrates the negative value over time to get its load. The value
     * is available after a run until the next run is prepared.
     *
     * @return Added amount per second, negative for a removal.
     */
    public double getExchangeRate() {
        return exchangeRate;
    }

    void setExchangeRate(double exchangeRate) {
        this.exchangeRate = exchangeRate;
    }
}
