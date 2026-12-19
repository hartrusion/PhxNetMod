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
 * Admixture of a constant amount of material per second into the content of an
 * element, independent of the concentration that the content already has. It
 * describes a material that arises inside the fluid without any fluid flowing
 * in, like the activation of water by nuclear fuel. A material that enters
 * together with fluid is described by a MaterialOrigin instead.
 *
 * <p>
 * It is only available for elements with a content, because the concentration
 * of an element without a mass would grow without limit when its flow gets
 * close to zero. The feed can only add material, while a removal is described by a
 * MaterialVirtualFlow with a target of 0.0, which can not result in a negative
 * concentration.
 *
 * <p>
 * LLM code generated with Claude Opus 5.5.
 */
public class MaterialFeed extends MaterialAdmixture {

    /**
     * Amount per second in the unit of the concentration multiplied by the unit
     * of the network flows. A value of zero or below has no effect.
     */
    private double rate = 0.0;

    MaterialFeed(String materialName, int materialIndex) {
        super(materialName, materialIndex);
    }

    /**
     * Sets the amount of material that is added per second.
     *
     * @param rate Amount per second, zero or below has no effect.
     */
    public void setRate(double rate) {
        this.rate = rate;
    }

    public double getRate() {
        return rate;
    }

    @Override
    double getActiveFlow() {
        return 0.0;
    }

    @Override
    double getActiveAmount() {
        if (isEnabled() && rate > 0.0) {
            return rate;
        }
        return 0.0;
    }
}
