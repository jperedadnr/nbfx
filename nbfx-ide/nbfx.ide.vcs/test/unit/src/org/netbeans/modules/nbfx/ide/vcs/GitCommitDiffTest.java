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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CancellationException;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.netbeans.modules.nbfx.ide.diff.DiffPair;
import org.netbeans.modules.nbfx.ide.vcs.GitHistory.Change;
import org.netbeans.modules.nbfx.ide.vcs.GitHistory.Commit;
import org.netbeans.modules.nbfx.ide.vcs.GitHistory.Criteria;
import org.netbeans.modules.nbfx.ide.vcs.model.VcsChangeKind;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

/**
 * Reads what the commits of a real repository have of a file, and the two sides of what a commit
 * did to one, through the {@code git} command line. Skipped where git is not installed.
 * <p>
 * The repository has, the newest first: {@code merge} (of the branch {@code side}, which added
 * {@code side.txt}), {@code second} (which changed {@code a.txt}, moved {@code b.txt} to
 * {@code docs/moved.txt}, deleted {@code gone.txt} and added {@code new.txt} and an image),
 * {@code side} and {@code first}.
 */
public class GitCommitDiffTest {

    private static final long LIMIT = 1 << 20;

    @Rule
    public final TemporaryFolder temp = new TemporaryFolder();

    private Path root;
    private Commit merge;
    private Commit second;
    private Commit first;

    @Before
    public void createRepository() throws Exception {
        Assume.assumeTrue("git is not installed", GitRefsTest.gitAvailable());
        root = temp.newFolder("repo").toPath();
        git("init", "--quiet", "--initial-branch=main");
        // The test must not depend on the machine's configuration.
        git("config", "user.name", "nbfx test");
        git("config", "user.email", "test@example.invalid");
        git("config", "commit.gpgsign", "false");
        git("config", "core.autocrlf", "false");
        write("a.txt", "one\ntwo\nthree\n");
        write("b.txt", "kept as it is\nwhen it is moved\n");
        write("gone.txt", "not for long\n");
        git("add", "-A");
        git("commit", "--quiet", "-m", "first");
        git("checkout", "--quiet", "-b", "side");
        write("side.txt", "side\n");
        git("add", "-A");
        git("commit", "--quiet", "-m", "side");
        git("checkout", "--quiet", "main");
        write("a.txt", "one\n2\nthree\nfour\n");
        Files.createDirectories(root.resolve("docs"));
        git("mv", "b.txt", "docs/moved.txt");
        git("rm", "--quiet", "gone.txt");
        write("new.txt", "new\n");
        Files.write(root.resolve("image.bin"), new byte[] {1, 0, 2, 0, 3});
        git("add", "-A");
        git("commit", "--quiet", "-m", "second");
        git("merge", "--quiet", "--no-ff", "side", "-m", "merge");
        List<Commit> commits = GitLog.read(root, Criteria.of(List.of())).commits();
        assertEquals(List.of("merge", "second", "side", "first"), commits.stream().map(Commit::summary).toList());
        merge = commits.get(0);
        second = commits.get(1);
        first = commits.get(3);
    }

    @Test
    public void aFileIsReadAsACommitHasIt() throws Exception {
        assertEquals("one\ntwo\nthree\n", text(GitContentReader.revision(root, first.id(), "a.txt", UTF_8, LIMIT, () -> false)));
        assertEquals("one\n2\nthree\nfour\n", text(GitContentReader.revision(root, second.id(), "a.txt", UTF_8, LIMIT, () -> false)));
        // By whatever names the commit: the one before, a branch.
        assertEquals("one\ntwo\nthree\n", text(GitContentReader.revision(root, second.id() + "^", "a.txt", UTF_8, LIMIT, () -> false)));
        assertEquals("side\n", text(GitContentReader.revision(root, "side", "side.txt", UTF_8, LIMIT, () -> false)));
        // Where it was then, and not where it is now; and not where it was not yet.
        assertEquals("kept as it is\nwhen it is moved\n",
                text(GitContentReader.revision(root, first.id(), "b.txt", UTF_8, LIMIT, () -> false)));
        assertTrue(GitContentReader.revision(root, first.id(), "docs/moved.txt", UTF_8, LIMIT, () -> false)
                instanceof GitContent.Missing);
        assertTrue(GitContentReader.revision(root, second.id(), "gone.txt", UTF_8, LIMIT, () -> false)
                instanceof GitContent.Missing);
        assertTrue(GitContentReader.revision(root, second.id(), "image.bin", UTF_8, LIMIT, () -> false)
                instanceof GitContent.Binary);
        assertTrue(GitContentReader.revision(root, second.id(), "docs", UTF_8, LIMIT, () -> false)
                instanceof GitContent.NotAFile);
        assertTrue(GitContentReader.revision(root, second.id(), "a.txt", UTF_8, 3, () -> false)
                instanceof GitContent.TooLarge);
    }

