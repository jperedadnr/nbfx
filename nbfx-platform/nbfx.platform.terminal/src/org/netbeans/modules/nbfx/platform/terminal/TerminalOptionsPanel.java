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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ColorPicker;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.Spinner;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.Background;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import org.netbeans.api.nbfx.options.OptionsPanelController;
import org.netbeans.api.nbfx.options.OptionsRegistration;
import org.openide.util.NbBundle;

/**
 * The Terminal page of the Options window, laid out as the Output page: the font of the
 * terminals and its size, the lines one keeps of what scrolled off, and the colours of the text,
 * of what it is on and of the selection. What is set here is that of every terminal, the
 * {@link TerminalSettings}, and is theirs with OK or Apply.
 * <p>
 * A colour is the theme's until the user picks one in its place: the page shows the colour there
 * is now, Reset beside a colour drops the one picked for it and Use Theme Colors drops them all.
 * The colours picked are those of the theme there is: another theme has its own, and when the
 * theme changes with the page open, the page shows those.
 */
@OptionsRegistration(id = TerminalOptionsPanel.ID, categoryName = "Terminal", position = 31)
public final class TerminalOptionsPanel implements OptionsPanelController {

    /** The panel id, referenced by {@code @OptionsRegistration} and by Settings... of a terminal. */
    public static final String ID = "terminal";

    /** What a colour of the theme is shown as while the page is in no window, with no theme to ask. */
    private static final Color NO_THEME = Color.GRAY;
    /** The theme token each colour is, with none picked. */
    private static final Map<String, String> TOKENS = Map.of(
            TerminalSettings.FOREGROUND, "-nbfx-output-text",
            TerminalSettings.BACKGROUND, "-nbfx-editor-bg",
            TerminalSettings.SELECTION, "-nbfx-editor-selection");

    private final TerminalSettings settings;
    private final GridPane grid = new GridPane();
    private final ComboBox<String> family = new ComboBox<>();
    private final Spinner<Integer> size = new Spinner<>((int) TerminalSettings.MIN_FONT_SIZE,
            (int) TerminalSettings.MAX_FONT_SIZE, (int) TerminalSettings.DEFAULT_FONT_SIZE);
    private final Spinner<Integer> history = new Spinner<>(TerminalSettings.MIN_HISTORY,
            TerminalSettings.MAX_HISTORY, TerminalSettings.DEFAULT_HISTORY, 1000);
    private final CheckBox runInTerminal = new CheckBox(message("Options.runInTerminal"));
    private final Button themeColours = new Button(message("Options.themeColours"));
    /** By name: what picks the colour, and a node drawn in the colour of the theme, to read it from. */
    private final Map<String, ColorPicker> pickers = new LinkedHashMap<>();
    private final Map<String, Region> probes = new LinkedHashMap<>();
    /** By name: drops the colour picked, enabled while there is one. */
    private final Map<String, Button> resets = new LinkedHashMap<>();
    /** Follows the theme of the settings, which outlive the page, only while the page is in a window. */
    private final ChangeListener<String> themeListener = (obs, was, now) -> themeChanged();
    /** The theme the colours picked are of. */
    private String theme;
    /** The colours picked, not yet those of the terminals. */
    private final Map<String, Color> picked = new LinkedHashMap<>();
    /** Whether the page shows the settings: only then has it anything to apply. */
    private boolean loaded;
    /** Whether the page, and not the user, is setting the colour pickers. */
    private boolean showing;

    /** Creates the panel. Must run on the JavaFX Application Thread. */
    public TerminalOptionsPanel() {
        this(TerminalSettings.getDefault());
    }

    TerminalOptionsPanel(TerminalSettings settings) {
        this.settings = settings;
        grid.setHgap(8);
        grid.setVgap(8);
        grid.setPadding(new Insets(8));

        List<String> families = new ArrayList<>(Font.getFamilies());
        families.remove(TerminalSettings.DEFAULT_FONT_FAMILY);
        families.add(0, TerminalSettings.DEFAULT_FONT_FAMILY);
        family.setItems(FXCollections.observableArrayList(families));
        family.setVisibleRowCount(12);
        grid.addRow(0, label("Options.font", family), family, label("Options.fontSize", size), size);
        size.setPrefWidth(72);

        history.setEditable(true);
        history.setPrefWidth(110);
        history.setTooltip(new Tooltip(message("Options.history.tooltip")));
        // What is typed is the value once the keyboard leaves, and not only with Enter.
        history.focusedProperty().subscribe(focused -> {
            if (!focused) {
                commitHistory();
            }
        });
        grid.add(label("Options.history", history), 0, 1);
        grid.add(history, 1, 1);
        runInTerminal.setTooltip(new Tooltip(message("Options.runInTerminal.tooltip")));
        grid.add(runInTerminal, 0, 2, 4, 1);

        Label colours = new Label(message("Options.colours"));
        colours.setStyle("-fx-font-weight: bold;");
        GridPane.setMargin(colours, new Insets(8, 0, 0, 0));
        grid.add(colours, 0, 3, 4, 1);
        int row = 4;
        for (String name : TerminalSettings.COLOURS) {
            Button reset = new Button(message("Options.colour.reset"));
            reset.setTooltip(new Tooltip(message("Options.colour.reset.tooltip")));
            reset.setOnAction(e -> {
                picked.remove(name);
                showColours();
            });
            resets.put(name, reset);
            ColorPicker picker = new ColorPicker(NO_THEME);
            picker.valueProperty().subscribe(colour -> {
                if (!showing && colour != null) {
                    picked.put(name, opaque(colour));
                    reset.setDisable(false);
                }
            });
            // Nothing is picked yet: the picker was only given a colour to start with.
            picked.remove(name);
            reset.setDisable(true);
            pickers.put(name, picker);
            // Not laid out and of no size: it is only there to have the colour of the theme.
            Region probe = new Region();
            probe.setManaged(false);
            probe.setMouseTransparent(true);
            probe.setStyle("-fx-background-color: " + TOKENS.get(name) + ";");
            probes.put(name, probe);
            grid.add(label("Options.colour." + name, picker), 0, row);
            grid.add(picker, 1, row);
            grid.add(reset, 2, row++);
            grid.getChildren().add(probe);
        }
        themeColours.setTooltip(new Tooltip(message("Options.themeColours.tooltip")));
        themeColours.setOnAction(e -> {
            picked.clear();
            showColours();
        });
        grid.add(themeColours, 1, row++);
        Label note = new Label(message("Options.colours.note"));
        note.setWrapText(true);
        grid.add(note, 0, row, 4, 1);

        // The theme is the window's: its colours can be read once the page is in one.
        grid.sceneProperty().subscribe(scene -> {
            settings.themeProperty().removeListener(themeListener);
            if (scene != null) {
                settings.themeProperty().addListener(themeListener);
                // The theme may be another since the page was last in a window.
                themeChanged();
                Platform.runLater(this::showColours);
            }
        });
    }

