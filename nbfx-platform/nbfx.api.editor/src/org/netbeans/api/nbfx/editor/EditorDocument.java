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
package org.netbeans.api.nbfx.editor;

import java.util.List;
import java.io.IOException;

import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.ReadOnlyDoubleWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleLongProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.value.ObservableValue;
import javafx.geometry.HPos;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import org.openide.filesystems.FileObject;
import org.openide.util.Lookup;
import org.openide.util.lookup.Lookups;

/**
 * A savable, dirty-aware view of a single open editor.
 * <p>
 * An {@code EditorDocument} wraps the editor UI ({@link #getNode()}) together with the
 * {@link FileObject} it edits, tracks whether it has unsaved changes
 * ({@link #modifiedProperty()}), and can persist those changes back to the file
 * ({@link #save()}).
 * <p>
 * A document is a {@link Lookup.Provider}: while its editor is active its
 * {@link #getLookup() lookup} is the global action context, mirroring the editor
 * {@code TopComponent}'s lookup. It carries the document and its file.
 */
public interface EditorDocument extends Lookup.Provider {

    /** What {@link #topParagraphProperty()} is for a document that tells no top line: always zero. */
    /** What {@link #textFocusedProperty()} has by default: always {@code true}. */
    ReadOnlyBooleanProperty TEXT_FOCUSED = new ReadOnlyBooleanWrapper(true).getReadOnlyProperty();

    ObservableValue<Number> NO_TOP_PARAGRAPH = new ReadOnlyDoubleWrapper(0).getReadOnlyProperty();


    /**
     * The lookup of this editor, published as the global action context while its tab is active:
     * the document itself and the {@link FileObject} it edits, so consumers can read either.
     *
     * @return the editor's lookup
     */
    @Override
    default Lookup getLookup() {
        FileObject file = getFileObject();
        return file == null ? Lookups.fixed(this) : Lookups.fixed(this, file);
    }

    /**
     * Returns the file this document edits. A document that is the editor of no file - a diff,
     * shown with {@link ContentManager#openDocument} - has none: whoever takes a document from the
     * open ones, and not from a file, must expect {@code null}.
     *
     * @return the backing {@link FileObject}, or {@code null} for a document that is the editor
     *         of no file
     */
    FileObject getFileObject();

    /**
     * Returns the root node of the editor UI, suitable for adding to a scene graph.
     *
     * @return the editor's root node
     */
    Node getNode();

    /**
     * Returns a short, human-readable title for this document (typically the file name).
     *
     * @return the document title
     */
    String getTitle();

    /**
     * Indicates whether the document has unsaved changes.
     *
     * @return {@code true} if there are edits that have not yet been persisted
     */
    boolean isModified();

    /**
     * The observable modified (dirty) state of this document. UI can bind to this property
     * to reflect the dirty state (for example, marking a tab).
     *
     * @return the read-only modified property
     */
    ReadOnlyBooleanProperty modifiedProperty();

    /**
     * Persists the current editor content back to the {@link FileObject} and clears the
     * modified flag.
     * <p>
     * Implementations must never fail silently: any write conflict or I/O failure is
     * reported by throwing an {@link IOException}.
     *
     * @throws IOException if the file was modified externally since it was opened, or if
     *                     writing the content fails
     */
    void save() throws IOException;

    /**
     * Undoes the most recent edit, if any..
     */
    void undo();

    /**
     * Redoes the most recently undone edit, if any.
     */
    void redo();

    /**
     * Copies the current selection to the system clipboard.
     */
    void copy();

    /**
     * Cuts the current selection to the system clipboard.
     */
    void cut();

    /**
     * Pastes the system clipboard content at the caret.
     */
    void paste();

    /**
     * Observable state indicating whether an {@link #undo()} is currently possible. UI can bind
     * to this property to enable or disable an Undo action.
     *
     * @return the read-only can-undo property
     */
    ReadOnlyBooleanProperty canUndoProperty();

