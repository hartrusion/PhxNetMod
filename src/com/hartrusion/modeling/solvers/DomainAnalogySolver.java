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
package com.hartrusion.modeling.solvers;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadPoolExecutor;
import com.hartrusion.modeling.ElementType;
import com.hartrusion.modeling.PhysicalDomain;
import com.hartrusion.modeling.exceptions.ModelErrorException;
import com.hartrusion.modeling.exceptions.NoFlowThroughException;
import com.hartrusion.modeling.general.AbstractElement;
import com.hartrusion.modeling.general.FlowThrough;
import com.hartrusion.modeling.general.GeneralNode;
import com.hartrusion.modeling.general.MassedElement;
import com.hartrusion.modeling.general.OpenOrigin;
import com.hartrusion.modeling.general.SelfCapacitance;
import com.hartrusion.modeling.initial.AbstractIC;
import com.hartrusion.modeling.initial.InitialConditions;
import com.hartrusion.modeling.phasedfluid.PhasedExpandingThermalExchanger;
import com.hartrusion.modeling.steam.SteamIsobaricIsochoricEvaporator;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Holds a full dynamic model, provides means to solve it and some other neat
 * features.
 * <p>
 * This class is used to do all the work after a model was set up. It will
 * initialize itself by calling addNetwork with any node that is part of the
 * model, starting a traverse algorithm that will scan the whole network and set
 * up the solvers.
 * <p>
 * The prepareCalculation and doCalculation methods can be called and those
 * calls will be redirected to the used solving objects.
 * <p>
 * Parallel execution with thread pools and the circular ring detection are
 * generated with Github Copilot using Claude Opus 4.8 and Gemini 3.1 Preview.
 *
 * @author Viktor Alexander Hartung
 */
public class DomainAnalogySolver {

    private static final Logger LOGGER = Logger.getLogger(
            DomainAnalogySolver.class.getName());

    private final List<GeneralNode> modelNodes = new ArrayList<>();

    private final List<AbstractElement> modelElements = new ArrayList<>();

    /**
     * Pre-computed list of dead-end nodes (nodes connected to one element or
     * none). The network topology is fixed once setup is finished, so this set
     * never changes and is built once instead of being rediscovered by scanning
     * every model node on every cycle. These are the only nodes the dead-end
     * handling in {@link #doCalculation()} ever acts on.
     */
    private final List<GeneralNode> deadEndNodes = new ArrayList<>();

    private String name;

    /**
     * TRUE for all modelNodes [index] which have their effort forced either by
     * an origin or a self-capacitance element.
     */
    private boolean[] hasForcedEffort;

    /**
     * Contains all elements that will immediately force an effort value on the
     * connected ports, those are basically origins and self capacitances.
     */
    private final List<AbstractElement> effortForcingElements = new ArrayList<>();

    /**
     * For each node that has a forced effort there is an element that does this
     * effort forcing. It can not be more than one element. This array holds the
     * index in modelElements for each modelNodes with the index of modelNodes
     * as the array index.
     *
     * forcingElementForNode[index in modelNodes] = index in modelElements
     */
    private int[] forcingElementForNode;

    /**
     * This list contains all dissipator (resistor, open or bridged) elements
     * that are placed between two effort forced ports. Those elements can get a
     * solution in terms of flow by just calling the doCalculation method once.
     * The calculation is called already as they are also part of the
     * effortForcingElements list, but for network traversing this is required.
     */
    private final List<AbstractElement> selfSolvingDissipatorElements
            = new ArrayList<>();

    /**
     * If self-solving dissipators are connected directly between effort
     * enforcing elements, (those are origins and self-capacitances) there might
     * be no necessity to even add the effort enforcing element to any solver as
     * no complex network needs to be solved. Such elements are handled in this
     * list and handled accordingly.
     */
    private final List<AbstractElement> selfSolvingEffortEnforcers
            = new ArrayList<>();

    /**
     * Holds references to all created TransferSubnet solver instances.
     */
    private final List<TransferSubnet> subnets = new ArrayList<>();

    /**
     * Holds references to all created SimpleIterators that are trying to solve
     * non-linear networks by iterating them until a solution is given.
     */
    private final List<SimpleIterator> nonLinearNets = new ArrayList<>();

    /**
     * Holds references to all created SuperPosition instances which can solve a
     * network on their own without the need of a transfer subnet solver.
     */
    private final List<SuperPosition> superPosNets = new ArrayList<>();

    /**
     * An iterative solver that will be called at the end of the calculation
     * run, it contains all elements and will ensure that the temperature and
     * properties distribution along the calculated flow is calculated. Uses a
     * {@link DirectedFlowSolver} so this final propagation over the whole model
     * follows the flow direction instead of re-scanning every element on every
     * pass.
     */
    private final DirectedFlowSolver lastIterator = new DirectedFlowSolver();

    private final List<AbstractElement> unsolvedElements = new ArrayList<>();

    /**
     * Holds a reference to a thread pool that will be used to solve the
     * detected networks in parallel. If null, no parallel computing will be
     * used. It is static so it can be configured once during application
     * startup via {@link #setThreadPool(ExecutorService)} and is then shared by
     * all solver instances, exactly like in {@link SuperPosition}.
     */
    private static ExecutorService threadPool;

    /**
     * The transfer subnets that need a complex (and therefore expensive)
     * solver, i.e. those where {@link TransferSubnet#usesDedicatedSolver()}
     * returns false. Only these are worth solving on separate threads.
     */
    private List<TransferSubnet> heavySubnets;

    /**
     * The transfer subnets that are solved by a fast dedicated solver in a
     * single, cheap call. These are calculated in series together with the
     * other light networks and never get their own thread.
     */
    private List<TransferSubnet> lightSubnets;

    /**
     * Cached parallel work packages wrapping the {@link #heavySubnets}. Built
     * once after the networks are detected. These are the only tasks ever
     * handed to the thread pool.
     */
    private List<Callable<Void>> heavyTasks;

    /**
     * All model nodes which have their effort forced by an origin or a self
     * capacitance. These nodes are the boundaries between the independently
     * solved sub networks, so the last unknown flow on them, which belongs to
     * the element forcing the effort, is only derived after all sub networks
     * have provided their flows. Built once during setup.
     */
    private final List<GeneralNode> forcedEffortNodes = new ArrayList<>();

