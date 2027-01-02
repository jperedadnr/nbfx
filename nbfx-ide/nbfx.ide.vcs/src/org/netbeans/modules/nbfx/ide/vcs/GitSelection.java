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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;
import org.netbeans.api.nbfx.actions.ActionContext;
import org.netbeans.api.nbfx.editor.EditorDocument;
import org.netbeans.api.nbfx.project.OpenProject;
import org.netbeans.api.nbfx.project.ProjectRegistry;
import org.openide.filesystems.FileObject;
import org.openide.util.Lookup;
import org.openide.util.LookupListener;

/**
 * What the commands of the Git tool bar are enabled by: whether the selected project is in a
 * working tree, whether there is something there for Diff to compare, and what the repository has
 * for the commands that need it - a branch checked out, a branch it tracks, a remote.
 * <p>
 * The selected project is that of the file selected, or of the editor ({@code ProjectContext}):
 * so the selection is looked at again when that file changes, and when a project is opened or
 * closed, which changes whose the file is. It is looked at again too when a repository is made
 * here ({@link GitInitDialog}), and when a window of the IDE gets the focus: a repository made or
 * removed meanwhile in a terminal is seen then. The repository is read when the selection is in
 * another one, when the IDE gets the focus, when the state of its files changes and after a
 * command is done ({@link GitRepositoryReads}); until it is read, a command is enabled as in any
 * repository, and says what is missing when chosen. The state of the files of another repository
 * ({@link GitStatusCache}) has the selection looked at again, and reads nothing.
 * <p>
 * The one of the commands ({@link #getDefault()}) lives as long as the IDE, as the provider of
 * the commands does, and what it listens to is never taken back; one made for less,
 * as in a test, is let go of with {@link #dispose()}. The properties change on the JavaFX
 * Application Thread.
 *
 * @since 1.2
 */
final class GitSelection {

    private static final Logger LOG = Logger.getLogger(GitSelection.class.getName());
    private static final GitSelection DEFAULT = new GitSelection(GitRepositoryReads.getDefault(),
            GitStatusCache.getDefault());

    private final ReadOnlyBooleanWrapper unversioned = new ReadOnlyBooleanWrapper(true);
    private final ReadOnlyBooleanWrapper nothingToDiff = new ReadOnlyBooleanWrapper(true);
    private final ReadOnlyBooleanWrapper nothingToResolve = new ReadOnlyBooleanWrapper(true);
    private final ReadOnlyBooleanWrapper noBranch = new ReadOnlyBooleanWrapper(true);
    private final ReadOnlyBooleanWrapper notTracking = new ReadOnlyBooleanWrapper(true);
    private final ReadOnlyBooleanWrapper noRemote = new ReadOnlyBooleanWrapper(true);
    private final ReadOnlyBooleanWrapper nothingToAnnotate = new ReadOnlyBooleanWrapper(true);
    private final ReadOnlyBooleanWrapper annotated = new ReadOnlyBooleanWrapper(false);
    private final GitRepositoryReads reads;
    /** Whose changes are followed: the state of the files of the repositories. */
    private final GitStatusCache cache;
    /** Held: a result that is not is collected, and its listener with it. */
    private final List<Lookup.Result<?>> results = new ArrayList<>();
    private final LookupListener listener = event -> refresh();
    /** Asked while there is no context yet, for the one that comes. */
    private Lookup.Result<ActionContext> contexts;
    private final LookupListener contextCame = event -> listen();
    private ObservableList<OpenProject> projects;
    private final ListChangeListener<OpenProject> projectsListener = change -> refresh();
    private final Consumer<Path> statusListener = this::changed;
    private final Runnable annotationsListener = this::refresh;
    /** Stops looking again when a window is focused; FX thread. */
    private Runnable unfocus;
    private boolean listening;
    private volatile boolean disposed;
    /** The working tree last told of; written on the FX thread. */
    private volatile Path tree;

