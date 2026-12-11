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
package org.netbeans.modules.nbfx.platform.editor.codearea;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.DoubleSupplier;
import java.util.function.IntSupplier;
import javafx.application.Platform;
import javafx.beans.InvalidationListener;
import javafx.scene.AccessibleRole;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import org.netbeans.api.nbfx.editor.EditorMark;
import org.netbeans.api.nbfx.editor.EditorMark.Kind;
import org.netbeans.api.nbfx.editor.EditorMarks;
import org.openide.util.NbBundle;

/**
 * The narrow strip at the right edge of an editor, as the error stripe of NetBeans: a mark for
 * each error, warning, search match and occurrence of the document, placed by where its lines are
 * in the whole of the text, so that all are seen at once however long the text is; and on top a
 * square that says how the document is - with errors, with warnings, or with neither. A text
 * short enough to be seen whole has its marks beside their lines instead, as in NetBeans.
 * <p>
 * The strip is cut in places of the {@linkplain #MIN_MARK_HEIGHT least height} a mark can be seen
 * and hit at: the marks that fall in the same place show as one, of the most severe kind among
 * them. Clicking a mark goes to it in the text. A short line over the marks is where the caret is.
 * <p>
 * With the keyboard the strip is one stop, at the square: from there the arrow keys go down and
 * up through the marks, and Enter or Space goes to the one that has the focus - at the square, to
 * the first of the errors, or of the warnings when there are no errors.
 */
final class ErrorStripe extends VBox {

    /** High enough to be seen, and hit: a mark of one line in a long text would be a hairline. */
    static final double MIN_MARK_HEIGHT = 4;

    /** The width of the strip, and the height of the square on top of it. */
    private static final double SIZE = 12;

    /** The focus is on nothing of the strip. */
    private static final int NONE = -2;

    private static final double STATUS_HEIGHT = SIZE + 4;

    private static final double CURRENT_LINE_HEIGHT = 2;

    private static final String[] STATES = {"error", "warning", "clean"};

    /**
     * What is shown at a place of the strip: the marks that fall there, as one.
     *
     * @param y where it starts, from the top of the marks
     * @param height how high it is
     * @param kind the most severe kind among its marks, which it is shown as
     * @param marks the marks that fall there, in the order of the text
     */
    record Slot(double y, double height, Kind kind, List<EditorMark> marks) {

        /** Where a click goes: the first of the most severe marks. */
        EditorMark target() {
            for (EditorMark mark : marks) {
                if (mark.kind() == kind) {
                    return mark;
                }
            }
            return marks.getFirst();
        }
    }

    private final EditorMarks marks;
    private final IntSupplier lineCount;
    private final DoubleSupplier lineHeight;
    private final DoubleSupplier textTop;
    private final Consumer<EditorMark> onSelect;

    private final Region statusMark = new Region();
    private final StackPane status = new StackPane(statusMark);
    private final Tooltip statusTooltip = new Tooltip();
    private final Pane track = new Pane() {
        @Override
        protected void layoutChildren() {
            placeNodes();
        }
    };

    /** Where the caret is, over the marks: narrower than they are, so that one under it can still be hit. */
    private final Region currentLineMark = new Region();
    private List<Region> nodes = List.of();
    private int currentLine;

    private final InvalidationListener marksListener = _ -> scheduleRefresh();
    private List<Slot> slots = List.of();
    private boolean refreshScheduled;
    private boolean disposed;

    /**
     * @param marks the marks of the document
     * @param lineCount how many lines the document has now
     * @param onSelect what choosing a mark does with it: goes to it in the text
     */
    ErrorStripe(EditorMarks marks, IntSupplier lineCount, Consumer<EditorMark> onSelect) {
        this(marks, lineCount, () -> 0, () -> 0, onSelect);
    }

