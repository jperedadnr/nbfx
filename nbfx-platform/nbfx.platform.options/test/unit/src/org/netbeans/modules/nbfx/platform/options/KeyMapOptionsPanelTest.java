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
package org.netbeans.modules.nbfx.platform.options;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;
import org.junit.After;
import org.junit.Test;
import org.netbeans.api.nbfx.actions.ActionRegistry;
import org.netbeans.api.nbfx.actions.Command;
import org.netbeans.api.nbfx.actions.KeyMap;
import org.netbeans.api.nbfx.actions.RunnableCommand;
import org.netbeans.junit.MockServices;
import org.netbeans.modules.nbfx.test.fx.JavaFxTestSupport;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** The Keymap of the options: the commands by name, each with its shortcut and what it is of. */
public class KeyMapOptionsPanelTest {

    /** The commands there are. */
    public static class Registry implements ActionRegistry {

        @Override
        public void register(Command command) {
        }

        @Override
        public Optional<Command> find(String id) {
            return Optional.empty();
        }

        @Override
        public Collection<Command> getCommands() {
            return List.of(command("save", "Save", "Shortcut+S", "File"), command("zoom", "zoom In", null, null),
                    command("hidden", " ", null, "File"), command("commit", "Commit...", null, "Git"),
                    command("about", "About", null, null), command("copy", "Copy", "Shortcut+C", "Edit"),
                    stoodFor());
        }

        /** The Copy of the files of a tree: run by the keys of Copy, with none of its own. */
        private static Command stoodFor() {
            RunnableCommand command = new RunnableCommand("file.copy", "Copy Files",
                    KeyCombination.keyCombination("Shortcut+C"), () -> { });
            command.setCategory("Files");
            command.setShortcutOwner("copy");
            return command;
        }

        private static Command command(String id, String text, String key, String category) {
            RunnableCommand command = new RunnableCommand(id, text,
                    key == null ? null : KeyCombination.keyCombination(key), () -> { });
            command.setCategory(category);
            return command;
        }
    }

    /** The keys of Save as the platform writes them. */
    private static final String SAVE_KEYS = KeyCombination.keyCombination("Shortcut+S").getDisplayText();
    private static final String COPY_KEYS = KeyCombination.keyCombination("Shortcut+C").getDisplayText();

    /** A key map that is kept in memory. */
    public static final class Keys implements KeyMap {

        static final Map<String, KeyCombination> KEPT = new HashMap<>();

        @Override
        public KeyCombination accelerator(String actionId, KeyCombination defaultAccelerator) {
            return KEPT.containsKey(actionId) ? KEPT.get(actionId) : defaultAccelerator;
        }

        @Override
        public void setAccelerator(String actionId, KeyCombination accelerator) {
            KEPT.put(actionId, accelerator);
        }

        @Override
        public void reset(String actionId) {
            KEPT.remove(actionId);
        }

        @Override
        public Map<String, KeyCombination> overrides() {
            return new HashMap<>(KEPT);
        }
    }

    @After
    public void cleanUp() {
        Keys.KEPT.clear();
        MockServices.setServices();
    }

    private static Command select(TableView<Command> table, String name) {
        for (Command command : table.getItems()) {
            if (command.getText().equals(name)) {
                table.getSelectionModel().select(command);
                return command;
            }
        }
        throw new AssertionError(name);
    }

    @Test
    public void theShortcutOfTheCommandSelectedIsPressedClearedAndPutBack() throws Exception {
        MockServices.setServices(Registry.class, Keys.class);
        JavaFxTestSupport.onFx(() -> {
            KeyMapOptionsPanel panel = new KeyMapOptionsPanel();
            TableView<Command> table = panel.commandTable();
            assertTrue("no command, no keys to press", panel.shortcutField().isDisabled());

            Command about = select(table, "About");
            assertEquals("", panel.shortcutField().getText());
            assertTrue("none to clear", panel.clearButton().isDisabled());
            assertTrue("as it gives it", panel.resetButton().isDisabled());

            panel.shortcutField().fireEvent(press(KeyCode.F1, true, false));
            KeyCombination shiftF1 = KeyCombination.keyCombination("Shift+F1");
            assertEquals(shiftF1, panel.shown(about));
            assertEquals(shiftF1.getDisplayText(), panel.shortcutField().getText());
            assertEquals("in the table too", shiftF1.getDisplayText(), column(table, 1).get(0));
            assertFalse(panel.conflictLabel().isVisible());
            assertTrue("not before the options are applied", Keys.KEPT.isEmpty());
            panel.apply();
            assertEquals(Map.of("about", shiftF1), Keys.KEPT);

            // Cleared: it has none, whatever it gives itself.
            Command save = select(table, "Save");
            assertEquals(SAVE_KEYS, panel.shortcutField().getText());
            panel.clearButton().fire();
            assertNull(panel.shown(save));
            assertEquals("", panel.shortcutField().getText());
            assertFalse("it can be put back", panel.resetButton().isDisabled());
            panel.apply();
            assertTrue(Keys.KEPT.containsKey("save"));
            assertNull(Keys.KEPT.get("save"));

            // Put back as the command gives it.
            panel.resetButton().fire();
            assertEquals(KeyCombination.keyCombination("Shortcut+S"), panel.shown(save));
            panel.apply();
            assertFalse(Keys.KEPT.containsKey("save"));
            assertTrue(panel.resetButton().isDisabled());

            // Given up: nothing is kept.
            select(table, "About");
            panel.shortcutField().fireEvent(press(KeyCode.BACK_SPACE, false, false));
            assertNull("Backspace alone clears", panel.shown(about));
            panel.cancel();
            assertEquals(shiftF1, panel.shown(about));
            assertEquals(Map.of("about", shiftF1), Keys.KEPT);
            return null;
        });
    }

