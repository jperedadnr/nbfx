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
package org.netbeans.modules.nbfx.platform.output;

import org.netbeans.modules.nbfx.test.fx.JavaFxTestSupport;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import javafx.css.PseudoClass;
import javafx.event.Event;
import javafx.event.EventType;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Labeled;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tab;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.junit.Test;
import org.netbeans.api.nbfx.actions.KeyMap;
import org.netbeans.api.nbfx.icons.ThemedImageView;
import org.netbeans.api.nbfx.output.ConsolePanel;
import org.netbeans.api.nbfx.output.ConsoleRun;
import org.netbeans.api.nbfx.output.OutputConsole;
import org.netbeans.api.nbfx.output.OutputKind;
import org.netbeans.modules.nbfx.platform.theme.NbfxTheme;
import org.openide.util.RequestProcessor;
import org.openide.util.test.MockLookup;

/**
 * Verifies the Output view on the headless JavaFX toolkit: a tab per console, styled as the panes
 * of the main window, showing the console text; the tool bar following the selected console's
 * re-run and stop actions; closing a tab forgetting its console.
 */
public class OutputViewTest {

    @Test
    public void everyConsoleGetsATabShowingItsText() throws Exception {
        JavaFxTestSupport.onFx(() -> {
            ConsoleRegistry output = new ConsoleRegistry();
            output.console("Build").append("before the view\n");
            OutputView view = new OutputView(output, new OutputSettings());

            output.console("Run").append("run:\nBUILD SUCCESSFUL\n");
            output.console("Build").append("after");

            assertTrue(view.tabs().getStyleClass().contains("nbfx-tab-pane"));
            assertEquals(2, view.tabs().getTabs().size());
            Tab build = view.tabs().getTabs().get(0);
            Tab run = view.tabs().getTabs().get(1);
            assertEquals("Build", build.getText());
            assertEquals("before the view\nafter", ((ConsolePane) build.getContent()).shownText());
            assertEquals("Run", run.getText());
            assertEquals("run:\nBUILD SUCCESSFUL\n", ((ConsolePane) run.getContent()).shownText());
            assertSame(run, view.tabs().getSelectionModel().getSelectedItem());

            output.console("Build").show();
            assertSame(build, view.tabs().getSelectionModel().getSelectedItem());

            output.console("Run").clear();
            assertEquals("", ((ConsolePane) run.getContent()).shownText());
            return null;
        });
    }

    /** Each stretch of a line is drawn as the kind it was appended as, each kind in its theme colour. */
    @Test
    public void textIsColouredByKind() throws Exception {
        JavaFxTestSupport.onFx(() -> {
            ConsoleRegistry output = new ConsoleRegistry();
            OutputView view = new OutputView(output, new OutputSettings());
            ConsolePanel build = output.console("Build");
            build.append("run:\n", OutputKind.MUTED);
            build.append("compiling ");
            build.append("failed\n", OutputKind.ERROR);
            build.append("\nBUILD SUCCESSFUL", OutputKind.SUCCESS);
            ConsoleTextModel model = ((ConsolePane) view.tabs().getTabs().get(0).getContent()).textModel();

            assertEquals(List.of(new ConsoleLines.Segment("run:", OutputKind.MUTED)), model.segments(0));
            assertEquals(List.of(new ConsoleLines.Segment("compiling ", OutputKind.NORMAL),
                    new ConsoleLines.Segment("failed", OutputKind.ERROR)), model.segments(1));
            assertEquals(List.of(new ConsoleLines.Segment("BUILD SUCCESSFUL", OutputKind.SUCCESS)), model.segments(3));
            // The paragraphs the area draws: a segment per stretch, and one for an empty line.
            assertEquals(1, model.getParagraph(0).getSegmentCount());
            assertEquals(2, model.getParagraph(1).getSegmentCount());
            assertEquals(1, model.getParagraph(2).getSegmentCount());
            assertEquals("failed", model.getParagraph(1).getSegment(1).getText());
            return null;
        });
    }

