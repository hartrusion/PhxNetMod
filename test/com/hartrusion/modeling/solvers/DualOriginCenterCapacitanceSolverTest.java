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
import com.hartrusion.modeling.general.FlowSource;
import com.hartrusion.modeling.general.GeneralNode;
import com.hartrusion.modeling.general.LinearDissipator;
import com.hartrusion.modeling.general.OpenOrigin;
import com.hartrusion.modeling.general.SelfCapacitance;
import com.hartrusion.util.SimpleLogOut;
import java.util.List;
import static org.testng.Assert.*;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;

/**
 * Tests the dedicated solver for a self capacitance on a center node between
 * two open origins with the network below, which is the same network that the
 * HeatNoMassWallExchanger uses for the wall of a pump.
 *
 * <pre>
 *                  center
 *     .--------------o--------------.-------------.
 *     |              |              |             |
 *     X resA        (^) source      X resB       === mass
 *     |              |              |
 *     o--------------'              o nodeB
 *     | nodeA                       |
 *    _|_ originA                   _|_ originB
 * </pre>
 * <p>
 * LLM code generated with Claude Opus 5.5.
 *
 * @author Viktor Alexander Hartung
 */
public class DualOriginCenterCapacitanceSolverTest {

    private OpenOrigin originA;
    private OpenOrigin originB;
    private GeneralNode nodeA;
    private GeneralNode nodeB;
    private GeneralNode center;
    private LinearDissipator resA;
    private LinearDissipator resB;
    private FlowSource source;
    private SelfCapacitance mass;
    private List<GeneralNode> nodes;
    private List<AbstractElement> elements;

    @BeforeClass
    public static void setUpClass() throws Exception {
        SimpleLogOut.configureLoggingWarningsOnly();
    }

    @BeforeMethod
    public void setUpMethod() {
        originA = new OpenOrigin(PhysicalDomain.THERMAL);
        originB = new OpenOrigin(PhysicalDomain.THERMAL);
        nodeA = new GeneralNode(PhysicalDomain.THERMAL);
        nodeB = new GeneralNode(PhysicalDomain.THERMAL);
        center = new GeneralNode(PhysicalDomain.THERMAL);
        resA = new LinearDissipator(PhysicalDomain.THERMAL);
        resB = new LinearDissipator(PhysicalDomain.THERMAL);
        source = new FlowSource(PhysicalDomain.THERMAL);
        mass = new SelfCapacitance(PhysicalDomain.THERMAL);

        originA.connectTo(nodeA);
        originB.connectTo(nodeB);
        resA.connectBetween(nodeA, center);
        resB.connectBetween(center, nodeB);
        source.connectBetween(nodeA, center);
        mass.connectTo(center);

        originA.setEffort(300.0);
        originB.setEffort(350.0);
        resA.setResistanceParameter(10.0);
        resB.setResistanceParameter(20.0);
        source.setFlow(5.0);
        mass.setTimeConstant(1.0);
        mass.setInitialEffort(320.0);

        nodes = List.of(nodeA, nodeB, center);
        elements = List.of(originA, originB, resA, resB, source, mass);
    }

    private void prepareAll() {
        for (AbstractElement e : elements) {
            e.prepareCalculation();
        }
    }

    @Test
    public void testIsSolveable() {
        assertTrue(DualOriginCenterCapacitanceSolver.isSolveableBySolver(
                nodes, elements));
        // Without the flow source, the element count does not match.
        assertFalse(DualOriginCenterCapacitanceSolver.isSolveableBySolver(
                nodes, List.of(originA, originB, resA, resB, mass)));
    }

    /**
     * Both efforts and the capacitance state are known, so the flows follow
     * from Ohms law and the flow balance of the center node. The capacitance
     * gets 5 - 20 / 10 + 30 / 20 = 4.5 and integrates this with dt = 0.1.
     */
    @Test
    public void testSolveNetwork() throws WrongSolverException {
        DualOriginCenterCapacitanceSolver solver
                = new DualOriginCenterCapacitanceSolver(nodes, elements);
        prepareAll();
        solver.solveNetwork();

        assertEquals(center.getEffort(), 320.0, 1e-12);
        assertEquals(center.getFlow(resA), 2.0, 1e-12);
        assertEquals(center.getFlow(resB), -1.5, 1e-12);
        assertEquals(center.getFlow(mass), 4.5, 1e-12);
        assertEquals(nodeA.getFlow(originA), -3.0, 1e-12);

        // The integrated value becomes active with the next preparation.
        prepareAll();
        assertEquals(mass.getEffort(), 320.45, 1e-12);
    }

    /**
     * An open dissipator carries no flow, while the rest of the network is
     * solved as before.
     */
    @Test
    public void testOpenDissipator() throws WrongSolverException {
        resB.setConductanceParameter(0.0);
        DualOriginCenterCapacitanceSolver solver
                = new DualOriginCenterCapacitanceSolver(nodes, elements);
        prepareAll();
        solver.solveNetwork();

        assertEquals(center.getFlow(resB), 0.0, 1e-12);
        assertEquals(center.getFlow(mass), 3.0, 1e-12);
    }
}