    @Test
    public void aCommitThatIsNoneIsAFailureAndNotAFileThatIsNotThere() throws Exception {
        // No such commit, the one before the first, and what would be taken for an option.
        for (String revision : List.of("0123456789012345678901234567890123456789", first.id() + "^", "--all", " ")) {
            GitContent none = GitContentReader.revision(root, revision, "a.txt", UTF_8, LIMIT, () -> false);
            assertTrue(revision + ": " + none, none instanceof GitContent.Failed);
        }
        assertThrows(CancellationException.class,
                () -> GitContentReader.revision(root, first.id(), "a.txt", UTF_8, LIMIT, () -> true));
    }

    @Test
    public void aFileAsACommitLeftItIsComparedWithTheFileAsItIsNow() throws Exception {
        write("a.txt", "one\n2\nthree\nfour\nnot committed\n");

        DiffPair toCurrent = GitCommitDiff.toCurrent(root, first, change(first, "a.txt"), "a.txt", () -> false);

        // The commit on the left, by its name; the file on disk on the right, to edit there.
        assertEquals("a.txt (" + first.shortId() + ")", toCurrent.left().title());
        assertEquals("one\ntwo\nthree\n", toCurrent.left().text());
        assertEquals("Current File", toCurrent.right().title());
        assertEquals("one\n2\nthree\nfour\nnot committed\n", toCurrent.right().text());
        assertEquals("a.txt", toCurrent.right().path());
        assertTrue(toCurrent.right().isEditable());
        assertFalse(toCurrent.left().isEditable());

        // A file that is no longer on disk has nothing on the right, and is given up as the rest.
        DiffPair gone = GitCommitDiff.toCurrent(root, first, change(first, "gone.txt"), "gone.txt", () -> false);
        assertEquals("not for long\n", gone.left().text());
        assertNull(gone.right().text());
        assertThrows(CancellationException.class,
                () -> GitCommitDiff.toCurrent(root, first, change(first, "a.txt"), "a.txt", () -> true));
    }

    @Test
    public void theTwoSidesOfAChangeAreTheFileBeforeAndAfterTheCommit() throws Exception {
        DiffPair changed = GitCommitDiff.pair(root, second, change(second, "a.txt"), UTF_8, () -> false);

        // Each side by the name of the file and the commit it is of.
        assertEquals("a.txt (" + first.shortId() + ")", changed.left().title());
        assertEquals("a.txt (" + second.shortId() + ")", changed.right().title());
        assertEquals("one\ntwo\nthree\n", changed.left().text());
        assertEquals("one\n2\nthree\nfour\n", changed.right().text());
        assertEquals("a.txt", changed.left().path());
        assertEquals("a.txt", changed.right().path());
        // Only shown: there is nothing to edit in what a commit has.
        assertFalse(changed.left().isEditable() || changed.right().isEditable());
        assertNull(changed.note());
    }

