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
package org.netbeans.modules.nbfx.ide.diff;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.logging.Level;
import java.util.logging.Logger;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.value.ObservableValue;
import javafx.geometry.HPos;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.AccessibleAttribute;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;
import javafx.scene.control.Separator;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;
import javafx.util.Subscription;
import org.netbeans.api.nbfx.diff.Diff;
import org.netbeans.api.nbfx.diff.DiffOptions;
import org.netbeans.api.nbfx.diff.DiffResult;
import org.netbeans.api.nbfx.diff.Difference;
import org.netbeans.api.nbfx.diff.UnifiedDiff;
import org.netbeans.api.nbfx.editor.EditorDocument;
import org.netbeans.api.nbfx.editor.EditorService;
import org.netbeans.api.nbfx.editor.LineBand;
import org.netbeans.api.nbfx.editor.OpenSources;
import org.netbeans.api.nbfx.icons.ToolIcons;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.util.Lookup;
import org.openide.util.NbBundle;
import org.openide.util.RequestProcessor;

/**
 * Two texts side by side, as NetBeans' graphical diff: each in a read-only editor under its
 * heading, the blocks that differ marked - lines added, deleted and changed, and a rule where one
 * side lacks the lines of the other - and the left one kept in step with the right one as that is
 * scrolled, so that the same lines stay beside each other. Between the editors a strip joins each
 * block of one side with its block of the other ({@link DiffConnectors}) under a counter of the
 * blocks; at the right edge another marks them all along the text ({@link DiffOverview}); two
 * buttons above go from one block to the next.
 * <p>
 * Two tabs above the headings choose how the differences are shown: Graphical, as said, or
 * Textual, as a unified diff in one read-only editor, its lines marked as added and deleted.
 * <p>
 * The texts are read and compared off the FX thread; until then, and when they are the same, the
 * line between the headings says so.
 */
final class DiffPane extends BorderPane implements DiffContent {

    private static final Logger LOG = Logger.getLogger(DiffPane.class.getName());
    static final RequestProcessor RP = new RequestProcessor("nbfx-diff", 1);
    /** Next and Previous Difference, as in NetBeans: Ctrl+Period and Ctrl+Comma, on every platform. */
    static final KeyCombination NEXT_KEY = new KeyCodeCombination(KeyCode.PERIOD, KeyCombination.CONTROL_DOWN);
    static final KeyCombination PREVIOUS_KEY = new KeyCodeCombination(KeyCode.COMMA, KeyCombination.CONTROL_DOWN);
    /** The lines kept in view above the block gone to. */
    private static final int CONTEXT_LINES = 3;

    /** The most lines that differ that are written as a unified diff; more are said to be too many. */
    static final long MOST_TEXTUAL_LINES = 100_000;
    /** No unified diff: nothing compared yet, or nothing that can be. */
    private static final UnifiedDiff NO_UNIFIED = new UnifiedDiff("", List.of());

    /** How long after the last change to the text edited here the two are compared again. */
    private static final Duration RECOMPARE_DELAY = Duration.millis(150);

    private DiffSource leftSource;
    /** What differs between the two sides that their texts do not show; {@code null} for nothing. */
    private String note;
    private DiffSource rightSource;
    private final Label summary = new Label();
    private final Label counter = heading("");
    private final Button previous = button(ToolIcons.PREVIOUS_MATCH, "Diff.previous", PREVIOUS_KEY);
    private final Button next = button(ToolIcons.NEXT_MATCH, "Diff.next", NEXT_KEY);
    private final Button revertAll = plainButton(DiffIcons.revertAll(), "Diff.revertAll");
    private final PauseTransition recompare = new PauseTransition(RECOMPARE_DELAY);
    /**
     * Whether the right side is edited here: a source that says so, of a file on disk that can be
     * written, in an editor of that file - not a copy of its text - which shares what it holds
     * with the other editors of the file.
     */
    private boolean editable;
    /** The editor of the right side while it is edited here; of none else. */
    private final ReadOnlyObjectWrapper<EditorDocument> edited = new ReadOnlyObjectWrapper<>(this, "edited");
    /** Whether saving the diff writes anything: the side shown takes edits, or one kept for its edits does. */
    private final ReadOnlyBooleanWrapper takesEdits = new ReadOnlyBooleanWrapper(this, "takesEdits", false);
    /** Whether the side shown takes edits: what its blocks are reverted by. */
    private final ReadOnlyBooleanWrapper shownTakesEdits = new ReadOnlyBooleanWrapper(this, "shownTakesEdits", false);
    private final ReadOnlyBooleanWrapper heldTakesEdits = new ReadOnlyBooleanWrapper(this, "heldTakesEdits", false);
    /** Asks before all of a file is reverted, given what to ask; tests answer for the user. */
    static Predicate<String> confirmation = DiffPane::ask;
    private final ReadOnlyBooleanWrapper modified = new ReadOnlyBooleanWrapper(this, "modified", false);
    /** Listens to the text edited here, to compare again as it changes. */
    private Subscription edits = Subscription.EMPTY;
    /**
     * The right side as it was compared last - what its editor held then, when it is edited - and
     * what {@link #version()} was then: what a block is reverted from, and the unified diff is of.
     */
    private DiffSource rightCompared;
    private long comparedVersion = -1;
    private final DiffConnectors connectors = new DiffConnectors();
    private final DiffOverview overview = new DiffOverview();
    /** What holds the connectors, and what holds the overview: there while there are blocks to show. */
    private final VBox strip = new VBox();
    private final VBox edge = new VBox();
    private int current = -1;
    /**
     * The line of the right text at which the block the view is at starts, or -1 for none: kept
     * while the texts are compared again, to be at the block that is there afterwards.
     */
    private int currentLine = -1;
    /** Whether a comparison was asked for and its blocks are not shown yet. */
    private boolean comparing;
    /** Whether what is shown is how the two sides compare: not while they are compared, nor after that failed. */
    private boolean compared;
    private final ToggleButton graphicalTab = tab("Diff.graphical");
    private final ToggleButton textualTab = tab("Diff.textual");
    /** The two texts side by side, or the unified diff: what the tab chosen shows. */
    private final StackPane content = new StackPane();
    /** The two sides, or what is said in their place when they cannot be shown. */
    private Node sides;
    private Runnable onTabChanged = () -> { };
    /**
     * Where the view is put when the texts are first compared - the line of the right text its
     * block starts at, the top line - or less than zero.
     */
    private int firstLine = -1;
    private double firstTop = -1;
    /** Set when the right editor stayed and the left one is new: brought beside it once compared. */
    private boolean realign;
    private final ReadOnlyBooleanWrapper heldModified = new ReadOnlyBooleanWrapper(this, "heldModified", false);
    /** The editors of sides that gave way with edits not saved, when the pane has no keeper for them. */
    private final KeptEditors held = new KeptEditors(this::heldChanged);
    private EditorDocument left;
    private EditorDocument right;
    /** The right side as it is laid out, to tell whether the keyboard is in it. */
    private Node rightSide;
    /** Given the editor of a side that gives way with edits not saved, to keep it; {@code null} for none. */
    private Consumer<EditorDocument> onDisplaced;
    /**
     * The differences as a unified diff, which the Textual tab shows: written when that tab is
     * first shown after a comparison, not with each comparison - until then, none.
     */
    private UnifiedDiff unified = NO_UNIFIED;
    /** Set when the tab of the diff is closed: nothing is written, made or shown from then on. */
    private boolean disposed;
    /** Set when the keyboard was sent to a unified diff that is not shown yet: it goes there when it is. */
    private boolean textualFocusWanted;
    /** Whether {@link #unified} is of the differences shown, and whether it is being written. */
    private boolean unifiedWritten;
    private boolean unifiedWriting;
    /** Why there is no unified diff to show though the texts differ, for the user; {@code null} when there is. */
    private String unifiedProblem;
    /** The lines and the bands of the unified diff in its editor, by which the current block is marked. */
    private List<String> textualLines = List.of();
    private List<LineBand> textualBands = List.of();
    /** What the Textual tab says while it has no text to show. */
    private final Label textualNote = notice("");
    /** The editor of the unified diff, made when the Textual tab is first shown and after each comparison. */
    private EditorDocument textual;
    private List<Difference> differences = List.of();
    private Subscription scrolling = Subscription.EMPTY;
    /** The editor the keyboard is in, or was in last; the right one until the left one is gone into. */
    private final ReadOnlyObjectWrapper<EditorDocument> activeEditor = new ReadOnlyObjectWrapper<>(this, "activeEditor");
    /**
     * Counts the comparisons asked for: the one that runs gives up as soon as another is asked
     * for, or the pane is disposed of, and what it found is not shown.
     */
    private final AtomicLong comparison = new AtomicLong();

