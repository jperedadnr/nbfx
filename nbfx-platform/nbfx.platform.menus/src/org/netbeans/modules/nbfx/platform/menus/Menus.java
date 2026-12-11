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
package org.netbeans.modules.nbfx.platform.menus;

import static org.netbeans.api.nbfx.actions.ActionIds.CLOSE_ALL_DOCUMENTS;
import static org.netbeans.api.nbfx.actions.ActionIds.CLOSE_DOCUMENT;
import static org.netbeans.api.nbfx.actions.ActionIds.CLOSE_OTHER_DOCUMENTS;
import static org.netbeans.api.nbfx.actions.ActionIds.COLLAPSE_ALL_FOLDS;
import static org.netbeans.api.nbfx.actions.ActionIds.COLLAPSE_FOLD;
import static org.netbeans.api.nbfx.actions.ActionIds.COMMENT_LINES;
import static org.netbeans.api.nbfx.actions.ActionIds.COPY;
import static org.netbeans.api.nbfx.actions.ActionIds.CUT;
import static org.netbeans.api.nbfx.actions.ActionIds.EXPAND_ALL_FOLDS;
import static org.netbeans.api.nbfx.actions.ActionIds.EXPAND_FOLD;
import static org.netbeans.api.nbfx.actions.ActionIds.FIND;
import static org.netbeans.api.nbfx.actions.ActionIds.FIND_NEXT;
import static org.netbeans.api.nbfx.actions.ActionIds.FIND_PREVIOUS;
import static org.netbeans.api.nbfx.actions.ActionIds.FIND_SELECTION;
import static org.netbeans.api.nbfx.actions.ActionIds.PASTE;
import static org.netbeans.api.nbfx.actions.ActionIds.REDO;
import static org.netbeans.api.nbfx.actions.ActionIds.REPLACE;
import static org.netbeans.api.nbfx.actions.ActionIds.RESET_WINDOWS;
import static org.netbeans.api.nbfx.actions.ActionIds.SAVE;
import static org.netbeans.api.nbfx.actions.ActionIds.SAVE_ALL;
import static org.netbeans.api.nbfx.actions.ActionIds.SELECT_EDITOR;
import static org.netbeans.api.nbfx.actions.ActionIds.SHIFT_LINE_LEFT;
import static org.netbeans.api.nbfx.actions.ActionIds.SHIFT_LINE_RIGHT;
import static org.netbeans.api.nbfx.actions.ActionIds.TOGGLE_SEARCH_HIGHLIGHT;
import static org.netbeans.api.nbfx.actions.ActionIds.UNCOMMENT_LINES;
import static org.netbeans.api.nbfx.actions.ActionIds.UNDO;

import org.netbeans.api.nbfx.actions.ActionReference;
import org.netbeans.api.nbfx.views.MenuRegistration;

/**
 * Declares the generic application shell menus and their platform entries in the layer, so the window
 * is assembled from registrations rather than hard-coded lists. The processor turns each reference into
 * an {@code NbFx/Menus/<menu>/*.ref} layer entry that the shell's menu builder reads.
 * <p>
 * IDE-specific entries (projects, usages, search, build, debug) live in {@code ide.workbench.IdeMenus}.
 * This class carries metadata only; it is never instantiated.
 *
 * @since 1.0
 */
@MenuRegistration(id = "File", displayName = "#Menu.file", position = 10)
@MenuRegistration(id = "Edit", displayName = "#Menu.edit", position = 20)
@MenuRegistration(id = "View", displayName = "#Menu.view", position = 30)
@MenuRegistration(id = "Navigate", displayName = "#Menu.navigate", position = 40)
@MenuRegistration(id = "Tools", displayName = "#Menu.tools", position = 60)
@MenuRegistration(id = "Window", displayName = "#Menu.window", position = 70)
@MenuRegistration(id = "Help", displayName = "#Menu.help", position = 90)
@ActionReference(id = SAVE, path = "Menus/File", position = 60, separatorBefore = true)
@ActionReference(id = SAVE_ALL, path = "Menus/File", position = 70)
@ActionReference(id = SELECT_EDITOR, path = "Menus/Window", position = 5)
@ActionReference(id = RESET_WINDOWS, path = "Menus/Window", position = 70)
@ActionReference(id = CLOSE_DOCUMENT, path = "Menus/Window", position = 80, separatorBefore = true)
@ActionReference(id = CLOSE_ALL_DOCUMENTS, path = "Menus/Window", position = 90)
@ActionReference(id = CLOSE_OTHER_DOCUMENTS, path = "Menus/Window", position = 100)
@ActionReference(id = UNDO, path = "Menus/Edit", position = 10)
@ActionReference(id = REDO, path = "Menus/Edit", position = 20)
@ActionReference(id = CUT, path = "Menus/Edit", position = 30, separatorBefore = true)
@ActionReference(id = COPY, path = "Menus/Edit", position = 40)
@ActionReference(id = PASTE, path = "Menus/Edit", position = 50)
@ActionReference(id = FIND_SELECTION, path = "Menus/Edit", position = 60, separatorBefore = true)
@ActionReference(id = FIND_NEXT, path = "Menus/Edit", position = 70)
@ActionReference(id = FIND_PREVIOUS, path = "Menus/Edit", position = 80)
@ActionReference(id = TOGGLE_SEARCH_HIGHLIGHT, path = "Menus/Edit", position = 85)
@ActionReference(id = FIND, path = "Menus/Edit", position = 90, separatorBefore = true)
@ActionReference(id = REPLACE, path = "Menus/Edit", position = 100)
@ActionReference(id = COLLAPSE_FOLD, path = "Menus/View", position = 40, separatorBefore = true)
@ActionReference(id = EXPAND_FOLD, path = "Menus/View", position = 41)
@ActionReference(id = COLLAPSE_ALL_FOLDS, path = "Menus/View", position = 42)
@ActionReference(id = EXPAND_ALL_FOLDS, path = "Menus/View", position = 43)
@ActionReference(id = SHIFT_LINE_LEFT, path = "Menus/Edit", position = 200, separatorBefore = true)
@ActionReference(id = SHIFT_LINE_RIGHT, path = "Menus/Edit", position = 210)
@ActionReference(id = COMMENT_LINES, path = "Menus/Edit", position = 220)
@ActionReference(id = UNCOMMENT_LINES, path = "Menus/Edit", position = 230)
public final class Menus {

    /** Placeholder id for the Recent Projects submenu, which the window builds dynamically. */
    public static final String OPEN_RECENT = "openRecent";

    /** Placeholder id for the Configure Window submenu, which the window builds dynamically. */
    public static final String CONFIGURE_WINDOW = "configureWindow";

    private Menus() {
    }
}
