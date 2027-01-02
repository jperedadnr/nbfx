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
import java.util.Arrays;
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
        final ReadOnlyBooleanWrapper focused = new ReadOnlyBooleanWrapper(true);
        final BooleanProperty highlight = new SimpleBooleanProperty(true);
        boolean comments = true;

        final EditorDocument document = (EditorDocument) Proxy.newProxyInstance(
                EditorDocument.class.getClassLoader(), new Class<?>[] {EditorDocument.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "editableProperty" -> editable.getReadOnlyProperty();
                    case "textFocusedProperty" -> focused.getReadOnlyProperty();
                    case "searchHighlightProperty" -> highlight;
                    case "canComment" -> comments;
                    case "shiftLeft", "shiftRight", "comment", "uncomment" -> {
                        did.add(method.getName());
                        yield null;
                    }
                    case "edit" -> {
                        did.add(String.valueOf(arguments[0]));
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
        // Each with a shortcut: none is reached with the mouse only. Those of NetBeans, on the
        // arrows that every keyboard has: not on brackets, which a German or a French one types
        // with AltGr and has no shortcut with.
        assertEquals(EditorKeys.altShift(KeyCode.LEFT), left.getAccelerator());
        assertEquals(EditorKeys.altShift(KeyCode.RIGHT), right.getAccelerator());
        assertEquals(new KeyCodeCombination(KeyCode.LEFT, KeyCombination.SHIFT_DOWN, KeyCombination.ALT_DOWN),
                EditorKeys.altShift(KeyCode.LEFT, false));
        // On macOS Alt+Shift+Left selects by word, and Alt+Shift+H types a letter.
        assertEquals(new KeyCodeCombination(KeyCode.LEFT, KeyCombination.SHIFT_DOWN, KeyCombination.CONTROL_DOWN),
                EditorKeys.altShift(KeyCode.LEFT, true));
        assertEquals(new KeyCodeCombination(KeyCode.H, KeyCombination.SHIFT_DOWN, KeyCombination.CONTROL_DOWN),
                EditorKeys.altShift(KeyCode.H, true));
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
    public void theEditsOfTheTextOfNetBeansAreCommandsWithItsKeys() {
        Probe probe = new Probe();
        SimpleObjectProperty<EditorDocument> active = new SimpleObjectProperty<>(probe.document);
        List<Command> commands = TextEditCommand.all(active, false);

        assertEquals(List.of("Select Identifier", "Move Line Up", "Move Line Down", "Duplicate Line Up",
                "Duplicate Line Down", "Delete Line", "Start New Line", "Split Line", "Transpose Letters",
                "To Uppercase", "To Lowercase", "Switch Case"),
                commands.stream().map(Command::getText).toList());
        assertEquals(12, commands.stream().map(Command::getId).distinct().count());

        // As NetBeans has them. The case is there on keys of two strokes, which the key map
        // does not have, and Ctrl+L clears the Output here: those are left for the user to set.
        assertEquals(Arrays.asList(null, "Shift+Alt+Up", "Shift+Alt+Down", "Shift+Shortcut+Up",
                "Shift+Shortcut+Down", "Shortcut+E", "Shift+Enter", "Shortcut+Enter", "Shortcut+T",
                null, null, null),
                commands.stream().map(Command::getAccelerator)
                        .map(keys -> keys == null ? null : keys.getName()).toList());
        // On macOS Command+Shift with an arrow selects to an end of the text, and Alt+Shift
        // moves by word on the other arrows: as NetBeans has them there.
        List<Command> onMac = TextEditCommand.all(active, true);
        assertEquals(List.of("Shift+Ctrl+Up", "Shift+Ctrl+Down", "Shift+Alt+Up", "Shift+Alt+Down"),
                onMac.subList(1, 5).stream().map(command -> command.getAccelerator().getName()).toList());

        for (Command command : commands) {
            assertFalse(command.getText(), command.disabledProperty().get());
            command.run();
        }
        assertEquals(List.of("SELECT_IDENTIFIER", "MOVE_LINES_UP", "MOVE_LINES_DOWN", "COPY_LINES_UP",
                "COPY_LINES_DOWN", "DELETE_LINE", "START_NEW_LINE", "SPLIT_LINE", "TRANSPOSE_LETTERS",
                "TO_UPPER_CASE", "TO_LOWER_CASE", "SWITCH_CASE"), probe.did);

        // A text that takes no edits: its identifier is still selected, and nothing else.
        probe.did.clear();
        probe.editable.set(false);
        for (Command command : commands) {
            assertEquals(command.getText(), command != commands.get(0), command.disabledProperty().get());
            command.run();
        }
        assertEquals(List.of("SELECT_IDENTIFIER"), probe.did);

        // The focus somewhere else in the window - a terminal, the field of a search -: the
        // keys are of what has it, and none of these is there, for its item to take them.
        probe.did.clear();
        probe.editable.set(true);
        assertFalse(commands.get(5).disabledProperty().get());
        probe.focused.set(false);
        for (Command command : commands) {
            assertTrue(command.getText(), command.disabledProperty().get());
            command.run();
        }
        assertEquals(List.of(), probe.did);
        probe.focused.set(true);
        assertFalse("back in the text", commands.get(5).disabledProperty().get());

        // Of the active document: another one, with the focus elsewhere.
        Probe other = new Probe();
        other.focused.set(false);
        active.set(other.document);
        assertTrue(commands.get(5).disabledProperty().get());
        other.focused.set(true);
        assertFalse(commands.get(5).disabledProperty().get());
        commands.get(5).run();
        assertEquals(List.of("DELETE_LINE"), other.did);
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
    public void theHighlightOfTheSearchIsToggledFromTheMenuAndWithItsKeys() {
        Probe probe = new Probe();
        SimpleObjectProperty<EditorDocument> active = new SimpleObjectProperty<>(probe.document);
        Command toggle = new ToggleSearchHighlightCommand(active);

        assertEquals(ActionIds.TOGGLE_SEARCH_HIGHLIGHT, toggle.getId());
        assertEquals("Toggle Highlight Search", toggle.getText());
        assertEquals("as in NetBeans, where Alt+Shift+H types no letter", EditorKeys.altShift(KeyCode.H),
                toggle.getAccelerator());
        assertFalse(toggle.disabledProperty().get());

        // It says whether the highlight is on, for the menu to check: on, as a search starts.
        assertEquals(Boolean.TRUE, toggle.selectedProperty().getValue());

        toggle.run();
        assertFalse(probe.highlight.get());
        assertEquals(Boolean.FALSE, toggle.selectedProperty().getValue());
        // Of the active document, and off with none.
        probe.highlight.set(true);
        assertEquals(Boolean.TRUE, toggle.selectedProperty().getValue());
        active.set(null);
        assertEquals(Boolean.FALSE, toggle.selectedProperty().getValue());
        active.set(probe.document);
        probe.highlight.set(false);
        toggle.run();
        assertTrue(probe.highlight.get());
    }

    @Test
    public void aContextBoundCommandUsesTheLookupDocumentNotTheGlobalOne() {
        Probe first = new Probe();
        Probe second = new Probe();
        SimpleObjectProperty<EditorDocument> global = new SimpleObjectProperty<>();
        ToggleSearchHighlightCommand canonical = new ToggleSearchHighlightCommand(global);
        // A proxy lookup gives the command a lookup whose document can change.
        org.openide.util.lookup.ProxyLookup.Controller controller =
                new org.openide.util.lookup.ProxyLookup.Controller();
        org.openide.util.lookup.ProxyLookup lookup = new org.openide.util.lookup.ProxyLookup(controller);
        Command bound = canonical.forContext(lookup);
        assertTrue("no document in the context disables the view", bound.isDisabled());

        controller.setLookups(org.openide.util.lookup.Lookups.fixed(first.document));
        assertFalse(bound.isDisabled());
        assertEquals(Boolean.TRUE, bound.selectedProperty().getValue());
        bound.run();
        assertFalse("the bound command acts on the clicked document", first.highlight.get());
        assertTrue("the global canonical command was not the target", canonical.isDisabled());

        controller.setLookups(org.openide.util.lookup.Lookups.fixed(second.document));
        assertFalse(bound.isDisabled());
        assertEquals(Boolean.TRUE, bound.selectedProperty().getValue());
        bound.run();
        assertFalse(second.highlight.get());
        assertFalse("the first document is no longer followed", first.highlight.get());

        controller.setLookups(new org.openide.util.Lookup[0]);
        assertTrue(bound.isDisabled());
        assertEquals(Boolean.FALSE, bound.selectedProperty().getValue());
        bound.dispose();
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
        MockServices.setServices(Context.class);
        EditorCommandsProvider provider = new EditorCommandsProvider();
        org.openide.util.Lookup context = org.openide.util.lookup.Lookups.fixed(probe.document);
        for (String id : List.of(ActionIds.SHIFT_LINE_LEFT, ActionIds.SHIFT_LINE_RIGHT, ActionIds.COMMENT_LINES,
                ActionIds.UNCOMMENT_LINES, ActionIds.TOGGLE_SEARCH_HIGHLIGHT)) {
            Command canonical = provider.createCommands().stream()
                    .filter(command -> id.equals(command.getId())).findFirst().orElseThrow();
            Command bound = canonical.forContext(context);
            assertEquals(id, bound.getId());
            assertFalse(bound.isDisabled());
            bound.dispose();
        }
    }
}
