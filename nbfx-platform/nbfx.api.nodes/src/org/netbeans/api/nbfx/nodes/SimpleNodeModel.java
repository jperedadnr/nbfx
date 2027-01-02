/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */
package org.netbeans.api.nbfx.nodes;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.netbeans.api.nbfx.resources.ResourceRef;
import org.openide.util.Lookup;

/**
 * A simple {@link NodeModel} holding an immutable id, child model and lookup, plus mutable
 * display name and icon with change listeners. Convenience for headless models and tests; products
 * may implement {@link NodeModel} directly when nodes need custom behavior. Calls are thread-safe;
 * listeners run on the thread changing the metadata and a failing listener is logged without
 * stopping the others.
 *
 * @since 1.1
 */
public final class SimpleNodeModel implements NodeModel {

    private static final Logger LOG = Logger.getLogger(SimpleNodeModel.class.getName());
    private final String id;
    private volatile String displayName;
    private volatile ResourceRef icon;
    private volatile ChildrenModel children;
    private final ChildFactory childFactory;
    private final Object childLock = new Object();
    private final Lookup lookup;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();

    /**
     * Creates a leaf node with an empty lookup and no icon or children.
     *
     * @param id stable non-blank node id
     * @param displayName non-blank user-visible name
     * @throws NullPointerException when {@code id} or {@code displayName} is {@code null}
     * @throws IllegalArgumentException when {@code id} or {@code displayName} is blank
     */
    public SimpleNodeModel(String id, String displayName) {
        this(id, displayName, null, ChildrenModel.empty(), Lookup.EMPTY);
    }

    /**
     * Creates a node with explicit metadata. A {@code null} children model means
     * {@link ChildrenModel#empty()}, and a {@code null} lookup means {@link Lookup#EMPTY}. The
     * icon is optional.
     *
     * @param id stable non-blank node id
     * @param displayName non-blank user-visible name
     * @param icon optional resource icon
     * @param children child model, or {@code null} for empty children
     * @param lookup typed node lookup, or {@code null} for an empty lookup
     * @throws NullPointerException when {@code id} or {@code displayName} is {@code null}
     * @throws IllegalArgumentException when {@code id} or {@code displayName} is blank
     */
    public SimpleNodeModel(String id, String displayName, ResourceRef icon,
            ChildrenModel children, Lookup lookup) {
        this(id, displayName, icon,
                children == null ? ChildrenModel.empty() : children, lookup, null);
    }

    private SimpleNodeModel(String id, String displayName, ResourceRef icon,
            ChildrenModel children, Lookup lookup, ChildFactory childFactory) {
        id = Objects.requireNonNull(id, "id");
        if (id.isBlank()) {
            throw new IllegalArgumentException("id must not be blank");
        }
        displayName = validDisplayName(displayName);
        this.id = id;
        this.displayName = displayName;
        this.icon = icon;
        this.children = children;
        this.childFactory = childFactory;
        this.lookup = lookup == null ? Lookup.EMPTY : lookup;
    }

    /**
     * Creates a node whose child model is realized lazily by {@code factory} on the first call to
     * {@link #children()}. The factory result is cached; a null result is rejected. Factories may
     * be called for nodes whose row is presented to decide whether they have children, so they
     * should return a cheap snapshot promptly.
     *
     * @param id stable non-blank node id
     * @param displayName non-blank user-visible name
     * @param icon optional resource icon
     * @param factory creates the child model for this node, never {@code null}
     * @param lookup typed node lookup, or {@code null} for an empty lookup
     * @return a node backed by the factory
     * @since 1.2
     */
    public static SimpleNodeModel withFactory(String id, String displayName, ResourceRef icon,
            ChildFactory factory, Lookup lookup) {
        Objects.requireNonNull(factory, "factory");
        return new SimpleNodeModel(id, displayName, icon, null, lookup, factory);
    }

    private static String validDisplayName(String displayName) {
        displayName = Objects.requireNonNull(displayName, "displayName");
        if (displayName.isBlank()) {
            throw new IllegalArgumentException("displayName must not be blank");
        }
        return displayName;
    }

    @Override
    public String id() {
        return id;
    }

    @Override
    public String displayName() {
        return displayName;
    }

    @Override
    public ResourceRef icon() {
        return icon;
    }

    @Override
    public ChildrenModel children() {
        ChildrenModel current = children;
        if (current != null) {
            return current;
        }
        synchronized (childLock) {
            current = children;
            if (current == null) {
                current = childFactory.create(this);
                if (current == null) {
                    throw new IllegalStateException("ChildFactory returned null for node " + id);
                }
                children = current;
            }
            return current;
        }
    }

    @Override
    public Lookup getLookup() {
        return lookup;
    }

    /**
     * Changes the display name and notifies listeners when it differs from the current value.
     *
     * @param displayName non-blank user-visible name
     * @throws NullPointerException when {@code displayName} is {@code null}
     * @throws IllegalArgumentException when {@code displayName} is blank
     * @since 1.2
     */
    public void setDisplayName(String displayName) {
        String next = validDisplayName(displayName);
        synchronized (this) {
            if (next.equals(this.displayName)) {
                return;
            }
            this.displayName = next;
        }
        fireChanged();
    }

    /**
     * Changes the optional icon and notifies listeners when it differs from the current value.
     *
     * @param icon the new icon, or {@code null} for none
     * @since 1.2
     */
    public void setIcon(ResourceRef icon) {
        synchronized (this) {
            if (Objects.equals(icon, this.icon)) {
                return;
            }
            this.icon = icon;
        }
        fireChanged();
    }

    @Override
    public void addChangeListener(Runnable listener) {
        listeners.add(Objects.requireNonNull(listener, "listener"));
    }

    @Override
    public void removeChangeListener(Runnable listener) {
        listeners.remove(Objects.requireNonNull(listener, "listener"));
    }

    private void fireChanged() {
        for (Runnable listener : listeners) {
            try {
                listener.run();
            } catch (RuntimeException ex) {
                LOG.log(Level.WARNING, "Node metadata listener failed for " + id, ex);
            }
        }
    }
}