    /** Every kind has its own theme token; the theme module's test checks that each has a default. */
    @Test
    public void everyKindHasAThemeToken() {
        Set<String> seen = new HashSet<>();
        for (OutputKind kind : OutputKind.values()) {
            String token = ConsoleTextModel.token(kind);
            assertTrue(token, token.startsWith("-nbfx-output-"));
            assertTrue(token, seen.add(token));
        }
    }

    @Test
    public void toolBarFollowsTheSelectedConsole() throws Exception {
        JavaFxTestSupport.onFx(() -> {
            ConsoleRegistry output = new ConsoleRegistry();
            OutputView view = new OutputView(output, new OutputSettings());
            assertTrue(view.rerunButton().isDisable());
            assertTrue(view.stopButton().isDisable());

            AtomicInteger reruns = new AtomicInteger();
            AtomicInteger stops = new AtomicInteger();
            ConsolePanel run = output.console("Run");
            run.setRerun(reruns::incrementAndGet);
            assertFalse(view.rerunButton().isDisable());
            assertTrue(view.stopButton().isDisable());

            // Running: it can be stopped, not started again.
            ConsoleRun first = run.startRun(stops::incrementAndGet);
            assertTrue(view.rerunButton().isDisable());
            assertFalse(view.stopButton().isDisable());
            view.stopButton().fire();
            assertEquals(1, stops.get());

            // The next run starts before the first one reports its end: Stop stays.
            ConsoleRun second = run.startRun(stops::incrementAndGet);
            first.finish();
            assertFalse(view.stopButton().isDisable());
            assertTrue(view.rerunButton().isDisable());

            second.finish();
            assertTrue(view.stopButton().isDisable());
            view.rerunButton().fire();
            assertEquals(1, reruns.get());

            // A run that cannot be stopped is still a run.
            ConsoleRun unstoppable = run.startRun(null);
            assertTrue(view.stopButton().isDisable());
            assertTrue(view.rerunButton().isDisable());
            unstoppable.finish();

            // Another console is selected: it has nothing to run again.
            output.console("Debug");
            assertTrue(view.rerunButton().isDisable());
            view.tabs().getSelectionModel().select(0);
            assertFalse(view.rerunButton().isDisable());
            return null;
        });
    }

    @Test
    public void closingATabForgetsItsConsole() throws Exception {
        JavaFxTestSupport.onFx(() -> {
            ConsoleRegistry output = new ConsoleRegistry();
            OutputView view = new OutputView(output, new OutputSettings());
            ConsoleModel run = output.console("Run");
            run.append("first");
            assertTrue(view.tabs().isVisible());

            output.close(run);

            assertTrue(view.tabs().getTabs().isEmpty());
            assertFalse(view.tabs().isVisible());
            assertTrue(view.rerunButton().isDisable());

            output.console("Run").append("second");
            assertEquals(1, view.tabs().getTabs().size());
            assertEquals("second", ((ConsolePane) view.tabs().getTabs().get(0).getContent()).shownText());
            return null;
        });
    }

    /** One console: no inner tab header, and the Output tab is titled after the console, as NetBeans. */
    @Test
    public void aSingleConsoleIsNamedByTheOutputTab() throws Exception {
        PseudoClass single = PseudoClass.getPseudoClass("single");
        JavaFxTestSupport.onFx(() -> {
            ConsoleRegistry output = new ConsoleRegistry();
            OutputView view = new OutputView(output, new OutputSettings());
            assertEquals("Output", view.titleProperty().get());
            assertFalse(view.tabs().getPseudoClassStates().contains(single));

            ConsoleModel run = output.console("Run (mavenproject5)");
            assertEquals("Output - Run (mavenproject5)", view.titleProperty().get());
            assertTrue(view.tabs().getPseudoClassStates().contains(single));

            ConsoleModel build = output.console("Build (mavenproject5)");
            assertEquals("Output", view.titleProperty().get());
            assertFalse(view.tabs().getPseudoClassStates().contains(single));

            output.close(run);
            assertEquals("Output - Build (mavenproject5)", view.titleProperty().get());
            assertTrue(view.tabs().getPseudoClassStates().contains(single));

            output.close(build);
            assertEquals("Output", view.titleProperty().get());
            return null;
        });
    }

