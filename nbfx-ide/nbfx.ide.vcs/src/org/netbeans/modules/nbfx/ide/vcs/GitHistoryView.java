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
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.netbeans.api.nbfx.editor.ContentManager;
import org.netbeans.api.nbfx.project.OpenProject;
import org.netbeans.api.nbfx.project.ProjectSourceRoots;
import org.netbeans.api.nbfx.project.SourceRoot;
import org.netbeans.modules.nbfx.project.context.ProjectContext;
import org.netbeans.spi.nbfx.editor.DocumentRestorer;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.util.Lookup;
import org.openide.util.NbBundle;
import org.openide.util.lookup.ServiceProvider;

/**
 * Show History: opens the history of a project, a folder or a file in a tab of the editor area,
 * titled "Show History - name", as in NetBeans. The history of the same is opened once: asked for
 * again, its tab is brought to the front. The tab is opened again with the session.
 * <p>
 * A history is of a file or folder in a working tree. One of a project is closed with that
 * project, as the editors of its files are, and is opened again with the session while the
 * working tree is still one and a project of it is open again; one of what is in no project - a
 * file opened from the disk, a repository above the projects - stays, and is opened again while
 * the working tree is still one.
 *
 * @since 1.7
 */
final class GitHistoryView {

    /** The id the saved History tabs are told by. */
    static final String RESTORER_ID = "git-history";

    /**
     * What a history is of.
     *
     * @param root the root of the working tree
     * @param path the file or folder in it whose changes are searched, relative to the root with
     *        {@code /} between its folders; empty for the whole repository
     * @param name what it is called in the title of the tab
     */
    record Scope(Path root, String path, String name) {

        Scope {
            Objects.requireNonNull(root);
            Objects.requireNonNull(path);
            Objects.requireNonNull(name);
        }

        /** The paths a search is for: the one of this scope, or none for the whole repository. */
        List<String> paths() {
            return path.isEmpty() ? List.of() : List.of(path);
        }

        /**
         * This scope as the text a later session opens it again from: its three parts, a line
         * each. A line end in one of them - a folder may have one in its name - is written as
         * {@code \n}, and a backslash twice, so that the lines stay three.
         */
        String saved() {
            return escaped(root.toString()) + "\n" + escaped(path) + "\n" + escaped(name);
        }

        /**
         * The scope {@link #saved()} wrote, or {@code null} when {@code state} is not one: also
         * when its root is not a whole way to a folder, or its path is not one inside that root,
         * as a layout that was damaged may have them. What is opened again is what was open.
         */
        static Scope ofSaved(String state) {
            String[] parts = state == null ? new String[0] : state.split("\n", -1);
            if (parts.length != 3 || parts[0].isBlank() || parts[2].isEmpty()) {
                return null;
            }
            try {
                Path root = Path.of(unescaped(parts[0]));
                String path = unescaped(parts[1]);
                if (!root.isAbsolute() || !root.equals(root.normalize()) || !inside(root, path)) {
                    return null;
                }
                return new Scope(root, path, unescaped(parts[2]));
            } catch (RuntimeException ex) {
                return null;
            }
        }

        /**
         * Whether {@code path} is the root itself or names something in it, as {@link #scopeOf}
         * writes one: names with {@code /} between them. Asked of the machine, which knows what
         * its paths are made of: on Windows a backslash parts names, a drive or a share is a
         * root, and so {@code ..\\..\\out}, {@code C:out} and {@code \\\\server\\share} are refused
         * there, as {@code ../../out} is everywhere. One the machine has no path for - with a NUL
         * in it - is refused by who asks, as any that cannot be read.
         */
        private static boolean inside(Path root, String path) {
            if (path.isEmpty()) {
                return true;
            }
            Path relative = Path.of(path);
            if (relative.isAbsolute() || relative.getRoot() != null) {
                return false;
            }
            List<String> names = new ArrayList<>();
            for (Path name : relative) {
                if (name.toString().equals(".") || name.toString().equals("..")) {
                    return false;
                }
                names.add(name.toString());
            }
            // As it is written, and nothing else: no name left out, none parted otherwise.
            return String.join("/", names).equals(path) && root.resolve(relative).normalize().startsWith(root);
        }

        private static String escaped(String text) {
            return text.replace("\\", "\\\\").replace("\n", "\\n");
        }