    /**
     * Observable state indicating whether a {@link #redo()} is currently possible. UI can bind
     * to this property to enable or disable a Redo action.
     *
     * @return the read-only can-redo property
     */
    ReadOnlyBooleanProperty canRedoProperty();

    /**
     * Observable state indicating whether the document currently has a non-empty selection
     * (so that Copy / Cut apply). UI can bind to this property.
     *
     * @return the read-only has-selection property
     */
    ReadOnlyBooleanProperty hasSelectionProperty();

    /**
     * The selected text with {@code '\n'} line breaks, or the empty string when nothing is selected
     * (Find in Projects seeds its Containing Text with it). The default implementation returns the
     * empty string.
     */
    default String getSelectedText() {
        return "";
    }

    /**
     * Observable state indicating whether the document currently accepts edits (so that Paste
     * applies). UI can bind to this property.
     *
     * @return the read-only editable property
     */
    ReadOnlyBooleanProperty editableProperty();

    /**
     * Whether the text of this document has the keyboard focus: what is typed goes to it. A
     * command whose keys mean something else in another part of the window - Enter with Shift
     * in a field, Control+E in a terminal - follows it, and is there only while the text is
     * typed in. The default implementation returns a property that is always {@code true}.
     *
     * @return the read-only property
     * @since 1.21
     */
    default ReadOnlyBooleanProperty textFocusedProperty() {
        return TEXT_FOCUSED;
    }

    /**
     * Whether what is not saved in this document can be saved by now: what who closes it asks
     * before offering to. By default what {@link #editableProperty()} has - a text that takes
     * no edits, locked after it was changed on disk under them, cannot be written. A document
     * that is changed otherwise than by typing in it - by choices made in it - says for itself.
     *
     * @return whether {@link #save()} can be asked for
     * @since 1.16
     */
    default boolean isSaveable() {
        return editableProperty().get();
    }

    /**
     * The live caret position and selection size of this document, so the UI (typically the status
     * bar) can follow the caret as it moves. The value is {@code null} when there is no caret.
     *
     * @return the read-only caret-info property
     */
    ObservableValue<CaretInfo> caretInfoProperty();

    /**
     * An observable counter that grows with every change to the content - an edit, an undo, a reload
     * of the file from disk - so views that analyse the text outside the editor (the Navigator) know
     * when to {@linkplain OpenSources#textOf read} it again. The value itself carries no meaning;
     * the default implementation never changes.
     *
     * @return the read-only text-version property
     */
    default ObservableValue<Number> textVersionProperty() {
        return new SimpleLongProperty(0);
    }

    /**
     * The marks of the text - its errors and warnings, the matches of its search, the occurrences
     * of the identifier at the caret - all at once, and observable. They are of the text, not of
     * the view: the views of the same file give the same. The default implementation returns
     * {@link EditorMarks#none()}, for documents that are not code editors.
     *
     * @return the marks of the document, the same for its life
     * @since 1.10
     */
    default EditorMarks getMarks() {
        return EditorMarks.none();
    }

    /**
     * The side of the text this view has its gutter on - the line numbers, the marks of errors and
     * the annotations: {@link HPos#LEFT}, as editors have it, or {@link HPos#RIGHT}, as the left
     * one of two texts side by side may, to have it next to the other. Any other value is as
     * {@code LEFT}. It is of this view alone: a {@linkplain #cloneDocument() clone} starts on the
     * left. The default implementation returns a property that nothing follows.
     *
     * @return the writable gutter-position property
     * @since 1.3
     */
    default ObjectProperty<HPos> gutterPositionProperty() {
        return new SimpleObjectProperty<>(this, "gutterPosition", HPos.LEFT);
    }

    /**
     * Whether this view may show the breadcrumbs bar: {@code true}, as it starts, leaves it to the
     * {@linkplain EditorSettings#showBreadcrumbs() setting} of every editor; {@code false} hides it
     * in this view whatever the setting is, for a view that is part of something else - a diff, a
     * preview - and has no room or use for it. It is of this view alone: a
     * {@linkplain #cloneDocument() clone} starts with {@code true}. The default implementation
     * returns a property that nothing follows.
     *
     * @return the writable show-breadcrumbs property
     * @since 1.3
     */
    default BooleanProperty showBreadcrumbsProperty() {
        return new SimpleBooleanProperty(this, "showBreadcrumbs", true);
    }

