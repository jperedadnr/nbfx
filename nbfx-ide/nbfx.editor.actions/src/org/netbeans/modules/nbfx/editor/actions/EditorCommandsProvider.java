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

import org.netbeans.api.nbfx.actions.ActionIds;
import org.netbeans.api.nbfx.actions.Command;
import org.netbeans.api.nbfx.actions.CommandsProvider;
import org.netbeans.api.nbfx.editor.EditorContext;
import org.netbeans.api.nbfx.editor.EditorDocument;
import org.netbeans.api.nbfx.editor.FoldAction;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.logging.Logger;

import javafx.beans.value.ObservableValue;
import org.openide.util.Lookup;
import org.openide.util.lookup.ServiceProvider;

/**
 * Contributes the built-in editor commands (Save / Save All / Save Project and
 * Undo / Redo / Cut / Copy / Paste / Find / Replace, and the line edits of the Source tool bar, on
 * the active document) to the shared registry, wiring their
 * enablement to the shared {@link EditorContext}. Also creates the window-scoped variants of the
 * active-document commands for detached editor windows.
 */
@ServiceProvider(service = CommandsProvider.class)
public class EditorCommandsProvider implements CommandsProvider {

    private static final Logger LOG = Logger.getLogger(EditorCommandsProvider.class.getName());

    private final EditorContext context;

    public EditorCommandsProvider() {
        context = Lookup.getDefault().lookup(EditorContext.class);
    }

    @Override
    public Collection<Command> createCommands() {
        if (context == null) {
            LOG.warning("No EditorContext found; editor actions will not be registered");
            return List.of();
        }
        ObservableValue<EditorDocument> activeDocument = context.activeDocumentProperty();
        return List.of(
                new SaveCommand(activeDocument),
                new SaveAllCommand(context),
                new SaveProjectCommand(context),
                new UndoCommand(activeDocument),
                new RedoCommand(activeDocument),
                new CopyCommand(activeDocument),
                new CutCommand(activeDocument),
                new PasteCommand(activeDocument),
                new FindCommand(activeDocument),
                new ReplaceCommand(activeDocument),
                new FindNextCommand(activeDocument),
                new FindPreviousCommand(activeDocument),
                new FindSelectionCommand(activeDocument),
                new ToggleSearchHighlightCommand(activeDocument),
                new ShiftLineLeftCommand(activeDocument),
                new ShiftLineRightCommand(activeDocument),
                new CommentLinesCommand(activeDocument),
                new UncommentLinesCommand(activeDocument),
                new FoldCommand(FoldAction.COLLAPSE_FOLD, activeDocument),
                new FoldCommand(FoldAction.EXPAND_FOLD, activeDocument),
                new FoldCommand(FoldAction.COLLAPSE_ALL, activeDocument),
                new FoldCommand(FoldAction.EXPAND_ALL, activeDocument));
    }

    @Override
    public Optional<Command> createScoped(String id, ObservableValue<EditorDocument> activeDocument) {
        if (context == null || activeDocument == null) {
            return Optional.empty();
        }
        Command command = switch (id) {
            case ActionIds.SAVE -> new SaveCommand(activeDocument);
            case ActionIds.CUT -> new CutCommand(activeDocument);
            case ActionIds.COPY -> new CopyCommand(activeDocument);
            case ActionIds.PASTE -> new PasteCommand(activeDocument);
            case ActionIds.UNDO -> new UndoCommand(activeDocument);
            case ActionIds.REDO -> new RedoCommand(activeDocument);
            case ActionIds.FIND -> new FindCommand(activeDocument);
            case ActionIds.REPLACE -> new ReplaceCommand(activeDocument);
            case ActionIds.FIND_NEXT -> new FindNextCommand(activeDocument);
            case ActionIds.FIND_PREVIOUS -> new FindPreviousCommand(activeDocument);
            case ActionIds.FIND_SELECTION -> new FindSelectionCommand(activeDocument);
            case ActionIds.TOGGLE_SEARCH_HIGHLIGHT -> new ToggleSearchHighlightCommand(activeDocument);
            case ActionIds.SHIFT_LINE_LEFT -> new ShiftLineLeftCommand(activeDocument);
            case ActionIds.SHIFT_LINE_RIGHT -> new ShiftLineRightCommand(activeDocument);
            case ActionIds.COMMENT_LINES -> new CommentLinesCommand(activeDocument);
            case ActionIds.UNCOMMENT_LINES -> new UncommentLinesCommand(activeDocument);
            default -> {
                FoldAction fold = FoldCommand.actionOf(id);
                yield fold == null ? null : new FoldCommand(fold, activeDocument);
            }
        };
        return Optional.ofNullable(command);
    }
}
