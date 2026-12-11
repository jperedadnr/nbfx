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
package org.netbeans.modules.nbfx.editor.actions;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import org.junit.Test;
import org.netbeans.api.nbfx.actions.ActionIds;
import org.netbeans.api.nbfx.actions.Command;
import org.netbeans.api.nbfx.editor.EditorContext;
import org.netbeans.api.nbfx.editor.EditorDocument;
import org.netbeans.junit.MockServices;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * What the tool bar of the Source does with the mouse is done with the keyboard: each of its
 * line edits and the highlight of the search is a command of the active document, with a
 * shortcut where it has one, enabled as its button is.
 */
public class LineCommandsTest {

    /** What a document was asked to do, with what the test sets of it. */
    private static final class Probe {
        final List<String> did = new ArrayList<>();
        final ReadOnlyBooleanWrapper editable = new ReadOnlyBooleanWrapper(true);
        final BooleanProperty highlight = new SimpleBooleanProperty(true);
        boolean comments = true;

        final EditorDocument document = (EditorDocument) Proxy.newProxyInstance(
                EditorDocument.class.getClassLoader(), new Class<?>[] {EditorDocument.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "editableProperty" -> editable.getReadOnlyProperty();
                    case "searchHighlightProperty" -> highlight;
                    case "canComment" -> comments;
                    case "shiftLeft", "shiftRight", "comment", "uncomment" -> {
                        did.add(method.getName());
                        yield null;
                    }
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == arguments[0];
                    case "toString" -> "probe";
                    default -> throw new AssertionError("not expected: " + method.getName());
                });
    }

    @Test
    public void theLinesAreShiftedAndCommentedByCommandsOfTheActiveDocument() {
        Probe probe = new Probe();
        SimpleObjectProperty<EditorDocument> active = new SimpleObjectProperty<>(probe.document);
        Command left = new ShiftLineLeftCommand(active);
        Command right = new ShiftLineRightCommand(active);
        Command comment = new CommentLinesCommand(active);
        Command uncomment = new UncommentLinesCommand(active);

        assertEquals(List.of(ActionIds.SHIFT_LINE_LEFT, ActionIds.SHIFT_LINE_RIGHT, ActionIds.COMMENT_LINES,
                ActionIds.UNCOMMENT_LINES), List.of(left.getId(), right.getId(), comment.getId(), uncomment.getId()));
        assertEquals(List.of("Shift Line Left", "Shift Line Right", "Comment", "Uncomment"),
                List.of(left.getText(), right.getText(), comment.getText(), uncomment.getText()));
        // Each with a shortcut: none is reached with the mouse only.
        assertEquals(new KeyCodeCombination(KeyCode.OPEN_BRACKET, KeyCombination.SHORTCUT_DOWN), left.getAccelerator());
        assertEquals(new KeyCodeCombination(KeyCode.CLOSE_BRACKET, KeyCombination.SHORTCUT_DOWN),
                right.getAccelerator());
        assertEquals(new KeyCodeCombination(KeyCode.C, KeyCombination.SHORTCUT_DOWN, KeyCombination.SHIFT_DOWN),
                comment.getAccelerator());
        assertEquals(new KeyCodeCombination(KeyCode.U, KeyCombination.SHORTCUT_DOWN, KeyCombination.SHIFT_DOWN),
                uncomment.getAccelerator());

        for (Command command : List.of(left, right, comment, uncomment)) {
            assertFalse(command.getText(), command.disabledProperty().get());
            command.run();
        }
        assertEquals(List.of("shiftLeft", "shiftRight", "comment", "uncomment"), probe.did);

        // A text that takes no edits: none of them, and none does anything when run all the same.
        probe.editable.set(false);
        for (Command command : List.of(left, right, comment, uncomment)) {
            assertTrue(command.getText(), command.disabledProperty().get());
            command.run();
        }
        assertEquals(4, probe.did.size());

        // No document: none of them.
        probe.editable.set(true);
        active.set(null);
        for (Command command : List.of(left, right, comment, uncomment)) {
            assertTrue(command.getText(), command.disabledProperty().get());
            command.run();
        }
        assertEquals(4, probe.did.size());
    }

    @Test
    public void aLanguageWithNoCommentIsShiftedAndNotCommented() {
        Probe probe = new Probe();
        probe.comments = false;
        SimpleObjectProperty<EditorDocument> active = new SimpleObjectProperty<>(probe.document);
        Command right = new ShiftLineRightCommand(active);
        Command comment = new CommentLinesCommand(active);
        Command uncomment = new UncommentLinesCommand(active);

        assertFalse(right.disabledProperty().get());
        assertTrue(comment.disabledProperty().get());
        assertTrue(uncomment.disabledProperty().get());
        comment.run();
        uncomment.run();
        assertEquals(List.of(), probe.did);

        // Another document becomes the active one, of a language that has a comment.
        Probe other = new Probe();
        active.set(other.document);
        assertFalse(comment.disabledProperty().get());
        comment.run();
        assertEquals(List.of("comment"), other.did);
    }

    @Test
    public void theHighlightOfTheSearchIsToggledFromTheMenu() {
        Probe probe = new Probe();
        SimpleObjectProperty<EditorDocument> active = new SimpleObjectProperty<>(probe.document);
        Command toggle = new ToggleSearchHighlightCommand(active);

        assertEquals(ActionIds.TOGGLE_SEARCH_HIGHLIGHT, toggle.getId());
        assertEquals("Toggle Highlight Search", toggle.getText());
        assertNull("from the menu, with no shortcut of its own", toggle.getAccelerator());
        assertFalse(toggle.disabledProperty().get());

        toggle.run();
        assertFalse(probe.highlight.get());
        toggle.run();
        assertTrue(probe.highlight.get());
    }

    /** The context the provider asks for; a window of its own has its active document. */
    public static final class Context implements EditorContext {
        private final ReadOnlyObjectWrapper<EditorDocument> active = new ReadOnlyObjectWrapper<>();
        private final ObservableList<EditorDocument> documents = FXCollections.observableArrayList();

        @Override
        public ObservableList<EditorDocument> getDocuments() {
            return documents;
        }

        @Override
        public ReadOnlyObjectProperty<EditorDocument> activeDocumentProperty() {
            return active.getReadOnlyProperty();
        }

        @Override
        public EditorDocument getActiveDocument() {
            return active.get();
        }

        @Override
        public void setActiveDocument(EditorDocument document) {
            active.set(document);
        }

        @Override
        public void register(EditorDocument document) {
            documents.add(document);
        }

        @Override
        public void unregister(EditorDocument document) {
            documents.remove(document);
        }
    }

    @Test
    public void aWindowOfItsOwnHasTheSameCommandsForItsDocument() {
        Probe probe = new Probe();
        SimpleObjectProperty<EditorDocument> active = new SimpleObjectProperty<>(probe.document);
        MockServices.setServices(Context.class);
        EditorCommandsProvider provider = new EditorCommandsProvider();
        for (String id : List.of(ActionIds.SHIFT_LINE_LEFT, ActionIds.SHIFT_LINE_RIGHT, ActionIds.COMMENT_LINES,
                ActionIds.UNCOMMENT_LINES, ActionIds.TOGGLE_SEARCH_HIGHLIGHT)) {
            assertEquals(id, provider.createScoped(id, active).map(Command::getId).orElse(null));
        }
    }
}