    /**
     * Whether this view shows the strip of marks at its right edge - a mark for each error,
     * warning, search match and occurrence among the {@linkplain #getMarks() marks} of the text,
     * placed by where it is in the whole of it: {@code true}, as it starts, or {@code false} for
     * a view that is part of something that shows the whole text its own way, as the two of a
     * diff. A preview has no strip whatever this is. It is of this view alone: a
     * {@linkplain #cloneDocument() clone} starts with {@code true}. The default implementation
     * returns a property that nothing follows.
     *
     * @return the writable show-error-stripe property
     * @since 1.11
     */
    default BooleanProperty showErrorStripeProperty() {
        return new SimpleBooleanProperty(this, "showErrorStripe", true);
    }

    /**
     * The observable line separator of this document's file ({@code "\n"}, {@code "\r"} or
     * {@code "\r\n"}), so the UI (typically the status bar) can name it and follow it when the
     * user {@linkplain #setLineSeparator(String) changes} it. The value is {@code null} when
     * unknown.
     *
     * @return the read-only line-separator property
     */
    ObservableValue<String> lineSeparatorProperty();

    /**
     * Changes the line separator this document uses when its content is read or
     * {@linkplain #save() saved}, marking the document as modified when it differs from the saved
     * one.
     *
     * @param separator the new line separator: {@code "\n"}, {@code "\r"} or {@code "\r\n"}
     */
    void setLineSeparator(String separator);

    /**
     * The paragraph (zero-based line) index of the caret, used to persist and restore the
     * editing position.
     *
     * @return the caret's paragraph index
     */
    default int getCaretParagraph() {
        return 0;
    }

    /**
     * The column (character offset within the paragraph) of the caret, used to persist and
     * restore the editing position.
     *
     * @return the caret's column offset
     */
    default int getCaretColumn() {
        return 0;
    }

    /**
     * The paragraph (zero-based line) index currently shown at the top of the viewport, used to
     * persist and restore the scroll position.
     *
     * @return the first visible paragraph index
     */
    default int getTopParagraph() {
        return 0;
    }

    /**
     * What opens this document again in a later session, when it is the editor of no file - one
     * with a file is opened again from it. {@code null}, the default, for a document that is not
     * restored.
     *
     * @return who can open it again and what of, or {@code null}
     * @since 1.5
     */
    default SavedDocument getSavedState() {
        return null;
    }

    /**
     * Restores the editor's scroll and caret state: scrolls so {@code topParagraph} is at the top of
     * the viewport and places the caret at {@code caretParagraph}/{@code caretColumn}.
     *
     * @param topParagraph   the paragraph to show at the top of the viewport
     * @param caretParagraph the zero-based paragraph (line) index of the caret
     * @param caretColumn    the character offset within the caret's paragraph
     */
    default void restoreView(int topParagraph, int caretParagraph, int caretColumn) {
    }

    /**
     * The caret position as a character offset from the start of the content, counting one
     * character per line break whatever the file's line separator - the offsets the NetBeans
     * source model ({@code TreePathHandle}, {@code PositionBounds}) works with.
     *
     * @return the caret offset, or {@code 0} when there is no caret
     */
    default int getCaretOffset() {
        return 0;
    }

    /**
     * The point right under the caret, in screen coordinates, where a popup about the element at
     * the caret is anchored; {@code null} when the editor is not showing or cannot tell. The
     * default implementation returns {@code null}.
     *
     * @return the caret's screen position, or {@code null}
     */
    default Point2D getCaretScreenPosition() {
        return null;
    }

