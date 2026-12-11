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
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import javafx.scene.Node;
import org.netbeans.api.nbfx.editor.FileIconProvider;
import org.netbeans.api.nbfx.editor.SavedDocument;
import org.netbeans.api.queries.FileEncodingQuery;
import org.netbeans.modules.nbfx.ide.diff.DiffEntry;
import org.netbeans.modules.nbfx.ide.diff.DiffMode;
import org.netbeans.modules.nbfx.ide.diff.DiffPair;
import org.netbeans.modules.nbfx.ide.diff.DiffProvider;
import org.netbeans.modules.nbfx.ide.diff.DiffSource;
import org.netbeans.modules.nbfx.ide.diff.DiffView;
import org.netbeans.modules.nbfx.ide.vcs.model.VcsChangeKind;
import org.netbeans.modules.nbfx.ide.vcs.model.VcsCompareMode;
import org.netbeans.modules.nbfx.ide.vcs.model.VcsFileStatus;
import org.netbeans.modules.nbfx.ide.vcs.model.VcsStatus;
import org.netbeans.spi.nbfx.editor.DocumentRestorer;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.util.Lookup;
import org.openide.util.NbBundle;
import org.openide.util.NbPreferences;
import org.openide.util.lookup.ServiceProvider;

/**
 * Git &#9656; Diff: shows what changed in a file, or in the files of a folder, in a diff tab. The
 * tab compares the last commit, the index and the working tree two by two, as the Git window does:
 * {@code HEAD} with the working tree at first, or the way asked for. Of a folder it lists the files
 * that differ, to choose from; of a file, that file alone, as NetBeans does.
 * <p>
 * Whatever is compared, both sides are read off the FX thread and by the same rules - no more than
 * {@link #MOST_BYTES}, no binary file, no bytes that are no text in the charset of the file - into
 * the snapshots the diff view shows and compares. A file that is on one side only is missing on
 * the other, which is not the same as empty; a file that was renamed is compared with what it was
 * called in the commit; a side that cannot be compared says why in the diff itself.
 *
 * @since 1.4
 */
final class GitDiff {

    private static final String KEY_MODE = "diff.mode";
    /** The largest file compared: beyond it a diff side by side is of no use, and slow to make. */
    static final long MOST_BYTES = 8L << 20;

    /** The two sides of the diff of a file between the last commit and the working tree, as read. */
    record Sides(DiffSource head, DiffSource workingTree) {
    }

    private GitDiff() {
    }

    /** The id of {@link Restorer}. */
    static final String RESTORER_ID = "git-diff";

    /**
     * What opens again the diff of the file or the folder at {@code target}, comparing as
     * {@code mode}: the mode, whether it is of one file, and the path, each on a line.
     */
    static String state(VcsCompareMode mode, boolean single, Path target) {
        return state(mode, single, target, null);
    }

    /**
     * As {@link #state(VcsCompareMode, boolean, Path)}, with the file shown: its path in the
     * repository goes first of all, on a line of its own after {@code at:}, so that the path of
     * what the diff is of stays the last and whole. A diff of one file shows no other:
     * {@code selected} is left out of its state, which is the same whatever is given here.
     */
    static String state(VcsCompareMode mode, boolean single, Path target, String selected) {
        String state = mode.name() + "\n" + (single ? "file" : "folder") + "\n" + target;
        // A path with a line break is left out: the diff opens at its first file. So is that of
        // a diff of one file, which shows no other: its state is the same however it is told.
        return single || selected == null || selected.contains("\n") ? state : SELECTED + selected + "\n" + state;
    }

    /** What starts a state that names the file shown. */
    private static final String SELECTED = "at:";

    /**
     * Opens the diff saved as {@code state}, if what it was of is still in a working tree - and,
     * for a diff that was of a project, if a project of it is open again. Must run on the FX thread.
     *
     * @return whether it was opened: not for a state that is of no diff any more, nor when there
     *         is no editor area to open it in
     */
    static boolean restore(String state) {
        VcsSubjects.Restored restored = VcsSubjects.restored(state);
        Saved saved = read(restored.state());
        if (saved == null) {
            return false;
        }
        Path target = saved.root().resolve(saved.path());
        if (!restored.opens(VcsSubjects.nearest(saved.root(), saved.path()))) {
            return false;
        }
        FileObject file = FileUtil.toFileObject(target.toFile());
        String name = target.getFileName() == null ? target.toString() : target.getFileName().toString();
        return open(saved.root(), saved.path(), saved.single(), name, file == null ? null : icon(file), saved.mode(),
                saved.selected());
    }

