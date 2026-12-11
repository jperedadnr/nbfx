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

import java.nio.charset.Charset;
import java.nio.file.Path;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import org.netbeans.modules.nbfx.ide.diff.DiffPair;
import org.netbeans.modules.nbfx.ide.diff.DiffSource;
import org.netbeans.modules.nbfx.ide.vcs.GitHistory.Change;
import org.netbeans.modules.nbfx.ide.vcs.GitHistory.Commit;
import org.netbeans.modules.nbfx.ide.vcs.model.VcsChangeKind;
import org.openide.util.NbBundle;

/**
 * The two sides of what a commit did to a file, for a diff to show: the file as the commit left
 * it, on the right, and as it was before, on the left - in the first of the commits it follows,
 * which is the one the history lists the files of a merge against.
 * <p>
 * A file the commit added has nothing on the left, and one it deleted nothing on the right; a
 * file it moved or copied is compared with what it was moved or copied from. The first commit of
 * a repository follows none: every file of it is one added. Each side is headed by the name of
 * the file and the commit it is of.
 *
 * @since 1.9
 */
final class GitCommitDiff {

    private GitCommitDiff() {
    }

    /**
     * Reads the two sides of {@code change}, a change of {@code commit}, in the charset its file
     * has in the working tree, or the files beside it have. Reads the disk and runs git: not for
     * the FX thread.
     *
     * @throws CancellationException when {@code cancelled} answered {@code true}
     */
    static DiffPair pair(Path root, Commit commit, Change change, BooleanSupplier cancelled) {
        // Before the disk is read for the charset: one no longer wanted reads nothing.
        giveUpIf(cancelled);
        Charset now = GitDiff.workingCharset(root.resolve(change.path()));
        // What a file moved or copied was, where it was: the files beside it there may be kept
        // in another charset than those where it is now.
        Charset before = change.originalPath() == null ? now : GitDiff.workingCharset(root.resolve(change.originalPath()));
        return pair(root, commit, change, before, now, cancelled);
    }

    /**
     * As {@link #pair(Path, Commit, Change, BooleanSupplier)}, with the charset told.
     *
     * @param root the root of the working tree
     * @param working the charset the text of the file is in, in the working tree; a file git
     *        converts on checkout is read as it stores it
     * @param cancelled whether the diff is no longer wanted
     * @throws CancellationException when {@code cancelled} answered {@code true}
     */
    static DiffPair pair(Path root, Commit commit, Change change, Charset working, BooleanSupplier cancelled) {
        return pair(root, commit, change, working, working, cancelled);
    }

    /**
     * As {@link #pair(Path, Commit, Change, Charset, BooleanSupplier)}, with a charset for each
     * side: they differ for a file moved or copied between folders kept in different ones.
     *
     * @param workingBefore the charset of the text the left side is of, where it was
     * @param working the charset of the text the right side is of
     */
    static DiffPair pair(Path root, Commit commit, Change change, Charset workingBefore, Charset working,
            BooleanSupplier cancelled) {
        String parent = commit.parents().isEmpty() ? null : commit.parents().get(0);
        String before = change.originalPath() != null ? change.originalPath() : change.path();
        // Not asked of git where the change itself says there is nothing: added to the commit
        // before, or gone with this one.
        giveUpIf(cancelled);
        GitContent from = parent == null || change.kind() == VcsChangeKind.ADDED ? new GitContent.Missing()
                : read(root, parent, before, workingBefore, cancelled);
        // Between the two: the other side is not read for a diff given up meanwhile.
        giveUpIf(cancelled);
        GitContent to = change.kind() == VcsChangeKind.DELETED ? new GitContent.Missing()
                : read(root, commit.id(), change.path(), working, cancelled);
        // A side the file is not on is of no commit: the commit named would be one without it.
        DiffSource left = GitDiff.source(title(before, from instanceof GitContent.Missing ? null : parent),
                name(before), from).withPath(before);
        DiffSource right = GitDiff.source(title(change.path(), to instanceof GitContent.Missing ? null : commit.id()),
                name(change.path()), to).withPath(change.path());
        return new DiffPair(left, right, GitDiff.modeNote(root, from, to, false, cancelled));
    }

    /**
     * The two sides of a file as a commit left it and as it is now: the file of {@code change}
     * in {@code commit} on the left, and the file at {@code current} in the working tree on the
     * right, as NetBeans' Diff to Current. A file the commit deleted has nothing on the left, and
     * one that is no longer on disk nothing on the right. The file on disk is edited in the diff,
     * as the working tree is in the Diff view. Reads the disk and runs git: not for
     * the FX thread.
     *
     * @param current the path of the file now, relative to {@code root}
     * @throws CancellationException when {@code cancelled} answered {@code true}
     */
    static DiffPair toCurrent(Path root, Commit commit, Change change, String current, BooleanSupplier cancelled) {
        giveUpIf(cancelled);
        Charset now = GitDiff.workingCharset(root.resolve(current));
        Charset then = change.path().equals(current) ? now : GitDiff.workingCharset(root.resolve(change.path()));
        giveUpIf(cancelled);
        GitContent from = change.kind() == VcsChangeKind.DELETED ? new GitContent.Missing()
                : read(root, commit.id(), change.path(), then, cancelled);
        giveUpIf(cancelled);
        GitContent to = GitContentReader.workingTree(root.resolve(current), now, GitDiff.MOST_BYTES, cancelled);
        DiffSource left = GitDiff.source(title(change.path(), from instanceof GitContent.Missing ? null : commit.id()),
                name(change.path()), from).withPath(change.path());
        // The file itself, to edit in the diff: what is typed there is typed in its Source too.
        DiffSource right = GitDiff.workingTree(NbBundle.getMessage(GitCommitDiff.class, "Git.history.diff.current"),
                root, name(current), current, to);
        return new DiffPair(left, right, GitDiff.modeNote(root, from, to, true, cancelled));
    }

    private static void giveUpIf(BooleanSupplier cancelled) {
        if (cancelled.getAsBoolean()) {
            throw new CancellationException();
        }
    }

    private static GitContent read(Path root, String revision, String path, Charset working,
            BooleanSupplier cancelled) {
        Charset stored = GitClient.storedCharset(root, path, working, revision, cancelled);
        return GitContentReader.revision(root, revision, path, stored, GitDiff.MOST_BYTES, cancelled);
    }

    /** The heading of a side: the name of the file and the commit it is of, or the name alone of none. */
    static String title(String path, String revision) {
        return revision == null ? name(path)
                : NbBundle.getMessage(GitCommitDiff.class, "Git.history.diff.side", name(path), GitHistory.shortId(revision));
    }

    private static String name(String path) {
        return path.substring(path.lastIndexOf('/') + 1);
    }
}
