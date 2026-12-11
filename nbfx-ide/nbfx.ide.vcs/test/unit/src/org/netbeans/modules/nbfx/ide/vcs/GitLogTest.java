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
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.netbeans.modules.nbfx.ide.vcs.GitHistory.Change;
import org.netbeans.modules.nbfx.ide.vcs.GitHistory.Commit;
import org.netbeans.modules.nbfx.ide.vcs.GitHistory.Criteria;
import org.netbeans.modules.nbfx.ide.vcs.model.VcsChangeKind;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

/**
 * Reads the history of a real repository through the {@code git} command line: what a commit is
 * told with, and which commits each limit of a search leaves. Skipped where git is not installed.
 * <p>
 * The repository has five commits on its branch, a day apart, the newest first: {@code merge}
 * (of the branch {@code side}, which added {@code docs/side.txt}), {@code Add the guide} by Grace,
 * {@code side}, {@code Move and change}, and {@code first}.
 */
public class GitLogTest {

    private static final long DAY = 24 * 60 * 60;
    /**
     * Noon of 2026-03-01, the day of the first commit, in the time of the machine: git takes the
     * days a search is limited to for days of that time, wherever the machine is.
     */
    private static final long START = LocalDate.of(2026, 3, 1).atTime(12, 0).atZone(ZoneId.systemDefault())
            .toEpochSecond();

    @Rule
    public final TemporaryFolder temp = new TemporaryFolder();

    private Path root;

    @Before
    public void createRepository() throws Exception {
        Assume.assumeTrue("git is not installed", gitAvailable());
        root = temp.newFolder("repo").toPath();
        git(0, "init", "--quiet", "--initial-branch=main");
        // The test must not depend on the machine's configuration.
        git(0, "config", "user.name", "Ada Lovelace");
        git(0, "config", "user.email", "ada@example.invalid");
        git(0, "config", "commit.gpgsign", "false");
        git(0, "config", "core.autocrlf", "false");
        write("src/a.txt", "one\ntwo\nthree\nfour\nfive\n");
        write("src/b.txt", "b\n");
        git(0, "add", "-A");
        git(0, "commit", "--quiet", "-m", "first\n\nThe body of the first commit,\nin two lines.");
        git(1, "mv", "src/a.txt", "src/moved.txt");
        write("src/b.txt", "b\nchanged\n");
        git(1, "add", "-A");
        git(1, "commit", "--quiet", "-m", "Move and change");
        git(2, "checkout", "--quiet", "-b", "side");
        write("docs/side.txt", "side\n");
        git(2, "add", "-A");
        git(2, "commit", "--quiet", "-m", "side");
        git(3, "checkout", "--quiet", "main");
        write("docs/guide.txt", "guide\n");
        git(3, "add", "-A");
        git(3, "commit", "--quiet", "--author=Grace Hopper <grace@example.invalid>", "-m", "Add the guide");
        git(4, "merge", "--quiet", "--no-ff", "side", "-m", "merge");
        git(4, "tag", "v1", "HEAD~1");
    }

    @Test
    public void aCommitIsToldWithItsAuthorDateMessageAndFiles() throws Exception {
        GitHistory history = GitLog.read(root, all());

        assertFalse(history.more());
        assertEquals(List.of("merge", "Add the guide", "side", "Move and change", "first"), summaries(history));
        Commit first = history.commits().get(4);
        assertEquals(40, first.id().length());
        assertEquals(first.id().substring(0, 7), first.shortId());
        assertEquals(List.of(), first.parents());
        assertEquals("Ada Lovelace", first.author());
        assertEquals("ada@example.invalid", first.email());
        assertEquals(Instant.ofEpochSecond(START), first.date());
        assertEquals("first\n\nThe body of the first commit,\nin two lines.", first.message());
        assertEquals("first", first.summary());
        assertEquals(List.of(new Change(VcsChangeKind.ADDED, "src/a.txt", null),
                new Change(VcsChangeKind.ADDED, "src/b.txt", null)), first.changes());

        Commit moved = history.commits().get(3);
        assertEquals(List.of(first.id()), moved.parents());
        assertFalse(moved.isMerge());
        assertEquals(List.of(new Change(VcsChangeKind.MODIFIED, "src/b.txt", null),
                new Change(VcsChangeKind.RENAMED, "src/moved.txt", "src/a.txt")), moved.changes());

        Commit byGrace = history.commits().get(1);
        assertEquals("Grace Hopper", byGrace.author());
        assertEquals("grace@example.invalid", byGrace.email());
    }

