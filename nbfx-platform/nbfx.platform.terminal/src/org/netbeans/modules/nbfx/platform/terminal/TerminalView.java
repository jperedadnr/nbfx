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
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import javafx.animation.AnimationTimer;
import javafx.beans.InvalidationListener;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextInputDialog;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.control.ScrollBar;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.Background;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.scene.paint.Paint;
import javafx.scene.text.Font;
import javafx.scene.text.FontPosture;
import javafx.scene.text.FontWeight;
import javafx.scene.text.Text;
import org.netbeans.api.nbfx.options.OptionsDisplayer;
import org.openide.util.NbBundle;

/**
 * Draws a terminal and types into it: the screen of a {@link TerminalSession} as a grid of
 * cells on a canvas, the keys pressed sent to its program, a selection to copy and a
 * scroll bar over the lines that scrolled off. The terminal is as many columns and rows as fit
 * in the view, and follows its size.
 * <p>
 * The colours are the theme's: the sixteen named ones and the text of the Output window, on
 * the background of the editor. They are read from the style sheet through children styled
 * with them, as a canvas has no styles of its own. The screen is drawn again, when the session
 * has something new, once for a frame.
 */
public final class TerminalView extends Region {

    private static final boolean MAC = System.getProperty("os.name", "").toLowerCase().contains("mac");
    private static final String[] FAMILIES = {"Menlo", "Consolas", "DejaVu Sans Mono", "Liberation Mono"};
    /** The levels of red, green and blue of the 216 colours of the palette after the sixteen named ones. */
    private static final int[] CUBE = {0, 95, 135, 175, 215, 255};
    private static final int FOREGROUND = 16;
    private static final int BACKGROUND = 17;
    private static final int SELECTION = 18;
    private static final int MATCH = 19;
    private static final Color[] DEFAULTS = defaults();

    private final Canvas canvas = new Canvas();
    private final ScrollBar scrollBar = new ScrollBar();
    /** Children that take the colours of the theme: the sixteen named ones, the text, the background, the selection, what was found. */
    private final Region[] swatches = new Region[20];
    private final Color[] palette = new Color[256];
    private final Font[] fonts = new Font[4];
    private double cellWidth;
    private double cellHeight;
    private double baseline;
    /** How far the text is from what is behind it, at the least, where a program chose both: the ratio of {@link #contrast}. */
    private static final double READABLE = 3;
    /**
     * Where the first row is drawn, down from the top of the canvas. With lines scrolled off, the
     * rows stand on the bottom of the view and the room that is no whole row is above them, with
     * the end of the line before them in it: as the view grows or shrinks, the text stays where
     * it is and a line comes in or goes out at the top, a pixel at a time. With nothing scrolled
     * off, the text begins at the top.
     */
    private double gridTop;
    private final TerminalSettings settings;
    /** The font and the colours follow the settings while the view is in a window. */
    private final InvalidationListener settingsListener = observable -> applySettings();
    private final AnimationTimer timer = new AnimationTimer() {
        @Override
        public void handle(long now) {
            if (dragging && now - dragScrolled >= DRAG_SCROLL_NANOS) {
                dragScrolled = now;
                scrollWithTheDrag();
            }
            drawIfChanged();
        }
    };

    private final ContextMenu menu = new ContextMenu();
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper(this, "title", "");
    private TerminalSession session;
    private Runnable onEnterWhenEnded;
    private Runnable onNewTerminal;
    private Runnable onClose;
    /** How many lines above the last ones the view shows: 0 at the bottom. */
    private int scrolledBack;
    private long drawn = -1;
    private boolean redraw = true;
    private boolean adjusting;
    /** The two ends of the selection, each a line - counted from the oldest kept - and a column; -1 without one. */
    private int anchorLine = -1;
    private int anchorColumn;
    private int headLine;
    private int headColumn;
    /** Whether the mouse is dragged with its button down, and where it last was: past the top or the bottom, the view scrolls. */
    private boolean dragging;
    private double dragX;
    private double dragY;
    private long dragScrolled;
    private static final long DRAG_SCROLL_NANOS = 40_000_000L;
    /** The characters of a word, with letters and digits: those of a path, of an address and of an option. */
    private static final String WORD_CHARACTERS = "_-./~@%+#=:?&";
    /** The button whose press went to the program, which hears of it until it is up; -1 with none. */
    private int reportedButton = -1;
    /** The cell the program was last told the mouse is in. */
    private int reportedColumn = -1;
    private int reportedRow = -1;
    /** A turn of the wheel is no more than this many lines to a program: a fast one is not a flood. */
    private static final int MAX_WHEEL_TURNS = 5;
    /** The link under the mouse while the key that follows links is held: underlined, and followed by a click. */
    private static final java.util.regex.Pattern PROGRAM_PATH = java.util.regex.Pattern.compile(
            "[A-Za-z]:\\\\(?:[^\\\\]+\\\\)*([^\\\\]+)\\.[Ee][Xx][Ee]$");
    private boolean namedByProgram = true;
    private TerminalLinks.Link hovered;
    /** The revision of the session its folder was last asked for at. */
    private long directoryAsked = -1;
    private TerminalLinks.Opener opener = TerminalLinks.DEFAULT;
    /** Where the mouse last was over the terminal; negative when it is not over it. */
    private double mouseX = -1;
    private double mouseY = -1;
    private final TerminalFindBar findBar = new TerminalFindBar(this);
    /** What is looked for while the find bar is open, or null; and whether as it is typed, capitals and all. */
    private String sought;
    private boolean soughtMatchCase;
    /** Where it is, in the order of the text; found again whenever the terminal has something new. */
    private List<Match> matches = List.of();
    private long searched = -1;
    /** The title the user gave the terminal, in place of the one its program gives it; null without one. */
    private String givenTitle;

    /** A stretch of text that was found: from a line and a column to before another, the lines counted from the oldest kept. */
    record Match(int fromLine, int fromColumn, int toLine, int toColumn) {
    }

    /** A view with settings of its own, that nothing changes. */
    public TerminalView() {
        this(new TerminalSettings());
    }

