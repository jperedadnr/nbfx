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
package org.netbeans.modules.nbfx.ide.file;

import org.netbeans.api.nbfx.actions.AbstractCommand;
import org.netbeans.modules.nbfx.ide.actions.IdeActionIds;

import java.util.ArrayList;
import java.util.List;

import org.netbeans.api.nbfx.actions.ActionIds;
import org.netbeans.api.nbfx.actions.Command;
import org.netbeans.api.nbfx.actions.ContextAction;
import org.netbeans.api.nbfx.actions.ActionContext;
import org.netbeans.api.nbfx.actions.RunnableCommand;
import org.netbeans.api.nbfx.view.ViewProvider;

import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;

import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.util.NbBundle;

/**
 * Builds the file-scoped {@link Command}s (Cut / Copy / Paste / Undo / Redo, registered under the
 * {@code file.*} ids) driven by the global {@link ActionContext}, the system clipboard and the
 * shared {@link FileUndoManager}.
 *
 * <p>The file selection is the set of {@link FileObject}s carried by the context; the system
 * clipboard is not observable, so Paste enablement is re-read whenever the context changes (the
 * selection or the active view), which includes the navigator regaining focus.</p>
 */
public final class FileActions {

    private final Command copyCommand;
    private final Command cutCommand;
    private final Command pasteCommand;
    private final Command undoCommand;
    private final Command redoCommand;

    public FileActions() {
        FileUndoManager undo = FileUndoManager.getDefault();

        copyCommand = new ContextAction(IdeActionIds.FILE_COPY, message("CTL_FileCopy"), shortcut(KeyCode.C),
                FileActions::canCopyCut, FileActions::copy, FileObject.class, ViewProvider.class);
        cutCommand = new ContextAction(IdeActionIds.FILE_CUT, message("CTL_FileCut"), shortcut(KeyCode.X),
                FileActions::canCopyCut, FileActions::cut, FileObject.class, ViewProvider.class);
        pasteCommand = new ContextAction(IdeActionIds.FILE_PASTE, message("CTL_FilePaste"), shortcut(KeyCode.V),
                FileActions::canPaste, FileActions::paste, FileObject.class, ViewProvider.class);
        undoCommand = RunnableCommand.enabledWhen(IdeActionIds.FILE_UNDO, message("CTL_FileUndo"),
                new KeyCodeCombination(KeyCode.Z, KeyCombination.SHORTCUT_DOWN),
                undo.canUndoProperty(), undo::undo);
        redoCommand = RunnableCommand.enabledWhen(IdeActionIds.FILE_REDO, message("CTL_FileRedo"),
                new KeyCodeCombination(KeyCode.Z, KeyCombination.SHORTCUT_DOWN, KeyCombination.SHIFT_DOWN),
                undo.canRedoProperty(), undo::redo);
        // Of the files of a tree, and not the Cut and Copy of the Edit menu, which are of a text.
        for (Command command : List.of(copyCommand, cutCommand, pasteCommand, undoCommand, redoCommand)) {
            ((AbstractCommand) command).setCategory(message("CTL_FileCategory"));
        }
    }

    public Command copyCommand() {
        return copyCommand;
    }

    public Command cutCommand() {
        return cutCommand;
    }

    public Command pasteCommand() {
        return pasteCommand;
    }

    public Command undoCommand() {
        return undoCommand;
    }

    public Command redoCommand() {
        return redoCommand;
    }

    static boolean canCopyCut(ActionContext context) {
        return !realFiles(context).isEmpty();
    }

    static boolean canPaste(ActionContext context) {
        return FileClipboard.hasFiles() && targetFolder(context) != null;
    }

    private static void copy(ActionContext context) {
        List<FileObject> files = realFiles(context);
        if (!files.isEmpty()) {
            FileClipboardActions.copy(files);
        }
    }

    private static void cut(ActionContext context) {
        List<FileObject> files = realFiles(context);
        if (!files.isEmpty()) {
            FileClipboardActions.cut(files);
        }
    }

    private static void paste(ActionContext context) {
        FileObject target = targetFolder(context);
        if (target != null) {
            FileClipboardActions.paste(target);
        }
    }

    /** The current selection restricted to entries backed by a real file on disk. */
    private static List<FileObject> realFiles(ActionContext context) {
        List<FileObject> files = new ArrayList<>();
        for (FileObject fo : context.lookupAll(FileObject.class)) {
            if (hasRealFile(fo)) {
                files.add(fo);
            }
        }
        return files;
    }

    /** The folder a paste targets: the first selected entry if a folder, else its parent. */
    static FileObject targetFolder(ActionContext context) {
        for (FileObject fo : context.lookupAll(FileObject.class)) {
            return fo.isFolder() ? fo : fo.getParent();
        }
        return null;
    }

    private static boolean hasRealFile(FileObject fo) {
        return fo != null && FileUtil.toFile(fo) != null;
    }

    private static KeyCodeCombination shortcut(KeyCode code) {
        return new KeyCodeCombination(code, KeyCombination.SHORTCUT_DOWN);
    }

    private static String message(String key) {
        return NbBundle.getMessage(FileActions.class, key);
    }
}
