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

import java.lang.ref.WeakReference;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.value.ObservableValue;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import org.netbeans.api.nbfx.actions.ActionReference;
import org.netbeans.api.nbfx.actions.Command;
import org.netbeans.api.nbfx.editor.EditorDocument;
import org.netbeans.api.nbfx.editor.TextEdit;
import org.openide.util.NbBundle;

/**
 * The edits of the text that NetBeans has as commands of its editor, and that had none here:
 * the lines deleted, moved and copied, a line started and one split, two letters swapped, the
 * case of the selection, and the identifier at the caret selected. Each is a command of the
 * active document while its text has the keyboard focus, in the Edit menu - the items of the menu bar are what takes the keys - and
 * so in the Keymap, with the key NetBeans gives it where the key map can have that key.
 * <p>
 * Three have no key: the case, which NetBeans has on keys of two strokes (Ctrl+U, then U, L or
 * S), that the key map does not have; and Select Identifier, whose Ctrl+L clears the Output and
 * the terminal here.
 */
@ActionReference(id = TextEditCommand.SELECT_IDENTIFIER, path = "Menus/Edit", position = 55, separatorBefore = true)
@ActionReference(id = TextEditCommand.MOVE_LINES_UP, path = "Menus/Edit", position = 240, separatorBefore = true)
@ActionReference(id = TextEditCommand.MOVE_LINES_DOWN, path = "Menus/Edit", position = 250)
@ActionReference(id = TextEditCommand.COPY_LINES_UP, path = "Menus/Edit", position = 260)
@ActionReference(id = TextEditCommand.COPY_LINES_DOWN, path = "Menus/Edit", position = 270)
@ActionReference(id = TextEditCommand.DELETE_LINE, path = "Menus/Edit", position = 280)
@ActionReference(id = TextEditCommand.START_NEW_LINE, path = "Menus/Edit", position = 290, separatorBefore = true)
@ActionReference(id = TextEditCommand.SPLIT_LINE, path = "Menus/Edit", position = 300)
@ActionReference(id = TextEditCommand.TRANSPOSE_LETTERS, path = "Menus/Edit", position = 310)
@ActionReference(id = TextEditCommand.TO_UPPER_CASE, path = "Menus/Edit", position = 320, separatorBefore = true)
@ActionReference(id = TextEditCommand.TO_LOWER_CASE, path = "Menus/Edit", position = 330)
@ActionReference(id = TextEditCommand.SWITCH_CASE, path = "Menus/Edit", position = 340)
final class TextEditCommand extends ActiveDocumentCommand {

    static final String DELETE_LINE = "deleteLine";
    static final String MOVE_LINES_UP = "moveLinesUp";
    static final String MOVE_LINES_DOWN = "moveLinesDown";
    static final String COPY_LINES_UP = "copyLinesUp";
    static final String COPY_LINES_DOWN = "copyLinesDown";
    static final String START_NEW_LINE = "startNewLine";
    static final String SPLIT_LINE = "splitLine";
    static final String TRANSPOSE_LETTERS = "transposeLetters";
    static final String TO_UPPER_CASE = "toUpperCase";
    static final String TO_LOWER_CASE = "toLowerCase";
    static final String SWITCH_CASE = "switchCase";
    static final String SELECT_IDENTIFIER = "selectIdentifier";

    private TextEditCommand(String id, KeyCombination keys, ObservableValue<EditorDocument> activeDocument,
            TextEdit edit) {
        super(id, NbBundle.getMessage(TextEditCommand.class, "CTL_" + id), keys, activeDocument,
                new Enabled(edit),
                document -> document.edit(edit));
    }

    /**
     * When an edit is there in a document: while its text has the keyboard focus, and takes
     * edits - selecting is no edit, and a text that takes none has it too. The keys of these
     * commands are of the text alone: Enter with Shift is of a field of a search, Control+E and
     * Control+T of a terminal, and those have them while the focus is theirs, also where the
     * menu bar takes keys first.
     */
    private static final class Enabled implements Function<EditorDocument, ReadOnlyBooleanProperty> {

