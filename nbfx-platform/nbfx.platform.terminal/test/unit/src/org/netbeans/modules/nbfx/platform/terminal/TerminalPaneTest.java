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
package org.netbeans.modules.nbfx.platform.terminal;

import org.netbeans.api.nbfx.execution.ExecutionDescriptor;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javafx.scene.Scene;
import javafx.scene.control.Tab;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCombination;
import javafx.stage.Stage;
import org.junit.After;
import org.junit.Test;
import org.netbeans.api.nbfx.actions.Command;
import org.netbeans.api.nbfx.actions.CommandsProvider;
import org.netbeans.api.nbfx.terminal.TerminalService;
import org.netbeans.modules.nbfx.test.fx.JavaFxTestSupport;
import org.openide.util.Lookup;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/** The terminals of the view: their tabs, their tool bar, and what the platform registers for them. */
public class TerminalPaneTest {

    private static final String ESC = "\u001B";

    /** What the pane asked to start, and what was asked of each. */
    private final List<Path> started = new ArrayList<>();
    private final List<TerminalSession> sessions = new ArrayList<>();
    private final List<String> closed = new ArrayList<>();
    private boolean failing;
    private TerminalPane pane;

    @After
    public void hide() throws InterruptedException {
        JavaFxTestSupport.hideWindows();
    }

    private TerminalSession start(Path directory) throws IOException {
        if (failing) {
            throw new IOException("no shell");
        }
        started.add(directory);
        TerminalSession session = new TerminalSession(80, 24, 10);
        session.attach(new TerminalSession.Connection() {
            @Override
            public void write(String text) {
            }

            @Override
            public void resize(int columns, int rows) {
            }

            @Override
            public void close() {
                closed.add(directory.getFileName().toString());
            }
        });
        sessions.add(session);
        return session;
    }

    private void show() throws InterruptedException {
        JavaFxTestSupport.onFx(() -> {
            pane = new TerminalPane(this::start, Path.of("/home/duke"));
            Stage stage = new Stage();
            stage.setScene(new Scene(pane, 600, 300));
            stage.show();
        });
        JavaFxTestSupport.flush();
    }

    private static boolean single(TerminalPane pane) {
        return pane.tabs().getPseudoClassStates().stream().anyMatch(state -> state.getPseudoClassName().equals("single"));
    }

    @Test
    public void aTerminalIsATabNamedByItsFolderAndOneAloneNamesTheView() throws Exception {
        show();
        JavaFxTestSupport.onFx(() -> {
            assertEquals("Terminal", pane.titleProperty().get());
            assertFalse("with no terminal the tabs are not shown", pane.tabs().isVisible());
            Tab first = pane.open(Path.of("/work/project"));
            assertEquals("project", first.getText());
            assertTrue(pane.tabs().isVisible());
            assertTrue("one terminal alone has no tab header", single(pane));
            assertEquals("Terminal - project", pane.titleProperty().get());
            Tab second = pane.open(Path.of("/work/other"));
            assertFalse(single(pane));
            assertEquals("Terminal", pane.titleProperty().get());
            assertSame("the terminal opened is in front", second, pane.tabs().getSelectionModel().getSelectedItem());
        });
        assertEquals(List.of(Path.of("/work/project"), Path.of("/work/other")), started);
    }

    @Test
    public void aTerminalIsNamedByWhatRunsInItOnceThatSaysItsName() throws Exception {
        show();
        JavaFxTestSupport.onFx(() -> {
            Tab tab = pane.open(Path.of("/work/project"));
            sessions.get(0).output(ESC + "]0;vim notes" + "\u0007");
            ((TerminalView) tab.getContent()).drawNow();
            assertEquals("vim notes", tab.getText());
            assertEquals("Terminal - vim notes", pane.titleProperty().get());
            sessions.get(0).output(ESC + "]0;" + "\u0007");
            ((TerminalView) tab.getContent()).drawNow();
            assertEquals("project", tab.getText());
        });
    }