    /**
     * What a state is of.
     *
     * @param root the working tree
     * @param path the path in it of the file or the folder the diff is of
     * @param single whether it is of one file
     * @param mode how it compares
     * @param selected the path of the file it shows, or {@code null}: always {@code null} for a
     *        diff of one file, whatever its state names
     */
    record Saved(Path root, String path, boolean single, VcsCompareMode mode, String selected) {
    }

    /** What {@code state} is of, or {@code null} when it is not read whole or is of nothing in a working tree any more. */
    static Saved read(String state) {
        String selected = null;
        if (state.startsWith(SELECTED) && state.indexOf('\n') > 0) {
            selected = state.substring(SELECTED.length(), state.indexOf('\n'));
            state = state.substring(state.indexOf('\n') + 1);
        }
        String[] lines = state.split("\n", 3);
        if (lines.length < 3) {
            return null;
        }
        VcsCompareMode mode;
        try {
            mode = VcsCompareMode.valueOf(lines[0]);
        } catch (IllegalArgumentException ex) {
            return null;
        }
        // The path is the last of the three, and whole: with the line breaks a name may have.
        if (!"file".equals(lines[1]) && !"folder".equals(lines[1])) {
            return null;
        }
        boolean single = "file".equals(lines[1]);
        Path target;
        try {
            target = Path.of(lines[2]);
        } catch (InvalidPathException ex) {
            return null;
        }
        if (!target.isAbsolute()) {
            return null;
        }
        if (single && Files.isDirectory(target, LinkOption.NOFOLLOW_LINKS)) {
            // What was a file is a folder by now: not the diff that was saved. A link to a folder
            // is a file to git, and its diff is restored.
            return null;
        }
        // A file may be gone - deleted, its diff shows what it held - but not its folder.
        Path folder = single ? target.getParent() : target;
        // Told from the .git entry of a parent, as the menu that leads to a diff does.
        Path root = folder == null || !folder.toFile().isDirectory() ? null
                : GitMenus.workingTreeOf(folder.toFile());
        if (root == null) {
            return null;
        }
        // Of one file, there is no other to be at: what such a diff is saved as names none.
        return new Saved(root, root.relativize(target).toString().replace(File.separatorChar, '/'), single, mode,
                single ? null : selected);
    }

    /** Opens the Git diffs of the last session again. */
    @ServiceProvider(service = DocumentRestorer.class)
    public static final class Restorer implements DocumentRestorer {

        @Override
        public String id() {
            return RESTORER_ID;
        }

        @Override
        public void restore(String state) {
            GitDiff.restore(state);
        }
    }

    /** The way the diff last shown compared: what the next one opened from a menu compares as. */
    static VcsCompareMode lastMode() {
        try {
            return VcsCompareMode.valueOf(NbPreferences.forModule(GitDiff.class)
                    .get(KEY_MODE, VcsCompareMode.HEAD_VS_WORKING_TREE.name()));
        } catch (IllegalArgumentException ex) {
            return VcsCompareMode.HEAD_VS_WORKING_TREE;
        }
    }

    /** Whether a diff can be opened for {@code file}: a file or a folder on disk in a working tree. */
    static boolean canDiff(FileObject file) {
        return file != null && FileUtil.toFile(file) != null && GitMenus.inWorkingTree(file);
    }

    /**
     * Opens the diff of {@code file}, comparing as the diff last shown did - the last commit with
     * the working tree at first. Nothing for a file that is in no working tree. Must run on the FX
     * thread.
     */
    static void open(FileObject file) {
        File onDisk = file == null ? null : FileUtil.toFile(file);
        File folder = onDisk == null ? null : file.isData() ? onDisk.getParentFile() : onDisk;
        Path root = folder == null ? null : GitMenus.workingTreeOf(folder);
        if (root == null) {
            return;
        }
        String path = root.relativize(onDisk.toPath()).toString().replace(File.separatorChar, '/');
        open(root, path, file.isData(), file.getNameExt(), icon(file), lastMode(), null);
    }

    /**
     * Opens the diff of the file at {@code path} of the repository at {@code root} - one that may
     * be gone from disk - comparing as {@code mode}. Must run on the FX thread.
     */
    static void open(Path root, String path, String name, Node icon, VcsCompareMode mode) {
        open(root, path, true, name, icon, mode, null);
    }

    private static boolean open(Path root, String path, boolean single, String name, Node icon, VcsCompareMode mode,
            String selected) {
        Provider provider = new Provider(root, path, single);
        return DiffView.open(root.resolve(path), name, icon, provider, provider.mode(mode), selected);
    }