    /**
     * One of its own, for tests, with what reads a repository and the cache of the IDE: the
     * commands have {@link #getDefault()}.
     */
    GitSelection(GitRepositoryReads reads) {
        this(reads, GitStatusCache.getDefault());
    }

    /**
     * As the other, told of the files that change by {@code cache}: with one of its own, a test is
     * told nothing of the repositories the cache of the IDE keeps from the tests before it.
     */
    GitSelection(GitRepositoryReads reads, GitStatusCache cache) {
        this.reads = reads;
        this.cache = cache;
    }

    static GitSelection getDefault() {
        return DEFAULT;
    }

    /** True while the selected project is in no working tree: what disables a command of a repository. */
    ReadOnlyBooleanProperty unversionedProperty() {
        listen();
        return unversioned.getReadOnlyProperty();
    }

    /** True while there is nothing for Diff to compare. */
    ReadOnlyBooleanProperty nothingToDiffProperty() {
        listen();
        return nothingToDiff.getReadOnlyProperty();
    }

    /** True unless what is selected is one file in conflict, as its repository was last read. */
    ReadOnlyBooleanProperty nothingToResolveProperty() {
        listen();
        return nothingToResolve.getReadOnlyProperty();
    }

    /** True in no working tree, and in one that is known to have no branch checked out: nothing to start a branch from. */
    ReadOnlyBooleanProperty noBranchProperty() {
        listen();
        return noBranch.getReadOnlyProperty();
    }

    /** True in no working tree, and in one whose branch is known to track none: nothing to pull from or push to. */
    ReadOnlyBooleanProperty notTrackingProperty() {
        listen();
        return notTracking.getReadOnlyProperty();
    }

    /** True in no working tree, and in one that is known to have no remote: nothing to fetch from. */
    ReadOnlyBooleanProperty noRemoteProperty() {
        listen();
        return noRemote.getReadOnlyProperty();
    }

    /** True unless what is selected is one file in a working tree: nothing for Show Annotations to be of. */
    ReadOnlyBooleanProperty nothingToAnnotateProperty() {
        listen();
        return nothingToAnnotate.getReadOnlyProperty();
    }

    /** True while the editor of the file selected shows who changed its lines. */
    ReadOnlyBooleanProperty annotatedProperty() {
        listen();
        return annotated.getReadOnlyProperty();
    }

    /** Looks at the selection again, and reads its repository if it is another one; from any thread. */
    void refresh() {
        look(false);
    }

    /** As {@link #refresh()}, and reads the repository again: it may have changed. From any thread. */
    void reread() {
        look(true);
    }

    private void look(boolean again) {
        onFx(() -> lookNow(again));
    }

    /**
     * The files of the repository in {@code root} changed, or with {@code null} those of any: the
     * repository selected is read again if it may be that one. Another one changes nothing it
     * has, and the selection is only looked at again - it may be in another working tree now.
     * From any thread.
     */
    private void changed(Path root) {
        // Off the FX thread as a rule: the comparison may look at the disk.
        boolean own = root == null || sameTree(root, tree);
        onFx(() -> lookNow(own || root.equals(tree)));
    }

    /**
     * Whether {@code root} and {@code tree} are one working tree. The two come from different
     * askers - the files the cache was asked about, the folder of the selected project - and
     * may name one folder two ways: through a link, or in other capitals where the file system
     * does not tell them apart. The file system says then; what it cannot say is not the same.
     */
    static boolean sameTree(Path root, Path tree) {
        if (root == null || tree == null) {
            return false;
        }
        if (root.equals(tree)) {
            return true;
        }
        try {
            if (Files.isSameFile(root, tree)) {
                return true;
            }
        } catch (IOException | RuntimeException ex) {
            // Fall back to lexical normalization when one side cannot be resolved on disk.
        }
        return root.toAbsolutePath().normalize()
                .equals(tree.toAbsolutePath().normalize());
    }