    @Test
    public void theToolBarOpensAnotherTerminalInTheHomeFolderAndHasTheSettings() throws Exception {
        show();
        JavaFxTestSupport.onFx(() -> {
            pane.newTerminalButton().fire();
            pane.newTerminalButton().fire();
            assertEquals(2, pane.tabs().getTabs().size());
            assertEquals("duke", pane.tabs().getTabs().get(0).getText());
            assertEquals("the settings are a page of the Options window, where there is one",
                    org.netbeans.api.nbfx.options.OptionsDisplayer.getDefault() == null, pane.settingsButton().isDisabled());
            assertNotNull(pane.newTerminalButton().getTooltip());
            assertNotNull(pane.settingsButton().getTooltip());
        });
        assertEquals(List.of(Path.of("/home/duke"), Path.of("/home/duke")), started);
    }

    /** The menu of a terminal: New Tab, Copy, Paste, Select All, the three of Find, Larger Font, Smaller Font, Settings..., Set Title..., Clear, Close. */
    @Test
    public void theMenuOfATerminalOpensAnotherChangesTheFontAndClosesIt() throws Exception {
        show();
        JavaFxTestSupport.onFx(() -> {
            Tab tab = pane.open(Path.of("/work/project"));
            TerminalView view = (TerminalView) tab.getContent();
            List<String> items = view.contextMenu().getItems().stream()
                    .map(item -> item instanceof javafx.scene.control.SeparatorMenuItem ? "-" : item.getText()).toList();
            assertEquals(List.of("New Tab", "-", "Copy", "Paste", "Select All", "-", "Find...", "Find Next",
                    "Find Previous", "-",
                    "Larger Font", "Smaller Font", "Settings...", "-", "Set Title...", "Clear", "Close"), items);
            double width = view.cellWidth();
            view.contextMenu().getItems().get(10).fire();
            assertTrue("a larger font, a larger cell", view.cellWidth() > width);
            view.contextMenu().getItems().get(11).fire();
            assertEquals(width, view.cellWidth(), 0);
            view.contextMenu().getItems().get(0).fire();
            assertEquals(2, pane.tabs().getTabs().size());
            // A title given to a terminal names its tab.
            view.setTitle("server");
            assertEquals("server", tab.getText());
            view.contextMenu().getItems().get(16).fire();
            assertEquals(1, pane.tabs().getTabs().size());
            assertFalse(pane.tabs().getTabs().contains(tab));
        });
        assertEquals(List.of("project"), closed);
    }

    @Test
    public void closingATabEndsWhatRunsInItsTerminal() throws Exception {
        show();
        JavaFxTestSupport.onFx(() -> {
            pane.open(Path.of("/work/one"));
            Tab two = pane.open(Path.of("/work/two"));
            pane.open(Path.of("/work/three"));
            // The menu of a tab: Close Tab, Close All Tabs, Close Other Tabs.
            two.getContextMenu().getItems().get(0).fire();
            assertEquals(List.of("two"), closed);
            assertEquals(2, pane.tabs().getTabs().size());
            pane.tabs().getTabs().get(1).getContextMenu().getItems().get(2).fire();
            assertEquals(List.of("two", "one"), closed);
            pane.tabs().getTabs().get(0).getContextMenu().getItems().get(1).fire();
            assertEquals(List.of("two", "one", "three"), closed);
            assertFalse("with no terminal left the view says so", pane.tabs().isVisible());
            assertFalse("and can open another", pane.newTerminalButton().isDisabled());
            assertEquals("Terminal", pane.titleProperty().get());
        });
    }

    @Test
    public void aShellThatDoesNotStartLeavesATerminalThatSaysWhyAndEnterTriesAgain() throws Exception {
        show();
        JavaFxTestSupport.onFx(() -> {
            failing = true;
            Tab tab = pane.open(Path.of("/work/project"));
            TerminalView view = (TerminalView) tab.getContent();
            assertTrue(view.getSession().isEnded());
            String said = view.getSession().read(TerminalScreen::text);
            assertTrue(said, said.contains("no shell"));
            failing = false;
            view.fireEvent(new javafx.scene.input.KeyEvent(javafx.scene.input.KeyEvent.KEY_PRESSED, "", "",
                    KeyCode.ENTER, false, false, false, false));
            assertFalse(view.getSession().isEnded());
        });
        assertEquals(List.of(Path.of("/work/project")), started);
    }