    @Test
    public void aFileAddedHasNothingBeforeAndOneDeletedNothingAfter() throws Exception {
        Change added = change(second, "new.txt");
        assertEquals(VcsChangeKind.ADDED, added.kind());
        DiffPair ofAdded = GitCommitDiff.pair(root, second, added, UTF_8, () -> false);
        assertTrue(ofAdded.left().isMissing());
        // Of no commit: the one before had no such file.
        assertEquals("new.txt", ofAdded.left().title());
        assertEquals("new.txt (" + second.shortId() + ")", ofAdded.right().title());
        assertEquals("new\n", ofAdded.right().text());

        Change deleted = change(second, "gone.txt");
        assertEquals(VcsChangeKind.DELETED, deleted.kind());
        DiffPair ofDeleted = GitCommitDiff.pair(root, second, deleted, UTF_8, () -> false);
        assertEquals("not for long\n", ofDeleted.left().text());
        assertTrue(ofDeleted.right().isMissing());
        assertEquals("gone.txt (" + first.shortId() + ")", ofDeleted.left().title());
        assertEquals("gone.txt", ofDeleted.right().title());

        // The first commit follows none: all of it is added, and its left side is of no commit.
        DiffPair ofFirst = GitCommitDiff.pair(root, first, change(first, "a.txt"), UTF_8, () -> false);
        assertTrue(ofFirst.left().isMissing());
        assertEquals("a.txt", ofFirst.left().title());
        assertEquals("a.txt (" + first.shortId() + ")", ofFirst.right().title());
        assertEquals("one\ntwo\nthree\n", ofFirst.right().text());
    }

    @Test
    public void aFileMovedIsComparedWithWhatItWasWhereItWas() throws Exception {
        Change moved = change(second, "docs/moved.txt");
        assertEquals(new Change(VcsChangeKind.RENAMED, "docs/moved.txt", "b.txt"), moved);

        DiffPair pair = GitCommitDiff.pair(root, second, moved, UTF_8, () -> false);

        assertEquals("b.txt (" + first.shortId() + ")", pair.left().title());
        assertEquals("moved.txt (" + second.shortId() + ")", pair.right().title());
        assertEquals("b.txt", pair.left().path());
        assertEquals("docs/moved.txt", pair.right().path());
        assertEquals(pair.left().text(), pair.right().text());
        assertEquals("kept as it is\nwhen it is moved\n", pair.right().text());
    }

    @Test
    public void whatIsNoTextIsSaidAndAMergeIsComparedWithTheLineItWasMergedInto() throws Exception {
        DiffPair image = GitCommitDiff.pair(root, second, change(second, "image.bin"), UTF_8, () -> false);
        assertFalse(image.right().isComparable());
        assertFalse(image.right().isMissing());
        assertTrue(image.right().problem(), image.right().problem() != null && !image.right().problem().isBlank());

        Change brought = change(merge, "side.txt");
        DiffPair ofMerge = GitCommitDiff.pair(root, merge, brought, UTF_8, () -> false);
        // Its first parent is the commit on the branch it was merged into, which had no such file.
        assertEquals(second.id(), merge.parents().get(0));
        assertEquals("side.txt", ofMerge.left().title());
        assertTrue(ofMerge.left().isMissing());
        assertEquals("side\n", ofMerge.right().text());

        // Not wanted any more, it is given up; and the charset is found where none is told.
        assertThrows(CancellationException.class,
                () -> GitCommitDiff.pair(root, second, change(second, "a.txt"), UTF_8, () -> true));
        assertEquals("one\n2\nthree\nfour\n",
                GitCommitDiff.pair(root, second, change(second, "a.txt"), () -> false).right().text());
    }

    @Test
    public void aDiffGivenUpReadsNothing() throws Exception {
        // Asked once, and given up at once: before the disk is read for the charset.
        int[] asked = new int[1];
        assertThrows(CancellationException.class, () -> GitCommitDiff.pair(root, second, change(second, "a.txt"), () -> {
            asked[0]++;
            return true;
        }));
        assertEquals(1, asked[0]);

        // With the charset told, before git is asked for either side.
        int[] told = new int[1];
        assertThrows(CancellationException.class,
                () -> GitCommitDiff.pair(root, second, change(second, "a.txt"), UTF_8, () -> {
                    told[0]++;
                    return true;
                }));
        assertEquals(1, told[0]);
    }

