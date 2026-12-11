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
package org.netbeans.modules.nbfx.ide.usages.ui;

import java.io.IOException;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import java.util.prefs.Preferences;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TabPane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.netbeans.api.nbfx.progress.Cancellation;
import org.netbeans.api.nbfx.usages.EnclosingElement;
import org.netbeans.api.nbfx.usages.QueryOptions;
import org.netbeans.api.nbfx.usages.SearchTarget;
import org.netbeans.api.nbfx.usages.Usage;
import org.netbeans.api.nbfx.usages.UsageContext;
import org.netbeans.api.nbfx.usages.UsageSources;
import org.netbeans.modules.nbfx.ide.usages.model.UsagesModel;
import org.netbeans.modules.nbfx.ide.usages.query.UsagesQuery;
import org.netbeans.modules.nbfx.platform.theme.NbfxTheme;
import org.netbeans.modules.nbfx.test.fx.JavaFxTestSupport;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.util.NbPreferences;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Verifies the tabs of the queries inside the Usages view on the headless JavaFX toolkit. They
 * are a {@code ViewTabPane}, which is tested by itself: here, that the view it is in is no smaller
 * for it than what its selected tab shows, and follows what that comes to need.
 */
public class UsagesViewTabsTest {

    private final UsagesModel model = new UsagesModel();
    private Preferences preferences;

    @Before
    public void settingsOfItsOwn() {
        // Not those of the module: nothing of a session before is restored, nothing is left for one after.
        preferences = NbPreferences.root().node("test/UsagesViewTabsTest/" + System.nanoTime());
    }

    @After
    public void hideWindows() throws Exception {
        JavaFxTestSupport.onFx(() -> {
            for (UsagesQuery query : List.copyOf(model.getQueries())) {
                model.remove(query);
            }
        });
        JavaFxTestSupport.hideWindows();
        NbfxTheme.dispose();
        preferences.removeNode();
    }

    @Test
    public void theViewIsNoSmallerThanWhatItsSelectedTabShowsUnderTheHeaderOfItsTabs() throws Exception {
        // No registry of projects: nothing to wait for, and nothing saved to look for again.
        UsagesView view = JavaFxTestSupport.onFx(() -> new UsagesView(model, new UsagesSettings(preferences), null));
        SplitPane split = JavaFxTestSupport.onFx(() -> {
            // As it is docked: under what is above it, with a divider that can be dragged down.
            SplitPane docked = new SplitPane(new StackPane(), view);
            docked.setOrientation(Orientation.VERTICAL);
            Stage stage = new Stage();
            Scene scene = new Scene(docked, 900, 600);
            NbfxTheme.apply(scene);
            stage.setScene(scene);
            stage.show();
            docked.applyCss();
            docked.layout();
            return docked;
        });
        TabPane tabs = JavaFxTestSupport.onFx(() -> tabs(view));
        JavaFxTestSupport.onFx(() -> {
            // With no query, the tabs are not shown and take no room: the view is as small as
            // what it says instead.
            assertFalse(tabs.isVisible());
            assertFalse(tabs.isManaged());
            Node said = view.lookup(".label");
            assertTrue(said.isVisible());
            assertEquals(said.minHeight(-1), view.minHeight(-1), 1);
            assertEquals(said.minWidth(-1), view.minWidth(-1), 1);
        });

        Region first = JavaFxTestSupport.onFx(() -> {
            model.getQueries().add(usagesOf("First"));
            split.applyCss();
            split.layout();
            assertTrue(tabs.isVisible());
            assertEquals(1, tabs.getTabs().size());
            Region shown = (Region) tabs.getSelectionModel().getSelectedItem().getContent();
            // Its tool bar and what it found, side by side: that takes some width at the least,
            // and the view is no narrower.
            assertTrue(tabs.isManaged());
            double least = shown.minWidth(-1);
            assertTrue(least + "", least > 0);
            assertEquals(least, tabs.minWidth(-1), 0.5);
            // Nor any wider, for what it said with nothing to show: that is hidden by now.
            assertEquals(least, view.minWidth(-1), 0.5);
            // As high as it is given, by itself. Were it to need some height where it is:
            shown.setMinHeight(90);
            return shown;
        });
        // The view is told a step later, as the content is laid out by the skin and not by the tabs.
        JavaFxTestSupport.onFx(() -> {
            // One alone: the header of its tab is hidden, and not counted.
            assertEquals(0, header(tabs), 0.5);
            assertEquals(90, view.minHeight(-1), 0.5);
        });

        Region second = JavaFxTestSupport.onFx(() -> {
            // Two: each under the header of the tabs, which is there by now.
            model.getQueries().add(usagesOf("Second"));
            split.applyCss();
            split.layout();
            assertEquals(2, tabs.getTabs().size());
            Region shown = (Region) tabs.getSelectionModel().getSelectedItem().getContent();
            assertTrue(shown != first);
            assertTrue(header(tabs) + "", header(tabs) > 0);
            // No height of its own asked for: the view asks for the header, and no more than that.
            assertEquals(tabs.getInsets().getTop() + header(tabs) + shown.minHeight(-1), tabs.minHeight(-1), 1);
            shown.setMinHeight(120);
            return shown;
        });
        JavaFxTestSupport.onFx(() -> {
            double above = tabs.getInsets().getTop() + header(tabs);
            assertEquals(above + 120, view.minHeight(-1), 1);
            // The divider dragged to the end leaves the view that much, and what it shows its own.
            split.setDividerPositions(0.999);
            split.layout();
            assertTrue(view.getHeight() + "", view.getHeight() >= above + 119 && view.getHeight() < above + 132);
            assertTrue(second.getHeight() + "", second.getHeight() >= 119.5);

            // Another tab is measured by what it shows, at once.
            tabs.getSelectionModel().select(0);
            assertEquals(above + 90, view.minHeight(-1), 1);
            // And the one shown that comes to need more where it is, a step later.
            first.setMinHeight(200);
        });
        JavaFxTestSupport.onFx(() -> { });
        double grown = JavaFxTestSupport.onFx(() -> tabs.getInsets().getTop() + header(tabs) + 200);
        assertEquals(grown, JavaFxTestSupport.onFx(() -> view.minHeight(-1)), 1);
        // With nothing laid out by hand: the split is told, and makes the room.
        for (int i = 0; i < 100 && JavaFxTestSupport.onFx(view::getHeight) < grown - 1; i++) {
            Thread.sleep(30);
        }
        assertTrue(JavaFxTestSupport.onFx(view::getHeight) + "", JavaFxTestSupport.onFx(view::getHeight) >= grown - 1);
    }