    /** The tab's own close button, as the user presses it, forgets the console as closing it any other way does. */
    @Test
    public void theTabCloseButtonForgetsTheConsole() throws Exception {
        JavaFxTestSupport.onFx(() -> {
            ConsoleRegistry output = new ConsoleRegistry();
            OutputView view = new OutputView(output, new OutputSettings());
            Stage stage = new Stage();
            stage.setScene(themed(new Scene(view, 400, 300)));
            stage.show();
            ConsoleModel run = output.console("Run");
            run.setRerun(() -> {
            });
            output.console("Build");
            try {
                view.applyCss();
                view.layout();
                Tab tab = view.tabs().getTabs().get(0);
                ConsolePane pane = (ConsolePane) tab.getContent();
                Node close = view.tabs().lookupAll(".tab").stream()
                        .filter(header -> header.lookup(".tab-label") instanceof Labeled label
                                && "Run".equals(label.getText()))
                        .map(header -> header.lookup(".tab-close-button"))
                        .findFirst().orElseThrow();
                for (EventType<MouseEvent> type : List.of(MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED)) {
                    Event.fireEvent(close, new MouseEvent(type, 2, 2, 2, 2, MouseButton.PRIMARY, 1,
                            false, false, false, false, type == MouseEvent.MOUSE_PRESSED, false, false,
                            false, false, false, null));
                }

                assertEquals(1, view.tabs().getTabs().size());
                assertEquals("Build", view.tabs().getTabs().get(0).getText());
                assertEquals(List.of(output.console("Build")), output.consoles());
                assertNull(run.rerunProperty().get());
                // The closed console is no longer shown: what its activity still writes goes nowhere.
                run.append("late");
                assertEquals("", pane.shownText());
            } finally {
                stage.hide();
            }
            return null;
        });
    }

    /**
     * The view shows the platform's consoles whatever the Lookup holds as the console service -
     * nothing yet, or somebody else's - and whenever it is created.
     */
    @Test
    public void theViewDoesNotDependOnTheServiceInTheLookup() throws Exception {
        String name = "OutputViewTest-" + System.nanoTime();
        try {
            MockLookup.setInstances();
            OutputView view = JavaFxTestSupport.onFx(() -> (OutputView) new OutputViewProvider().getView());
            MockLookup.setInstances((OutputConsole) (id, consoleName) -> {
                throw new AssertionError("the view must not ask a foreign service for consoles");
            });

            JavaFxTestSupport.onFx(() -> {
                ConsoleModel console = ConsoleRegistry.getDefault().console(name);
                console.append("platform console");
                Tab tab = view.tabs().getTabs().stream()
                        .filter(candidate -> name.equals(candidate.getText()))
                        .findFirst().orElseThrow();
                assertEquals("platform console", ((ConsolePane) tab.getContent()).shownText());
                ConsoleRegistry.getDefault().close(console);
                return null;
            });
        } finally {
            MockLookup.setInstances();
        }
    }