    /**
     * What the table of a diff says of {@code file} compared as {@code mode}: how it is changed in
     * that comparison - and, of the last commit with the working tree, in the index and in the
     * working tree, as NetBeans does, with a dash where it is not: "Added/-", "-/Modified".
     */
    static String statusText(VcsFileStatus file, VcsCompareMode mode) {
        if (file == null) {
            return "";
        }
        if (file.conflicted()) {
            return GitStatusPane.label(VcsChangeKind.CONFLICTED);
        }
        if (mode == VcsCompareMode.HEAD_VS_WORKING_TREE) {
            return NbBundle.getMessage(GitDiff.class, "Git.status.pair", kindText(file.staged()),
                    kindText(file.unstaged()));
        }
        return file.change(mode).map(GitDiff::kindText).orElse("");
    }

    /** As the Git window names a change; what stands for none, where there is none. */
    private static String kindText(VcsChangeKind kind) {
        return kind == null ? message("Git.status.none") : GitStatusPane.label(kind);
    }

    /**
     * The files of {@code status} that differ in {@code mode} in the folder at {@code scope} - a
     * path relative to the repository root, empty for the root itself - or below it, by path.
     */
    static List<VcsFileStatus> changedWithin(VcsStatus status, String scope, VcsCompareMode mode) {
        String prefix = scope.isEmpty() ? "" : scope + "/";
        // As the mode sees them: what the status view lists in it, under the paths it lists them.
        return status.files(mode).stream()
                .filter(file -> file.path(mode).startsWith(prefix)
                        // Moved out of the folder: gone from it, which is a change of the folder.
                        || mode != VcsCompareMode.INDEX_VS_WORKING_TREE && headPath(file, mode).startsWith(prefix))
                .sorted(Comparator.comparing(file -> file.path(mode)))
                .toList();
    }

    /**
     * Where the last commit has the file {@code mode} lists as {@code file}: under the name it
     * was renamed from, for a renamed one. A copy is a new file, with nothing in the last commit
     * to compare it to, whatever it was copied from.
     */
    static String headPath(VcsFileStatus file, VcsCompareMode mode) {
        boolean renamed = file.staged() == VcsChangeKind.RENAMED || file.unstaged() == VcsChangeKind.RENAMED;
        return renamed && file.originalPath() != null ? file.originalPath() : file.path(mode);
    }

    /** How a diff view colours a file changed as {@code kind}. */
    static DiffEntry.Kind entryKind(VcsChangeKind kind) {
        return kind == null ? DiffEntry.Kind.OTHER : switch (kind) {
            case ADDED, COPIED, UNTRACKED -> DiffEntry.Kind.ADDED;
            case MODIFIED, RENAMED, TYPE_CHANGED -> DiffEntry.Kind.MODIFIED;
            case DELETED -> DiffEntry.Kind.DELETED;
            case CONFLICTED -> DiffEntry.Kind.CONFLICTED;
        };
    }

    /** What the diff tab of one file, or of a folder, of a repository shows. */
    static final class Provider implements DiffProvider {

        private final Path root;
        private final String scope;
        private final boolean single;
        /** The ways to compare, by what they compare, in the order they are offered in. */
        private final Map<VcsCompareMode, DiffMode> modes = new EnumMap<>(VcsCompareMode.class);

        Provider(Path root, String scope, boolean single) {
            this.root = root;
            this.scope = scope;
            this.single = single;
            for (VcsCompareMode mode : VcsCompareMode.values()) {
                String icon = modeIcon(mode);
                modes.put(mode, new DiffMode(mode.name(), message("Git.mode." + mode.name()), () -> GitIcons.view(icon)));
            }
        }

        private static String modeIcon(VcsCompareMode mode) {
            return switch (mode) {
                case HEAD_VS_WORKING_TREE -> GitIcons.HEAD_VS_WORKING_TREE;
                case HEAD_VS_INDEX -> GitIcons.HEAD_VS_INDEX;
                case INDEX_VS_WORKING_TREE -> GitIcons.INDEX_VS_WORKING_TREE;
            };
        }

        DiffMode mode(VcsCompareMode mode) {
            return modes.get(mode);
        }

        @Override
        public List<DiffMode> modes() {
            return List.copyOf(modes.values());
        }

        /** The diff of one file is of that file: no table to choose it from. */
        @Override
        public boolean listed() {
            return !single;
        }

        /** The mode the user chose is the one the next diff opened from a menu compares as. */
        @Override
        public void modeChosen(DiffMode chosen) {
            NbPreferences.forModule(GitDiff.class).put(KEY_MODE, chosen.id());
        }

        @Override
        public SavedDocument savedState(DiffMode chosen) {
            return savedState(chosen, (String) null);
        }

