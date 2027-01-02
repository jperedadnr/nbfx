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

import org.netbeans.api.nbfx.editor.LineBand;
import org.netbeans.api.nbfx.editor.LineNote;
import java.util.List;
import org.netbeans.api.nbfx.editor.CaretInfo;
import org.netbeans.api.nbfx.editor.EditorDocument;
import org.netbeans.api.nbfx.editor.EditorSettings;
import org.netbeans.api.nbfx.editor.TextEdit;
import org.netbeans.api.nbfx.theme.ThemeManager;
import org.netbeans.modules.nbfx.platform.editor.codetemplates.CodeTemplateSupport;
import org.netbeans.modules.nbfx.platform.editor.breadcrumbs.BreadcrumbsBar;
import org.netbeans.modules.nbfx.platform.editor.codearea.search.SearchSupport;
import org.netbeans.modules.nbfx.platform.editor.breadcrumbs.BreadcrumbsSupport;
import org.netbeans.modules.nbfx.platform.editor.completion.CompletionController;
import com.sun.jfx.incubator.scene.control.richtext.RichTextAreaSkinHelper;
import com.sun.jfx.incubator.scene.control.richtext.VFlow;
import javafx.application.Platform;
import javafx.css.PseudoClass;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.beans.value.WeakChangeListener;
import javafx.collections.MapChangeListener;
import javafx.geometry.HPos;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.input.MouseEvent;
import javafx.scene.control.TextInputControl;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.text.Font;
import javafx.scene.text.Text;
import javafx.util.Subscription;
import javafx.scene.input.KeyCode;
import jfx.incubator.scene.control.input.KeyBinding;
import jfx.incubator.scene.control.richtext.CodeArea;
import jfx.incubator.scene.control.richtext.SelectionSegment;
import jfx.incubator.scene.control.richtext.TextPos;
import jfx.incubator.scene.control.richtext.model.CodeTextModel;
import jfx.incubator.scene.control.richtext.model.StyledTextModel;
import org.netbeans.api.nbfx.editor.EditorMark;
import org.netbeans.api.nbfx.editor.EditorMarks;
import org.netbeans.spi.nbfx.editor.BaseSyntaxDecorator;
import org.openide.filesystems.FileObject;
import org.openide.util.Lookup;

import java.io.IOException;
import org.netbeans.modules.nbfx.platform.editor.codearea.search.SearchHistory;
import java.util.Objects;

/**
 * A fully configured code-editor component backed by a {@link CodeArea}: one <em>view</em> of an
 * open file. The file's content, undo history, dirty state and saving live in an
 * {@link EditorBuffer} that every editor of the same file shares, so a {@link #cloneDocument()
 * clone} edits the very same text; what belongs to the view is the caret and selection, the
 * line-number gutter, breadcrumbs and completion.
 */
public class CodeEditor implements EditorDocument {

    // Package-private aliases for testing
    static final String LINE_SEPARATOR_ATTR = LineSeparatorSupport.ATTR;

    /** Pseudoclass active on the editor root while the editor does not accept edits. */
    private static final PseudoClass READONLY = PseudoClass.getPseudoClass("readonly");

    private final BorderPane rootPane;
    // Package-private aliases for testing
    final CodeArea codeArea;
    final BreadcrumbsBar breadcrumbsBar;
    /** The strip of the marks of the text, at the right edge; {@code null} for a preview. */
    final ErrorStripe errorStripe;

    private final EditorBuffer buffer;
    private final ReadOnlyBooleanWrapper hasSelection = new ReadOnlyBooleanWrapper(this, "hasSelection", false);
    private final CaretInfoSupport caretInfo;
    /** The side of the text the gutter of this view is on. */
    private final ObjectProperty<HPos> gutterPosition = new SimpleObjectProperty<>(this, "gutterPosition", HPos.LEFT);
    /** Whether this view shows the breadcrumbs bar when the shared setting has it shown. */
    private final BooleanProperty showBreadcrumbs = new SimpleBooleanProperty(this, "showBreadcrumbs", true);
    /** Whether this view shows the strip of marks at its right edge. */
    private final BooleanProperty showErrorStripe = new SimpleBooleanProperty(this, "showErrorStripe", true);