    @Test
    public void aDiffGivenUpBetweenItsTwoSidesDoesNotReadTheSecond() throws Exception {
        // Of a file added: nothing is asked of git for its first side, so that each time it is
        // asked whether the diff is still wanted is one of the two it is asked around that side.
        Change added = change(second, "new.txt");
        assertEquals(VcsChangeKind.ADDED, added.kind());
        int[] asked = new int[1];

        assertThrows(CancellationException.class, () -> GitCommitDiff.pair(root, second, added, UTF_8, () -> ++asked[0] > 1));

        // Before the first side, and after it: given up there, with nothing read for the second.
        assertEquals(2, asked[0]);
    }

    @Test
    public void aFileMovedBetweenFoldersIsReadInTheCharsetOfEachSide() throws Exception {
        String rest = "two\nthree\nfour\nfive\nsix\nseven\neight\nnine\nten\n";
        Files.createDirectories(root.resolve("old"));
        Files.createDirectories(root.resolve("now"));
        // Kept in ISO-8859-1 where it was...
        Files.write(root.resolve("old/text.txt"), ("caf\u00e9\n" + rest).getBytes(StandardCharsets.ISO_8859_1));
        git("add", "-A");
        git("commit", "--quiet", "-m", "old");
        // ...and in UTF-8 where it is moved to.
        git("mv", "old/text.txt", "now/text.txt");
        Files.write(root.resolve("now/text.txt"), ("caf\u00e9\n" + rest).getBytes(StandardCharsets.UTF_8));
        git("add", "-A");
        git("commit", "--quiet", "-m", "moved");
        Commit moved = GitLog.read(root, Criteria.of(List.of())).commits().get(0);
        Change change = change(moved, "now/text.txt");
        assertEquals(new Change(VcsChangeKind.RENAMED, "now/text.txt", "old/text.txt"), change);

        DiffPair each = GitCommitDiff.pair(root, moved, change, StandardCharsets.ISO_8859_1, UTF_8, () -> false);
        assertEquals("caf\u00e9\n" + rest, each.left().text());
        assertEquals("caf\u00e9\n" + rest, each.right().text());

        // With one charset for the two, what it was is read wrong.
        DiffPair one = GitCommitDiff.pair(root, moved, change, UTF_8, () -> false);
        assertNotEquals("caf\u00e9\n" + rest, one.left().text());
    }

    @Test
    public void aFileMovedAndEditedIsComparedWithWhatItWasWhereItWas() throws Exception {
        write("long.txt", "one\ntwo\nthree\nfour\nfive\nsix\nseven\neight\n");
        git("add", "-A");
        git("commit", "--quiet", "-m", "long");
        git("mv", "long.txt", "longer.txt");
        write("longer.txt", "one\ntwo\nthree\nfour\nfive\nsix\nseven\neight\nnine\n");
        git("add", "-A");
        git("commit", "--quiet", "-m", "move and edit");
        List<Commit> commits = GitLog.read(root, Criteria.of(List.of())).commits();
        Commit edited = commits.get(0);
        Change moved = change(edited, "longer.txt");
        assertEquals(new Change(VcsChangeKind.RENAMED, "longer.txt", "long.txt"), moved);

        DiffPair pair = GitCommitDiff.pair(root, edited, moved, UTF_8, () -> false);

        assertEquals("long.txt (" + commits.get(1).shortId() + ")", pair.left().title());
        assertEquals("longer.txt (" + edited.shortId() + ")", pair.right().title());
        assertTrue(pair.left().text().endsWith("eight\n"));
        assertTrue(pair.right().text().endsWith("eight\nnine\n"));
    }

    @Test
    public void aCopyIsComparedWithWhatItWasCopiedFrom() throws Exception {
        String text = "one\ntwo\nthree\nfour\nfive\nsix\nseven\neight\n";
        write("source.txt", text);
        git("add", "-A");
        git("commit", "--quiet", "-m", "source");
        // Found as a copy where what it was copied from changed with it.
        write("source.txt", text + "nine\n");
        write("copy.txt", text);
        git("add", "-A");
        git("commit", "--quiet", "-m", "copy");
        List<Commit> commits = GitLog.read(root, Criteria.of(List.of())).commits();
        Commit copied = commits.get(0);
        Change copy = change(copied, "copy.txt");
        assertEquals(new Change(VcsChangeKind.COPIED, "copy.txt", "source.txt"), copy);

        DiffPair pair = GitCommitDiff.pair(root, copied, copy, UTF_8, () -> false);

        assertEquals("source.txt (" + commits.get(1).shortId() + ")", pair.left().title());
        assertEquals("copy.txt (" + copied.shortId() + ")", pair.right().title());
        assertEquals(text, pair.left().text());
        assertEquals(text, pair.right().text());
    }