    /**
     * Selects the range {@code [start, end)} of the content, in the offsets of
     * {@link #getCaretOffset()}, placing the caret at {@code end} and scrolling it into view. Used
     * to show a usage or a search result. Out-of-range offsets are clamped to the content; the
     * default implementation does nothing.
     *
     * @param start the offset of the first selected character
     * @param end   the offset after the last selected character (equal to {@code start} to just
     *              move the caret)
     */
    default void selectRange(int start, int end) {
    }

    /**
     * Replaces the text in {@code [start, end)} (offsets in the document's {@code '\n'}-counted
     * text) with {@code text} as one undoable edit, marking the document modified: how Replace in
     * Projects edits a file that is open in an editor, so its buffer and its Undo history see the
     * change. The default implementation does nothing and returns {@code false}.
     *
     * @return whether the edit was applied ({@code false} for a read-only document)
     */
    default boolean replaceRange(int start, int end, String text) {
        return false;
    }

    /**
     * Brings the range {@code [start, end)} into view - in the middle of the viewport when possible -
     * and marks its line, without moving the caret or the selection: what a preview does when a
     * result is picked. The mark stays until the next call or the document is disposed. The default
     * implementation selects the range instead.
     */
    default void revealRange(int start, int end) {
        selectRange(start, end);
    }

    /**
     * Requests keyboard focus for the editor so the caret is shown. The default implementation does
     * nothing.
     */
    default void requestFocus() {
    }

    /**
     * Shows the editor's Find bar (Edit ▸ Find...), seeded with the selection when it lies within
     * one line, and focuses its field; a bar already shown is re-focused. The default
     * implementation does nothing.
     */
    default void showFind() {
    }

    /**
     * Shows the Find bar with the Replace row under it (Edit ▸ Replace..., Shortcut+R), seeded
     * and focused like {@link #showFind()}; a read-only document just shows Find. The default
     * implementation does nothing.
     */
    default void showReplace() {
    }

    /**
     * Moves the selection to the next match of the current search query (Edit ▸ Find Next, F3),
     * opening the Find bar when there is no query yet. The default implementation does nothing.
     */
    default void findNext() {
    }

    /**
     * Moves the selection to the previous match of the current search query (Edit ▸ Find Previous,
     * Shift+F3), opening the Find bar when there is no query yet. The default implementation does
     * nothing.
     */
    default void findPrevious() {
    }

    /**
     * Searches for the selection - or the identifier at the caret - and moves to its next
     * occurrence, without opening the Find bar (Edit ▸ Find Selection). The default implementation
     * does nothing.
     */
    default void findSelection() {
    }

    /**
     * Whether the matches of the search are highlighted in the text (Edit ▸ Toggle Highlight
     * Search): set, it turns the highlight on or off, for this editor and those that share the
     * setting. An editor that has a search gives the same property each time. The default
     * implementation highlights nothing, and gives a new property each time it is asked: keep
     * the one that is bound to.
     *
     * @since 1.9
     */
    default BooleanProperty searchHighlightProperty() {
        return new SimpleBooleanProperty(this, "searchHighlight", false);
    }

    /**
     * Does {@code edit} at the caret or on the selection, as one edit to undo: what has no
     * effect where the caret is - the first line moved up, the letters swapped at the end of a
     * line - does nothing, as does any but {@link TextEdit#SELECT_IDENTIFIER} in a text that
     * takes no edits. The default implementation does nothing.
     *
     * @param edit what to do
     * @since 1.21
     */
    default void edit(TextEdit edit) {
    }

    /**
     * Moves the lines of the selection - or the line of the caret - one indentation step to the
     * left (Source ▸ Shift Left), as one edit. The default implementation does nothing.
     *
     * @since 1.9
     */
    default void shiftLeft() {
    }

    /**
     * Moves the lines of the selection - or the line of the caret - one indentation step to the
     * right (Source ▸ Shift Right), as one edit. The default implementation does nothing.
     *
     * @since 1.9
     */
    default void shiftRight() {
    }

    /**
     * Whether the language of the document has a comment to put its lines in: what
     * {@link #comment()} and {@link #uncomment()} need. {@code false} by default.
     *
     * @since 1.9
     */
    default boolean canComment() {
        return false;
    }