    /** A view in the font and the colours of {@code settings}, which it follows while it is in a window. */
    TerminalView(TerminalSettings settings) {
        this.settings = Objects.requireNonNull(settings);
        getStyleClass().add("terminal-view");
        getStylesheets().add(Objects.requireNonNull(TerminalView.class.getResource("terminal.css")).toExternalForm());
        setFocusTraversable(true);

        applySettings();

        for (int i = 0; i < swatches.length; i++) {
            Region swatch = new Region();
            swatch.setManaged(false);
            swatch.setMouseTransparent(true);
            swatch.getStyleClass().add("terminal-color-" + (i < 16 ? String.valueOf(i)
                    : i == FOREGROUND ? "foreground" : i == BACKGROUND ? "background"
                    : i == SELECTION ? "selection" : "match"));
            swatch.backgroundProperty().addListener((observable, old, now) -> redraw = true);
            swatches[i] = swatch;
        }
        for (int i = 16; i < 232; i++) {
            int c = i - 16;
            palette[i] = Color.rgb(CUBE[c / 36], CUBE[c / 6 % 6], CUBE[c % 6]);
        }
        for (int i = 232; i < 256; i++) {
            palette[i] = Color.grayRgb(8 + 10 * (i - 232));
        }

        scrollBar.setOrientation(Orientation.VERTICAL);
        scrollBar.setFocusTraversable(false);
        scrollBar.setVisible(false);
        scrollBar.valueProperty().addListener((observable, old, now) -> {
            if (!adjusting) {
                scrolledBack = (int) Math.round(scrollBar.getMax() - now.doubleValue());
                redraw = true;
            }
        });
        getChildren().addAll(swatches);
        getChildren().addAll(canvas, scrollBar, findBar);

        addEventHandler(KeyEvent.KEY_PRESSED, this::keyPressed);
        addEventHandler(KeyEvent.KEY_TYPED, this::keyTyped);
        // The links: shown while the key that follows them is held with the mouse over one.
        addEventHandler(KeyEvent.KEY_PRESSED, event -> hover(mouseX, mouseY, MAC ? event.isMetaDown() : event.isControlDown()));
        addEventHandler(KeyEvent.KEY_RELEASED, event -> hover(mouseX, mouseY, MAC ? event.isMetaDown() : event.isControlDown()));
        addEventHandler(MouseEvent.MOUSE_MOVED, this::linkUnderMouse);
        addEventHandler(MouseEvent.MOUSE_EXITED, event -> {
            mouseX = -1;
            mouseY = -1;
            hover(-1, -1, false);
        });
        addEventHandler(MouseEvent.MOUSE_PRESSED, this::mousePressed);
        addEventHandler(MouseEvent.MOUSE_DRAGGED, this::mouseDragged);
        addEventHandler(MouseEvent.MOUSE_RELEASED, this::mouseReleased);
        addEventHandler(MouseEvent.MOUSE_MOVED, this::mouseMoved);
        addEventHandler(ScrollEvent.SCROLL, this::scrolled);
        focusedProperty().addListener((observable, old, now) -> {
            redraw = true;
            if (session != null && !session.isEnded() && session.read(TerminalScreen::isFocusReports)) {
                // The program asked to be told: xterm's focus in and focus out.
                session.type(now ? "\u001B[I" : "\u001B[O");
            }
            if (!now) {
                // The key may be let go where the terminal does not hear of it.
                hover(-1, -1, false);
            }
        });
        sceneProperty().addListener((observable, old, now) -> {
            settings.fontFamilyProperty().removeListener(settingsListener);
            settings.fontSizeProperty().removeListener(settingsListener);
            settings.coloursProperty().removeListener(settingsListener);
            if (now == null) {
                timer.stop();
            } else {
                // The settings outlive the view: it hears of them only while it is shown.
                settings.fontFamilyProperty().addListener(settingsListener);
                settings.fontSizeProperty().addListener(settingsListener);
                settings.coloursProperty().addListener(settingsListener);
                applySettings();
                timer.start();
            }
        });

        // The menu of the consoles of the Output view, less what a terminal has not: the keys
        // beside the items are those the view takes itself, shown here and not bound.
        KeyCombination.Modifier[] keys = MAC
                ? new KeyCombination.Modifier[] {KeyCombination.META_DOWN}
                : new KeyCombination.Modifier[] {KeyCombination.CONTROL_DOWN, KeyCombination.SHIFT_DOWN};
        MenuItem newTab = item("Terminal.newTab", null, () -> run(onNewTerminal));
        MenuItem copy = item("Terminal.copy", new KeyCodeCombination(KeyCode.C, keys), this::copy);
        MenuItem paste = item("Terminal.paste", new KeyCodeCombination(KeyCode.V, keys), this::paste);
        MenuItem selectAll = item("Terminal.selectAll", new KeyCodeCombination(KeyCode.A, keys), this::selectAll);
        MenuItem larger = item("Terminal.largerFont", new KeyCodeCombination(KeyCode.UP, keys), settings::largerFont);
        MenuItem smaller = item("Terminal.smallerFont", new KeyCodeCombination(KeyCode.DOWN, keys), settings::smallerFont);
        MenuItem options = item("Terminal.settings", null, TerminalView::showSettings);
        MenuItem clear = item("Terminal.clear", new KeyCodeCombination(KeyCode.L, keys), this::clear);
        MenuItem close = item("Terminal.close", null, () -> run(onClose));
        MenuItem find = item("Terminal.find", new KeyCodeCombination(KeyCode.F, keys), this::openFind);
        MenuItem next = item("Terminal.findNext", new KeyCodeCombination(KeyCode.G, keys), this::findNext);
        KeyCombination.Modifier[] back = MAC
                ? new KeyCombination.Modifier[] {KeyCombination.META_DOWN, KeyCombination.SHIFT_DOWN}
                : new KeyCombination.Modifier[] {KeyCombination.CONTROL_DOWN, KeyCombination.SHIFT_DOWN, KeyCombination.ALT_DOWN};
        MenuItem previous = item("Terminal.findPrevious", new KeyCodeCombination(KeyCode.G, back), this::findPrevious);
        MenuItem setTitle = item("Terminal.setTitle", null, this::askForTitle);
        menu.getItems().setAll(newTab, new SeparatorMenuItem(), copy, paste, selectAll, new SeparatorMenuItem(),
                find, next, previous, new SeparatorMenuItem(),
                larger, smaller, options, new SeparatorMenuItem(), setTitle, clear, close);
        menu.setOnShowing(event -> {
            newTab.setDisable(onNewTerminal == null);
            copy.setDisable(selectedText().isEmpty());
            paste.setDisable(session == null || session.isEnded());
            larger.setDisable(settings.fontSizeProperty().get() >= TerminalSettings.MAX_FONT_SIZE);
            smaller.setDisable(settings.fontSizeProperty().get() <= TerminalSettings.MIN_FONT_SIZE);
            options.setDisable(OptionsDisplayer.getDefault() == null);
            clear.setDisable(session == null);
            close.setDisable(onClose == null);
            find.setDisable(session == null);
            selectAll.setDisable(session == null);
            next.setDisable(session == null);
            previous.setDisable(session == null);
        });
        setOnContextMenuRequested(event -> {
            if (inFindBar(event.getTarget())) {
                return;
            }
            if (reportedButton >= 0) {
                // The press that asks for the menu went to the program: Shift held gives the terminal's own.
                event.consume();
                return;
            }
            if (!isFocused()) {
                requestFocus();
            }
            menu.hide();
            menu.show(this, event.getScreenX(), event.getScreenY());
            event.consume();
        });
        // A press in the terminal is not one outside its window: the menu does not hide by itself.
        addEventFilter(MouseEvent.MOUSE_PRESSED, event -> menu.hide());
    }

    private static MenuItem item(String key, KeyCombination keys, Runnable action) {
        MenuItem item = new MenuItem(NbBundle.getMessage(TerminalView.class, key));
        item.setAccelerator(keys);
        item.setOnAction(event -> action.run());
        return item;
    }

    private static void run(Runnable action) {
        if (action != null) {
            action.run();
        }
    }

    /** The Terminal page of the Options window, where the look of the terminals is set. */
    static void showSettings() {
        OptionsDisplayer options = OptionsDisplayer.getDefault();
        if (options != null) {
            options.open(TerminalOptionsPanel.ID);
        }
    }

    /**
     * Takes the font of the settings: a cell is as wide as a character of it and as high as a
     * line, and the terminal then has other columns and rows in the same room. The colours of
     * the settings are asked for as the view draws.
     */
    private void applySettings() {
        String family = settings.fontFamilyProperty().get();
        if (family == null || family.isBlank() || family.equalsIgnoreCase(TerminalSettings.DEFAULT_FONT_FAMILY)) {
            // The fixed-width font of the system, by name: the logical one is not always one.
            family = "monospaced";
            for (String candidate : FAMILIES) {
                if (Font.getFamilies().contains(candidate)) {
                    family = candidate;
                    break;
                }
            }
        }
        double size = settings.fontSizeProperty().get();
        fonts[0] = Font.font(family, size);
        fonts[1] = Font.font(family, FontWeight.BOLD, size);
        fonts[2] = Font.font(family, FontPosture.ITALIC, size);
        fonts[3] = Font.font(family, FontWeight.BOLD, FontPosture.ITALIC, size);
        Text measure = new Text("W");
        measure.setFont(fonts[0]);
        cellWidth = measure.getLayoutBounds().getWidth();
        cellHeight = Math.ceil(measure.getLayoutBounds().getHeight());
        baseline = measure.getBaselineOffset();
        redraw = true;
        requestLayout();
    }