    @Test
    public void aMergeListsWhatItBroughtToItsBranch() throws Exception {
        Commit merge = GitLog.read(root, all()).commits().get(0);

        assertTrue(merge.isMerge());
        assertEquals(2, merge.parents().size());
        assertEquals(List.of(new Change(VcsChangeKind.ADDED, "docs/side.txt", null)), merge.changes());
        assertEquals(merge.changes(), GitLog.changes(root, merge.id()));

        Criteria noMerges = new Criteria(null, null, null, null, null, 50, false, List.of());
        assertEquals(List.of("Add the guide", "side", "Move and change", "first"),
                summaries(GitLog.read(root, noMerges)));
    }

    @Test
    public void aSearchForPathsFindsTheCommitsThatChangedThemAndListsOnlyThose() throws Exception {
        GitHistory ofFolder = GitLog.read(root, Criteria.of(List.of("src")));

        assertEquals(List.of("Move and change", "first"), summaries(ofFolder));

        GitHistory ofFile = GitLog.read(root, Criteria.of(List.of("src/b.txt")));
        Commit moved = ofFile.commits().get(0);
        assertEquals(List.of(new Change(VcsChangeKind.MODIFIED, "src/b.txt", null)), moved.changes());
        // All its files are read apart, for a search that shows them.
        assertEquals(List.of(new Change(VcsChangeKind.MODIFIED, "src/b.txt", null),
                new Change(VcsChangeKind.RENAMED, "src/moved.txt", "src/a.txt")), GitLog.changes(root, moved.id()));
        // The first commit of a repository has all it added.
        assertEquals(2, GitLog.changes(root, ofFile.commits().get(1).id()).size());
    }

    @Test
    public void aFileMovedBetweenFoldersIsToldAsMovedWhicheverOfThemIsSearched() throws Exception {
        git(5, "mv", "src/moved.txt", "docs/moved.txt");
        write("src/b.txt", "b\nchanged\nagain\n");
        git(5, "commit", "--quiet", "-am", "Out of src");
        Change moved = new Change(VcsChangeKind.RENAMED, "docs/moved.txt", "src/moved.txt");

        // Where it went: not a file added there. What else the commit changed is of another folder.
        assertEquals(List.of(moved), GitLog.read(root, Criteria.of(List.of("docs"))).commits().get(0).changes());
        assertEquals(List.of(moved), GitLog.read(root, Criteria.of(List.of("docs/moved.txt"))).commits().get(0).changes());
        // Where it was: not a file deleted there.
        assertEquals(List.of(moved, new Change(VcsChangeKind.MODIFIED, "src/b.txt", null)),
                GitLog.read(root, Criteria.of(List.of("src/"))).commits().get(0).changes());
        // A folder whose name only starts the same is another.
        assertEquals(List.of(), summaries(GitLog.read(root, Criteria.of(List.of("doc")))));
    }

    @Test
    public void aCopyOfAFileChangedWithItIsToldAsCopied() throws Exception {
        write("src/b.txt", "b\nchanged\nand more\n");
        Files.copy(root.resolve("src/moved.txt"), root.resolve("docs/copy.txt"));
        write("src/moved.txt", "one\ntwo\nthree\nfour\nfive\nsix\n");
        Files.copy(root.resolve("docs/guide.txt"), root.resolve("docs/guide2.txt"));
        git(5, "add", "-A");
        git(5, "commit", "--quiet", "-m", "Copies");

        Commit copies = GitLog.read(root, all()).commits().get(0);

        // Of the file changed in the same commit; one of a file left as it was is one added.
        assertEquals(List.of(new Change(VcsChangeKind.COPIED, "docs/copy.txt", "src/moved.txt"),
                new Change(VcsChangeKind.ADDED, "docs/guide2.txt", null),
                new Change(VcsChangeKind.MODIFIED, "src/b.txt", null),
                new Change(VcsChangeKind.MODIFIED, "src/moved.txt", null)), copies.changes());
        assertEquals(copies.changes(), GitLog.changes(root, copies.id()));
    }

