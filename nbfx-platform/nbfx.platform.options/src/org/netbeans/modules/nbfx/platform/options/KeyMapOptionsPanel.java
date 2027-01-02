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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.collections.transformation.SortedList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import org.netbeans.api.nbfx.actions.ActionRegistry;
import org.netbeans.api.nbfx.actions.Command;
import org.netbeans.api.nbfx.actions.CommandCategories;
import org.netbeans.api.nbfx.actions.KeyMap;
import org.netbeans.api.nbfx.options.OptionsPanelController;
import org.netbeans.api.nbfx.options.OptionsRegistration;
import org.openide.util.Lookup;
import org.openide.util.NbBundle;

/**
 * The Keymap options panel: every registered {@link Command} with its shortcut and what it is
 * of, looked for by name and by keys. The shortcut of the command selected is changed by
 * pressing the keys, cleared, or put back as the command has it; what is changed is stored in
 * the {@link KeyMap} when the options are applied.
 *
 * @since 1.0
 */
@OptionsRegistration(id = KeyMapOptionsPanel.ID, categoryName = "Keymap", position = 20)
public final class KeyMapOptionsPanel implements OptionsPanelController {

    /** The panel id, referenced by {@code @OptionsRegistration}. */
    public static final String ID = "keymap";

    /**
     * What was done here to the shortcut of a command, and is not applied yet.
     *
     * @param keys    the keys it was given; {@code null} for none
     * @param byDefault whether it is put back as the command has it, {@code keys} then being of no use
     */
    private record Change(KeyCombination keys, boolean byDefault) {
    }

    private final TableView<Command> table = new TableView<>();
    /** All the commands, those the table shows being the ones looked for. */
    private final ObservableList<Command> commands = FXCollections.observableArrayList();
    private final FilteredList<Command> found = new FilteredList<>(commands);
    private final Map<String, String> categoryOf = new HashMap<>();
    private final Map<String, Change> changes = new HashMap<>();
    private final Map<String, Command> byId = new HashMap<>();
    /** Says, for a command that is run by the keys of another, which one they are set for. */
    private final Label follows = new Label();
    private final KeyMap keyMap = Lookup.getDefault().lookup(KeyMap.class);
    private final TextField search = new TextField();
    private final TextField shortcutSearch = new TextField();
    private final Button clearShortcutSearch = new Button("\u00d7");
    private final Label shortcutLabel = new Label();
    private final TextField shortcut = new TextField();
    private final Button clear = new Button(message("Options.keymap.clear"));
    private final Button reset = new Button(message("Options.keymap.reset"));
    private final Label conflict = new Label();
    private final Button take = new Button(message("Options.keymap.take"));
    private final HBox conflictRow = new HBox(8, conflict, take);
    private final VBox root = new VBox(8);
    /** The keys pressed in the search of the shortcuts; {@code null} for none. */
    private KeyEvent lookedFor;
    /** The keys pressed for the command selected that other commands have, and are not taken yet; {@code null} for none. */
    private KeyEvent asked;

