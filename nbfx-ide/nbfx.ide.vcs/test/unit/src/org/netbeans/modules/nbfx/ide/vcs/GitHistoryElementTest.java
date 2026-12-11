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
package org.netbeans.modules.nbfx.ide.vcs;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javafx.scene.control.Label;
import javafx.scene.layout.StackPane;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.netbeans.api.nbfx.editor.EditorDocument;
import org.netbeans.api.nbfx.multiview.MultiViews;
import org.netbeans.junit.MockServices;
import org.netbeans.modules.nbfx.test.fx.JavaFxTestSupport;
import org.netbeans.spi.nbfx.multiview.MultiViewDescription;
import org.netbeans.spi.nbfx.multiview.MultiViewElement;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.util.Lookup;
import org.openide.util.lookup.Lookups;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * Verifies the History as a view of the editor tab of a file: that it is registered for every
 * file, reads nothing until it is shown, shows the history of a file in a working tree and says
 * so of one in none, and that Show History on a file opens its tab on it where the editor area
 * has such tabs.
 */
public class GitHistoryElementTest {

    @Rule
    public final TemporaryFolder temp = new TemporaryFolder();

    private Path root;
    private File source;
    private java.util.prefs.Preferences preferences;

    @Before
    public void createWorkingTree() throws Exception {
        root = temp.newFolder("repo").toPath().toRealPath();
        // Told from its .git entry, as the menus do: git is not run to find it.
        Files.createDirectories(root.resolve(".git"));
        source = Files.createDirectories(root.resolve("ui/src")).resolve("App.java").toFile();
        Files.writeString(source.toPath(), "class App {}");
        MockServices.setServices(Elements.class);
        Elements.ASKED.clear();
        Elements.has = true;
        GitHistoryViewTest.Content.OPENED.clear();
        preferences = java.util.prefs.Preferences.userRoot().node("nbfx-test-history-element-" + System.nanoTime());
        GitHistorySettings.keepIn(preferences);
    }

    @After
    public void cleanUp() throws Exception {
        JavaFxTestSupport.onFx(() -> List.copyOf(GitHistoryViewTest.Content.OPENED).forEach(EditorDocument::dispose));
        GitHistoryViewTest.Content.OPENED.clear();
        JavaFxTestSupport.hideWindows();
        JavaFxTestSupport.onFx(() -> { });
        GitHistorySettings.keepIn(null);
        if (preferences != null) {
            preferences.removeNode();
        }
    }

    @Test
    public void theHistoryIsRegisteredForTheTabsOfEveryFile() throws Exception {
        for (String mimeType : List.of("text/x-java", "text/x-fxml+xml", "content/unknown", "")) {
            List<MultiViewDescription> descriptions = MultiViews.descriptions(mimeType);
            MultiViewDescription history = descriptions.stream()
                    .filter(description -> description.getId().equals(GitHistoryElement.ID)).findFirst().orElse(null);
            assertNotNull(mimeType, history);
            assertEquals("History", history.getDisplayName());
        }
        FileObject file = FileUtil.toFileObject(source);
        MultiViewDescription history = MultiViews.descriptions(file).stream()
                .filter(description -> description.getId().equals(GitHistoryElement.ID)).findFirst().orElseThrow();
        MultiViewElement element = JavaFxTestSupport.onFx(() -> history.createElement(Lookups.fixed(file)));
        assertTrue(element instanceof GitHistoryElement);
    }

