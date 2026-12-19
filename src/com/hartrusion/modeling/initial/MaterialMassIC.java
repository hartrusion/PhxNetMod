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
package com.hartrusion.modeling.initial;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Saves the concentrations of all materials in the content of an element with
 * a mass. They are identified by the names of the materials, so that they do
 * not depend on the order in which the materials were added.
 *
 * <p>
 * LLM code generated with Claude Opus 5.5.
 */
public class MaterialMassIC extends AbstractMaterialIC {

    private static final long serialVersionUID = 1L;

    /**
     * Concentration of the content for each material name.
     */
    private final LinkedHashMap<String, Double> concentrations
            = new LinkedHashMap<>();

    public void setConcentration(String materialName, double concentration) {
        concentrations.put(materialName, concentration);
    }

    /**
     * Returns the concentrations of all saved materials.
     *
     * @return Unmodifiable map of material names and concentrations.
     */
    public Map<String, Double> getConcentrations() {
        return Collections.unmodifiableMap(concentrations);
    }
}