    /** How high the header of the tabs is; none while it is hidden. */
    private static double header(TabPane tabs) {
        Node header = tabs.lookup(".tab-header-area");
        return header == null ? 0 : header.prefHeight(-1);
    }

    private static TabPane tabs(UsagesView view) {
        return (TabPane) view.lookup(".tab-pane");
    }

    /** A query for the usages of a class {@code name} that has none: it finds nothing, and reads no disk. */
    private static UsagesQuery usagesOf(String name) {
        FileObject file;
        try {
            file = FileUtil.createMemoryFileSystem().getRoot().createData(name + ".java");
        } catch (IOException ex) {
            throw new AssertionError(ex);
        }
        SearchTarget target = new SearchTarget() {
            @Override
            public FileObject getFile() {
                return file;
            }

            @Override
            public int getOffset() {
                return 0;
            }

            @Override
            public String getSimpleName() {
                return name;
            }

            @Override
            public String getDisplayName() {
                return name;
            }

            @Override
            public boolean isFilterable() {
                return false;
            }

            @Override
            public Search newSearch(UsageSources sources, boolean searchComments) {
                return new Search() {
                    @Override
                    public boolean targetExists() {
                        return true;
                    }

                    @Override
                    public void run(Cancellation cancellation, Consumer<List<Usage>> sink, DoubleConsumer progress) {
                        // Used nowhere.
                    }
                };
            }
        };
        UsageSources nowhere = new UsageSources() {
            @Override
            public Set<FileObject> roots() {
                return Set.of();
            }

            @Override
            public Set<FileObject> files() {
                return Set.of();
            }

            @Override
            public boolean accepts(FileObject asked) {
                return false;
            }

            @Override
            public FileObject rootOf(FileObject asked) {
                return null;
            }

            @Override
            public String packageNameOf(FileObject asked) {
                return "";
            }

            @Override
            public String textOf(FileObject asked) {
                return "";
            }

            @Override
            public UsageContext contextOf(FileObject asked, List<EnclosingElement> enclosing) {
                return null;
            }
        };
        return UsagesQuery.start(target, nowhere, QueryOptions.DEFAULT);
    }
}
