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

import com.hartrusion.modeling.PhysicalDomain;
import com.hartrusion.modeling.exceptions.WrongSolverException;
import com.hartrusion.modeling.general.AbstractElement;
import com.hartrusion.modeling.general.ClosedOrigin;
import com.hartrusion.modeling.general.EffortSource;
import com.hartrusion.modeling.general.FlowSource;
import com.hartrusion.modeling.general.FlowThrough;
import com.hartrusion.modeling.general.GeneralNode;
import com.hartrusion.modeling.general.LinearDissipator;
import com.hartrusion.modeling.general.OpenOrigin;
import com.hartrusion.modeling.general.SelfCapacitance;
import com.hartrusion.util.SimpleLogOut;
import java.util.ArrayList;
import java.util.List;
import static org.testng.Assert.*;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

/**
 * Tests the solution of a single mesh of one effort source and one flow source
 * in parallel, as the TransferSubnet generates it for a flow source between
 * two nodes with forced efforts.
 * <pre>
 *
 *     nGnd       iq       nFree
 *       o-------(-)-------o
 *       |                 |
 *       o-------(|)-------o
 *       |        u
 *      _|_ gnd
 *
 * </pre> The effort source forces the free node to u, and the flow of the flow
 * source runs back through the effort source, so the origin gets no flow.
 * <p>
 * LLM code generated with Claude Opus 5.5.
 *
 * @author Viktor Alexander Hartung
 */
public class OneEffortOneFlowSourceCircleTest {

    private static final double TOLERANCE = 1e-12;

    @BeforeClass
    public static void setUpClass() throws Exception {
        SimpleLogOut.configureLoggingWarningsOnly();
    }

    /**
     * Holds the mesh of the class description with the node and element
     * lists in the form a solver receives them from the TransferSubnet.
     */
    private static class CircleNetwork {

        final List<GeneralNode> nodes = new ArrayList<>();
        final List<AbstractElement> elements = new ArrayList<>();
        final ClosedOrigin gnd = new ClosedOrigin(PhysicalDomain.THERMAL);
        final GeneralNode nGnd = new GeneralNode(PhysicalDomain.THERMAL);
        final GeneralNode nFree = new GeneralNode(PhysicalDomain.THERMAL);
        final EffortSource u = new EffortSource(PhysicalDomain.THERMAL);
        final FlowSource iq = new FlowSource(PhysicalDomain.THERMAL);

        /**
         * Builds the network in the element order and orientation of the
         * subnet dump of the former wall exchanger of the pumps, whose heat
         * source the pump housing connects in the same way, or with both
         * sources connected the other way round if reversed is set.
         */
        CircleNetwork(double effort, double flow, boolean reversed) {
            gnd.setName("Zero");
            nGnd.setName("nGnd");
            nFree.setName("nFree");
            u.setName("u");
            iq.setName("iq");
            nodes.add(nGnd);
            nodes.add(nFree);
            if (reversed) {
                iq.connectBetween(nFree, nGnd);
                gnd.connectTo(nGnd);
                u.connectBetween(nFree, nGnd);
                u.setEffort(-effort);
                iq.setFlow(-flow);
            } else {
                iq.connectBetween(nGnd, nFree);
                gnd.connectTo(nGnd);
                u.connectBetween(nGnd, nFree);
                u.setEffort(effort);
                iq.setFlow(flow);
            }
            elements.add(iq);
            elements.add(gnd);
            elements.add(u);
        }

        OneEffortOneFlowSourceCircle createSolver() {
            assertTrue(OneEffortOneFlowSourceCircle.isSolveableBySolver(
                    nodes, elements), "Solver does not accept circuit");
            try {
                return new OneEffortOneFlowSourceCircle(nodes, elements);
            } catch (WrongSolverException ex) {
                fail("Solver does not accept circuit");
                return null;
            }
        }

        void solve(DedicatedSolver solver) {
            for (AbstractElement element : elements) {
                element.prepareCalculation();
            }
            solver.solveNetwork();
        }

        /**
         * Returns the flow through a two-node element in the direction from
         * the given node to the other node.
         */
        static double getFlowFrom(FlowThrough element, GeneralNode from) {
            if (element.getNode(0) == from) {
                return element.getFlow();
            }
            return -element.getFlow();
        }

