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
package com.hartrusion.modeling.automated;

import java.beans.PropertyChangeListener;
import java.beans.PropertyChangeSupport;
import com.hartrusion.control.SetpointIntegrator;
import com.hartrusion.control.ValveActuatorMonitor;
import com.hartrusion.modeling.assemblies.PumpHousing;
import com.hartrusion.modeling.heatfluid.HeatEffortSourceThermalExchanger;
import com.hartrusion.modeling.heatfluid.HeatLinearValve;
import com.hartrusion.modeling.heatfluid.HeatNode;
import com.hartrusion.modeling.initial.AbstractAC;
import com.hartrusion.modeling.initial.AutomatedConditions;
import com.hartrusion.modeling.initial.PumpAssembly;
import com.hartrusion.mvc.ActionCommand;
import java.time.Duration;
import java.time.Instant;
import java.util.function.BooleanSupplier;

/**
 * Represents an assembly of a pump with suction and discharge valves. A working
 * point has to be specified as well as the total head (all in SI units), the
 * assembly will generate a linear characteristic by those values.
 * <p>
 * It has some methods to allow controlling it and can process events itself.
 * <p>
 * The assembly also features a state machine that controls basic pump controls,
 * it is not allowed to do things that you must not do with such pumps.
 * <p>
 * The pump element is a HeatEffortSourceThermalExchanger, so that the fluid
 * inside the pump has a mass, which exchanges heat with the thermal model of
 * the housing in PumpHousing. The fluid mass breaks every loop in which the
 * pump could drive a flow back to itself, for example through a bypass or a
 * parallel pump that stands still, because the temperature of a circulating
 * flow through elements without mass can not be determined. The waste heat of
 * the motor is zero until it is set with the heat source of the housing.
 * <p>
 * The thermal model was added with LLM: LLM code generated with Claude Opus
 * 5.5.
 *
 * @author Viktor Alexander Hartung
 */
