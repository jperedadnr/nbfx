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
package org.netbeans.modules.nbfx.platform.shell;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.value.ObservableValue;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.Region;
import org.junit.After;
import org.junit.Test;
import org.netbeans.api.nbfx.editor.CaretInfo;
import org.netbeans.api.nbfx.editor.ContentManager;
import org.netbeans.api.nbfx.editor.EditorDocument;
import org.netbeans.api.nbfx.editor.EditorService;
import org.netbeans.api.nbfx.layer.LayerPaths;
import org.netbeans.api.nbfx.shell.PaneRole;
import org.netbeans.api.nbfx.view.ActiveComponent;
import org.netbeans.api.nbfx.view.ActiveComponentContext;
import org.netbeans.modules.nbfx.platform.shell.AppState.PaneLayout;
import org.netbeans.modules.nbfx.platform.shell.AppState.TabEntry;
import org.netbeans.modules.nbfx.platform.shell.AppState.TabKind;
import org.netbeans.modules.nbfx.test.fx.JavaFxTestSupport;
import org.netbeans.spi.nbfx.multiview.MultiViewDescription;
import org.netbeans.spi.nbfx.multiview.MultiViewElement;
import org.netbeans.spi.nbfx.multiview.MultiViewElementCallback;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.util.Lookup;
import org.openide.util.lookup.Lookups;
import org.openide.util.lookup.ServiceProvider;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * Verifies the elements of an editor tab: the bar that picks one, what an element is told as it
 * is opened, shown, activated and closed, what stands for the document while another element
 * than the Source is shown, a split that stays in the Source, a file opened on one of its
 * elements, and the element a tab is saved with.
 */
public class MultiViewTabTest {

    /** What the elements of the tests were told, in order. */
    private static final List<String> JOURNAL = new ArrayList<>();

    @After
    public void cleanUp() throws Exception {
        JavaFxTestSupport.onFx(() -> {
            NbfxTabPane.closeAllTabs();
            Lookup.getDefault().lookup(ActiveComponentContext.class).setActiveComponent(null);
        });
        JavaFxTestSupport.onFx(() -> { });
        FileObject registered = FileUtil.getConfigFile(LayerPaths.MULTIVIEWS + "/demo-history.instance");
        if (registered != null) {
            registered.delete();
        }
        JOURNAL.clear();
    }

    @Test
    public void theTabShowsABarAndCreatesAnElementWhenItIsFirstShown() throws Exception {
        JavaFxTestSupport.onFx(() -> {
            Document document = new Document(file("A.txt"));
            Tab tab = new Tab();
            MultiViewTab elements = MultiViewTab.install(tab, document, List.of(source(), demo("history"), demo("visual")), null);

            assertSame(elements, MultiViewTab.of(tab));
            assertEquals(List.of("source", "history", "visual"), elements.ids());
            assertEquals("the first is the one a tab opens with", "source", elements.selectedId());
            assertTrue(elements.sourceSelected());
            assertEquals(List.of("Source", "History", "Visual"), buttons(tab).stream().map(ToggleButton::getText).toList());
            assertEquals(List.of(true, false, false), buttons(tab).stream().map(ToggleButton::isSelected).toList());
            assertTrue("the editor is in the tab", isWithin(document.getNode(), tab.getContent()));
            assertEquals("nothing but the Source is made", List.of(), JOURNAL);

            buttons(tab).get(1).fire();

            assertEquals("history", elements.selectedId());
            assertEquals(List.of(false, true, false), buttons(tab).stream().map(ToggleButton::isSelected).toList());
            assertFalse("the editor gave way", isWithin(document.getNode(), tab.getContent()));
            assertEquals(List.of("history created with document and file", "history callback", "history opened"), JOURNAL);
            assertNotNull("the tool bar of the element is beside the buttons",
                    tab.getContent().lookup(".multiview-tool-bar .demo-tools"));

            // Picked again, it is the one made before; the one shown stays so when its button is fired.
            buttons(tab).get(0).fire();
            buttons(tab).get(1).fire();
            buttons(tab).get(1).fire();
            assertEquals(3, JOURNAL.size());
            assertEquals(List.of(false, true, false), buttons(tab).stream().map(ToggleButton::isSelected).toList());

            // Shown first as it is asked for, and the first that can be where that one is not there.
            Tab second = new Tab();
            assertEquals("visual", MultiViewTab.install(second, new Document(file("B.txt")),
                    List.of(source(), demo("history"), demo("visual")), "visual").selectedId());
            Tab third = new Tab();
            assertEquals("source", MultiViewTab.install(third, new Document(file("C.txt")),
                    List.of(source(), demo("history")), "gone").selectedId());
        });
    }