    /**
     * @param marks the marks of the document
     * @param lineCount how many lines the document has now
     * @param lineHeight how high a line of the text is beside the strip; {@code 0} when it is not known
     * @param textTop how far under the top of the strip the first line of the text starts
     * @param onSelect what choosing a mark does with it: goes to it in the text
     */
    ErrorStripe(EditorMarks marks, IntSupplier lineCount, DoubleSupplier lineHeight, DoubleSupplier textTop,
            Consumer<EditorMark> onSelect) {
        this.marks = marks;
        this.lineCount = lineCount;
        this.lineHeight = lineHeight;
        this.textTop = textTop;
        this.onSelect = onSelect;
        getStyleClass().add("error-stripe");
        setMinWidth(SIZE);
        setPrefWidth(SIZE);
        setMaxWidth(SIZE);

        status.getStyleClass().add("error-stripe-status");
        // Higher than the square, and with a line under it: it is not one more of the marks.
        status.setMinHeight(STATUS_HEIGHT);
        status.setPrefHeight(STATUS_HEIGHT);
        status.setMaxHeight(STATUS_HEIGHT);
        statusMark.getStyleClass().add("error-stripe-status-mark");
        // A region is as big as what it holds, and this one holds nothing: the size it has is given.
        statusMark.setMinSize(SIZE - 4, SIZE - 4);
        statusMark.setPrefSize(SIZE - 4, SIZE - 4);
        statusMark.setMaxSize(SIZE - 4, SIZE - 4);
        status.setFocusTraversable(true);
        status.setAccessibleRole(AccessibleRole.BUTTON);
        status.setOnMouseClicked(event -> {
            if (event.getButton() == MouseButton.PRIMARY) {
                goToFirstDiagnostic();
            }
        });
        Tooltip.install(status, statusTooltip);

        track.getStyleClass().add("error-stripe-marks");
        currentLineMark.getStyleClass().add("error-stripe-current-line");
        currentLineMark.setManaged(false);
        Tooltip.install(currentLineMark, new Tooltip(NbBundle.getMessage(ErrorStripe.class, "ErrorStripe.currentLine")));
        // It is over the marks: a click on it is for the one under it.
        currentLineMark.setOnMouseClicked(event -> {
            if (event.getButton() == MouseButton.PRIMARY) {
                double y = currentLineMark.getLayoutY() + currentLineMark.getHeight() / 2;
                for (Slot slot : slots) {
                    if (y >= slot.y() && y < slot.y() + slot.height()) {
                        this.onSelect.accept(slot.target());
                        return;
                    }
                }
            }
        });
        track.getChildren().add(currentLineMark);
        VBox.setVgrow(track, Priority.ALWAYS);
        getChildren().addAll(status, track);

        addEventHandler(KeyEvent.KEY_PRESSED, this::onKey);
        // The places are of the height there is: other places when it is another.
        track.heightProperty().addListener(_ -> scheduleRefresh());
        marks.addListener(marksListener);
        refresh();
    }

    /** Stops following the marks. */
    void dispose() {
        disposed = true;
        marks.removeListener(marksListener);
    }

    /**
     * Shows the marks again, soon: once for all that asks before it is done - the marks that
     * become others, the text that is edited under them, the strip that is resized - and not in
     * the middle of the edit or the layout that asks.
     */
    void scheduleRefresh() {
        if (refreshScheduled || disposed) {
            return;
        }
        refreshScheduled = true;
        Platform.runLater(() -> {
            refreshScheduled = false;
            if (!disposed) {
                refresh();
            }
        });
    }

    /** Shows the marks as they are now, in the height there is now. */
    void refresh() {
        List<EditorMark> all = marks.all();
        showStatus(all);

        int focused = focusedIndex();
        slots = place(all, lineCount.getAsInt(), track.getHeight(), lineHeight.getAsDouble(), firstLineTop());
        List<Region> made = new ArrayList<>(slots.size());
        for (Slot slot : slots) {
            made.add(node(slot));
        }
        nodes = made;
        List<Node> shown = new ArrayList<Node>(made);
        shown.add(currentLineMark);
        track.getChildren().setAll(shown);
        track.requestLayout();
        // The mark that had the focus is gone with the others: the one now at its place has it.
        if (focused >= 0) {
            (nodes.isEmpty() ? status : nodes.get(Math.min(focused, nodes.size() - 1))).requestFocus();
        }
    }

    private Region node(Slot slot) {
        Region node = new Region();
        node.getStyleClass().addAll("error-stripe-mark", styleOf(slot.kind()));
        node.setManaged(false);
        node.setCursor(Cursor.HAND);
        node.setOnMouseClicked(event -> {
            if (event.getButton() == MouseButton.PRIMARY) {
                onSelect.accept(slot.target());
            }
        });
        String told = describe(slot);
        node.setAccessibleRole(AccessibleRole.BUTTON);
        node.setAccessibleText(NbBundle.getMessage(ErrorStripe.class, "ErrorStripe.mark", slot.target().startLine() + 1, told));
        Tooltip tooltip = new Tooltip();
        DiagnosticsSupport.say(tooltip, told);
        Tooltip.install(node, tooltip);
        return node;
    }