        private static String unescaped(String text) {
            StringBuilder plain = new StringBuilder(text.length());
            for (int i = 0; i < text.length(); i++) {
                char c = text.charAt(i);
                if (c == '\\' && i + 1 < text.length() && (text.charAt(i + 1) == '\\' || text.charAt(i + 1) == 'n')) {
                    plain.append(text.charAt(++i) == 'n' ? '\n' : '\\');
                } else {
                    plain.append(c);
                }
            }
            return plain.toString();
        }

        /** The same history whatever it is called. */
        boolean sameAs(Scope other) {
            return root.equals(other.root) && path.equals(other.path);
        }
    }

    /**
     * The histories that are open, or on their way to their tab, by what they are of: the editor
     * area shows a tab in a later step, so one asked for twice in a row is known here before it
     * is known there. On the FX thread.
     */
    private static final Map<List<Object>, GitHistoryDocument> OPEN = new HashMap<>();

    private static final Logger LOG = Logger.getLogger(GitHistoryView.class.getName());
    private static boolean refusalLogged;

    private GitHistoryView() {
    }

    private static List<Object> key(Scope scope) {
        return List.of(scope.root(), scope.path());
    }

    /** The history open for {@code scope}, or {@code null}; for tests. */
    static GitHistoryDocument openFor(Scope scope) {
        return OPEN.get(key(scope));
    }

    /**
     * Opens the history of {@code file}: of the file, or of all in the folder. Does nothing for a
     * file in no working tree. Must run on the JavaFX Application Thread.
     */
    static void show(FileObject file) {
        // The history of a file is one of the views of its editor tab, where the editor area
        // has them: the tab is opened on it, or brought to the front with it. A folder or a
        // project has no editor, and a history in a tab of its own, as a file has where its
        // tab has no such view.
        ContentManager content = Lookup.getDefault().lookup(ContentManager.class);
        if (file != null && file.isData() && content != null
                && content.openElement(file, GitHistoryElement.ID)) {
            return;
        }
        File onDisk = file == null ? null : FileUtil.toFile(file);
        OpenProject project = file == null ? null : ProjectContext.projectOf(file);
        // A project is called as the IDE calls it, not as its folder.
        boolean isProject = project != null && onDisk != null && onDisk.toPath().equals(GitMenus.folderOf(project));
        open(scopeOf(onDisk, isProject ? project.getDisplayName() : null), onDisk);
    }

    /** Opens the history of {@code project}. Must run on the JavaFX Application Thread. */
    static void show(OpenProject project) {
        Path folder = GitMenus.folderOf(project);
        File asked = folder == null ? null : folder.toFile();
        open(scopeOf(asked, project == null ? null : project.getDisplayName()), asked);
    }

    /**
     * What the history of {@code file} is of: its working tree and where it is in it, called
     * {@code name}, or as the file when that is {@code null}. {@code null} for a file in no working
     * tree.
     */
    static Scope scopeOf(File file, String name) {
        // As the disk has it: reached through a link, or written in another case where that is
        // the same, a folder is the same working tree, and has the same history.
        File real = file == null ? null : real(file);
        if (file != null && Files.isSymbolicLink(file.toPath()) && !Files.isDirectory(file.toPath())) {
            // A file that is a link is an entry of the repository it is in, with a history of
            // its own: not what it points at, which may be in another repository or in none.
            // A link to a folder is not told apart here: it is taken for the folder it points
            // at, as a project opened through a link is, and has the history of that one.
            // The folder it is in is taken as the disk has it, and its name as it is.
            File folder = file.getAbsoluteFile().getParentFile();
            real = folder == null ? file.getAbsoluteFile() : new File(real(folder), file.getName());
        }
        Path root = real == null ? null : GitMenus.workingTreeOf(real);
        if (root == null) {
            return null;
        }
        List<String> names = new ArrayList<>();
        root.relativize(real.toPath()).forEach(part -> names.add(part.toString()));
        String path = String.join("/", names);
        return new Scope(root, path, name != null ? name : file.getName());
    }

    /** What the repository at {@code root} is called: as its folder. */
    private static String nameOf(Path root) {
        return root.getFileName() == null ? root.toString() : root.getFileName().toString();
    }

    private static File folderOf(Path root, String path) {
        return path.isEmpty() ? root.toFile() : root.resolve(path).toFile();
    }