    DiffPane(DiffSource leftSource, DiffSource rightSource) {
        this(leftSource, rightSource, true);
    }

    /**
     * @param ownBar whether the buttons and the summary are shown above the headings; a
     *        {@link DiffBrowser} shows them in its own bar instead
     */
    DiffPane(DiffSource leftSource, DiffSource rightSource, boolean ownBar) {
        this(leftSource, rightSource, null, ownBar);
    }

    /**
     * @param note what differs between the two sides that their texts do not show, or {@code null}
     * @param ownBar whether the buttons and the summary are shown above the headings
     */
    DiffPane(DiffSource leftSource, DiffSource rightSource, String note, boolean ownBar) {
        getStyleClass().add("diff-pane");
        getStylesheets().add(Objects.requireNonNull(DiffPane.class.getResource("diff.css")).toExternalForm());
        summary.getStyleClass().add("diff-summary");
        summary.setMaxWidth(Double.MAX_VALUE);
        summary.setAlignment(Pos.CENTER);
        HBox.setHgrow(summary, Priority.ALWAYS);
        previous.setOnAction(event -> go(false));
        next.setOnAction(event -> go(true));
        revertAll.setOnAction(event -> revertAll());
        revertAll.setDisable(true);
        // Typed here, in another editor of the file, or read again from disk: compared again
        // shortly after the last of it, with the view left where it is.
        recompare.setOnFinished(event -> refresh(true));
        ObservableValue<Boolean> shownModified = edited.flatMap(EditorDocument::modifiedProperty).orElse(false);
        // With those of a side that gave way, when nobody else keeps them.
        modified.bind(javafx.beans.binding.Bindings.createBooleanBinding(
                () -> shownModified.getValue() || heldModified.get(), shownModified, heldModified));
        shownTakesEdits.bind(edited.flatMap(EditorDocument::editableProperty).orElse(false));
        // A side that gave way to one that is only shown is still saved with the tab: the tab
        // takes edits while it does, and who closes it is offered to save them.
        takesEdits.bind(shownTakesEdits.or(heldTakesEdits));
        // A file that is locked, or one that takes edits again: its blocks are reverted or not.
        shownTakesEdits.subscribe(now -> updateRevert());
        HBox bar = new HBox(previous, next, new Separator(Orientation.VERTICAL), revertAll, summary);
        bar.getStyleClass().add("diff-bar");
        bar.setAlignment(Pos.CENTER_LEFT);
        ToggleGroup tabs = new ToggleGroup();
        graphicalTab.setToggleGroup(tabs);
        textualTab.setToggleGroup(tabs);
        graphicalTab.setSelected(true);
        tabs.selectedToggleProperty().subscribe((was, now) -> {
            if (now == null) {
                // A click on the tab shown would leave none chosen.
                tabs.selectToggle(was);
            } else if (was != null) {
                place();
                // At the block the other tab was at.
                if (current >= 0) {
                    select(current);
                }
                onTabChanged.run();
            }
        });
        HBox tabStrip = new HBox(graphicalTab, textualTab);
        tabStrip.getStyleClass().add("diff-view-tabs");
        setTop(ownBar ? new VBox(bar, tabStrip) : tabStrip);
        setCenter(content);
        strip.getStyleClass().add("diff-strip");
        edge.getStyleClass().add("diff-edge");
        overview.setOnSelect(this::select);
        // For who does not use the mouse: the keys NetBeans has for the next and the previous
        // difference, wherever in the diff the keyboard is.
        addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (NEXT_KEY.match(event)) {
                go(true);
                event.consume();
            } else if (PREVIOUS_KEY.match(event)) {
                go(false);
                event.consume();
            }
        });
        select(-1);
        setSources(leftSource, rightSource, note);
    }

    /**
     * Shows {@code left} and {@code right} in place of the two sides shown, and compares them: what
     * a diff asked for again is of by now - another commit, the file staged since - is not what it
     * was of when its tab was opened. Must run on the JavaFX Application Thread.
     */
    void setSources(DiffSource left, DiffSource right) {
        setSources(left, right, null);
    }

    /** As {@link #setSources(DiffSource, DiffSource)}, with what else differs between the two, or {@code null}. */
    void setSources(DiffSource left, DiffSource right, String note) {
        // Sides that show the same keep their editors, and where they are scrolled to.
        boolean same = left.equals(leftSource) && right.equals(rightSource);
        if (same && Objects.equals(note, this.note) && compared) {
            // Asked for again, and nothing is other than it was: what is shown is what there is
            // to show - the blocks, the block the view is at, the unified diff - and stays.
            return;
        }
        this.note = note;
        // The file edited here is still the one to edit: its editor stays, with what was typed in
        // it and where its caret is, whatever the file is read to hold by now.
        boolean stays = editable && this.right != null && rightSource != null && right.isEditable()
                && right.file().equals(rightSource.file());
        leftSource = Objects.requireNonNull(left);
        rightSource = Objects.requireNonNull(right);
        if (!same) {
            showEditors(stays);
        }
        // Read again under an editor that stays - after a save - the view is the user's, and
        // stays too: the block it was at is found by its line, the left text is brought beside.
        realign = stays && !same;
        refresh(realign);
    }

    /**
     * Has {@code keeper} given the editor of the right side when that side gives way to another
     * while it has edits that are not saved: it is the keeper's from then on, to save or to
     * dispose of. Without one, such an editor is released with its side.
     */
    void setOnDisplaced(Consumer<EditorDocument> keeper) {
        onDisplaced = keeper;
    }

    /**
     * Whether the keyboard is in the text edited here, now: not when it was there last and is in
     * a button or in the table since, nor on the Textual tab, where that text is not seen.
     */
    @Override
    public boolean isEditing() {
        return editable && right != null && shownTakesEdits.get() && !isTextual() && rightSide != null
                && rightSide.isFocusWithin();
    }

    /** Closing this diff loses nothing while another editor of the file edited here is open. */
    @Override
    public boolean losesNothingBeside(EditorDocument other) {
        EditorDocument shown = edited.get();
        List<EditorDocument> dirty = new ArrayList<>(heldEdits());
        if (shown != null && shown.isModified()) {
            dirty.add(shown);
        }
        // With no edits there is nothing to lose: said of the file shown, as an editor of it would.
        return dirty.isEmpty() ? shown != null && shown.sharesContentWith(other)
                : dirty.stream().allMatch(owned -> owned.sharesContentWith(other));
    }

    private List<EditorDocument> heldEdits() {
        return held.modified();
    }

    private void heldChanged() {
        heldModified.set(!heldEdits().isEmpty());
        // One that is locked is not saved by saving the tab: one that takes edits is.
        heldTakesEdits.set(heldEdits().stream().anyMatch(kept -> kept.editableProperty().get()));
    }

    /** The editors this pane keeps itself for their edits, of sides it does not show any more. */
    List<EditorDocument> held() {
        return held.all();
    }

    /**
     * Has the view put, when the texts are first compared, where it was left: at the block that
     * is at line {@code line} of the right text - found by where it was, not by its number, which
     * a block coming or going changes - with the line {@code top} of that text at the top.
     * Nothing for a line less than zero.
     */
    void setFirstView(int line, double top) {
        firstLine = line;
        firstTop = top;
    }

    /** The line of the right text the block the view is at starts at; less than zero without one. */
    int currentLine() {
        return current < 0 ? -1 : currentLine;
    }

    /** The line of the right text at the top of the view, to a fraction; less than zero with no editor. */
    double top() {
        return right == null ? -1 : right.topParagraphProperty().getValue().doubleValue();
    }

    /**
     * Puts the two sides side by side, in place of those there were: an editor of the text of a
     * side that has one - of no text for a side that is missing - and what there is to say of a
     * side that cannot be compared. The new sides are made first and put in place together; if
     * one cannot be made, what was made of the other is released, and the pane says so.
     */
    private void showEditors(boolean rightStays) {
        EditorService editors = Lookup.getDefault().lookup(EditorService.class);
        EditorDocument kept = rightStays ? right : null;
        boolean edits = kept != null || editors != null && canEdit(rightSource);
        EditorDocument newLeft = null;
        EditorDocument newRight = kept;
        String failure = null;
        try {
            newLeft = editor(editors, leftSource, false);
            if (newRight == null) {
                newRight = editor(editors, rightSource, edits);
            }
        } catch (IOException | RuntimeException ex) {
            LOG.log(Level.INFO, "Cannot show " + leftSource.title() + " and " + rightSource.title(), ex);
            if (newLeft != null) {
                try {
                    newLeft.dispose();
                } catch (RuntimeException failed) {
                    LOG.log(Level.INFO, "An editor of the diff could not be released", failed);
                }
            }
            newLeft = null;
            failure = message("Diff.failed");
        }
        scrolling.unsubscribe();
        scrolling = Subscription.EMPTY;
        this.edits.unsubscribe();
        this.edits = Subscription.EMPTY;
        recompare.stop();
        // Edited, not saved, and its side gives way - to another way to compare, to a file that
        // cannot be shown any more: the edits would go with the last editor of the file, so it is
        // handed to who keeps such editors, first, and is not released here.
        EditorDocument displaced = kept == null && editable && right != null && right.isModified() ? right : null;
        if (displaced != null) {
            // To the browser the pane is in, or kept here when the pane is shown alone.
            (onDisplaced != null ? onDisplaced : (Consumer<EditorDocument>) held::keep).accept(displaced);
        }
        disposeEditors(displaced != null ? displaced : kept);
        rightSide = null;
        differences = List.of();
        left = newLeft;
        right = newRight;
        editable = edits && right != null;
        rightCompared = null;
        comparedVersion = -1;
        edited.set(editable ? right : null);
        if (editable) {
            // Edited here again: the editor kept for this file has nothing more to keep.
            held.releaseSharing(right);
            this.edits = right.textVersionProperty().subscribe((was, now) -> edited());
        }
        updateRevert();
        activeEditor.set(right != null ? right : left);
        for (EditorDocument editor : new EditorDocument[] {left, right}) {
            if (editor != null) {
                // A diff shows two texts, not where the caret is in one: no breadcrumbs under them.
                editor.showBreadcrumbsProperty().set(false);
                // And it has its own strip for the whole of them, with the blocks that differ.
                editor.showErrorStripeProperty().set(false);
            }
        }
        // The unified diff was of the texts that were: none until these are compared.
        forgetUnified();
        if (failure != null) {
            sides = notice(failure);
            place();
            return;
        }
        if (left != null) {
            // The line numbers of the left text next to those of the right one, as in NetBeans.
            left.gutterPositionProperty().set(HPos.RIGHT);
        }
        // The connectors are of the editors that were: none until these are compared.
        connectors.show(left, right, List.of());
        VBox.setVgrow(connectors, Priority.ALWAYS);
        strip.getChildren().setAll(counter, connectors);
        VBox.setVgrow(overview, Priority.ALWAYS);
        edge.getChildren().setAll(heading(""), overview);
        VBox ofRight = side(rightSource, right, false);
        rightSide = ofRight;
        HBox both = new HBox(side(leftSource, left, true), strip, ofRight, edge);
        both.getStyleClass().add("diff-sides");
        sides = both;
        place();
        if (left != null && right != null) {
            // The right text leads, and the left one follows it; scrolled by itself, the left
            // one moves alone, as in NetBeans - until the right one is scrolled again.
            scrolling = right.topParagraphProperty().subscribe(top -> follow(top.doubleValue()));
        }
    }

    /**
     * An editor that shows the text of {@code source}, or {@code null} when it has none to show -
     * it cannot be compared - or there is no editor to be had. It shows a copy of the text in
     * memory, named as the file so that it is coloured as one: what is shown is what is compared,
     * whatever becomes of the file meanwhile. With {@code edits}, it is an editor of the file of
     * the source instead, as a tab of that file has: what is typed in it is typed in the file.
     */
    private static EditorDocument editor(EditorService editors, DiffSource source, boolean edits) throws IOException {
        if (editors == null || !source.isComparable()) {
            return null;
        }
        if (edits) {
            return editors.createDocument(source.file());
        }
        return editors.createPreviewDocument(inMemory(source.fileName(), source.text() == null ? "" : source.text()));
    }

    /** Whether {@code source} is edited in the diff: it says so, and its file is one on disk that can be written. */
    private static boolean canEdit(DiffSource source) {
        return source.isEditable() && FileUtil.toFile(source.file()) != null && source.file().canWrite();
    }

    /** A file in memory named {@code name} that holds {@code text}. */
    static FileObject inMemory(String name, String text) throws IOException {
        FileObject file = FileUtil.createMemoryFileSystem().getRoot().createData(name);
        try (OutputStream out = file.getOutputStream()) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        }
        return file;
    }

    /** The editor the keyboard is in, or was in last: the one Copy is of. {@code null} with no editor. */
    @Override
    public ObservableValue<EditorDocument> activeEditorProperty() {
        return activeEditor.getReadOnlyProperty();
    }

    /**
     * Releases the two editors, but for {@code kept} - the one of the right side, when it stays.
     * Each is released whatever becomes of the other, and none is held afterwards; one that
     * fails to be released is logged, not thrown.
     */
    private void disposeEditors(EditorDocument kept) {
        EditorDocument wasLeft = left;
        EditorDocument wasRight = right == kept ? null : right;
        left = null;
        right = null;
        editable = false;
        edited.set(null);
        activeEditor.set(null);
        // Neither is held any more, and what fails to be released is not thrown: who asked has
        // an editor to be given yet - the one kept for its edits - and the other side to release.
        for (EditorDocument was : new EditorDocument[] {wasLeft, wasRight}) {
            if (was != null) {
                try {
                    was.dispose();
                } catch (RuntimeException ex) {
                    LOG.log(Level.INFO, "An editor of the diff could not be released", ex);
                }
            }
        }
    }

    /**
     * Gives the keyboard to the text compared to, the one on the right - the file as it is now -
     * so that the keys scroll the diff as soon as its tab is chosen.
     */
    @Override
    public void focusEditor() {
        if (isTextual()) {
            if (textual != null) {
                textual.requestFocus();
            } else {
                // The two sides are not what is shown: the keyboard waits on what is said in place
                // of the text, and goes to the text when it is there.
                textualFocusWanted = true;
                textualNote.requestFocus();
            }
        } else if (right != null) {
            right.requestFocus();
        } else {
            requestFocus();
        }
    }

    /**
     * The differences as a unified diff: what the Textual tab shows. Empty until compared, and
     * when the same. Written here and now if it was not yet; for tests.
     */
    String unified() {
        if (!unifiedWritten && !comparing) {
            try {
                unified = write(leftSource, rightCompared != null ? rightCompared : rightSource, differences);
            } catch (IllegalStateException tooLarge) {
                unified = NO_UNIFIED;
            }
            unifiedWritten = true;
        }
        return unified.text();
    }

    /** Whether the unified diff is being written for the Textual tab; for tests. */
    boolean isWritingUnified() {
        return unifiedWriting;
    }

    /** What the Textual tab says in place of a text, or {@code null} while it shows one; for tests. */
    String textualNote() {
        return content.getChildren().contains(textualNote) ? textualNote.getText() : null;
    }

    /** Whether the Textual tab is the one shown. */
    boolean isTextual() {
        return textualTab.isSelected();
    }

    /** Shows the Textual tab, or the Graphical one. */
    void setTextual(boolean shown) {
        (shown ? textualTab : graphicalTab).setSelected(true);
    }

    /** Runs after the other tab was chosen, by the user or by {@link #setTextual}. */
    void setOnTabChanged(Runnable action) {
        onTabChanged = Objects.requireNonNull(action);
    }

    ToggleButton graphicalTab() {
        return graphicalTab;
    }

    ToggleButton textualTab() {
        return textualTab;
    }

    /** The editor of the unified diff, or {@code null} while the Textual tab was not shown; for tests. */
    EditorDocument textualEditor() {
        return textual;
    }

    /** The buttons that revert the blocks, in their order; shown while the right side is edited here. */
    List<Button> revertButtons() {
        return connectors.revertButtons();
    }

    Button revertAllButton() {
        return revertAll;
    }

    /** Whether the right side is edited here. */
    boolean isEditable() {
        return editable;
    }

    /** The editor of the right side when it is edited here, else {@code null}. */
    EditorDocument editor() {
        return edited.get();
    }

    @Override
    public ObservableValue<EditorDocument> editorProperty() {
        return edited.getReadOnlyProperty();
    }

    @Override
    public ObservableValue<Boolean> editableProperty() {
        return takesEdits.getReadOnlyProperty();
    }

    /**
     * The text edited here changed: the blocks shown are those of the text before, and say so -
     * none is reverted, and the line above says the texts are compared - until they are compared
     * again, shortly after the last change.
     */
    private void edited() {
        updateRevert();
        summary.setText(message("Diff.loading"));
        recompare.playFromStart();
    }

    /** Whether the blocks shown are those of the texts as they are, and the right one takes edits. */
    private boolean canRevert() {
        // Not against a side that is missing: to put back none of its lines would leave the file
        // there, empty - which is not what the left side shows.
        return editable && right != null && shownTakesEdits.get() && rightCompared != null && leftSource.isComparable()
                && !leftSource.isMissing() && comparedVersion == version();
    }

    /** Offers to revert the blocks, or all of them, while that can be done; see {@link #canRevert}. */
    private void updateRevert() {
        boolean can = canRevert();
        // No button at all for a text that is not edited, or is locked; one that waits, while
        // the blocks are found again.
        connectors.setOnRevert(editable && shownTakesEdits.get() ? this::revert : null);
        connectors.setRevertDisabled(!can);
        revertAll.setDisable(!can || differences.isEmpty());
    }

    @Override
    public ObservableValue<Boolean> modifiedProperty() {
        return modified.getReadOnlyProperty();
    }

    /**
     * The file this diff edits, on the right before the left: with its tab active the project of
     * that file is the one selected, and the diff is closed with it. Two texts that are only
     * shown are of no file the file system knows, and of no project.
     */
    @Override
    public FileObject subject() {
        if (rightSource != null && rightSource.file() != null) {
            return rightSource.file();
        }
        return leftSource == null ? null : leftSource.file();
    }

    @Override
    public void save() throws IOException {
        IOException failed = null;
        try {
            if (editable && right != null) {
                right.save();
            }
        } catch (IOException ex) {
            failed = ex;
        }
        try {
            held.save();
        } catch (IOException ex) {
            if (failed == null) {
                failed = ex;
            } else {
                failed.addSuppressed(ex);
            }
        }
        if (failed != null) {
            throw failed;
        }
    }

    /**
     * Puts back in the block of that index the lines of the left side, as one edit of the right
     * one. Nothing when the right side is not edited here, or was changed since the texts were
     * compared: the blocks are then not where they were, and the buttons take no click until they
     * are found again.
     */
    void revert(int index) {
        if (index >= 0 && index < differences.size() && canRevert()) {
            apply(DiffLines.revert(leftSource.lines(), rightCompared.lines(), differences.get(index)));
        }
    }

    /**
     * Makes the right side the text of the left one, as one edit, once the user said so: all that
     * differs in the file goes, what was typed and not saved with it. See {@link #revert}.
     */
    void revertAll() {
        if (differences.isEmpty() || !canRevert()) {
            return;
        }
        String asked = NbBundle.getMessage(DiffPane.class, "Diff.revertAll.confirm", rightSource.fileName(),
                leftSource.title(), differences.size());
        // Asked of the texts as they are compared now. The question is answered in a loop of its
        // own, in which the file may be read again and compared again: what was asked about is
        // then no longer what is there - even when it can be reverted again - and nothing is done.
        long askedOf = comparison.get();
        long versionAsked = comparedVersion;
        DiffSource fromAsked = leftSource;
        DiffSource toAsked = rightCompared;
        EditorDocument editorAsked = right;
        if (confirmation.test(asked) && canRevert() && askedOf == comparison.get() && versionAsked == comparedVersion
                && fromAsked == leftSource && toAsked == rightCompared && editorAsked == right) {
            apply(DiffLines.revertAll(fromAsked.lines(), toAsked.lines()));
        }
    }

    /**
     * Makes {@code edit} in the right text, and leaves the caret and the view where they were: on
     * the same line of the text - further down or up by the lines the edit added or took out
     * above it - or at the start of the lines put back, for a caret that was in those replaced.
     */
    private void apply(DiffLines.Edit edit) {
        if (edit.isEmpty()) {
            return;
        }
        String before = String.join("\n", rightCompared.lines());
        int firstLine = newlines(before, 0, edit.start());
        int lastLine = firstLine + newlines(before, edit.start(), edit.end());
        int grown = newlines(edit.text(), 0, edit.text().length()) - (lastLine - firstLine);
        int caretLine = right.getCaretParagraph();
        int caretColumn = right.getCaretColumn();
        int caret = offsetOf(before, caretLine, caretColumn);
        int top = right.getTopParagraph();
        if (!right.replaceRange(edit.start(), edit.end(), edit.text())) {
            return;
        }
        // By where the caret was in the text, not by its line: the edit is of [start, end), and a
        // caret at its end - on the line after the lines replaced, or where lines are put in - is
        // after it, not in it. But for one at the end of the last line replaced, when the edit
        // stops short of the line break: that caret is in the line that goes.
        boolean atEndOfLineReplaced = caret == edit.end() && edit.end() > edit.start()
                && before.charAt(edit.end() - 1) != '\n';
        if (caret >= edit.end() && !atEndOfLineReplaced) {
            // After the edit, on the line it ends in or further down: as far from that end as it was.
            int column = caretLine == lastLine
                    ? caretColumn - columnOf(before, edit.end()) + columnOf(edit.text(), edit.text().length(),
                            columnOf(before, edit.start()))
                    : caretColumn;
            right.restoreView(top >= lastLine ? top + grown : top, caretLine + grown, column);
        } else if (caret > edit.start()) {
            right.restoreView(top, firstLine, columnOf(before, edit.start()));
        } else {
            right.restoreView(top, caretLine, caretColumn);
        }
    }

    /** Where in {@code text} the place at {@code column} of its line {@code line} is, both from zero. */
    private static int offsetOf(String text, int line, int column) {
        int offset = 0;
        for (int i = 0; i < line; i++) {
            int end = text.indexOf('\n', offset);
            if (end < 0) {
                return text.length();
            }
            offset = end + 1;
        }
        return Math.min(text.length(), offset + column);
    }

    /** The column of the place at {@code offset} of {@code text}. */
    private static int columnOf(String text, int offset) {
        return columnOf(text, offset, 0);
    }

    /**
     * The column of the place at {@code offset} of {@code text}, when the text starts at
     * {@code startColumn} of a line: that many further on while it is in its first line.
     */
    private static int columnOf(String text, int offset, int startColumn) {
        int lineStart = text.lastIndexOf('\n', offset - 1) + 1;
        return lineStart == 0 ? startColumn + offset : offset - lineStart;
    }

    private static int newlines(String text, int from, int to) {
        int count = 0;
        for (int i = from; i < to; i++) {
            if (text.charAt(i) == '\n') {
                count++;
            }
        }
        return count;
    }

    private static boolean ask(String text) {
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION, text, ButtonType.OK, ButtonType.CANCEL);
        alert.setTitle(message("Diff.revertAll.title"));
        alert.setHeaderText(null);
        return alert.showAndWait().orElse(ButtonType.CANCEL) == ButtonType.OK;
    }

    /** Grows with each change to the text edited here; always the same while none is. */
    private long version() {
        return editable && right != null ? right.textVersionProperty().getValue().longValue() : 0;
    }

    /**
     * The right side as it is now: what its editor holds, with the edits not saved, when it is
     * edited here; else the snapshot it is.
     */
    private DiffSource rightNow() {
        String open = editable ? openText() : null;
        return open == null ? rightSource : rightSource.withText(open);
    }

    /** What the editor of the file edited here holds, or {@code null} when that cannot be told. */
    private String openText() {
        OpenSources sources = Lookup.getDefault().lookup(OpenSources.class);
        return sources == null ? null : sources.textOf(rightSource.file());
    }

    /** The differences shown; empty until the texts are compared, and when they are the same. */
    List<Difference> differences() {
        return differences;
    }

    /** The block the view is at, counted from zero; -1 when the texts are the same. */
    int current() {
        return current;
    }

    /** What the counter above the connectors reads: "2/5", or nothing without differences. */
    String counter() {
        return counter.getText();
    }

    Button previousButton() {
        return previous;
    }

    Button nextButton() {
        return next;
    }

    DiffOverview overview() {
        return overview;
    }

    /** Whether the connectors still listen to the editors or to the frames of the window; for tests. */
    boolean connectorsListening() {
        return connectors.isListening();
    }

    /** Whether the strip of the connectors and that of the overview are shown: there are blocks. */
    boolean stripsShown() {
        return strip.isVisible() && strip.isManaged() && edge.isVisible() && edge.isManaged();
    }

    /** The connectors drawn between the two texts: one for each block in view. */
    List<Node> connectors() {
        return connectors.connectors();
    }

    ReadOnlyStringProperty summaryProperty() {
        return summary.textProperty();
    }

    /** The text of the line above the headings. */
    String summary() {
        return summary.getText();
    }

    /**
     * Reads the two texts again, compares them and marks the blocks. A comparison still running is
     * given up: all the panes compare on one thread, and what nobody waits for must not hold up
     * what somebody does.
     */
    @Override
    public void refresh() {
        refresh(false);
    }

    /**
     * @param quiet whether the view stays where it is, as when the texts are compared again after
     *        an edit; else the block the view is at is brought into view
     */
    private void refresh(boolean quiet) {
        long asked = comparison.incrementAndGet();
        compared = false;
        DiffSource from = leftSource;
        DiffSource to = rightNow();
        // Edited here, and yet what its editor holds cannot be told: the text compared is the
        // file as it was read, whose blocks are not where those of the editor are. They are
        // shown, and none is reverted.
        boolean revertible = !editable || to != rightSource;
        if (!revertible) {
            // From now, not from when the comparison is back: the blocks shown are not to be put back.
            rightCompared = null;
            comparedVersion = -1;
            updateRevert();
        }
        // How the lines of the file end is told by the file as it was read, not by its editor.
        DiffSource onDisk = rightSource;
        long version = version();
        String noted = note;
        if (!from.isComparable() || !to.isComparable()) {
            // Nothing to compare: said, with the side it is of, and not shown as no difference.
            DiffSource unreadable = from.isComparable() ? to : from;
            show(List.of(), 1, NbBundle.getMessage(DiffPane.class, "Diff.unreadable", unreadable.title(),
                    unreadable.problem()), false);
            compared = true;
            return;
        }
        summary.setText(message("Diff.loading"));
        comparing = true;
        RP.post(() -> {
            DiffResult result;
            int rightLines;
            try {
                if (asked != comparison.get()) {
                    return;
                }
                List<String> right = to.lines();
                // A text that is not there has no line, and is marked along its whole edge as one.
                rightLines = Math.max(1, right.size());
                result = Diff.compute(from.lines(), right, DiffOptions.EXACT, () -> asked != comparison.get());
            } catch (CancellationException ex) {
                return;
            } catch (RuntimeException ex) {
                LOG.log(Level.INFO, "Cannot compare " + from.title() + " and " + to.title(), ex);
                Platform.runLater(() -> {
                    if (asked == comparison.get()) {
                        rightCompared = null;
                        comparedVersion = -1;
                        show(List.of(), 1, message("Diff.failed"), quiet);
                    }
                });
                return;
            }
            Platform.runLater(() -> {
                if (asked == comparison.get()) {
                    rightCompared = revertible ? to : null;
                    comparedVersion = revertible ? version : -1;
                    show(result.differences(), rightLines, told(from, to, onDisk, result.differences(), noted), quiet);
                    compared = true;
                }
            });
        });
    }

    /** What the line between the headings says of a comparison: what happened to the file, or how much differs. */
    private static String told(DiffSource from, DiffSource to, DiffSource onDisk, List<Difference> found,
            String note) {
        String texts = toldOfTexts(from, to, onDisk, found);
        // What the texts do not show - the mode of the file - is said with them, or in their
        // place when they are the same: a file that changed is never just "No differences".
        if (note == null) {
            return texts;
        }
        return found.isEmpty() && !from.isMissing() && !to.isMissing() && sameEnds(from, to, onDisk) ? note
                : NbBundle.getMessage(DiffPane.class, "Diff.withNote", texts, note);
    }

    private static String toldOfTexts(DiffSource from, DiffSource to, DiffSource onDisk, List<Difference> found) {
        if (from.isMissing() && to.isMissing()) {
            return message("Diff.identical");
        }
        if (from.isMissing()) {
            return message("Diff.added");
        }
        if (to.isMissing()) {
            return message("Diff.deleted");
        }
        if (!found.isEmpty()) {
            return NbBundle.getMessage(DiffPane.class, "Diff.differences", found.size());
        }
        // The same lines, and yet not the same text: only how the lines end can differ, which
        // the comparison of lines leaves out and the file has all the same.
        return sameEnds(from, to, onDisk) ? message("Diff.identical")
                : NbBundle.getMessage(DiffPane.class, "Diff.lineEndings", from.title(),
                        DiffLines.lineEnding(from.text()), to.title(), DiffLines.lineEnding(onDisk.text()));
    }

    /**
     * Whether two texts of the same lines end their lines the same way. Of a side that is edited,
     * by the file as it was read: its editor holds the lines, and not how they end on disk.
     */
    private static boolean sameEnds(DiffSource from, DiffSource to, DiffSource onDisk) {
        if (!to.isEditable() || onDisk.text() == null) {
            return from.text().equals(to.text());
        }
        String before = DiffLines.lineEnding(from.text());
        String after = DiffLines.lineEnding(onDisk.text());
        if ("mixed".equals(before) && "mixed".equals(after)) {
            // Both in more than one way, which may not be the same ways on the same lines: told
            // line by line, where the two have as many lines.
            List<String> ends = DiffLines.lineEndings(from.text());
            List<String> endsOnDisk = DiffLines.lineEndings(onDisk.text());
            return ends.size() != endsOnDisk.size() || ends.equals(endsOnDisk);
        }
        // A text of one line ends none: it is not told apart from one that would end them another way.
        return before.equals(after) || "none".equals(before) || "none".equals(after);
    }

    /** Releases the two editors, and gives up the comparison that runs. */
    @Override
    public void dispose() {
        EditorDocument kept = disposeKeepingEdits();
        if (kept != null) {
            try {
                kept.dispose();
            } catch (RuntimeException ex) {
                LOG.log(Level.INFO, "An editor of the diff could not be released", ex);
            }
        }
    }

    /**
     * Releases the editors, but for that of the right side when it has edits that are not saved:
     * it is returned, for the caller to keep - the edits would be lost with the last editor of the
     * file - and to dispose of later. {@code null} when there is nothing to lose. Each of what
     * the pane holds is released whatever becomes of the others, and what fails to be is logged,
     * not thrown: the editor with the edits is returned all the same.
     */
    EditorDocument disposeKeepingEdits() {
        disposed = true;
        comparison.incrementAndGet();
        recompare.stop();
        edits.unsubscribe();
        edits = Subscription.EMPTY;
        scrolling.unsubscribe();
        EditorDocument kept = editable && right != null && right.isModified() ? right : null;
        for (Runnable release : List.<Runnable>of(connectors::dispose, this::dropTextual)) {
            try {
                release.run();
            } catch (RuntimeException ex) {
                LOG.log(Level.INFO, "A part of the diff could not be released", ex);
            }
        }
        disposeEditors(kept);
        // Closed: the user was asked, and what is left was not to be saved.
        held.releaseAll();
        return kept;
    }

    /**
     * Makes the block of that index the current one - counted, drawn as such - and, when there are
     * editors, brings it into view with a few lines above it.
     */
    void select(int index) {
        mark(index);
        if (current >= 0 && isTextual()) {
            if (textual != null && current < unified.differenceLines().size()) {
                textual.scrollToParagraph(Math.max(0, unified.differenceLines().get(current) - CONTEXT_LINES));
            }
        } else if (current >= 0 && left != null && right != null) {
            // The right side leads: it has the lines of the file as it is now. The left one goes
            // beside where the right one landed, not where it was asked to go - at the end of
            // the text, or with a text that is all in view, it does not get there - and is
            // brought there here too, for a right one that was already where it is asked to go.
            right.scrollToParagraph(Math.max(0, differences.get(current).rightStart() - CONTEXT_LINES));
            follow(right.topParagraphProperty().getValue().doubleValue());
        }
    }

    /** Makes the block of that index the current one - counted, drawn as such - without moving the view. */
    private void mark(int index) {
        current = index < 0 || index >= differences.size() ? -1 : index;
        if (current >= 0) {
            currentLine = differences.get(current).rightStart();
        } else if (!comparing) {
            // No block to be at; while a comparison is awaited, the place is kept for its blocks.
            currentLine = -1;
        }
        counter.setText(current < 0 ? ""
                : NbBundle.getMessage(DiffPane.class, "Diff.counter", current + 1, differences.size()));
        previous.setDisable(current <= 0);
        next.setDisable(current < 0 || current >= differences.size() - 1);
        connectors.setCurrent(current);
        overview.setCurrent(current);
        markTextual();
        updateRevert();
    }

    private void go(boolean forward) {
        int target = DiffLines.step(current, differences.size(), forward);
        if (target != current) {
            select(target);
        }
    }

    private void show(List<Difference> found, int rightLines, String text, boolean quiet) {
        // Where the block the view was at starts, in the right text: by which it is found again.
        int at = currentLine;
        comparing = false;
        // Typed within a line that differs already: the blocks are as they were, and so are their
        // bands and what joins them.
        boolean marked = quiet && found.equals(differences);
        differences = found;
        summary.setText(text);
        // Of the texts as they were compared before: written again, now if its tab is the one shown.
        forgetUnified();
        if (isTextual()) {
            place();
        }
        // Said, not only shown: how the comparison ended, and on each side which lines differ and
        // how - the colour of a band tells nobody who does not see it.
        summary.setAccessibleText(text);
        summary.notifyAccessibleAttributeChanged(AccessibleAttribute.TEXT);
        describe(left, leftSource, DiffLines.describeLeft(found));
        describe(right, rightSource, DiffLines.describeRight(found));
        if (left != null && right != null && !marked) {
            left.setLineBands(DiffLines.leftBands(found));
            right.setLineBands(DiffLines.rightBands(found));
            // After the bands: the connectors join the regions the editors have just made for them.
            connectors.show(left, right, found);
        }
        overview.show(found, rightLines);
        // Nothing to join or to mark without a block: the two texts take the room.
        boolean none = found.isEmpty();
        for (VBox holder : List.of(strip, edge)) {
            holder.setVisible(!none);
            holder.setManaged(!none);
        }
        // At the first block, as when the diff opens - or, compared again, at the block that is
        // where the one the view was at was; without moving the view when there is none.
        int index = none ? -1 : at < 0 ? 0 : DiffLines.blockAt(found, at);
        if (quiet) {
            // Compared again as the text is edited: the view is the user's, and stays.
            mark(index);
            if (realign && right != null) {
                // The left text is new, and at its top: beside where the right one is.
                follow(right.topParagraphProperty().getValue().doubleValue());
            }
        } else if (firstLine >= 0 && !none && right != null) {
            // Shown again: where it was left, not at its first block.
            mark(DiffLines.blockAt(found, firstLine));
            right.scrollToParagraph(firstTop);
        } else {
            select(index);
        }
        realign = false;
        firstLine = -1;
    }

    /** Puts in place what the tab chosen is of; the block the view is at is not touched. */
    private void place() {
        if (disposed) {
            return;
        }
        if (isTextual()) {
            // Whether the keyboard still waits where it was left for the text: not moved since.
            Node owner = getScene() == null ? null : getScene().getFocusOwner();
            boolean waiting = textualFocusWanted && (owner == null || owner == textualNote);
            if (textual == null) {
                // No text to show, or not yet: said in its place, never an empty editor.
                if (comparing || !unifiedWritten) {
                    textualNote.setText(message("Diff.loading"));
                    if (!comparing) {
                        writeUnified();
                    }
                } else if (unifiedProblem != null) {
                    textualNote.setText(unifiedProblem);
                } else if (unified.text().isEmpty()) {
                    // Nothing differs, or nothing can be compared: what the line above says of it.
                    textualNote.setText(summary.getText());
                } else {
                    textual = unifiedEditor();
                    textualNote.setText(message("Diff.textual.failed"));
                }
            }
            content.getChildren().setAll(textual != null ? textual.getNode() : textualNote);
            // Copy is of the text shown.
            activeEditor.set(textual);
            if (textual != null && textualFocusWanted) {
                textualFocusWanted = false;
                if (waiting) {
                    textual.requestFocus();
                }
            }
        } else {
            if (sides != null) {
                content.getChildren().setAll(sides);
            }
            activeEditor.set(right != null ? right : left);
        }
    }

    /**
     * Writes the unified diff of the differences shown, off the FX thread, and shows it if its
     * tab is still the one chosen; once for a comparison, and not for one that was made again
     * meanwhile.
     */
    private void writeUnified() {
        if (unifiedWriting || disposed) {
            return;
        }
        unifiedWriting = true;
        long asked = comparison.get();
        DiffSource from = leftSource;
        DiffSource to = rightCompared != null ? rightCompared : rightSource;
        List<Difference> found = differences;
        RP.post(() -> {
            UnifiedDiff written = NO_UNIFIED;
            String problem = null;
            try {
                written = write(from, to, found);
            } catch (IllegalStateException tooLarge) {
                problem = tooLarge.getMessage();
            } catch (RuntimeException ex) {
                LOG.log(Level.INFO, "Cannot write the unified diff of " + from.title() + " and " + to.title(), ex);
                problem = message("Diff.textual.failed");
            }
            UnifiedDiff text = written;
            String why = problem;
            Platform.runLater(() -> {
                unifiedWriting = false;
                if (disposed) {
                    // Closed meanwhile: not shown, and not asked for again.
                    return;
                }
                if (asked == comparison.get() && !comparing) {
                    unified = text;
                    unifiedProblem = why;
                    unifiedWritten = true;
                }
                // Of a comparison made again meanwhile: asked for again, if still wanted.
                if (isTextual()) {
                    place();
                    if (current >= 0) {
                        select(current);
                    }
                }
            });
        });
    }

    /**
     * The unified diff of {@code found} between the two sides, named as git names them.
     *
     * @throws IllegalStateException when more lines differ than are shown as text, with what to
     *         tell the user for a message
     */
    private static UnifiedDiff write(DiffSource from, DiffSource to, List<Difference> found) {
        if (!from.isComparable() || !to.isComparable() || found.isEmpty()) {
            return NO_UNIFIED;
        }
        long changed = 0;
        for (Difference difference : found) {
            changed += difference.leftCount() + difference.rightCount();
        }
        if (changed > MOST_TEXTUAL_LINES) {
            throw new IllegalStateException(NbBundle.getMessage(DiffPane.class, "Diff.textual.tooLarge", changed));
        }
        return UnifiedDiff.of(from.unifiedName("a/"), to.unifiedName("b/"), from.lines(), to.lines(), found,
                UnifiedDiff.DEFAULT_CONTEXT);
    }

    /**
     * A read-only editor of the unified diff, its lines marked as the two sides mark theirs; or
     * {@code null} without an editor service. The text is that of a file in memory named after
     * the file compared.
     */
    private EditorDocument unifiedEditor() {
        EditorService editors = Lookup.getDefault().lookup(EditorService.class);
        if (editors == null) {
            return null;
        }
        EditorDocument editor = null;
        try {
            editor = editors.createPreviewDocument(inMemory(rightSource.fileName() + ".diff", unified.text()));
            editor.showBreadcrumbsProperty().set(false);
            textualLines = Diff.lines(unified.text());
            textualBands = DiffLines.unifiedBands(textualLines);
            editor.setLineBands(textualBands);
            editor.getNode().setAccessibleText(message("Diff.textual"));
            return editor;
        } catch (IOException | RuntimeException ex) {
            LOG.log(Level.INFO, "Cannot show the unified diff", ex);
            if (editor != null) {
                // Made, and not set up: released, not left behind - and what fails at that is
                // not thrown either, over what failed first.
                try {
                    editor.dispose();
                } catch (RuntimeException failed) {
                    LOG.log(Level.INFO, "The editor of the unified diff could not be released", failed);
                }
            }
            textualLines = List.of();
            textualBands = List.of();
            return null;
        }
    }

    /**
     * Marks, in the unified diff, the bands of the block the view is at with the style class the
     * two sides mark theirs with, so that "2/5" is a block one sees there too.
     */
    private void markTextual() {
        if (textual == null || !(textual.getNode().lookup(".line-bands") instanceof Parent overlay)) {
            return;
        }
        int start = current >= 0 && current < unified.differenceLines().size()
                ? unified.differenceLines().get(current) : -1;
        int end = start < 0 ? -1 : start + DiffLines.unifiedBlockLength(textualLines, start);
        List<Node> regions = overlay.getChildrenUnmodifiable().stream().filter(Region.class::isInstance).toList();
        for (int i = 0; i < regions.size() && i < textualBands.size(); i++) {
            int line = textualBands.get(i).paragraph();
            regions.get(i).getStyleClass().remove("diff-current");
            if (line >= start && line < end) {
                regions.get(i).getStyleClass().add("diff-current");
            }
        }
    }

    /** Lets go of the unified diff and of its editor: they were of a comparison that is no longer the one shown. */
    private void forgetUnified() {
        unified = NO_UNIFIED;
        unifiedWritten = false;
        unifiedProblem = null;
        dropTextual();
    }

    private void dropTextual() {
        if (textual != null) {
            if (activeEditor.get() == textual) {
                activeEditor.set(null);
            }
            EditorDocument was = textual;
            textual = null;
            textualLines = List.of();
            textualBands = List.of();
            content.getChildren().remove(was.getNode());
            // Not held any more, whatever becomes of releasing it.
            try {
                was.dispose();
            } catch (RuntimeException ex) {
                LOG.log(Level.INFO, "The editor of the unified diff could not be released", ex);
            }
        }
    }

    /**
     * Brings beside the place at the top of the right editor the place of the left one that
     * stands by it - to a fraction of a line, so that the two move together and not one a line at
     * a time. Only this way: the left one, which has no scroll bar of its own, is the one that is
     * kept in step, and scrolling it does not move the right one.
     */
    private void follow(double top) {
        if (left != null && right != null) {
            left.scrollToParagraph(DiffLines.toLeft(differences, top));
        }
    }

    private VBox side(DiffSource source, EditorDocument document, boolean isLeft) {
        Label heading = heading(source.title());
        // No text to show: what there is to say of this side, in its place.
        Node editor = document != null ? document.getNode() : notice(source.isComparable() ? "" : source.problem());
        VBox.setVgrow(editor, Priority.ALWAYS);
        VBox side = new VBox(heading, editor);
        side.getStyleClass().addAll("diff-side", isLeft ? "diff-side-left" : "diff-side-right");
        // The two sides share the width equally, whatever their texts would like.
        side.setMinWidth(0);
        side.setPrefWidth(0);
        HBox.setHgrow(side, Priority.ALWAYS);
        if (document != null) {
            side.focusWithinProperty().subscribe(focused -> {
                if (focused && (document == left || document == right)) {
                    activeEditor.set(document);
                }
            });
        }
        return side;
    }

    private static Label heading(String title) {
        Label heading = new Label(title);
        heading.getStyleClass().add("diff-heading");
        heading.setMaxWidth(Double.MAX_VALUE);
        heading.setAlignment(Pos.CENTER);
        // File names and revisions are data: an underscore in one must not become a mnemonic.
        heading.setMnemonicParsing(false);
        return heading;
    }

    /** A tab that chooses how the differences are shown; reached with the keyboard as the buttons are. */
    private static ToggleButton tab(String key) {
        ToggleButton tab = new ToggleButton(message(key));
        tab.setTooltip(new Tooltip(message(key + ".tip")));
        tab.setAccessibleHelp(message(key + ".tip"));
        tab.getStyleClass().add("diff-view-tab");
        return tab;
    }

    private static Button button(String icon, String key, KeyCombination keys) {
        Button button = new Button();
        button.setGraphic(ToolIcons.view(icon));
        // Named for who does not see it, with the keys that do the same for who does not click.
        button.setTooltip(new Tooltip(NbBundle.getMessage(DiffPane.class, "Diff.tooltip", message(key),
                keys.getDisplayText())));
        button.setAccessibleText(message(key));
        button.getStyleClass().add("diff-tool-button");
        return button;
    }

    /** A button of the bar with no keys of its own. */
    private static Button plainButton(Node icon, String key) {
        Button button = new Button();
        button.setGraphic(icon);
        button.setTooltip(new Tooltip(message(key)));
        button.setAccessibleText(message(key));
        button.getStyleClass().add("diff-tool-button");
        return button;
    }

    /** Has assistive technology say of the editor of {@code source} which of its lines differ. */
    private static void describe(EditorDocument editor, DiffSource source, List<String> blocks) {
        if (editor != null) {
            editor.getNode().setAccessibleText(source.title());
            editor.getNode().setAccessibleHelp(blocks.isEmpty() ? message("Diff.identical") : String.join("; ", blocks));
        }
    }

    /** What is said where a text would be shown. */
    private static Label notice(String text) {
        Label notice = new Label(text);
        notice.getStyleClass().add("diff-notice");
        notice.setMnemonicParsing(false);
        notice.setWrapText(true);
        notice.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
        notice.setAlignment(Pos.CENTER);
        return notice;
    }

    private static String message(String key) {
        return NbBundle.getMessage(DiffPane.class, key);
    }
}