    /**
     * All two-node elements of the model. Those which are of type OPEN after
     * the preparation get their flow hard-set to 0.0 before any solver runs,
     * so the no-flow state is known exactly and can not be replaced by a
     * numerical result of a solver. Built once during setup.
     */
    private final List<FlowThrough> flowThroughElements = new ArrayList<>();

    /**
     * All loops of the heat transporting networks in which a source can drive
     * a flow back to itself without passing an element with mass. The solvers
     * can not determine the temperature of such a circulating flow yet, so the
     * loops are only collected here during setup to describe them. Built once
     * during setup.
     */
    private final List<FlowLoop> flowLoops = new ArrayList<>();

    public void setString(String name) {
        this.name = name;
    }

    /**
     * Configures the thread pool used to solve the heavy networks in parallel.
     * Only the transfer subnets that need a complex solver
     * ({@link TransferSubnet#usesDedicatedSolver()} returns false) are handed
     * to the pool. All light networks (dedicated-solver subnets, self solving
     * dissipators, super positions and non-linear nets) are solved in series in
     * the calling thread, overlapping with the heavy work for free.
     * <p>
     * The pool is stored statically and shared by all solver instances, so it
     * only needs to be set once during application startup.
     * <p>
     * The pool must be a <b>separate</b> pool, not the single threaded executor
     * that drives the cyclic {@code doCalculation} call, otherwise the blocking
     * wait inside this solver would dead-lock. Sizing it to the number of
     * available CPU cores is a sensible default. Pass {@code null} to disable
     * parallel solving.
     *
     * @param pool Executor used for parallel solving, or null to disable it.
     */
    public static void setThreadPool(ExecutorService pool) {
        threadPool = pool;
    }

    /**
     * Splits the detected transfer subnets into the heavy ones (worth a
     * separate thread) and the light ones (dedicated solver) and builds the
     * cached parallel work packages from the heavy ones. This classification is
     * stable after setup and independent of whether a thread pool is used.
     */
    private void buildSolverBatches() {
        heavySubnets = new ArrayList<>();
        lightSubnets = new ArrayList<>();
        for (TransferSubnet ts : subnets) {
            if (ts.usesDedicatedSolver()) {
                lightSubnets.add(ts);
            } else {
                heavySubnets.add(ts);
            }
        }
        heavyTasks = new ArrayList<>(heavySubnets.size() + superPosNets.size());
        for (final TransferSubnet ts : heavySubnets) {
            heavyTasks.add(() -> {
                ts.doCalculation();
                return null;
            });
        }
        // Standalone super position closed circuits are independent of every
        // other network, so they join the parallel batch too.
        for (final SuperPosition sp : superPosNets) {
            heavyTasks.add(() -> {
                sp.doCalculation();
                return null;
            });
        }
    }

    /**
     * Solves all light networks in series in the calling thread. These are
     * cheap enough that the scheduling overhead of a separate thread would cost
     * more than the calculation itself. They are independent of each other and
     * of the heavy subnets (all separated by forced-effort boundary nodes), so
     * this may safely overlap with the heavy subnets running on the pool.
     */
    private void solveLightNetworks() {
        // Transfer subnets solved by a fast dedicated solver in one call.
        for (TransferSubnet ts : lightSubnets) {
            ts.doCalculation();
        }
        // Dissipators sitting directly between two forced-effort nodes.
        for (AbstractElement e : selfSolvingDissipatorElements) {
            e.doCalculation();
        }
        // Non-linear iterative networks.
        for (SimpleIterator si : nonLinearNets) {
            si.doCalculation();
        }
    }