    /** Creates the panel. Must run on the JavaFX Application Thread. */
    public KeyMapOptionsPanel() {
        ActionRegistry registry = Lookup.getDefault().lookup(ActionRegistry.class);
        CommandCategories categories = CommandCategories.read(null);
        if (registry != null) {
            for (Command command : registry.getCommands()) {
                // One with no name cannot be told from another: it is of no menu, and of no key.
                if (command.getText() != null && !command.getText().isBlank()) {
                    commands.add(command);
                    byId.put(command.getId(), command);
                }
            }
        }
        TableColumn<Command, String> commandColumn = new TableColumn<>(message("Options.keymap.command"));
        commandColumn.setCellValueFactory(cell -> new ReadOnlyStringWrapper(cell.getValue().getText()));
        commandColumn.setPrefWidth(260);
        TableColumn<Command, String> shortcutColumn = new TableColumn<>(message("Options.keymap.shortcut"));
        shortcutColumn.setCellValueFactory(cell -> new ReadOnlyStringWrapper(written(shown(cell.getValue()))));
        shortcutColumn.setPrefWidth(160);
        shortcutColumn.setSortable(false);
        // What the command is of: the category it says, or the menu it is in, or its tool bar.
        String other = message("Options.keymap.other");
        for (Command command : commands) {
            String category = categories.of(command);
            categoryOf.put(command.getId(), category == null ? other : category);
        }
        TableColumn<Command, String> categoryColumn = new TableColumn<>(message("Options.keymap.category"));
        categoryColumn.setCellValueFactory(
                cell -> new ReadOnlyStringWrapper(categoryOf.get(cell.getValue().getId())));
        categoryColumn.setPrefWidth(140);
        table.getColumns().add(commandColumn);
        table.getColumns().add(shortcutColumn);
        table.getColumns().add(categoryColumn);
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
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
        table.getSelectionModel().selectedItemProperty().addListener((value, was, now) -> showSelected());
        // Two clicks on a command, or Enter on it: its keys are to be pressed.
        table.setRowFactory(view -> {
            TableRow<Command> row = new TableRow<>();
            row.setOnMouseClicked(event -> {
                if (event.getClickCount() == 2 && !row.isEmpty()) {
                    shortcut.requestFocus();
                }
            });
            return row;
        });
        table.addEventHandler(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ENTER && table.getSelectionModel().getSelectedItem() != null) {
                shortcut.requestFocus();
                event.consume();
            }
        });

        search.setPromptText(message("Options.keymap.search.prompt"));
        search.setAccessibleText(message("Options.keymap.search"));
        search.textProperty().addListener((value, was, now) -> look());
        Label searchLabel = new Label(message("Options.keymap.search"));
        searchLabel.setLabelFor(search);
        searchLabel.setGraphic(findIcon());
        searchLabel.setMinWidth(Region.USE_PREF_SIZE);
        HBox.setHgrow(search, Priority.ALWAYS);

        takesKeys(shortcutSearch, "Options.keymap.shortcutSearch", () -> lookedFor != null, this::lookForKeys);
        shortcutSearch.setPrefColumnCount(12);
        Label shortcutSearchLabel = new Label(message("Options.keymap.shortcutSearch"));
        shortcutSearchLabel.setLabelFor(shortcutSearch);
        shortcutSearchLabel.setMinWidth(Region.USE_PREF_SIZE);
        clearShortcutSearch.setAccessibleText(message("Options.keymap.shortcutSearch.clear"));
        clearShortcutSearch.setTooltip(new Tooltip(message("Options.keymap.shortcutSearch.clear")));
        clearShortcutSearch.setMinWidth(Region.USE_PREF_SIZE);
        clearShortcutSearch.setDisable(true);
        clearShortcutSearch.setOnAction(event -> lookForKeys(null));
        HBox searches = new HBox(8, searchLabel, search, shortcutSearchLabel, shortcutSearch, clearShortcutSearch);
        searches.setAlignment(Pos.CENTER_LEFT);

        // The shortcut of the command selected: its keys are pressed in the field.
        // Escape gives up the keys asked and not taken yet, and nothing else: it never clears
        // the shortcut the command has, which Backspace and Clear do.
        takesKeys(shortcut, "Options.keymap.shortcut.field", () -> asked != null, this::pressedFor);
        shortcut.setPrefColumnCount(14);
        shortcutLabel.setLabelFor(shortcut);
        shortcutLabel.setMinWidth(Region.USE_PREF_SIZE);
        clear.setMinWidth(Region.USE_PREF_SIZE);
        clear.setOnAction(event -> change(new Change(null, false)));
        reset.setMinWidth(Region.USE_PREF_SIZE);
        reset.setOnAction(event -> change(new Change(null, true)));
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        follows.getStyleClass().add("options-note");
        // On a line of its own, whole: beside the buttons there is no room for it.
        follows.setWrapText(true);
        follows.setMaxWidth(Double.MAX_VALUE);
        follows.setMinHeight(Region.USE_PREF_SIZE);
        HBox changing = new HBox(8, shortcutLabel, shortcut, clear, reset, gap);
        changing.setAlignment(Pos.CENTER_LEFT);
        conflict.getStyleClass().add("options-problem");
        conflict.setWrapText(true);
        take.setMinWidth(Region.USE_PREF_SIZE);
        take.setOnAction(event -> take());
        conflictRow.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(conflict, Priority.ALWAYS);
        conflict.setMaxWidth(Double.MAX_VALUE);

        root.setPadding(new Insets(8));
        conflict.setMinHeight(Region.USE_PREF_SIZE);
        root.getChildren().addAll(searches, table, changing, follows, conflictRow);
        showSelected();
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
     * Makes {@code field} one the keys are pressed in, and not typed: a key with what is held
     * with it is given to {@code pressed}, and {@code null} is given to clear it. Tab is left
     * to go to the next field; Backspace alone clears it. Escape alone gives up what
     * {@code givenUp} says there is to give up, and is left to the dialog when there is nothing:
     * it is then {@code null} that is given too, for what gives up is told from what clears by
     * the one that asked.
     */
    private static void takesKeys(TextField field, String key, java.util.function.BooleanSupplier givenUp,
            Consumer<KeyEvent> pressed) {
        field.setEditable(false);
        field.setPromptText(message(key + ".prompt"));
        field.setAccessibleText(message(key));
        field.addEventFilter(KeyEvent.KEY_TYPED, KeyEvent::consume);
        field.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            KeyCode code = event.getCode();
            boolean held = event.isControlDown() || event.isAltDown() || event.isMetaDown();
            if (code.isModifierKey() || code == KeyCode.UNDEFINED || code == KeyCode.TAB && !held) {
                return;
            }
            if (!held && !event.isShiftDown() && (code == KeyCode.BACK_SPACE || code == KeyCode.ESCAPE)) {
                if (code == KeyCode.ESCAPE && !givenUp.getAsBoolean()) {
                    return;
                }
                pressed.accept(null);
            } else {
                pressed.accept(event);
            }
            event.consume();
        });
    }

    /** Looks for the commands that have the keys of {@code event}; {@code null} for whatever their keys. */
    void lookForKeys(KeyEvent event) {
        lookedFor = event;
        shortcutSearch.setText(event == null ? "" : written(keysOf(event)));
        clearShortcutSearch.setDisable(event == null);
        look();
    }

    /**
     * The keys of {@code event} as a shortcut: the key of the shortcuts of the platform -
     * Command on macOS, Control elsewhere - is the Shortcut of {@code Shortcut+S}, as the
     * commands give theirs, so that what is set here is of every platform.
     */
    static KeyCombination keysOf(KeyEvent event) {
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
        return new KeyCodeCombination(event.getCode(), held.toArray(KeyCombination.Modifier[]::new));
    }

    /** Keys as the platform writes them: {@code Ctrl+S}, and the signs of macOS there. Empty for none. */
    static String written(KeyCombination keys) {
        return keys == null ? "" : keys.getDisplayText();
    }

    /** Shows the commands that are looked for: by what is typed, and by the keys pressed. */
    private void look() {
        String typed = search.getText();
        KeyEvent keys = lookedFor;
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

    /** Whether the shortcut shown for {@code command}, one set here and not applied yet too, is the keys of {@code event}. */
    private boolean hasKeys(Command command, KeyEvent event) {
        KeyCombination keys = shown(command);
        return keys != null && keys.match(event);
    }

    /** The command selected is the one whose shortcut is changed under the table. */
    private void showSelected() {
        asked = null;
        Command selected = table.getSelectionModel().getSelectedItem();
        shortcutLabel.setText(selected == null ? message("Options.keymap.shortcut.none")
                : NbBundle.getMessage(KeyMapOptionsPanel.class, "Options.keymap.shortcut.of", selected.getText()));
        // One that is run by the keys of another shows them, and they are changed for that one.
        Command owner = selected == null ? null : ownerOf(selected);
        shortcut.setDisable(selected == null || owner != null);
        follows.setText(owner == null ? "" : NbBundle.getMessage(KeyMapOptionsPanel.class,
                "Options.keymap.follows", owner.getText(), categoryOf.get(owner.getId())));
        // Also when it is cut, in a dialog made narrow: the label is not disabled, and shows it.
        follows.setTooltip(owner == null ? null : new Tooltip(follows.getText()));
        follows.setManaged(owner != null);
        follows.setVisible(owner != null);
        showKeys();
    }

    /** Shows the keys of the command selected, or those asked for it, with what stands in their way. */
    private void showKeys() {
        Command selected = table.getSelectionModel().getSelectedItem();
        KeyCombination keys = selected == null ? null : shown(selected);
        shortcut.setText(asked != null ? written(keysOf(asked)) : written(keys));
        boolean fixed = selected == null || ownerOf(selected) != null;
        clear.setDisable(fixed || keys == null);
        reset.setDisable(fixed || same(keys, selected.getAccelerator()) && !overridden(selected));
        List<Command> others = selected == null || asked == null ? List.of() : othersWith(selected, asked);
        conflictRow.setManaged(!others.isEmpty());
        conflictRow.setVisible(!others.isEmpty());
        conflict.setVisible(!others.isEmpty());
        if (!others.isEmpty()) {
            List<String> names = new ArrayList<>();
            for (Command other : others) {
                names.add(NbBundle.getMessage(KeyMapOptionsPanel.class, "Options.keymap.conflict.command",
                        other.getText(), categoryOf.get(other.getId())));
            }
            conflict.setText(NbBundle.getMessage(KeyMapOptionsPanel.class, "Options.keymap.conflict",
                    written(keysOf(asked)), String.join(", ", names), others.size()));
            conflict.setTooltip(new Tooltip(conflict.getText()));
        }
    }

    /** Whether the key map has keys for {@code command} that are not those it gives itself, when nothing was done to it here. */
    private boolean overridden(Command command) {
        Change change = changes.get(command.getId());
        if (change != null) {
            return !change.byDefault();
        }
        return keyMap != null && keyMap.overrides().containsKey(command.getId());
    }

    private static boolean same(KeyCombination one, KeyCombination other) {
        return one == null ? other == null : one.equals(other);
    }

    /** The other commands that have the keys of {@code event}, by name. */
    private List<Command> othersWith(Command command, KeyEvent event) {
        List<Command> others = new ArrayList<>();
        for (Command other : commands) {
            // One that follows another is not told beside it: it has what that one has.
            if (other != command && ownerOf(other) == null && hasKeys(other, event)) {
                others.add(other);
            }
        }
        others.sort(java.util.Comparator.comparing(Command::getText, String.CASE_INSENSITIVE_ORDER));
        return others;
    }

    /**
     * Keys were pressed for the command selected: they are its shortcut, unless other commands
     * have them - they are then told, and the keys are its only when they are taken.
     * {@code null} clears the shortcut.
     */
    void pressedFor(KeyEvent event) {
        Command selected = table.getSelectionModel().getSelectedItem();
        if (selected == null || ownerOf(selected) != null) {
            return;
        }
        if (event == null) {
            if (asked != null) {
                // What was asked and not taken is given up: the command keeps its keys.
                asked = null;
                showKeys();
            } else {
                change(new Change(null, false));
            }
        } else if (shown(selected) != null && shown(selected).match(event)) {
            // The keys it has: nothing to change, and no one to take them from - others may
            // have them too as they are given, and keep them.
            asked = null;
            showKeys();
        } else if (othersWith(selected, event).isEmpty()) {
            change(new Change(keysOf(event), false));
        } else {
            asked = event;
            showKeys();
        }
    }

    /** Takes the keys asked from the commands that have them: they are of the command selected, and the others have none. */
    private void take() {
        Command selected = table.getSelectionModel().getSelectedItem();
        if (selected == null || asked == null) {
            return;
        }
        for (Command other : othersWith(selected, asked)) {
            changes.put(other.getId(), new Change(null, false));
        }
        change(new Change(keysOf(asked), false));
    }

    /** Does {@code change} to the command selected; it is applied with the options. */
    private void change(Change change) {
        Command selected = table.getSelectionModel().getSelectedItem();
        if (selected == null || ownerOf(selected) != null) {
            return;
        }
        asked = null;
        changes.put(selected.getId(), change);
        table.refresh();
        showKeys();
        if (lookedFor != null) {
            // What is looked for by its keys may be no longer what is listed.
            look();
            table.getSelectionModel().select(selected);
        }
    }

    @Override
    public Node getComponent() {
        return root;
    }

    @Override
    public void load() {
        discard();
    }

    @Override
    public void apply() {
        if (keyMap != null) {
            for (Map.Entry<String, Change> change : changes.entrySet()) {
                if (change.getValue().byDefault()) {
                    keyMap.reset(change.getKey());
                } else {
                    // Also none: the command then has no keys, whatever it gives itself.
                    keyMap.setAccelerator(change.getKey(), change.getValue().keys());
                }
            }
        }
        discard();
    }

    @Override
    public void cancel() {
        discard();
    }

    private void discard() {
        changes.clear();
        asked = null;
        table.refresh();
        look();
        showKeys();
    }

    /** The shortcut of {@code command} as it is here: what was done to it and is not applied yet, or what the key map has. */
    KeyCombination shown(Command command) {
        Command owner = ownerOf(command);
        if (owner != null) {
            return shown(owner);
        }
        Change change = changes.get(command.getId());
        if (change != null) {
            return change.byDefault() ? command.getAccelerator() : change.keys();
        }
        return keyMap == null ? command.getAccelerator()
                : keyMap.accelerator(command.getId(), command.getAccelerator());
    }

    /**
     * The command whose keys run {@code command}, which has none of its own, as the Copy of
     * the files of a tree is run by those of Copy; {@code null} for one that has its own, or
     * whose owner is not among the commands.
     */
    private Command ownerOf(Command command) {
        String owner = command.getShortcutOwner();
        Command found = owner == null ? null : byId.get(owner);
        // Not one that says it follows itself, nor a chain of them: one step, as they are made.
        return found == null || found == command || found.getShortcutOwner() != null ? null : found;
    }

    Label followsLabel() {
        return follows;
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
        return clearShortcutSearch;
    }

    /** The field the keys of the command selected are pressed in; for tests. */
    TextField shortcutField() {
        return shortcut;
    }

    Button clearButton() {
        return clear;
    }

    Button resetButton() {
        return reset;
    }

    Button takeButton() {
        return take;
    }

    Label conflictLabel() {
        return conflict;
    }

    /** The table; for tests. */
    TableView<Command> commandTable() {
        return table;
    }

    private static String message(String key) {
        return NbBundle.getMessage(KeyMapOptionsPanel.class, key);
    }
}