public class HeatFluidPump implements Runnable, PropertyChangeProvider,
        AutomatedConditions {

    private final HeatLinearValve suctionValve = new HeatLinearValve(false);
    private final HeatLinearValve dischargeValve = new HeatLinearValve(false);
    protected final HeatEffortSourceThermalExchanger pump
            = new HeatEffortSourceThermalExchanger();

    /**
     * Thermal model of the housing, which exchanges heat with the fluid mass
     * of the pump element.
     */
    private final PumpHousing housing = new PumpHousing(pump);
    private final HeatNode suctionNode = new HeatNode();
    private final HeatNode dischargeNode = new HeatNode();

    protected final SetpointIntegrator suctionControl
            = new SetpointIntegrator();
    protected final SetpointIntegrator dischargeControl
            = new SetpointIntegrator();

    private final ValveActuatorMonitor suctionMonitor
            = new ValveActuatorMonitor();
    private final ValveActuatorMonitor dischargeMonitor
            = new ValveActuatorMonitor();

    protected final PropertyChangeSupport pcs = new PropertyChangeSupport(this);

    /**
     * State of the pump as it is shown to the operator. It starts as OFFLINE,
     * which matches state 0 of the state machine, and must never become null,
     * because every change is fired as a property change event and receivers
     * like the MVC controller store the new value in a map that rejects null.
     */
    protected PumpState pumpState = PumpState.OFFLINE;
    protected PumpState oldPumpState = null;

    private double totalHead;

    private boolean ready;
    private Instant stateTime; // for state machine control
    private Instant switchOnTime;

    private boolean safeOff = true;
    private BooleanSupplier safeOffProvider;

    /**
     * Describes the state of the startup (and shutdown) procedure.
     */
    private int state;

    String name;

    public HeatFluidPump() {
        suctionValve.connectToVia(pump, suctionNode);
        dischargeValve.connectToVia(pump, dischargeNode);

        suctionControl.setMaxRate(15);
        suctionControl.setUpperLimit(100);
        suctionControl.setLowerLimit(-5.0);
        dischargeControl.setMaxRate(15);
        dischargeControl.setUpperLimit(100);
        dischargeControl.setLowerLimit(-5.0);

        pump.setEffort(0.0);
    }

    /**
     * Initializes the assembly.
     *
     * @param totalHead Pressure that will be applied by this pump assembly if
     * it pumps against a closed valve
     * @param workingPressure Pressure that the pump will add in its designed
     * working point
     * @param workingFlow Flow in the design working point.
     *
     */
    public void initCharacteristic(double totalHead,
            double workingPressure, double workingFlow) {
        if (workingPressure >= totalHead) {
            throw new IllegalArgumentException(
                    "totalHead has to be higher than the working pressure.");
        }
        if (workingFlow <= 0.0) {
            throw new IllegalArgumentException(
                    "workingFlow has to be a positive value.");
        }
        if (workingPressure <= 0.0) {
            throw new IllegalArgumentException(
                    "workingPressure has to be a positive value.");
        }

        this.totalHead = totalHead;
        double flowResistance = (totalHead - workingPressure) / workingFlow;
        suctionValve.setResistanceFullOpen(flowResistance * 0.5);
        dischargeValve.setResistanceFullOpen(flowResistance * 0.5);
    }

    public void initName(String name) {
        this.name = name;
        suctionValve.setName(name + "SuctionValve");
        pump.setName(name + "Pump");
        housing.initName(name + "Housing");
        dischargeValve.setName(name + "DischargeValve");
        suctionNode.setName(name + "SuctionNode");
        dischargeNode.setName(name + "DischargeNode");
        suctionMonitor.setName(name + "SuctionValve");
        dischargeMonitor.setName(name + "DischargeValve");
    }

    public void setInitialCondition(boolean pumpActive, boolean suctionOpen,
            boolean dischargeOpen) {
        if (dischargeOpen) {
            dischargeControl.forceOutputValue(105);
        }
        if (suctionOpen) {
            suctionControl.forceOutputValue(105);
        }
        if (pumpActive) {
            pumpState = PumpState.RUNNING;
        } else {
            pumpState = PumpState.OFFLINE;
        }
        if (pumpActive) {
            pump.setEffort(totalHead);
        } else {
            pump.setEffort(0);
        }
        if (pumpActive && suctionOpen && dischargeOpen) {
            state = 5;
        }
    }

    @Override
    public void registerSignalListener(PropertyChangeListener signalListener) {
        pcs.addPropertyChangeListener(signalListener);
        suctionMonitor.addPropertyChangeListener(signalListener);
        dischargeMonitor.addPropertyChangeListener(signalListener);
    }

    @Override
    public void run() {
        if (safeOffProvider != null) {
            safeOff = safeOffProvider.getAsBoolean();
        }

        suctionControl.run();
        dischargeControl.run();

        suctionValve.setOpening(suctionControl.getOutput());

        if (pumpState == PumpState.RUNNING) {
            dischargeValve.setOpening(dischargeControl.getOutput());
        } else {
            // Such pumps always have a check valve. As we can not simulate or
            // calculate a check valve, just set this valve to closed to
            // mimic such a behaviour.
            dischargeValve.setOpening(0.0);
        }

        suctionMonitor.setInput(suctionControl.getOutput());
        dischargeMonitor.setInput(dischargeControl.getOutput());

        suctionMonitor.run();
        dischargeMonitor.run();

        // Fire changes in pump state
        if (pumpState != oldPumpState) {
            pcs.firePropertyChange(pump.toString() + "_State",
                    oldPumpState, pumpState);
        }
        oldPumpState = pumpState;

        // get current time
        Instant now = Instant.now();

        if (!safeOff) {
            ready = false;
        } else if (switchOnTime == null) {
            ready = suctionControl.getOutput() >= 95
                    && dischargeControl.getOutput() <= 1.0;
        } else {
            // if there is a switch-on-time recorded, some time must pass as 
            // its not allowed to turn on the pump immediately.
            ready = suctionControl.getOutput() >= 95
                    && dischargeControl.getOutput() <= 1.0
                    && Duration.between(switchOnTime, now).toMillis() >= 30000;
        }

        switch (state) {
            case 0: // inactive
                if (ready) {
                    state = 1;
                    stateTime = Instant.now();
                }
                break;
            case 1: // ready time delay
                if (Duration.between(stateTime, now).toMillis() >= 1500) {
                    pumpState = PumpState.READY;
                    state = 2;
                }
            case 2: // Pump ready to be switched on
                if (!ready) { // no more ready state 
                    state = 0;
                    pumpState = PumpState.OFFLINE;
                }
                break;
            case 3: // Start the startup phase after short delay
                if (Duration.between(stateTime, now).toMillis() >= 800) {
                    stateTime = Instant.now();
                    pumpState = PumpState.STARTUP;
                    state = 4;
                } else if (!ready) { // abort
                    state = 0;
                    pumpState = PumpState.OFFLINE;
                }
                break;
            case 4: // Startup phase
                if (Duration.between(stateTime, now).toMillis() >= 3000) {
                    stateTime = Instant.now();
                    state = 5;
                    // Remember this time for restart lock time
                    switchOnTime = Instant.now();
                    // Switch on:
                    pumpState = PumpState.RUNNING;
                    pump.setEffort(totalHead);
                } else if (!ready) { // abort
                    state = 0;
                    pumpState = PumpState.OFFLINE;
                }
                break;
            case 5: // Pump is running
                if (!safeOff) { // safety failure
                    state = 0;
                    pumpState = PumpState.OFFLINE;
                    operateCloseSuctionValve();
                    operateCloseDischargeValve();
                } else if (suctionControl.getOutput() < 5.0) {
                    // closing of suction valve will shut off the pump
                    state = 0;
                    pumpState = PumpState.OFFLINE;
                }
                break;
        }
    }

    /**
     * Allows processing received events by the class itself. The Property name
     * must begin with the same name as this classes elements, which was
     * initialized with the initName function call.
     *
     * @param ac
     * @return true if event was processed by this instance.
     */
    public boolean handleAction(ActionCommand ac) {
        if (!ac.getPropertyName().startsWith(name)) {
            return false;
        } else if (ac.getPropertyName().equals(suctionValve.toString())) {
            if ((boolean) ac.getValue()) {
                operateOpenSuctionValve();
            } else {
                operateCloseSuctionValve();
            }
            return true;
        } else if (ac.getPropertyName().equals(pump.toString())) {
            if ((boolean) ac.getValue()) {
                operateStartPump();
            } else {
                operateStopPump();
            }
            return true;
        } else if (ac.getPropertyName().equals(dischargeValve.toString())) {
            if ((boolean) ac.getValue()) {
                operateOpenDischargeValve();
            } else {
                operateCloseDischargeValve();
            }
            return true;
        }
        return false;
    }

    public void operateOpenSuctionValve() {
        suctionControl.setInputMax();
    }

    public void operateCloseSuctionValve() {
        suctionControl.setInputMin();
    }

    public void operateOpenDischargeValve() {
        dischargeControl.setInputMax();
    }

    public void operateCloseDischargeValve() {
        dischargeControl.setInputMin();
    }

    public void operateStartPump() {
        if (state == 2 && dischargeControl.getOutput() <= 1.0) {
            state = 3; // switch state machine
            stateTime = Instant.now();
        }
    }

    public void operateStopPump() {
        state = 0;
        pumpState = PumpState.OFFLINE;
        pump.setEffort(0.0);
    }

    public HeatLinearValve getSuctionValve() {
        return suctionValve;
    }

    public HeatLinearValve getDischargeValve() {
        return dischargeValve;
    }

    public HeatEffortSourceThermalExchanger getPumpEffortSource() {
        return pump;
    }

    /**
     * Returns the thermal model of the pump housing, which can be used to set
     * its parameters, the waste heat of the motor and its initial temperature.
     *
     * @return Housing that exchanges heat with the fluid mass of the pump
     */
    public PumpHousing getPumpHousing() {
        return housing;
    }
    
    /**
     * Get the pumps current state if it is pumping or not.
     * 
     * @return true, if pump is running and discharge is not closed.
     */
    public boolean isPumpInOperation() {
        return state == 5 && dischargeControl.getOutput() > 1.0;
    }

    /**
     * Adds an external provider which defines criteria for safe off of this
     * pump assembly. This can be used with an anonymous class or lambda.
     *
     * @param safeOffProvider a BooleanSupplier which returns FALSE for OFF
     */
    public void addSafeOffProvider(BooleanSupplier safeOffProvider) {
        this.safeOffProvider = safeOffProvider;
    }

    public boolean isSafeOff() {
        return safeOff;
    }

    public void setSafeOff(boolean safeOff) {
        if (safeOffProvider != null) {
            throw new IllegalArgumentException("A safeOffProvider is set, "
                    + "using this method makes no sense.");
        }
        this.safeOff = safeOff;
    }

    @Override
    public String toString() {
        return name;
    }

    @Override
    public AbstractAC getState() {
        PumpAssembly pa = new PumpAssembly();
        pa.setObjectName(name);
        pa.setSuctionValvePosition(suctionControl.getOutput());
        pa.setSuctionValveTarget(suctionControl.getInput());
        pa.setDischargeValvePosition(dischargeControl.getOutput());
        pa.setDischargeValveTarget(dischargeControl.getInput());
        pa.setPumpState(pumpState);
        // export as diff time, if times are available
        if (stateTime != null) {
            pa.setStateTime(Duration.between(stateTime, Instant.now()));
        } else {
            pa.setStateTime(null);
        }
        if (switchOnTime != null) {
            pa.setSwitchOnTime(Duration.between(switchOnTime, Instant.now()));
        } else {
            pa.setSwitchOnTime(null);
        }
        return pa;
    }

    @Override
    public void setAutomationCondition(AbstractAC ac) {
        PumpAssembly pa = (PumpAssembly) ac;
        suctionControl.setInput(pa.getSuctionValveTarget());
        suctionControl.forceOutputValue(pa.getSuctionValveTarget());
        dischargeControl.setInput(pa.getDischargeValveTarget());
        dischargeControl.forceOutputValue(pa.getDischargeValveTarget());
        pumpState = pa.getPumpState();
        if (pumpState == null) {
            // Pumps that were never operated had no state before it was
            // initialized with OFFLINE, so older save games contain null
            // for them, which has the meaning of OFFLINE.
            pumpState = PumpState.OFFLINE;
        }
        if (pumpState.equals(PumpState.RUNNING)) {
            pump.setEffort(totalHead);
            state = 5;
        } else {
            pump.setEffort(0.0);
            if (pumpState.equals(PumpState.STARTUP)) {
                state = 4;
            } else if (pumpState.equals(PumpState.READY)) {
                state = 2;
            } else {
                state = 0;
            }
        }
        // apply diff times, if times are available
        if (pa.getStateTime() != null) {
            stateTime = Instant.now().minus(pa.getStateTime());
        }
        if (pa.getSwitchOnTime() != null) {
            switchOnTime = Instant.now().minus(pa.getSwitchOnTime());
        } else {
            // The pump was not switched on in the loaded state, so no
            // restart lock of a previously loaded state may remain.
            switchOnTime = null;
        }
    }
}