    @Test
    public void thePathsSearchedAreNamesAndNotPatterns() throws Exception {
        Assume.assumeFalse("names a file cannot have there", System.getProperty("os.name").startsWith("Windows"));
        for (String odd : List.of(":(exclude)src", "*", "a?.txt", "[ab].txt")) {
            write(odd, "odd\n");
        }
        git(5, "add", "-A");
        git(5, "commit", "--quiet", "-m", "Odd names");

        for (String odd : List.of(":(exclude)src", "*", "a?.txt", "[ab].txt")) {
            // The file of that name, and nothing a pattern of it would be of.
            GitHistory found = GitLog.read(root, Criteria.of(List.of(odd)));
            assertEquals(odd, List.of("Odd names"), summaries(found));
            assertEquals(List.of(new Change(VcsChangeKind.ADDED, odd, null)), found.commits().get(0).changes());
        }
    }

    @Test
    public void whatAMessageOrANameHoldsIsNotTakenForTheStartOfACommit() throws Exception {
        Assume.assumeFalse("names a file cannot have there", System.getProperty("os.name").startsWith("Windows"));
        write("docs/od\u0001d\u0002.txt", "odd\n");
        git(5, "add", "-A");
        git(5, "commit", "--quiet", "-m", "Marks \u0001 and \u0002 in it");

        GitHistory history = GitLog.read(root, all());

        assertEquals(6, history.commits().size());
        assertEquals("Marks \u0001 and \u0002 in it", history.commits().get(0).message());
        assertEquals(List.of(new Change(VcsChangeKind.ADDED, "docs/od\u0001d\u0002.txt", null)),
                history.commits().get(0).changes());
        assertEquals("merge", history.commits().get(1).summary());
    }

    @Test
    public void lettersThatAreNotAsciiAreSearchedWhateverTheirCaseAndReadWhateverTheyAreWrittenIn() throws Exception {
        Assume.assumeFalse("no UTF-8 locale to run git in", System.getProperty("os.name").startsWith("Windows"));
        write("docs/cafe.txt", "café\n");
        git(5, "add", "-A");
        git(5, "commit", "--quiet", "--author=Élodie Martin <elodie@example.invalid>", "-m", "Résumé Café");
        // Written in another encoding where the configuration says so: read as it is all the same.
        git(5, "config", "i18n.logOutputEncoding", "ISO-8859-1");

        assertEquals(List.of("Résumé Café"), summaries(GitLog.read(root, search("RÉSUMÉ", null))));
        assertEquals(List.of("Résumé Café"), summaries(GitLog.read(root, search("résumé café", null))));
        assertEquals(List.of("Résumé Café"), summaries(GitLog.read(root, search(null, "élodie"))));
        assertEquals("Élodie Martin", GitLog.read(root, search(null, "ÉLODIE")).commits().get(0).author());
    }

    @Test
    public void aDayIsOfWhenACommitWasMadeNotOfWhenItWasWritten() throws Exception {
        // Written on the first day, committed on the sixth: as one rebased or picked is.
        write("docs/late.txt", "late\n");
        git(5, "add", "-A");
        List<String> command = List.of("git", "-C", root.toString(), "commit", "--quiet", "-m", "Written before");
        ProcessBuilder builder = new ProcessBuilder(command).redirectErrorStream(true);
        builder.environment().putAll(Map.of("GIT_AUTHOR_DATE", START + " +0000", "GIT_COMMITTER_DATE", (START + 5 * DAY) + " +0000"));
        Process process = builder.start();
        process.getInputStream().readAllBytes();
        assertEquals(0, process.waitFor());

        GitHistory late = GitLog.read(root, between("2026-03-06", "2026-03-06"));

        assertEquals(List.of("Written before"), summaries(late));
        assertEquals(Instant.ofEpochSecond(START), late.commits().get(0).date());
        assertFalse(summaries(GitLog.read(root, between("2026-03-01", "2026-03-01"))).contains("Written before"));
    }