    private static Color[] defaults() {
        // The colours of xterm, for a view with no theme: on white.
        int[] rgb = {0x000000, 0xCD0000, 0x00CD00, 0xCDCD00, 0x0000EE, 0xCD00CD, 0x00CDCD, 0xE5E5E5,
            0x7F7F7F, 0xFF0000, 0x00FF00, 0xFFFF00, 0x5C5CFF, 0xFF00FF, 0x00FFFF, 0xFFFFFF,
            0x000000, 0xFFFFFF, 0x89BCED, 0xFFB442};
        Color[] colors = new Color[rgb.length];
        for (int i = 0; i < rgb.length; i++) {
            colors[i] = Color.rgb(rgb[i] >> 16, rgb[i] >> 8 & 0xFF, rgb[i] & 0xFF);
        }
        return colors;
    }

    /** Shows {@code session}, and types into it; {@code null} shows nothing. */
    /** The session shown, or {@code null}. */
    TerminalSession session() {
        return session;
    }

    public void setSession(TerminalSession session) {
        this.session = session;
        scrolledBack = 0;
        anchorLine = -1;
        drawn = -1;
        redraw = true;
        requestLayout();
    }

    public TerminalSession getSession() {
        return session;
    }

    /** What New Tab of the menu does: without it the item is disabled. */
    void setOnNewTerminal(Runnable onNewTerminal) {
        this.onNewTerminal = onNewTerminal;
    }

    /** What Close of the menu does: without it the item is disabled. */
    void setOnClose(Runnable onClose) {
        this.onClose = onClose;
    }

    /** What Enter does once what ran in the terminal has ended: start it again, say. */
    public void setOnEnterWhenEnded(Runnable onEnterWhenEnded) {
        this.onEnterWhenEnded = onEnterWhenEnded;
    }

    /** The title the program in the terminal gave it, as last drawn; empty when it gave none. */
    public ReadOnlyStringProperty titleProperty() {
        return title.getReadOnlyProperty();
    }

    /** The width of a cell, for whoever sizes the view in columns. */
    public double cellWidth() {
        return cellWidth;
    }

    /** The height of a cell, for whoever sizes the view in rows. */
    public double cellHeight() {
        return cellHeight;
    }

    @Override
    protected double computePrefWidth(double height) {
        return snappedLeftInset() + 80 * cellWidth + scrollBar.prefWidth(-1) + snappedRightInset();
    }

    @Override
    protected double computePrefHeight(double width) {
        return snappedTopInset() + 24 * cellHeight + snappedBottomInset();
    }

    @Override
    protected double computeMinWidth(double height) {
        return 0;
    }

    @Override
    protected double computeMinHeight(double width) {
        return 0;
    }

    @Override
    protected void layoutChildren() {
        double x = snappedLeftInset();
        double y = snappedTopInset();
        double bar = snapSizeX(scrollBar.prefWidth(-1));
        double width = Math.max(0, getWidth() - x - snappedRightInset() - bar);
        double all = Math.max(0, getWidth() - x - snappedRightInset());
        double under = findBar.isManaged() ? Math.min(snapSizeY(findBar.prefHeight(all)), getHeight()) : 0;
        double height = Math.max(0, getHeight() - y - snappedBottomInset() - under);
        findBar.resizeRelocate(x, y + height, all, under);
        canvas.relocate(x, y);
        canvas.setWidth(width);
        canvas.setHeight(height);
        scrollBar.resizeRelocate(x + width, y, bar, height);
        if (session != null && width >= cellWidth && height >= cellHeight) {
            session.resize((int) (width / cellWidth), (int) (height / cellHeight));
        }
        redraw = true;
        if (getScene() != null) {
            // A canvas of another size is blank: drawn now, and not a frame later.
            drawIfChanged();
        }
    }

    private void drawIfChanged() {
        if (session == null) {
            if (redraw) {
                redraw = false;
                GraphicsContext g = canvas.getGraphicsContext2D();
                g.setFill(color(BACKGROUND));
                g.fillRect(0, 0, canvas.getWidth(), canvas.getHeight());
            }
            return;
        }
        long revision = session.revision();
        if (!redraw && revision == drawn) {
            return;
        }
        if (hovered != null && revision != drawn) {
            // The text went from under the mouse, or came under it: the link is of what was there.
            hover(-1, -1, false);
        }
        drawn = revision;
        redraw = false;
        session.read(screen -> {
            if (sought != null && searched != revision) {
                // The terminal has something new: what is looked for is where it now is.
                searched = revision;
                matches = search(screen);
                showFound();
            }
            draw(screen);
            return null;
        });
    }

    /** The colour of the theme for {@code swatch}, or that of xterm before the style sheet is applied or without a theme. */
    private Color color(int swatch) {
        if (swatch >= FOREGROUND && swatch <= SELECTION) {
            Color picked = settings.coloursProperty().get().get(swatch == FOREGROUND ? TerminalSettings.FOREGROUND
                    : swatch == BACKGROUND ? TerminalSettings.BACKGROUND : TerminalSettings.SELECTION);
            if (picked != null) {
                return picked;
            }
        }
        Background background = swatches[swatch].getBackground();
        if (background != null && !background.getFills().isEmpty()) {
            Paint fill = background.getFills().get(0).getFill();
            if (fill instanceof Color color) {
                return color;
            }
        }
        return DEFAULTS[swatch];
    }

    private Color resolve(int color, int whenDefault) {
        if (CellStyle.isRgb(color)) {
            int rgb = CellStyle.rgb(color);
            return Color.rgb(rgb >> 16, rgb >> 8 & 0xFF, rgb & 0xFF);
        }
        if (CellStyle.isIndexed(color)) {
            int index = CellStyle.index(color);
            return index < 16 ? color(index) : palette[index];
        }
        return color(whenDefault);
    }

