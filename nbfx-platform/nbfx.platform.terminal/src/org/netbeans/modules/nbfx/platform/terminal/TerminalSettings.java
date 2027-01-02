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

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.prefs.Preferences;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.DoubleProperty;
import javafx.beans.property.IntegerProperty;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.scene.paint.Color;
import org.netbeans.api.nbfx.theme.Theme;
import org.netbeans.api.nbfx.theme.ThemeManager;
import org.openide.util.Lookup;
import org.openide.util.NbPreferences;

/**
 * The look every terminal shares, as the consoles of the Output view share theirs: the font and
 * its size, the lines a terminal keeps of what scrolled off, and the colours the user picked in
 * place of those of the theme - of the text, of what it is on, of the selection - kept in the
 * {@code nbfx/terminal} preferences. The colours picked are those of one theme: each theme has
 * its own, so that a colour picked to be read on a light theme is not that of a dark one.
 * The Terminal page of the Options window is where all of them are set.
 * Used on the JavaFX Application Thread.
 */
final class TerminalSettings {

    static final double DEFAULT_FONT_SIZE = 13;
    static final double MIN_FONT_SIZE = 8;
    static final double MAX_FONT_SIZE = 40;
    /** The lines a terminal keeps of what scrolled off, unless the preferences say otherwise. */
    static final int DEFAULT_HISTORY = 10_000;
    static final int MIN_HISTORY = 100;
    static final int MAX_HISTORY = 1_000_000;
    /** The font the terminals are in unless the user picks a family: the fixed-width one of the system. */
    static final String DEFAULT_FONT_FAMILY = "Monospaced";

    /** The colour of the text that has none of its own. */
    static final String FOREGROUND = "foreground";
    /** The colour the text is on, where it has none of its own. */
    static final String BACKGROUND = "background";
    /** The colour under what is selected. */
    static final String SELECTION = "selection";
    /** The colours the user may set, in the order the Options window lists them. */
    static final List<String> COLOURS = List.of(FOREGROUND, BACKGROUND, SELECTION);

    /** The preferences node, by the {@code nbfx.<capability>.<key>} convention: {@code nbfx/terminal/fontSize}. */
    static final String NODE = "nbfx/terminal";
    private static final String KEY_FONT_SIZE = "fontSize";
    private static final String KEY_FONT_FAMILY = "fontFamily";
    private static final String KEY_HISTORY = "history";
    private static final String KEY_RUN_IN_TERMINAL = "runInTerminal";
    /** Before the theme and the name of a colour: {@code nbfx/terminal/colour.dark.background}. */
    private static final String KEY_COLOUR = "colour.";

    private static TerminalSettings instance;

    private final DoubleProperty fontSize = new SimpleDoubleProperty(this, "fontSize", DEFAULT_FONT_SIZE);
    private final StringProperty fontFamily = new SimpleStringProperty(this, "fontFamily", DEFAULT_FONT_FAMILY);
    private final IntegerProperty history = new SimpleIntegerProperty(this, "history", DEFAULT_HISTORY);
    private final BooleanProperty runInTerminal = new SimpleBooleanProperty(this, "runInTerminal", true);
    private final ReadOnlyObjectWrapper<Map<String, Color>> colours
            = new ReadOnlyObjectWrapper<>(this, "colours", Map.of());
    /** The id of the theme the colours are of; empty with no theme. */
    private final StringProperty theme = new SimpleStringProperty(this, "theme", "");
    /** The colours picked for each theme that was the theme since the start, by its id. */
    private final Map<String, Map<String, Color>> byTheme = new HashMap<>();
    /** Where the colours are kept; {@code null} for settings that are not saved. */
    private Preferences saved;

    /** Settings that are not saved, for a view on its own and for tests. */
    TerminalSettings() {
    }

    /** Settings whose colours, and nothing else, are kept in {@code saved}, for tests. */
    TerminalSettings(Preferences saved) {
        this.saved = saved;
        colours.set(coloursOf(""));
    }

    /** The settings of the terminals, read from the preferences and saved as they change. */
    static synchronized TerminalSettings getDefault() {
        if (instance == null) {
            TerminalSettings settings = new TerminalSettings();
            Preferences prefs = NbPreferences.root().node(NODE);
            settings.fontSize.set(clamp(prefs.getDouble(KEY_FONT_SIZE, DEFAULT_FONT_SIZE)));
            settings.fontFamily.set(family(prefs.get(KEY_FONT_FAMILY, DEFAULT_FONT_FAMILY)));
            settings.history.set(clampHistory(prefs.getInt(KEY_HISTORY, DEFAULT_HISTORY)));
            settings.runInTerminal.set(prefs.getBoolean(KEY_RUN_IN_TERMINAL, true));
            settings.saved = prefs;
            // The colours are those of the theme of the application, and follow it.
            ThemeManager themes = Lookup.getDefault().lookup(ThemeManager.class);
            if (themes != null) {
                Theme active = themes.theme().getValue();
                settings.theme.set(active == null ? "" : active.id());
                themes.theme().addListener((obs, was, now) -> settings.setTheme(now == null ? "" : now.id()));
            }
            settings.colours.set(settings.coloursOf(settings.theme.get()));
            settings.fontSize.addListener((obs, was, now) -> prefs.putDouble(KEY_FONT_SIZE, now.doubleValue()));
            settings.fontFamily.addListener((obs, was, now) -> prefs.put(KEY_FONT_FAMILY, family(now)));
            settings.history.addListener((obs, was, now) -> prefs.putInt(KEY_HISTORY, now.intValue()));
            settings.runInTerminal.addListener((obs, was, now) -> prefs.putBoolean(KEY_RUN_IN_TERMINAL, now));
            instance = settings;
        }
        return instance;
    }