    private void placeNodes() {
        double width = Math.max(0, track.getWidth() - 2);
        for (int i = 0; i < nodes.size() && i < slots.size(); i++) {
            Slot slot = slots.get(i);
            nodes.get(i).resizeRelocate(1, slot.y(), width, slot.height());
        }
        // In the middle of where a mark of its line would be.
        double height = track.getHeight();
        int places = (int) (height / MIN_MARK_HEIGHT);
        if (places < 1) {
            currentLineMark.setVisible(false);
            return;
        }
        int lines = Math.max(1, lineCount.getAsInt());
        double placeHeight = height / places;
        int place = placeOf(Math.clamp(currentLine, 0, lines - 1), lines, height, places,
                lineHeight.getAsDouble(), firstLineTop());
        currentLineMark.setVisible(true);
        currentLineMark.resizeRelocate(3, place * placeHeight + (placeHeight - CURRENT_LINE_HEIGHT) / 2,
                Math.max(0, track.getWidth() - 6), CURRENT_LINE_HEIGHT);
    }

    private void showStatus(List<EditorMark> all) {
        int errors = count(all, Kind.ERROR);
        int warnings = count(all, Kind.WARNING);
        status.getStyleClass().removeAll(STATES);
        status.getStyleClass().add(errors > 0 ? STATES[0] : warnings > 0 ? STATES[1] : STATES[2]);
        String told = describeStatus(errors, warnings);
        statusTooltip.setText(told);
        status.setAccessibleText(told);
    }

    private void goToFirstDiagnostic() {
        EditorMark first = null;
        for (EditorMark mark : marks.all()) {
            if (mark.kind().isDiagnostic() && (first == null || mark.kind().compareTo(first.kind()) > 0)) {
                first = mark;
            }
        }
        if (first != null) {
            onSelect.accept(first);
        }
    }

    /** Down and up through the marks from the square, and to the one that has the focus. */
    private void onKey(KeyEvent event) {
        int focused = focusedIndex();
        if (focused == NONE) {
            return;
        }
        if (event.getCode() == KeyCode.DOWN) {
            if (focused + 1 < nodes.size()) {
                nodes.get(focused + 1).requestFocus();
            }
        } else if (event.getCode() == KeyCode.UP) {
            if (focused > 0) {
                nodes.get(focused - 1).requestFocus();
            } else if (focused == 0) {
                status.requestFocus();
            }
        } else if (event.getCode() == KeyCode.ENTER || event.getCode() == KeyCode.SPACE) {
            if (focused < 0) {
                goToFirstDiagnostic();
            } else if (focused < slots.size()) {
                onSelect.accept(slots.get(focused).target());
            }
        } else {
            return;
        }
        event.consume();
    }

    /** Which of the marks has the focus, from the top; {@code -1} for the square, {@link #NONE} when none of them has. */
    private int focusedIndex() {
        Node owner = getScene() == null ? null : getScene().getFocusOwner();
        if (owner == null) {
            return NONE;
        }
        if (owner == status) {
            return -1;
        }
        int index = nodes.indexOf(owner);
        return index < 0 ? NONE : index;
    }

    /** Where the first line of the text starts, from the top of the marks: they are under the square. */
    private double firstLineTop() {
        return textTop.getAsDouble() - STATUS_HEIGHT;
    }

    /** The square on top. */
    Region status() {
        return status;
    }

    /** The marks shown, from the top. */
    List<Region> markNodes() {
        return nodes;
    }

    /** The line over the marks where the caret is. */
    Region currentLineMark() {
        return currentLineMark;
    }

    /** Says the line the caret is on, which is shown over the marks. */
    void setCurrentLine(int line) {
        if (line != currentLine) {
            currentLine = line;
            track.requestLayout();
        }
    }

    /** What the marks shown stand for, from the top. */
    List<Slot> slots() {
        return slots;
    }

    /**
     * Places {@code marks} over {@code height}, which stands for the {@code lineCount} lines of
     * the text, whatever the height of a line is.
     *
     * @see #place(List, int, double, double, double)
     */
    static List<Slot> place(List<EditorMark> marks, int lineCount, double height) {
        return place(marks, lineCount, height, 0, 0);
    }