    /**
     * What the history of the folder at {@code path} in the repository at {@code root} is of;
     * that of the whole repository for an empty path. Called as the folder, or as the project
     * whose folder it is, as one asked for in the Projects tree is. The folder is taken as it is
     * written: it is on the way to something the repository holds, and may be on no disk any more.
     */
    static Scope scopeOfFolder(Path root, String path) {
        File folder = folderOf(root, path);
        FileObject file = FileUtil.toFileObject(FileUtil.normalizeFile(folder));
        OpenProject project = file == null ? null : ProjectContext.projectOf(file);
        boolean isProject = project != null && folder.toPath().equals(GitMenus.folderOf(project));
        String name = isProject ? project.getDisplayName()
                : path.isEmpty() ? nameOf(root) : path.substring(path.lastIndexOf('/') + 1);
        return new Scope(root, path, name);
    }

    /**
     * The folders on the way to {@code path}, in the repository at {@code root}, that are between
     * its project and the sources it is in - {@code src/main/java} - by their way in the
     * repository; none for what is in no sources of a project that is open.
     */
    private static Set<String> sourceFolders(Path root, String path) {
        ProjectSourceRoots roots = Lookup.getDefault().lookup(ProjectSourceRoots.class);
        if (roots == null || path.isEmpty()) {
            return Set.of();
        }
        // What is there of it on the disk: the file, or the nearest folder left of one deleted.
        FileObject file = null;
        for (Path at = root.resolve(path); file == null && at != null && at.startsWith(root); at = at.getParent()) {
            file = FileUtil.toFileObject(FileUtil.normalizeFile(at.toFile()));
        }
        SourceRoot in = file == null ? null : roots.describe(file);
        OpenProject project = in == null ? null : ProjectContext.projectOf(in.root());
        File sources = in == null ? null : FileUtil.toFile(in.root());
        Path folder = project == null ? null : GitMenus.folderOf(project);
        if (sources == null || folder == null) {
            return Set.of();
        }
        return between(wayIn(root, real(folder.toFile()).toPath()), wayIn(root, real(sources).toPath()), path);
    }

    /** The way of {@code folder} in {@code root}; empty for the root, {@code null} outside it. */
    private static String wayIn(Path root, Path folder) {
        if (!folder.startsWith(root)) {
            return null;
        }
        List<String> names = new ArrayList<>();
        if (!folder.equals(root)) {
            root.relativize(folder).forEach(part -> names.add(part.toString()));
        }
        return String.join("/", names);
    }

    /**
     * The folders under {@code project} down to {@code sources}, that one too, each by its way:
     * what is left out of the way to {@code path}. None unless the path is inside the sources and
     * those inside the project: the folder a history is of is always said. A project that is not
     * in the repository - the repository is inside it - counts as its top.
     *
     * @param project the way of the folder of the project, or {@code null} for one outside
     * @param sources the way of the folder of the sources, or {@code null} for one outside
     */
    static Set<String> between(String project, String sources, String path) {
        String top = project == null ? "" : project;
        if (sources == null || sources.isEmpty() || !path.startsWith(sources + "/")
                || !(top.isEmpty() || sources.startsWith(top + "/"))) {
            return Set.of();
        }
        Set<String> between = new HashSet<>();
        for (int end = sources.length(); end > top.length(); end = sources.lastIndexOf('/', end - 1)) {
            between.add(sources.substring(0, end));
            if (sources.lastIndexOf('/', end - 1) < 0) {
                break;
            }
        }
        return between;
    }

    /** {@code file} as the disk has it, or as it is given where the disk cannot tell. */
    private static File real(File file) {
        try {
            return file.toPath().toRealPath().toFile();
        } catch (IOException | RuntimeException ex) {
            return file.getAbsoluteFile();
        }
    }

    /**
     * Opens the history of {@code scope}, or brings its tab to the front. Does nothing for
     * {@code null}, nor where there is no editor area to open it in, or one that shows no
     * document it is handed: no history is then read, and none is kept as open.
     * Must run on the JavaFX Application Thread.
     *
     * @return whether the history was handed to the editor area, which shows it in a later step
     */
    static boolean open(Scope scope) {
        return open(scope, null);
    }