    @Test
    public void theSourceHasAToolBarThatActsOnItsDocumentBesideTheButtons() throws Exception {
        JavaFxTestSupport.onFx(() -> {
            Document document = new Document(file("A.txt"));
            Tab tab = new Tab();
            MultiViewTab elements = MultiViewTab.install(tab, document, List.of(source(), demo("history")), null);
            javafx.scene.Parent host = (javafx.scene.Parent) tab.getContent();
            new javafx.scene.Scene(host, 800, 400);
            host.applyCss();

            // Beside the buttons while the Source is shown, and gone with it.
            javafx.scene.layout.HBox bar = (javafx.scene.layout.HBox) host.lookup(".multiview-source-tool-bar");
            assertNotNull(bar);
            assertTrue(elements.select("history"));
            assertNull(host.lookup(".multiview-source-tool-bar"));
            assertTrue(elements.select("source"));
            assertSame("the same tool bar each time", bar, host.lookup(".multiview-source-tool-bar"));

            List<javafx.scene.control.ButtonBase> buttons = bar.getChildren().stream()
                    .filter(javafx.scene.control.ButtonBase.class::isInstance)
                    .map(javafx.scene.control.ButtonBase.class::cast).toList();
            assertEquals(List.of("Find Selection", "Find Previous Occurrence", "Find Next Occurrence",
                    "Toggle Highlight Search", "Shift Line Left", "Shift Line Right", "Comment", "Uncomment"),
                    buttons.stream().map(button -> button.getTooltip().getText()).toList());
            // In three groups, each after a separator, as NetBeans' editor tool bar.
            assertEquals(List.of(0, 5, 8), java.util.stream.IntStream.range(0, bar.getChildren().size())
                    .filter(i -> bar.getChildren().get(i) instanceof javafx.scene.control.Separator).boxed().toList());
            // None takes the keyboard from the editor it acts on: with the keyboard, from the menu.
            assertTrue(buttons.stream().noneMatch(Node::isFocusTraversable));

            // A document with no comment for its lines: neither commented nor uncommented.
            assertTrue(buttons.get(6).isDisabled() && buttons.get(7).isDisabled());
            assertFalse(buttons.get(4).isDisabled());
            for (int i : new int[] {0, 1, 2, 4, 5}) {
                buttons.get(i).fire();
            }
            assertEquals(List.of("findSelection", "findPrevious", "findNext", "shiftLeft", "shiftRight"), document.did);

            // The highlight is that of the document, both ways.
            javafx.scene.control.ToggleButton highlight = (javafx.scene.control.ToggleButton) buttons.get(3);
            assertTrue(highlight.isSelected());
            highlight.fire();
            assertFalse(document.highlight.get());
            document.highlight.set(true);
            assertTrue(highlight.isSelected());
            MultiViewTab.dispose(tab);
        });
    }

    @Test
    public void theSourceOfALanguageWithACommentCommentsItsLines() throws Exception {
        JavaFxTestSupport.onFx(() -> {
            Document document = new Document(file("A.txt"));
            document.comments = true;
            SourceElement source = new SourceElement(org.openide.util.lookup.Lookups.fixed(document));
            javafx.scene.layout.HBox bar = (javafx.scene.layout.HBox) source.getToolBar();
            List<javafx.scene.control.ButtonBase> buttons = bar.getChildren().stream()
                    .filter(javafx.scene.control.ButtonBase.class::isInstance)
                    .map(javafx.scene.control.ButtonBase.class::cast).toList();
            buttons.get(6).fire();
            buttons.get(7).fire();
            assertEquals(List.of("comment", "uncomment"), document.did);
        });
    }