    @Test
    public void theHistoryOfAFileIsReadWhenItIsFirstShownAndGivenUpWhenItIsClosed() throws Exception {
        FileObject file = FileUtil.toFileObject(source);
        GitHistoryElement element = JavaFxTestSupport.onFx(() -> new GitHistoryElement(Lookups.fixed(file)));

        JavaFxTestSupport.onFx(() -> {
            assertNull("nothing is read for a view that is not shown", element.pane());
            StackPane holder = (StackPane) element.getNode();

            element.componentOpened();
            element.componentShowing();

            GitHistoryPane pane = element.pane();
            assertNotNull(pane);
            // Its bar is beside the buttons of the tab, not above its commits: the same each time.
            assertNull(pane.getTop());
            assertNotNull(element.getToolBar());
            assertSame(element.getToolBar(), element.getToolBar());
            assertSame(element.getToolBar(), pane.compareBox().getParent());
            assertTrue(element.getToolBar().getStyleClass().contains("git-history-bar-embedded"));
            // Of the file alone: its commits over the diff, as the History of an editor is.
            assertTrue(pane.isOfFile() && pane.isDiffMode());
            // Search Git History opens Show History on the file, in a tab of its own.
            pane.searchHistoryLink().fire();
            assertEquals(1, GitHistoryViewTest.Content.OPENED.size());
            assertEquals("Show History - App.java", GitHistoryViewTest.Content.OPENED.get(0).getTitle());
            assertEquals(List.of(pane), holder.getChildren());
            assertSame("the same node each time", holder, element.getNode());

            // Hidden and shown again: the same history.
            element.componentHidden();
            element.componentShowing();
            assertSame(pane, element.pane());

            element.componentClosed();
            assertNull(element.pane());
            assertNull(element.getToolBar());
            assertFalse(holder.getChildren().contains(pane));

            // Closed is closed: not read again.
            element.componentShowing();
            assertNull(element.pane());
        });
    }

    @Test
    public void aFileInNoWorkingTreeSaysSoUntilItIsInOne() throws Exception {
        Path plain = temp.newFolder("plain").toPath().toRealPath();
        File outside = plain.resolve("Notes.txt").toFile();
        Files.writeString(outside.toPath(), "notes");
        FileObject file = FileUtil.toFileObject(outside);
        GitHistoryElement element = JavaFxTestSupport.onFx(() -> new GitHistoryElement(Lookups.fixed(file)));

        JavaFxTestSupport.onFx(() -> {
            element.componentOpened();
            element.componentShowing();
            assertNull(element.pane());
            assertNull("no history, no bar", element.getToolBar());
            StackPane holder = (StackPane) element.getNode();
            assertEquals(1, holder.getChildren().size());
            assertEquals("This file is not in a Git repository", ((Label) holder.getChildren().get(0)).getText());
            // Focus is asked for without a history to give it to.
            element.requestFocus();
        });

        // The folder becomes a repository: the view shown again has its history.
        Files.createDirectories(plain.resolve(".git"));
        JavaFxTestSupport.onFx(() -> {
            element.componentHidden();
            element.componentShowing();
            assertNotNull(element.pane());
            element.componentClosed();
        });

        // A view of no file at all - a context with none - shows no history and does not fail.
        JavaFxTestSupport.onFx(() -> {
            GitHistoryElement empty = new GitHistoryElement(Lookup.EMPTY);
            empty.componentOpened();
            empty.componentShowing();
            assertNull(empty.pane());
            empty.componentClosed();
        });
    }

    @Test
    public void showHistoryOfAFileOpensItsTabOnTheHistoryWhereItHasOne() throws Exception {
        FileObject file = FileUtil.toFileObject(source);
        FileObject folder = FileUtil.toFileObject(source.getParentFile());

        JavaFxTestSupport.onFx(() -> GitHistoryView.show(file));

        assertEquals(List.of(file.getPath() + " " + GitHistoryElement.ID), Elements.ASKED);
        assertTrue("no tab of its own", GitHistoryViewTest.Content.OPENED.isEmpty());

        // A folder has no editor tab: its history is in a tab of its own, as it was.
        Elements.ASKED.clear();
        JavaFxTestSupport.onFx(() -> GitHistoryView.show(folder));

        assertTrue(Elements.ASKED.isEmpty());
        assertEquals(1, GitHistoryViewTest.Content.OPENED.size());

        // And so has a file whose tab has no History to show.
        Elements.has = false;
        JavaFxTestSupport.onFx(() -> GitHistoryView.show(file));

        assertEquals(1, Elements.ASKED.size());
        assertEquals(2, GitHistoryViewTest.Content.OPENED.size());
        assertEquals("Show History - App.java", GitHistoryViewTest.Content.OPENED.get(1).getTitle());
    }

    /** An editor area whose tabs have elements, or have none: keeps what it was asked to open. */
    public static final class Elements extends GitHistoryViewTest.Content {

        static final List<String> ASKED = new ArrayList<>();
        static volatile boolean has = true;

        @Override
        public boolean openElement(FileObject file, String elementId) {
            ASKED.add(file.getPath() + " " + elementId);
            return has;
        }
    }
}