        @Override
        public SavedDocument savedState(DiffMode chosen, String location) {
            // Of a project when an open one has what it is of: not opened again while that project is not.
            return new SavedDocument(RESTORER_ID, VcsSubjects.saved(state(VcsCompareMode.valueOf(chosen.id()), single,
                    root.resolve(scope), single ? null : location), VcsSubjects.inOpenProject(subject())));
        }

        /** The file or folder the diff is of, or once it is deleted the nearest folder still there. */
        @Override
        public FileObject subject() {
            return VcsSubjects.nearest(root, scope);
        }

        @Override
        public List<DiffEntry> entries(DiffMode chosen, BooleanSupplier cancelled) throws IOException {
            VcsCompareMode mode = VcsCompareMode.valueOf(chosen.id());
            VcsStatus status = GitClient.status(root, cancelled);
            if (single) {
                // The file asked for, changed in this mode or not: the same on both sides then.
                VcsFileStatus file = status.files(mode).stream()
                        .filter(changed -> changed.path(mode).equals(scope)).findFirst().orElse(null);
                return List.of(entry(scope, file, mode));
            }
            return changedWithin(status, scope, mode).stream().map(file -> entry(file.path(mode), file, mode)).toList();
        }

        private DiffEntry entry(String path, VcsFileStatus file, VcsCompareMode mode) {
            String name = path.substring(path.lastIndexOf('/') + 1);
            VcsChangeKind kind = file == null ? null : file.change(mode).orElse(null);
            // A renamed file is in the last commit under its old name; a copied one is not in it.
            String committed = file == null ? path : headPath(file, mode);
            return new DiffEntry(name, path, statusText(file, mode),
                    entryKind(kind), () -> fileIcon(path),
                    cancelled -> {
                        // Not wanted before it starts: neither git nor the disk is asked anything.
                        if (cancelled.getAsBoolean()) {
                            throw new CancellationException();
                        }
                        return pair(root, path, committed, mode, workingCharset(root.resolve(path)), cancelled);
                    });
        }

        /** The icon of the file on disk; none for one that is gone. */
        private Node fileIcon(String path) {
            File onDisk = root.resolve(path).toFile();
            FileObject file = onDisk.isFile() ? FileUtil.toFileObject(onDisk) : null;
            return file == null ? null : icon(file);
        }
    }

    /**
     * The charset the text of {@code file} is in, in the working tree: the one the editor reads it
     * in. A file that is gone - deleted, or only in the index - is taken to be in the charset the
     * files beside it are in: what its project says of the nearest folder that is still there,
     * and UTF-8 when nothing says. May read the disk: not for the FX thread.
     */
    static Charset workingCharset(Path file) {
        for (Path at = file; at != null; at = at.getParent()) {
            File onDisk = at.toFile();
            if (at == file ? onDisk.isFile() : onDisk.isDirectory()) {
                FileObject found = FileUtil.toFileObject(onDisk);
                return found == null ? StandardCharsets.UTF_8 : FileEncodingQuery.getEncoding(found);
            }
        }
        return StandardCharsets.UTF_8;
    }

    /**
     * Reads the two sides of the diff of a file as {@code mode} compares them. Reads the disk and
     * runs git: not for the FX thread.
     *
     * @param root the root of the working tree
     * @param path the path of the file relative to {@code root}, with {@code /} between its folders
     * @param headPath its path in the last commit: {@code path}, or where it was renamed from
     * @param mode which two of the last commit, the index and the working tree are compared
     * @param working the charset of its text in the working tree
     * @param cancelled whether the diff is no longer wanted
     * @throws CancellationException when {@code cancelled} answered {@code true}
     */
    static DiffPair pair(Path root, String path, String headPath, VcsCompareMode mode, Charset working,
            BooleanSupplier cancelled) {
        String name = path.substring(path.lastIndexOf('/') + 1);
        boolean fromIndex = mode == VcsCompareMode.INDEX_VS_WORKING_TREE;
        boolean toIndex = mode == VcsCompareMode.HEAD_VS_INDEX;
        GitContent from = fromIndex ? index(root, path, working, cancelled) : head(root, headPath, working, cancelled);
        GitContent to = toIndex ? index(root, path, working, cancelled)
                : GitContentReader.workingTree(root.resolve(path), working, MOST_BYTES, cancelled);
        DiffSource left = source(message(fromIndex ? "Git.diff.index" : "Git.diff.head"), name, from)
                .withPath(fromIndex ? path : headPath);
        DiffSource right = toIndex ? source(message("Git.diff.index"), name, to).withPath(path)
                : workingTree(root, name, path, to);
        return new DiffPair(left, right, modeNote(root, from, to, !toIndex, cancelled));
    }

