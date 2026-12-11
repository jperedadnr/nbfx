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
import javafx.beans.property.BooleanProperty;
import javafx.beans.value.ObservableValue;
import org.openide.util.NbBundle;

/**
 * Edit ▸ Toggle Highlight Search: turns the highlight of the matches of the search on or off in
 * the active editor document. Enabled whenever there is an active document. No shortcut of its
 * own: it is reached from the menu.
 */
class ToggleSearchHighlightCommand extends ActiveDocumentCommand {

    ToggleSearchHighlightCommand(ObservableValue<EditorDocument> activeDocument) {
        super(ActionIds.TOGGLE_SEARCH_HIGHLIGHT,
                NbBundle.getMessage(ToggleSearchHighlightCommand.class, "CTL_ToggleSearchHighlightCommand"),
                null, activeDocument, doc -> ActiveDocumentCommand.ALWAYS, doc -> {
                    BooleanProperty highlight = doc.searchHighlightProperty();
                    highlight.set(!highlight.get());
                });
    }
}