    private final MarkLineNumberDecorator lineDecorator;
    private final LineHighlightSupport lineHighlight;
    private final LineBandsSupport lineBands;
    private final BreadcrumbsSupport breadcrumbs;
    /** Find in this view; {@code null} for a preview. Package-private for tests. */
    final SearchSupport search;
    private EditorSettings editorSettings;
    /** Whether the matches of the search are highlighted: the setting the editors share. */
    private final BooleanProperty searchHighlight = new SimpleBooleanProperty(this, "searchHighlight",
            SearchHistory.getDefault().getOptions().highlight());
    private final ChangeListener<org.netbeans.api.nbfx.search.SearchOptions> searchOptionsListener =
            (observable, was, now) -> searchHighlight.set(now != null && now.highlight());
    private ChangeListener<Boolean> lineNumbersListener;

    /** Refreshes the gutter after style changes (analysis results); removed on {@link #dispose()}. */
    private final StyledTextModel.Listener styleListener = change -> {
        if (!change.isEdit()) {
            refreshLineDecorator();
        }
    };

    /**
     * Rebuilds the paragraphs when the scene's theme changes. The rich text area keeps the colors
     * its styled segments resolved, so swapping the theme stylesheet recolors plain text but not
     * the tokens until their paragraphs are built again.
     */
    private final MapChangeListener<Object, Object> themeListener = change -> {
        if (ThemeManager.SCENE_THEME_PROPERTY.equals(change.getKey()) && change.wasAdded()) {
            refreshStyles();
        }
    };

    /** Every property subscription made by this editor, released together on {@link #dispose()}. */
    private Subscription subscription;

    /** Whether this editor is a read-only preview (no completion or context menu, never editable). */
    private final boolean preview;

    /**
     * Creates a new code editor for the given file. When the file is already open in another editor,
     * the new one shares its content, like a {@link #cloneDocument() clone}.
     *
     * @param fo the file object to open in the editor
     */
    public CodeEditor(FileObject fo) {
        this(EditorBuffer.open(fo), false);
    }

    /**
     * Creates a read-only preview of {@code fo}: an editor without completion or context menu that
     * never accepts edits, showing the live content of the file's open editors, if any.
     */
    public static CodeEditor preview(FileObject fo) {
        return new CodeEditor(EditorBuffer.open(fo), true);
    }