    /**
     * As {@link #open(Scope)}, with the file or folder as it was asked for: the way to it the
     * project it is of may know it by, where that is not the way the disk has it - a project
     * opened through a link to its folder. {@code null} where none is known.
     */
    static boolean open(Scope scope, File asked) {
        ContentManager content = Lookup.getDefault().lookup(ContentManager.class);
        if (scope == null || content == null) {
            return false;
        }
        if (!content.opensDocuments()) {
            // Said once, for who wonders why nothing opens: an editor area that shows documents
            // and does not say so.
            if (!refusalLogged) {
                refusalLogged = true;
                LOG.log(Level.INFO, "No History is opened: {0} does not say that it opens documents "
                        + "(ContentManager.opensDocuments)", content.getClass().getName());
            }
            return false;
        }
        GitHistoryDocument open = OPEN.get(key(scope));
        if (open != null) {
            content.openDocument(open, null);
            return true;
        }
        List<Object> key = key(scope);
        GitHistoryDocument[] made = new GitHistoryDocument[1];
        made[0] = document(scope, asked, () -> OPEN.remove(key, made[0]));
        // Known here from now on, not from when its tab is there: asked for twice in a row, or
        // again while the session opens it, it is still opened once.
        OPEN.put(key, made[0]);
        try {
            content.openDocument(made[0], null);
        } catch (RuntimeException ex) {
            // No tab for it: not the one to bring to the front when asked for again.
            made[0].dispose();
            throw ex;
        }
        return true;
    }

    /** A document for the history of {@code scope}, which searches it at once. */
    static GitHistoryDocument document(Scope scope) {
        return document(scope, null, () -> { });
    }

    /** As {@link #document(Scope)}, with what to run when its tab is closed. */
    private static GitHistoryDocument document(Scope scope, File asked, Runnable onClose) {
        History history = history(scope);
        return new GitHistoryDocument(scope, title(scope), history.pane(), asked, () -> {
            // Closed with its tab, which closed the pane: the patch being written is given up,
            // and nothing more is told.
            history.actions().dispose();
            onClose.run();
        });
    }

    /**
     * The history of a scope as it is shown, in a tab of its own or as a view of the tab of a
     * file: its pane, and what goes on with its commits.
     *
     * @param pane the pane, which searches the history at once
     * @param actions what is done with a commit, and with what one left half way
     */
    record History(GitHistoryPane pane, GitCommitActions actions) {

        /** Shown again after it was out of sight: what was left half way may be over by now. */
        void shownAgain() {
            actions.refreshUnfinished();
        }

        /**
         * Closed with what shows it: the patch being written is given up, and what is being
         * read for the pane with it.
         */
        void close() {
            try {
                pane.dispose();
            } finally {
                actions.dispose();
            }
        }
    }

    /** The pane of the history of {@code scope}, with its actions, which searches it at once. */
    static History history(Scope scope) {
        return history(scope, false);
    }

    /**
     * As {@link #history(Scope)}.
     *
     * @param ofFile whether {@code scope} is a file whose history is shown in its editor tab:
     *        its commits over the diff of the one selected, see {@link GitHistoryPane#ofFile}
     */
    static History history(Scope scope, boolean ofFile) {
        GitHistoryPane pane = ofFile && !scope.path().isEmpty() ? GitHistoryPane.ofFile(scope.root(), scope.path())
                : new GitHistoryPane(scope.root(), scope.paths());
        // What an action did is shown: the history is searched again, and the Projects and Files
        // trees mark their files anew - a checkout or a cherry-pick leaves other files changed.
        GitCommitActions actions = new GitCommitActions(scope.root(),
                () -> GitStatusCache.getDefault().refresh(scope.root()), pane::search);
        if (pane.isOfFile()) {
            // All there is to search by - the options, the summary, the other files of a commit -
            // is in Show History, in a tab of its own.
            pane.setOnSearchHistory(() -> open(scope, scope.root().resolve(scope.path()).toFile()));
        }
        pane.setCommitActions(actions::actions);
        // A cherry-pick or a revert left half way is said above the commits, with what goes on
        // with it or gives it up: as the view opens, after each action, and when the view is
        // come back to - it may have been solved and committed elsewhere meanwhile.
        actions.setOnUnfinished(unfinished -> pane.setNotice(
                unfinished == null ? null : GitCommitActions.notice(unfinished),
                unfinished == null ? List.of() : actions.actions(unfinished)));
        actions.refreshUnfinished();
        pane.focusWithinProperty().subscribe(focused -> {
            if (focused) {
                actions.refreshUnfinished();
            }
        });
        // The folders on the way to what it is of, each with a history of its own: opened in its
        // own tab, or brought to the front, as one asked for anywhere else is.
        pane.setPathOpener(nameOf(scope.root()), path -> open(scopeOfFolder(scope.root(), path),
                folderOf(scope.root(), path)), sourceFolders(scope.root(), scope.path()));
        // As the last history was left: the summary or the diff, and how the diff is laid out.
        GitHistorySettings.attach(pane);
        return new History(pane, actions);
    }