    @Test
    public void anElementIsToldWhenItIsShownActiveAndClosed() throws Exception {
        ContentManagerService service = JavaFxTestSupport.onFx(ContentManagerService::new);
        JavaFxTestSupport.onFx(() -> {
            ActiveComponentContext components = Lookup.getDefault().lookup(ActiveComponentContext.class);
            TabPane pane = (TabPane) service.getMainPane();
            Document document = new Document(file("A.txt"));
            Tab tab = new Tab("A.txt");
            NbfxTabPane.setDocument(tab, document);
            MultiViewTab elements = MultiViewTab.install(tab, document, List.of(source(), demo("history"), demo("visual")), null);
            Tab other = new Tab("other", new Label("other"));
            pane.getTabs().addAll(tab, other);
            pane.getSelectionModel().select(tab);

            // Made while its tab is in sight: shown at once.
            assertTrue(elements.select("history"));
            assertEquals(List.of("history created with document and file", "history callback", "history opened",
                    "history showing"), JOURNAL);
            JOURNAL.clear();

            // The tab is the active component with what stands for its document.
            EditorDocument standIn = NbfxTabPane.focusedDocumentOf(tab);
            assertSame(elements.elementDocument(), standIn);
            components.setActiveComponent(new ActiveComponent.EditorComponent(standIn));
            assertEquals(List.of("history activated"), JOURNAL);
            JOURNAL.clear();

            // Another element, made first - one that cannot be leaves the other shown: then the
            // one shown is told that it is neither active nor shown, before the other is.
            assertTrue(elements.select("visual"));
            assertEquals(List.of("visual created with document and file", "visual callback", "visual opened",
                    "history deactivated", "history hidden", "visual showing"), JOURNAL.subList(0, 6));
            JOURNAL.clear();

            // Another tab of the pane, and back.
            pane.getSelectionModel().select(other);
            assertEquals(List.of("visual hidden"), JOURNAL.stream().filter(told -> told.endsWith("hidden")).toList());
            JOURNAL.clear();
            pane.getSelectionModel().select(tab);
            assertEquals(List.of("visual showing"), JOURNAL.stream().filter(told -> told.endsWith("showing")).toList());

            // An element asks to be the one shown.
            JOURNAL.clear();
            Demo.CALLBACKS.get("history").requestVisible();
            assertEquals("history", elements.selectedId());
            assertTrue(Demo.CALLBACKS.get("history").isSelectedElement());
            assertFalse(Demo.CALLBACKS.get("visual").isSelectedElement());
            assertTrue(JOURNAL.toString(), JOURNAL.contains("visual hidden") && JOURNAL.contains("history showing"));
            JOURNAL.clear();

            // Closed: the one shown is hidden, and each that was made is closed, once.
            pane.getTabs().remove(tab);
        });
        JavaFxTestSupport.onFx(() -> { });
        JavaFxTestSupport.onFx(() -> {
            assertEquals(1, JOURNAL.stream().filter("history hidden"::equals).count());
            assertEquals(1, JOURNAL.stream().filter("history closed"::equals).count());
            assertEquals(1, JOURNAL.stream().filter("visual closed"::equals).count());
            assertTrue("hidden before it is closed",
                    JOURNAL.indexOf("history hidden") < JOURNAL.indexOf("history closed"));
        });
    }

    @Test
    public void whatStandsForTheDocumentIsItsFileWithNoEditorToActOn() throws Exception {
        ContentManagerService service = JavaFxTestSupport.onFx(ContentManagerService::new);
        JavaFxTestSupport.onFx(() -> {
            TabPane pane = (TabPane) service.getMainPane();
            FileObject file = file("A.txt");
            Document document = new Document(file);
            Tab tab = new Tab("A.txt");
            NbfxTabPane.setDocument(tab, document);
            MultiViewTab elements = MultiViewTab.install(tab, document, List.of(source(), demo("history")), null);
            pane.getTabs().add(tab);

            // The Source: the document stands for itself.
            assertNull(elements.elementDocument());
            assertSame(document, NbfxTabPane.focusedDocumentOf(tab));
            assertSame(document, service.mainPaneActiveDocument().getValue());

            ObservableValue<EditorDocument> mainActive = service.mainPaneActiveDocument();
            List<EditorDocument> seen = new ArrayList<>();
            mainActive.addListener((observable, was, now) -> seen.add(now));
            elements.select("history");
            EditorDocument standIn = elements.elementDocument();

            assertNotNull(standIn);
            assertSame(standIn, NbfxTabPane.focusedDocumentOf(tab));
            assertEquals("the main window follows the element", List.of(standIn), seen);
            assertSame("its tab is the tab of the document", tab, NbfxTabPane.findTab(standIn).orElse(null));
            assertSame(file, standIn.getFileObject());
            assertEquals("A.txt", standIn.getTitle());
            assertFalse(standIn.canUndoProperty().get());
            assertFalse(standIn.editableProperty().get());
            assertNull(standIn.caretInfoProperty().getValue());
            assertTrue(standIn.sharesContentWith(document));

            // Unsaved changes are the document's, and saved as its.
            document.modified.set(true);
            assertTrue(standIn.isModified());
            try {
                standIn.save();
            } catch (java.io.IOException ex) {
                throw new AssertionError(ex);
            }
            assertEquals(1, document.saves);
            standIn.undo();
            assertEquals("the editor out of sight is not acted on", 0, document.undos);

            // What the element adds, then the stand-in as the document, then the file.
            Lookup context = standIn.getLookup();
            assertEquals("history selection", context.lookup(String.class));
            assertSame(standIn, context.lookup(EditorDocument.class));
            assertEquals(1, context.lookupAll(EditorDocument.class).size());
            assertSame(file, context.lookup(FileObject.class));

            // Focus goes to the element.
            standIn.requestFocus();
            assertTrue(JOURNAL.contains("history focus"));

            elements.select("source");
            assertNull(elements.elementDocument());
            assertSame(document, NbfxTabPane.focusedDocumentOf(tab));
        });
    }