    @Test
    public void messageAndAuthorAreSearchedAsTypedWhateverTheCase() throws Exception {
        assertEquals(List.of("Add the guide"), summaries(GitLog.read(root, search("GUIDE", null))));
        assertEquals(List.of("first"), summaries(GitLog.read(root, search("body of", null))));
        // Not a pattern: a dot is a dot.
        assertEquals(List.of(), summaries(GitLog.read(root, search("f.rst", null))));
        assertEquals(List.of("Add the guide"), summaries(GitLog.read(root, search(null, "grace"))));
        assertEquals(List.of("Add the guide"), summaries(GitLog.read(root, search(" ", "GRACE@example"))));
        assertEquals(List.of(), summaries(GitLog.read(root, search("first", "grace"))));
    }

    @Test
    public void theLimitTellsWhetherThereIsMoreAndTheRestIsReadPastIt() throws Exception {
        Criteria two = new Criteria(null, null, null, null, null, 2, true, List.of());

        GitHistory newest = GitLog.read(root, two);
        assertEquals(List.of("merge", "Add the guide"), summaries(newest));
        assertTrue(newest.more());

        GitHistory next = GitLog.read(root, two, 2);
        assertEquals(List.of("side", "Move and change"), summaries(next));
        assertTrue(next.more());

        GitHistory last = GitLog.read(root, two, 4);
        assertEquals(List.of("first"), summaries(last));
        assertFalse(last.more());

        Criteria none = new Criteria(null, null, null, null, null, 0, true, List.of());
        assertEquals(new GitHistory(List.of(), false), GitLog.read(root, none));
    }

    @Test
    public void theCommitsPastThoseFoundAreThoseOfTheSameHistoryThoughTheBranchMoved() throws Exception {
        Criteria two = new Criteria(null, null, null, null, null, 2, true, List.of());
        GitHistory newest = GitLog.read(root, two);
        assertEquals(List.of("merge", "Add the guide"), summaries(newest));
        // Where it started from: the commit the branch stood at, by its whole id.
        assertEquals(newest.commits().get(0).id(), newest.start());

        // Committed to the branch since: every commit is one further down from its tip.
        write("later.txt", "later\n");
        git(9, "add", "-A");
        git(9, "commit", "--quiet", "-m", "later");

        // Counted from the tip as it is now, the next two start one too early...
        assertEquals(List.of("Add the guide", "side"), summaries(GitLog.read(root, two, 2)));
        // ...and from where the search started, they are the ones that follow those found.
        Criteria pinned = GitLog.startingAt(two, newest.start());
        GitHistory next = GitLog.read(root, pinned, 2);
        assertEquals(List.of("side", "Move and change"), summaries(next));
        assertEquals("only the search itself tells where it started", null, next.start());
        assertEquals(List.of("first"), summaries(GitLog.read(root, pinned, 4)));

        // Up to a revision, it is that end of the search that is kept; nothing to keep for no start.
        Criteria upTo = new Criteria("main", null, null, null, "HEAD", 2, true, List.of());
        assertEquals(new Criteria("main", null, null, null, "abc", 2, true, List.of()), GitLog.startingAt(upTo, "abc"));
        assertEquals(new Criteria("abc", null, null, "2026-03-01", "2026-03-04", 2, true, List.of()), GitLog.startingAt(
                new Criteria("main", null, null, "2026-03-01", "2026-03-04", 2, true, List.of()), "abc"));
        assertEquals(two, GitLog.startingAt(two, null));
        // A search that found all there is has no further commits to ask for from anywhere.
        assertEquals(null, GitLog.read(root, new Criteria(null, null, null, null, null, 50, true, List.of())).start());
    }

