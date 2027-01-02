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
import javafx.scene.input.KeyCombination;
import org.junit.After;
import org.junit.Test;
import org.netbeans.api.nbfx.actions.ActionRegistry;
import org.netbeans.api.nbfx.actions.Command;
import org.netbeans.api.nbfx.actions.RunnableCommand;
import org.netbeans.junit.MockServices;
import org.netbeans.modules.nbfx.test.fx.JavaFxTestSupport;

import static org.junit.Assert.assertEquals;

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
}
