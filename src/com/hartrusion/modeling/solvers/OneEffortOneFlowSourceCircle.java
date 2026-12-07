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

import com.hartrusion.modeling.ElementType;
import com.hartrusion.modeling.exceptions.WrongSolverException;
import com.hartrusion.modeling.general.AbstractElement;
import com.hartrusion.modeling.general.ClosedOrigin;
import com.hartrusion.modeling.general.EffortSource;
import com.hartrusion.modeling.general.FlowSource;
import com.hartrusion.modeling.general.GeneralNode;
import java.util.List;

/**
 * Solves a single mesh of one effort source and one flow source which is
 * closed over a ground node, as the {@link TransferSubnet} generates it for a
 * flow source between two nodes with forced efforts.
 * <pre>
 *
 *     nGnd       iq       nFree
 *       o-------(-)-------o
 *       |                 |
 *       o-------(|)-------o
 *       |        u
 *      _|_ gnd
 *
 * </pre> The DomainAnalogySolver cuts its model at every node whose effort is
 * forced by an origin or a self capacitance. A flow source between two such
 * nodes therefore forms a sub network of its own, in which the TransferSubnet
 * replaces one boundary by the closed origin gnd and the other boundary by the
 * effort source u. This happens for example with the heat source of the
 * HeatNoMassWallExchanger, which heats the wall capacitance from the node of
 * the ambient origin. Without this solver, the TransferSubnet would set up a
 * NodalAnalysis for each of these networks, although the solution is already
 * known from the elements themselves.
 * <p>
 * Because both elements are in parallel, the effort of the free node follows
 * from the effort source and the mesh flow is the flow of the flow source. The
 * solver therefore only lets the elements calculate themselves in an order in
 * which the flow source sets its flow before the nodes derive the remaining
 * flows of the effort source and the origin, as a flow source must not get
 * its flow from a node. Both elements may be connected in any direction.
 * <p>
 * LLM code generated with Claude Opus 5.5.
 *
 * @author Viktor Alexander Hartung
 */
public class OneEffortOneFlowSourceCircle implements DedicatedSolver {

    /**
     * Number of used elements, which are the origin, the effort source and the
     * flow source.
     */
    private static final int USED_ELEMENTS = 3;

    /**
     * Number of elements on the ground node, which are the origin and both
     * sources.
     */
    private static final int GROUND_NODE_ELEMENTS = 3;

    /**
     * Number of elements on the free node, which are both sources.
     */
    private static final int FREE_NODE_ELEMENTS = 2;

    private final ClosedOrigin gnd;
    private final EffortSource effortSource;
    private final FlowSource flowSource;

    /**
     * Generates a solver for the given network and throws an exception if the
     * network does not consist of exactly one closed origin, one effort source
     * and one flow source, with both sources connected in parallel between the
     * ground node and a second node.
     *
     * @param nodes Full list of nodes of the network
     * @param elements Full list of elements of the network
     * @throws WrongSolverException if the network does not match
     */
    public OneEffortOneFlowSourceCircle(List<GeneralNode> nodes,
            List<AbstractElement> elements) throws WrongSolverException {
        if (SingleMesh.countConnectedElements(elements) != USED_ELEMENTS) {
            throw new WrongSolverException();
        }
        gnd = SingleMesh.findClosedOrigin(elements);
        EffortSource foundEffortSource = null;
        FlowSource foundFlowSource = null;
        for (AbstractElement e : elements) {
            if (e.getElementType() == ElementType.EFFORTSOURCE
                    && e instanceof EffortSource source
                    && foundEffortSource == null) {
                foundEffortSource = source;
            } else if (e.getElementType() == ElementType.FLOWSOURCE
                    && e instanceof FlowSource source
                    && foundFlowSource == null) {
                foundFlowSource = source;
            }
        }
        if (foundEffortSource == null || foundFlowSource == null) {
            throw new WrongSolverException();
        }
        effortSource = foundEffortSource;
        flowSource = foundFlowSource;

        GeneralNode groundNode = gnd.getNode(0);
        if (groundNode.getNumberOfElements() != GROUND_NODE_ELEMENTS
                || effortSource.getNumberOfNodes() != 2
                || flowSource.getNumberOfNodes() != 2) {
            throw new WrongSolverException();
        }
        GeneralNode freeNode;
        if (effortSource.getNode(0) == groundNode) {
            freeNode = effortSource.getNode(1);
        } else if (effortSource.getNode(1) == groundNode) {
            freeNode = effortSource.getNode(0);
        } else {
            throw new WrongSolverException();
        }
        boolean flowSourceInParallel
                = (flowSource.getNode(0) == groundNode
                && flowSource.getNode(1) == freeNode)
                || (flowSource.getNode(1) == groundNode
                && flowSource.getNode(0) == freeNode);
        if (freeNode == groundNode || !flowSourceInParallel
                || freeNode.getNumberOfElements() != FREE_NODE_ELEMENTS) {
            throw new WrongSolverException();
        }
    }

    /**
     * Checks if the given network matches the constellation this solver was
     * made for. The check constructs a temporary instance, so that the
     * topology analysis only exists once in the constructor.
     *
     * @param nodes Full list of nodes of the network
     * @param elements Full list of elements of the network
     * @return true if the network can be solved by this solver.
     */
    public static boolean isSolveableBySolver(List<GeneralNode> nodes,
            List<AbstractElement> elements) {
        try {
            new OneEffortOneFlowSourceCircle(nodes, elements);
            return true;
        } catch (WrongSolverException ex) {
            return false;
        }
    }

    @Override
    public void solveNetwork() {
        gnd.doCalculation();
        // The effort source passes the ground effort to the free node.
        effortSource.doCalculation();
        // The flow source sets its flow on both nodes, which then derive the
        // flow of the effort source on the free node and the flow of the
        // origin on the ground node as their last unknown flows.
        flowSource.doCalculation();
    }
}
