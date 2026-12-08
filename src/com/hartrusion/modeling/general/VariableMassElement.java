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
package com.hartrusion.modeling.general;

/**
 * Interface for elements that contain a fluid mass that changes during the
 * simulation, because the in- and outflows of the element are not equal, like
 * tanks and reservoirs. The mass is a state of the element, therefore only its
 * initial value can be set, while the element calculates the mass for all
 * following steps from its flows. Elements that do not store the mass directly
 * convert it to their own state value, for example a hydrostatic pressure.
 * <p>
 * As the mass follows from the flows, an overshoot of the model, for example a
 * valve that closes too slowly, can let the element run empty or even produce
 * a negative mass. Such elements therefore have a static mass, which is always
 * part of the mixing calculation of temperature or heat energy, whereas a
 * negative stored mass is ignored by that calculation. This keeps the model
 * running in such exceptional states at the cost of a calculation error.
 */
public interface VariableMassElement extends MassedElement {

    /**
     * Sets the mass of the fluid inside the element as initial condition of
     * the simulation.
     *
     * @param mass Mass in kg
     */
    public void setInitialMass(double mass);

    /**
     * Sets the static mass, which is the minimum mass that always takes part
     * in the mixing calculation of the temperature or the heat energy, even if
     * the element is empty or the stored mass became negative. It does not
     * change the stored mass which is returned by getMass. The default value
     * is 1 kg, and zero disables it.
     * <p>
     * LLM code generated with Claude Opus 5.5.
     *
     * @param staticMass Mass in kg
     */
    public void setStaticMass(double staticMass);
}