        private final boolean edits;
        /** The last document asked for and what was made for it: a command is asked again and again for the active one. */
        private WeakReference<EditorDocument> last = new WeakReference<>(null);
        private ReadOnlyBooleanWrapper enabled;

        Enabled(TextEdit edit) {
            this.edits = edit != TextEdit.SELECT_IDENTIFIER;
        }

        @Override
        public ReadOnlyBooleanProperty apply(EditorDocument document) {
            if (!edits) {
                return document.textFocusedProperty();
            }
            if (last.get() != document) {
                enabled = new ReadOnlyBooleanWrapper();
                enabled.bind(document.textFocusedProperty().and(document.editableProperty()));
                last = new WeakReference<>(document);
            }
            return enabled.getReadOnlyProperty();
        }
    }

    /** The commands, for the active document given. */
    static List<Command> all(ObservableValue<EditorDocument> activeDocument) {
        return all(activeDocument, System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("mac"));
    }

    /** As {@link #all(ObservableValue)}, with the keys of the platform told. */
    static List<Command> all(ObservableValue<EditorDocument> activeDocument, boolean mac) {
        return List.of(
                new TextEditCommand(SELECT_IDENTIFIER, null, activeDocument, TextEdit.SELECT_IDENTIFIER),
                new TextEditCommand(MOVE_LINES_UP, EditorKeys.altShift(KeyCode.UP, mac), activeDocument,
                        TextEdit.MOVE_LINES_UP),
                new TextEditCommand(MOVE_LINES_DOWN, EditorKeys.altShift(KeyCode.DOWN, mac), activeDocument,
                        TextEdit.MOVE_LINES_DOWN),
                new TextEditCommand(COPY_LINES_UP, copyKeys(KeyCode.UP, mac), activeDocument,
                        TextEdit.COPY_LINES_UP),
                new TextEditCommand(COPY_LINES_DOWN, copyKeys(KeyCode.DOWN, mac), activeDocument,
                        TextEdit.COPY_LINES_DOWN),
                new TextEditCommand(DELETE_LINE, new KeyCodeCombination(KeyCode.E, KeyCombination.SHORTCUT_DOWN),
                        activeDocument, TextEdit.DELETE_LINE),
                new TextEditCommand(START_NEW_LINE, new KeyCodeCombination(KeyCode.ENTER, KeyCombination.SHIFT_DOWN),
                        activeDocument, TextEdit.START_NEW_LINE),
                new TextEditCommand(SPLIT_LINE, new KeyCodeCombination(KeyCode.ENTER, KeyCombination.SHORTCUT_DOWN),
                        activeDocument, TextEdit.SPLIT_LINE),
                new TextEditCommand(TRANSPOSE_LETTERS, new KeyCodeCombination(KeyCode.T, KeyCombination.SHORTCUT_DOWN),
                        activeDocument, TextEdit.TRANSPOSE_LETTERS),
                new TextEditCommand(TO_UPPER_CASE, null, activeDocument, TextEdit.TO_UPPER_CASE),
                new TextEditCommand(TO_LOWER_CASE, null, activeDocument, TextEdit.TO_LOWER_CASE),
                new TextEditCommand(SWITCH_CASE, null, activeDocument, TextEdit.SWITCH_CASE));
    }

    /**
     * The keys NetBeans copies the lines with: Ctrl+Shift with the arrow, and Alt+Shift on
     * macOS, where Command+Shift with it selects to the start or the end of the text.
     */
    private static KeyCombination copyKeys(KeyCode arrow, boolean mac) {
        return new KeyCodeCombination(arrow, KeyCombination.SHIFT_DOWN,
                mac ? KeyCombination.ALT_DOWN : KeyCombination.SHORTCUT_DOWN);
    }
}
