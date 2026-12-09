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

import com.hartrusion.modeling.assemblies.HeatExchangerNoMass;
import com.hartrusion.modeling.automated.HeatFluidPump;
import com.hartrusion.modeling.exceptions.ModelErrorException;
import com.hartrusion.modeling.heatfluid.HeatEffortSource;
import com.hartrusion.modeling.heatfluid.HeatLinearValve;
import com.hartrusion.modeling.heatfluid.HeatNode;
import com.hartrusion.modeling.heatfluid.HeatOrigin;
import com.hartrusion.modeling.heatfluid.HeatSimpleFlowResistance;
import com.hartrusion.modeling.heatfluid.HeatVolumizedFlowResistance;
import com.hartrusion.util.SimpleLogOut;
import static org.testng.Assert.*;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;

/**
 * Tests the detection of loops in which a source can drive a flow back to
 * itself without passing an element with mass, which the DomainAnalogySolver
 * performs while it sets up the network. The detection only depends on the
 * topology of the network, so the tests only call addNetwork and do not
 * calculate anything.
 * <p>
 * All tests use the arrangement of PumpBypassCirculationTest, in which a feed
 * pump pumps the fluid from the source origin to the inlet of a booster pump,
 * which pumps it further through an outlet resistance into the sink origin.
 * The feed pump is a HeatFluidPump, whose pump element contains a fluid mass.
 * The booster pump is built from a HeatEffortSource without mass between a
 * suction valve and a discharge valve, as the pump assemblies were built
 * before they got a fluid mass, because the detection is only needed for
 * sources without mass, such as the effort sources of hydrostatic heads. Each
 * test adds a different path in parallel to one of the pumps before the
 * solver is set up, so that the booster pump with one bypass valve forms a
 * loop of four elements and four nodes.
 *
 * <pre>
 *                     parallel path (bypass)
 *   source            +-------------------+             sink
 *   Node              |                   |             Node
 *    o--- feedPump ---o--- boosterPump ---o----[R]--------o
 *   _|_            boosterIn        boosterOut  outlet   _|_
 *  source            Node              Node   Resistance  sink
 *  Origin                                                 Origin
 * </pre>
 * <p>
 * LLM code generated with Claude Opus 5.5.
 *
 * @author Viktor Alexander Hartung
 */
public class FlowLoopDetectionTest {

    private HeatOrigin sourceOrigin;
    private HeatNode sourceNode;
    private HeatFluidPump feedPump;
    private HeatNode boosterInNode;
    private HeatLinearValve boosterSuctionValve;
    private HeatNode boosterSuctionNode;
    private HeatEffortSource boosterSource;
    private HeatNode boosterDischargeNode;
    private HeatLinearValve boosterDischargeValve;
    private HeatNode boosterOutNode;
    private HeatSimpleFlowResistance outletResistance;
    private HeatNode sinkNode;
    private HeatOrigin sinkOrigin;
    private DomainAnalogySolver solver;

    @BeforeClass
    public static void setUpClass() throws Exception {
        SimpleLogOut.configureLoggingWarningsOnly();
    }

    @BeforeMethod
    public void setUpMethod() {
        sourceOrigin = new HeatOrigin();
        sourceNode = new HeatNode();
        feedPump = new HeatFluidPump();
        boosterInNode = new HeatNode();
        boosterSuctionValve = new HeatLinearValve(false);
        boosterSuctionNode = new HeatNode();
        boosterSource = new HeatEffortSource();
        boosterDischargeNode = new HeatNode();
        boosterDischargeValve = new HeatLinearValve(false);
        boosterOutNode = new HeatNode();
        outletResistance = new HeatSimpleFlowResistance();
        sinkNode = new HeatNode();
        sinkOrigin = new HeatOrigin();
        solver = new DomainAnalogySolver();

        sourceOrigin.setName("SourceOrigin");
        sourceNode.setName("SourceNode");
        feedPump.initName("FeedPump");
        boosterInNode.setName("BoosterInNode");
        boosterSuctionValve.setName("BoosterSuctionValve");
        boosterSuctionNode.setName("BoosterSuctionNode");
        boosterSource.setName("BoosterSource");
        boosterDischargeNode.setName("BoosterDischargeNode");
        boosterDischargeValve.setName("BoosterDischargeValve");
        boosterOutNode.setName("BoosterOutNode");
        outletResistance.setName("OutletResistance");
        sinkNode.setName("SinkNode");
        sinkOrigin.setName("SinkOrigin");

        sourceOrigin.connectTo(sourceNode);
        feedPump.getSuctionValve().connectTo(sourceNode);
        feedPump.getDischargeValve().connectTo(boosterInNode);
        boosterSuctionValve.connectBetween(boosterInNode, boosterSuctionNode);
        boosterSource.connectBetween(boosterSuctionNode, boosterDischargeNode);
        boosterDischargeValve.connectBetween(boosterDischargeNode,
                boosterOutNode);
        outletResistance.connectBetween(boosterOutNode, sinkNode);
        sinkOrigin.connectTo(sinkNode);
    }

