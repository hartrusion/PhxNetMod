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
package com.hartrusion.modeling.heatfluid;

import com.hartrusion.modeling.exceptions.ModelErrorException;
import com.hartrusion.modeling.exceptions.NonexistingStateVariableException;
import java.util.ArrayList;
import java.util.List;

/**
 * Heat handler of the {@link HeatNoMassWallExchanger}, which calculates the
 * outlet temperature of the massless fluid and triggers the solution of the
 * thermal wall network of its element once per cycle.
 * <p>
 * The fluid has no mass, so the heat transfer between wall and fluid follows
 * the exact solution for a fluid flowing along a wall of constant temperature.
 * With the capacity rate C = m * c of the fluid and the conductance kA of the
 * wall, the effectiveness is e = 1 - exp(-kA / C) and the heat flow into the
 * fluid is Q = e * C * (T_wall - T_in). The handler passes the effective
 * conductance e * C together with the inlet temperature to the thermal wall
 * network, so that the wall network delivers Q, and sets the outlet
 * temperature to T_in + Q / C. The outlet temperature therefore always lies
 * between the inlet temperature and the wall temperature, also for very small
 * flows, while the effective conductance approaches kA for large flows.
 * <p>
 * The wall network is also solved if there is no flow, because the heat source
 * still heats up the wall while the connection to the fluid is open.
 * <p>
 * LLM code generated with Claude Opus 5.5.
 *
 * @author Viktor Alexander Hartung
 */
public class HeatNoMassWallExchangerHandler implements HeatHandler {

    /**
     * Specific heat capacity of the fluid in J/kg/K, which is the value for
     * water that the other heat handlers use as well.
     */
    private static final double SPECIFIC_HEAT_CAPACITY = 4200;

    /**
     * Holds the nodes connected to the element of this handler, which are
     * exactly two as the element is a flow-through element.
     */
    private final List<HeatNode> heatNodes = new ArrayList<>();

    /**
     * Element which uses this handler and owns the thermal wall network.
     */
    private final HeatNoMassWallExchanger element;

    /**
     * Marks that the wall network was solved and the outlet temperature was
     * set in the current cycle, so that the calculation is done only once.
     */
    private boolean calculationFinished;

    HeatNoMassWallExchangerHandler(HeatNoMassWallExchanger parent) {
        element = parent;
    }

    @Override
    public boolean registerHeatNode(HeatNode hn) {
        if (!heatNodes.contains(hn)) {
            if (heatNodes.size() >= 2) {
                throw new ModelErrorException("Only 2 nodes are supported "
                        + "for this kind of handler.");
            }
            heatNodes.add(hn);
            return true;
        }
        return false;
    }

    @Override
    public void prepareHeatCalculation() {
        calculationFinished = false;
    }

    @Override
    public boolean doThermalCalculation() {
        if (calculationFinished) {
            return false;
        }
        for (HeatNode hn : heatNodes) {
            if (!hn.flowUpdated(element)) {
                return false; // flow direction and value are needed first
            }
        }
        HeatNode inNode = null;
        HeatNode outNode = null;
        for (HeatNode hn : heatNodes) {
            if (hn.getFlow(element) > 0.0) {
                inNode = hn;
            } else if (hn.getFlow(element) < 0.0) {
                outNode = hn;
            }
        }
        // Nodes store flows within the flow tolerance as an exact zero, so
        // a missing direction means there is no flow at all.
        if (inNode == null || outNode == null) {
            setNoFlowCondition();
            return true;
        }
        if (!inNode.temperatureUpdated(element)) {
            return false; // wait for the inlet temperature
        }
        if (inNode.noTemperature(element)) {
            setNoFlowCondition();
            return true;
        }
        double inletTemperature = inNode.getTemperature(element);
        double capacityRate = inNode.getFlow(element) * SPECIFIC_HEAT_CAPACITY;
        double effectiveness = 1.0 - Math.exp(
                -element.getWallToFluidConductance() / capacityRate);
        element.solveWallNetwork(inletTemperature,
                effectiveness * capacityRate);
        outNode.setTemperature(inletTemperature
                + element.getHeatFlowToFluid() / capacityRate, element);
        calculationFinished = true;
        return true;
    }

    /**
     * Solves the wall network with an open connection to the fluid, so that
     * the heat source and the ambient still change the wall temperature, and
     * passes the missing temperature to all nodes that are not updated.
     */
    private void setNoFlowCondition() {
        element.solveWallNetwork(element.getWallTemperature(), 0.0);
        for (HeatNode hn : heatNodes) {
            if (!hn.temperatureUpdated(element)) {
                hn.setNoTemperature(element);
            }
        }
        calculationFinished = true;
    }

    @Override
    public boolean isHeatCalulationFinished() {
        boolean allUpdated = calculationFinished;
        for (HeatNode hn : heatNodes) {
            allUpdated = allUpdated && hn.temperatureUpdated(element);
        }
        return allUpdated;
    }

    // The fluid has no mass and therefore no temperature of its own, the
    // temperature of the wall is available from the element.
    @Override
    public void setInitialTemperature(double t) {
        throw new NonexistingStateVariableException(
                "The massless fluid of a wall exchanger has no temperature.");
    }

    @Override
    public double getTemperature() {
        throw new NonexistingStateVariableException(
                "The massless fluid of a wall exchanger has no temperature.");
    }

    @Override
    public void setInnerThermalMass(double storedMass) {
        throw new NonexistingStateVariableException(
                "The fluid of a wall exchanger has no mass.");
    }
}
