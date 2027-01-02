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
import java.util.List;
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
import org.netbeans.api.nbfx.actions.RunnableCommand;
import org.netbeans.junit.MockServices;
import org.netbeans.modules.nbfx.test.fx.JavaFxTestSupport;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** The Keymap of the options: the commands by name, each with its shortcut and what it is of. */
public class KeyMapOptionsPanelTest {

    /** The commands there are. */
    public static final class Registry implements ActionRegistry {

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
                    command("about", "About", null, null));
        }

        private static Command command(String id, String text, String key, String category) {
            RunnableCommand command = new RunnableCommand(id, text,
                    key == null ? null : KeyCombination.keyCombination(key), () -> { });
            command.setCategory(category);
            return command;
        }
    }

    @After
    public void cleanUp() {
        MockServices.setServices();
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
                    List.of("About", "Commit...", "Save", "zoom In"), column(table, 0));
            assertEquals(List.of("", "", "Shortcut+S", ""), column(table, 1));
            assertEquals("one that says none and is in no menu is with the others",
                    List.of("Other", "Git", "File", "Other"), column(table, 2));

            // A click on the header of the categories.
            table.getSortOrder().setAll(List.of(table.getColumns().get(2)));
            table.sort();
            assertEquals(List.of("File", "Git", "Other", "Other"), column(table, 2));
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
            assertEquals("still sorted", List.of("About", "Commit...", "zoom In"), column(table, 0));
            panel.searchField().setText("nothing");
            assertTrue(table.getItems().isEmpty());
            panel.searchField().setText("");
            assertEquals(4, table.getItems().size());

            // The keys are pressed in their field, which shows them.
            assertTrue(panel.clearShortcutButton().isDisabled());
            KeyEvent save = press(KeyCode.S, false, true);
            panel.shortcutSearchField().fireEvent(save);
            assertEquals(List.of("Save"), column(table, 0));
            assertEquals("written as the table writes it", "Shortcut+S", panel.shortcutSearchField().getText());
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
            assertEquals(4, table.getItems().size());
            panel.shortcutSearchField().fireEvent(press(KeyCode.F5, false, false));
            assertEquals("F5", panel.shortcutSearchField().getText());
            assertTrue(table.getItems().isEmpty());
            panel.shortcutSearchField().fireEvent(press(KeyCode.BACK_SPACE, false, false));
            assertEquals("Backspace alone clears it", 4, table.getItems().size());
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
}