    @Test
    public void anElementThatCannotBeShownLeavesTheOthers() throws Exception {
        JavaFxTestSupport.onFx(() -> {
            Document document = new Document(file("A.txt"));
            Tab tab = new Tab();
            MultiViewDescription none = description("none", context -> null);
            MultiViewDescription throwing = description("throwing", context -> {
                throw new IllegalStateException("cannot be made");
            });
            MultiViewDescription nodeless = description("nodeless", context -> () -> null);
            MultiViewTab elements = MultiViewTab.install(tab, document,
                    List.of(none, source(), throwing, nodeless, demo("history")), "throwing");

            assertEquals("the first that can be shown", "source", elements.selectedId());
            assertTrue(buttons(tab).get(0).isDisabled());
            assertFalse(buttons(tab).get(1).isDisabled());
            assertTrue(buttons(tab).get(2).isDisabled());

            assertFalse(elements.select("nodeless"));
            assertFalse(elements.select("nope"));
            assertEquals("source", elements.selectedId());
            assertTrue(buttons(tab).get(3).isDisabled());
            assertEquals(List.of(false, true, false, false, false),
                    buttons(tab).stream().map(ToggleButton::isSelected).toList());

            // One whose callbacks fail is still shown, and the tab goes on.
            Demo.failing = true;
            try {
                assertTrue(elements.select("history"));
                assertTrue(elements.select("source"));
            } finally {
                Demo.failing = false;
            }
        });
    }

    @Test
    public void theToolBarOfASplitActsOnTheHalfThatHasTheKeyboard() throws Exception {
        JavaFxTestSupport.onFx(() -> {
            Document document = new Document(file("A.txt"));
            Tab tab = new Tab();
            NbfxTabPane.setDocument(tab, document);
            MultiViewTab.install(tab, document, List.of(source(), demo("history")), null);
            javafx.scene.Parent host = (javafx.scene.Parent) tab.getContent();
            javafx.stage.Stage stage = new javafx.stage.Stage();
            stage.setScene(new javafx.scene.Scene(host, 800, 400));
            stage.show();
            EditorSplit.split(tab, Orientation.VERTICAL);
            // The two halves are in the scene once the split is laid out.
            host.applyCss();
            host.layout();
            Document clone = document.clones.get(0);
            document.getNode().setFocusTraversable(true);
            clone.getNode().setFocusTraversable(true);
            javafx.scene.control.ButtonBase shiftRight = host.lookupAll(".multiview-tool-button").stream()
                    .map(javafx.scene.control.ButtonBase.class::cast)
                    .filter(button -> "Shift Line Right".equals(button.getTooltip().getText())).findFirst().orElseThrow();

            // The clone has the keyboard: it is the one acted on, as by the menu.
            clone.getNode().requestFocus();
            assertTrue(clone.getNode().isFocusWithin());
            shiftRight.fire();
            assertEquals(List.of("shiftRight"), clone.did);
            assertEquals(List.of(), document.did);

            // Back in the first half: the document of the tab.
            document.getNode().requestFocus();
            shiftRight.fire();
            assertEquals(List.of("shiftRight"), document.did);
            assertEquals(List.of("shiftRight"), clone.did);
        });
    }