    /** A new theme on the scene rebuilds the paragraphs, whose colours the area resolved under the old one. */
    @Test
    public void aThemeSwitchRestylesTheText() throws Exception {
        JavaFxTestSupport.onFx(() -> {
            ConsoleRegistry output = new ConsoleRegistry();
            OutputView view = new OutputView(output, new OutputSettings());
            Stage stage = new Stage();
            Scene scene = themed(new Scene(view, 400, 300));
            stage.setScene(scene);
            stage.show();
            output.console("Run").append("some output");
            ConsolePane pane = (ConsolePane) view.tabs().getTabs().get(0).getContent();
            AtomicInteger restyles = new AtomicInteger();
            pane.textArea().getModel().addListener(change -> {
                if (!change.isEdit()) {
                    restyles.incrementAndGet();
                }
            });
            try {
                scene.getProperties().put(NbfxTheme.THEME_URL_KEY, "file:/theme/dark.css");
                assertEquals(1, restyles.get());
            } finally {
                stage.hide();
            }
            return null;
        });
    }

    /** The tool bar icons have a drawing for dark themes next to the one for light themes. */
    @Test
    public void toolBarIconsAreThemed() throws Exception {
        JavaFxTestSupport.onFx(() -> {
            OutputView view = new OutputView(new ConsoleRegistry(), new OutputSettings());

            assertEquals(4, view.toolBarButtons().size());
            for (Button button : view.toolBarButtons()) {
                assertTrue(button.getGraphic() instanceof ThemedImageView);
                ThemedImageView icon = (ThemedImageView) button.getGraphic();
                assertNotNull(icon.getLightImage());
                assertNotNull("no dark drawing for " + button.getTooltip().getText(), icon.getDarkImage());
                assertNotEquals(icon.getLightImage().getUrl(), icon.getDarkImage().getUrl());
            }
            return null;
        });
    }

    /** Save As writes the whole console text, off the JavaFX Application Thread. */
    @Test
    public void saveAsWritesTheConsoleText() throws Exception {
        Path file = Files.createTempFile("nbfx-output", ".txt");
        try {
            RequestProcessor.Task task = JavaFxTestSupport.onFx(() -> {
                ConsoleRegistry output = new ConsoleRegistry();
                OutputView view = new OutputView(output, new OutputSettings());
                output.console("Run").append("run:\nBUILD SUCCESSFUL\n");
                return ((ConsolePane) view.tabs().getTabs().get(0).getContent()).saveTo(file);
            });
            task.waitFinished();

            assertEquals("run:\nBUILD SUCCESSFUL\n", Files.readString(file));
        } finally {
            Files.deleteIfExists(file);
        }
    }

    /** Focus in the console text marks the tab pane active, as focus on its tab header does. */
    @Test
    public void focusInTheTextMarksTheTabsActive() throws Exception {
        PseudoClass active = PseudoClass.getPseudoClass("active");
        JavaFxTestSupport.onFx(() -> {
            ConsoleRegistry output = new ConsoleRegistry();
            OutputView view = new OutputView(output, new OutputSettings());
            Button elsewhere = new Button();
            Stage stage = new Stage();
            stage.setScene(themed(new Scene(new VBox(elsewhere, view), 400, 300)));
            stage.show();
            output.console("Run").append("some output");
            ConsolePane pane = (ConsolePane) view.tabs().getTabs().get(0).getContent();
            try {
                elsewhere.requestFocus();
                assertFalse(view.tabs().getPseudoClassStates().contains(active));

                pane.textArea().requestFocus();
                assertTrue(pane.textArea().isFocused());
                assertTrue(view.tabs().getPseudoClassStates().contains(active));

                elsewhere.requestFocus();
                assertFalse(view.tabs().getPseudoClassStates().contains(active));
            } finally {
                stage.hide();
            }
            return null;
        });
    }