    /** Creates another view of {@code buffer}: a clone of the editors already showing it. */
    private CodeEditor(EditorBuffer buffer, boolean preview) {
        this.buffer = Objects.requireNonNull(buffer);
        this.preview = preview;
        FileObject fo = buffer.fileObject;
        CodeTextModel model = buffer.model;
        BaseSyntaxDecorator decorator = buffer.decorator;

        codeArea = new CodeArea(model);
        codeArea.setTabSize(4);
        codeArea.setWrapText(false);
        codeArea.setHighlightCurrentParagraph(true);
        WordSelectionSupport.install(codeArea);
        // The keys NetBeans copies the lines with select by paragraph in a text area, which
        // takes its keys before a menu has them: they are left to the command.
        for (KeyCode arrow : List.of(KeyCode.UP, KeyCode.DOWN)) {
            codeArea.getInputMap().disableKeyBinding(KeyBinding.controlShift(arrow));
            codeArea.getInputMap().disableKeyBinding(KeyBinding.shiftOption(arrow));
        }

        lineHighlight = new LineHighlightSupport(codeArea);
        lineBands = new LineBandsSupport(codeArea);
        StackPane areaWrapper = new StackPane(codeArea, lineBands.overlay(), lineHighlight.overlay());
        areaWrapper.getStyleClass().add("code-area-wrapper");
        rootPane = new BorderPane(areaWrapper);
        rootPane.getStyleClass().add("code-editor");
        if (preview) {
            rootPane.getStyleClass().add("preview");
        }
        rootPane.getStylesheets().add(
                Objects.requireNonNull(CodeEditor.class.getResource("codeeditor.css")).toExternalForm());
        rootPane.sceneProperty().addListener((obs, oldScene, scene) -> {
            if (oldScene != null) {
                oldScene.getProperties().removeListener(themeListener);
            }
            if (scene != null) {
                ThemeManager manager = Lookup.getDefault().lookup(ThemeManager.class);
                if (manager != null) {
                    manager.attachIfInstalled(scene);
                }
                scene.getProperties().addListener(themeListener);
            }
        });

        // Custom left decorator that shows line numbers + error indicators with tooltips.
        lineDecorator = new MarkLineNumberDecorator(decorator.marks(), codeArea.fontProperty());
        bindLineNumbers();

        // caret info support
        caretInfo = new CaretInfoSupport(codeArea);

        codeArea.select(TextPos.ZERO);

        // Analysis results arrive as style changes: refresh the gutter of this view
        model.addListener(styleListener);

        // Highlight matching braces and mark occurrences as the caret moves, only in the next pulse,
        // after edit events, in order to prevent concurrent modification exceptions.
        // Clear highlight if there is a selection - unless the selection is exactly one identifier
        // (a double-clicked word): the occurrences of that identifier stay marked, as in NetBeans,
        // which also avoids a blink between the first click and the second. The highlights are
        // styles of the shared model, so they follow whichever view was last touched: a view
        // refreshes them again for its own caret when it gains focus (e.g. its tab is selected),
        // taking them over from a clone.
        Runnable refreshCaretHighlights = () -> Platform.runLater(() -> {
            if (codeArea.hasNonEmptySelection()) {
                decorator.clearBraceMatch(model);
                SelectionSegment selection = codeArea.getSelection();
                if (WordSelectionSupport.isIdentifierSelection(codeArea, selection)) {
                    decorator.setOccurrenceExclusion(model, selection);
                    decorator.updateOccurrencesInBackground(model, selection.getMin());
                } else {
                    decorator.setOccurrenceExclusion(model, null);
                    decorator.clearOccurrences(model);
                }
            } else {
                TextPos caret = codeArea.getCaretPosition();
                decorator.setOccurrenceExclusion(model, null);
                decorator.updateBraceMatch(model, caret);
                decorator.updateOccurrencesInBackground(model, caret);
            }
        });

        // subscriptions: the buffer locks every view at once when the file changes under unsaved edits
        subscription = buffer.editableProperty().subscribe(editable -> codeArea.setEditable(editable && !preview));
        subscription = subscription
                .and(codeArea.editableProperty().subscribe(editable ->
                        rootPane.pseudoClassStateChanged(READONLY, !Boolean.TRUE.equals(editable))))
                .and(codeArea.caretPositionProperty().subscribe((_, _) -> refreshCaretHighlights.run()))
                .and(codeArea.focusedProperty().subscribe(focused -> {
                    if (focused) {
                        refreshCaretHighlights.run();
                    }
                }))
                .and(codeArea.anchorPositionProperty().subscribe((_, _) -> refreshCaretHighlights.run())
                .and(codeArea.selectionProperty().subscribe(_ -> {
                        hasSelection.set(codeArea.hasNonEmptySelection());
                        caretInfo.schedule();
                    })));

        codeArea.addEventFilter(MouseEvent.MOUSE_RELEASED, _ -> Platform.runLater(caretInfo::flush));

        // Bottom side bars, as NetBeans' South editor side bar: the search bars (added on demand,
        // above) and the breadcrumbs bar, whose visibility is driven by the shared "show
        // breadcrumbs" setting - its close button turns the setting off, which also unchecks the
        // View menu toggle.
        breadcrumbsBar = new BreadcrumbsBar(() -> {
            if (editorSettings != null) {
                editorSettings.showBreadcrumbs().set(false);
            }
        });
        VBox bottom = new VBox(breadcrumbsBar);
        bottom.getStyleClass().add("editor-side-bars");
        rootPane.setBottom(bottom);
        search = preview ? null : new SearchSupport(codeArea, model, decorator, bottom);
        SearchHistory.getDefault().optionsProperty().addListener(searchOptionsListener);
        searchHighlight.addListener((observable, was, now) -> {
            SearchHistory history = SearchHistory.getDefault();
            if (history.getOptions().highlight() != now) {
                history.setOptions(history.getOptions().withHighlight(now));
            }
        });
        // Shown when the shared setting and this view both have it shown.
        Runnable showBar = () -> {
            boolean show = showBreadcrumbs.get()
                    && (editorSettings == null || editorSettings.showBreadcrumbs().get());
            breadcrumbsBar.setVisible(show);
            breadcrumbsBar.setManaged(show);
        };
        subscription = subscription.and(showBreadcrumbs.subscribe(_ -> showBar.run()));
        if (editorSettings != null) {
            subscription = subscription.and(editorSettings.showBreadcrumbs().subscribe(_ -> showBar.run()));
        }
        subscription = subscription.and(gutterPosition.subscribe((_, _) -> refreshLineDecorator()));

        // The marks of the whole text along the right edge, beside the text alone, as in NetBeans.
        // A preview is looked at, not worked on: it has none.
        if (preview) {
            errorStripe = null;
        } else {
            errorStripe = new ErrorStripe(decorator.marks(), model::size, this::lineHeight,
                    () -> codeArea.getContentPadding() == null ? 0 : codeArea.getContentPadding().getTop(), this::goTo);
            rootPane.setRight(errorStripe);
            subscription = subscription
                    .and(showErrorStripe.subscribe(show -> {
                        errorStripe.setVisible(show);
                        errorStripe.setManaged(show);
                    }))
                    .and(codeArea.caretPositionProperty().subscribe(caret ->
                            errorStripe.setCurrentLine(caret == null ? 0 : caret.index())))
                    // Another font is another height of the lines the marks are beside.
                    .and(codeArea.fontProperty().subscribe(_ -> errorStripe.scheduleRefresh()))
                    // An edit moves the marks without making them others: placed again all the same.
                    .and(buffer.textVersionProperty().subscribe(_ -> errorStripe.scheduleRefresh()));
        }

        // Debounced caret-driven breadcrumbs queries plus crumb-click navigation, while the bar is shown
        breadcrumbs = new BreadcrumbsSupport(fo, codeArea, breadcrumbsBar);
        subscription = subscription.and(breadcrumbs.install());

        // Tooltip for squiggly error/warning diagnostics on mouse hover
        DiagnosticsSupport.install(codeArea, decorator.marks(), model);

        if (!preview) {
            // Install completion controller (manual trigger: Ctrl + Space)
            new CompletionController(fo, codeArea, model).install();
            // Code templates: the abbreviation before the caret and its key. After the completion,
            // whose list has Tab and Enter first while it is shown.
            CodeTemplateSupport.install(fo, codeArea, model, this::indentationStep);
            // The registry-driven context menu (Cut / Copy / Paste and whatever modules add)
            EditorContextMenu.install(codeArea);
            // Shortcut+Click follows the identifier under the mouse (Go to Declaration, for Java)
            HyperlinkSupport.install(codeArea, fo, model, decorator);
            // The gutter's annotations (the override badges, for Java), from the registered provider
            subscription = subscription.and(AnnotationSupport.install(fo, model, lineDecorator, this::refreshLineDecorator));
        }

        buffer.attach(this);
    }

