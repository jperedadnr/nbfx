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

import org.netbeans.api.nbfx.options.OptionsPanelController;
import org.netbeans.api.nbfx.options.OptionsRegistration;
import org.netbeans.api.nbfx.actions.ActionRegistry;
import org.netbeans.api.nbfx.actions.Command;
import org.netbeans.api.nbfx.actions.CommandCategories;
import org.netbeans.api.nbfx.actions.KeyMap;
import java.util.HashMap;
import java.util.Map;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.scene.Node;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.cell.TextFieldTableCell;
import javafx.scene.input.KeyCombination;
import org.openide.util.Lookup;
import org.openide.util.NbBundle;

/**
 * The Keymap options panel: every registered {@link Command} with its shortcut, editable as a
 * {@link KeyCombination} string (e.g. {@code Shortcut+S}). Changes are stored in the {@link KeyMap}.
 *
 * @since 1.0
 */
@OptionsRegistration(id = KeyMapOptionsPanel.ID, categoryName = "Keymap", position = 20)
public final class KeyMapOptionsPanel implements OptionsPanelController {

    /** The panel id, referenced by {@code @OptionsRegistration}. */
    public static final String ID = "keymap";

    private final TableView<Command> table = new TableView<>();
    private final Map<String, String> edits = new HashMap<>();
    private final KeyMap keyMap = Lookup.getDefault().lookup(KeyMap.class);

    /** Creates the panel. Must run on the JavaFX Application Thread. */
    public KeyMapOptionsPanel() {
        ActionRegistry registry = Lookup.getDefault().lookup(ActionRegistry.class);
        CommandCategories categories = CommandCategories.read(null);
        if (registry != null) {
            for (Command command : registry.getCommands()) {
                // One with no name cannot be told from another: it is of no menu, and of no key.
                if (command.getText() != null && !command.getText().isBlank()) {
                    table.getItems().add(command);
                }
            }
        }

        TableColumn<Command, String> commandColumn = new TableColumn<>(message("Options.keymap.command"));
        commandColumn.setCellValueFactory(cell -> new ReadOnlyStringWrapper(cell.getValue().getText()));
        commandColumn.setPrefWidth(260);

        TableColumn<Command, String> shortcutColumn = new TableColumn<>(message("Options.keymap.shortcut"));
        shortcutColumn.setCellValueFactory(cell -> new ReadOnlyStringWrapper(display(cell.getValue())));
        shortcutColumn.setCellFactory(TextFieldTableCell.forTableColumn());
        shortcutColumn.setOnEditCommit(event -> {
            edits.put(event.getRowValue().getId(), event.getNewValue() == null ? "" : event.getNewValue().trim());
            table.refresh();
        });
        shortcutColumn.setPrefWidth(160);

        // What the command is of: the category it says, or the menu it is in, or its tool bar.
        String other = message("Options.keymap.other");
        Map<String, String> told = new HashMap<>();
        for (Command command : table.getItems()) {
            String category = categories.of(command);
            told.put(command.getId(), category == null ? other : category);
        }
        TableColumn<Command, String> categoryColumn = new TableColumn<>(message("Options.keymap.category"));
        categoryColumn.setCellValueFactory(cell -> new ReadOnlyStringWrapper(told.get(cell.getValue().getId())));
        categoryColumn.setPrefWidth(140);
        table.getColumns().add(commandColumn);
        table.getColumns().add(shortcutColumn);
        table.getColumns().add(categoryColumn);
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setEditable(true);
        // By name, as they are looked for; a click on a header sorts by it, as by category.
        commandColumn.setComparator(String.CASE_INSENSITIVE_ORDER);
        categoryColumn.setComparator(String.CASE_INSENSITIVE_ORDER);
        table.getSortOrder().add(commandColumn);
        table.sort();
    }

    @Override
    public Node getComponent() {
        return table;
    }

    @Override
    public void load() {
        edits.clear();
        table.refresh();
    }

    @Override
    public void apply() {
        if (keyMap == null) {
            return;
        }
        for (Map.Entry<String, String> edit : edits.entrySet()) {
            String text = edit.getValue();
            if (text == null || text.isBlank()) {
                keyMap.reset(edit.getKey());
            } else {
                try {
                    keyMap.setAccelerator(edit.getKey(), KeyCombination.keyCombination(text));
                } catch (RuntimeException ex) {
                    // ignore an unparsable combination
                }
            }
        }
        edits.clear();
    }

    @Override
    public void cancel() {
        edits.clear();
        table.refresh();
    }

    private String display(Command command) {
        if (edits.containsKey(command.getId())) {
            return edits.get(command.getId());
        }
        KeyCombination accelerator = keyMap == null
                ? command.getAccelerator()
                : keyMap.accelerator(command.getId(), command.getAccelerator());
        return accelerator == null ? "" : accelerator.getName();
    }

    /** The table; for tests. */
    TableView<Command> commandTable() {
        return table;
    }

    private static String message(String key) {
        return NbBundle.getMessage(KeyMapOptionsPanel.class, key);
    }
}