    @Test
    public void aSplitStaysInTheSourceAndShowsIt() throws Exception {
        JavaFxTestSupport.onFx(() -> {
            Document document = new Document(file("A.txt"));
            Tab tab = new Tab();
            NbfxTabPane.setDocument(tab, document);
            // Opened on the History: the Source is made when it is split.
            MultiViewTab elements = MultiViewTab.install(tab, document, List.of(source(), demo("history")), "history");
            Node bar = tab.getContent();

            EditorSplit.split(tab, Orientation.VERTICAL);

            assertSame("the tab keeps its bar", bar, tab.getContent());
            assertEquals("source", elements.selectedId());
            Node split = tab.getContent().lookup(".multiview-source > .nbfx-editor-split-pane");
            assertTrue(split instanceof SplitPane);
            assertEquals(2, ((SplitPane) split).getItems().size());
            assertSame(document.getNode(), ((SplitPane) split).getItems().get(0));

            EditorSplit.clear(tab);

            assertSame(bar, tab.getContent());
            assertNull(tab.getContent().lookup(".nbfx-editor-split-pane"));
            assertSame(tab.getContent().lookup(".multiview-source"), document.getNode().getParent());
            assertEquals(1, document.clones.get(0).disposed);
        });
    }

    @Test
    public void aFileIsOpenedOnOneOfItsElements() throws Exception {
        ContentManagerService service = JavaFxTestSupport.onFx(ContentManagerService::new);
        FileObject plain = file("Plain.txt");
        FileObject first = file("First.txt");
        FileObject second = file("Second.txt");

        // With the Source alone, a tab is its editor and nothing else.
        JavaFxTestSupport.onFx(() -> {
            assertFalse(service.openElement(plain, "demo-history"));
            assertTrue("nothing is opened for an element there is none of", NbfxTabPane.findTab(plain).isEmpty());
            service.openFile(plain, null);
        });
        JavaFxTestSupport.onFx(() -> {
            Tab tab = NbfxTabPane.findTab(plain).orElseThrow();
            assertNull(MultiViewTab.of(tab));
            assertSame(NbfxTabPane.documentOf(tab).getNode(), tab.getContent());
        });

        // A History is registered for every file.
        FileObject folder = FileUtil.createFolder(FileUtil.getConfigRoot(), LayerPaths.MULTIVIEWS);
        FileObject entry = folder.createData("demo-history", "instance");
        entry.setAttribute("instanceClass", RegisteredHistory.class.getName());
        entry.setAttribute("displayName", "History");
        entry.setAttribute("position", 5000);

        JavaFxTestSupport.onFx(() -> service.openFile(first, null));
        JavaFxTestSupport.onFx(() -> {
            MultiViewTab elements = MultiViewTab.of(NbfxTabPane.findTab(first).orElseThrow());
            assertNotNull(elements);
            assertEquals(List.of("source", "demo-history"), elements.ids());
            assertEquals("source", elements.selectedId());

            // The tab that is open shows the element asked for; one it has not, it does not.
            assertTrue(service.openElement(first, "demo-history"));
            assertEquals("demo-history", elements.selectedId());
            assertFalse(service.openElement(first, "nope"));
            assertEquals("demo-history", elements.selectedId());
            // The tab opened before the History was registered is left as it is.
            assertFalse(service.openElement(plain, "demo-history"));

            // A file that is not open is opened on it.
            assertFalse(service.openElement(second, "nope"));
            assertTrue(NbfxTabPane.findTab(second).isEmpty());
            assertTrue(service.openElement(second, "demo-history"));
        });
        JavaFxTestSupport.onFx(() -> {
            Tab tab = NbfxTabPane.findTab(second).orElseThrow();
            assertEquals("demo-history", MultiViewTab.of(tab).selectedId());
            assertSame("still the tab of the document of the file", second, NbfxTabPane.documentOf(tab).getFileObject());
        });
    }

    @Test
    public void aFileAskedForTwiceBeforeItsTabIsThereIsOpenedOnceOnTheElementAskedForLast() throws Exception {
        ContentManagerService service = JavaFxTestSupport.onFx(ContentManagerService::new);
        registerHistory();
        FileObject file = file("Twice.txt");

        JavaFxTestSupport.onFx(() -> {
            // The tab is attached in a later step: until then the file has none to be found.
            assertTrue(service.openElement(file, "demo-history"));
            assertTrue(NbfxTabPane.findTab(file).isEmpty());
            assertTrue(service.openElement(file, "source"));
            assertTrue(service.openElement(file, "demo-history"));
            assertTrue(service.openElement(file, "source"));
            // One it has not is refused as ever, and changes nothing of what is on its way.
            assertFalse(service.openElement(file, "nope"));
        });
        JavaFxTestSupport.onFx(() -> {
            assertEquals("one tab for the file", 1, tabsOf(service, file).size());
            MultiViewTab elements = MultiViewTab.of(tabsOf(service, file).get(0));
            assertEquals("source", elements.selectedId());
            // Nothing is on its way any more: the tab that is there is the one asked.
            assertTrue(service.openElement(file, "demo-history"));
            assertEquals("demo-history", elements.selectedId());
            assertEquals(1, tabsOf(service, file).size());
        });
        JavaFxTestSupport.onFx(() -> assertEquals(1, tabsOf(service, file).size()));
    }