    private void draw(TerminalScreen screen) {
        int kept = screen.isAlternate() ? 0 : screen.scrollbackSize();
        scrolledBack = Math.max(0, Math.min(scrolledBack, kept));
        String named = screen.title();
        title.set(givenTitle != null ? givenTitle : named == null ? "" : titleOf(named));
        adjusting = true;
        scrollBar.setVisible(kept > 0);
        scrollBar.setMax(kept);
        scrollBar.setVisibleAmount(kept == 0 ? 0 : (double) screen.rows() * kept / (kept + screen.rows()));
        scrollBar.setBlockIncrement(Math.max(1, screen.rows() - 1));
        scrollBar.setValue(kept - scrolledBack);
        adjusting = false;

        GraphicsContext g = canvas.getGraphicsContext2D();
        int defaultForeground = screen.isReverseVideo() ? BACKGROUND : FOREGROUND;
        int defaultBackground = screen.isReverseVideo() ? FOREGROUND : BACKGROUND;
        Color ground = color(defaultBackground);
        Color selection = color(SELECTION);
        g.setFill(ground);
        g.fillRect(0, 0, canvas.getWidth(), canvas.getHeight());
        int first = kept - scrolledBack;
        Color found = color(MATCH);
        gridTop = kept > 0 ? Math.max(0, Math.floor(canvas.getHeight() - screen.rows() * cellHeight)) : 0;
        // The end of the line before the first row, in the room above it.
        int above = gridTop > 0 && first > 0 ? 1 : 0;
        boolean[][] marked = marked(first - above, screen.rows() + above, screen.columns());
        for (int row = -above; row < screen.rows(); row++) {
            int number = first + row;
            TerminalLine line = number < kept ? screen.scrollbackLine(number) : screen.line(number - kept);
            double y = gridTop + row * cellHeight;
            int columns = Math.min(line.columns(), screen.columns());
            // The backgrounds first, a stretch of one colour at a time: a glyph may reach out of its cell.
            int from = 0;
            Color running = null;
            for (int column = 0; column <= columns; column++) {
                Color back = null;
                if (column < columns) {
                    if (isSelected(first + row, column)) {
                        back = selection;
                    } else if (marked != null && marked[row + above][column]) {
                        back = found;
                    } else {
                        boolean inverse = (line.attributes(column) & CellStyle.INVERSE) != 0;
                        int own = inverse ? line.foreground(column) : line.background(column);
                        if (inverse || !CellStyle.isDefault(own)) {
                            back = resolve(own, inverse ? defaultForeground : defaultBackground);
                        }
                    }
                }
                if (!Objects.equals(back, running)) {
                    if (running != null) {
                        fillCells(g, running, from, column, y);
                    }
                    running = back;
                    from = column;
                }
            }
            for (int column = 0; column < columns; column++) {
                short attributes = line.attributes(column);
                if ((attributes & (CellStyle.WIDE_REST | CellStyle.HIDDEN)) != 0) {
                    continue;
                }
                int codePoint = line.codePoint(column);
                boolean decorated = (attributes & (CellStyle.UNDERLINE | CellStyle.STRIKETHROUGH)) != 0;
                if (codePoint == ' ' && !decorated) {
                    continue;
                }
                boolean inverse = (attributes & CellStyle.INVERSE) != 0;
                Color fore = resolve(inverse ? line.background(column) : line.foreground(column),
                        inverse ? defaultBackground : defaultForeground);
                if (inverse || !CellStyle.isDefault(line.background(column))) {
                    // On a background of its own: the colours of a theme are made to be read on the theme's, not on each other.
                    fore = readable(fore, background(line, column, defaultForeground, defaultBackground));
                }
                if ((attributes & CellStyle.FAINT) != 0) {
                    fore = fore.deriveColor(0, 1, 1, 0.6);
                }
                g.setFill(fore);
                double x = column * cellWidth;
                int cells = (attributes & CellStyle.WIDE) != 0 ? 2 : 1;
                if (codePoint != ' ') {
                    g.setFont(fonts[fontOf(codePoint, attributes)]);
                    g.fillText(line.text(column), x, y + baseline, cells * cellWidth);
                }
                if ((attributes & CellStyle.UNDERLINE) != 0) {
                    g.fillRect(x, y + baseline + 1, cells * cellWidth, 1);
                }
                if ((attributes & CellStyle.STRIKETHROUGH) != 0) {
                    g.fillRect(x, y + Math.round(cellHeight / 2), cells * cellWidth, 1);
                }
            }
        }
        if (hovered != null) {
            // The link under the mouse, underlined in the colour of the text.
            g.setFill(color(defaultForeground));
            for (int number = Math.max(first, hovered.fromLine()); number <= Math.min(first + screen.rows() - 1, hovered.toLine()); number++) {
                int from = number == hovered.fromLine() ? hovered.fromColumn() : 0;
                int to = number == hovered.toLine() ? hovered.toColumn() : screen.columns();
                double left = Math.round(from * cellWidth);
                g.fillRect(left, gridTop + (number - first) * cellHeight + baseline + 1, Math.round(to * cellWidth) - left, 1);
            }
        }
        if (screen.isCursorVisible() && scrolledBack == 0 && !session.isEnded()) {
            drawCursor(g, screen, defaultForeground, defaultBackground);
        }
    }

    /** The colour behind the cell {@code column} of {@code line}: its own, or that of the terminal. */
    private Color background(TerminalLine line, int column, int defaultForeground, int defaultBackground) {
        boolean inverse = (line.attributes(column) & CellStyle.INVERSE) != 0;
        return resolve(inverse ? line.foreground(column) : line.background(column),
                inverse ? defaultForeground : defaultBackground);
    }

    /**
     * The font of a character: the lines and blocks a program draws frames with are never bold,
     * since the bold font may not have them, and what stands in for them there sits elsewhere
     * in the cell - the sides of a frame would not meet.
     */
    private static int fontOf(int codePoint, short attributes) {
        boolean frame = codePoint >= 0x2500 && codePoint <= 0x259F || codePoint >= 0x23BA && codePoint <= 0x23BD;
        return ((attributes & CellStyle.BOLD) != 0 && !frame ? 1 : 0) + ((attributes & CellStyle.ITALIC) != 0 ? 2 : 0);
    }

    /**
     * {@code fore} as it can be read on {@code back}: itself where the two differ enough, and
     * else lighter or darker until they do. The same colour on itself is left: a program
     * that writes so means not to be read.
     */
    static Color readable(Color fore, Color back) {
        if (fore.equals(back) || contrast(fore, back) >= READABLE) {
            return fore;
        }
        Color towards = contrast(Color.WHITE, back) >= contrast(Color.BLACK, back) ? Color.WHITE : Color.BLACK;
        for (int step = 1; step < 10; step++) {
            Color nearer = fore.interpolate(towards, step / 10.0);
            if (contrast(nearer, back) >= READABLE) {
                return nearer;
            }
        }
        return towards;
    }

    /** How far apart two colours are to the eye, from 1 for the same to 21 for black and white: the ratio of WCAG. */
    static double contrast(Color one, Color other) {
        double a = luminance(one);
        double b = luminance(other);
        return (Math.max(a, b) + 0.05) / (Math.min(a, b) + 0.05);
    }

    private static double luminance(Color color) {
        return 0.2126 * linear(color.getRed()) + 0.7152 * linear(color.getGreen()) + 0.0722 * linear(color.getBlue());
    }

    private static double linear(double part) {
        return part <= 0.03928 ? part / 12.92 : Math.pow((part + 0.055) / 1.055, 2.4);
    }

    private void fillCells(GraphicsContext g, Color color, int from, int to, double y) {
        double left = Math.round(from * cellWidth);
        g.setFill(color);
        g.fillRect(left, y, Math.round(to * cellWidth) - left, cellHeight);
    }

    /**
     * The cursor: a block, a line under its cell or a bar before it, as the program asked; hollow
     * without the focus. It has the colour of the text of the terminal, or another where its
     * cell has a background that would hide it.
     */
    private void drawCursor(GraphicsContext g, TerminalScreen screen, int defaultForeground, int defaultBackground) {
        int column = screen.cursorColumn();
        TerminalLine line = screen.line(screen.cursorRow());
        if ((line.attributes(column) & CellStyle.WIDE_REST) != 0 && column > 0) {
            column--;
        }
        int cells = (line.attributes(column) & CellStyle.WIDE) != 0 ? 2 : 1;
        double x = Math.round(column * cellWidth);
        double y = gridTop + screen.cursorRow() * cellHeight;
        double width = Math.round((column + cells) * cellWidth) - x;
        Color under = background(line, column, defaultForeground, defaultBackground);
        Color fore = color(defaultForeground);
        if (contrast(fore, under) < READABLE) {
            Color ground = color(defaultBackground);
            fore = contrast(ground, under) >= READABLE ? ground
                    : contrast(Color.WHITE, under) >= contrast(Color.BLACK, under) ? Color.WHITE : Color.BLACK;
        }
        if (!isFocused()) {
            g.setStroke(fore);
            g.setLineWidth(1);
            g.strokeRect(x + 0.5, y + 0.5, width - 1, cellHeight - 1);
            return;
        }
        g.setFill(fore);
        int shape = screen.cursorShape();
        if (shape == 3 || shape == 4) {
            g.fillRect(x, y + cellHeight - 2, width, 2);
        } else if (shape == 5 || shape == 6) {
            g.fillRect(x, y, 2, cellHeight);
        } else {
            g.fillRect(x, y, width, cellHeight);
            if (line.codePoint(column) != ' ') {
                g.setFill(under);
                g.setFont(fonts[fontOf(line.codePoint(column), (short) (line.attributes(column) & CellStyle.BOLD))]);
                g.fillText(line.text(column), column * cellWidth, y + baseline, cells * cellWidth);
            }
        }
    }