    /**
     * Blocks until all given futures are finished. Any exception raised inside
     * a worker is re-thrown on the calling thread so that calculation errors
     * are not silently swallowed.
     *
     * @param futures Submitted heavy-subnet tasks to wait for.
     */
    private void awaitAll(List<Future<Void>> futures) {
        try {
            for (Future<Void> f : futures) {
                f.get(); // re-throws anything that happened in a worker
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new ModelErrorException(
                    "Parallel calculation was interrupted.");
        } catch (ExecutionException ex) {
            Throwable cause = ex.getCause();
            if (cause instanceof RuntimeException) {
                throw (RuntimeException) cause;
            }
            if (cause instanceof Error) {
                throw (Error) cause;
            }
            throw new ModelErrorException(
                    "Parallel calculation failed: " + cause);
        }
    }

    @Override
    public String toString() {
        if (name != null) {
            return name;
        }
        return super.toString();
    }

    /**
     * Returns the number of nodes that were found in the network, which is a
     * measure for the size of the model that this solver handles. The value is
     * only valid after addNetwork was called.
     * <p>
     * LLM code generated with Claude Opus 5.5
     *
     * @return number of nodes of the model
     */
    public int getNodeCount() {
        return modelNodes.size();
    }

    /**
     * Returns the number of elements that were found in the network. The value
     * is only valid after addNetwork was called.
     * <p>
     * LLM code generated with Claude Opus 5.5
     *
     * @return number of elements of the model
     */
    public int getElementCount() {
        return modelElements.size();
    }

    /**
     * Returns the number of parallel tasks, which are the heavy transfer
     * subnets together with the standalone super positions that are handed to
     * the thread pool in each cycle if a pool is configured. The value is only
     * valid after addNetwork was called and is 0 before.
     * <p>
     * LLM code generated with Claude Opus 5.5
     *
     * @return number of tasks that can be solved in parallel
     */
    public int getParallelTaskCount() {
        if (heavyTasks == null) {
            return 0;
        }
        return heavyTasks.size();
    }

    /**
     * Returns the number of networks and elements that are always solved in
     * series on the calling thread, which are the light transfer subnets with
     * a dedicated solver, the non-linear networks and the self solving
     * dissipators. The value is only valid after addNetwork was called and is
     * 0 before.
     * <p>
     * LLM code generated with Claude Opus 5.5
     *
     * @return number of networks solved in series
     */
    public int getSerialNetworkCount() {
        if (lightSubnets == null) {
            return 0;
        }
        return lightSubnets.size() + nonLinearNets.size()
                + selfSolvingDissipatorElements.size();
    }

    /**
     * Returns the number of threads that this solver keeps busy at the same
     * time during doCalculation. The calling thread always solves the light
     * networks while the thread pool works on the parallel tasks, so with a
     * configured pool and at least one parallel task the count is one more
     * than the number of pool threads that can be used, which is limited by
     * both the number of parallel tasks and the size of the pool. Without a
     * pool or without parallel tasks, everything runs on the calling thread
     * only.
     * <p>
     * LLM code generated with Claude Opus 5.5
     *
     * @return number of threads used in parallel by this solver
     */
    public int getUsedThreadCount() {
        int parallelTasks = getParallelTaskCount();
        if (threadPool == null || parallelTasks == 0) {
            return 1;
        }
        int poolThreads = getThreadPoolSize();
        if (poolThreads <= 0) {
            // The size of a pool that is no ThreadPoolExecutor is unknown, so
            // it is assumed that each task gets a thread of its own.
            poolThreads = parallelTasks;
        }
        return 1 + Math.min(parallelTasks, poolThreads);
    }

    /**
     * Returns the maximum number of threads of the thread pool that is shared
     * by all solver instances. The size can only be determined if the pool is
     * a ThreadPoolExecutor, which is what the factory methods of Executors
     * create for fixed pools.
     * <p>
     * LLM code generated with Claude Opus 5.5
     *
     * @return number of pool threads, 0 without a pool and -1 if the size of
     * the configured pool is unknown
     */
    public static int getThreadPoolSize() {
        if (threadPool == null) {
            return 0;
        }
        if (threadPool instanceof ThreadPoolExecutor pool) {
            return pool.getMaximumPoolSize();
        }
        return -1;
    }

    /**
     * Returns the loops in which a source can drive a flow back to itself
     * without passing an element with mass. The solvers can not determine the
     * temperature of such a circulating flow yet, so that the elements of
     * these loops and all elements behind them will stay without a full
     * solution while a flow circulates. The list is only valid after
     * addNetwork was called and is empty before.
     * <p>
     * LLM code generated with Claude Opus 5.5
     *
     * @return unmodifiable list of the detected loops
     */
    public List<FlowLoop> getFlowLoops() {
        return Collections.unmodifiableList(flowLoops);
    }

    /**
     * Traverses through a network, needs one node as a starting point. Calling
     * This will add the whole network to this Instance.
     *
     * @param randomNode Any node of the network to start from
     */
    public void addNetwork(GeneralNode randomNode) {
        GeneralNode node;
        AbstractElement element;
        int idx, jdx, nr;
        int iterations = 50;
        // all found nodes and elements will be stored here so we know what we
        // have already seen
        // Set<GeneralNode> foundNodes = new HashSet<>();
        // Set<AbstractElement> foundElements = new HashSet<>();
        // Those two deques will hold all nodes and elements that we find 
        // during our search.
        Deque<GeneralNode> pendingNodes = new ArrayDeque<>();
        Deque<AbstractElement> pendingElements = new ArrayDeque<>();

        // insert start node
        modelNodes.add(randomNode);
        pendingNodes.add(randomNode);

        while (!pendingNodes.isEmpty() || !pendingElements.isEmpty()) {
            // As long as we have nodes that we need to take a look at:
            while (!pendingNodes.isEmpty()) {
                // poll all of that nodes out of the deque:
                node = pendingNodes.poll();
                nr = node.getNumberOfElements();
                for (idx = 0; idx < nr; idx++) {
                    // and take a look at all elements.
                    element = node.getElement(idx);
                    if (!modelElements.contains(element)) {
                        // new element found? Add it to the found-list and 
                        // mark it for further search. Each time we find a new
                        // element, we will add it to the element list to make
                        // sure we will take a look on all nodes later with 2nd
                        // while loop down below.
                        modelElements.add(element);
                        pendingElements.add(element);
                        // when encountering elements that connect to other 
                        // network, we will just add them to the same list.
                        if (element.getCoupledElement() != null) {
                            if (!pendingElements.contains(
                                    element.getCoupledElement())
                                    && !modelElements.contains(
                                            element.getCoupledElement())) {
                                pendingElements.add(
                                        element.getCoupledElement());
                            }
                        }
                    }
                }
            }

            // The element loop works the same as the node loop, as long as 
            // there are elements where we did not perform a search on, check
            // if we know all nodes of the element. If not, add them to the list
            while (!pendingElements.isEmpty()) {
                element = pendingElements.poll();
                nr = element.getNumberOfNodes();
                for (idx = 0; idx < nr; idx++) {
                    node = element.getNode(idx);
                    if (!modelNodes.contains(node)) {
                        modelNodes.add(node);
                        pendingNodes.add(node);
                        // and this will trigger the above loop again.
                    }
                }
            }
        }

        LOGGER.log(Level.INFO, "Found " + modelElements.size() + " Elements "
                + "connected to " + modelNodes.size() + " Nodes. Setting up "
                + "solvers...");

        // Now, as all nodes and elements are known, mark all nodes that have
        // a connection to an effort enforcing element. We do this to determine
        // how to solve the network. This will mark boundaries for possible 
        // usage of TransferSubnet.
        hasForcedEffort = new boolean[modelNodes.size()];
        forcingElementForNode = new int[modelNodes.size()];
        Arrays.fill(forcingElementForNode, -1);

        for (GeneralNode n : modelNodes) {
            for (idx = 0; idx < n.getNumberOfElements(); idx++) {
                if (n.getElement(idx).getElementType() == ElementType.ORIGIN
                        || n.getElement(idx) instanceof SelfCapacitance) {
                    // Mark all nodes which have their efforts forced directly
                    // by an element in an array of bools.
                    hasForcedEffort[modelNodes.indexOf(n)] = true;
                    if (forcingElementForNode[modelNodes.indexOf(n)] != -1) {
                        throw new ModelErrorException("There can only be one "
                                + "effort forcing element on each node.");
                    }
                    forcingElementForNode[modelNodes.indexOf(n)]
                            = modelElements.indexOf(n.getElement(idx));
                    if (!effortForcingElements.contains(n.getElement(idx))) {
                        effortForcingElements.add(n.getElement(idx));
                    }
                }
            }
        }

        // There is no need to add resistance elements which can be solved by
        // simply using ohms law to a solver algorithm, 
        // make a list of those too. 
        for (AbstractElement e : modelElements) {
            if (LinearNetwork.isElementResistorType(e)) {
                idx = modelNodes.indexOf(e.getNode(0));
                jdx = modelNodes.indexOf(e.getNode(1));
                if (hasForcedEffort[idx] && hasForcedEffort[jdx]) {
                    selfSolvingDissipatorElements.add(e);
                }
            }
        }

        // It is possible that effort forcing elements are only connected to 
        // self solving elments. As those are not getting added to any solver,
        // the effort forcing element can happen to not be added to any solver
        // too. We need to add them to a separate list to also handle them 
        // properly.
        boolean hasOnylySelfSolvingElementsConnected;
        for (AbstractElement e : effortForcingElements) {
            // Check ALL other elements on the attached nodes
            hasOnylySelfSolvingElementsConnected = true; // init
            for (idx = 0; idx < e.getNumberOfNodes(); idx++) {
                node = e.getNode(idx); // iterate through all nodes:
                for (jdx = 0; jdx < node.getNumberOfElements(); jdx++) {
                    element = node.getElement(jdx);
                    if (element == e) {
                        continue; // self
                    }
                    // if one of them is not self-solving, we're done here.
                    if (!selfSolvingDissipatorElements.contains(element)) {
                        hasOnylySelfSolvingElementsConnected = false;
                        break;
                    }
                }
            }
            if (hasOnylySelfSolvingElementsConnected) {
                selfSolvingEffortEnforcers.add(e);
            }
        }

        // Perform a rudimentary check: No element that is of type flowthrough
        // must have less than two nodes (it must be exactly 2), otherwise 
        // there will be some weird error later.
        for (AbstractElement e : modelElements) {
            if (e instanceof FlowThrough) {
                if (e.getNumberOfNodes() != 2) {
                    throw new ModelErrorException("A flow-through element "
                            + "with not exactly two nodes is illegal.");
                }
            }
        }

        // Check that all nodes have at least 2 connections. It is not illegal
        // to have a node that is floating around but probably this is not
        // wanted.
        for (GeneralNode n : modelNodes) {
            if (n.getNumberOfElements() <= 1) {
                LOGGER.log(Level.WARNING, "Suspicious connection: Element "
                        + n.getElement(0).toString() + " connected to floating "
                        + "node " + n.toString());
            }
        }

        // A flow that circulates through elements without mass has no
        // temperature that the solvers could determine, so such loops are
        // detected before the solvers are set up.
        detectFlowLoops();

        // Iterate through all elements until they are all added to the transfer
        // subnets. Just search for an element that has to be part of such a
        // network and use it to start setting up the solver.
        while (!allElementsInSolvers()) {
            iterations--;
            if (iterations <= 0) {
                for (AbstractElement e : modelElements) {
                    if (!isElementInSolver(e)) {
                        LOGGER.log(Level.SEVERE, "Aborting with iterations "
                                + "Eception now. Element "
                                + e.toString()
                                + " was NOT added to any solver.");
                    }
                }
                throw new ModelErrorException("Endless iterations, aborting.");
            }
            for (AbstractElement e : modelElements) {
                if (!isElementInSolver(e)
                        && !effortForcingElements.contains(e)) {
                    setupSubnetSolver(e);
                }
            }
        }

        // Additionally, add all elements to one iterative solver, this one
        // is needed at the end to calculate the thermal distribution.
        for (AbstractElement e : modelElements) {
            lastIterator.addElement(e);
        }

        // Classify the detected subnets into heavy (own thread) and light
        // (series) once, now that all nodes and networks are known.
        buildSolverBatches();

        // The forced-effort nodes are the boundaries between the sub networks.
        // Those get their efforts written by the connected elements and they
        // have to be called separately at the end of the parallized solving 
        // of subnets as we allow a race condition on parallel solving.
        forcedEffortNodes.clear();
        for (int i = 0; i < modelNodes.size(); i++) {
            if (hasForcedEffort[i]) {
                forcedEffortNodes.add(modelNodes.get(i));
            }
        }

        // Two-node elements can be of type OPEN, which forces a 0.0 flow that
        // is set before any solver runs.
        flowThroughElements.clear();
        for (AbstractElement e : modelElements) {
            if (e instanceof FlowThrough) {
                flowThroughElements.add((FlowThrough) e);
            }
        }

        // Pre-compute the dead-end nodes (one or zero connected elements). The
        // topology is fixed from here on, so this set never changes and the
        // dead-end handling no longer has to scan every node on every cycle.
        deadEndNodes.clear();
        for (GeneralNode n : modelNodes) {
            if (n.getNumberOfElements() <= 1) {
                deadEndNodes.add(n);
            }
        }

        LOGGER.log(Level.INFO, "...setup finished. "
                + "TransferSubnets: " + subnets.size()
                + ", NonLinearNets: " + nonLinearNets.size()
                + ", SuperPositions: " + superPosNets.size());
    }

    private boolean allElementsInSolvers() {
        boolean found;
        for (AbstractElement e : modelElements) {
            found = selfSolvingDissipatorElements.contains(e);
            found |= selfSolvingEffortEnforcers.contains(e);
            for (TransferSubnet tf : subnets) {
                found |= tf.containsElement(e);
            }
            for (SimpleIterator si : nonLinearNets) {
                found |= si.containsElement(e);
            }
            for (SuperPosition sp : superPosNets) {
                found |= sp.containsElement(e);
            }
            if (!found) {
                return false;
            }
        }
        return true;
    }

    private boolean isElementInSolver(AbstractElement e) {
        if (selfSolvingDissipatorElements.contains(e)) {
            return true;
        }
        if (selfSolvingEffortEnforcers.contains(e)) {
            return true;
        }
        for (TransferSubnet tf : subnets) {
            if (tf.containsElement(e)) {
                return true;
            }
        }
        for (SimpleIterator si : nonLinearNets) {
            if (si.containsElement(e)) {
                return true;
            }
        }
        for (SuperPosition sp : superPosNets) {
            if (sp.containsElement(e)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Searches the heat transporting networks of the model for loops in which
     * a source can drive a flow back to itself without passing an element with
     * mass, and stores each of them as a FlowLoop.
     * <p>
     * The search works on a graph whose vertices are the nodes and whose edges
     * are the massless two-node elements of the heat transporting networks, as
     * described in isMasslessFlowPath. A source can drive a flow back to
     * itself if its edge lies on a closed path of this graph. All edges that
     * share a closed path with each other form a biconnected component of the
     * graph, so that the component that contains a source consists of exactly
     * those elements through which this source can circulate a flow. The
     * components are determined with the algorithm of Hopcroft and Tarjan in
     * a single depth-first search, which examines each node and each element
     * only once, so that the effort only grows linearly with the size of the
     * model. The search is iterative and not recursive, because a recursion
     * along the long flow paths of a large model could overflow the call
     * stack.
     * <p>
     * LLM code generated with Claude Opus 5.5
     */
    private void detectFlowLoops() {
        // The edges are numbered in the order of modelElements and the
        // vertices in the order in which the edges reach them.
        List<AbstractElement> edges = new ArrayList<>();
        Map<GeneralNode, Integer> vertexOfNode = new IdentityHashMap<>();
        List<List<Integer>> incidentEdges = new ArrayList<>();
        for (AbstractElement e : modelElements) {
            if (isMasslessFlowPath(e)) {
                edges.add(e);
            }
        }
        int[][] edgeVertices = new int[edges.size()][2];
        for (int edge = 0; edge < edges.size(); edge++) {
            for (int side = 0; side < 2; side++) {
                GeneralNode node = edges.get(edge).getNode(side);
                Integer vertex = vertexOfNode.get(node);
                if (vertex == null) {
                    vertex = incidentEdges.size();
                    vertexOfNode.put(node, vertex);
                    incidentEdges.add(new ArrayList<>());
                }
                edgeVertices[edge][side] = vertex;
                incidentEdges.get(vertex).add(edge);
            }
        }

        int vertexCount = incidentEdges.size();
        // Order in which the search discovers the vertices, starting with 1,
        // so that 0 marks a vertex that was not visited yet.
        int[] discovery = new int[vertexCount];
        // Lowest discovery value that the subtree of a vertex reaches with an
        // edge that is not part of the search tree. A subtree that can not
        // reach above its parent vertex closes a biconnected component.
        int[] lowLink = new int[vertexCount];
        // Edge through which the search reached the vertex, -1 for the root
        // of a search tree. The search has to exclude the edge it came from
        // and not the vertex, because two parallel elements between the same
        // two nodes already form a loop.
        int[] treeEdge = new int[vertexCount];
        // Position in incidentEdges of the next edge that is examined, which
        // replaces the local state of a recursive search.
        int[] nextIncident = new int[vertexCount];
        Deque<Integer> vertexStack = new ArrayDeque<>();
        Deque<Integer> edgeStack = new ArrayDeque<>();
        int discoveryCount = 0;
        int vertex, edge, otherVertex, parentVertex;

        for (int root = 0; root < vertexCount; root++) {
            if (discovery[root] != 0) {
                continue; // part of an already searched network
            }
            discoveryCount++;
            discovery[root] = discoveryCount;
            lowLink[root] = discoveryCount;
            treeEdge[root] = -1;
            vertexStack.push(root);
            while (!vertexStack.isEmpty()) {
                vertex = vertexStack.peek();
                if (nextIncident[vertex] < incidentEdges.get(vertex).size()) {
                    edge = incidentEdges.get(vertex).get(nextIncident[vertex]);
                    nextIncident[vertex]++;
                    if (edge == treeEdge[vertex]) {
                        continue;
                    }
                    otherVertex = getOtherVertex(edgeVertices[edge], vertex);
                    if (discovery[otherVertex] == 0) {
                        edgeStack.push(edge);
                        discoveryCount++;
                        discovery[otherVertex] = discoveryCount;
                        lowLink[otherVertex] = discoveryCount;
                        treeEdge[otherVertex] = edge;
                        vertexStack.push(otherVertex);
                    } else if (discovery[otherVertex] < discovery[vertex]) {
                        // The edge leads back to a vertex on the current
                        // search path and closes a loop. An edge towards a
                        // later discovered vertex was already examined from
                        // the other side.
                        edgeStack.push(edge);
                        lowLink[vertex] = Math.min(lowLink[vertex],
                                discovery[otherVertex]);
                    }
                } else {
                    // All edges of the vertex are examined, so the search
                    // returns to the vertex it came from.
                    vertexStack.pop();
                    if (treeEdge[vertex] < 0) {
                        continue; // root of the search tree
                    }
                    parentVertex = getOtherVertex(
                            edgeVertices[treeEdge[vertex]], vertex);
                    lowLink[parentVertex] = Math.min(lowLink[parentVertex],
                            lowLink[vertex]);
                    if (lowLink[vertex] >= discovery[parentVertex]) {
                        // The subtree can not reach above the parent vertex,
                        // so all edges that were stacked since the tree edge
                        // into the subtree form one biconnected component.
                        List<Integer> component = new ArrayList<>();
                        do {
                            edge = edgeStack.pop();
                            component.add(edge);
                        } while (edge != treeEdge[vertex]);
                        addFlowLoop(component, edges);
                    }
                }
            }
        }
    }

    /**
     * Stores a biconnected component that detectFlowLoops found as a FlowLoop
     * if a source can drive a circulating flow through it. A component of a
     * single element is no loop, and a component without a source can not
     * drive a circulating flow, because the effort differences of dissipators
     * along a closed path always sum up to zero, so that their flows can not
     * all point in the same direction of the loop.
     * <p>
     * An exchanger inside such a loop makes the model invalid, because the
     * temperature of the circulating flow would then depend on the solution
     * of the exchanger in the same cycle, which the solvers can not provide.
     * Exchangers are recognized by their coupled element, which connects them
     * to the network on their other side. A loop without an exchanger could be
     * solved later by assuming that a temperature which enters the loop is
     * valid in the whole loop at once.
     * <p>
     * LLM code generated with Claude Opus 5.5
     *
     * @param component Indices of the edges of the component.
     * @param edges All edges of the search graph, which are elements.
     */
    private void addFlowLoop(List<Integer> component,
            List<AbstractElement> edges) {
        if (component.size() < 2) {
            return;
        }
        // The edges are numbered in the order of modelElements, sorting them
        // keeps the order of the model in the stored loop.
        Collections.sort(component);
        List<AbstractElement> loopElements = new ArrayList<>();
        List<AbstractElement> sources = new ArrayList<>();
        List<AbstractElement> exchangers = new ArrayList<>();
        for (int edge : component) {
            AbstractElement e = edges.get(edge);
            loopElements.add(e);
            if (e.getElementType() == ElementType.EFFORTSOURCE
                    || e.getElementType() == ElementType.FLOWSOURCE) {
                sources.add(e);
            }
            if (e.getCoupledElement() != null) {
                exchangers.add(e);
            }
        }
        if (sources.isEmpty()) {
            return;
        }
        if (!exchangers.isEmpty()) {
            LOGGER.log(Level.SEVERE, "The sources " + sources + " can "
                    + "circulate a flow without mass through the exchangers "
                    + exchangers + ".");
            // throw new ModelErrorException(
            //        "Massless loop with Exchanger detected");
        }
        FlowLoop loop = new FlowLoop();
        for (AbstractElement e : loopElements) {
            for (int idx = 0; idx < 2; idx++) {
                if (!loop.containsNode(e.getNode(idx))) {
                    loop.registerNode(e.getNode(idx));
                }
            }
        }
        for (AbstractElement e : loopElements) {
            loop.registerElement(e);
        }
        flowLoops.add(loop);
        LOGGER.log(Level.WARNING, "The sources " + sources + " can circulate "
                + "a flow without mass through the elements " + loopElements
                + ", the temperature of such a flow can not be determined.");
    }

    /**
     * Checks whether an element is an edge of the graph that detectFlowLoops
     * searches for loops, which means that it can carry a circulating flow of
     * a heat transporting network without providing a temperature of its own.
     * <p>
     * Only elements between two nodes of the heat fluid, phased fluid or steam
     * domain are edges, because only these domains transport a temperature or
     * an energy with the flow. In the thermal domain, the temperature is the
     * effort, which the linear solvers determine for any loop, and the
     * hydraulic domain transports nothing. An element with mass is no edge, as
     * it provides the temperature of its stored mass to its outflow without
     * waiting for its inflow, so that it interrupts a loop. Origins have only
     * one node and are therefore no edges, but their node stays part of the
     * graph, because an origin only provides a temperature to the flow that
     * leaves it and can not determine the temperature of a flow that
     * circulates through its node.
     * <p>
     * LLM code generated with Claude Opus 5.5
     *
     * @param e Element of the model.
     * @return true if the element is an edge of the loop search graph.
     */
    private static boolean isMasslessFlowPath(AbstractElement e) {
        if (e.getNumberOfNodes() != 2) {
            return false;
        }
        if (e.getNode(0) == e.getNode(1)) {
            return false; // connects no two different nodes
        }
        if (e instanceof MassedElement
                || e.getElementType() == ElementType.CAPACTIANCE) {
            return false;
        }
        return isHeatTransportingNode(e.getNode(0))
                && isHeatTransportingNode(e.getNode(1));
    }

    /**
     * Checks whether the flow at a node transports a temperature or an energy
     * that the elements without mass pass on along the flow.
     * <p>
     * LLM code generated with Claude Opus 5.5
     *
     * @param node Node of the model.
     * @return true for nodes of the heat fluid, phased fluid and steam domain.
     */
    private static boolean isHeatTransportingNode(GeneralNode node) {
        PhysicalDomain domain = node.getPhysicalDomain();
        return domain == PhysicalDomain.HEATFLUID
                || domain == PhysicalDomain.PHASEDFLUID
                || domain == PhysicalDomain.STEAM;
    }

    /**
     * Returns the vertex on the other side of an edge of the loop search
     * graph. Edges between the same two vertices are excluded from the graph,
     * so both vertices of an edge are always different.
     * <p>
     * LLM code generated with Claude Opus 5.5
     *
     * @param edgeVertices Both vertices of the edge.
     * @param vertex Vertex on one side of the edge.
     * @return Vertex on the other side of the edge.
     */
    private static int getOtherVertex(int[] edgeVertices, int vertex) {
        if (edgeVertices[0] == vertex) {
            return edgeVertices[1];
        }
        return edgeVertices[0];
    }

    /**
     * Adds a subnet of the model to a solver. This will examine the network
     * beginning with one element until it hits a boundary that forces an effort
     * to the network. After the subnet is determined, it will be added to a
     * more specific solver.
     *
     * @param startElement a random element from INSIDE the subnet.
     */
    private void setupSubnetSolver(AbstractElement startElement) {
        Deque<GeneralNode> pendingNodes = new ArrayDeque<>();
        Deque<AbstractElement> pendingElements = new ArrayDeque<>();
        List<AbstractElement> foundElements = new ArrayList<>();
        List<GeneralNode> foundNodes = new ArrayList<>();
        boolean allElementsLinear = true;
        boolean closedCircuit = true;
        boolean noEnergySavingElements = true;
        int numberOfSources = 0;
        // boolean containsExpansionElement;
        boolean expansionPathFound;
        TransferSubnet ts;
        SimpleIterator si;
        SuperPosition sp;
        int nr, idx, jdx;
        int iterations = 1000;
        AbstractElement element, f, g;
        GeneralNode node, v, b, n;

        if (startElement.getNumberOfNodes() != 2) {
            throw new ModelErrorException("Expected an element with 2 nodes "
                    + "as others are excluded at this point.");
        }

        pendingElements.add(startElement);
        foundElements.add(startElement);

        while (!pendingNodes.isEmpty() || !pendingElements.isEmpty()) {
            iterations--;
            if (iterations <= 0) {
                throw new ModelErrorException("Endless iterations?");
            }
            while (!pendingElements.isEmpty()) {
                element = pendingElements.poll();
                nr = element.getNumberOfNodes();
                if (nr != 2) {
                    throw new ModelErrorException("Expected exactly 2 nodes");
                }
                // Examine nodes of that element, but do only continue to search
                // if the node is not effort entforced. Effort enforced nodes
                // represent the boundary of the transfer subnet.
                for (idx = 0; idx < nr; idx++) {
                    node = element.getNode(idx);
                    if (!foundNodes.contains(node)) { // new node found
                        foundNodes.add(node); // add it to the network
                        jdx = modelNodes.indexOf(node);
                        if (jdx <= -1) {
                            // modelNodes must contain all nodes, otherwise wtf
                            throw new ModelErrorException("Found a node that "
                                    + "was not found in first search.");
                        }
                        if (hasForcedEffort[jdx]) {
                            // hit a boundary - add the effort enforcing element
                            // which is already known in an array we filled 
                            // before. Those are origins or capacitance 
                            // boundaries. Add the element that is responsible
                            // for enforcing the effort manually and do not 
                            // perform any further search on it.
                            if (!foundElements.contains(modelElements.get(
                                    forcingElementForNode[jdx]))) {
                                // it is possible to have 2 nodes on one
                                // of those forcer elements, so it might be
                                // already there. therefore !contains.
                                foundElements.add(modelElements.get(
                                        forcingElementForNode[jdx]));
                            }
                        } else {
                            // nodes without forced efforts are inside the 
                            // subnet and connect subnet elements, perform 
                            // further seach on those.
                            pendingNodes.add(node);
                        }
                    }
                }
            }
            while (!pendingNodes.isEmpty()) {
                // the nodes part is easy as this contains only nodes which
                // are inside the transfer subnet.
                node = pendingNodes.poll();
                nr = node.getNumberOfElements();
                jdx = modelNodes.indexOf(node);
                if (hasForcedEffort[jdx]) {
                    throw new ModelErrorException("No forced effort expected "
                            + "in this part of the search.");
                }
                for (idx = 0; idx < nr; idx++) {
                    element = node.getElement(idx);
                    if (!foundElements.contains(element)) {
                        // new element found, add it to the search list. There
                        // is no consideration of connected networks here as
                        // this only sets up a transfer subnet.
                        pendingElements.add(element);
                        foundElements.add(element);
                    }
                }
            }
        } // end of outer while
        // Examine all elements which were identified as this one subnet.
        for (AbstractElement e : foundElements) {
            if (!e.isLinear()) {
                allElementsLinear = false;
            }
            // Determine if this is a closed circuit without energy saving
            // elements. Such can be solved directly with a SuperPosition 
            // solver without the need of the TransferSubnet solver.
            if (e.getElementType() == ElementType.ENFORCER
                    || e instanceof SelfCapacitance
                    || e instanceof OpenOrigin
                    || e instanceof SteamIsobaricIsochoricEvaporator
                    || e instanceof PhasedExpandingThermalExchanger) {
                closedCircuit = false;
            }
            if (e.getElementType() == ElementType.CAPACTIANCE
                    || e.getElementType() == ElementType.INDUCTANCE) {
                noEnergySavingElements = false;
            }

            if (e.getElementType() == ElementType.FLOWSOURCE
                    || e.getElementType() == ElementType.EFFORTSOURCE) {
                numberOfSources++;
                // Todo: If there's only one source, use RecursiveSimplifier.
            }
        }
        if (allElementsLinear && !closedCircuit) {
            // add all to the subnet solver
            ts = new TransferSubnet();
            for (GeneralNode fn : foundNodes) {
                ts.registerNode(fn);
            }
            for (AbstractElement e : foundElements) {
                ts.registerElement(e);
                // Some elements (currently there is only one tb) might do an
                // expansion themselves. this might be replaced in future models
                // by some kinda containers but for now i dont have anything
                // better than this.
                //if (e instanceof SteamFixedVolumeThermalExchanger) {
                //    containsExpansionElement = true;
                //}
                // -> This part is unnecessary as we need to search through 
                // those items anyway in next step.
            }
            ts.setupTransferSubnet();
            subnets.add(ts);
            // make that expansion thingy workaround to not set flow by the
            // solution of the subnet. There has to be a single path between an 
            // expansion element and the next capacitance.
            // <editor-fold defaultstate="collapsed" desc="Exp. path tweak"> 
            for (AbstractElement e : foundElements) {
                if (e instanceof SteamIsobaricIsochoricEvaporator
                        || e instanceof PhasedExpandingThermalExchanger) {
                    ts.setNoFlowTransfer(e);
                    expansionPathFound = false;
                    for (idx = 0; idx < 2; idx++) { // go in both directions.
                        v = e.getNode(idx);
                        f = e;
                        // Start with this situation and expect at while start:
                        //      f   v
                        //  o--XXX--o
                        while (true) {
                            try {
                                g = v.getOnlyOtherElement(f);
                            } catch (NoFlowThroughException ex) {
                                break;
                            }
                            //      f   v   g
                            //  o--XXX--o--XXX--
                            // Found the capacitance at the end:
                            if (g.getElementType() == ElementType.CAPACTIANCE) {
                                // Go back to e and set all elements to no-
                                // flow-transfer
                                try {
                                    v = f.getOnlyOtherNode(v);
                                } catch (NoFlowThroughException ex) {
                                    // This is absolutely unexpected here but 
                                    // lets throw an exception, you never know.
                                    throw new ModelErrorException(
                                            "Unexpected no-non-flow while "
                                            + "going back, wtf?");
                                }
                                //  v   f       
                                //  o--XXX--o--XXX--
                                while (true) {
                                    ts.setNoFlowTransfer(f);
                                    if (f == e) {
                                        // back at the start element, thats it.
                                        break;
                                    }
                                    try {
                                        g = v.getOnlyOtherElement(f);
                                        //   g   v   f
                                        //  XXX--o--XXX--o--XXX--
                                    } catch (NoFlowThroughException ex) {
                                        // Same here, must be possible to go 
                                        // back without issues!
                                        throw new ModelErrorException(
                                                "Unexpected no-non-flow while "
                                                + "going back, wtf?");
                                    }
                                    try {
                                        v = g.getOnlyOtherNode(v);
                                    } catch (NoFlowThroughException ex) {
                                        throw new ModelErrorException(
                                                "Unexpected no-non-flow while "
                                                + "going back, wtf?");
                                    }
                                    //  v   g       f
                                    //  o--XXX--o--XXX--o--XXX--
                                    f = g;
                                    //  v   f        
                                    //  o--XXX--o--XXX--o--XXX--
                                }
                                expansionPathFound = true;
                                break;
                            }
                            try {
                                // Continue towards next element
                                v = g.getOnlyOtherNode(v);
                            } catch (NoFlowThroughException ex) {
                                break;
                            }
                            //      f       g   v
                            //  o--XXX--o--XXX--o
                            f = g;
                            //              f   v
                            //  o--XXX--o--XXX--o
                        }
                        if (expansionPathFound) {
                            break; // no need to check second direction.
                        }
                    } // end of for loop for both nodes of element
                    if (!expansionPathFound) {
                        throw new ModelErrorException("An expanding element "
                                + "is part of the network but there is no "
                                + "straight path found towards a Capacitance.");
                    }
                }
            }
            // </editor-fold>

        } else if (allElementsLinear && closedCircuit
                && noEnergySavingElements) {
            // Networks that can be solved by superposition solver will be added
            // to that solver type directly without the use of any transfer type
            // layer.
            sp = new SuperPosition();
            for (GeneralNode fn : foundNodes) {
                sp.registerNode(fn);
            }
            for (AbstractElement e : foundElements) {
                sp.registerElement(e);
            }
            sp.superPositionSetup();
            superPosNets.add(sp);
        } else {
            // add all to the subnet solver
            si = new SimpleIterator();
            for (AbstractElement e : foundElements) {
                si.addElement(e);
            }
            nonLinearNets.add(si);
        }
    }

    public void prepareCalculation() {
        unsolvedElements.clear();

        lastIterator.prepareCalculation();
        for (AbstractElement e : selfSolvingDissipatorElements) {
            e.prepareCalculation();
        }
        for (TransferSubnet ts : subnets) {
            ts.prepareCalculation();
        }
        for (SuperPosition sp : superPosNets) {
            sp.prepareCalculation();
        }
        for (SimpleIterator si : nonLinearNets) {
            si.prepareCalculation();
        }
    }

    public boolean doCalculation() {
        // Hard-assign all flows to 0.0 on elements which are of OPEN type. The
        // element type was set during the preparation, so this is known before
        // any solver runs and no solver can replace the exact 0.0 by a
        // numerical result, as the first value set on a node is kept.
        for (FlowThrough ft : flowThroughElements) {
            if (ft.getElementType() == ElementType.OPEN) {
                ft.setFlow(0.0, true);
            }
        }

        // Resolve all forced efforts first. Origins and self capacitances push
        // their effort onto the boundary nodes, so every node shared between
        // independent sub networks already carries its effort before parallel
        // solving begins. The sub networks then only read those efforts and
        // contribute flows, which confines the concurrent work to flow values
        // and means a boundary node never resolves a flow into a neighbouring
        // sub network (the last flow on it is derived after all sub networks
        // are solved).
        for (AbstractElement e : effortForcingElements) {
            e.doCalculation();
        }
        if (threadPool != null && heavyTasks != null
                && !heavyTasks.isEmpty()) {
            // Submit the heavy work (complex subnets + standalone super
            // positions) to the pool and immediately solve all the cheap
            // networks in this thread, so the light series work overlaps with
            // the heavy parallel work for free. The futures are always joined
            // (even on error) so no task leaks into the next cycle.
            List<Future<Void>> heavyFutures
                    = new ArrayList<>(heavyTasks.size());
            for (Callable<Void> task : heavyTasks) {
                heavyFutures.add(threadPool.submit(task));
            }
            try {
                solveLightNetworks();
            } finally {
                awaitAll(heavyFutures);
            }
        } else {
            // Fully sequential: heavy work first, then all light networks.
            for (TransferSubnet ts : heavySubnets) {
                ts.doCalculation();
            }
            for (SuperPosition sp : superPosNets) {
                sp.doCalculation();
            }
            solveLightNetworks();
        }
        // All sub networks have provided their flows to the boundary nodes, so
        // the only unknown flow on them belongs to the forcing element.
        for (GeneralNode n : forcedEffortNodes) {
            n.solveLastFlow();
        }
        // Dead-End-Nodes may not have a solution as there is nothing so far
        // that would provide a solution at all, they might not even be 
        // found and assigned to one of the solvers. Provide solutions for such
        // dead end nodes here and set flow to the attached element to 0.0 
        // manually. This can happen if a reservoir assembly is attached but
        // nothing is connected to the primary inlet. The set of dead-end nodes
        // is structural and pre-computed once, so this no longer scans every
        // node of the model on every cycle.
        GeneralNode otherNode;
        for (GeneralNode n : deadEndNodes) {
            if (n.getNumberOfElements() == 1) {
                n.setFlow(0.0, n.getElement(0), true);
            }
            if (!n.effortUpdated()) {
                if (n.getNumberOfElements() == 0) {
                    n.setEffort(0.0); // at least priovide some sort of solution
                    continue; // what is this even, only corrupt things here
                }
                try {
                    otherNode = n.getElement(0).getOnlyOtherNode(n);
                } catch (NoFlowThroughException ex) {
                    otherNode = null;
                }
                if (otherNode != null) { // copy value from this node here.
                    if (otherNode.effortUpdated()) { // but only if possible.
                        n.setEffort(otherNode.getEffort());
                    }
                }
            }
        }
        lastIterator.doCalculation();
        
        // At this point, eveything must be solved. Check and report unsolved
        // elements.
        for (GeneralNode n : modelNodes) {
            if (!n.allFlowsUpdated()) {
                LOGGER.log(Level.WARNING,
                        "Missing flow on node " + n.toString());
            }
        }
        
        for (AbstractElement e : modelElements) {
            if (!e.isCalculationFinished()) {
                LOGGER.log(Level.WARNING,
                        "No full solution for element " + e.toString());
            }
        }
        return true;
    }

    /**
     * Generates a List which holds all initial conditions for all elements that
     * do have such conditions and are known to this solver.
     *
     * @return List of AbstractIC elements.
     */
    public List<AbstractIC> getCurrentNetworkCondition() {
        List<AbstractIC> icList = new ArrayList<>();
        for (AbstractElement e : modelElements) {
            if (e instanceof InitialConditions) {
                AbstractIC ic
                        = ((InitialConditions) e).getState();
                if (ic != null) {
                    icList.add(ic);
                }
            }
        }
        return icList;
    }

    /**
     * Sets an initial condition as the new current state of the network. The
     * provided List of ICs must match to what the solver has, its intended to
     * generate the IC list using getCurrentNetworkCondition method.
     *
     * @param states List of AbstractIC elements.
     */
    public void setNetworkInitialCondition(List<AbstractIC> states) {
        for (AbstractIC ic : states) {
            for (AbstractElement e : modelElements) {
                if (e instanceof InitialConditions
                        && e.toString().equals(ic.getElementName())) {
                    ((InitialConditions) e).setInitialCondition(ic);
                    break;
                }
            }
        }
    }
}