    @Test
    public void aTabThatIsBeingClosedIsNotTheOneAnElementIsShownIn() throws Exception {
        ContentManagerService service = JavaFxTestSupport.onFx(ContentManagerService::new);
        registerHistory();
        FileObject file = file("Closing.txt");
        JavaFxTestSupport.onFx(() -> service.openFile(file, null));
        Tab closing = JavaFxTestSupport.onFx(() -> NbfxTabPane.findTab(file).orElseThrow());

        JavaFxTestSupport.onFx(() -> {
            NbfxTabPane.closeTab(closing);
            // Still in its pane until the step that takes it out, and gone then: the file is
            // opened in a tab of its own, as one that had none.
            assertTrue(service.openElement(file, "demo-history"));
            assertEquals("source", MultiViewTab.of(closing).selectedId());
        });
        JavaFxTestSupport.onFx(() -> { });
        JavaFxTestSupport.onFx(() -> {
            assertNull(closing.getTabPane());
            assertEquals(1, tabsOf(service, file).size());
            Tab opened = tabsOf(service, file).get(0);
            assertNotSame(closing, opened);
            assertEquals("demo-history", MultiViewTab.of(opened).selectedId());
        });
    }

    @Test
    public void anElementThatFailsOnceItIsCreatedIsClosedThenAndNotAgain() throws Exception {
        JavaFxTestSupport.onFx(() -> {
            Document document = new Document(file("A.txt"));
            Tab tab = new Tab();
            MultiViewDescription nodeFails = description("node", context -> new Demo("node", context) {
                @Override
                public Node getNode() {
                    throw new IllegalStateException("no node");
                }
            });
            MultiViewDescription toolsFail = description("tools", context -> new Demo("tools", context) {
                @Override
                public Node getToolBar() {
                    throw new IllegalStateException("no tool bar");
                }
            });
            MultiViewDescription lookupFails = description("lookup", context -> new Demo("lookup", context) {
                @Override
                public Lookup getLookup() {
                    throw new IllegalStateException("no lookup");
                }
            });
            MultiViewTab elements = MultiViewTab.install(tab, document,
                    List.of(source(), nodeFails, toolsFail, lookupFails), null);

            // Opened as it was created - it may read from then on - and closed as soon as it
            // cannot be shown: not left as it is, out of sight, until the tab is closed.
            assertFalse(elements.select("node"));
            assertFalse(elements.select("tools"));
            assertEquals(List.of("node created with document and file", "node callback", "node opened",
                    "node closed", "tools created with document and file", "tools callback", "tools opened",
                    "tools closed"), JOURNAL);
            // One whose lookup fails was never told it is opened, and is told nothing more;
            // what it throws does not reach who picked it.
            JOURNAL.clear();
            assertFalse(elements.select("lookup"));
            assertEquals(List.of("lookup created with document and file"), JOURNAL);
            assertEquals("source", elements.selectedId());
            assertEquals(List.of(false, true, true, true),
                    buttons(tab).stream().map(ToggleButton::isDisabled).toList());
            // Asked for again, none is made again.
            assertFalse(elements.select("node"));
            assertEquals(1, JOURNAL.size());

            // Nor is one of them closed again with the tab.
            MultiViewTab.dispose(tab);
            assertEquals(1, JOURNAL.size());
        });
    }

    @Test
    public void anElementThatAsksToBeActiveIsShownAndGivenTheKeyboard() throws Exception {
        ContentManagerService service = JavaFxTestSupport.onFx(ContentManagerService::new);
        registerHistory();
        FileObject file = file("Active.txt");
        JavaFxTestSupport.onFx(() -> service.openFile(file, null));
        JavaFxTestSupport.onFx(() -> {
            MultiViewTab elements = MultiViewTab.of(NbfxTabPane.findTab(file).orElseThrow());
            // Created, so that it has its way back to the tab, and the Source shown again.
            assertTrue(elements.select("demo-history"));
            assertTrue(elements.selectSource());
            JOURNAL.clear();
            Demo.CALLBACKS.get("demo-history").requestActive();
            assertEquals("demo-history", elements.selectedId());
        });
        JavaFxTestSupport.onFx(() -> { });
        JavaFxTestSupport.onFx(() -> assertTrue(JOURNAL.toString(), JOURNAL.contains("demo-history focus")));
    }