    /**
     * Without a path in parallel to a pump, no pump can drive a flow back to
     * itself, so no loop must be detected. The housing of the feed pump
     * contains a heat source in parallel to a dissipator, which is a closed
     * path through a source as well, but the thermal domain transports no
     * temperature with its flow and must not form a loop.
     */
    @Test
    public void testNoLoopWithoutBypass() {
        System.out.println("testNoLoopWithoutBypass");
        solver.addNetwork(sourceNode);

        assertTrue(solver.getFlowLoops().isEmpty());
    }

    /**
     * A bypass valve in parallel to the booster pump forms a loop that
     * contains the effort source of the booster pump with its valves and the
     * bypass valve, whereas the feed pump and the outlet resistance only lead
     * into and out of the loop and must not be part of it.
     */
    @Test
    public void testBypassFormsLoop() {
        System.out.println("testBypassFormsLoop");
        HeatLinearValve bypassValve = new HeatLinearValve(false);
        bypassValve.setName("BypassValve");
        bypassValve.connectBetween(boosterOutNode, boosterInNode);
        solver.addNetwork(sourceNode);

        assertEquals(solver.getFlowLoops().size(), 1);
        FlowLoop loop = solver.getFlowLoops().get(0);
        assertEquals(loop.getElementCount(), 4);
        assertEquals(loop.getNodeCount(), 4);
        assertTrue(loop.containsElement(boosterSuctionValve));
        assertTrue(loop.containsElement(boosterSource));
        assertTrue(loop.containsElement(boosterDischargeValve));
        assertTrue(loop.containsElement(bypassValve));
        assertTrue(loop.containsNode(boosterInNode));
        assertTrue(loop.containsNode(boosterOutNode));
        assertFalse(loop.containsElement(feedPump.getDischargeValve()));
        assertFalse(loop.containsElement(outletResistance));
        assertFalse(loop.containsNode(sourceNode));
        assertFalse(loop.containsNode(sinkNode));
    }

    /**
     * Two bypass valves in parallel to the booster pump provide two closed
     * paths through the same pump, which share the pump and therefore form
     * one loop that contains both valves.
     */
    @Test
    public void testParallelBypassesFormOneLoop() {
        System.out.println("testParallelBypassesFormOneLoop");
        HeatLinearValve firstBypassValve = new HeatLinearValve(false);
        HeatLinearValve secondBypassValve = new HeatLinearValve(false);
        firstBypassValve.setName("FirstBypassValve");
        secondBypassValve.setName("SecondBypassValve");
        firstBypassValve.connectBetween(boosterOutNode, boosterInNode);
        secondBypassValve.connectBetween(boosterOutNode, boosterInNode);
        solver.addNetwork(sourceNode);

        assertEquals(solver.getFlowLoops().size(), 1);
        FlowLoop loop = solver.getFlowLoops().get(0);
        assertEquals(loop.getElementCount(), 5);
        assertEquals(loop.getNodeCount(), 4);
        assertTrue(loop.containsElement(firstBypassValve));
        assertTrue(loop.containsElement(secondBypassValve));
    }

    /**
     * An element with mass in the bypass provides the temperature of its
     * stored mass to the returning flow, so the circulating flow has a known
     * temperature and no loop must be detected.
     */
    @Test
    public void testMassInBypassBreaksLoop() {
        System.out.println("testMassInBypassBreaksLoop");
        HeatLinearValve bypassValve = new HeatLinearValve(false);
        HeatNode bypassNode = new HeatNode();
        HeatVolumizedFlowResistance bypassPipe
                = new HeatVolumizedFlowResistance();
        bypassValve.setName("BypassValve");
        bypassNode.setName("BypassNode");
        bypassPipe.setName("BypassPipe");
        bypassValve.connectBetween(boosterOutNode, bypassNode);
        bypassPipe.connectBetween(bypassNode, boosterInNode);
        bypassPipe.setMass(10.0);
        solver.addNetwork(sourceNode);

        assertTrue(solver.getFlowLoops().isEmpty());
    }

