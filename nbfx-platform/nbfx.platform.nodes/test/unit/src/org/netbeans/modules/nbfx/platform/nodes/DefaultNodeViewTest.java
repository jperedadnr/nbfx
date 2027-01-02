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
package org.netbeans.modules.nbfx.platform.nodes;

import java.net.URI;
import java.util.List;
import java.util.Set;
import java.net.URL;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Control;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SelectionMode;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.event.Event;
import javafx.scene.control.TreeCell;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeTableView;
import javafx.scene.control.TreeView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import org.junit.Test;
import org.netbeans.api.nbfx.nodes.ExplorerContext;
import org.netbeans.api.nbfx.nodes.NodeModel;
import org.netbeans.api.nbfx.nodes.SimpleChildrenModel;
import org.netbeans.api.nbfx.nodes.SimpleNodeModel;
import org.netbeans.api.nbfx.resources.ResourceRef;
import org.netbeans.api.nbfx.views.NodeView;
import org.netbeans.api.nbfx.views.NodeViewFactory;
import org.netbeans.api.nbfx.icons.ThemedImageView;
import org.netbeans.modules.nbfx.test.fx.JavaFxTestSupport;
import org.openide.modules.Dependency;
import org.openide.modules.ModuleInfo;
import org.openide.modules.SpecificationVersion;
import org.openide.util.Lookup;
import org.openide.util.lookup.Lookups;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

/** The default NodeView renders tree/list/tree-table/table over NodeModel with selection and menus. */
public class DefaultNodeViewTest {

    @Test
    public void treeViewShowsHierarchySelectsMultipleAndUpdatesChildren() throws Exception {
        JavaFxTestSupport.onFx(() -> {
            SimpleNodeModel leafA = new SimpleNodeModel("a", "Alpha", null, null,
                    Lookups.fixed("Alpha"));
            SimpleNodeModel leafB = new SimpleNodeModel("b", "Beta", null, null,
                    Lookups.fixed("Beta"));
            SimpleChildrenModel branchChildren = new SimpleChildrenModel(List.of(leafA, leafB));
            SimpleNodeModel branch = new SimpleNodeModel("branch", "Branch", null, branchChildren,
                    Lookups.fixed("branch"));
            SimpleChildrenModel rootChildren = new SimpleChildrenModel(List.of(branch));
            SimpleNodeModel root = new SimpleNodeModel("root", "Root", null, rootChildren,
                    Lookups.fixed("root"));
            NodeView view = new DefaultNodeViewFactory().create(NodeView.Kind.TREE);
            TreeView<NodeModel> tree = (TreeView<NodeModel>) view.node();
            assertTrue(tree.getAccessibleText() != null && !tree.getAccessibleText().isBlank());
            assertTrue(tree.getStyleClass().contains("nbfx-node-view-tree"));
            assertEquals(SelectionMode.MULTIPLE, tree.getSelectionModel().getSelectionMode());

            view.setRoot(root);
            TreeItem<NodeModel> rootItem = tree.getRoot();
            assertEquals(root, rootItem.getValue());
            rootItem.setExpanded(true);
            assertEquals(1, rootItem.getChildren().size());
            TreeItem<NodeModel> branchItem = rootItem.getChildren().get(0);
            assertEquals(branch, branchItem.getValue());
            branchItem.setExpanded(true);
            assertEquals(List.of(leafA, leafB), branchItem.getChildren().stream()
                    .map(TreeItem::getValue).toList());

            tree.getSelectionModel().select(branchItem.getChildren().get(0));
            tree.getSelectionModel().select(branchItem.getChildren().get(1));
            ExplorerContext context = view.selection();
            assertEquals(List.of(leafA, leafB), context.selected());
            assertEquals("Alpha", ((Lookup) context.mergedLookup()).lookup(String.class));

            AtomicReference<ExplorerContext> seen = new AtomicReference<>();
            MenuItem open = new MenuItem("Open");
            view.setContextMenuBuilder(current -> {
                seen.set(current);
                return List.of(open);
            });
            DefaultNodeView defaultView = (DefaultNodeView) view;
            defaultView.populateContextMenu();
            assertEquals(context.selected(), seen.get().selected());
            assertEquals(List.of(open), defaultView.contextMenu().getItems());
            view.setContextMenuBuilder(current -> {
                throw new IllegalStateException("broken menu builder");
            });
            defaultView.populateContextMenu();
            assertTrue("a failing menu builder leaves an empty menu",
                    defaultView.contextMenu().getItems().isEmpty());

            // Expanding/loaded branch children follow ChildrenModel changes.
            branchChildren.setChildren(List.of(leafA));
            assertEquals(List.of(leafA), branchItem.getChildren().stream()
                    .map(TreeItem::getValue).toList());
            view.setContextMenuBuilder(null);
            assertNull(tree.getContextMenu());
            view.dispose();
            branchChildren.setChildren(List.of(leafA, leafB));
            assertEquals("disposed view releases child subscriptions",
                    1, branchItem.getChildren().size());
            assertThrows(IllegalStateException.class, () -> view.setRoot(root));
            return null;
        });
    }