    @Test
    public void fromAndToAreRevisionsOrDaysBothIncluded() throws Exception {
        // By day: the second to the fourth of March.
        assertEquals(List.of("Add the guide", "side", "Move and change"),
                summaries(GitLog.read(root, between("2026-03-02", "2026-03-04"))));
        assertEquals(List.of("Move and change", "first"), summaries(GitLog.read(root, between(null, "2026-03-02"))));
        assertEquals(List.of("merge", "Add the guide"), summaries(GitLog.read(root, between("2026-03-04", " "))));

        // By revision: the tag is the commit before the merge, on the branch.
        assertEquals(List.of("Add the guide", "Move and change", "first"),
                summaries(GitLog.read(root, between(null, "v1"))));
        assertEquals(List.of("Add the guide", "Move and change"), summaries(GitLog.read(root, between("v1~1", "v1"))));
        assertEquals(List.of("merge", "Add the guide", "side"), summaries(GitLog.read(root, between("v1", null))));
        // And one of each.
        assertEquals(List.of("Add the guide", "Move and change"),
                summaries(GitLog.read(root, between("2026-03-02", "v1"))));

        // With a revision to search to, the branch is left aside: the history is that revision's.
        List<String> both = List.of(GitLog.arguments(new Criteria("side", null, null, null, "v1", 50, true, List.of()), 0));
        assertTrue(both.toString(), both.contains("v1") && !both.contains("side"));
        assertEquals(List.of("Add the guide", "Move and change", "first"),
                summaries(GitLog.read(root, new Criteria("side", null, null, null, "v1", 50, true, List.of()))));
        // To a day, it is the branch that is searched.
        List<String> toDay = List.of(GitLog.arguments(new Criteria("side", null, null, null, "2026-03-04", 50, true, List.of()), 0));
        assertTrue(toDay.toString(), toDay.contains("side") && toDay.contains("--until=2026-03-04 23:59:59"));

        assertTrue(GitLog.isDate("2026-03-02"));
        // A day there is none of is no day: taken for a revision, which git knows none of.
        assertFalse(GitLog.isDate("2026-02-30"));
        assertThrows(IOException.class, () -> GitLog.read(root, between("2026-02-30", null)));
        assertFalse(GitLog.isDate("2026-13-02"));
        assertFalse(GitLog.isDate("v1"));
        assertFalse(GitLog.isDate(null));
    }

    @Test
    public void theHistoryOfABranchIsSearchedWithoutCheckingItOut() throws Exception {
        Criteria side = new Criteria("side", null, null, null, null, 50, true, List.of());

        assertEquals(List.of("side", "Move and change", "first"), summaries(GitLog.read(root, side)));
    }