    // ---- Keys ----

    private void keyPressed(KeyEvent event) {
        if (session == null) {
            return;
        }
        KeyCode code = event.getCode();
        boolean clipboardKeys = MAC ? event.isMetaDown() : event.isControlDown() && event.isShiftDown();
        if (clipboardKeys && code == KeyCode.A && event.getTarget() == this) {
            selectAll();
            event.consume();
            return;
        }
        if (clipboardKeys && code == KeyCode.F) {
            openFind();
            event.consume();
            return;
        }
        if (clipboardKeys && code == KeyCode.G) {
            if (MAC ? event.isShiftDown() : event.isAltDown()) {
                findPrevious();
            } else {
                findNext();
            }
            event.consume();
            return;
        }
        if (event.getTarget() != this) {
            // Typed in the find bar: not for the program.
            return;
        }
        if (clipboardKeys && code == KeyCode.C) {
            copy();
            event.consume();
            return;
        }
        if (clipboardKeys && code == KeyCode.V) {
            paste();
            event.consume();
            return;
        }
        if (clipboardKeys && (code == KeyCode.UP || code == KeyCode.DOWN)) {
            if (code == KeyCode.UP) {
                settings.largerFont();
            } else {
                settings.smallerFont();
            }
            event.consume();
            return;
        }
        if (clipboardKeys && code == KeyCode.L) {
            clear();
            event.consume();
            return;
        }
        if (event.isMetaDown()) {
            // A shortcut of the application.
            return;
        }
        if (session.isEnded()) {
            if (code == KeyCode.ENTER && onEnterWhenEnded != null) {
                onEnterWhenEnded.run();
                event.consume();
            }
            return;
        }
        boolean[] modes = session.read(screen -> new boolean[] {screen.isApplicationCursorKeys(), screen.isNewLineMode()});
        // On a Mac the Option key types characters of its own; elsewhere Alt makes a command of a key.
        String sent = KeyEncoder.pressed(code, event.isShiftDown(), event.isAltDown() && !MAC, event.isControlDown(),
                modes[0], modes[1]);
        if (sent != null) {
            type(sent);
            event.consume();
        }
    }

    private void keyTyped(KeyEvent event) {
        if (session == null || session.isEnded() || event.getTarget() != this
                || event.isMetaDown() || event.isControlDown() && !event.isAltDown()) {
            // Control with a key was sent when the key was pressed; Control with Alt types a character on some keyboards.
            return;
        }
        String sent = KeyEncoder.typed(event.getCharacter(), event.isAltDown() && !event.isControlDown() && !MAC);
        if (sent != null) {
            type(sent);
            event.consume();
        }
    }

    /** What is typed goes to the program, and the view shows where it is typed: the bottom, with no selection. */
    private void type(String text) {
        scrolledBack = 0;
        anchorLine = -1;
        redraw = true;
        session.type(text);
    }

    // ---- Selection, clipboard, scrolling ----

    private void mousePressed(MouseEvent event) {
        if (inFindBar(event.getTarget())) {
            return;
        }
        requestFocus();
        // The press is the terminal's: a tab pane it is in would take the keyboard for itself.
        event.consume();
        reportedButton = -1;
        // A link is followed even where a program has the mouse: the key that follows it is the terminal's.
        if (event.getButton() == MouseButton.PRIMARY && linkKey(event)) {
            hover(event.getX(), event.getY(), true);
            if (hovered != null) {
                // Followed, and neither selected from nor told to the program.
                follow(hovered);
                anchorLine = -1;
                return;
            }
        }
        if (reportMouse(MouseEncoder.PRESS, button(event.getButton()), event)) {
            // The program's: it hears of the button until that is up again.
            reportedButton = button(event.getButton());
            return;
        }
        if (session == null || event.getButton() != MouseButton.PRIMARY) {
            return;
        }
        dragging = false;
        if (event.getClickCount() == 2) {
            selectWordAt(event.getX(), event.getY());
            return;
        }
        if (event.getClickCount() >= 3) {
            selectLineAt(event.getY());
            return;
        }
        int[] cell = cellAt(event.getX(), event.getY());
        anchorLine = cell[0];
        anchorColumn = cell[1];
        headLine = cell[0];
        headColumn = cell[1];
        redraw = true;
    }

    /** The line, counted from the oldest kept, and the column of the cell a point of the view is in. */
    private int[] cellUnder(TerminalScreen screen, double x, double y) {
        int kept = screen.isAlternate() ? 0 : screen.scrollbackSize();
        int row = Math.max(0, Math.min(screen.rows() - 1, (int) ((y - canvas.getLayoutY() - gridTop) / cellHeight)));
        int column = Math.max(0, Math.min(screen.columns() - 1, (int) ((x - canvas.getLayoutX()) / cellWidth)));
        return new int[] {kept - Math.min(scrolledBack, kept) + row, column};
    }

    private static TerminalLine lineAt(TerminalScreen screen, int number) {
        return TerminalLinks.lineAt(screen, number);
    }

    private static boolean isWordCell(TerminalLine line, int column) {
        int codePoint = line.codePoint(column);
        return (line.attributes(column) & CellStyle.WIDE_REST) != 0 || Character.isLetterOrDigit(codePoint)
                || WORD_CHARACTERS.indexOf(codePoint) >= 0;
    }

    /**
     * Selects the word at a point of the view: its letters and digits with the characters of a
     * path or an address, over the end of a line that goes on in the next. Anything else there
     * is selected alone, and a blank not at all.
     */
    void selectWordAt(double x, double y) {
        if (session == null) {
            return;
        }
        session.read(screen -> {
            int[] cell = cellUnder(screen, x, y);
            int total = (screen.isAlternate() ? 0 : screen.scrollbackSize()) + screen.rows();
            TerminalLine line = lineAt(screen, cell[0]);
            if (cell[1] >= line.columns()) {
                return null;
            }
            if (!isWordCell(line, cell[1])) {
                if (line.codePoint(cell[1]) == ' ') {
                    anchorLine = -1;
                } else {
                    select(cell[0], cell[1], cell[0], cell[1] + ((line.attributes(cell[1]) & CellStyle.WIDE) != 0 ? 2 : 1));
                }
                redraw = true;
                return null;
            }
            int fromLine = cell[0];
            int fromColumn = cell[1];
            while (true) {
                if (fromColumn > 0) {
                    if (!isWordCell(lineAt(screen, fromLine), fromColumn - 1)) {
                        break;
                    }
                    fromColumn--;
                } else if (fromLine > 0 && lineAt(screen, fromLine - 1).isWrapped()
                        && isWordCell(lineAt(screen, fromLine - 1), lineAt(screen, fromLine - 1).columns() - 1)) {
                    fromLine--;
                    fromColumn = lineAt(screen, fromLine).columns() - 1;
                } else {
                    break;
                }
            }
            int toLine = cell[0];
            int toColumn = cell[1] + 1;
            while (true) {
                TerminalLine at = lineAt(screen, toLine);
                if (toColumn < at.columns()) {
                    if (!isWordCell(at, toColumn)) {
                        break;
                    }
                    toColumn++;
                } else if (at.isWrapped() && toLine + 1 < total && isWordCell(lineAt(screen, toLine + 1), 0)) {
                    toLine++;
                    toColumn = 1;
                } else {
                    break;
                }
            }
            select(fromLine, fromColumn, toLine, toColumn);
            return null;
        });
    }