    /** Registers a History for every file, as a module would. */
    private static void registerHistory() throws java.io.IOException {
        FileObject folder = FileUtil.createFolder(FileUtil.getConfigRoot(), LayerPaths.MULTIVIEWS);
        FileObject entry = folder.createData("demo-history", "instance");
        entry.setAttribute("instanceClass", RegisteredHistory.class.getName());
        entry.setAttribute("displayName", "History");
        entry.setAttribute("position", 5000);
    }

    /** The tabs of {@code file} in the pane editors open in. */
    private static List<Tab> tabsOf(ContentManagerService service, FileObject file) {
        return ((javafx.scene.control.TabPane) service.getMainPane()).getTabs().stream()
                .filter(tab -> NbfxTabPane.documentOf(tab) != null
                        && NbfxTabPane.documentOf(tab).getFileObject() == file).toList();
    }

    @Test
    public void aTabIsSavedWithTheElementItShows() {
        TabEntry editor = new TabEntry(TabKind.EDITOR, "/tmp/A.java", 3, 4, 5);
        TabEntry split = new TabEntry(TabKind.EDITOR, "/tmp/B.java", 3, 4, 5,
                new AppState.SplitEntry(Orientation.HORIZONTAL, 6, 7, 8));
        PaneLayout pane = PaneLayout.docked(PaneRole.MAIN,
                List.of(editor.showing("history"), split.showing("org.example.Outer$Visual"), editor, split,
                        editor.showing("not an id")), 0);

        List<TabEntry> read = AppState.parsePane(AppState.serialize(pane)).tabs();

        assertEquals("history", read.get(0).element());
        assertNull(read.get(0).split());
        assertEquals(5, read.get(0).caretColumn());
        assertEquals("org.example.Outer$Visual", read.get(1).element());
        assertEquals(Orientation.HORIZONTAL, read.get(1).split().orientation());
        assertEquals(8, read.get(1).split().caretColumn());
        assertNull(read.get(2).element());
        assertNull(read.get(3).element());
        assertEquals(Orientation.HORIZONTAL, read.get(3).split().orientation());
        assertNull("what cannot be read back is not written", read.get(4).element());
        // A tab saved before tabs had elements reads as one with none.
        assertEquals(editor, AppState.parsePane("MAIN\tNaN\tNaN\tNaN\tNaN\t0\tEDITOR\r/tmp/A.java\r3\r4\r5").tabs().get(0));
    }

    private static List<ToggleButton> buttons(Tab tab) {
        return tab.getContent().lookupAll(".multiview-button").stream().map(ToggleButton.class::cast).toList();
    }

    private static boolean isWithin(Node node, Node ancestor) {
        for (Node current = node; current != null; current = current.getParent()) {
            if (current == ancestor) {
                return true;
            }
        }
        return false;
    }

    private static FileObject file(String name) {
        try {
            return FileUtil.createMemoryFileSystem().getRoot().createData(name);
        } catch (java.io.IOException ex) {
            throw new AssertionError(ex);
        }
    }

    /** The Source as the shell registers it. */
    private static MultiViewDescription source() {
        return description(SourceElement.ID, SourceElement::new);
    }

    private static MultiViewDescription demo(String id) {
        return description(id, context -> new Demo(id, context));
    }

    private static MultiViewDescription description(String id, Function<Lookup, MultiViewElement> factory) {
        return new MultiViewDescription() {
            @Override
            public String getId() {
                return id;
            }

            @Override
            public String getDisplayName() {
                return Character.toUpperCase(id.charAt(0)) + id.substring(1);
            }

            @Override
            public MultiViewElement createElement(Lookup context) {
                return factory.apply(context);
            }
        };
    }

    /** An element that writes down what it is told. */
    private static class Demo implements MultiViewElement {

        static final Map<String, MultiViewElementCallback> CALLBACKS = new java.util.HashMap<>();
        static boolean failing;

        private final String id;
        private final Label node = new Label();
        private final Region tools = new Region();
        private final Lookup lookup;

        Demo(String id, Lookup context) {
            this.id = id;
            this.lookup = Lookups.fixed(id + " selection");
            tools.getStyleClass().add("demo-tools");
            JOURNAL.add(id + " created with"
                    + (context.lookup(EditorDocument.class) != null ? " document" : "")
                    + (context.lookup(FileObject.class) != null ? " and file" : ""));
        }

        private void told(String what) {
            JOURNAL.add(id + " " + what);
            if (failing) {
                throw new IllegalStateException(id + " fails when " + what);
            }
        }