    /** The size of the font of the terminals, in pixels. */
    DoubleProperty fontSizeProperty() {
        return fontSize;
    }

    /** The family of the font of the terminals: one of the system, or {@link #DEFAULT_FONT_FAMILY}. */
    StringProperty fontFamilyProperty() {
        return fontFamily;
    }

    /**
     * The lines a terminal keeps of what scrolled off its top: with more, the oldest go. It is
     * that of the terminals opened from now on; one that is open keeps what it was opened with.
     */
    IntegerProperty historyProperty() {
        return history;
    }

    /**
     * Whether a program the application runs - the Run of a project - runs in a terminal, where
     * it reads what is typed and draws as at a command line, and not in the Output window.
     */
    BooleanProperty runInTerminalProperty() {
        return runInTerminal;
    }

    /** The id of the theme the {@linkplain #coloursProperty() colours} are of; empty with none. */
    ReadOnlyStringProperty themeProperty() {
        return theme;
    }

    /**
     * The theme is now the one with the id {@code id}: the colours are those picked for it.
     * The theme of the application is followed without this, which is for it and for tests.
     */
    void setTheme(String id) {
        String now = id == null ? "" : id;
        if (!now.equals(theme.get())) {
            // The colours first: who is told of the theme finds its colours.
            colours.set(coloursOf(now));
            theme.set(now);
        }
    }

    /** The colours picked for the theme {@code id}: as kept, the first time they are asked for. */
    private Map<String, Color> coloursOf(String id) {
        return byTheme.computeIfAbsent(id, key -> {
            Map<String, Color> read = new LinkedHashMap<>();
            if (saved != null) {
                for (String name : COLOURS) {
                    Color colour = colour(saved.get(key(key, name), null));
                    if (colour != null) {
                        read.put(name, colour);
                    }
                }
            }
            return Map.copyOf(read);
        });
    }

    /** {@code colour.dark.background} for the background in the theme {@code dark}; {@code colour.background} with no theme. */
    private static String key(String theme, String name) {
        return KEY_COLOUR + (theme.isEmpty() ? "" : theme + ".") + name;
    }

    /**
     * The colours the user picked for the {@linkplain #themeProperty() theme}, by name - one of
     * {@link #COLOURS}. A colour that is not here is the theme's. The map is not modifiable:
     * {@link #setColours} replaces it, and another theme brings its own.
     */
    ReadOnlyObjectProperty<Map<String, Color>> coloursProperty() {
        return colours.getReadOnlyProperty();
    }

    /** Replaces the colours the user picked for the theme; what is not one of {@link #COLOURS} is left out. */
    void setColours(Map<String, Color> picked) {
        Map<String, Color> kept = new LinkedHashMap<>();
        for (String name : COLOURS) {
            Color colour = picked.get(name);
            if (colour != null) {
                kept.put(name, colour);
            }
        }
        if (kept.equals(colours.get())) {
            return;
        }
        Map<String, Color> now = Map.copyOf(kept);
        String of = theme.get();
        byTheme.put(of, now);
        if (saved != null) {
            for (String name : COLOURS) {
                Color colour = now.get(name);
                if (colour == null) {
                    saved.remove(key(of, name));
                } else {
                    saved.put(key(of, name), hex(colour));
                }
            }
        }
        colours.set(now);
    }

    /** {@code #RRGGBB}: the colours of a terminal are opaque. */
    static String hex(Color colour) {
        return String.format(Locale.ROOT, "#%02X%02X%02X", Math.round(colour.getRed() * 255),
                Math.round(colour.getGreen() * 255), Math.round(colour.getBlue() * 255));
    }

    /** The colour {@code value} is, or {@code null} when it is none. */
    private static Color colour(String value) {
        if (value == null) {
            return null;
        }
        try {
            Color colour = Color.web(value);
            return Color.color(colour.getRed(), colour.getGreen(), colour.getBlue());
        } catch (IllegalArgumentException notAColour) {
            return null;
        }
    }

    /** A family as it is kept: the default for none. */
    static String family(String family) {
        String name = family == null ? "" : family.trim();
        return name.isEmpty() ? DEFAULT_FONT_FAMILY : name;
    }

    static int clampHistory(int lines) {
        return Math.max(MIN_HISTORY, Math.min(MAX_HISTORY, lines));
    }

    /** One pixel larger, up to {@link #MAX_FONT_SIZE}. */
    void largerFont() {
        fontSize.set(clamp(fontSize.get() + 1));
    }

    /** One pixel smaller, down to {@link #MIN_FONT_SIZE}. */
    void smallerFont() {
        fontSize.set(clamp(fontSize.get() - 1));
    }

    private static double clamp(double size) {
        return Math.max(MIN_FONT_SIZE, Math.min(MAX_FONT_SIZE, size));
    }
}