    /** Selects the line at a height of the view, with those it goes on in and those it goes on from. */
    void selectLineAt(double y) {
        if (session == null) {
            return;
        }
        session.read(screen -> {
            int total = (screen.isAlternate() ? 0 : screen.scrollbackSize()) + screen.rows();
            int first = cellUnder(screen, 0, y)[0];
            int last = first;
            while (first > 0 && lineAt(screen, first - 1).isWrapped()) {
                first--;
            }
            while (last + 1 < total && lineAt(screen, last).isWrapped()) {
                last++;
            }
            select(first, 0, last, lineAt(screen, last).columns());
            return null;
        });
    }

    /** Selects all the terminal has: what scrolled off it and what it shows, to the last line with something. */
    public void selectAll() {
        if (session == null) {
            return;
        }
        session.read(screen -> {
            int last = (screen.isAlternate() ? 0 : screen.scrollbackSize()) + screen.rows() - 1;
            while (last > 0 && lineAt(screen, last).length() == 0) {
                last--;
            }
            select(0, 0, last, lineAt(screen, last).columns());
            return null;
        });
    }

    /**
     * With the mouse dragged past the top or the bottom of the terminal, shows a line further -
     * more of them the further the mouse is - and the selection goes with it.
     */
    void scrollWithTheDrag() {
        if (session == null || !dragging || anchorLine < 0) {
            return;
        }
        double top = canvas.getLayoutY();
        double bottom = top + canvas.getHeight();
        double past = dragY < top ? top - dragY : dragY > bottom ? dragY - bottom : 0;
        if (past == 0) {
            return;
        }
        int lines = 1 + (int) (past / (2 * cellHeight));
        int kept = session.read(screen -> screen.isAlternate() ? 0 : screen.scrollbackSize());
        scrolledBack = Math.max(0, Math.min(kept, scrolledBack + (dragY < top ? lines : -lines)));
        int[] cell = cellAt(dragX, dragY);
        headLine = cell[0];
        headColumn = cell[1];
        redraw = true;
    }

    private void mouseReleased(MouseEvent event) {
        dragging = false;
        if (reportedButton >= 0 && !inFindBar(event.getTarget())) {
            report(MouseEncoder.RELEASE, reportedButton, event.getX(), event.getY(),
                    event.isShiftDown(), event.isAltDown(), event.isControlDown());
        }
    }

    private void mouseMoved(MouseEvent event) {
        if (!inFindBar(event.getTarget())) {
            reportMouse(MouseEncoder.MOTION, MouseEncoder.NO_BUTTON, event);
        }
    }

    private static int button(MouseButton button) {
        return switch (button) {
            case PRIMARY -> MouseEncoder.LEFT;
            case MIDDLE -> MouseEncoder.MIDDLE;
            case SECONDARY -> MouseEncoder.RIGHT;
            default -> -1;
        };
    }

    /**
     * Tells the program what the mouse did, if it asked to be told and Shift is not held: with
     * Shift the mouse is the terminal's own, to select with and to ask for its menu, whatever
     * the program asked.
     *
     * @return whether the mouse is the program's now, told or not
     */
    private boolean reportMouse(int kind, int button, MouseEvent event) {
        if (button < 0 || event.isShiftDown()) {
            return false;
        }
        return report(kind, button, event.getX(), event.getY(), false, event.isAltDown(), event.isControlDown());
    }

    /** Tells the program, when it asked to be told; a move within a cell is told once. */
    private boolean report(int kind, int button, double x, double y, boolean shift, boolean alt, boolean control) {
        if (session == null || session.isEnded()) {
            return false;
        }
        int[] at = session.read(screen -> new int[] {screen.mouseTracking(), screen.isMouseSgr() ? 1 : 0,
            Math.max(0, Math.min(screen.columns() - 1, (int) ((x - canvas.getLayoutX()) / cellWidth))),
            Math.max(0, Math.min(screen.rows() - 1, (int) ((y - canvas.getLayoutY() - gridTop) / cellHeight)))});
        if (at[0] == MouseEncoder.NONE) {
            return false;
        }
        if (kind == MouseEncoder.MOTION) {
            if (at[2] == reportedColumn && at[3] == reportedRow) {
                return true;
            }
        }
        reportedColumn = at[2];
        reportedRow = at[3];
        String sent = MouseEncoder.encode(at[0], at[1] == 1, kind, button, at[2], at[3], shift, alt, control);
        if (sent != null) {
            session.type(sent);
        }
        return true;
    }

    // ---- Links ----

    private static boolean linkKey(MouseEvent event) {
        return MAC ? event.isMetaDown() : event.isControlDown();
    }

    private void linkUnderMouse(MouseEvent event) {
        if (inFindBar(event.getTarget())) {
            mouseX = -1;
            mouseY = -1;
            hover(-1, -1, false);
            return;
        }
        mouseX = event.getX();
        mouseY = event.getY();
        hover(mouseX, mouseY, linkKey(event));
    }

    /**
     * Finds the link under a point of the view, with the key that follows links held, and shows
     * it: underlined, the mouse a hand over it. Without the key, or off any link, none shows.
     */
    private void hover(double x, double y, boolean key) {
        TerminalLinks.Link link = null;
        if (key && session != null && x >= 0 && y >= 0) {
            long revision = session.revision();
            if (revision != directoryAsked) {
                // Something ran since: the shell may be elsewhere, which the next look at a path knows.
                directoryAsked = revision;
                session.askDirectory();
            }
            link = session.read(screen -> {
                int[] cell = cellUnder(screen, x, y);
                return TerminalLinks.at(screen, cell[0], cell[1], session.directory());
            });
        }
        if (!Objects.equals(link, hovered)) {
            hovered = link;
            setCursor(link == null ? null : javafx.scene.Cursor.HAND);
            redraw = true;
        }
    }

    private void follow(TerminalLinks.Link link) {
        if (link.uri() != null) {
            opener.browse(link.uri());
        } else if (link.file() != null) {
            opener.edit(link.file(), link.line(), link.column());
        }
    }

    /**
     * The title a program gave, as a tab shows it: a console of Windows is named by the whole
     * path of its program until that names itself, and here by the name of the program alone -
     * {@code Administrator: C:\Windows\System32\cmd.exe} is {@code Administrator: cmd}.
     */
    static String shortTitle(String title) {
        return PROGRAM_PATH.matcher(title).replaceFirst("$1");
    }

    /** Whether {@code title} is the one a console of Windows has before its program gives one: the path of that program. */
    static boolean isProgramPath(String title) {
        return PROGRAM_PATH.matcher(title).find();
    }

    private String titleOf(String named) {
        if (!namedByProgram && isProgramPath(named)) {
            // The program gave no title: the terminal has the name its tab was given.
            return "";
        }
        return shortTitle(named);
    }

    /**
     * Whether a console that its program did not name is named by that program, as a terminal
     * with a shell is - {@code powershell} -, or has no title of its own, as the terminal of a
     * run, whose tab is then named by what runs: it would be {@code cmd} for every script.
     */
    void setNamedByProgram(boolean namedByProgram) {
        this.namedByProgram = namedByProgram;
        redraw = true;
    }

    /** What follows the links of this terminal, for tests. */
    void setLinkOpener(TerminalLinks.Opener opener) {
        this.opener = opener;
    }

    /** The link shown as one, for tests. */
    TerminalLinks.Link hoveredLink() {
        return hovered;
    }

