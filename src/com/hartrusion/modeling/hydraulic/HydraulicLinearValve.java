/*
 * The MIT License
 *
 * Copyright 2025 Viktor Alexander Hartung.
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
package com.hartrusion.modeling.hydraulic;

import com.hartrusion.modeling.ElementType;
import com.hartrusion.modeling.PhysicalDomain;
import com.hartrusion.modeling.general.GeneralNode;
import com.hartrusion.modeling.general.LinearDissipator;

/**
 * Represents a valve which can be set between 0 and 100 % opening. This extends
 * the linear resistor for use as a hydraulic valve. It could also be an
 * electrical potentiometer. The flow resistance at 100 % opening will be set
 * with setValveOperatingPoint. The valve will behave linear. Nonlinear
 * resistances would require solver which are able to solve nonlinear problems,
 * this is not available here.
 *
 * The valve also features a maximum open and close rate, it will not change its
 * state faster than set maximum rate.
 *
 * @author Viktor Alexander Hartung
 */
public class HydraulicLinearValve extends LinearDissipator {

    private double opening; // 0..100 %
    private double resistanceFullOpen;
    protected double stepTime;
    private boolean advancedCharacteristic = false;
    private double otherResistance, overallEffort, fullFlow;

    /**
     * Exponent of the advanced characteristic, with which the flow in the
     * design system follows the opening. The value 1 gives a linear flow,
     * while larger values shift the flow to large openings, so that a valve in
     * series to other valves can still be set in its middle range.
     */
    private double characteristicExponent = 1.0;

    private double cfM, cfB;
    
    /**
     * Valve is set as closed below this value. This is important for numeric 
     * stability when using continuous controllers, if they open the valve for
     * about 1e-9, the solver will have issues getting a proper solution
     */
    private static final double CLOSED_BELOW = 0.15;

    public HydraulicLinearValve() {
        super(PhysicalDomain.HYDRAULIC);
        opening = 0.0; // init as closed valve
        elementType = ElementType.OPEN; // means closed (open connection!)
        resistanceFullOpen = 500; // was 1e6
    }

    /**
     * Set pressure drop for fully open valve
     *
     * @param flow
     * @param effort
     */
    public void setValveOperatingPoint(double effort, double flow) {
        setResistanceFullOpen(effort / flow);
    }

    /**
     * Sets the resistance parameter for the valve when it is on 100 % opening
     * state. This disables the advanced characteristic curve and uses a 1/R
     * approach.
     *
     * @param r Resistance as Effort/Flow
     */
    public void setResistanceFullOpen(double r) {
        resistanceFullOpen = r;
        advancedCharacteristic = false;
    }

    /**
     * Sets the valves characteristic to behave linear when connected to a
     * certain system that is defined by an effort and a resistance value. The
     * effort value describes the overall effort pushing flow through a given
     * resistance. The valve will behave linear if effort is matched and
     * resistance is correct. The provided effort and flow values are only used
     * to calculate an effective resistance for any given valve position, if the
     * effort of the system is different, the valve will not behave as desired
     * but still work.
     *
     * @param flowOpen Desired flow on maximum open position.
     * @param effort Effort that is between the valve and the resistance.
     * @param resistance Resistance of a system that this valve is connected to.
     * Note that this is NOT the valves resistance.
     */
    public void setAdvancedCharacteristic(double flowOpen,
            double effort, double resistance) {
        setAdvancedCharacteristic(flowOpen, effort, resistance, 1.0);
    }

    /**
     * Sets the advanced characteristic with an exponent, so that the flow in
     * the system that is defined by effort and resistance follows
     * flowOpen * (opening / 100)^exponent instead of being linear. The
     * resistance of the valve is therefore
     * effort / (flowOpen * (opening / 100)^exponent) - resistance, which is
     * the same as for the linear advanced characteristic at 100 % opening.
     *
     * <p>
     * An exponent larger than 1 is meant for a valve in series to other
     * valves, like a trim valve, which shall reduce the flow in its middle
     * range instead of only within the first percents of its stroke. Real
     * valves achieve such curved characteristics with the shape of their plug
     * or with perforated plugs that uncover more holes while they open.
     *
     * <p>
     * LLM code generated with Claude Opus 5.5.
     *
     * @param flowOpen Desired flow on maximum open position.
     * @param effort Effort that is between the valve and the resistance.
     * @param resistance Resistance of a system that this valve is connected to.
     * Note that this is NOT the valves resistance.
     * @param exponent Exponent of the flow over the opening, must be positive,
     * 1 is the linear advanced characteristic.
     */
    public void setAdvancedCharacteristic(double flowOpen,
            double effort, double resistance, double exponent) {
        if (effort / flowOpen < resistance) {
            throw new IllegalArgumentException("Given flow is too high for "
                    + "given resistance and effort.");
        }
        if (exponent <= 0.0) {
            throw new IllegalArgumentException("The exponent of the "
                    + "characteristic must be positive.");
        }
        advancedCharacteristic = true;
        fullFlow = flowOpen;
        overallEffort = effort;
        otherResistance = resistance;
        characteristicExponent = exponent;

        resistanceFullOpen = (effort / flowOpen) - resistance;
    }

    /**
     * Set the valve opening as percentage. To have a more realistic valve
     * behavior, use a setpoint integrator to call this.
     *
     * @param o valve opening 0..100
     */
    public void setOpening(double o) {
        if (o >= 100.0) {
            opening = o;
            elementType = ElementType.DISSIPATOR;
            resistance = resistanceFullOpen;
            // when using advancedCharacteristic, the proper value is 
            // initialized for resistanceFullOpen also.
        } else if (o <= CLOSED_BELOW) {
            opening = 0.0;
            elementType = ElementType.OPEN;
            resistance = Double.POSITIVE_INFINITY;
        } else {
            opening = o;
            elementType = ElementType.DISSIPATOR;
            resistance = calculateOpeningResistance();
        }
    }

    /**
     * Calculates the resistance of the valve for the current opening between
     * the closed and the full open position from the selected characteristic.
     *
     * @return resistance as effort / flow
     */
    private double calculateOpeningResistance() {
        if (!advancedCharacteristic) {
            return resistanceFullOpen * 100 / opening;
        }
        return overallEffort
                / (fullFlow * Math.pow(opening / 100, characteristicExponent))
                - otherResistance;
    }

    /**
     * Returns the current set opening of the valve that is active. Note that
     * this value might be different from the value that was set with setOpening
     * as the set method has some filtering of the input value.
     *
     * @return value between 0 and 100
     */
    public double getOpening() {
        return opening;
    }

    @Override
    public void prepareCalculation() {
        super.prepareCalculation();
    }

    @Override
    public boolean doCalculation() {
        boolean didSomething = false;
        // resistance = resistanceFullOpen * 100 / opening;

        if (opening <= CLOSED_BELOW && elementType == ElementType.OPEN) {
            // valve closed. no matter what effort is set to the valve,
            // all flows will be zero.
            for (GeneralNode p : nodes) {
                if (!p.flowUpdated(this)) {
                    didSomething = true;
                    p.setFlow(0.0, this, true);
                }
            }
        } else {
            resistance = calculateOpeningResistance();
            didSomething = super.doCalculation();
        }

        return didSomething;
    }

    @Override // LinearDissipator has empty implementation
    public void setStepTime(double dt) {
        stepTime = dt;
    }
}