    /** The keys of NetBeans' Output window, with the platform's shortcut modifier. */
    @Test
    public void keysActOnTheConsole() throws Exception {
        JavaFxTestSupport.onFx(() -> {
            ConsoleRegistry output = new ConsoleRegistry();
            OutputSettings settings = new OutputSettings();
            OutputView view = new OutputView(output, settings);
            ConsolePanel run = output.console("Run");
            run.append("some output");
            ConsolePane pane = (ConsolePane) view.tabs().getTabs().get(0).getContent();

            press(pane, KeyCode.R);
            assertTrue(settings.wrapTextProperty().get());
            assertTrue(pane.textArea().isWrapText());

            press(pane, KeyCode.UP);
            assertEquals(OutputSettings.DEFAULT_FONT_SIZE + 1, settings.fontSizeProperty().get(), 0);
            press(pane, KeyCode.DOWN);
            assertEquals(OutputSettings.DEFAULT_FONT_SIZE, settings.fontSizeProperty().get(), 0);

            press(pane, KeyCode.L);
            assertEquals("", run.text());
            assertEquals("", pane.shownText());

            press(pane, KeyCode.F4);
            assertTrue(view.tabs().getTabs().isEmpty());
            return null;
        });
    }

    /** The shortcuts are the keymap's: a shortcut the user changed replaces the default one. */
    @Test
    public void keysFollowTheKeymap() throws Exception {
        Map<String, KeyCombination> overrides = new HashMap<>();
        MockLookup.setInstances(new KeyMap() {
            @Override
            public KeyCombination accelerator(String actionId, KeyCombination defaultAccelerator) {
                return overrides.containsKey(actionId) ? overrides.get(actionId) : defaultAccelerator;
            }

            @Override
            public void setAccelerator(String actionId, KeyCombination accelerator) {
                overrides.put(actionId, accelerator);
            }

            @Override
            public void reset(String actionId) {
                overrides.remove(actionId);
            }

            @Override
            public Map<String, KeyCombination> overrides() {
                return overrides;
            }
        });
        try {
            JavaFxTestSupport.onFx(() -> {
                ConsoleRegistry output = new ConsoleRegistry();
                OutputSettings settings = new OutputSettings();
                OutputView view = new OutputView(output, settings);
                output.console("Run").append("some output");
                ConsolePane pane = (ConsolePane) view.tabs().getTabs().get(0).getContent();

                overrides.put(OutputCommands.WRAP_TEXT.getId(), new KeyCodeCombination(KeyCode.W, KeyCombination.SHORTCUT_DOWN));
                press(pane, KeyCode.R);
                assertFalse(settings.wrapTextProperty().get());
                press(pane, KeyCode.W);
                assertTrue(settings.wrapTextProperty().get());

                // The user removed the shortcut.
                overrides.put(OutputCommands.CLEAR.getId(), null);
                press(pane, KeyCode.L);
                assertEquals("some output", pane.shownText());
                return null;
            });
        } finally {
            MockLookup.setInstances();
        }
    }

    /** The commands the Keymap options list act on the console that has the focus, and only then. */
    @Test
    public void commandsActOnTheFocusedConsole() throws Exception {
        JavaFxTestSupport.onFx(() -> {
            ConsoleRegistry output = new ConsoleRegistry();
            OutputView view = new OutputView(output, new OutputSettings());
            Button elsewhere = new Button();
            Stage stage = new Stage();
            stage.setScene(themed(new Scene(new VBox(elsewhere, view), 400, 300)));
            stage.show();
            ConsolePanel run = output.console("Run");
            run.append("some output");
            ConsolePane pane = (ConsolePane) view.tabs().getTabs().get(0).getContent();
            try {
                assertTrue(new OutputCommandsProvider().createCommands().containsAll(OutputCommands.all()));

                elsewhere.requestFocus();
                assertTrue(OutputCommands.CLEAR.isDisabled());
                OutputCommands.CLEAR.run();
                assertEquals("some output", run.text());

                pane.textArea().requestFocus();
                assertFalse(OutputCommands.CLEAR.isDisabled());
                OutputCommands.CLEAR.run();
                assertEquals("", run.text());

                OutputCommands.CLOSE.run();
                assertTrue(view.tabs().getTabs().isEmpty());
                assertTrue(OutputCommands.CLOSE.isDisabled());
            } finally {
                stage.hide();
            }
            return null;
        });
    }

