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
package org.netbeans.modules.nbfx.ide.search.ui;

import java.util.List;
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
import org.netbeans.modules.nbfx.ide.search.model.FindModel;
import org.netbeans.modules.nbfx.ide.search.query.SearchCriteria;
import org.netbeans.modules.nbfx.ide.search.query.SearchScope;
import org.netbeans.modules.nbfx.ide.search.query.TextPattern;
import org.netbeans.modules.nbfx.platform.theme.NbfxTheme;
import org.netbeans.modules.nbfx.test.fx.JavaFxTestSupport;
import org.openide.util.NbPreferences;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Verifies the tabs of the searches inside the Search view on the headless JavaFX toolkit. They
 * are a {@code ViewTabPane}, which is tested by itself: here, that the view it is in is no smaller
 * for it than what its selected tab shows, and follows what that comes to need.
 */
public class SearchViewTabsTest {

    private final FindModel model = new FindModel();
    private Preferences preferences;

    @Before
    public void settingsOfItsOwn() {
        // Not those of the module: nothing of a session before is restored, nothing is left for one after.
        preferences = NbPreferences.root().node("test/SearchViewTabsTest/" + System.nanoTime());
    }

    @After
    public void hideWindows() throws Exception {
        JavaFxTestSupport.onFx(() -> {
            model.removeAll();
        });
        JavaFxTestSupport.hideWindows();
        NbfxTheme.dispose();
        preferences.removeNode();
    }

    @Test
    public void theViewIsNoSmallerThanWhatItsSelectedTabShowsUnderTheHeaderOfItsTabs() throws Exception {
        // No registry of projects: nothing to wait for, and nothing saved to search again.
        SearchView view = JavaFxTestSupport.onFx(() -> new SearchView(model, new FindSettings(preferences), null));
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
            // With no search, the tabs are not shown and take no room: the view is as small as
            // what it says instead.
            assertFalse(tabs.isVisible());
            assertFalse(tabs.isManaged());
            Node said = view.lookup(".label");
            assertTrue(said.isVisible());
            assertEquals(said.minHeight(-1), view.minHeight(-1), 1);
            assertEquals(said.minWidth(-1), view.minWidth(-1), 1);
        });

        Region first = JavaFxTestSupport.onFx(() -> {
            model.find(nowhere("first"), true);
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
            model.find(nowhere("second"), true);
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

    private static TabPane tabs(SearchView view) {
        return view.tabs();
    }

    /** A search for {@code text} in no folder at all: it finds nothing, and reads no disk. */
    private static SearchCriteria nowhere(String text) {
        return SearchCriteria.of(TextPattern.literal(text), new SearchScope.Folders(List.of()));
    }
}