    @Override
    public Node getComponent() {
        return grid;
    }

    /** Shows the settings, unless the page already does: what was changed in it and not applied stays. */
    @Override
    public void load() {
        if (loaded) {
            return;
        }
        String font = settings.fontFamilyProperty().get();
        if (!family.getItems().contains(font)) {
            family.getItems().add(font);
        }
        family.setValue(font);
        size.getValueFactory().setValue((int) Math.round(settings.fontSizeProperty().get()));
        history.getValueFactory().setValue(TerminalSettings.clampHistory(settings.historyProperty().get()));
        runInTerminal.setSelected(settings.runInTerminalProperty().get());
        picked.clear();
        picked.putAll(settings.coloursProperty().get());
        theme = settings.themeProperty().get();
        showColours();
        loaded = true;
    }

    @Override
    public void apply() {
        if (!loaded) {
            return;
        }
        commitHistory();
        settings.fontFamilyProperty().set(TerminalSettings.family(family.getValue()));
        settings.fontSizeProperty().set(size.getValue());
        settings.historyProperty().set(history.getValue());
        settings.runInTerminalProperty().set(runInTerminal.isSelected());
        settings.setColours(picked);
    }

    @Override
    public void cancel() {
        loaded = false;
    }

    /**
     * The theme changed with the page open: the colours picked are those of the new theme. What
     * was picked for the other and not applied is dropped, as it was picked to be read on it.
     */
    private void themeChanged() {
        if (!loaded || settings.themeProperty().get().equals(theme)) {
            return;
        }
        theme = settings.themeProperty().get();
        picked.clear();
        picked.putAll(settings.coloursProperty().get());
        showColours();
        // The colours of the theme can be read once the window has its style sheets.
        Platform.runLater(this::showColours);
    }

    /** Each picker at the colour picked or, with none, at the colour of the theme. */
    private void showColours() {
        showing = true;
        try {
            for (String name : TerminalSettings.COLOURS) {
                Color colour = picked.get(name);
                pickers.get(name).setValue(colour != null ? colour : themeColour(name));
                resets.get(name).setDisable(colour == null);
            }
        } finally {
            showing = false;
        }
    }

    /** The colour the theme of the window has for {@code name}. */
    private Color themeColour(String name) {
        Region probe = probes.get(name);
        if (probe.getScene() != null) {
            probe.applyCss();
            Background background = probe.getBackground();
            if (background != null && !background.getFills().isEmpty()
                    && background.getFills().get(0).getFill() instanceof Color colour) {
                return opaque(colour);
            }
        }
        return NO_THEME;
    }

    /** Makes what is typed for the lines kept the value, within its limits; what is no number is dropped. */
    private void commitHistory() {
        String digits = history.getEditor().getText() == null ? "" : history.getEditor().getText().replaceAll("[\\s,._]", "");
        if (digits.matches("\\d{1,9}")) {
            history.getValueFactory().setValue(TerminalSettings.clampHistory(Integer.parseInt(digits)));
        }
        history.getEditor().setText(history.getValueFactory().getConverter().toString(history.getValue()));
    }

    private static Color opaque(Color colour) {
        return Color.color(colour.getRed(), colour.getGreen(), colour.getBlue());
    }

    private static Label label(String key, Node of) {
        Label label = new Label(message(key));
        label.setLabelFor(of);
        return label;
    }

    private static String message(String key) {
        return NbBundle.getMessage(TerminalOptionsPanel.class, key);
    }

    // --- for tests ---

    ComboBox<String> familyBox() {
        return family;
    }

    Spinner<Integer> sizeSpinner() {
        return size;
    }

    CheckBox runInTerminalBox() {
        return runInTerminal;
    }

    Spinner<Integer> historySpinner() {
        return history;
    }

    ColorPicker picker(String name) {
        return pickers.get(name);
    }

    Button resetButton(String name) {
        return resets.get(name);
    }

    Button themeColoursButton() {
        return themeColours;
    }
}