    /**
     * Places {@code marks} over {@code height}. The height is cut in places of at least
     * {@link #MIN_MARK_HEIGHT}; a mark is in the place of the middle of its first line, in that
     * of its last, and in those between, and the places next to each other that hold the same
     * marks are one, so that a mark of one line is as high as a place and one of many lines as
     * high as they are.
     * <p>
     * The height stands for the {@code lineCount} lines of the text - unless they all fit in it
     * at {@code lineHeight} each: then a line is where the text has it, {@code textTop} down and
     * a {@code lineHeight} for each line before it, and its mark is beside it.
     *
     * @param marks the marks, in the order of the text
     * @param lineCount the lines of the text
     * @param height the height there is for them
     * @param lineHeight the height of a line of the text; {@code 0} when it is not known
     * @param textTop where the first line of the text starts, from the top of the height
     * @return what to show, from the top; empty when there are no marks or no room for one
     */
    static List<Slot> place(List<EditorMark> marks, int lineCount, double height, double lineHeight, double textTop) {
        int places = (int) (height / MIN_MARK_HEIGHT);
        if (marks.isEmpty() || places < 1) {
            return List.of();
        }
        int lines = Math.max(1, lineCount);
        List<List<EditorMark>> held = new ArrayList<>(places);
        for (int i = 0; i < places; i++) {
            held.add(null);
        }
        for (EditorMark mark : marks) {
            // A mark past the end is of a text that has just been cut: at the end until it is replaced.
            int from = Math.clamp(mark.startLine(), 0, lines - 1);
            int to = Math.clamp(mark.endLine(), from, lines - 1);
            int first = placeOf(from, lines, height, places, lineHeight, textTop);
            int last = Math.max(first, placeOf(to, lines, height, places, lineHeight, textTop));
            for (int place = first; place <= last && place < places; place++) {
                List<EditorMark> there = held.get(place);
                if (there == null) {
                    there = new ArrayList<>();
                    held.set(place, there);
                }
                there.add(mark);
            }
        }
        double placeHeight = height / places;
        List<Slot> slots = new ArrayList<>();
        for (int place = 0; place < places; place++) {
            List<EditorMark> there = held.get(place);
            if (there == null) {
                continue;
            }
            int end = place;
            while (end + 1 < places && there.equals(held.get(end + 1))) {
                end++;
            }
            Kind kind = there.getFirst().kind();
            for (EditorMark mark : there) {
                if (mark.kind().compareTo(kind) > 0) {
                    kind = mark.kind();
                }
            }
            slots.add(new Slot(place * placeHeight, (end - place + 1) * placeHeight, kind, List.copyOf(there)));
            place = end;
        }
        return slots;
    }

    /** The place the middle of {@code line} is in, of the {@code places} that {@code height} is cut in. */
    private static int placeOf(int line, int lines, double height, int places, double lineHeight, double textTop) {
        boolean fits = lineHeight > 0 && textTop + lines * lineHeight <= height;
        double middle = fits ? textTop + (line + 0.5) * lineHeight : (line + 0.5) * height / lines;
        return Math.clamp((int) Math.floor(middle * places / height), 0, places - 1);
    }

    /** What a place of the strip says: the message of its one mark, or how many it has of each kind. */
    static String describe(Slot slot) {
        List<EditorMark> marks = slot.marks();
        if (marks.size() == 1) {
            EditorMark mark = marks.getFirst();
            return mark.message() != null ? mark.message() : counted(mark.kind(), 1);
        }
        List<String> counts = new ArrayList<>();
        Kind[] kinds = Kind.values();
        for (int i = kinds.length - 1; i >= 0; i--) {
            int count = count(marks, kinds[i]);
            if (count > 0) {
                counts.add(counted(kinds[i], count));
            }
        }
        return String.join(", ", counts);
    }

    /** What the square says: how many errors and warnings there are, or that there are none. */
    static String describeStatus(int errors, int warnings) {
        if (errors == 0 && warnings == 0) {
            return NbBundle.getMessage(ErrorStripe.class, "ErrorStripe.clean");
        }
        List<String> counts = new ArrayList<>(2);
        if (errors > 0) {
            counts.add(counted(Kind.ERROR, errors));
        }
        if (warnings > 0) {
            counts.add(counted(Kind.WARNING, warnings));
        }
        return String.join(", ", counts);
    }

    private static int count(List<EditorMark> marks, Kind kind) {
        int count = 0;
        for (EditorMark mark : marks) {
            if (mark.kind() == kind) {
                count++;
            }
        }
        return count;
    }

    private static String counted(Kind kind, int count) {
        return NbBundle.getMessage(ErrorStripe.class, switch (kind) {
            case ERROR -> "ErrorStripe.errors";
            case WARNING -> "ErrorStripe.warnings";
            case SEARCH_MATCH -> "ErrorStripe.searchMatches";
            case OCCURRENCE -> "ErrorStripe.occurrences";
        }, count);
    }

    private static String styleOf(Kind kind) {
        return switch (kind) {
            case ERROR -> "error";
            case WARNING -> "warning";
            case SEARCH_MATCH -> "search-match";
            case OCCURRENCE -> "occurrence";
        };
    }
}