    @Test
    public void whatGitCannotSearchIsSaidAndARepositoryWithoutCommitsHasNoHistory() throws Exception {
        Criteria unknown = new Criteria("no-such-branch", null, null, null, null, 50, true, List.of());
        IOException said = assertThrows(IOException.class, () -> GitLog.read(root, unknown));
        assertTrue(said.getMessage(), said.getMessage().contains("no-such-branch"));

        // What would be taken for an option is no revision.
        Criteria option = new Criteria("--all", null, null, null, null, 50, true, List.of());
        assertThrows(IOException.class, () -> GitLog.read(root, option));
        assertThrows(IOException.class, () -> GitLog.changes(root, "--stat"));

        Path fresh = temp.newFolder("fresh").toPath();
        root = fresh;
        git(0, "init", "--quiet", "--initial-branch=main");
        GitHistory none = new GitHistory(List.of(), false);
        assertEquals(none, GitLog.read(fresh, all()));
        // Also when the branch it will have is asked for by its name, or what is checked out; and to a day.
        for (String unborn : List.of("main", "refs/heads/main", "HEAD")) {
            assertEquals(none, GitLog.read(fresh, new Criteria(unborn, null, null, null, null, 50, true, List.of())));
            assertEquals(none, GitLog.read(fresh, new Criteria(null, null, null, null, unborn, 50, true, List.of("src"))));
        }
        assertEquals(none, GitLog.read(fresh, new Criteria("main", null, null, null, "2026-03-02", 50, true, List.of())));
        // And from what is checked out, or from a day; from a commit there is none of, it is said.
        assertEquals(none, GitLog.read(fresh, between("main", null)));
        assertEquals(none, GitLog.read(fresh, between("2026-03-02", null)));
        IOException noFrom = assertThrows(IOException.class, () -> GitLog.read(fresh, between("no-such-commit", null)));
        assertFalse(noFrom.getMessage(), noFrom.getMessage().isBlank());
        // Another branch is none there is: said, as in a repository with commits.
        IOException other = assertThrows(IOException.class,
                () -> GitLog.read(fresh, new Criteria("other", null, null, null, null, 50, true, List.of())));
        assertTrue(other.getMessage(), other.getMessage().contains("other"));

        Path plain = Files.createTempDirectory("nbfx-no-repository");
        try {
            Assume.assumeFalse(GitClient.isRepository(plain));
            assertThrows(IOException.class, () -> GitLog.read(plain, all()));
        } finally {
            Files.delete(plain);
        }
    }

    @Test
    public void thePathsSearchedAreKeptAsGitTellsThem() throws Exception {
        List<String> ofSrc = summaries(GitLog.read(root, Criteria.of(List.of("src"))));
        assertFalse(ofSrc.isEmpty());

        // Written another way, the same folder: the same commits, with their files.
        for (String written : List.of("./src", "src/", "src//", "src/.", "./src/./")) {
            GitHistory found = GitLog.read(root, Criteria.of(List.of(written)));
            assertEquals(written, ofSrc, summaries(found));
            assertTrue(written, found.commits().stream().noneMatch(commit -> commit.changes().isEmpty()));
            assertEquals(written, List.of("src"), Criteria.of(List.of(written)).paths());
        }
        assertEquals(List.of("src/a.txt", "docs"), Criteria.of(List.of("src//a.txt", "./docs/", "src/a.txt")).paths());
        // The root itself is all the repository, whatever else is asked for with it.
        for (String whole : List.of(".", "", "./", "./.")) {
            assertEquals(whole, List.of(), Criteria.of(List.of("src", whole)).paths());
        }
        assertEquals(summaries(GitLog.read(root, all())), summaries(GitLog.read(root, Criteria.of(List.of(".")))));
        // Up and down again inside the repository is where it ends.
        assertEquals(List.of("b"), Criteria.of(List.of("a/../b")).paths());
        assertEquals(List.of("src/a.txt"), Criteria.of(List.of("docs/../src/./a.txt")).paths());
        assertEquals(List.of(), Criteria.of(List.of("src/..")).paths());
        // What is not inside the repository is no path of it.
        for (String outside : List.of("/etc", "../other", "src/../../other", root.toString())) {
            assertThrows(outside, IllegalArgumentException.class, () -> Criteria.of(List.of(outside)));
            // Wherever it stands among the others, also after the root itself.
            assertThrows(outside, IllegalArgumentException.class, () -> Criteria.of(List.of(".", outside)));
            assertThrows(outside, IllegalArgumentException.class, () -> Criteria.of(List.of(outside, ".")));
        }
        if (java.io.File.separatorChar == '/') {
            // A letter and a colon start a name like any other where there are no drives.
            assertEquals(List.of("C:/foo"), Criteria.of(List.of("C:/foo")).paths());
        } else {
            // Where there are, a drive is none of the repository: also one come to by its dots.
            for (String drive : List.of("C:/foo", "C:\\foo", "a/../C:/x")) {
                assertThrows(drive, IllegalArgumentException.class, () -> Criteria.of(List.of(drive)));
            }
        }
    }