        @Override
        public Node getNode() {
            return node;
        }

        @Override
        public Node getToolBar() {
            return tools;
        }

        @Override
        public Lookup getLookup() {
            return lookup;
        }

        @Override
        public void setMultiViewCallback(MultiViewElementCallback callback) {
            CALLBACKS.put(id, callback);
            told("callback");
        }

        @Override
        public void componentOpened() {
            told("opened");
        }

        @Override
        public void componentClosed() {
            told("closed");
        }

        @Override
        public void componentShowing() {
            told("showing");
        }

        @Override
        public void componentHidden() {
            told("hidden");
        }

        @Override
        public void componentActivated() {
            told("activated");
        }

        @Override
        public void componentDeactivated() {
            told("deactivated");
        }

        @Override
        public void requestFocus() {
            told("focus");
        }
    }

    /** The element the layer of the tests registers, as a module would. */
    public static final class RegisteredHistory extends Demo {

        public RegisteredHistory(Lookup context) {
            super("demo-history", context);
        }
    }

    /** The editors of the files the tests open. */
    @ServiceProvider(service = EditorService.class)
    public static final class Editors implements EditorService {

        @Override
        public EditorDocument createDocument(FileObject file) {
            return new Document(file);
        }
    }

    /** The document of a file, with a node for an editor and counts of what is done with it. */
    private static final class Document implements EditorDocument {

        private final FileObject file;
        private final Region node = new Region();
        final ReadOnlyBooleanWrapper modified = new ReadOnlyBooleanWrapper(false);
        private final ReadOnlyBooleanWrapper always = new ReadOnlyBooleanWrapper(true);
        private final ObservableValue<CaretInfo> caret = new SimpleObjectProperty<>();
        private final ObservableValue<String> separator = new SimpleObjectProperty<>("\n");
        final List<Document> clones = new ArrayList<>();
        int saves;
        int undos;
        int disposed;

        Document(FileObject file) {
            this.file = file;
        }

        @Override
        public FileObject getFileObject() {
            return file;
        }

        @Override
        public Node getNode() {
            return node;
        }

        @Override
        public String getTitle() {
            return file.getNameExt();
        }

        @Override
        public boolean isModified() {
            return modified.get();
        }

        @Override
        public ReadOnlyBooleanProperty modifiedProperty() {
            return modified.getReadOnlyProperty();
        }

        @Override
        public void save() {
            saves++;
            modified.set(false);
        }

        @Override
        public void undo() {
            undos++;
        }

        final List<String> did = new ArrayList<>();
        boolean comments;
        final javafx.beans.property.BooleanProperty highlight = new javafx.beans.property.SimpleBooleanProperty(true);

        @Override
        public void findSelection() {
            did.add("findSelection");
        }

        @Override
        public void findPrevious() {
            did.add("findPrevious");
        }

        @Override
        public void findNext() {
            did.add("findNext");
        }

        @Override
        public javafx.beans.property.BooleanProperty searchHighlightProperty() {
            return highlight;
        }

        @Override
        public void shiftLeft() {
            did.add("shiftLeft");
        }

        @Override
        public void shiftRight() {
            did.add("shiftRight");
        }

        @Override
        public boolean canComment() {
            return comments;
        }

        @Override
        public void comment() {
            did.add("comment");
        }

        @Override
        public void uncomment() {
            did.add("uncomment");
        }

        @Override
        public void redo() {
        }

        @Override
        public void copy() {
        }

        @Override
        public void cut() {
        }

        @Override
        public void paste() {
        }

        @Override
        public ReadOnlyBooleanProperty canUndoProperty() {
            return always.getReadOnlyProperty();
        }

        @Override
        public ReadOnlyBooleanProperty canRedoProperty() {
            return always.getReadOnlyProperty();
        }

        @Override
        public ReadOnlyBooleanProperty hasSelectionProperty() {
            return always.getReadOnlyProperty();
        }

        @Override
        public ReadOnlyBooleanProperty editableProperty() {
            return always.getReadOnlyProperty();
        }

        @Override
        public ObservableValue<CaretInfo> caretInfoProperty() {
            return caret;
        }

        @Override
        public ObservableValue<String> lineSeparatorProperty() {
            return separator;
        }

        @Override
        public void setLineSeparator(String separator) {
        }

        @Override
        public EditorDocument cloneDocument() {
            Document clone = new Document(file);
            clones.add(clone);
            return clone;
        }

        @Override
        public void dispose() {
            disposed++;
        }
    }
}