    @Test
    public void theKeyboardIsForTheTerminalInFrontAndNotForItsTabs() throws Exception {
        show();
        Tab[] tab = new Tab[1];
        JavaFxTestSupport.onFx(() -> {
            tab[0] = pane.open(Path.of("/work/project"));
            assertFalse("the pane the view is docked in gives the keyboard to the terminal", pane.tabs().isFocusTraversable());
            // As a press on a tab header does.
            pane.tabs().requestFocus();
        });
        JavaFxTestSupport.flush();
        JavaFxTestSupport.onFx(() -> {
            assertTrue("the terminal has the keyboard", tab[0].getContent().isFocused());
            // A press in the terminal stays there: the tabs around it do not hear of it.
            boolean[] heard = {false};
            pane.tabs().addEventHandler(javafx.scene.input.MouseEvent.MOUSE_PRESSED, event -> heard[0] = true);
            TerminalView view = (TerminalView) tab[0].getContent();
            view.contextMenu().show(view, 10, 10);
            assertTrue(view.contextMenu().isShowing());
            view.fireEvent(new javafx.scene.input.MouseEvent(javafx.scene.input.MouseEvent.MOUSE_PRESSED, 5, 5, 5, 5,
                    javafx.scene.input.MouseButton.PRIMARY, 1, false, false, false, false, true, false, false, false,
                    false, false, null));
            assertFalse(heard[0]);
            assertFalse("a press in the terminal closes its menu", view.contextMenu().isShowing());
            assertTrue(view.isFocused());
        });
    }

    /** Closing the tab of the view ends its terminals, and the view shown again has a new one. */
    @Test
    public void theViewClosedEndsItsTerminalsAndShownAgainStartsANewOne() throws Exception {
        org.junit.Assume.assumeTrue("needs pseudo-terminals", TerminalViewProvider.isSupported());
        org.junit.Assume.assumeFalse("a shell of a POSIX system", System.getProperty("os.name").toLowerCase().contains("win"));
        TerminalViewProvider provider = TerminalViewProvider.instance();
        JavaFxTestSupport.onFx(() -> {
            TerminalPane shown = (TerminalPane) provider.getView();
            try {
                assertEquals("shown for the first time, a terminal", 1, shown.tabs().getTabs().size());
                TerminalSession first = ((TerminalView) shown.tabs().getTabs().get(0).getContent()).getSession();
                provider.viewClosed();
                assertEquals(0, shown.tabs().getTabs().size());
                provider.show();
                assertEquals(1, shown.tabs().getTabs().size());
                TerminalSession second = ((TerminalView) shown.tabs().getTabs().get(0).getContent()).getSession();
                assertTrue("another terminal", first != second);
            } finally {
                provider.viewClosed();
            }
        });
    }

    /** What the module registers: the service, and Window ▸ Terminal with its icon and Shortcut+9. */
    @Test
    public void thePlatformRegistersTheServiceAndTheCommandOfTheView() throws Exception {
        TerminalService service = Lookup.getDefault().lookup(TerminalService.class);
        assertNotNull("the terminal service is registered", service);
        assertEquals(TerminalViewProvider.isSupported(), service.isSupported());
        assertNotNull(TerminalViewProvider.instance());
        Command select = Lookup.getDefault().lookupAll(CommandsProvider.class).stream()
                .filter(TerminalCommandsProvider.class::isInstance)
                .flatMap(provider -> provider.createCommands().stream())
                .filter(command -> command.getId().equals(TerminalCommandsProvider.SELECT_TERMINAL))
                .findFirst().orElseThrow();
        assertEquals(KeyCombination.keyCombination("Shortcut+9"), select.getAccelerator());
        assertNotNull(JavaFxTestSupport.onFx(select::getIcon));
        assertNotNull("the icon of the tab", TerminalViewProvider.class.getResource("terminal.png"));
    }