    @Test
    public void aFolderInsideTheWorkingTreeIsNotSearchedAsItsRoot() throws Exception {
        IOException said = assertThrows(IOException.class, () -> GitLog.read(root.resolve("src"), Criteria.of(List.of("a.txt"))));
        assertTrue(said.getMessage(), said.getMessage().contains("is not the root of its working tree"));
        // Nor with no path to search for.
        assertThrows(IOException.class, () -> GitLog.read(root.resolve("docs"), all()));
    }

    @Test(timeout = 20_000)
    public void aSearchOfAFolderInsideTheWorkingTreeIsGivenUpWhileItsRootIsLookedFor() throws Exception {
        // No longer wanted from the first: git is not asked where the root is, nor anything else.
        int[] asked = new int[1];
        assertThrows(CancellationException.class,
                () -> GitLog.read(root.resolve("src"), Criteria.of(List.of("a.txt")), 0, () -> ++asked[0] > 0));
        assertEquals(1, asked[0]);

        // And with the git that looks for the root started: the thread is interrupted while it
        // is waited for, which ends it. Given up, and not a folder said to be no root.
        Thread.currentThread().interrupt();
        try {
            assertThrows(CancellationException.class,
                    () -> GitLog.read(root.resolve("src"), Criteria.of(List.of("a.txt")), 0, () -> false));
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
        // Wanted again, it is said as before.
        assertThrows(IOException.class, () -> GitLog.read(root.resolve("src"), Criteria.of(List.of("a.txt"))));
    }

    @Test
    public void aCommitThatChangedNothingListsNoFile() throws Exception {
        git(5, "commit", "--quiet", "--allow-empty", "-m", "nothing");
        git(5, "checkout", "--quiet", "-b", "aside", "HEAD~1");
        write("src/aside.txt", "aside\n");
        git(5, "add", "-A");
        git(5, "commit", "--quiet", "-m", "aside");
        git(6, "checkout", "--quiet", "main");
        // Merged with nothing taken of it: the branch is as it was.
        git(6, "merge", "--quiet", "--no-ff", "-s", "ours", "aside", "-m", "merge nothing");

        GitHistory history = GitLog.read(root, all());
        Commit merged = history.commits().get(0);
        assertEquals("merge nothing", merged.summary());
        assertTrue(merged.isMerge());
        assertEquals(List.of(), merged.changes());
        Commit nothing = history.commits().stream().filter(commit -> commit.summary().equals("nothing")).findFirst()
                .orElseThrow();
        assertEquals(List.of(), nothing.changes());
        // A search for paths does not find the commit that changed nothing. It may find the
        // merge, as the branch it merged changed them: with no file, as it left them as they were.
        GitHistory ofSrc = GitLog.read(root, Criteria.of(List.of("src")));
        assertFalse(summaries(ofSrc).toString(), summaries(ofSrc).contains("nothing"));
        for (Commit commit : ofSrc.commits()) {
            assertEquals(commit.summary(), commit.summary().equals("merge nothing"), commit.changes().isEmpty());
        }
    }

    @Test
    public void namesWithSpacesAndOtherAlphabetsAreReadAsTheyAre() throws Exception {
        write("docs/my notes éè.txt", "notes\n");
        git(5, "add", "-A");
        git(5, "commit", "--quiet", "-m", "Résumé – notes");

        Commit newest = GitLog.read(root, all()).commits().get(0);

        assertEquals("Résumé – notes", newest.message());
        assertEquals(List.of(new Change(VcsChangeKind.ADDED, "docs/my notes éè.txt", null)), newest.changes());
    }

    @Test
    public void whatGitWritesIsParsedAndWhatItWouldNotWriteIsRefused() throws Exception {
        String log = "\u0001abc\u0000p1 p2\u0000Ada\u0000ada@x\u000010\u0000subject\n\nbody\n\u0000\u0000\n"
                + "M\u0000a.txt\u0000R100\u0000old.txt\u0000new.txt\u0000"
                + "\u0001def\u0000\u0000Ada\u0000ada@x\u000020\u0000root\n\u0000\u0000";

        List<Commit> commits = GitLog.parse(log);

        assertEquals(2, commits.size());
        assertEquals(new Commit("abc", List.of("p1", "p2"), "Ada", "ada@x", Instant.ofEpochSecond(10),
                "subject\n\nbody", List.of(new Change(VcsChangeKind.MODIFIED, "a.txt", null),
                        new Change(VcsChangeKind.RENAMED, "new.txt", "old.txt"))), commits.get(0));
        assertEquals(new Commit("def", List.of(), "Ada", "ada@x", Instant.ofEpochSecond(20), "root", List.of()),
                commits.get(1));
        assertEquals(List.of(), GitLog.parse(""));
        assertThrows(IOException.class, () -> GitLog.parse("\u0001abc\u0000only\u0000"));
        assertThrows(IOException.class, () -> GitLog.parse("abc"));
        // A mark where no commit can start is of the message, or of the name of a file.
        List<Commit> marked = GitLog.parse("\u0001abc\u0000\u0000Ada\u0000ada@x\u000010\u0000a\u0001b\u0002c\n\u0000\u0000\n"
                + "A\u0000\u0001odd.txt\u0000R090\u0000\u0001from\u0000\u0001to\u0000"
                + "\u0001def\u0000abc\u0000Ada\u0000ada@x\u000020\u0000next\n\u0000\u0000");
        assertEquals(List.of("a\u0001b\u0002c", "next"), marked.stream().map(Commit::message).toList());
        assertEquals(List.of(new Change(VcsChangeKind.ADDED, "\u0001odd.txt", null),
                new Change(VcsChangeKind.RENAMED, "\u0001to", "\u0001from")), marked.get(0).changes());
        // Only the line end git adds is taken off a message, and its first line that says something names it.
        Commit spaced = GitLog.parse("\u0001abc\u0000\u0000Ada\u0000ada@x\u000010\u0000\n  \nsubject \n\nbody\n\n\u0000\u0000").get(0);
        assertEquals("\n  \nsubject \n\nbody\n", spaced.message());
        assertEquals("subject", spaced.summary());
        assertEquals("", GitLog.parse("\u0001abc\u0000\u0000Ada\u0000ada@x\u000010\u0000\n\u0000\u0000").get(0).summary());
        assertThrows(IOException.class, () -> GitLog.parseChanges("X\u0000a.txt\u0000"));
        assertThrows(IOException.class, () -> GitLog.parseChanges("R100\u0000old.txt\u0000"));
    }

    private static Criteria all() {
        return Criteria.of(List.of());
    }

    private static Criteria search(String message, String author) {
        return new Criteria(null, message, author, null, null, 50, true, List.of());
    }

    private static Criteria between(String from, String to) {
        return new Criteria(null, null, null, from, to, 50, true, List.of());
    }

    private static List<String> summaries(GitHistory history) {
        return history.commits().stream().map(Commit::summary).toList();
    }

    private void write(String name, String content) throws IOException {
        Path file = root.resolve(name);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content, StandardCharsets.UTF_8);
    }

    /** Runs git on the {@code day}th day of the repository: commits made then have that date. */
    private void git(int day, String... args) throws Exception {
        List<String> command = new ArrayList<>(List.of("git", "-C", root.toString()));
        command.addAll(List.of(args));
        ProcessBuilder builder = new ProcessBuilder(command).redirectErrorStream(true);
        String date = (START + day * DAY) + " +0000";
        builder.environment().putAll(Map.of("GIT_AUTHOR_DATE", date, "GIT_COMMITTER_DATE", date));
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertEquals(String.join(" ", command) + "\n" + output, 0, process.waitFor());
    }

    private static boolean gitAvailable() {
        try {
            Process process = new ProcessBuilder("git", "--version").redirectErrorStream(true).start();
            process.getInputStream().readAllBytes();
            return process.waitFor() == 0;
        } catch (IOException ex) {
            return false;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
