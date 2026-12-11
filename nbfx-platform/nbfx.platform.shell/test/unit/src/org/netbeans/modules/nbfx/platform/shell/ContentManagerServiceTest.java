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

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.function.Supplier;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.value.ObservableValue;
import javafx.scene.control.SingleSelectionModel;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.layout.Region;
import org.junit.Test;
import org.netbeans.api.nbfx.editor.EditorDocument;
import org.netbeans.api.nbfx.editor.SavedDocument;
import org.netbeans.modules.nbfx.platform.shell.AppState.TabEntry;
import org.netbeans.modules.nbfx.test.fx.JavaFxTestSupport;
import org.openide.util.Lookup;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

/**
 * Verifies what the editor area does with a document that is no file's: one tab for it however
 * often it is asked for before that tab is there, and a session that is kept whatever such a
 * document says of how to open it again.
 */
public class ContentManagerServiceTest {

    /** The documents of the tests that fail to give their node, while they are in here. */
    private static final java.util.Set<Object> BROKEN = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());

    /** The documents of the tests that cannot be shown where another is, while they are in here. */
    private static final java.util.Set<Object> BLIND = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());

    /** What each document of the tests gives as its clone. */
    private static final java.util.Map<Object, EditorDocument> CLONES = new java.util.IdentityHashMap<>();

    /** How often each document of the tests was disposed of. */
    private static final java.util.Map<Object, Integer> DISPOSED = new java.util.IdentityHashMap<>();

    @Test
    public void aDocumentAskedForTwiceBeforeItsTabIsThereHasOneTab() throws Exception {
        ContentManagerService service = JavaFxTestSupport.onFx(ContentManagerService::new);
        EditorDocument document = document(() -> null);

        // Both in one step of the FX thread: the tab of the first is not attached yet.
        JavaFxTestSupport.onFx(() -> {
            service.openDocument(document, null);
            service.openDocument(document, null);
        });
        assertEquals(1, tabsOf(document));

        // And once it is there, asked for again and again it is the one brought to the front.
        JavaFxTestSupport.onFx(() -> {
            service.openDocument(document, null);
            service.openDocument(document, null);
        });
        assertEquals(1, tabsOf(document));

        // Closed, and asked for twice in a row once more: one tab again, not none.
        JavaFxTestSupport.onFx(() -> {
            for (TabPane pane : NbfxTabPane.tabPanes()) {
                pane.getTabs().removeIf(tab -> NbfxTabPane.documentOf(tab) == document);
            }
            service.openDocument(document, null);
            service.openDocument(document, null);
        });
        assertEquals(1, tabsOf(document));
        JavaFxTestSupport.onFx(() -> {
            for (TabPane pane : NbfxTabPane.tabPanes()) {
                pane.getTabs().removeIf(tab -> NbfxTabPane.documentOf(tab) == document);
            }
        });
    }

    @Test
    public void aDocumentOpenedAgainRightAfterItsTabIsClosedIsNotDisposedOf() throws Exception {
        // With who lets go of the document of a tab that is closed: without it nothing would be
        // disposed of, shown again or not, and the test would say nothing.
        assertNotNull(Lookup.getDefault().lookup(org.netbeans.api.nbfx.editor.EditorContext.class));
        ContentManagerService service = JavaFxTestSupport.onFx(ContentManagerService::new);
        EditorDocument document = document(() -> null);
        JavaFxTestSupport.onFx(() -> service.openDocument(document, null));
        assertEquals(1, tabsOf(document));

        // Closed and asked for again in one step: the tab that was closed is let go of in a later
        // one, when the document is on its way to another tab, or in it already.
        JavaFxTestSupport.onFx(() -> {
            for (TabPane pane : NbfxTabPane.tabPanes()) {
                pane.getTabs().removeIf(tab -> NbfxTabPane.documentOf(tab) == document);
            }
            service.openDocument(document, null);
        });
        assertEquals(1, tabsOf(document));
        JavaFxTestSupport.onFx(() -> { });
        assertNull("disposed of while it is shown", JavaFxTestSupport.onFx(() -> DISPOSED.get(document)));

        // Closed for good, it is: once.
        JavaFxTestSupport.onFx(() -> {
            for (TabPane pane : NbfxTabPane.tabPanes()) {
                pane.getTabs().removeIf(tab -> NbfxTabPane.documentOf(tab) == document);
            }
        });
        assertEquals(0, tabsOf(document));
        JavaFxTestSupport.onFx(() -> { });
        assertEquals(Integer.valueOf(1), JavaFxTestSupport.onFx(() -> DISPOSED.get(document)));

        // Opened through another editor area than the one that is asked next: what is on its
        // way is known to the panes, not to one of the two.
        EditorDocument other = document(() -> null);
        ContentManagerService second = JavaFxTestSupport.onFx(ContentManagerService::new);
        JavaFxTestSupport.onFx(() -> service.openDocument(other, null));
        assertEquals(1, tabsOf(other));
        JavaFxTestSupport.onFx(() -> {
            for (TabPane pane : NbfxTabPane.tabPanes()) {
                pane.getTabs().removeIf(tab -> NbfxTabPane.documentOf(tab) == other);
            }
            second.openDocument(other, null);
        });
        assertEquals(1, tabsOf(other));
        JavaFxTestSupport.onFx(() -> { });
        assertNull("disposed of while it is shown", JavaFxTestSupport.onFx(() -> DISPOSED.get(other)));
        JavaFxTestSupport.onFx(() -> {
            for (TabPane pane : NbfxTabPane.tabPanes()) {
                pane.getTabs().removeIf(tab -> NbfxTabPane.documentOf(tab) == other);
            }
        });
        assertEquals(0, tabsOf(other));
        JavaFxTestSupport.onFx(() -> { });
        assertEquals(Integer.valueOf(1), JavaFxTestSupport.onFx(() -> DISPOSED.get(other)));
    }

    @Test
    public void aDocumentWhoseTabCouldNotBeAttachedIsLetGoOfOnceAndKnownNoLonger() throws Exception {
        org.netbeans.api.nbfx.editor.EditorContext context =
                Lookup.getDefault().lookup(org.netbeans.api.nbfx.editor.EditorContext.class);
        assertNotNull(context);

        // Registered as its tab was made, and no tab in a pane: unregistered, and disposed of once.
        EditorDocument registered = document(() -> null);
        JavaFxTestSupport.onFx(() -> {
            context.register(registered);
            ContentManagerService.letGoOf(registered, new Tab(), context);
            assertEquals(false, context.getDocuments().contains(registered));
        });
        assertEquals(Integer.valueOf(1), JavaFxTestSupport.onFx(() -> DISPOSED.get(registered)));

        // Not registered yet when it failed: disposed of all the same, once.
        EditorDocument early = document(() -> null);
        JavaFxTestSupport.onFx(() -> ContentManagerService.letGoOf(early, null, context));
        assertEquals(Integer.valueOf(1), JavaFxTestSupport.onFx(() -> DISPOSED.get(early)));

        // Its tab got into a pane before what failed: taken out of it, and the document let go
        // of as that of any tab closed - once, and not here as well.
        ContentManagerService service = JavaFxTestSupport.onFx(ContentManagerService::new);
        EditorDocument attached = document(() -> null);
        JavaFxTestSupport.onFx(() -> service.openDocument(attached, null));
        assertEquals(1, tabsOf(attached));
        JavaFxTestSupport.onFx(() -> {
            Tab tab = NbfxTabPane.findTab(attached).orElseThrow();
            ContentManagerService.letGoOf(attached, tab, context);
            assertEquals(null, tab.getTabPane());
        });
        assertEquals(0, tabsOf(attached));
        JavaFxTestSupport.onFx(() -> { });
        assertEquals(Integer.valueOf(1), JavaFxTestSupport.onFx(() -> DISPOSED.get(attached)));
        assertEquals(false, JavaFxTestSupport.onFx(() -> context.getDocuments().contains(attached)));

        // With nobody the pane could let go of it through: its tab taken out, and disposed of here.
        EditorDocument alone = document(() -> null);
        JavaFxTestSupport.onFx(() -> {
            Tab tab = new Tab("alone");
            TabPane pane = NbfxTabPane.tabPanes().iterator().next();
            pane.getTabs().add(tab);
            ContentManagerService.letGoOf(alone, tab, null);
            assertEquals(null, tab.getTabPane());
        });
        assertEquals(Integer.valueOf(1), JavaFxTestSupport.onFx(() -> DISPOSED.get(alone)));
    }

    @Test
    public void aDocumentClosedThroughTheEditorAreaAndOpenedAgainAtOnceIsNotDisposedOf() throws Exception {
        ContentManagerService service = JavaFxTestSupport.onFx(ContentManagerService::new);
        EditorDocument document = document(() -> null);
        JavaFxTestSupport.onFx(() -> service.openDocument(document, null));
        assertEquals(1, tabsOf(document));

        // Its tab is taken out in a later step: until then it is still there, and is not the one
        // to bring to the front - it would be gone with the document as soon as it is.
        JavaFxTestSupport.onFx(() -> {
            service.closeDocument(document);
            service.openDocument(document, null);
        });
        assertEquals(1, tabsOf(document));
        JavaFxTestSupport.onFx(() -> { });
        JavaFxTestSupport.onFx(() -> { });
        assertEquals(1, tabsOf(document));
        assertNull("disposed of while it is shown", JavaFxTestSupport.onFx(() -> DISPOSED.get(document)));

        // Closed and left closed, it is let go of: once.
        JavaFxTestSupport.onFx(() -> service.closeDocument(document));
        assertEquals(0, tabsOf(document));
        JavaFxTestSupport.onFx(() -> { });
        assertEquals(Integer.valueOf(1), JavaFxTestSupport.onFx(() -> DISPOSED.get(document)));
    }

    @Test
    public void aDocumentAskedForThroughTwoEditorAreasBeforeItsTabIsThereHasOneTab() throws Exception {
        ContentManagerService first = JavaFxTestSupport.onFx(ContentManagerService::new);
        ContentManagerService second = JavaFxTestSupport.onFx(ContentManagerService::new);
        EditorDocument document = document(() -> null);

        JavaFxTestSupport.onFx(() -> {
            first.openDocument(document, null);
            second.openDocument(document, null);
        });
        assertEquals(1, tabsOf(document));
        // And once it is there, neither takes it for one still on its way.
        JavaFxTestSupport.onFx(() -> {
            for (TabPane pane : NbfxTabPane.tabPanes()) {
                pane.getTabs().removeIf(tab -> NbfxTabPane.documentOf(tab) == document);
            }
        });
        assertEquals(0, tabsOf(document));
        JavaFxTestSupport.onFx(() -> second.openDocument(document, null));
        assertEquals(1, tabsOf(document));
        JavaFxTestSupport.onFx(() -> {
            for (TabPane pane : NbfxTabPane.tabPanes()) {
                pane.getTabs().removeIf(tab -> NbfxTabPane.documentOf(tab) == document);
            }
        });
    }

    @Test
    public void aDocumentThatFailsAsItsTabIsMadeIsNotLeftAsOnItsWay() throws Exception {
        ContentManagerService service = JavaFxTestSupport.onFx(ContentManagerService::new);
        EditorDocument document = document(() -> null);
        BROKEN.add(document);
        try {
            // It throws as it is asked what to show: where that is asked, the request for it
            // fails there or in the step that makes its tab. Either way it has no tab...
            try {
                JavaFxTestSupport.onFx(() -> service.openDocument(document, null));
            } catch (RuntimeException | AssertionError expected) {
                // Thrown to who asked, if it is asked at once.
            }
            JavaFxTestSupport.onFx(() -> { });
            JavaFxTestSupport.onFx(() -> { });
            assertEquals(0, tabsOf(document));
        } finally {
            BROKEN.remove(document);
        }
        // ...and is not told as on its way any longer: asked for again, it is opened.
        JavaFxTestSupport.onFx(() -> service.openDocument(document, null));
        assertEquals(1, tabsOf(document));
        JavaFxTestSupport.onFx(() -> {
            for (TabPane pane : NbfxTabPane.tabPanes()) {
                pane.getTabs().removeIf(tab -> NbfxTabPane.documentOf(tab) == document);
            }
        });
        assertEquals(0, tabsOf(document));
    }

    @Test
    public void aCloneWhoseTabCannotBeMadeOrWhoseViewCannotBeRestoredKeepsNoTab() throws Exception {
        ContentManagerService service = JavaFxTestSupport.onFx(ContentManagerService::new);
        EditorDocument original = document(() -> null);
        JavaFxTestSupport.onFx(() -> service.openDocument(original, null));
        assertEquals(1, tabsOf(original));
        try {
            // It throws as its tab is made: no tab, and disposed of once.
            EditorDocument broken = document(() -> null);
            BROKEN.add(broken);
            CLONES.put(original, broken);
            IllegalStateException noNode = JavaFxTestSupport.onFx(() -> org.junit.Assert.assertThrows(
                    IllegalStateException.class, () -> service.cloneDocument(original)));
            assertEquals("no node to show", noNode.getMessage());
            assertEquals(0, tabsOf(broken));
            assertEquals(Integer.valueOf(1), JavaFxTestSupport.onFx(() -> DISPOSED.get(broken)));

            // Its tab is there, next to the original, and then it cannot be shown where that
            // one is: the tab is taken out again, and the clone let go of as that of a tab closed.
            EditorDocument blind = document(() -> null);
            BLIND.add(blind);
            CLONES.put(original, blind);
            IllegalStateException noView = JavaFxTestSupport.onFx(() -> org.junit.Assert.assertThrows(
                    IllegalStateException.class, () -> service.cloneDocument(original)));
            assertEquals("no view to restore", noView.getMessage());
            assertEquals(0, tabsOf(blind));
            JavaFxTestSupport.onFx(() -> { });
            assertEquals(Integer.valueOf(1), JavaFxTestSupport.onFx(() -> DISPOSED.get(blind)));

            // One that can be: a tab of its own, and the original keeps its own.
            EditorDocument clone = document(() -> null);
            CLONES.put(original, clone);
            assertEquals(clone, JavaFxTestSupport.onFx(() -> service.cloneDocument(original)));
            assertEquals(1, tabsOf(clone));
            assertEquals(1, tabsOf(original));
        } finally {
            EditorDocument last = CLONES.remove(original);
            BROKEN.clear();
            BLIND.clear();
            JavaFxTestSupport.onFx(() -> {
                for (TabPane pane : NbfxTabPane.tabPanes()) {
                    pane.getTabs().removeIf(tab -> NbfxTabPane.documentOf(tab) == original
                            || NbfxTabPane.documentOf(tab) == last);
                }
            });
        }
    }

    @Test
    public void aTabThatFailsAsItIsPutInItsPaneIsTakenOutAgainAndItsDocumentLetGoOfOnce() throws Exception {
        org.netbeans.api.nbfx.editor.EditorContext context =
                Lookup.getDefault().lookup(org.netbeans.api.nbfx.editor.EditorContext.class);
        ContentManagerService service = JavaFxTestSupport.onFx(ContentManagerService::new);
        EditorDocument original = document(() -> null);
        JavaFxTestSupport.onFx(() -> service.openDocument(original, null));
        assertEquals(1, tabsOf(original));
        TabPane pane = JavaFxTestSupport.onFx(() -> NbfxTabPane.findTab(original).orElseThrow().getTabPane());
        SingleSelectionModel<Tab> usual = JavaFxTestSupport.onFx(pane::getSelectionModel);
        boolean[] refuses = {true};
        java.util.List<Throwable> thrown = new java.util.concurrent.CopyOnWriteArrayList<>();
        Thread.UncaughtExceptionHandler[] before = new Thread.UncaughtExceptionHandler[1];
        EditorDocument clone = document(() -> null);
        try {
            JavaFxTestSupport.onFx(() -> {
                // A pane that takes the tab, and then fails to show it: the tab is made, and is
                // in the pane, when attaching it throws.
                pane.setSelectionModel(new SingleSelectionModel<>() {
                    @Override
                    protected Tab getModelItem(int index) {
                        return index < 0 || index >= pane.getTabs().size() ? null : pane.getTabs().get(index);
                    }

                    @Override
                    protected int getItemCount() {
                        return pane.getTabs().size();
                    }

                    @Override
                    public void select(Tab tab) {
                        if (refuses[0]) {
                            throw new IllegalStateException("no tab to select");
                        }
                        super.select(tab);
                    }
                });
                // What a later step throws is told to the thread: kept here, to see that it was.
                before[0] = Thread.currentThread().getUncaughtExceptionHandler();
                Thread.currentThread().setUncaughtExceptionHandler((thread, failure) -> thrown.add(failure));
            });

            // Opened: its tab is attached in a later step, which fails.
            EditorDocument opened = document(() -> null);
            JavaFxTestSupport.onFx(() -> service.openDocument(opened, null));
            assertEquals(0, tabsOf(opened));
            assertEquals(1, thrown.size());
            assertEquals("no tab to select", thrown.get(0).getMessage());
            // Taken out of the pane it got into, and let go of as that of any tab closed: once.
            JavaFxTestSupport.onFx(() -> { });
            assertEquals(Integer.valueOf(1), JavaFxTestSupport.onFx(() -> DISPOSED.get(opened)));
            if (context != null) {
                assertEquals(false, JavaFxTestSupport.onFx(() -> context.getDocuments().contains(opened)));
            }
            // The one that was there keeps its tab.
            assertEquals(1, tabsOf(original));

            // A clone, whose tab is attached at once: thrown to who asked for it, and no tab kept.
            CLONES.put(original, clone);
            IllegalStateException refused = JavaFxTestSupport.onFx(() -> org.junit.Assert.assertThrows(
                    IllegalStateException.class, () -> service.cloneDocument(original)));
            assertEquals("no tab to select", refused.getMessage());
            assertEquals(0, tabsOf(clone));
            JavaFxTestSupport.onFx(() -> { });
            assertEquals(Integer.valueOf(1), JavaFxTestSupport.onFx(() -> DISPOSED.get(clone)));
            assertEquals(1, tabsOf(original));

            // And not left as on its way: with a pane that takes it, a document is opened as ever.
            refuses[0] = false;
            EditorDocument next = document(() -> null);
            JavaFxTestSupport.onFx(() -> service.openDocument(next, null));
            assertEquals(1, tabsOf(next));
            assertEquals(1, thrown.size());
            JavaFxTestSupport.onFx(() -> pane.getTabs().removeIf(tab -> NbfxTabPane.documentOf(tab) == next));
        } finally {
            CLONES.remove(original);
            JavaFxTestSupport.onFx(() -> {
                if (before[0] != null) {
                    Thread.currentThread().setUncaughtExceptionHandler(before[0]);
                }
                pane.setSelectionModel(usual);
                for (TabPane each : NbfxTabPane.tabPanes()) {
                    each.getTabs().removeIf(tab -> NbfxTabPane.documentOf(tab) == original
                            || NbfxTabPane.documentOf(tab) == clone);
                }
            });
        }
    }

    @Test
    public void aDocumentThatFailsToTellOrTellsTooMuchIsNotRestoredAndNothingIsThrown() {
        SavedDocument small = new SavedDocument("git-diff", "HEAD_VS_INDEX\nfile\n/repo/A.java");
        TabEntry entry = SessionRestorer.documentEntry(document(() -> small));
        assertEquals(small, entry.saved());

        assertNull(SessionRestorer.documentEntry(document(() -> null)));
        assertNull(SessionRestorer.documentEntry(document(() -> {
            throw new IllegalStateException("broken");
        })));
        // More than a layout, kept as one preference with every tab in it, carries.
        assertNull(SessionRestorer.documentEntry(document(
                () -> new SavedDocument("big", "x".repeat(AppState.MOST_DOCUMENT_STATE)))));
    }

    private static int tabsOf(EditorDocument document) throws Exception {
        // In a step of its own: after the ones the tabs are attached in.
        JavaFxTestSupport.onFx(() -> { });
        return JavaFxTestSupport.onFx(() -> {
            int tabs = 0;
            for (TabPane pane : NbfxTabPane.tabPanes()) {
                for (Tab tab : pane.getTabs()) {
                    if (NbfxTabPane.documentOf(tab) == document) {
                        tabs++;
                    }
                }
            }
            return tabs;
        });
    }

    /** A document of no file, saved as {@code saved} says. */
    private static EditorDocument document(Supplier<SavedDocument> saved) {
        Region node = new Region();
        ReadOnlyBooleanWrapper never = new ReadOnlyBooleanWrapper(false);
        ReadOnlyBooleanWrapper editable = new ReadOnlyBooleanWrapper(true);
        InvocationHandler handler = (proxy, method, args) -> {
            switch (method.getName()) {
                case "getNode":
                    if (BROKEN.contains(proxy)) {
                        throw new IllegalStateException("no node to show");
                    }
                    return node;
                case "cloneDocument":
                    return CLONES.get(proxy);
                case "restoreView":
                    if (BLIND.contains(proxy)) {
                        throw new IllegalStateException("no view to restore");
                    }
                    return null;
                case "getTitle":
                    return "A.txt [ Diff ]";
                case "getSavedState":
                    return saved.get();
                case "getLookup":
                    return Lookup.EMPTY;
                case "editableProperty":
                    return editable.getReadOnlyProperty();
                case "hashCode":
                    return System.identityHashCode(proxy);
                case "equals":
                    return proxy == args[0];
                case "toString":
                    return "document";
                case "dispose":
                    DISPOSED.merge(proxy, 1, Integer::sum);
                    return null;
                default:
                    if (method.isDefault()) {
                        return InvocationHandler.invokeDefault(proxy, method, args);
                    }
                    if (method.getReturnType() == ReadOnlyBooleanProperty.class) {
                        return never.getReadOnlyProperty();
                    }
                    if (method.getReturnType() == ObservableValue.class) {
                        return new SimpleObjectProperty<>();
                    }
                    return method.getReturnType() == boolean.class ? Boolean.FALSE
                            : method.getReturnType() == int.class ? Integer.valueOf(0) : null;
            }
        };
        return (EditorDocument) Proxy.newProxyInstance(EditorDocument.class.getClassLoader(),
                new Class<?>[] {EditorDocument.class}, handler);
    }
}
