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

import javafx.scene.layout.VBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.Priority;
import javafx.scene.layout.HBox;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCode;
import javafx.scene.image.ImageView;
import javafx.scene.image.Image;
import javafx.scene.control.Tooltip;
import javafx.scene.control.TextField;
import javafx.scene.control.Label;
import javafx.scene.control.Button;
import javafx.geometry.Pos;
import javafx.geometry.Insets;
import javafx.collections.transformation.SortedList;
import javafx.collections.transformation.FilteredList;
import javafx.collections.ObservableList;
import javafx.collections.FXCollections;
import java.util.Locale;
import java.util.List;
import java.util.ArrayList;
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
    /** All the commands, those the table shows being the ones looked for. */
    private final ObservableList<Command> commands = FXCollections.observableArrayList();
    private final FilteredList<Command> found = new FilteredList<>(commands);
    private final Map<String, String> categoryOf = new HashMap<>();
    private final TextField search = new TextField();
    private final TextField shortcutSearch = new TextField();
    private final Button clearShortcut = new Button("\u00d7");
    private final VBox root = new VBox(8);
    /** The keys pressed in the search of the shortcuts; {@code null} for none. */
    private KeyEvent pressed;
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
                    commands.add(command);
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
            look();
        });
        shortcutColumn.setPrefWidth(160);

        // What the command is of: the category it says, or the menu it is in, or its tool bar.
        String other = message("Options.keymap.other");
        Map<String, String> told = categoryOf;
        for (Command command : commands) {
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
        // Those looked for, in the order of the column chosen.
        SortedList<Command> sorted = new SortedList<>(found);
        sorted.comparatorProperty().bind(table.comparatorProperty());
        table.setItems(sorted);
        table.getSortOrder().add(commandColumn);
        table.setPlaceholder(new Label(message("Options.keymap.none")));
        VBox.setVgrow(table, Priority.ALWAYS);

        search.setPromptText(message("Options.keymap.search.prompt"));
        search.setAccessibleText(message("Options.keymap.search"));
        search.textProperty().addListener((value, was, now) -> look());
        Label searchLabel = new Label(message("Options.keymap.search"));
        searchLabel.setLabelFor(search);
        searchLabel.setGraphic(findIcon());
        searchLabel.setMinWidth(Region.USE_PREF_SIZE);
        HBox.setHgrow(search, Priority.ALWAYS);

        // The keys are pressed in it, and not typed: what it shows is what was pressed.
        shortcutSearch.setEditable(false);
        shortcutSearch.setPromptText(message("Options.keymap.shortcutSearch.prompt"));
        shortcutSearch.setAccessibleText(message("Options.keymap.shortcutSearch"));
        shortcutSearch.setPrefColumnCount(12);
        shortcutSearch.addEventFilter(KeyEvent.KEY_PRESSED, this::pressedInShortcutSearch);
        shortcutSearch.addEventFilter(KeyEvent.KEY_TYPED, KeyEvent::consume);
        Label shortcutLabel = new Label(message("Options.keymap.shortcutSearch"));
        shortcutLabel.setLabelFor(shortcutSearch);
        shortcutLabel.setMinWidth(Region.USE_PREF_SIZE);
        clearShortcut.setAccessibleText(message("Options.keymap.shortcutSearch.clear"));
        clearShortcut.setTooltip(new Tooltip(message("Options.keymap.shortcutSearch.clear")));
        clearShortcut.setMinWidth(Region.USE_PREF_SIZE);
        clearShortcut.setDisable(true);
        clearShortcut.setOnAction(event -> lookForKeys(null));
        HBox searches = new HBox(8, searchLabel, search, shortcutLabel, shortcutSearch, clearShortcut);
        searches.setAlignment(Pos.CENTER_LEFT);
        root.setPadding(new Insets(8));
        root.getChildren().addAll(searches, table);
    }

    private static Node findIcon() {
        java.net.URL icon = KeyMapOptionsPanel.class.getResource("find.png");
        if (icon == null) {
            return null;
        }
        ImageView view = new ImageView(new Image(icon.toExternalForm()));
        view.setFitWidth(16);
        view.setFitHeight(16);
        return view;
    }

    /**
     * A key pressed in the search of the shortcuts is what is looked for, with what is held
     * with it. Tab is left to go to the next field; Backspace and Escape alone clear it, and
     * Escape on a field that is clear is left to the dialog.
     */
    private void pressedInShortcutSearch(KeyEvent event) {
        KeyCode code = event.getCode();
        boolean alone = !event.isShiftDown() && !event.isControlDown() && !event.isAltDown() && !event.isMetaDown();
        if (code.isModifierKey() || code == KeyCode.UNDEFINED || code == KeyCode.TAB && !event.isControlDown()
                && !event.isAltDown() && !event.isMetaDown()) {
            return;
        }
        if (alone && (code == KeyCode.BACK_SPACE || code == KeyCode.ESCAPE)) {
            if (pressed == null && code == KeyCode.ESCAPE) {
                return;
            }
            lookForKeys(null);
        } else {
            lookForKeys(event);
        }
        event.consume();
    }

    /** Looks for the commands that have the keys of {@code event}; {@code null} for whatever their keys. */
    void lookForKeys(KeyEvent event) {
        pressed = event;
        shortcutSearch.setText(event == null ? "" : nameOf(event));
        clearShortcut.setDisable(event == null);
        look();
    }

    /**
     * The keys of {@code event} as the table writes a shortcut: the key of the shortcuts of
     * the platform - Command on macOS, Control elsewhere - is Shortcut, as in {@code Shortcut+S}.
     */
    static String nameOf(KeyEvent event) {
        boolean mac = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("mac");
        List<KeyCombination.Modifier> held = new ArrayList<>();
        if (event.isShiftDown()) {
            held.add(KeyCombination.SHIFT_DOWN);
        }
        if (event.isControlDown()) {
            held.add(mac ? KeyCombination.CONTROL_DOWN : KeyCombination.SHORTCUT_DOWN);
        }
        if (event.isAltDown()) {
            held.add(KeyCombination.ALT_DOWN);
        }
        if (event.isMetaDown()) {
            held.add(mac ? KeyCombination.SHORTCUT_DOWN : KeyCombination.META_DOWN);
        }
        return new KeyCodeCombination(event.getCode(), held.toArray(KeyCombination.Modifier[]::new)).getName();
    }

    /** Shows the commands that are looked for: by what is typed, and by the keys pressed. */
    private void look() {
        String typed = search.getText();
        KeyEvent keys = pressed;
        found.setPredicate(command -> named(command.getText(), categoryOf.get(command.getId()), typed)
                && (keys == null || hasKeys(command, keys)));
    }

    /** Whether a command of this name and category is what {@code typed} looks for: one of them has it, whatever the case. */
    static boolean named(String name, String category, String typed) {
        if (typed == null || typed.isBlank()) {
            return true;
        }
        String looked = typed.strip().toLowerCase(Locale.ROOT);
        return name.toLowerCase(Locale.ROOT).contains(looked)
                || category != null && category.toLowerCase(Locale.ROOT).contains(looked);
    }

    /** Whether the shortcut shown for {@code command}, one typed here and not applied yet too, is the keys of {@code event}. */
    private boolean hasKeys(Command command, KeyEvent event) {
        String shown = display(command);
        if (shown.isBlank()) {
            return false;
        }
        try {
            return KeyCombination.keyCombination(shown).match(event);
        } catch (RuntimeException ex) {
            // One typed that is no shortcut: of no key.
            return false;
        }
    }

    @Override
    public Node getComponent() {
        return root;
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

    /** The field of the search by name; for tests. */
    TextField searchField() {
        return search;
    }

    /** The field the keys looked for are pressed in; for tests. */
    TextField shortcutSearchField() {
        return shortcutSearch;
    }

    Button clearShortcutButton() {
        return clearShortcut;
    }

    /** The table; for tests. */
    TableView<Command> commandTable() {
        return table;
    }

    private static String message(String key) {
        return NbBundle.getMessage(KeyMapOptionsPanel.class, key);
    }
}