    private void mouseDragged(MouseEvent event) {
        if (reportedButton >= 0) {
            if (!inFindBar(event.getTarget())) {
                report(MouseEncoder.MOTION, reportedButton, event.getX(), event.getY(),
                        event.isShiftDown(), event.isAltDown(), event.isControlDown());
            }
            return;
        }
        if (session == null || anchorLine < 0 || event.getButton() != MouseButton.PRIMARY || inFindBar(event.getTarget())) {
            return;
        }
        if (event.getClickCount() > 1) {
            // A word or a line was selected by the press: a hand that moves between clicks does not undo it.
            return;
        }
        dragging = true;
        dragX = event.getX();
        dragY = event.getY();
        int[] cell = cellAt(event.getX(), event.getY());
        headLine = cell[0];
        headColumn = cell[1];
        redraw = true;
    }

    /** The line, counted from the oldest kept, and the column under a point of the view. */
    private int[] cellAt(double x, double y) {
        return session.read(screen -> {
            int kept = screen.isAlternate() ? 0 : screen.scrollbackSize();
            int row = Math.max(0, Math.min(screen.rows() - 1, (int) ((y - canvas.getLayoutY() - gridTop) / cellHeight)));
            int column = Math.max(0, Math.min(screen.columns(), (int) Math.round((x - canvas.getLayoutX()) / cellWidth)));
            return new int[] {kept - Math.min(scrolledBack, kept) + row, column};
        });
    }

    /** Whether the cell is between the two ends of the selection, the first included and the last not. */
    private boolean isSelected(int line, int column) {
        if (anchorLine < 0 || anchorLine == headLine && anchorColumn == headColumn) {
            return false;
        }
        boolean forward = anchorLine < headLine || anchorLine == headLine && anchorColumn <= headColumn;
        int fromLine = forward ? anchorLine : headLine;
        int fromColumn = forward ? anchorColumn : headColumn;
        int toLine = forward ? headLine : anchorLine;
        int toColumn = forward ? headColumn : anchorColumn;
        return (line > fromLine || line == fromLine && column >= fromColumn)
                && (line < toLine || line == toLine && column < toColumn);
    }

    /** Selects from a line and a column to before another, the lines counted from the oldest kept. */
    void select(int fromLine, int fromColumn, int toLine, int toColumn) {
        anchorLine = fromLine;
        anchorColumn = fromColumn;
        headLine = toLine;
        headColumn = toColumn;
        redraw = true;
    }

    /** The text selected: its lines without the blanks at their ends, and one that goes on in the next joined to it. */
    public String selectedText() {
        if (session == null || anchorLine < 0) {
            return "";
        }
        return session.read(screen -> {
            int kept = screen.isAlternate() ? 0 : screen.scrollbackSize();
            int first = Math.min(anchorLine, headLine);
            int last = Math.min(Math.max(anchorLine, headLine), kept + screen.rows() - 1);
            StringBuilder text = new StringBuilder();
            for (int number = first; number <= last; number++) {
                TerminalLine line = number < kept ? screen.scrollbackLine(number) : screen.line(number - kept);
                StringBuilder selected = new StringBuilder();
                boolean toTheEnd = false;
                for (int column = 0; column < line.columns(); column++) {
                    if (isSelected(number, column) && (line.attributes(column) & CellStyle.WIDE_REST) == 0) {
                        selected.append(line.text(column));
                        toTheEnd = column == line.columns() - 1;
                    }
                }
                boolean goesOn = line.isWrapped() && toTheEnd;
                text.append(goesOn ? selected : selected.toString().stripTrailing());
                if (number < last && !goesOn) {
                    text.append('\n');
                }
            }
            return text.toString();
        });
    }

    /** Puts the text selected on the clipboard; nothing without a selection. */
    public void copy() {
        String text = selectedText();
        if (!text.isEmpty()) {
            ClipboardContent content = new ClipboardContent();
            content.putString(text);
            Clipboard.getSystemClipboard().setContent(content);
        }
    }

    /** Forgets what scrolled off and what is above the line of the cursor, which is then the first. */
    public void clear() {
        if (session != null) {
            scrolledBack = 0;
            anchorLine = -1;
            session.clear();
        }
    }

    /** Sends the text of the clipboard to the program, as pasted. */
    public void paste() {
        if (session == null || session.isEnded()) {
            return;
        }
        String text = Clipboard.getSystemClipboard().getString();
        if (text != null && !text.isEmpty()) {
            scrolledBack = 0;
            anchorLine = -1;
            redraw = true;
            session.paste(text);
        }
    }

    // ---- Find ----

    private boolean inFindBar(Object target) {
        for (Node node = target instanceof Node at ? at : null; node != null && node != this; node = node.getParent()) {
            if (node == findBar) {
                return true;
            }
        }
        return false;
    }

    /** Shows the find bar under the terminal, with the keyboard: what is typed in it is looked for. */
    public void openFind() {
        if (session == null) {
            return;
        }
        findBar.open();
        requestLayout();
    }

    /** Hides the find bar, takes the marks off the text and gives the terminal the keyboard. */
    public void closeFind() {
        findBar.close();
        sought = null;
        matches = List.of();
        redraw = true;
        requestLayout();
        requestFocus();
    }

    /**
     * Looks for {@code text} in what the terminal shows and in what scrolled off it, a line that
     * goes on in the next as one; every place it is at is marked, and the first of them from the
     * top of what is shown - or the one already selected - is selected and shown.
     */
    void find(String text, boolean matchCase) {
        sought = text == null || text.isEmpty() ? null : text;
        soughtMatchCase = matchCase;
        redraw = true;
        if (session == null || sought == null) {
            matches = List.of();
            findBar.showCount(-1, 0);
            return;
        }
        int[] top = session.read(screen -> {
            searched = session.revision();
            matches = search(screen);
            int kept = screen.isAlternate() ? 0 : screen.scrollbackSize();
            return new int[] {kept - Math.min(scrolledBack, kept)};
        });
        int at = current();
        if (at < 0 && !matches.isEmpty()) {
            Match selected = selection();
            int from = selected != null ? selected.fromLine() : top[0];
            int column = selected != null ? selected.fromColumn() : 0;
            at = 0;
            for (int i = 0; i < matches.size(); i++) {
                Match match = matches.get(i);
                if (match.fromLine() > from || match.fromLine() == from && match.fromColumn() >= column) {
                    at = i;
                    break;
                }
            }
            goTo(matches.get(at));
        }
        showFound();
    }

    /** Goes to the match after the selection, the first one from the last; opens the bar when it is closed. */
    public void findNext() {
        step(true);
    }

    /** Goes to the match before the selection, the last one from the first; opens the bar when it is closed. */
    public void findPrevious() {
        step(false);
    }

    private void step(boolean forward) {
        if (session == null) {
            return;
        }
        if (!findBar.isVisible()) {
            // On what was looked for last.
            openFind();
            return;
        }
        if (matches.isEmpty()) {
            return;
        }
        int at = current();
        if (at < 0) {
            Match selected = selection();
            at = forward ? -1 : matches.size();
            if (selected != null) {
                for (int i = 0; i < matches.size(); i++) {
                    Match match = matches.get(i);
                    boolean before = match.fromLine() < selected.fromLine()
                            || match.fromLine() == selected.fromLine() && match.fromColumn() < selected.fromColumn();
                    if (before) {
                        at = forward ? i : i + 1;
                    }
                }
            }
        }
        at = Math.floorMod(at + (forward ? 1 : -1), matches.size());
        goTo(matches.get(at));
        showFound();
    }

    /** Selects a match, so that Copy takes it, and scrolls it into what is shown. */
    private void goTo(Match match) {
        select(match.fromLine(), match.fromColumn(), match.toLine(), match.toColumn());
        session.read(screen -> {
            int kept = screen.isAlternate() ? 0 : screen.scrollbackSize();
            int first = kept - Math.min(scrolledBack, kept);
            if (match.fromLine() < first || match.toLine() >= first + screen.rows()) {
                int wanted = Math.max(0, Math.min(kept, match.fromLine() - screen.rows() / 2));
                scrolledBack = kept - wanted;
            }
            return null;
        });
    }