    /**
     * Makes comments of the lines of the selection - or of the line of the caret - as one edit
     * (Source ▸ Comment). Nothing for a document that {@linkplain #canComment() has no comment}.
     * The default implementation does nothing.
     *
     * @since 1.9
     */
    default void comment() {
    }

    /**
     * Takes the comment off the lines of the selection - or the line of the caret - that are
     * one, as one edit (Source ▸ Uncomment). The default implementation does nothing.
     *
     * @since 1.9
     */
    default void uncomment() {
    }

    /**
     * Marks blocks of whole lines with {@code bands}, replacing those set before; an empty list
     * removes them. The bands belong to this view of the document, follow its scrolling and its
     * text as it is edited, and are styled by their style classes, as descendants of
     * {@link #getNode()} with style class {@code line-band}: one region for each band, in the order
     * given, the children of a node with style class {@code line-bands}. A region is placed over
     * all the lines of its band that the text has, those out of view too - above or below what is
     * shown, of which only the part over the text area is drawn - so that a view that draws beside
     * the editor can follow the regions to where the lines are. Must be called on the JavaFX
     * Application Thread. The default does nothing.
     *
     * @param bands the bands to show
     * @since 1.4
     */
    default void setLineBands(List<LineBand> bands) {
    }

    /**
     * Says {@code notes} of their lines in the gutter, each beside the number of its line, in the
     * place of those set before; an empty list takes the column away. The notes belong to this
     * view of the document, and follow their lines as the text is edited: a line that is typed
     * above them moves them down. They are shown with the line numbers or without, and beside
     * the glyph of a line that has one. Each is a descendant of {@link #getNode()} with style
     * class {@code line-note}; one that has something to do when clicked is a button to a screen
     * reader, named by its line and its text. Must be called on the JavaFX Application Thread.
     * The default does nothing.
     *
     * @param notes the notes to show, one for a line at most: of two, the first is shown
     * @since 1.15
     */
    default void setLineNotes(List<LineNote> notes) {
    }

    /**
     * The place in the text at the top of what this view shows, kept up to date while it scrolls,
     * for views that keep several editors in step: the line there, counted from zero, plus the
     * fraction of that line that is scrolled off above - 12.5 when half of the thirteenth line is
     * out of sight. It is the same observable every time it is asked for, read and changed on the
     * JavaFX Application Thread. The default is one value that is always zero.
     *
     * @return the observable top position, never {@code null}
     * @since 1.4
     */
    default ObservableValue<Number> topParagraphProperty() {
        return NO_TOP_PARAGRAPH;
    }

    /**
     * Scrolls so that {@code position} is at the top, as far as the text allows, without moving
     * the caret: the line of its whole part, counted from zero, with the fraction of it that its
     * fractional part says scrolled off; see {@link #topParagraphProperty()}. A text that is all
     * in view stays where it is. Must be called on the JavaFX Application Thread. The default
     * does nothing.
     *
     * @param position the place in the text to bring to the top
     * @since 1.4
     */
    default void scrollToParagraph(double position) {
    }

    /**
     * Releases resources held by this document (for example file listeners) when its editor tab is
     * closed. The document is not usable afterwards. The default implementation does nothing.
     */
    default void dispose() {
    }

    /**
     * Creates another document showing the same content as this one - the NetBeans <em>Clone
     * Document</em>: both share the text, undo history, dirty state and saving, while each keeps its
     * own caret, selection and scroll position. Neither is the <em>original</em>: closing one leaves
     * the other fully functional, and the shared content is only released with the last of them.
     * The default implementation returns {@code null}: the document cannot be cloned.
     *
     * @return the clone, or {@code null} if this document does not support cloning
     */
    default EditorDocument cloneDocument() {
        return null;
    }

    /**
     * Whether {@code other} shows the same content as this document, i.e. is this document or one
     * of its {@link #cloneDocument() clones}. The default implementation only recognises the
     * document itself.
     */
    default boolean sharesContentWith(EditorDocument other) {
        return this == other;
    }

}
