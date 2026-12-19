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
/**
 * Material layer which adds the transport of material concentrations to an
 * existing network. A material concentration is a scalar property of the
 * fluid, like a conductivity or an impurity, which mixes ideally and is
 * calculated exactly like the temperature in the heat fluid package: Elements
 * without an own content pass the concentration through, elements with an own
 * content mix the inflow ideally with their content and nodes mix all inflows
 * ideally.
 *
 * <p>
 * Contrary to the heat fluid package, the materials are not part of the node
 * and element classes. Instead, MaterialLayer.add searches an existing network
 * and attaches a MaterialNode to each GeneralNode and a MaterialElement to each
 * AbstractElement. The general nodes and elements call the material objects
 * from their prepareCalculation and doCalculation methods, so the
 * concentrations are calculated by any solver that calculates the network.
 * Any number of materials can be added, which are held in arrays and are
 * identified by a unique name.
 *
 * <p>
 * The concentrations can be changed by manipulations, which are added to single
 * elements with the MaterialLayer and whose values can be changed while the
 * model is running. A MaterialVirtualFlow moves the concentration of any
 * element towards a target by mixing in a flow that does not exist in the
 * network itself, so that an element with a mass m approaches the target with
 * the time constant m divided by that flow. A MaterialFeed adds a constant
 * amount per second to an element with a mass. A MaterialFraction moves the
 * concentration of the flow through an element without a mass by a fraction
 * towards a target, which describes a filter if the target is zero. Each
 * manipulation provides the amount of material that it added or removed, so
 * that the load of a filter can be integrated by the component that owns it.
 *
 * <p>
 * A PhasedClosedSteamedReservoir, which is a steam drum, gets a
 * MaterialElementMassSplitter, where the flow leaving through a defined node,
 * like the steam outlet, can be restricted to a fraction of the concentration
 * of the content and to a highest concentration. The material that is held
 * back stays in the drum and enriches it.
 *
 * <p>
 * A material can be given a half-life with MaterialLayer.setHalfLife, which
 * makes it decay towards zero in every element with a content, independent of
 * the flows through that element.
 *
 * <p>
 * The concentrations in the elements with a content are saved and loaded
 * together with the initial conditions of these elements, where they are
 * attached as an AbstractMaterialIC. The manipulations, the outflow fractions
 * and limits and the half-life are a configuration and are not saved.
 */
package com.hartrusion.modeling.material;