        /**
         * Checks the solution for the effort of the free node and the flow
         * that the flow source delivers from the ground node to the free node.
         */
        void assertSolution(double effort, double flow) {
            for (AbstractElement element : elements) {
                assertTrue(element.isCalculationFinished(),
                        "Not calculated: " + element);
            }
            assertEquals(nGnd.getEffort(), 0.0, TOLERANCE);
            assertEquals(nFree.getEffort(), effort, TOLERANCE);
            assertEquals(nGnd.getFlow(iq), flow, TOLERANCE);
            assertEquals(nFree.getFlow(iq), -flow, TOLERANCE);
            assertEquals(getFlowFrom(u, nFree), flow, TOLERANCE);
            assertEquals(nGnd.getFlow(gnd), 0.0, TOLERANCE);
        }
    }

    @Test
    public void testSolution() {
        CircleNetwork network = new CircleNetwork(25.0, 1200.0, false);
        network.solve(network.createSolver());
        network.assertSolution(25.0, 1200.0);
    }

    @Test
    public void testSolutionWithReversedElements() {
        CircleNetwork network = new CircleNetwork(25.0, 1200.0, true);
        network.solve(network.createSolver());
        network.assertSolution(25.0, 1200.0);
    }

    /**
     * The topology analysis of the first cycle must also hold for changed
     * values, including a flow of zero, as a stopped pump has no heat source.
     */
    @Test
    public void testChangingValues() {
        CircleNetwork network = new CircleNetwork(25.0, 1200.0, false);
        OneEffortOneFlowSourceCircle solver = network.createSolver();
        network.solve(solver);
        network.u.setEffort(-3.0);
        network.iq.setFlow(0.0);
        network.solve(solver);
        network.assertSolution(-3.0, 0.0);
    }

    /**
     * A resistor in series to the flow source makes it a different network,
     * which must be rejected.
     */
    @Test
    public void testRejectsAdditionalElement() {
        CircleNetwork network = new CircleNetwork(25.0, 1200.0, false);
        GeneralNode middle = new GeneralNode(PhysicalDomain.THERMAL);
        LinearDissipator r = new LinearDissipator(PhysicalDomain.THERMAL);
        network.nodes.add(middle);
        network.elements.add(r);
        r.connectBetween(network.nGnd, middle);
        assertFalse(OneEffortOneFlowSourceCircle.isSolveableBySolver(
                network.nodes, network.elements));
    }

    /**
     * A flow source between an origin and a self capacitance is cut out of
     * its model by the DomainAnalogySolver as a sub network of its own. The
     * TransferSubnet must select this solver for it, and the solution must
     * deliver the flow into the capacitance.
     */
    @Test
    public void testSelectedByTransferSubnet() {
        OpenOrigin origin = new OpenOrigin(PhysicalDomain.THERMAL);
        SelfCapacitance capacitance
                = new SelfCapacitance(PhysicalDomain.THERMAL);
        FlowSource source = new FlowSource(PhysicalDomain.THERMAL);
        GeneralNode originNode = new GeneralNode(PhysicalDomain.THERMAL);
        GeneralNode capacitanceNode = new GeneralNode(PhysicalDomain.THERMAL);
        origin.setName("Origin");
        capacitance.setName("Capacitance");
        source.setName("Source");
        originNode.setName("OriginNode");
        capacitanceNode.setName("CapacitanceNode");
        origin.connectTo(originNode);
        capacitance.connectTo(capacitanceNode);
        source.connectBetween(originNode, capacitanceNode);
        origin.setEffort(293.15);
        capacitance.setTimeConstant(1000.0);
        capacitance.setInitialEffort(300.0);
        source.setFlow(500.0);

        TransferSubnet subnet = new TransferSubnet();
        subnet.registerNode(originNode);
        subnet.registerNode(capacitanceNode);
        subnet.registerElement(source);
        subnet.registerElement(origin);
        subnet.registerElement(capacitance);
        subnet.setupTransferSubnet();
        assertTrue(subnet.usesDedicatedSolver());

        origin.prepareCalculation();
        capacitance.prepareCalculation();
        subnet.prepareCalculation();
        origin.doCalculation();
        capacitance.doCalculation();
        subnet.doCalculation();
        assertEquals(capacitanceNode.getFlow(source), -500.0, TOLERANCE);
    }
}