    /**
     * A bypass valve in parallel to the feed pump closes a path through the
     * pump element of the HeatFluidPump, whose fluid mass gives its stored
     * temperature to the circulating flow, so no loop must be detected.
     */
    @Test
    public void testPumpWithMassFormsNoLoop() {
        System.out.println("testPumpWithMassFormsNoLoop");
        HeatLinearValve bypassValve = new HeatLinearValve(false);
        bypassValve.setName("FeedBypassValve");
        bypassValve.connectBetween(boosterInNode, sourceNode);
        solver.addNetwork(sourceNode);

        assertTrue(solver.getFlowLoops().isEmpty());
    }

    /**
     * An exchanger without mass in the bypass would make the temperature of
     * the circulating flow depend on the exchanger, which the solvers can not
     * determine, so the setup must be rejected with an exception.
     */
    @Test
    public void testExchangerInLoopThrowsException() {
        System.out.println("testExchangerInLoopThrowsException");
        HeatLinearValve bypassValve = new HeatLinearValve(false);
        HeatNode bypassNode = new HeatNode();
        HeatExchangerNoMass bypassExchanger = createCooledExchanger();
        bypassValve.setName("BypassValve");
        bypassNode.setName("BypassNode");
        bypassValve.connectBetween(boosterOutNode, bypassNode);
        bypassExchanger.getPrimarySide().connectBetween(
                bypassNode, boosterInNode);

        ModelErrorException exception = expectThrows(
                ModelErrorException.class,
                () -> solver.addNetwork(sourceNode));
        assertEquals(exception.getMessage(),
                "Massless loop with Exchanger detected");
    }

    /**
     * An exchanger without mass that only leads out of the loop is not part
     * of the circulating flow and must be accepted, so that the loop of the
     * booster pump is stored without the exchanger.
     */
    @Test
    public void testExchangerOutsideLoopIsAccepted() {
        System.out.println("testExchangerOutsideLoopIsAccepted");
        HeatLinearValve bypassValve = new HeatLinearValve(false);
        HeatExchangerNoMass drainExchanger = createCooledExchanger();
        HeatNode drainNode = new HeatNode();
        HeatOrigin drainOrigin = new HeatOrigin();
        bypassValve.setName("BypassValve");
        drainNode.setName("DrainNode");
        drainOrigin.setName("DrainOrigin");
        bypassValve.connectBetween(boosterOutNode, boosterInNode);
        drainExchanger.getPrimarySide().connectBetween(
                boosterOutNode, drainNode);
        drainOrigin.connectTo(drainNode);
        solver.addNetwork(sourceNode);

        assertEquals(solver.getFlowLoops().size(), 1);
        FlowLoop loop = solver.getFlowLoops().get(0);
        assertEquals(loop.getElementCount(), 4);
        assertFalse(loop.containsElement(drainExchanger.getPrimarySide()));
    }

    /**
     * Creates a heat exchanger without mass whose secondary side is already
     * connected between two origins, which provide a cooling flow. The primary
     * side is left unconnected for the test.
     *
     * @return Exchanger with a connected secondary side
     */
    private HeatExchangerNoMass createCooledExchanger() {
        HeatExchangerNoMass exchanger = new HeatExchangerNoMass();
        HeatOrigin coolantInOrigin = new HeatOrigin();
        HeatOrigin coolantOutOrigin = new HeatOrigin();
        HeatNode coolantInNode = new HeatNode();
        HeatNode coolantOutNode = new HeatNode();
        exchanger.initName("Test");
        coolantInOrigin.setName("CoolantInOrigin");
        coolantOutOrigin.setName("CoolantOutOrigin");
        coolantInNode.setName("CoolantInNode");
        coolantOutNode.setName("CoolantOutNode");
        coolantInOrigin.connectTo(coolantInNode);
        coolantOutOrigin.connectTo(coolantOutNode);
        exchanger.getSecondarySide().connectBetween(
                coolantInNode, coolantOutNode);
        return exchanger;
    }
}