    /** The point under the caret, from the skin's {@code VFlow}, as the completion popup is anchored. */
    @Override
    public Point2D getCaretScreenPosition() {
        try {
            VFlow vFlow = RichTextAreaSkinHelper.getVFlow(codeArea);
            com.sun.jfx.incubator.scene.control.richtext.CaretInfo caret = vFlow == null ? null : vFlow.getCaretInfo();
            return caret == null ? null : vFlow.getContentPane().localToScreen(caret.getMinX(), caret.getMaxY());
        } catch (RuntimeException ex) {
            return null;
        }
    }

    @Override
    public EditorDocument cloneDocument() {
        return new CodeEditor(buffer, preview);
    }

    @Override
    public boolean sharesContentWith(EditorDocument other) {
        return other instanceof CodeEditor editor && editor.buffer == buffer;
    }

    /** The font the height of a line was last measured for, and that height. */
    private Font measuredFont;
    private double measuredLineHeight;

    /** How high a line of the text is: that of a line of its font, and the space between lines. */
    private double lineHeight() {
        Font font = codeArea.getFont();
        if (font == null) {
            return 0;
        }
        if (!font.equals(measuredFont)) {
            Text sample = new Text("X");
            sample.setFont(font);
            measuredFont = font;
            measuredLineHeight = sample.getLayoutBounds().getHeight();
        }
        return measuredLineHeight + codeArea.getLineSpacing();
    }