    @Test
    public void keysAnotherCommandHasAreToldBeforeTheyAreTaken() throws Exception {
        MockServices.setServices(Registry.class, Keys.class);
        JavaFxTestSupport.onFx(() -> {
            KeyMapOptionsPanel panel = new KeyMapOptionsPanel();
            TableView<Command> table = panel.commandTable();
            Command commit = select(table, "Commit...");
            Command save = table.getItems().stream().filter(c -> c.getText().equals("Save")).findFirst().orElseThrow();

            panel.shortcutField().fireEvent(press(KeyCode.S, false, true));

            assertNull("not its keys yet", panel.shown(commit));
            assertEquals("what was pressed is shown", SAVE_KEYS, panel.shortcutField().getText());
            assertTrue(panel.conflictLabel().isVisible());
            assertEquals(SAVE_KEYS + " is the shortcut of Save (File). Used here, it has none.",
                    panel.conflictLabel().getText());

            // Given up with Escape: each keeps what it had, and the dialog is not told.
            KeyEvent escape = press(KeyCode.ESCAPE, false, false);
            panel.shortcutField().fireEvent(escape);
            assertFalse(panel.conflictLabel().isVisible());
            assertEquals("", panel.shortcutField().getText());
            assertNotNull(panel.shown(save));

            panel.shortcutField().fireEvent(press(KeyCode.S, false, true));
            panel.takeButton().fire();
            assertEquals(KeyCombination.keyCombination("Shortcut+S"), panel.shown(commit));
            assertNull("the other has none", panel.shown(save));
            assertFalse(panel.conflictLabel().isVisible());
            panel.apply();
            assertEquals(KeyCombination.keyCombination("Shortcut+S"), Keys.KEPT.get("commit"));
            assertTrue(Keys.KEPT.containsKey("save"));
            assertNull(Keys.KEPT.get("save"));

            // Its own keys pressed again are no one else's.
            panel.shortcutField().fireEvent(press(KeyCode.S, false, true));
            assertFalse(panel.conflictLabel().isVisible());
            return null;
        });
    }

    private static List<String> column(TableView<Command> table, int index) {
        TableColumn<Command, ?> column = table.getColumns().get(index);
        return table.getItems().stream().map(command -> String.valueOf(column.getCellData(command))).toList();
    }

    @Test
    public void theCommandsAreListedByNameWithWhatTheyAreOf() throws Exception {
        MockServices.setServices(Registry.class);
        JavaFxTestSupport.onFx(() -> {
            TableView<Command> table = new KeyMapOptionsPanel().commandTable();

            assertEquals(List.of("Command", "Shortcut", "Category"),
                    table.getColumns().stream().map(TableColumn::getText).toList());
            assertEquals("by name, whatever its case, and none without a name",
                    List.of("About", "Commit...", "Copy", "Copy Files", "Save", "zoom In"), column(table, 0));
            assertEquals("as the platform writes keys", List.of("", "", COPY_KEYS, COPY_KEYS, SAVE_KEYS, ""),
                    column(table, 1));
            assertEquals("one that says none and is in no menu is with the others",
                    List.of("Other", "Git", "Edit", "Files", "File", "Other"), column(table, 2));

            // A click on the header of the categories.
            table.getSortOrder().setAll(List.of(table.getColumns().get(2)));
            table.sort();
            assertEquals(List.of("Edit", "File", "Files", "Git", "Other", "Other"), column(table, 2));
            return null;
        });
    }

    /** Two commands that have the same keys as they are given: Save, and the Save As of the Output. */
    public static final class Shared extends Registry {