    @Test
    public void aFileMadeOneThatCanBeRunSaysSoBesideItsTexts() throws Exception {
        git("update-index", "--chmod=+x", "a.txt");
        git("commit", "--quiet", "-m", "run");
        Commit run = GitLog.read(root, Criteria.of(List.of())).commits().get(0);

        DiffPair pair = GitCommitDiff.pair(root, run, change(run, "a.txt"), UTF_8, () -> false);

        assertEquals(pair.left().text(), pair.right().text());
        assertTrue(pair.note(), pair.note() != null && pair.note().contains("100644") && pair.note().contains("100755"));
        // And one whose mode stays says nothing of it.
        assertNull(GitCommitDiff.pair(root, second, change(second, "a.txt"), UTF_8, () -> false).note());
    }

    @Test
    public void aFileMadeALinkIsComparedWithWhereItPointsAndSaysItChangedItsKind() throws Exception {
        Files.delete(root.resolve("a.txt"));
        try {
            Files.createSymbolicLink(root.resolve("a.txt"), Path.of("docs/moved.txt"));
        } catch (IOException | UnsupportedOperationException ex) {
            Assume.assumeNoException("no links to make here", ex);
        }
        git("add", "-A");
        git("commit", "--quiet", "-m", "link");
        Commit linked = GitLog.read(root, Criteria.of(List.of())).commits().get(0);
        Change change = change(linked, "a.txt");
        assertEquals(VcsChangeKind.TYPE_CHANGED, change.kind());

        DiffPair pair = GitCommitDiff.pair(root, linked, change, UTF_8, () -> false);

        // The text it had, against what a link holds: where it points.
        assertEquals("one\n2\nthree\nfour\n", pair.left().text());
        assertEquals("docs/moved.txt", pair.right().text().strip());
        assertTrue(pair.note(), pair.note() != null && pair.note().contains("100644") && pair.note().contains("120000"));
    }

    @Test
    public void aSideIsReadInTheCharsetItsCommitStoresTheFileIn() throws Exception {
        // Committed as it is on disk, in ISO-8859-1...
        Files.write(root.resolve("latin.txt"), "caf\u00e9\n".getBytes(StandardCharsets.ISO_8859_1));
        git("add", "-A");
        git("commit", "--quiet", "-m", "latin");
        // ...and then with git told what it is in: stored as UTF-8 from this commit on.
        write(".gitattributes", "latin.txt working-tree-encoding=ISO-8859-1\n");
        Files.write(root.resolve("latin.txt"), "caf\u00e9\nth\u00e9\n".getBytes(StandardCharsets.ISO_8859_1));
        git("add", "-A");
        git("commit", "--quiet", "-m", "told");
        Commit told = GitLog.read(root, Criteria.of(List.of())).commits().get(0);

        DiffPair pair = GitCommitDiff.pair(root, told, change(told, "latin.txt"), StandardCharsets.ISO_8859_1,
                () -> false);

        // Each side with its letters: the one before as the working tree has it, the one after as git stores it.
        assertEquals("caf\u00e9\n", pair.left().text());
        assertEquals("caf\u00e9\nth\u00e9\n", pair.right().text());
    }

    private static Change change(Commit commit, String path) {
        return commit.changes().stream().filter(change -> change.path().equals(path)).findFirst().orElseThrow();
    }

    private static String text(GitContent content) {
        assertTrue(String.valueOf(content), content instanceof GitContent.Text);
        return ((GitContent.Text) content).text();
    }

    private void write(String name, String content) throws IOException {
        Files.writeString(root.resolve(name), content, StandardCharsets.UTF_8);
    }

    private void git(String... args) throws Exception {
        GitRefsTest.git(root, args);
    }
}