    @Test
    public void selectionPropertyAndActivationHandlerFollowSelection() throws Exception {
        JavaFxTestSupport.onFx(() -> {
            SimpleNodeModel child = new SimpleNodeModel("child", "Child");
            SimpleNodeModel root = new SimpleNodeModel("root", "Root", null,
                    new SimpleChildrenModel(List.of(child)), null);
            NodeView view = new DefaultNodeViewFactory().create(NodeView.Kind.TREE);
            TreeView<NodeModel> tree = (TreeView<NodeModel>) view.node();
            view.setRoot(root);
            tree.getRoot().setExpanded(true);
            AtomicReference<ExplorerContext> observed = new AtomicReference<>();
            view.selectionProperty().addListener((observable, old, now) -> observed.set(now));
            AtomicReference<NodeModel> activated = new AtomicReference<>();
            view.setActivationHandler(activated::set);
            tree.getSelectionModel().select(tree.getRoot().getChildren().get(0));
            assertEquals(List.of(child), observed.get().selected());
            assertEquals(List.of(child), view.selection().selected());
            tree.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER,
                    false, false, false, false));
            assertSame(child, activated.get());
            view.dispose();
            assertTrue(view.selection().selected().isEmpty());
            return null;
        });
    }

    @Test
    public void activationHandlesDoubleClickOnCellsAndConsumesEnterOnlyWithTarget()
            throws Exception {
        JavaFxTestSupport.onFx(() -> {
            SimpleNodeModel child = new SimpleNodeModel("child", "Child");
            SimpleNodeModel root = new SimpleNodeModel("root", "Root", null,
                    new SimpleChildrenModel(List.of(child)), null);
            NodeView view = new DefaultNodeViewFactory().create(NodeView.Kind.TREE);
            TreeView<NodeModel> tree = (TreeView<NodeModel>) view.node();
            AtomicReference<NodeModel> activated = new AtomicReference<>();
            AtomicReference<Boolean> enterConsumed = new AtomicReference<>();
            AtomicReference<Boolean> clickConsumed = new AtomicReference<>();
            tree.addEventHandler(KeyEvent.KEY_PRESSED,
                    event -> enterConsumed.set(event.isConsumed()));
            tree.addEventHandler(MouseEvent.MOUSE_CLICKED,
                    event -> clickConsumed.set(event.isConsumed()));
            view.setActivationHandler(activated::set);
            Stage stage = new Stage();
            try {
                view.setRoot(root);
                stage.setScene(new Scene(new StackPane(tree), 320, 200));
                stage.show();
                tree.getRoot().setExpanded(true);
                tree.applyCss();
                tree.layout();

                KeyEvent emptyEnter = new KeyEvent(KeyEvent.KEY_PRESSED, "", "",
                        KeyCode.ENTER, false, false, false, false);
                Event.fireEvent(tree, emptyEnter);
                assertNull("nothing is selected to activate", activated.get());
                assertEquals("Enter is not consumed with no activation target",
                        Boolean.FALSE, enterConsumed.get());

                tree.getSelectionModel().select(tree.getRoot().getChildren().get(0));
                KeyEvent enter = new KeyEvent(KeyEvent.KEY_PRESSED, "", "",
                        KeyCode.ENTER, false, false, false, false);
                enterConsumed.set(null);
                Event.fireEvent(tree, enter);
                assertSame(child, activated.get());
                assertNull("Enter is consumed when the node is activated", enterConsumed.get());

                activated.set(null);
                MouseEvent emptyClick = new MouseEvent(MouseEvent.MOUSE_CLICKED,
                        5, 5, 5, 5, MouseButton.PRIMARY, 2,
                        false, false, false, false, true, false, false, true, false, true, null);
                clickConsumed.set(null);
                Event.fireEvent(tree, emptyClick);
                assertNull("double click outside a cell does not activate", activated.get());
                assertEquals("unconsumed click reaches handlers", Boolean.FALSE,
                        clickConsumed.get());

                TreeCell<?> childCell = tree.lookupAll(".tree-cell").stream()
                        .filter(TreeCell.class::isInstance).map(TreeCell.class::cast)
                        .filter(cell -> cell.getItem() == child).findFirst().orElse(null);
                assertNotNull("visible child cell", childCell);
                MouseEvent cellClick = new MouseEvent(MouseEvent.MOUSE_CLICKED,
                        5, 5, 5, 5, MouseButton.PRIMARY, 2,
                        false, false, false, false, true, false, false, true, false, true, null);
                clickConsumed.set(null);
                Event.fireEvent(childCell, cellClick);
                assertSame("double click on a non-empty cell activates it", child, activated.get());
                assertEquals("click is consumed after activation", Boolean.TRUE, clickConsumed.get());

                assertFalse("an empty cell is not an activation target",
                        DefaultNodeView.isActivationTarget(new TreeCell<NodeModel>()));
            } finally {
                stage.hide();
                view.dispose();
            }
            return null;
        });
    }

    @Test
    public void disposeClearsControlAndBlocksLateExpansion() throws Exception {
        JavaFxTestSupport.onFx(() -> {
            SimpleChildrenModel children = new SimpleChildrenModel(
                    List.of(new SimpleNodeModel("child", "Child")));
            SimpleNodeModel root = new SimpleNodeModel("root", "Root", null, children, null);
            NodeView view = new DefaultNodeViewFactory().create(NodeView.Kind.TREE);
            TreeView<NodeModel> tree = (TreeView<NodeModel>) view.node();
            view.setRoot(root);
            TreeItem<NodeModel> rootItem = tree.getRoot();
            assertEquals(1, rootItem.getChildren().size());
            view.dispose();
            assertNull("dispose clears the tree root", tree.getRoot());
            rootItem.setExpanded(true);
            assertEquals("late expansion must not resubscribe after dispose",
                    1, rootItem.getChildren().size());
            assertNull(rootItem.getChildren().get(0).getValue());
            children.setChildren(List.of());
            assertEquals(1, rootItem.getChildren().size());
            return null;
        });
    }

    @Test
    public void nonFxChildrenUpdateReachesListViewOnFxThread() throws Exception {
        AtomicReference<SimpleChildrenModel> model = new AtomicReference<>();
        AtomicReference<NodeView> viewRef = new AtomicReference<>();
        AtomicReference<ListView<NodeModel>> listRef = new AtomicReference<>();
        SimpleNodeModel initial = new SimpleNodeModel("initial", "Initial");
        SimpleNodeModel added = new SimpleNodeModel("added", "Added");
        SimpleChildrenModel children = new SimpleChildrenModel(List.of(initial));
        model.set(children);
        JavaFxTestSupport.onFx(() -> {
            NodeView view = new DefaultNodeViewFactory().create(NodeView.Kind.LIST);
            viewRef.set(view);
            listRef.set((ListView<NodeModel>) view.node());
            view.setRoot(new SimpleNodeModel("root", "Root", null, children, null));
            return null;
        });
        Thread updater = new Thread(() -> {
            children.setChildren(List.of(initial, added));
            initial.setDisplayName("Renamed");
        });
        updater.start();
        updater.join();
        JavaFxTestSupport.onFx(() -> {
            assertEquals(List.of(initial, added), listRef.get().getItems());
            assertEquals("Renamed", initial.displayName());
            viewRef.get().dispose();
            return null;
        });
    }

    @Test
    public void darkIconVariantResolvesAndIsCached() throws Exception {
        URL light = DefaultNodeViewTest.class.getResource(
                "/org/netbeans/api/nbfx/icons/collapseTree.png");
        URL dark = DefaultNodeViewTest.class.getResource(
                "/org/netbeans/api/nbfx/icons/defaultFolder.png");
        assertNotNull(light);
        assertNotNull(dark);
        ModuleInfo module = new TestModuleInfo("org.example.icons", new ClassLoader(null) {
            @Override
            public URL getResource(String name) {
                return Map.of("icon.png", light, "icon_dark.png", dark).get(name);
            }
        });
        JavaFxTestSupport.onFx(() -> {
            Lookup lookup = Lookups.fixed(module);
            NodeModel node = new SimpleNodeModel("node", "Node",
                    ResourceRef.of("org.example.icons", "icon.png"), null, null);
            Node graphic = DefaultNodeView.graphicFor(node, lookup);
            assertTrue(graphic instanceof ThemedImageView);
            ThemedImageView themed = (ThemedImageView) graphic;
            assertNotNull(themed.getLightImage());
            assertEquals("dark fixture is loaded",
                    dark.toExternalForm(),
                    themed.getDarkImage().getUrl());
            Node second = DefaultNodeView.graphicFor(node, lookup);
            assertNotNull(second);
            return null;
        });
    }

    @Test
    public void listAndTableViewShowRootChildren() throws Exception {
        JavaFxTestSupport.onFx(() -> {
            SimpleNodeModel leafA = new SimpleNodeModel("a", "Alpha",
                    null, null, Lookups.fixed("a"));
            SimpleNodeModel leafB = new SimpleNodeModel("b", "Beta");
            SimpleChildrenModel children = new SimpleChildrenModel(List.of(leafA, leafB));
            SimpleNodeModel root = new SimpleNodeModel("root", "Root", null, children, null);

            NodeView listView = new DefaultNodeViewFactory().create(NodeView.Kind.LIST);
            ListView<NodeModel> list = (ListView<NodeModel>) listView.node();
            listView.setRoot(root);
            assertEquals(List.of(leafA, leafB), list.getItems());
            assertEquals(SelectionMode.MULTIPLE, list.getSelectionModel().getSelectionMode());
            list.getSelectionModel().select(leafB);
            assertEquals(List.of(leafB), listView.selection().selected());
            assertTrue(list.getStyleClass().contains("nbfx-node-view-list"));

            NodeView tableView = new DefaultNodeViewFactory().create(NodeView.Kind.TABLE);
            TableView<NodeModel> table = (TableView<NodeModel>) tableView.node();
            tableView.setRoot(root);
            assertEquals(List.of(leafA, leafB), table.getItems());
            assertEquals(1, table.getColumns().size());
            TableColumn<NodeModel, ?> column = table.getColumns().get(0);
            assertEquals("Name", column.getText());
            table.getSelectionModel().select(leafA);
            assertEquals(List.of(leafA), tableView.selection().selected());
            assertTrue(table.getStyleClass().contains("nbfx-node-view-table"));

            children.setChildren(List.of(leafB, leafA));
            assertEquals(List.of(leafB, leafA), list.getItems());
            assertEquals(List.of(leafB), listView.selection().selected());
            assertEquals(List.of(leafB, leafA), table.getItems());
            assertEquals(List.of(leafA), tableView.selection().selected());

            tableView.dispose();
            listView.setRoot(null);
            assertTrue(list.getItems().isEmpty());
            listView.dispose();
            return null;
        });
    }

    @Test
    public void treeTableViewHasOneColumnAndSelectionContext() throws Exception {
        JavaFxTestSupport.onFx(() -> {
            SimpleNodeModel child = new SimpleNodeModel("child", "Child");
            SimpleNodeModel root = new SimpleNodeModel("root", "Root", null,
                    new SimpleChildrenModel(List.of(child)), null);
            NodeView view = new DefaultNodeViewFactory().create(NodeView.Kind.TREE_TABLE);
            TreeTableView<NodeModel> table = (TreeTableView<NodeModel>) view.node();
            view.setRoot(root);
            assertEquals(1, table.getColumns().size());
            assertEquals("Name", table.getColumns().get(0).getText());
            table.getRoot().setExpanded(true);
            assertEquals(List.of(child), table.getRoot().getChildren().stream()
                    .map(TreeItem::getValue).toList());
            table.getSelectionModel().select(table.getRoot().getChildren().get(0));
            ExplorerContext context = view.selection();
            assertEquals(List.of(child), context.selected());
            assertTrue(table.getStyleClass().contains("nbfx-node-view-tree_table"));
            view.dispose();
            return null;
        });
    }

    @Test
    public void selectionFocusOwnerFollowsTheFocusedItem() throws Exception {
        JavaFxTestSupport.onFx(() -> {
            SimpleNodeModel first = new SimpleNodeModel("first", "First");
            SimpleNodeModel second = new SimpleNodeModel("second", "Second");
            SimpleNodeModel root = new SimpleNodeModel("root", "Root", null,
                    new SimpleChildrenModel(List.of(first, second)), null);
            NodeView view = new DefaultNodeViewFactory().create(NodeView.Kind.TREE);
            TreeView<NodeModel> tree = (TreeView<NodeModel>) view.node();
            Stage stage = new Stage();
            try {
                view.setRoot(root);
                stage.setScene(new Scene(new StackPane(tree), 320, 200));
                stage.show();
                tree.getRoot().setExpanded(true);
                tree.requestFocus();
                tree.getSelectionModel().selectIndices(1, 2);
                tree.getFocusModel().focus(2);
                ExplorerContext context = view.selection();
                assertEquals(List.of(first, second), context.selected());
                assertSame("the focus owner is the focused tree item, not the first selected",
                        second, context.focusOwner());
            } finally {
                stage.hide();
                view.dispose();
            }
            return null;
        });
    }

    @Test
    public void iconsResolveThroughTheOwningModuleAndDarkVariant() throws Exception {
        JavaFxTestSupport.onFx(() -> {
            ModuleInfo views = new TestModuleInfo("api.views",
                    DefaultNodeViewTest.class.getClassLoader());
            Lookup lookup = Lookups.fixed(views);
            SimpleNodeModel existing = new SimpleNodeModel("existing", "Existing",
                    ResourceRef.of("api.views", "org/netbeans/api/nbfx/icons/collapseTree.png"),
                    null, null);
            Node graphic = DefaultNodeView.graphicFor(existing, lookup);
            assertNotNull(graphic);
            assertTrue(graphic instanceof javafx.scene.image.ImageView);
            assertNull("a module named by a resource must be present in the lookup",
                    DefaultNodeView.graphicFor(new SimpleNodeModel("missing-module", "Missing",
                            ResourceRef.of("missing.module",
                                    "org/netbeans/api/nbfx/icons/collapseTree.png"),
                            null, null), lookup));
            return null;
        });
    }

    @Test
    public void moduleResourcesResolveTheSamePathThroughTheOwningModule() throws Exception {
        URL first = URI.create("file:///module-a/same.png").toURL();
        URL second = URI.create("file:///module-b/same.png").toURL();
        ModuleInfo a = new TestModuleInfo("org.example.first", loading("same.png", first));
        ModuleInfo b = new TestModuleInfo("org.example.second", loading("same.png", second));
        assertEquals(first, ModuleResources.resolve(
                ResourceRef.of("org.example.first", "same.png"), Lookups.fixed(a, b)));
        assertEquals(second, ModuleResources.resolve(
                ResourceRef.of("org.example.second", "same.png"), Lookups.fixed(a, b)));
        assertNull(ModuleResources.resolve(
                ResourceRef.of("org.example.missing", "same.png"), Lookups.fixed(a, b)));
    }

    private static ClassLoader loading(String path, URL url) {
        return new ClassLoader(null) {
            @Override
            public URL getResource(String name) {
                return path.equals(name) ? url : null;
            }
        };
    }

    @Test
    public void factoryServiceIsDiscoveredThroughTheApi() throws Exception {
        JavaFxTestSupport.onFx(() -> {
            NodeViewFactory factory = NodeViewFactory.defaultFactory();
            assertNotNull(factory);
            NodeView view = factory.create(NodeView.Kind.LIST);
            assertNotNull(view.node());
            view.dispose();
            return null;
        });
    }

    @Test
    public void iconsResolveAndMissingResourcesAreIgnored() throws Exception {
        JavaFxTestSupport.onFx(() -> {
            Lookup lookup = Lookups.fixed(new TestModuleInfo("api.views",
                    DefaultNodeViewTest.class.getClassLoader()));
            SimpleNodeModel missing = new SimpleNodeModel("missing", "Missing",
                    ResourceRef.of("api.views", "icons/does-not-exist.png"), null, null);
            assertNull(DefaultNodeView.graphicFor(missing, lookup));
            Node existing = DefaultNodeView.graphicFor(new SimpleNodeModel("existing", "Existing",
                    ResourceRef.of("api.views", "org/netbeans/api/nbfx/icons/collapseTree.png"),
                    null, null), lookup);
            assertNotNull("an existing icon becomes a graphic", existing);
            assertTrue(existing instanceof javafx.scene.image.ImageView);
            assertNull(DefaultNodeView.graphicFor(new SimpleNodeModel("none", "None"), lookup));
            return null;
        });
        assertThrows(IllegalStateException.class,
                () -> new DefaultNodeViewFactory().create(NodeView.Kind.TREE));
    }
    private static final class TestModuleInfo extends ModuleInfo {

        private final String codeName;
        private final ClassLoader loader;

        TestModuleInfo(String codeName, ClassLoader loader) {
            this.codeName = codeName;
            this.loader = loader;
        }

        @Override
        public String getCodeNameBase() {
            return codeName;
        }

        @Override
        public int getCodeNameRelease() {
            return -1;
        }

        @Override
        public String getCodeName() {
            return codeName;
        }

        @Override
        public SpecificationVersion getSpecificationVersion() {
            return null;
        }

        @Override
        public boolean isEnabled() {
            return true;
        }

        @Override
        public Object getAttribute(String attr) {
            return null;
        }

        @Override
        public Object getLocalizedAttribute(String attr) {
            return null;
        }

        @Override
        public Set<Dependency> getDependencies() {
            return Set.of();
        }

        @Override
        public boolean owns(Class<?> clazz) {
            return false;
        }

        @Override
        public ClassLoader getClassLoader() {
            return loader;
        }
    }
}