    /** Puts the caret where {@code mark} starts, in view, and the focus in the text. */
    private void goTo(EditorMark mark) {
        int line = Math.clamp(mark.startLine(), 0, codeArea.getParagraphCount() - 1);
        TextPos end = codeArea.getParagraphEnd(line);
        int column = Math.clamp(mark.start().getOffset(), 0, end == null ? 0 : end.offset());
        codeArea.select(TextPos.ofLeading(line, column));
        EditorFocusSupport.requestWhenReady(codeArea);
    }

    @Override
    public BooleanProperty showErrorStripeProperty() {
        return showErrorStripe;
    }

    @Override
    public EditorMarks getMarks() {
        return buffer.decorator.marks();
    }

    /** The shared buffer's decorator - the brace / occurrence / search highlights live there. Package-private for tests. */
    BaseSyntaxDecorator decorator() {
        return buffer.decorator;
    }

    /**
     * Returns the root node of this editor, suitable for adding to a scene graph.
     *
     * @return the editor's root node
     */
    @Override
    public Node getNode() {
        return rootPane;
    }

    @Override
    public FileObject getFileObject() {
        return buffer.fileObject;
    }

    @Override
    public String getTitle() {
        return buffer.fileObject.getNameExt();
    }

    @Override
    public ObjectProperty<HPos> gutterPositionProperty() {
        return gutterPosition;
    }

    @Override
    public BooleanProperty showBreadcrumbsProperty() {
        return showBreadcrumbs;
    }

    @Override
    public ObservableValue<String> lineSeparatorProperty() {
        return buffer.lineSeparator().property();
    }

    @Override
    public void setLineSeparator(String separator) {
        buffer.setLineSeparator(separator);
    }

    @Override
    public void dispose() {
        if (search != null) {
            search.dispose();
        }
        SearchHistory.getDefault().optionsProperty().removeListener(searchOptionsListener);
        lineHighlight.dispose();
        lineBands.dispose();
        if (errorStripe != null) {
            errorStripe.dispose();
        }
        buffer.model.removeListener(styleListener);
        Scene scene = rootPane.getScene();
        if (scene != null) {
            scene.getProperties().removeListener(themeListener);
        }
        if (subscription != null) {
            subscription.unsubscribe();
            subscription = null;
        }
        buffer.detach(this);
    }

    @Override
    public boolean isModified() {
        return buffer.isModified();
    }

    @Override
    public ReadOnlyBooleanProperty modifiedProperty() {
        return buffer.modifiedProperty();
    }

    @Override
    public void undo() {
        TextInputControl field = focusedField();
        if (field != null) {
            field.undo();
        } else {
            codeArea.undo();
        }
    }

    @Override
    public void redo() {
        TextInputControl field = focusedField();
        if (field != null) {
            field.redo();
        } else {
            codeArea.redo();
        }
    }

    @Override
    public void copy() {
        TextInputControl field = focusedField();
        if (field != null) {
            field.copy();
        } else {
            codeArea.copy();
        }
    }

    @Override
    public void cut() {
        TextInputControl field = focusedField();
        if (field != null) {
            field.cut();
        } else {
            codeArea.cut();
        }
    }

    @Override
    public void paste() {
        TextInputControl field = focusedField();
        if (field != null) {
            field.paste();
        } else {
            codeArea.paste();
        }
    }

