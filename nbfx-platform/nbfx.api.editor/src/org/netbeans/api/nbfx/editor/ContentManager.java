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
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;
import org.openide.filesystems.FileObject;

public interface ContentManager {

    /**
     * Opens {@code file} in an editor tab: if a tab for it already exists (in any pane), selects it;
     * otherwise creates a new document (via {@link EditorService}) and adds a tab to the main pane.
     *
     * @param file    the file to open
     * @param graphic optional tab graphic (icon); when {@code null} the icon registered for the file
     *                by a {@link FileIconProvider} is used, if any
     */
    void openFile(FileObject file, Node graphic);

    /**
     * Opens {@code file} as {@link #openFile(FileObject, Node)} does (with the registered icon),
     * then {@linkplain EditorDocument#selectRange selects} the range {@code [start, end)} of its
     * content in the shown document and focuses it - the way a usage or a search result is shown.
     *
     * @param file  the file to open
     * @param start the offset of the first character to select
     * @param end   the offset after the last character to select
     */
    void openFile(FileObject file, int start, int end);

    /**
     * Opens {@code file} in an editor tab, as {@link #openFile(FileObject, Node)} does, showing
     * the element of {@code elementId} of that tab - its History, say - and not its Source: one
     * of the {@linkplain org.netbeans.spi.nbfx.multiview.MultiViewElement elements} registered
     * for the type of the file. A tab that is open already is brought to the front with that
     * element. Nothing is opened, and no tab is touched, where the tab of the file has no such
     * element: none is registered for its type, the tab was opened before it was, the element
     * cannot be created, or this editor area shows no elements. Who asks then shows what it has
     * another way. Must be called on the JavaFX Application Thread. The default does nothing and
     * returns {@code false}.
     *
     * @param file the file to open
     * @param elementId the {@linkplain org.netbeans.spi.nbfx.multiview.MultiViewDescription#getId()
     *        id} of the element to show
     * @return whether the tab of the file shows that element, or is on its way to
     * @since 1.8
     */
    default boolean openElement(FileObject file, String elementId) {
        return false;
    }

    /**
     * Opens {@code document} in a tab of the editor area, or brings its tab to the front when it
     * is open already. For documents that are not the editor of a file - a diff - which
     * {@link #openFile(FileObject, Node)} cannot make: such a document has no
     * {@link EditorDocument#getFileObject() file}, is not found by the file-based methods here, and
     * is reopened with the session only if it says how ({@link EditorDocument#getSavedState()}).
     * Must be called on the JavaFX Application Thread. The default does nothing. <strong>An
     * editor area that overrides this method overrides {@link #opensDocuments()} too</strong>,
     * to answer {@code true}: who has a document to open asks that first, and opens none where
     * the answer is {@code false}.
     *
     * @param document the document to show
     * @param graphic the icon of its tab, or {@code null} for none
     * @since 1.4
     */
    default void openDocument(EditorDocument document, Node graphic) {
    }

    /**
     * Whether {@link #openDocument(EditorDocument, Node)} shows what it is given. A caller that
     * makes a document to hand over - one that reads, or listens, or keeps it to bring it to the
     * front the next time - asks first, and makes none for an editor area that would leave it
     * unshown and never close it. {@code false} by default, as the default
     * {@code openDocument} does nothing; an editor area that overrides the one overrides this.
     * One that does not is taken for one that shows no document: the History and the diff of
     * the IDE are then not opened in it.
     *
     * @return whether a document handed to {@code openDocument} gets a tab
     * @since 1.6
     */
    default boolean opensDocuments() {
        return false;
    }

    /**
     * Closes every open editor tab across all windows (main and detached), unregistering their
     * documents.
     */
    void closeAll();

    /** The documents currently open in the main pane, in tab order. */
    List<EditorDocument> getMainPaneDocuments();

    /**
     * The main pane's active (selected) document as an observable value, for driving the main
     * window's toolbar/menu enablement from its own selected editor (independent of focus).
     */
    ObservableValue<EditorDocument> mainPaneActiveDocument();

    /** The file of the selected tab in the main pane, or {@code null} if none. */
    FileObject getActiveFile();

    /** Selects the main-pane tab showing {@code file}, if present. */
    void selectFile(FileObject file);

    /** Requests focus on the main pane's selected editor (so its caret blinks), if any. */
    void focusActiveEditor();

    /** Closes every tab showing {@code file} (its document and any clones), in any pane, if present. */
    void closeFile(FileObject file);

    /**
     * Closes the tab of {@code document} in any pane (main or detached), if present. Unlike
     * {@link #closeFile}, which closes every tab of a file, this only closes the one tab of the given
     * document, leaving any {@linkplain EditorDocument#cloneDocument() clones} of it open.
     */
    void closeDocument(EditorDocument document);

    /**
     * Opens a {@linkplain EditorDocument#cloneDocument() clone} of {@code document} in a new tab next
     * to it, in the same pane, and selects it. Does nothing if the document cannot be cloned.
     *
     * @return the clone, or {@code null} if none was opened
     */
    EditorDocument cloneDocument(EditorDocument document);

    /**
     * Deletes {@code file} from disk, closing its open editor tab (in any pane) if present.
     *
     * @throws java.io.IOException if the file cannot be deleted
     */
    void deleteFile(FileObject file) throws java.io.IOException;

    /**
     * Deletes {@code folder} and all of its contents recursively, closing the editor tabs of any
     * open files being removed.
     *
     * @throws java.io.IOException if the folder cannot be deleted
     */
    void deleteFolder(FileObject folder) throws java.io.IOException;

    /** The document showing {@code file} in any pane (main or detached), or {@code null} if none. */
    EditorDocument documentForFile(FileObject file);

}
