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

import java.util.Arrays;
import java.util.List;
import javafx.scene.control.MenuItem;
import org.junit.After;
import org.junit.Test;
import org.netbeans.api.nbfx.nodes.ExplorerContext;
import org.netbeans.api.nbfx.nodes.NodeModel;
import org.openide.util.test.MockLookup;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;

/** Public NodeView/factory/context-menu contract. */
public class NodeViewContractTest {

    @After
    public void resetLookup() {
        MockLookup.setInstances();
    }

    @Test
    public void kindsCoverTreeListTreeTableTable() {
        assertEquals(List.of("TREE", "LIST", "TREE_TABLE", "TABLE"),
                Arrays.stream(NodeView.Kind.values()).map(Enum::name).toList());
    }

    @Test
    public void contextMenuBuilderIsAToolkitFacingFunctionalContract() {
        MenuItem item = new MenuItem("Open");
        NodeContextMenuBuilder builder = context -> List.of(item);
        assertEquals(List.of(item), builder.itemsFor(ExplorerContext.empty()));
    }

    @Test
    public void factoryIsDiscoveredAsAPlatformService() {
        assertThrows(IllegalStateException.class, NodeViewFactory::defaultFactory);
        NodeView view = new NodeView() {
            @Override
            public javafx.scene.Node node() {
                return null;
            }

            @Override
            public void setRoot(NodeModel root) {
            }

            @Override
            public ExplorerContext selection() {
                return ExplorerContext.empty();
            }

            @Override
            public void setContextMenuBuilder(NodeContextMenuBuilder builder) {
            }
        };
        assertEquals(view.selection(), view.selectionProperty().get());
        view.setActivationHandler(node -> { });
        view.dispose();
        NodeViewFactory factory = kind -> view;
        MockLookup.setInstances(factory);
        assertSame(factory, NodeViewFactory.defaultFactory());
        assertSame(view, NodeViewFactory.defaultFactory().create(NodeView.Kind.TREE));
    }
}