    /** The selection as a match is: from its first end to its last; null without one. */
    private Match selection() {
        if (anchorLine < 0 || anchorLine == headLine && anchorColumn == headColumn) {
            return null;
        }
        boolean forward = anchorLine < headLine || anchorLine == headLine && anchorColumn <= headColumn;
        return forward ? new Match(anchorLine, anchorColumn, headLine, headColumn)
                : new Match(headLine, headColumn, anchorLine, anchorColumn);
    }

    /** Which of the matches the selection is, or -1. */
    private int current() {
        Match selected = selection();
        return selected == null ? -1 : matches.indexOf(selected);
    }

    private void showFound() {
        findBar.showCount(current(), matches.size());
    }

    /** The matches, for tests. */
    List<Match> matches() {
        return matches;
    }

    /** The find bar, for tests. */
    TerminalFindBar findBar() {
        return findBar;
    }

    /** Where what is looked for is in the lines of a screen: a line that goes on in the next is one with it. */
    private List<Match> search(TerminalScreen screen) {
        List<Match> all = new ArrayList<>();
        int kept = screen.isAlternate() ? 0 : screen.scrollbackSize();
        int total = kept + screen.rows();
        int length = sought.length();
        StringBuilder text = new StringBuilder();
        int[] lines = new int[256];
        int[] columns = new int[256];
        int number = 0;
        while (number < total) {
            text.setLength(0);
            boolean goesOn = true;
            while (goesOn && number < total) {
                TerminalLine line = number < kept ? screen.scrollbackLine(number) : screen.line(number - kept);
                goesOn = line.isWrapped();
                int end = goesOn ? line.columns() : line.length();
                for (int column = 0; column < end; column++) {
                    if ((line.attributes(column) & CellStyle.WIDE_REST) != 0) {
                        continue;
                    }
                    String cell = line.text(column);
                    if (text.length() + cell.length() > lines.length) {
                        lines = Arrays.copyOf(lines, 2 * (text.length() + cell.length()));
                        columns = Arrays.copyOf(columns, lines.length);
                    }
                    for (int i = 0; i < cell.length(); i++) {
                        lines[text.length() + i] = number;
                        columns[text.length() + i] = column;
                    }
                    text.append(cell);
                }
                number++;
            }
            String whole = text.toString();
            for (int at = 0; at + length <= whole.length(); at++) {
                if (whole.regionMatches(!soughtMatchCase, at, sought, 0, length)) {
                    int last = at + length - 1;
                    int lastLine = lines[last];
                    TerminalLine line = lastLine < kept ? screen.scrollbackLine(lastLine) : screen.line(lastLine - kept);
                    int width = (line.attributes(columns[last]) & CellStyle.WIDE) != 0 ? 2 : 1;
                    all.add(new Match(lines[at], columns[at], lastLine, columns[last] + width));
                    at = last;
                }
            }
        }
        return all;
    }

    /** The cells of the rows shown that are of a match; null with none. */
    private boolean[][] marked(int first, int rows, int columns) {
        if (matches.isEmpty()) {
            return null;
        }
        boolean[][] marked = new boolean[rows][columns + 1];
        for (Match match : matches) {
            if (match.toLine() < first || match.fromLine() >= first + rows) {
                continue;
            }
            for (int line = Math.max(first, match.fromLine()); line <= Math.min(first + rows - 1, match.toLine()); line++) {
                int from = line == match.fromLine() ? match.fromColumn() : 0;
                int to = line == match.toLine() ? match.toColumn() : columns;
                for (int column = from; column < Math.min(to, columns); column++) {
                    marked[line - first][column] = true;
                }
            }
        }
        return marked;
    }

    // ---- Title ----

    /**
     * Names the terminal, in place of the name its program gives it; a blank name, or none, gives
     * it that one back.
     */
    public void setTitle(String name) {
        givenTitle = name == null || name.isBlank() ? null : name.strip();
        if (givenTitle != null) {
            title.set(givenTitle);
        } else {
            String named = session == null ? null : session.read(TerminalScreen::title);
            title.set(named == null ? "" : titleOf(named));
        }
    }

    /** Asks for the name of the terminal. */
    private void askForTitle() {
        // Only a title the user gave is to be edited: the empty field says whose title the terminal otherwise has.
        TextInputDialog dialog = new TextInputDialog(givenTitle != null ? givenTitle : "");
        if (getScene() != null) {
            dialog.initOwner(getScene().getWindow());
        }
        dialog.setTitle(NbBundle.getMessage(TerminalView.class, "Terminal.setTitle.title"));
        dialog.setHeaderText(null);
        dialog.setContentText(NbBundle.getMessage(TerminalView.class, "Terminal.setTitle.label"));
        dialog.getEditor().setPromptText(NbBundle.getMessage(TerminalView.class, "Terminal.setTitle.prompt"));
        dialog.showAndWait().ifPresent(this::setTitle);
        requestFocus();
    }

    private void scrolled(ScrollEvent event) {
        if (session == null || event.getDeltaY() == 0 || inFindBar(event.getTarget())) {
            return;
        }
        int lines = (int) Math.signum(event.getDeltaY()) * Math.max(1, (int) Math.abs(event.getDeltaY() / cellHeight));
        wheel(lines, event.getX(), event.getY(), event.isShiftDown(), event.isAltDown(), event.isControlDown());
        event.consume();
    }

    /**
     * The wheel turned {@code lines} up, or down for a negative number. A program that asked for
     * the mouse is told, a turn for each line; on the alternate screen, which has nothing
     * scrolled off, the wheel is the up and down arrows, so that a pager scrolls; and otherwise
     * the view goes over what scrolled off. With Shift the wheel is always the terminal's.
     */
    void wheel(int lines, double x, double y, boolean shift, boolean alt, boolean control) {
        if (session == null || lines == 0) {
            return;
        }
        boolean[] modes = session.isEnded() ? null : session.read(screen -> new boolean[] {
            screen.mouseTracking() != MouseEncoder.NONE, screen.isAlternate() && screen.isAlternateScroll(),
            screen.isApplicationCursorKeys()});
        int turns = Math.min(Math.abs(lines), MAX_WHEEL_TURNS);
        if (modes != null && modes[0] && !shift) {
            for (int i = 0; i < turns; i++) {
                // Each turn is told, where the mouse is: not once for a cell, as a move is.
                reportedColumn = -1;
                report(MouseEncoder.PRESS, lines > 0 ? MouseEncoder.WHEEL_UP : MouseEncoder.WHEEL_DOWN, x, y, false, alt, control);
            }
        } else if (modes != null && modes[1] && !shift) {
            String arrow = KeyEncoder.pressed(lines > 0 ? KeyCode.UP : KeyCode.DOWN, false, false, false, modes[2], false);
            session.type(arrow.repeat(turns));
        } else {
            scrollBack(lines);
        }
    }

    /** Shows {@code lines} further back in what scrolled off, or forward for a negative number: never past either end. */
    void scrollBack(int lines) {
        scrolledBack = Math.max(0, scrolledBack + lines);
        redraw = true;
    }

    /** How many lines above the last ones the view shows. */
    int scrolledBack() {
        return scrolledBack;
    }

    /** How far down from the top of the view its first row is drawn, for tests. */
    double gridTop() {
        return gridTop;
    }

    /** The menu of the terminal, for tests. */
    ContextMenu contextMenu() {
        return menu;
    }

    /** Draws now what a frame would draw: for a test, which has no frames to wait for. */
    void drawNow() {
        drawIfChanged();
    }
}
