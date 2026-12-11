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
import org.netbeans.api.nbfx.editor.EditorDocument;
import javafx.beans.value.ObservableValue;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import org.openide.util.NbBundle;

/**
 * Edit ▸ Comment (Shortcut+Shift+C): makes comments of the lines selected in the active editor
 * document, or of the line of its caret. Enabled while the document takes edits and its language
 * has a comment.
 */
class CommentLinesCommand extends ActiveDocumentCommand {

    CommentLinesCommand(ObservableValue<EditorDocument> activeDocument) {
        super(ActionIds.COMMENT_LINES, NbBundle.getMessage(CommentLinesCommand.class, "CTL_CommentLinesCommand"),
                new KeyCodeCombination(KeyCode.C, KeyCombination.SHORTCUT_DOWN, KeyCombination.SHIFT_DOWN),
                activeDocument, doc -> doc.canComment() ? doc.editableProperty() : ActiveDocumentCommand.NEVER,
                EditorDocument::comment);
    }
}
