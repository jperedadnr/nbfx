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
package org.netbeans.modules.nbfx.platform.shell;

import org.netbeans.modules.nbfx.platform.shell.NbfxTabPane;

import org.netbeans.api.nbfx.editor.EditorDocument;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tab;
import javafx.util.Subscription;

/**
 * Splits an editor tab in two, as NetBeans' <em>Split Document</em>: the tab's content becomes a
 * {@link SplitPane} holding the document's editor and a {@linkplain EditorDocument#cloneDocument()
 * clone} of it, so two places of the same file are edited at once. The clone is the tab's private
 * business - it is not an open document of its own (not registered with the editor context, not
 * closable) and is disposed of with the split or the tab - but it becomes the active
 * document while it has the focus, so the caret status, Undo, Save and friends follow the half the
 * user is typing in. Vertically stacks the editors, Horizontally puts them side by side, as in NetBeans.
 */
public final class EditorSplit {

    private static final String SPLIT_KEY = "nbfx.editor.split";

    /** The split of a tab: its pane, the clone in its second half, and the focus subscriptions. */
    private record State(SplitPane pane, EditorDocument second, Subscription subscription) {}

    private EditorSplit() {}

    /** Whether {@code tab} is currently split. */
    public static boolean isSplit(Tab tab) {
        return tab != null && tab.getProperties().get(SPLIT_KEY) != null;
    }

    /** Whether {@code tab} holds a document that can be split: one that can be cloned. */
    public static boolean canSplit(Tab tab) {
        return canClone(NbfxTabPane.documentOf(tab));
    }

    /**
     * Whether {@code document} can be shown twice - cloned, or split - which the editor of a file
     * can and a document that is the editor of no file - a diff - cannot: what it would share
     * with its clone is the text of a file.
     */
    public static boolean canClone(EditorDocument document) {
        return document != null && document.getFileObject() != null;
    }

    /**
     * Splits {@code tab} with the given orientation, or re-orients an existing split. Does nothing for
     * a tab without a document, or whose document cannot be cloned.
     */
    public static void split(Tab tab, Orientation orientation) {
        EditorDocument document = NbfxTabPane.documentOf(tab);
        if (document == null) {
            return;
        }
        State state = stateOf(tab);
        if (state != null) {
            state.pane().setOrientation(orientation);
            return;
        }
        EditorDocument clone = document.cloneDocument();
        if (clone == null) {
            return;
        }
        Node first = document.getNode();
        Node second = clone.getNode();
        SplitPane pane = new SplitPane(first, second);
        pane.getStyleClass().add("nbfx-editor-split-pane");
        pane.setOrientation(orientation);
        if (!present(tab, pane)) {
            // A tab whose Source is another's has no place for the two: not split.
            pane.getItems().clear();
            clone.dispose();
            return;
        }
        Subscription subscription = first.focusWithinProperty().subscribe(focused -> {
            if (focused) {
                NbfxTabPane.setActiveDocument(document);
            }
        }).and(second.focusWithinProperty().subscribe(focused -> {
            if (focused) {
                NbfxTabPane.setActiveDocument(clone);
            }
        }));
        tab.getProperties().put(SPLIT_KEY, new State(pane, clone, subscription));
        clone.restoreView(document.getTopParagraph(), document.getCaretParagraph(), document.getCaretColumn());
        // A tab that shows another of its elements shows its Source: what was asked for is seen.
        MultiViewTab elements = MultiViewTab.of(tab);
        if (elements != null) {
            elements.selectSource();
        }
    }

    /**
     * Shows {@code node} as the editor of {@code tab}'s document: as the content of the tab, or
     * in the Source of a tab that has several elements ({@link MultiViewTab}).
     *
     * @return whether it is shown there
     */
    private static boolean present(Tab tab, Node node) {
        MultiViewTab elements = MultiViewTab.of(tab);
        if (elements != null) {
            return elements.presentSource(node);
        }
        tab.setContent(node);
        return true;
    }

    /** Removes the split of {@code tab}, keeping the document's own editor as the tab content. */
    public static void clear(Tab tab) {
        State state = stateOf(tab);
        EditorDocument document = NbfxTabPane.documentOf(tab);
        if (state == null || document == null) {
            return;
        }
        boolean cloneHadFocus = state.second().getNode().isFocusWithin();
        release(tab, state);
        present(tab, document.getNode());
        if (cloneHadFocus) {
            NbfxTabPane.setActiveDocument(document);
            document.requestFocus();
        }
    }

    /** The orientation of {@code tab}'s split, or {@code null} if it is not split. */
    public static Orientation orientationOf(Tab tab) {
        State state = stateOf(tab);
        return state == null ? null : state.pane().getOrientation();
    }

    /** The clone in the second half of {@code tab}'s split, or {@code null} if it is not split. */
    public static EditorDocument secondOf(Tab tab) {
        State state = stateOf(tab);
        return state == null ? null : state.second();
    }

    /** Disposes of the split of {@code tab}, if any, when the tab is closed for good. */
    static void dispose(Tab tab) {
        State state = stateOf(tab);
        if (state != null) {
            release(tab, state);
        }
    }

    /**
     * The document of {@code tab} that has (or last had) the focus: the clone while the second half
     * is focused, else the tab's own document; {@code null} for a tab without a document.
     */
    static EditorDocument focusedDocumentOf(Tab tab) {
        EditorDocument document = NbfxTabPane.documentOf(tab);
        State state = stateOf(tab);
        if (document != null && state != null && state.second().getNode().isFocusWithin()) {
            return state.second();
        }
        return document;
    }

    private static void release(Tab tab, State state) {
        tab.getProperties().remove(SPLIT_KEY);
        state.subscription().unsubscribe();
        state.pane().getItems().clear();
        state.second().dispose();
    }

    private static State stateOf(Tab tab) {
        return tab == null ? null : (State) tab.getProperties().get(SPLIT_KEY);
    }
}