    /**
     * What to say of the modes of the two sides when they differ - a file made one that can be
     * run, or a link - which their texts do not show; {@code null} when they are the same or one
     * is not known. The mode of a file on disk counts only where git counts it.
     */
    static String modeNote(Path root, GitContent from, GitContent to, boolean onDisk, BooleanSupplier cancelled) {
        if (!(from instanceof GitContent.Text before) || !(to instanceof GitContent.Text after)
                || before.mode() == null || after.mode() == null || before.mode().equals(after.mode())) {
            return null;
        }
        if (onDisk && !GitContentReader.LINK_MODE.equals(before.mode())
                && !GitContentReader.LINK_MODE.equals(after.mode()) && !GitClient.tracksFileMode(root, cancelled)) {
            // core.fileMode is off: whether the file can be run is not a change to git.
            return null;
        }
        return NbBundle.getMessage(GitDiff.class, "Git.diff.mode", before.mode(), after.mode());
    }

    /** The two sides of the diff of {@code file} between the last commit and the working tree; see {@link #pair}. */
    static Sides sides(Path root, Path file, String path, String headPath, Charset working,
            BooleanSupplier cancelled) {
        DiffPair pair = pair(root, path, headPath, VcsCompareMode.HEAD_VS_WORKING_TREE, working, cancelled);
        return new Sides(pair.left(), pair.right());
    }

    /** What the last commit has of the file: in the charset git stores it in. */
    private static GitContent head(Path root, String path, Charset working, BooleanSupplier cancelled) {
        Charset stored = GitClient.storedCharset(root, path, working, true, cancelled);
        return GitClient.headContent(root, path, stored, MOST_BYTES, cancelled);
    }

    /** What the index has of the file: what the next commit takes. */
    private static GitContent index(Path root, String path, Charset working, BooleanSupplier cancelled) {
        Charset stored = GitClient.storedCharset(root, path, working, false, cancelled);
        return GitClient.indexContent(root, path, stored, MOST_BYTES, cancelled);
    }

    /**
     * The working tree side: the file itself, to edit in the diff, when it is a file with a text
     * on disk - not a link, which is where it points to and not what is there - and else what
     * there is to show of it.
     */
    private static DiffSource workingTree(Path root, String name, String path, GitContent content) {
        return workingTree(message("Git.diff.workingTree"), root, name, path, content);
    }

    /** As {@link #workingTree(Path, String, String, GitContent)}, under the heading {@code title}. */
    static DiffSource workingTree(String title, Path root, String name, String path, GitContent content) {
        if (content instanceof GitContent.Text text && !GitContentReader.LINK_MODE.equals(text.mode())) {
            File onDisk = root.resolve(path).toFile();
            FileObject file = onDisk.isFile() ? FileUtil.toFileObject(onDisk) : null;
            if (file != null) {
                return DiffSource.editable(title, file, text.text()).withPath(path);
            }
        }
        return source(title, name, content).withPath(path);
    }

    /** The side of a diff for {@code content}: its text, no file, or why it cannot be compared. */
    static DiffSource source(String title, String name, GitContent content) {
        if (content instanceof GitContent.Text text) {
            return DiffSource.of(title, name, text.text());
        }
        String problem = problem(content);
        return problem == null ? DiffSource.missing(title, name) : DiffSource.unreadable(title, name, problem);
    }

    /**
     * Why {@code content} is no text to compare, for the user to read; {@code null} for content
     * that is one, or that is not there.
     */
    static String problem(GitContent content) {
        return switch (content) {
            case GitContent.Text text -> null;
            case GitContent.Missing missing -> null;
            case GitContent.Binary binary -> message("Git.diff.binary");
            case GitContent.TooLarge large -> NbBundle.getMessage(GitDiff.class, "Git.diff.tooLarge", large.size(),
                    large.limit());
            case GitContent.Unmerged unmerged -> message("Git.diff.unmerged");
            case GitContent.NotAFile other -> message("Git.diff.notAFile");
            case GitContent.Malformed malformed -> NbBundle.getMessage(GitDiff.class, "Git.diff.malformed",
                    malformed.charset());
            case GitContent.Failed failed -> failed.message().isBlank() ? message("Git.diff.unreadable")
                    : failed.message();
        };
    }

    private static Node icon(FileObject file) {
        FileIconProvider icons = Lookup.getDefault().lookup(FileIconProvider.class);
        return icons == null ? null : icons.createIcon(file);
    }

    private static String message(String key) {
        return NbBundle.getMessage(GitDiff.class, key);
    }
}