    /** Gives the scene the theme, as the application does: output.css only names theme tokens. */
    private static Scene themed(Scene scene) {
        NbfxTheme.apply(scene);
        return scene;
    }

    /** Presses {@code code} with the shortcut modifier, whichever key the platform uses for it. */
    private static void press(ConsolePane pane, KeyCode code) {
        boolean meta = new KeyCodeCombination(code, KeyCombination.SHORTCUT_DOWN)
                .match(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, true));
        Event.fireEvent(pane.textArea(),
                new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, !meta, false, meta));
    }

    @Test
    public void fontSizeAndWrapAreSharedByTheConsoles() throws Exception {
        JavaFxTestSupport.onFx(() -> {
            OutputSettings settings = new OutputSettings();
            settings.fontSizeProperty().set(OutputSettings.MAX_FONT_SIZE - 1);

            settings.largerFont();
            settings.largerFont();
            assertEquals(OutputSettings.MAX_FONT_SIZE, settings.fontSizeProperty().get(), 0);

            settings.fontSizeProperty().set(OutputSettings.MIN_FONT_SIZE);
            settings.smallerFont();
            assertEquals(OutputSettings.MIN_FONT_SIZE, settings.fontSizeProperty().get(), 0);
            assertEquals("the preferences follow nbfx.<capability>.<key>", "nbfx/output", OutputSettings.NODE);
            return null;
        });
    }

    /**
     * The tabs of the consoles are a {@code ViewTabPane}, which is tested by itself: here, that the
     * view it is in is no smaller for it than the console shown, and follows what that needs.
     */
    @Test
    public void theViewIsNoSmallerThanTheConsoleOfItsSelectedTabUnderTheHeaderOfItsTabs() throws Exception {
        ConsoleRegistry output = JavaFxTestSupport.onFx(ConsoleRegistry::new);
        OutputView view = JavaFxTestSupport.onFx(() -> new OutputView(output, new OutputSettings()));
        SplitPane split = JavaFxTestSupport.onFx(() -> {
            // As it is docked: under what is above it, with a divider that can be dragged down.
            SplitPane docked = new SplitPane(new StackPane(), view);
            docked.setOrientation(Orientation.VERTICAL);
            Stage stage = new Stage();
            stage.setScene(themed(new Scene(docked, 900, 600)));
            stage.show();
            return docked;
        });
        JavaFxTestSupport.onFx(() -> {
            // With no console the tabs are hidden, and take no room: not that of their header.
            // The view is as small as what it says instead.
            split.applyCss();
            split.layout();
            assertFalse(view.tabs().isVisible());
            assertFalse(view.tabs().isManaged());
            assertEquals(view.emptyLabel().minHeight(-1), view.minHeight(-1), 1);
            assertEquals(view.emptyLabel().minWidth(-1), view.minWidth(-1), 1);

            output.console("Build").append("compiling\n");
            assertTrue(view.tabs().isManaged());
            assertFalse(view.emptyLabel().isManaged());
            split.applyCss();
            split.layout();
            Region build = (Region) view.tabs().getSelectionModel().getSelectedItem().getContent();
            double console = build.minHeight(-1);
            assertTrue(console + "", console > 0);
            // One console: the header of its tab is hidden, and not counted.
            assertEquals(0, header(view), 0.5);
            assertEquals(console, view.minHeight(-1), 0.5);
            // Beside the tool bar, in the width.
            assertEquals(view.getLeft().minWidth(-1) + build.minWidth(-1), view.minWidth(-1), 0.5);

            // Two: each under the header of the tabs, which is there by now.
            output.console("Run").append("run:\n");
            split.applyCss();
            split.layout();
            Region run = (Region) view.tabs().getSelectionModel().getSelectedItem().getContent();
            double header = header(view);
            assertTrue(header + "", header > 0);
            double least = view.tabs().getInsets().getTop() + header + run.minHeight(-1);
            assertEquals(least, view.minHeight(-1), 1);
            // The divider dragged to the end leaves the view that much, and the console its own.
            split.setDividerPositions(0.999);
            split.layout();
            assertTrue(view.getHeight() + "", view.getHeight() >= least - 1 && view.getHeight() < least + 12);
            assertTrue(run.getHeight() + "", run.getHeight() >= run.minHeight(-1) - 0.5);

            // Another tab is measured by what it shows.
            build.setMinHeight(90);
            assertEquals(least, view.minHeight(-1), 1);
            view.tabs().getSelectionModel().select(0);
            assertEquals(view.tabs().getInsets().getTop() + header + 90, view.minHeight(-1), 1);
            // And the console shown that comes to need more where it is, a step later.
            build.setMinHeight(150);
        });
        JavaFxTestSupport.onFx(() -> { });
        double grown = JavaFxTestSupport.onFx(() -> view.tabs().getInsets().getTop() + header(view) + 150);
        assertEquals(grown, JavaFxTestSupport.onFx(() -> view.minHeight(-1)), 1);
        // With nothing laid out by hand: the split is told, and makes the room.
        for (int i = 0; i < 100 && JavaFxTestSupport.onFx(view::getHeight) < grown - 1; i++) {
            Thread.sleep(30);
        }
        assertTrue(JavaFxTestSupport.onFx(view::getHeight) + "", JavaFxTestSupport.onFx(view::getHeight) >= grown - 1);
    }

    @Test
    public void withNoConsoleTheViewSaysSoAndHasNoToolBar() throws Exception {
        JavaFxTestSupport.onFx(() -> {
            ConsoleRegistry output = new ConsoleRegistry();
            OutputView view = new OutputView(output, new OutputSettings());
            Stage stage = new Stage();
            stage.setScene(themed(new Scene(view, 400, 300)));
            stage.show();
            view.applyCss();
            view.layout();

            // As the Search and Usages views with nothing to show: no tool bar, which acts on a console.
            assertNull(view.getLeft());
            view.toolBarButtons().forEach(button -> assertNull(button.getScene()));
            assertTrue(view.emptyLabel().isVisible());
            assertEquals("No output. Build or run a project to see its output here.", view.emptyLabel().getText());
            assertFalse(view.tabs().isVisible());
            assertEquals("Output", view.titleProperty().get());
            // Drawn on what it is docked in, as those two are: not on the canvas of the tool bar.
            assertTrue(view.getBackground() == null || view.getBackground().getFills().stream()
                    .allMatch(fill -> fill.getFill().equals(javafx.scene.paint.Color.TRANSPARENT)));

            // With a console, the tool bar is beside it, and nothing is said in its place.
            ConsoleModel run = output.console("Run");
            view.applyCss();
            view.layout();
            assertNotNull(view.getLeft());
            view.toolBarButtons().forEach(button -> assertNotNull(button.getScene()));
            assertFalse(view.emptyLabel().isVisible());
            assertTrue(view.tabs().isVisible());
            assertTrue(view.getLeft().getLayoutBounds().getWidth() > 0);
            assertTrue(view.getBackground().getFills().stream()
                    .noneMatch(fill -> fill.getFill().equals(javafx.scene.paint.Color.TRANSPARENT)));

            // And closed again, the last one: as before there was any.
            output.close(run);
            view.applyCss();
            view.layout();
            assertNull(view.getLeft());
            assertTrue(view.emptyLabel().isVisible());
            assertFalse(view.tabs().isVisible());
        });
    }

    /** How high the header of the tabs of the consoles is; none while it is hidden. */
    private static double header(OutputView view) {
        Node header = view.tabs().lookup(".tab-header-area");
        return header == null ? 0 : header.prefHeight(-1);
    }

    private static void assertSame(Object expected, Object actual) {
        org.junit.Assert.assertSame(expected, actual);
    }
}
