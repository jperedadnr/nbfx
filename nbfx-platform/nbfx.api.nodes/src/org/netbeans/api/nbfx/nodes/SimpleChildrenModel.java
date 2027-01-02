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

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * A simple in-memory {@link ChildrenModel}: immutable snapshots, a mutable child list and
 * listeners notified after a change. Calls are thread-safe for the snapshot; listeners run on
 * the thread calling {@link #setChildren(List)}. A failing listener is logged and does not stop
 * the remaining listeners. Useful for headless models and tests.
 *
 * @since 1.1
 */
public final class SimpleChildrenModel implements ChildrenModel {

    private static final Logger LOG = Logger.getLogger(SimpleChildrenModel.class.getName());
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private volatile List<NodeModel> children;

    /** Creates an empty simple child model. */
    public SimpleChildrenModel() {
        this(List.of());
    }

    /** Creates a child model with {@code children} as its initial snapshot. */
    public SimpleChildrenModel(List<NodeModel> children) {
        this.children = copy(children);
    }

    @Override
    public List<NodeModel> children() {
        return children;
    }

    /**
     * Replaces the children and notifies listeners when the list changed. The input is copied and
     * must contain no {@code null} nodes and no duplicate child ids; a duplicate fails before the
     * snapshot changes.
     *
     * @param children the new children in display order
     */
    public void setChildren(List<NodeModel> children) {
        List<NodeModel> next = copy(children);
        synchronized (this) {
            if (this.children.equals(next)) {
                return;
            }
            this.children = next;
        }
        for (Runnable listener : listeners) {
            try {
                listener.run();
            } catch (RuntimeException ex) {
                LOG.log(Level.WARNING, "Explorer children listener failed", ex);
            }
        }
    }

    @Override
    public void addChangeListener(Runnable listener) {
        listeners.add(Objects.requireNonNull(listener, "listener"));
    }

    @Override
    public void removeChangeListener(Runnable listener) {
        listeners.remove(Objects.requireNonNull(listener, "listener"));
    }

    private static List<NodeModel> copy(List<NodeModel> children) {
        Objects.requireNonNull(children, "children");
        List<NodeModel> copy = new ArrayList<>(children.size());
        Set<String> ids = new HashSet<>();
        for (NodeModel child : children) {
            NodeModel node = Objects.requireNonNull(child, "child");
            String id = Objects.requireNonNull(node.id(), "child id");
            if (!ids.add(id)) {
                throw new IllegalArgumentException("duplicate child id: " + id);
            }
            copy.add(node);
        }
        return List.copyOf(copy);
    }
}