    /**
     * The title of the tab of {@code scope}: "Show History - name", and the folder it is in while
     * another history that is open is called the same - a file of that name in another folder,
     * or another repository - so that the two are told apart. The folder by its name, not by the
     * way to it: a title is read at a glance. Where that is the title of another one still - the
     * same folders in two repositories - by the repository too, and at last by the whole way.
     */
    static String title(Scope scope) {
        String plain = NbBundle.getMessage(GitHistoryView.class, "Git.history.title", scope.name());
        // Every other history that is open: one called otherwise may have this very title too -
        // a file whose name ends as a folder is told after another.
        List<GitHistoryDocument> others = OPEN.values().stream().filter(other -> !other.scope().sameAs(scope)).toList();
        boolean sameName = others.stream().anyMatch(other -> other.scope().name().equals(scope.name()));
        if (!sameName && taken(plain, others)) {
            sameName = true;
        }
        if (!sameName) {
            return plain;
        }
        List<String> wheres = wheres(scope);
        for (String where : wheres) {
            String told = NbBundle.getMessage(GitHistoryView.class, "Git.history.title.where", scope.name(), where);
            if (!taken(told, others)) {
                return told;
            }
        }
        // The whole way to it is the title of another one still - a repository inside another
        // may spell the same - so by a number at last: whatever is open, no two are called the same.
        String last = wheres.get(wheres.size() - 1);
        for (int count = 2;; count++) {
            String told = NbBundle.getMessage(GitHistoryView.class, "Git.history.title.where", scope.name(),
                    last + " (" + count + ")");
            if (!taken(told, others)) {
                return told;
            }
        }
    }

    private static boolean taken(String title, List<GitHistoryDocument> others) {
        return others.stream().anyMatch(other -> title.equals(other.getTitle()));
    }

    /** Where {@code scope} is, from the least that may tell it apart to the whole way to it. */
    private static List<String> wheres(Scope scope) {
        int end = scope.path().lastIndexOf('/');
        String within = end < 0 ? "" : scope.path().substring(0, end);
        Path folder = scope.root().getFileName();
        String repository = folder == null ? scope.root().toString() : folder.toString();
        Path above = scope.root().getParent();
        String aboveName = above == null || above.getFileName() == null ? null : above.getFileName().toString();
        List<String> wheres = new ArrayList<>();
        // In the repository itself, that one; else the folder it is in.
        wheres.add(within.isEmpty() ? repository : within.substring(within.lastIndexOf('/') + 1));
        // The repository and the folders in it; and the folder the repository is in.
        wheres.add(within.isEmpty() ? (aboveName == null ? repository : aboveName + "/" + repository)
                : repository + "/" + within);
        if (aboveName != null && !within.isEmpty()) {
            wheres.add(aboveName + "/" + repository + "/" + within);
        }
        wheres.add(within.isEmpty() ? scope.root().toString() : scope.root() + "/" + within);
        return wheres;
    }

    /**
     * Opens the History tabs of the last session again, while what they were of is still a working
     * tree - and, for one that was of a project, while a project of it is open again.
     */
    @ServiceProvider(service = DocumentRestorer.class)
    public static final class Restorer implements DocumentRestorer {

        @Override
        public String id() {
            return RESTORER_ID;
        }

        @Override
        public void restore(String state) {
            VcsSubjects.Restored saved = VcsSubjects.restored(state);
            Scope scope = Scope.ofSaved(saved.state());
            if (scope != null && scope.root().equals(GitMenus.workingTreeOf(scope.root().toFile()))
                    && saved.opens(VcsSubjects.nearest(scope.root(), scope.path()))) {
                open(scope);
            }
        }
    }
}