    /**
     * The text field of one of this editor's side bars (the search field) when it owns the focus:
     * the menu's Cut / Copy / Paste / Undo / Redo accelerators reach the document, so they are
     * routed to the field the user is typing in, as they would be in a plain text field.
     */
    private TextInputControl focusedField() {
        if (rootPane.getScene() == null) {
            return null;
        }
        Node owner = rootPane.getScene().getFocusOwner();
        if (owner instanceof TextInputControl field) {
            Node n = owner;
            while (n != null) {
                if (n == rootPane) {
                    return field;
                }
                n = n.getParent();
            }
        }
        return null;
    }

    @Override
    public ReadOnlyBooleanProperty canUndoProperty() {
        return codeArea.undoableProperty();
    }

    @Override
    public ReadOnlyBooleanProperty canRedoProperty() {
        return codeArea.redoableProperty();
    }

    @Override
    public ReadOnlyBooleanProperty hasSelectionProperty() {
        return hasSelection.getReadOnlyProperty();
    }

    @Override
    public ReadOnlyBooleanProperty editableProperty() {
        return codeArea.editableProperty();
    }

    @Override
    public int getCaretParagraph() {
        TextPos caret = codeArea.getCaretPosition();
        return caret == null ? 0 : caret.index();
    }

    @Override
    public int getCaretColumn() {
        TextPos caret = codeArea.getCaretPosition();
        return caret == null ? 0 : caret.offset();
    }

    @Override
    public int getTopParagraph() {
        // Map the top-left of the visible text area (in screen coordinates) to a paragraph index.
        if (codeArea.getScene() == null || codeArea.getScene().getWindow() == null) {
            return getCaretParagraph();
        }
        Point2D top = codeArea.localToScreen(codeArea.getWidth() / 2, 2);
        if (top == null) {
            return getCaretParagraph();
        }
        TextPos pos = codeArea.getTextPosition(top.getX(), top.getY());
        return pos == null ? getCaretParagraph() : pos.index();
    }

    @Override
    public void setLineBands(List<LineBand> bands) {
        lineBands.setBands(bands);
    }

    @Override
    public void setLineNotes(List<LineNote> notes) {
        lineDecorator.setNotes(buffer.model, notes);
        refreshLineDecorator();
    }

    @Override
    public ObservableValue<Number> topParagraphProperty() {
        return lineBands.topParagraphProperty();
    }

    @Override
    public void scrollToParagraph(double position) {
        lineBands.scrollTo(position);
    }

    @Override
    public void restoreView(int topParagraph, int caretParagraph, int caretColumn) {
        RestoreViewSupport.restore(codeArea, topParagraph, caretParagraph, caretColumn);
    }

    @Override
    public int getCaretOffset() {
        return TextOffsets.offsetOf(buffer.model, codeArea.getCaretPosition());
    }

    @Override
    public void selectRange(int start, int end) {
        TextPos anchor = TextOffsets.positionOf(buffer.model, start);
        TextPos caret = TextOffsets.positionOf(buffer.model, end);
        RestoreViewSupport.whenSkinned(codeArea, () -> codeArea.select(anchor, caret));
    }

    @Override
    public boolean replaceRange(int start, int end, String text) {
        if (!codeArea.isEditable()) {
            return false;
        }
        TextPos from = TextOffsets.positionOf(buffer.model, start);
        TextPos to = TextOffsets.positionOf(buffer.model, end);
        codeArea.replaceText(from, to, text);
        return true;
    }

    @Override
    public void revealRange(int start, int end) {
        TextPos position = TextOffsets.positionOf(buffer.model, start);
        lineHighlight.highlight(position.index());
        breadcrumbs.showFor(position);
    }

    @Override
    public void requestFocus() {
        EditorFocusSupport.requestWhenReady(codeArea);
    }

    @Override
    public void showFind() {
        if (search != null) {
            search.showFind();
        }
    }

    @Override
    public void findNext() {
        if (search != null) {
            search.findNext();
        }
    }

    @Override
    public void findPrevious() {
        if (search != null) {
            search.findPrevious();
        }
    }

    @Override
    public void showReplace() {
        if (search != null) {
            search.showReplace();
        }
    }

    @Override
    public void findSelection() {
        if (search != null) {
            search.findSelection();
        }
    }

    @Override
    public BooleanProperty searchHighlightProperty() {
        return searchHighlight;
    }