    private static void onFx(Runnable task) {
        try {
            if (Platform.isFxApplicationThread()) {
                task.run();
            } else {
                Platform.runLater(task);
            }
        } catch (IllegalStateException noToolkit) {
            // Without JavaFX there is no bar to enable.
        }
    }

    private void lookNow(boolean again) {
        if (disposed) {
            return;
        }
        Path now = GitActions.selectedTree();
        boolean other = !Objects.equals(now, tree);
        tree = now;
        unversioned.set(now == null);
        nothingToResolve.set(GitActions.resolvable(GitActions.targets()) == null);
        nothingToDiff.set(!GitActions.hasTargets());
        FileObject one = GitActions.annotatable(GitActions.targets());
        nothingToAnnotate.set(one == null);
        annotated.set(one != null && GitAnnotations.isShown(one));
        tell(reads.last(now));
        if (now != null && (other || again)) {
            reads.read(now, read -> {
                // Not of what was selected when it was asked for, if that is no longer selected.
                if (!disposed && now.equals(tree)) {
                    tell(read);
                }
            }, failure -> {
                LOG.log(Level.FINE, "Not read, its commands are as of any repository: " + now, failure);
                // What it had when it was last read is not known to hold any more.
                if (!disposed && now.equals(tree)) {
                    tell(null);
                }
            });
        }
    }

    /** Tells the commands of a repository apart by what was read of it; {@code null} when not read. */
    private void tell(GitRepositoryInfo read) {
        GitActions.Able able = GitActions.Able.of(read);
        noBranch.set(tree == null || !able.branch());
        notTracking.set(tree == null || !able.tracking());
        noRemote.set(tree == null || !able.remote());
    }

    /**
     * From the first that asks. The commands are made once, and may be made before there is a
     * context to follow: then it is waited for, and followed from when it comes.
     */
    private synchronized void listen() {
        if (listening || disposed) {
            return;
        }
        ActionContext context = ActionContext.getDefault();
        if (context == null) {
            if (contexts == null) {
                contexts = Lookup.getDefault().lookupResult(ActionContext.class);
                contexts.addLookupListener(contextCame);
                contexts.allItems();
            }
            return;
        }
        listening = true;
        if (contexts != null) {
            contexts.removeLookupListener(contextCame);
            contexts = null;
        }
        for (Class<?> type : List.of(FileObject.class, EditorDocument.class, OpenProject.class)) {
            Lookup.Result<?> result = context.lookupResult(type);
            result.addLookupListener(listener);
            result.allItems();
            results.add(result);
        }
        // Whose the selected file is changes with the projects that are open, and not the file.
        ProjectRegistry registry = Lookup.getDefault().lookup(ProjectRegistry.class);
        projects = registry == null ? null : registry.getOpenProjects();
        if (projects != null) {
            projects.addListener(projectsListener);
        }
        cache.addRepositoryListener(statusListener);
        // Shown or taken away, also by who failed to read them.
        GitAnnotations.addListener(annotationsListener);
        try {
            // A repository made or removed outside the IDE, a branch checked out there.
            Platform.runLater(() -> {
                if (!disposed) {
                    unfocus = GitStatusTriggers.whenAWindowIsFocused(this::reread);
                }
            });
        } catch (IllegalStateException noToolkit) {
            // Without JavaFX there is no window to come back to.
        }
        refresh();
    }

    /** Takes back all it listens to, and tells no more. Must run on the JavaFX Application Thread. */
    synchronized void dispose() {
        disposed = true;
        if (contexts != null) {
            contexts.removeLookupListener(contextCame);
            contexts = null;
        }
        results.forEach(result -> result.removeLookupListener(listener));
        results.clear();
        if (projects != null) {
            projects.removeListener(projectsListener);
            projects = null;
        }
        cache.removeRepositoryListener(statusListener);
        GitAnnotations.removeListener(annotationsListener);
        if (unfocus != null) {
            unfocus.run();
            unfocus = null;
        }
    }
}
