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
package org.netbeans.api.nbfx.views;

import java.util.function.Consumer;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.scene.Node;
import org.netbeans.api.nbfx.nodes.ExplorerContext;
import org.netbeans.api.nbfx.nodes.NodeModel;

/**
 * A JavaFX explorer view over the toolkit-free {@link NodeModel} tree: tree, list, tree-table or
 * table. The view owns its control node, selection snapshot and child-model subscriptions.
 * Mutating methods and selection reads run on the JavaFX Application Thread.
 *
 * @since 1.14
 */
public interface NodeView {

    /** The built-in explorer layouts. */
    enum Kind {
        /** Hierarchical tree with one display column. */
        TREE,
        /** Flat list of the root's children. */
        LIST,
        /** Hierarchical table with one display column. */
        TREE_TABLE,
        /** Flat table of the root's children with one display column. */
        TABLE
    }

    /** The JavaFX control root of this view. */
    Node node();

    /**
     * Shows {@code root} and its descendants; {@code null} clears the view. Tree kinds show the
     * root row, list/table kinds show the root's children. Replaces any previous root and its
     * child-model subscriptions.
     *
     * @param root the new root, or {@code null}
     */
    void setRoot(NodeModel root);

    /** The current selection and focus snapshot; never {@code null}. */
    ExplorerContext selection();

    /**
     * An observable view of {@link #selection()}, updated on the JavaFX Application Thread whenever
     * the selected nodes or focus owner change. The default returns a constant snapshot property;
     * live implementations should override it.
     *
     * @return the selection property, never {@code null}
     * @since 1.15
     */
    default ReadOnlyObjectProperty<ExplorerContext> selectionProperty() {
        return new ReadOnlyObjectWrapper<>(null, "selection", selection()).getReadOnlyProperty();
    }

    /**
     * Installs a callback invoked when the user activates a node (Enter or double-click); {@code
     * null} removes it. The default implementation does nothing.
     *
     * @param handler the activation handler, or {@code null}
     * @since 1.15
     */
    default void setActivationHandler(Consumer<NodeModel> handler) {
    }

    /**
     * Installs the context-menu builder invoked on the JavaFX thread when the menu opens with the
     * current selection; {@code null} removes the builder. The builder returns fresh menu items
     * each time and may return an empty list.
     */
    void setContextMenuBuilder(NodeContextMenuBuilder builder);

    /**
     * Releases child-model and metadata listeners, clears the root/items, menu state and selection;
     * idempotent. After disposal, later model notifications cannot re-subscribe the view.
     */
    default void dispose() {
    }
}
