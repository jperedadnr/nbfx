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

import java.math.BigInteger;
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
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.Spinner;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.Background;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import org.netbeans.api.nbfx.options.OptionsDisplayer;
import org.netbeans.api.nbfx.options.OptionsPanelController;
import org.netbeans.api.nbfx.options.OptionsRegistration;
import org.openide.util.NbBundle;

/**
 * The Output page of the Options window: the font of the consoles and its size, whether long
 * lines wrap, the lines a console keeps, and the colours of the text. What is set here is that of
 * every console, the {@link OutputSettings}, and is theirs with OK or Apply.
 * <p>
 * A colour is the theme's until the user picks one in its place: the page shows the colour the
 * text is in now, Reset beside a colour drops the one picked for it and Use Theme Colors drops
 * them all. The colours picked are those of the theme there is: another theme has its own, and
 * when the theme changes with the page open, the page shows those.
 */
@OptionsRegistration(id = OutputOptionsPanel.ID, categoryName = "Output", position = 30)
public final class OutputOptionsPanel implements OptionsPanelController {

    /** The id of the page of the terminals in the Options window, where the place of a program run is set. */
    private static final String TERMINAL_PAGE = "terminal";

    /** The panel id, referenced by {@code @OptionsRegistration} and by Settings... in the menu of a console. */
    public static final String ID = "output";

    /** What a colour of the theme is shown as while the page is in no window, with no theme to ask. */
    private static final Color NO_THEME = Color.GRAY;

    private final OutputSettings settings;
    private final GridPane grid = new GridPane();
    private final ComboBox<String> family = new ComboBox<>();
    private final Spinner<Integer> size = new Spinner<>((int) OutputSettings.MIN_FONT_SIZE,
            (int) OutputSettings.MAX_FONT_SIZE, (int) OutputSettings.DEFAULT_FONT_SIZE);
    private final CheckBox wrap = new CheckBox(message("Options.wrapText"));
    private final Spinner<Integer> lines = new Spinner<>(OutputSettings.MIN_LINE_LIMIT,
            OutputSettings.MAX_LINE_LIMIT, OutputSettings.DEFAULT_LINE_LIMIT, 1000);
    /** Says why what is typed for the lines kept is not the value: out of its limits, or no number. */
    private final Label linesNote = new Label();
    private final Button themeColours = new Button(message("Options.themeColours"));
    /** By theme token: what picks the colour, and a node drawn in the colour of the theme, to read it from. */
    private final Map<String, ColorPicker> pickers = new LinkedHashMap<>();
    private final Map<String, Region> probes = new LinkedHashMap<>();
    /** By theme token: drops the colour picked, enabled while there is one. */
    private final Map<String, Button> resets = new LinkedHashMap<>();
    /**
     * Follows the theme of the settings, which outlive the page, only while the page is in a
     * window: a page that was closed leaves nothing in them.
     */
    private final ChangeListener<String> themeListener = (obs, was, now) -> themeChanged();
    /** The theme the colours picked are of. */
    private String theme;
    /** The colours picked, not yet those of the consoles. */
    private final Map<String, Color> picked = new LinkedHashMap<>();
    /** Whether the page shows the settings: only then has it anything to apply. */
    private boolean loaded;
    /** Whether the page, and not the user, is setting the colour pickers. */
    private boolean showing;

    /** Creates the panel. Must run on the JavaFX Application Thread. */
    public OutputOptionsPanel() {
        this(OutputSettings.getDefault());
    }

