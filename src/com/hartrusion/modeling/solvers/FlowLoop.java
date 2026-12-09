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
package com.hartrusion.modeling.solvers;

import com.hartrusion.modeling.general.AbstractElement;
import com.hartrusion.modeling.general.GeneralNode;

/**
 * Describes a loop of a heat transporting network in which a source can drive
 * a flow that returns to the source itself without passing an element with
 * mass. The temperature of such a circulating flow can not be determined by
 * the solvers, because an element without mass only passes the mixed
 * temperature of its inflows on to its outflows, so that the mixing node in
 * front of the circulation waits for the temperature of the returning flow,
 * which itself depends on that mixing node.
 * <p>
 * The DomainAnalogySolver detects such loops while it sets up the network and
 * stores each of them as a FlowLoop. A FlowLoop only describes the loop with
 * the nodes and elements that belong to it and does not solve anything yet.
 * It contains every element that lies on a closed path through the source,
 * so that parallel paths, like two parallel bypass valves of one pump, belong
 * to the same FlowLoop. Elements and nodes that only lead into or out of the
 * loop are not part of it.
 * <p>
 * LLM code generated with Claude Opus 5.5.
 *
 * @author Viktor Alexander Hartung
 */
public class FlowLoop extends LinearNetwork {

    public boolean containsElement(AbstractElement element) {
        return elements.contains(element);
    }

    public boolean containsNode(GeneralNode node) {
        return nodes.contains(node);
    }

    public int getElementCount() {
        return elements.size();
    }

    public int getNodeCount() {
        return nodes.size();
    }
}