        @Override
        public Collection<Command> getCommands() {
            RunnableCommand save = new RunnableCommand("save", "Save",
                    KeyCombination.keyCombination("Shortcut+S"), () -> { });
            save.setCategory("File");
            RunnableCommand saveAs = new RunnableCommand("outputSaveAs", "Output: Save As...",
                    KeyCombination.keyCombination("Shortcut+S"), () -> { });
            saveAs.setCategory("Output");
            return List.of(save, saveAs);
        }
    }

    @Test
    public void theKeysACommandHasPressedAgainChangeNothing() throws Exception {
        MockServices.setServices(Shared.class, Keys.class);
        JavaFxTestSupport.onFx(() -> {
            KeyMapOptionsPanel panel = new KeyMapOptionsPanel();
            TableView<Command> table = panel.commandTable();
            Command save = select(table, "Save");
            Command saveAs = table.getItems().stream().filter(c -> c != save).findFirst().orElseThrow();

            // Another has them too, as it is given: they are not asked of it.
            panel.shortcutField().fireEvent(press(KeyCode.S, false, true));
            assertFalse(panel.conflictLabel().isVisible());
            assertTrue("as the command gives it still", panel.resetButton().isDisabled());
            assertEquals(SAVE_KEYS, panel.shortcutField().getText());
            panel.apply();
            assertTrue("nothing to keep", Keys.KEPT.isEmpty());
            assertEquals(KeyCombination.keyCombination("Shortcut+S"), panel.shown(saveAs));

            // Other keys asked and not taken are given up by pressing its own.
            panel.shortcutField().fireEvent(press(KeyCode.F2, false, false));
            panel.apply();
            KeyCombination f2 = KeyCombination.keyCombination("F2");
            assertEquals(Map.of("save", f2), Keys.KEPT);
            select(table, "Output: Save As...");
            panel.shortcutField().fireEvent(press(KeyCode.F2, false, false));
            assertTrue("F2 is of Save now", panel.conflictLabel().isVisible());
            panel.shortcutField().fireEvent(press(KeyCode.S, false, true));
            assertFalse(panel.conflictLabel().isVisible());
            assertEquals(SAVE_KEYS, panel.shortcutField().getText());
            panel.apply();
            assertEquals("Save keeps what it was given", Map.of("save", f2), Keys.KEPT);
            return null;
        });
    }

    @Test
    public void escapeNeverClearsTheShortcutOfACommand() throws Exception {
        MockServices.setServices(Registry.class, Keys.class);
        JavaFxTestSupport.onFx(() -> {
            KeyMapOptionsPanel panel = new KeyMapOptionsPanel();
            TableView<Command> table = panel.commandTable();
            // What the dialog is told of: the keys the field leaves.
            List<KeyCode> left = new java.util.ArrayList<>();
            panel.shortcutField().addEventHandler(KeyEvent.KEY_PRESSED, event -> left.add(event.getCode()));

            // A command with keys, and none asked: Escape is the dialog's, and its keys stay.
            Command save = select(table, "Save");
            panel.shortcutField().fireEvent(press(KeyCode.ESCAPE, false, false));
            assertEquals(KeyCombination.keyCombination("Shortcut+S"), panel.shown(save));
            assertEquals(SAVE_KEYS, panel.shortcutField().getText());
            assertEquals(List.of(KeyCode.ESCAPE), left);
            panel.apply();
            assertTrue("nothing was changed", Keys.KEPT.isEmpty());

            // Keys of another asked: Escape gives them up, here, and the keys it had stay.
            panel.shortcutField().fireEvent(press(KeyCode.C, false, true));
            assertTrue(panel.conflictLabel().isVisible());
            panel.shortcutField().fireEvent(press(KeyCode.ESCAPE, false, false));
            assertFalse(panel.conflictLabel().isVisible());
            assertEquals(KeyCombination.keyCombination("Shortcut+S"), panel.shown(save));
            assertEquals("not left to the dialog", List.of(KeyCode.ESCAPE), left);

            // Backspace is what clears, as Clear does.
            panel.shortcutField().fireEvent(press(KeyCode.BACK_SPACE, false, false));
            assertNull(panel.shown(save));
            assertEquals("", panel.shortcutField().getText());
            return null;
        });
    }