    @Override
    public void shiftLeft() {
        int step = indentationStep();
        editLines(lines -> LineEdits.shiftLeft(lines, step));
    }

    @Override
    public void shiftRight() {
        int step = indentationStep();
        editLines(lines -> LineEdits.shiftRight(lines, step));
    }

    /**
     * The step the text is indented with, as the text itself tells it: lines are shifted by the
     * indentation of their file, and by the one set in the editor only where the file does not
     * tell its own.
     */
    private int indentationStep() {
        int set = editorSettings == null ? LineEdits.STEP : editorSettings.indentation().get();
        return LineEdits.stepOf(lines(), Math.max(EditorSettings.MIN_INDENTATION, Math.min(EditorSettings.MAX_INDENTATION, set)));
    }

    /** The lines of the text, read as they are asked for. */
    private List<String> lines() {
        return new java.util.AbstractList<String>() {
            @Override
            public String get(int index) {
                String line = buffer.model.getPlainText(index);
                return line == null ? "" : line;
            }

            @Override
            public int size() {
                return buffer.model.size();
            }
        };
    }

    @Override
    public ReadOnlyBooleanProperty textFocusedProperty() {
        return codeArea.focusedProperty();
    }

    @Override
    public void edit(TextEdit edit) {
        if (edit == TextEdit.SELECT_IDENTIFIER) {
            WordSelectionSupport.selectIdentifier(codeArea);
            return;
        }
        SelectionSegment selection = codeArea.getSelection();
        TextPos caret = codeArea.getCaretPosition();
        if (!codeArea.isEditable() || (selection == null && caret == null)) {
            return;
        }
        TextPos min = selection == null ? caret : selection.getMin();
        TextPos max = selection == null ? caret : selection.getMax();
        TextEdits.Change change = TextEdits.of(edit, lines(),
                new TextEdits.Pos(min.index(), min.offset()), new TextEdits.Pos(max.index(), max.offset()));
        if (change == null) {
            return;
        }
        if (!change.from().equals(change.to()) || !change.text().isEmpty()) {
            codeArea.replaceText(textPos(change.from()), textPos(change.to()), change.text());
        }
        codeArea.select(textPos(change.anchor()), textPos(change.caret()));
    }

    private static TextPos textPos(TextEdits.Pos pos) {
        return TextPos.ofLeading(pos.line(), pos.column());
    }

    @Override
    public boolean canComment() {
        return buffer.decorator.getLineCommentPrefix() != null;
    }

    @Override
    public void comment() {
        String prefix = buffer.decorator.getLineCommentPrefix();
        if (prefix != null) {
            String suffix = buffer.decorator.getLineCommentSuffix();
            editLines(lines -> LineEdits.comment(lines, prefix, suffix == null ? "" : suffix));
        }
    }

    @Override
    public void uncomment() {
        String prefix = buffer.decorator.getLineCommentPrefix();
        if (prefix != null) {
            String suffix = buffer.decorator.getLineCommentSuffix();
            editLines(lines -> LineEdits.uncomment(lines, prefix, suffix == null ? "" : suffix));
        }
    }

    /**
     * Replaces the lines of the selection - those it reaches into, or the line of the caret -
     * with what {@code edit} makes of them, as one edit to undo. The lines stay selected when
     * more than a caret was; a caret stays in its text, as far from the end of its line.
     */
    private void editLines(java.util.function.UnaryOperator<List<String>> edit) {
        if (!codeArea.isEditable()) {
            return;
        }
        SelectionSegment selection = codeArea.getSelection();
        TextPos caret = codeArea.getCaretPosition();
        if (selection == null && caret == null) {
            return;
        }
        TextPos min = selection == null ? caret : selection.getMin();
        TextPos max = selection == null ? caret : selection.getMax();
        boolean collapsed = selection == null || selection.isCollapsed();
        int first = min.index();
        int last = max.index();
        if (!collapsed && last > first && max.offset() == 0) {
            // Down to the start of a line: that line is not one of those selected.
            last--;
        }
        List<String> lines = new java.util.ArrayList<>();
        for (int i = first; i <= last; i++) {
            String line = buffer.model.getPlainText(i);
            lines.add(line == null ? "" : line);
        }
        List<String> edited = edit.apply(lines);
        if (edited.equals(lines)) {
            return;
        }
        String lastLine = lines.get(lines.size() - 1);
        String lastEdited = edited.get(edited.size() - 1);
        codeArea.replaceText(TextPos.ofLeading(first, 0), TextPos.ofLeading(last, lastLine.length()),
                String.join("\n", edited));
        if (collapsed) {
            // As far from the end of its line as it was: what was put in or taken out is before it.
            int fromEnd = Math.max(0, lastLine.length() - max.offset());
            codeArea.select(TextPos.ofLeading(last, Math.max(0, lastEdited.length() - fromEnd)));
        } else {
            codeArea.select(TextPos.ofLeading(first, 0), TextPos.ofLeading(last, lastEdited.length()));
        }
    }

