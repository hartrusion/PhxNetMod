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

import com.hartrusion.modeling.exceptions.CalculationException;
import com.hartrusion.modeling.exceptions.NoFlowThroughException;
import com.hartrusion.modeling.exceptions.WrongSolverException;
import com.hartrusion.modeling.general.AbstractElement;
import com.hartrusion.modeling.general.FlowSource;
import com.hartrusion.modeling.general.GeneralNode;
import com.hartrusion.modeling.general.LinearDissipator;
import com.hartrusion.modeling.general.OpenOrigin;
import com.hartrusion.modeling.general.SelfCapacitance;
import java.util.ArrayList;
import java.util.List;

/**
 * Solves a network in which a self capacitance sits on a center node that is
 * connected by two linear dissipators to two nodes with an open origin each,
 * while a flow source feeds the center node from one of the two origin nodes.
 * <p>
 * The constellation is the thermal model of a wall with its own heat capacity,
 * which is heated by a constant heat source, loses heat to the ambient through
 * one dissipator and exchanges heat with a fluid through the other one. It is
 * used by {@link com.hartrusion.modeling.heatfluid.HeatNoMassWallExchanger},
 * which owns such a network for each instance and calls this solver from its
 * own calculation, so that the small network never has to be handled by
 * {@link DomainAnalogySolver} or one of the general solvers.
 * <p>
 * All node efforts of this network are known before any flow is calculated,
 * because the two origins enforce the efforts of their nodes and the self
 * capacitance enforces its state value on the center node. The solver therefore
 * only has to call the element calculations in an order in which no node tries
 * to derive the flow of the flow source from the flow balance, because a flow
 * source throws an exception if a node sets its flow.
 *
 * <pre>
 *                  centerNode
 *     .---------------o---------------.--------------.
 *     |               |               |              |
 *     X dissipatorA  (^) flowSource   X dissipatorB === capacitance
 *     |               |               |
 *     o---------------'               o
 *     | (flow source end on either    |
 *    _|_ origin node, here A)        _|_
 *     originA                         originB
 * </pre>
 * <p>
 * The solver implements the {@link DedicatedSolver} conventions, so the network
 * is analyzed in the constructor and {@link #isSolveableBySolver(List, List)}
 * can be used to check a network before creating an instance.
 * <p>
 * LLM code generated with Claude Opus 5.5.
 *
 * @author Viktor Alexander Hartung
 */
public class DualOriginCenterCapacitanceSolver implements DedicatedSolver {

    /**
     * Number of elements the network has to consist of, which are two origins,
     * two dissipators, one flow source and one self capacitance.
     */
    private static final int NUMBER_OF_ELEMENTS = 6;

    /**
     * Number of nodes the network has to consist of, which are the center node
     * and the two origin nodes.
     */
    private static final int NUMBER_OF_NODES = 3;

    private final List<OpenOrigin> origins = new ArrayList<>();
    private final List<LinearDissipator> dissipators = new ArrayList<>();
    private FlowSource flowSource;
    private SelfCapacitance capacitance;

    /**
     * Generates a solver for the given network. The network is analyzed and
     * all elements are assigned to their role in the solver. If the network
     * does not match the constellation of this solver, an exception is thrown
     * and the solver can not be used.
     *
     * @param nodes Full list of nodes of the network
     * @param elements Full list of elements of the network
     * @throws WrongSolverException if the network does not match.
     */
    public DualOriginCenterCapacitanceSolver(List<GeneralNode> nodes,
            List<AbstractElement> elements) throws WrongSolverException {
        if (nodes.size() != NUMBER_OF_NODES
                || elements.size() != NUMBER_OF_ELEMENTS) {
            throw new WrongSolverException();
        }
        // The element type of a dissipator changes to OPEN if its conductance
        // is set to zero, which is why the roles are assigned by class.
        for (AbstractElement e : elements) {
            if (e instanceof OpenOrigin origin) {
                origins.add(origin);
            } else if (e instanceof LinearDissipator dissipator) {
                dissipators.add(dissipator);
            } else if (e instanceof FlowSource source && flowSource == null) {
                flowSource = source;
            } else if (e instanceof SelfCapacitance mass
                    && capacitance == null) {
                capacitance = mass;
            } else {
                throw new WrongSolverException();
            }
        }
        if (origins.size() != 2 || dissipators.size() != 2
                || flowSource == null || capacitance == null) {
            throw new WrongSolverException();
        }
        if (capacitance.getNumberOfNodes() != 1) {
            throw new WrongSolverException();
        }
        GeneralNode centerNode = capacitance.getNode(0);
        if (centerNode.getNumberOfElements() != 4) {
            throw new WrongSolverException();
        }
        // Each dissipator must lead from the center node to a node that
        // carries one of the origins, and both origins must be used.
        List<GeneralNode> originNodes = new ArrayList<>();
        for (LinearDissipator dissipator : dissipators) {
            if (dissipator.getIndexOfNode(centerNode) < 0) {
                throw new WrongSolverException();
            }
            GeneralNode otherNode;
            try {
                otherNode = dissipator.getOnlyOtherNode(centerNode);
            } catch (NoFlowThroughException ex) {
                throw new WrongSolverException();
            }
            originNodes.add(otherNode);
        }
        for (OpenOrigin origin : origins) {
            if (!originNodes.remove(origin.getNode(0))) {
                throw new WrongSolverException();
            }
        }
        // The flow source has to connect the center node with one of the
        // two origin nodes.
        if (flowSource.getIndexOfNode(centerNode) < 0) {
            throw new WrongSolverException();
        }
        GeneralNode sourceOtherNode;
        try {
            sourceOtherNode = flowSource.getOnlyOtherNode(centerNode);
        } catch (NoFlowThroughException ex) {
            throw new WrongSolverException();
        }
        if (sourceOtherNode != origins.get(0).getNode(0)
                && sourceOtherNode != origins.get(1).getNode(0)) {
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
            new DualOriginCenterCapacitanceSolver(nodes, elements);
            return true;
        } catch (WrongSolverException ex) {
            return false;
        }
    }

    /**
     * Calculates all efforts and flows of the network in one pass. The flow
     * source is calculated first, because the center node and the origin node
     * of the flow source would otherwise derive its flow from their flow
     * balance as soon as all other flows are known. The origins and the
     * capacitance then enforce all efforts, which lets the dissipators
     * calculate their flows from the effort differences, so that the remaining
     * unknown flows of the origins and the capacitance follow from the flow
     * balance of their nodes. The capacitance is called a second time because
     * it integrates its flow only in a call after it has set its effort.
     * <p>
     * The network has to be prepared with prepareCalculation on all of its
     * elements before this method is called.
     */
    @Override
    public void solveNetwork() {
        flowSource.doCalculation();
        for (OpenOrigin origin : origins) {
            origin.doCalculation();
        }
        capacitance.doCalculation();
        for (LinearDissipator dissipator : dissipators) {
            dissipator.doCalculation();
        }
        capacitance.doCalculation();

        boolean finished = flowSource.isCalculationFinished()
                && capacitance.isCalculationFinished();
        for (OpenOrigin origin : origins) {
            finished = finished && origin.isCalculationFinished();
        }
        for (LinearDissipator dissipator : dissipators) {
            finished = finished && dissipator.isCalculationFinished();
        }
        if (!finished) {
            throw new CalculationException("Dedicated solver for a center "
                    + "capacitance between two origins did not finish the "
                    + "network calculation.");
        }
    }
}