    /** The terminal of a run has a tab of its own, which the next run with the same id takes. */
    @Test
    public void aRunHasATabThatTheSameRunTakesAgain() throws Exception {
        show();
        JavaFxTestSupport.onFx(() -> {
            pane.open(Path.of("/work/project"));
            int[] again = {0};
            DefaultTerminalRun first = new DefaultTerminalRun(null, new TerminalSession(80, 24, 100), true);
            Tab tab = pane.show(first, "demo\nRun", "Run demo", () -> again[0]++);
            assertEquals(2, pane.tabs().getTabs().size());
            assertEquals("Run demo", tab.getText());
            assertSame(tab, pane.tabs().getSelectionModel().getSelectedItem());
            TerminalView view = (TerminalView) tab.getContent();
            assertSame(first.session(), view.getSession());
            // Enter runs it again once it finished, and not before.
            view.fireEvent(new javafx.scene.input.KeyEvent(javafx.scene.input.KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER,
                    false, false, false, false));
            assertEquals(0, again[0]);
            first.finish();
            view.fireEvent(new javafx.scene.input.KeyEvent(javafx.scene.input.KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER,
                    false, false, false, false));
            assertEquals(1, again[0]);
            // The same run again: the same tab, with another terminal; the one before starts nothing more.
            DefaultTerminalRun second = new DefaultTerminalRun(null, new TerminalSession(80, 24, 100), true);
            assertSame(tab, pane.show(second, "demo\nRun", "Run demo", null));
            assertEquals(2, pane.tabs().getTabs().size());
            assertSame(second.session(), view.getSession());
            assertTrue(startsNothing(first));
            // Another run: another tab. Closing a tab closes its run.
            DefaultTerminalRun other = new DefaultTerminalRun(null, new TerminalSession(80, 24, 100), false);
            Tab otherTab = pane.show(other, "other\nRun", "Run other", null);
            assertEquals(3, pane.tabs().getTabs().size());
            otherTab.getContextMenu().getItems().get(0).fire();
            assertEquals(2, pane.tabs().getTabs().size());
            assertTrue(startsNothing(other));
            pane.closeAll();
            assertTrue(startsNothing(second));
        });
    }

    private static boolean startsNothing(DefaultTerminalRun run) {
        try {
            run.start(ExecutionDescriptor.of(List.of("/bin/sh"), Path.of("/")));
            return false;
        } catch (IOException closed) {
            return true;
        } catch (RuntimeException notClosed) {
            return false;
        }
    }

    /** New Tab of a terminal's menu opens the next one where its shell is, and at home when that is not known. */
    @Test
    public void aNewTabOfATerminalOpensWhereItsShellIs() throws Exception {
        show();
        Path folder = java.nio.file.Files.createTempDirectory("beside").toRealPath();
        try {
            JavaFxTestSupport.onFx(() -> pane.open(Path.of("/home/duke/project")));
            JavaFxTestSupport.onFx(() -> {
                TerminalView first = (TerminalView) pane.tabs().getTabs().get(0).getContent();
                // Nothing known of its shell: at home.
                pane.openBeside(first);
                assertEquals(Path.of("/home/duke"), started.get(started.size() - 1));
                // The shell said where it is.
                sessions.get(0).output(ESC + "]7;file://" + folder.toUri().getRawPath() + ESC + "\\");
                pane.openBeside(first);
                assertEquals(folder, started.get(started.size() - 1));
                // The system is asked for one that did not, off this thread.
                sessions.get(1).setProcess(42, pid -> folder);
                pane.openBeside((TerminalView) pane.tabs().getTabs().get(1).getContent());
            });
            for (int i = 0; i < 50 && started.size() < 4; i++) {
                Thread.sleep(50);
                JavaFxTestSupport.flush();
            }
            JavaFxTestSupport.onFx(() -> {
                assertEquals(4, started.size());
                assertEquals(folder, started.get(3));
                assertEquals(4, pane.tabs().getTabs().size());
            });
        } finally {
            java.nio.file.Files.deleteIfExists(folder);
        }
    }
}