    private static KeyEvent press(KeyCode code, boolean shift, boolean shortcut) {
        boolean mac = System.getProperty("os.name").toLowerCase().contains("mac");
        return new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, shift, shortcut && !mac, false, shortcut && mac);
    }

    @Test
    public void theCommandsAreLookedForByNameOrCategoryAndByTheKeysPressed() throws Exception {
        MockServices.setServices(Registry.class);
        JavaFxTestSupport.onFx(() -> {
            KeyMapOptionsPanel panel = new KeyMapOptionsPanel();
            TableView<Command> table = panel.commandTable();

            panel.searchField().setText("  AB ");
            assertEquals("whatever the case", List.of("About"), column(table, 0));
            panel.searchField().setText("git");
            assertEquals("by what it is of", List.of("Commit..."), column(table, 0));
            panel.searchField().setText("o");
            assertEquals("still sorted", List.of("About", "Commit...", "Copy", "Copy Files", "zoom In"),
                    column(table, 0));
            panel.searchField().setText("nothing");
            assertTrue(table.getItems().isEmpty());
            panel.searchField().setText("");
            assertEquals(6, table.getItems().size());

            // The keys are pressed in their field, which shows them.
            assertTrue(panel.clearShortcutButton().isDisabled());
            KeyEvent save = press(KeyCode.S, false, true);
            panel.shortcutSearchField().fireEvent(save);
            assertEquals(List.of("Save"), column(table, 0));
            assertEquals("written as the table writes it", SAVE_KEYS, panel.shortcutSearchField().getText());
            // A key held alone is no shortcut yet.
            panel.shortcutSearchField().fireEvent(press(KeyCode.SHIFT, true, false));
            assertEquals(List.of("Save"), column(table, 0));
            panel.shortcutSearchField().fireEvent(press(KeyCode.S, true, true));
            assertTrue("with Shift it is another", table.getItems().isEmpty());
            // With the name too: both narrow the list.
            panel.shortcutSearchField().fireEvent(press(KeyCode.S, false, true));
            panel.searchField().setText("zoom");
            assertTrue(table.getItems().isEmpty());
            panel.searchField().setText("sav");
            assertEquals(List.of("Save"), column(table, 0));
            panel.searchField().setText("");

            panel.clearShortcutButton().fire();
            assertEquals("", panel.shortcutSearchField().getText());
            assertEquals(6, table.getItems().size());
            panel.shortcutSearchField().fireEvent(press(KeyCode.F5, false, false));
            assertEquals("F5", panel.shortcutSearchField().getText());
            assertTrue(table.getItems().isEmpty());
            panel.shortcutSearchField().fireEvent(press(KeyCode.BACK_SPACE, false, false));
            assertEquals("Backspace alone clears it", 6, table.getItems().size());
            return null;
        });
    }

    @Test
    public void aNameIsLookedForInTheNameAndInTheCategory() {
        assertTrue(KeyMapOptionsPanel.named("Delete Line", "Edit", "line"));
        assertTrue(KeyMapOptionsPanel.named("Delete Line", "Edit", "EDI"));
        assertTrue(KeyMapOptionsPanel.named("Delete Line", null, " "));
        assertTrue(KeyMapOptionsPanel.named("Delete Line", null, null));
        assertFalse(KeyMapOptionsPanel.named("Delete Line", null, "edit"));
        assertFalse(KeyMapOptionsPanel.named("Delete Line", "Edit", "lines"));
    }

    @Test
    public void aCommandRunByTheKeysOfAnotherShowsThemAndIsChangedThere() throws Exception {
        MockServices.setServices(Registry.class, Keys.class);
        JavaFxTestSupport.onFx(() -> {
            KeyMapOptionsPanel panel = new KeyMapOptionsPanel();
            TableView<Command> table = panel.commandTable();
            Command files = select(table, "Copy Files");
            Command copy = table.getItems().stream().filter(c -> c.getText().equals("Copy")).findFirst().orElseThrow();
            String copyKeys = KeyCombination.keyCombination("Shortcut+C").getDisplayText();

            assertEquals("the keys that run it", copyKeys, panel.shortcutField().getText());
            assertTrue("and not to be pressed here", panel.shortcutField().isDisabled());
            assertTrue(panel.clearButton().isDisabled());
            assertTrue(panel.resetButton().isDisabled());
            assertEquals("Same as Copy (Edit): change it there", panel.followsLabel().getText());
            panel.pressedFor(press(KeyCode.F9, false, false));
            assertEquals("nothing is done to it", KeyCombination.keyCombination("Shortcut+C"), panel.shown(files));

            // Changed for the one it stands for: it has them too.
            select(table, "Copy");
            assertFalse(panel.followsLabel().isVisible());
            panel.shortcutField().fireEvent(press(KeyCode.F9, false, false));
            assertEquals(KeyCombination.keyCombination("F9"), panel.shown(copy));
            assertEquals(KeyCombination.keyCombination("F9"), panel.shown(files));
            panel.apply();
            assertEquals("kept for the one that has the keys alone", Map.of("copy", KeyCombination.keyCombination("F9")),
                    Keys.KEPT);

            // Its keys asked for another: told once, by the one that has them.
            select(table, "About");
            panel.shortcutField().fireEvent(press(KeyCode.F9, false, false));
            assertEquals("F9 is the shortcut of Copy (Edit). Used here, it has none.", panel.conflictLabel().getText());
            panel.takeButton().fire();
            assertNull(panel.shown(copy));
            assertNull("with the one it stands for", panel.shown(files));
            return null;
        });
    }
}