    OutputOptionsPanel(OutputSettings settings) {
        this.settings = settings;
        grid.setHgap(8);
        grid.setVgap(8);
        grid.setPadding(new Insets(8));

        List<String> families = new ArrayList<>(Font.getFamilies());
        families.remove(OutputSettings.DEFAULT_FONT_FAMILY);
        families.add(0, OutputSettings.DEFAULT_FONT_FAMILY);
        family.setItems(FXCollections.observableArrayList(families));
        family.setVisibleRowCount(12);
        grid.addRow(0, label("Options.font", family), family, label("Options.fontSize", size), size);
        size.setPrefWidth(72);

        grid.add(wrap, 0, 1, 4, 1);

        lines.setEditable(true);
        lines.setPrefWidth(110);
        lines.setTooltip(new Tooltip(message("Options.lineLimit.tooltip")));
        // What is typed is the value once the keyboard leaves, and not only with Enter.
        lines.focusedProperty().subscribe(focused -> {
            if (!focused) {
                commitLines();
            }
        });
        // Said as it is typed, and still there once the value was put within its limits.
        lines.getEditor().textProperty().subscribe(typed -> linesNote.setText(linesNote(typed)));
        linesNote.setStyle("-fx-text-fill: -nbfx-output-error;");
        grid.add(label("Options.lineLimit", lines), 0, 2);
        grid.add(lines, 1, 2);
        grid.add(linesNote, 2, 2, 2, 1);

        Label colours = new Label(message("Options.colours"));
        colours.setStyle("-fx-font-weight: bold;");
        GridPane.setMargin(colours, new Insets(8, 0, 0, 0));
        grid.add(colours, 0, 3, 4, 1);
        int row = 4;
        for (String token : OutputSettings.COLOUR_TOKENS) {
            Button reset = new Button(message("Options.colour.reset"));
            reset.setTooltip(new Tooltip(message("Options.colour.reset.tooltip")));
            reset.setDisable(true);
            reset.setOnAction(e -> {
                picked.remove(token);
                showColours();
            });
            resets.put(token, reset);
            ColorPicker picker = new ColorPicker(NO_THEME);
            picker.valueProperty().subscribe(colour -> {
                if (!showing && colour != null) {
                    picked.put(token, opaque(colour));
                    reset.setDisable(false);
                }
            });
            // Nothing is picked yet: the picker was only given a colour to start with.
            picked.remove(token);
            reset.setDisable(true);

            pickers.put(token, picker);
            // Not laid out and of no size: it is only there to have the colour of the theme.
            Region probe = new Region();
            probe.setManaged(false);
            probe.setMouseTransparent(true);
            probe.setStyle("-fx-background-color: " + token + ";");
            probes.put(token, probe);
            grid.add(label("Options.colour." + token.substring("-nbfx-output-".length()), picker), 0, row);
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
        grid.add(note, 0, row++, 4, 1);
        // Where a program runs is a setting of the terminals: this page says where it is.
        Hyperlink programs = new Hyperlink(message("Options.programs"));
        programs.setTooltip(new Tooltip(message("Options.programs.tooltip")));
        programs.setOnAction(e -> {
            OptionsDisplayer options = OptionsDisplayer.getDefault();
            if (options != null) {
                options.open(TERMINAL_PAGE);
            }
        });
        programs.setPadding(new Insets(8, 0, 0, 0));
        grid.add(programs, 0, row, 4, 1);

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
        wrap.setSelected(settings.wrapTextProperty().get());
        lines.getValueFactory().setValue(OutputSettings.clampLines(settings.lineLimitProperty().get()));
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
        commitLines();
        settings.fontFamilyProperty().set(OutputSettings.family(family.getValue()));
        settings.fontSizeProperty().set(size.getValue());
        settings.wrapTextProperty().set(wrap.isSelected());
        settings.lineLimitProperty().set(lines.getValue());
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
            for (String token : OutputSettings.COLOUR_TOKENS) {
                Color colour = picked.get(token);
                pickers.get(token).setValue(colour != null ? colour : themeColour(token));
                resets.get(token).setDisable(colour == null);
            }
        } finally {
            showing = false;
        }
    }

    /** The colour the theme of the window has for {@code token}. */
    private Color themeColour(String token) {
        Region probe = probes.get(token);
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

    /**
     * Makes what is typed for the lines kept the value, within its limits; what is no number is
     * dropped. When the value is not what was typed, the note beside it goes on saying why.
     */
    private void commitLines() {
        String why = linesNote(lines.getEditor().getText());
        Long typed = lineCount(lines.getEditor().getText());
        if (typed != null) {
            lines.getValueFactory().setValue((int) Math.max(OutputSettings.MIN_LINE_LIMIT,
                    Math.min(OutputSettings.MAX_LINE_LIMIT, typed)));
        }
        lines.getEditor().setText(lines.getValueFactory().getConverter().toString(lines.getValue()));
        linesNote.setText(why);
    }

    /** The number typed as {@code text}, with or without separators of thousands; {@code null} when it is none. */
    private static Long lineCount(String text) {
        String digits = text == null ? "" : text.replaceAll("[\\s,._]", "");
        if (!digits.matches("[+-]?\\d+")) {
            return null;
        }
        // However many digits: more than a long holds is still a number, and too many lines.
        BigInteger count = new BigInteger(digits);
        return count.min(BigInteger.valueOf(Long.MAX_VALUE)).max(BigInteger.valueOf(Long.MIN_VALUE)).longValue();
    }

    /** Why {@code typed} is not a value for the lines kept: no number, or out of the limits; empty when it is one. */
    static String linesNote(String typed) {
        Long count = lineCount(typed);
        if (count == null) {
            return message("Options.lineLimit.invalid");
        }
        if (count < OutputSettings.MIN_LINE_LIMIT) {
            return NbBundle.getMessage(OutputOptionsPanel.class, "Options.lineLimit.low", OutputSettings.MIN_LINE_LIMIT);
        }
        if (count > OutputSettings.MAX_LINE_LIMIT) {
            return NbBundle.getMessage(OutputOptionsPanel.class, "Options.lineLimit.high", OutputSettings.MAX_LINE_LIMIT);
        }
        return "";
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
        return NbBundle.getMessage(OutputOptionsPanel.class, key);
    }

    // --- for tests ---

    ComboBox<String> familyBox() {
        return family;
    }

    Spinner<Integer> sizeSpinner() {
        return size;
    }

    CheckBox wrapBox() {
        return wrap;
    }

    String linesNoteText() {
        return linesNote.getText();
    }

    Spinner<Integer> linesSpinner() {
        return lines;
    }

    ColorPicker picker(String token) {
        return pickers.get(token);
    }

    Button resetButton(String token) {
        return resets.get(token);
    }

    Button themeColoursButton() {
        return themeColours;
    }
}