    @Override
    public String getSelectedText() {
        SelectionSegment selection = codeArea.getSelection();
        if (selection == null || selection.isCollapsed()) {
            return "";
        }
        TextPos min = selection.getMin();
        TextPos max = selection.getMax();
        StringBuilder text = new StringBuilder();
        for (int i = min.index(); i <= max.index(); i++) {
            String line = buffer.model.getPlainText(i);
            int from = i == min.index() ? Math.min(min.offset(), line.length()) : 0;
            int to = i == max.index() ? Math.min(max.offset(), line.length()) : line.length();
            text.append(line, from, to);
            if (i < max.index()) {
                text.append('\n');
            }
        }
        return text.toString();
    }

    @Override
    public ObservableValue<CaretInfo> caretInfoProperty() {
        return caretInfo.property();
    }

    @Override
    public ObservableValue<Number> textVersionProperty() {
        return buffer.textVersionProperty();
    }

    /**
     * Persists the content back to the {@link FileObject}, through the shared buffer.
     * <p>
     * Must be invoked on the JavaFX Application Thread, since it reads the editor content.
     * If the file was modified externally since it was opened (or last saved), the save is
     * aborted with an {@link IOException} to avoid overwriting those changes.
     *
     * @throws IOException if a write conflict is detected or writing the content fails
     */
    @Override
    public void save() throws IOException {
        buffer.save();
    }

    /** Binds the line-number gutter to the shared {@link EditorSettings#showLineNumbers()} setting. */
    private void bindLineNumbers() {
        editorSettings = Lookup.getDefault().lookup(EditorSettings.class);
        refreshLineDecorator();
        if (editorSettings != null) {
            lineNumbersListener = (_, _, _) -> refreshLineDecorator();
            editorSettings.showLineNumbers().addListener(new WeakChangeListener<>(lineNumbersListener));
        }
    }

    /** Fires a style change over the whole document so every paragraph is built again. */
    private void refreshStyles() {
        CodeTextModel model = buffer.model;
        if (model.size() > 0) {
            model.fireStyleChangeEvent(TextPos.ZERO, model.getDocumentEnd());
        }
    }

    /** Refreshes the line-number gutter for the current setting, on the side this view has it. */
    private void refreshLineDecorator() {
        lineDecorator.setShowLineNumbers(editorSettings == null || editorSettings.showLineNumbers().get());
        boolean right = gutterPosition.get() == HPos.RIGHT;
        codeArea.setLeftDecorator(null);
        codeArea.setRightDecorator(null);
        if (right) {
            codeArea.setRightDecorator(lineDecorator);
        } else {
            codeArea.setLeftDecorator(lineDecorator);
        }
    }

    /** Places the caret back at (or as close as possible to) its position before an external reload. */
    void restoreCaretAfterReload(TextPos caret) {
        if (caret == null) {
            codeArea.select(TextPos.ZERO);
            return;
        }
        int paragraph = Math.clamp(caret.index(), 0, Math.max(0, codeArea.getParagraphCount() - 1));
        TextPos end = codeArea.getParagraphEnd(paragraph);
        int column = Math.clamp(caret.offset(), 0, end != null ? end.offset() : 0);
        codeArea.select(TextPos.ofLeading(paragraph, column));
    }

}
