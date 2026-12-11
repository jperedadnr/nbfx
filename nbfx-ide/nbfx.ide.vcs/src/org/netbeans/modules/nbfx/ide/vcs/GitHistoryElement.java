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
package org.netbeans.modules.nbfx.ide.vcs;

import java.io.File;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.StackPane;
import org.netbeans.spi.nbfx.multiview.MultiViewElement;
import org.netbeans.spi.nbfx.multiview.MultiViewElementRegistration;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.util.Lookup;
import org.openide.util.NbBundle;

/**
 * The History of a file as one of the views of its editor tab, beside its Source: the commits
 * that changed the file, over the diff of the one selected with the file as it is now - or with
 * what the commit changed of it - as NetBeans' History of an editor. Not the summary of Show
 * History, nor the files of each commit: those are of a folder or a project, in a tab of its own.
 * Registered for the files of every type, after the Source.
 * <p>
 * Nothing is read until the History is first shown. A file in no working tree has no history to
 * show, and says so; it is looked for again each time the view is shown, as the folder may have
 * become a repository meanwhile.
 *
 * @since 1.11
 */
@MultiViewElementRegistration(mimeType = "", id = GitHistoryElement.ID,
        displayName = "#Git.history.element", position = GitHistoryElement.POSITION)
public final class GitHistoryElement implements MultiViewElement {

    /** The id of the History among the elements of a tab. */
    public static final String ID = "git-history";

    /** Where the History is among the elements: far after the Source, as in NetBeans. */
    public static final int POSITION = 1_000_000;

    private final FileObject file;
    private final StackPane holder = new StackPane();
    private final Label none = new Label(NbBundle.getMessage(GitHistoryElement.class, "Git.history.element.none"));
    private GitHistoryView.History history;
    private boolean closed;
    private Node toolBar;
    /** When the file was last changed on disk, as the History last saw it. */
    private long seen;

    /**
     * @param context the context of the tab, with the {@link FileObject} it shows
     */
    public GitHistoryElement(Lookup context) {
        this.file = context.lookup(FileObject.class);
        holder.getStyleClass().add("git-history-element");
        none.getStyleClass().add("git-history-none");
        holder.getChildren().add(none);
    }

    @Override
    public Node getNode() {
        return holder;
    }

    /**
     * The bar of the history - what steps through the diff, reverts and refreshes it, the
     * filter and what is compared with - beside the buttons of the tab; none while the file is
     * in no working tree.
     */
    @Override
    public Node getToolBar() {
        return toolBar;
    }

    /** The history shown, or {@code null} while the file is in no working tree; for tests. */
    GitHistoryPane pane() {
        return history == null ? null : history.pane();
    }

    @Override
    public void componentOpened() {
        read();
    }

    /** Come back to: a history is shown as it is by now, and one there was none of is looked for again. */
    @Override
    public void componentShowing() {
        if (history == null) {
            read();
        } else {
            history.shownAgain();
            // Saved from the Source meanwhile: the diff with the file as it is now is read again.
            long now = stamp();
            if (now != seen) {
                seen = now;
                history.pane().currentChanged();
            }
        }
    }

    private long stamp() {
        File onDisk = file == null ? null : FileUtil.toFile(file);
        return onDisk == null ? 0 : onDisk.lastModified();
    }

    @Override
    public void componentClosed() {
        closed = true;
        if (history != null) {
            GitHistoryView.History shown = history;
            history = null;
            toolBar = null;
            holder.getChildren().setAll(none);
            shown.close();
        }
    }

    @Override
    public void requestFocus() {
        if (history != null) {
            history.pane().focusRows();
        } else {
            holder.requestFocus();
        }
    }

    /** Shows the history of the file, once it is in a working tree. */
    private void read() {
        if (closed || history != null) {
            return;
        }
        File onDisk = file == null ? null : FileUtil.toFile(file);
        GitHistoryView.Scope scope = onDisk == null ? null : GitHistoryView.scopeOf(onDisk, null);
        if (scope == null) {
            return;
        }
        seen = stamp();
        history = GitHistoryView.history(scope, true);
        toolBar = history.pane().takeToolBar();
        holder.getChildren().setAll(history.pane());
    }
}
