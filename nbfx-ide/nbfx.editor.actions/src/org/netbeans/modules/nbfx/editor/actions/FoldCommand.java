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

import javafx.beans.value.ObservableValue;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import org.netbeans.api.nbfx.actions.ActionIds;
import org.netbeans.api.nbfx.editor.EditorDocument;
import org.netbeans.api.nbfx.editor.FoldAction;
import org.openide.util.NbBundle;

/**
 * View ▸ Collapse Fold / Expand Fold (Shortcut+Minus / Shortcut+Plus) and Collapse All / Expand All
 * (with Shift), as in NetBeans: they fold the code of the active editor document. Enabled whenever
 * there is an active document.
 */
final class FoldCommand extends ActiveDocumentCommand {

    FoldCommand(FoldAction action, ObservableValue<EditorDocument> activeDocument) {
        super(id(action), NbBundle.getMessage(FoldCommand.class, "CTL_FoldCommand_" + action.name()),
                accelerator(action), activeDocument, doc -> ActiveDocumentCommand.ALWAYS,
                doc -> doc.runFoldAction(action));
    }

    /** The action the command of {@code id} runs, or {@code null} when it is not a fold command. */
    static FoldAction actionOf(String id) {
        for (FoldAction action : FoldAction.values()) {
            if (id(action).equals(id)) {
                return action;
            }
        }
        return null;
    }

    private static String id(FoldAction action) {
        return switch (action) {
            case COLLAPSE_FOLD -> ActionIds.COLLAPSE_FOLD;
            case EXPAND_FOLD -> ActionIds.EXPAND_FOLD;
            case COLLAPSE_ALL -> ActionIds.COLLAPSE_ALL_FOLDS;
            case EXPAND_ALL -> ActionIds.EXPAND_ALL_FOLDS;
        };
    }

    private static KeyCombination accelerator(FoldAction action) {
        // Plus is Equals on the keyboards that have it shifted: the unshifted key is the shortcut
        return switch (action) {
            case COLLAPSE_FOLD -> new KeyCodeCombination(KeyCode.MINUS, KeyCombination.SHORTCUT_DOWN);
            case EXPAND_FOLD -> new KeyCodeCombination(KeyCode.EQUALS, KeyCombination.SHORTCUT_DOWN);
            case COLLAPSE_ALL -> new KeyCodeCombination(KeyCode.MINUS, KeyCombination.SHORTCUT_DOWN, KeyCombination.SHIFT_DOWN);
            case EXPAND_ALL -> new KeyCodeCombination(KeyCode.EQUALS, KeyCombination.SHORTCUT_DOWN, KeyCombination.SHIFT_DOWN);
        };
    }
}
