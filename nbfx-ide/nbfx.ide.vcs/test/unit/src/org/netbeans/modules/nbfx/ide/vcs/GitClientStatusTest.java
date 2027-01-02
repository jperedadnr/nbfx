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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.netbeans.modules.nbfx.ide.vcs.model.VcsChangeKind;
import org.netbeans.modules.nbfx.ide.vcs.model.VcsCompareMode;
import org.netbeans.modules.nbfx.ide.vcs.model.VcsFileStatus;
import org.netbeans.modules.nbfx.ide.vcs.model.VcsStatus;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Reads the status of a real repository through the {@code git} command line, in the three compare
 * modes. Skipped where git is not installed.
 */
public class GitClientStatusTest {

    @Rule
    public final TemporaryFolder temp = new TemporaryFolder();

    private Path root;

    @Before
    public void createRepository() throws Exception {
        Assume.assumeTrue("git is not installed", gitAvailable());
        root = temp.newFolder("repo").toPath();
        git("init", "--quiet");
        // The test must not depend on the machine's configuration.
        git("config", "user.name", "nbfx test");
        git("config", "user.email", "test@example.invalid");
        git("config", "commit.gpgsign", "false");
        git("config", "status.renames", "true");
        git("config", "core.autocrlf", "false");
        for (String name : List.of("modified.txt", "staged.txt", "both.txt", "renamed.txt", "deleted.txt",
                "removed.txt")) {
            write(name, "first line of " + name + "\nsecond line\nthird line\n");
        }
        git("add", "-A");
        git("commit", "--quiet", "-m", "initial");
    }

    @Test
    public void theStatusIsReadWithoutWritingTheIndexSoThatAnAddOfThatMomentDoesNotFail() throws Exception {
        Path index = root.resolve(".git/index");
        // Touched, and as it was: what git would keep in the index, so as not to look at it again.
        Path file = root.resolve("modified.txt");
        GitRefsTest.git(root, "add", "-A");
        Files.setLastModifiedTime(file, java.nio.file.attribute.FileTime.fromMillis(
                Files.getLastModifiedTime(file).toMillis() - 60_000));
        byte[] before = Files.readAllBytes(index);

        GitClient.status(root);

        org.junit.Assert.assertArrayEquals(before, Files.readAllBytes(index));
        // Nothing of the test to blame: without being told not to, git does write it.
        GitRefsTest.git(root, "status");
        assertFalse(java.util.Arrays.equals(before, Files.readAllBytes(index)));
    }

    @Test
    public void aFileThatIsGoneIsCommittedWithAnotherInConflictAndNoMergeUnderWay() throws Exception {
        // A stash applied over a commit: in conflict, and no merge is under way.
        write("both.txt", "stashed\n");
        git("stash", "--quiet");
        write("both.txt", "committed\n");
        git("commit", "--quiet", "-am", "committed");
        assertTrue(GitClient.result(root, Map.of(), "stash", "apply").exitCode() != 0);
        assertTrue(GitClient.status(root).hasConflicts());
        Files.delete(root.resolve("deleted.txt"));

        GitClient.Result commit = GitClient.commitOf(root, List.of("deleted.txt"), "gone");

        // The one in conflict is three times in the index, and is neither committed nor resolved.
        assertEquals(commit.output(), 0, commit.exitCode());
        assertEquals("deleted.txt", GitClient.result(root, Map.of(), "log", "-1", "--format=", "--name-only").output().strip());
        assertTrue("left as it was", GitClient.status(root).hasConflicts());
    }

    @Test
    public void freshCommitIsClean() throws IOException {
        assertTrue(GitClient.status(root).isClean());
    }

    @Test
    public void whatGitSaysBesideItsOutputIsNoPartOfWhatIsRead() throws Exception {
        write("modified.txt", "changed on disk\n");
        // Git traces to its standard error, as a hook, a helper or the configuration warn there.
        Map<String, String> traced = Map.of("GIT_TRACE", "1");

        GitClient.Result status = GitClient.result(root, traced, "status", "--porcelain=v2", "-z");
        assertEquals(status.output(), 0, status.exitCode());
        assertFalse(status.output(), status.output().contains("trace:"));
        assertEquals(Map.of("modified.txt", VcsChangeKind.MODIFIED),
                changes(GitStatusParser.parse(status.output()), VcsCompareMode.HEAD_VS_WORKING_TREE));

        // Of a command that failed, what it said is what there is to show.
        GitClient.Result failed = GitClient.result(root, traced, "rev-parse", "--verify", "--quiet", "no-such-branch");
        assertTrue(failed.exitCode() != 0);
        assertTrue(failed.output(), failed.output().contains("trace:"));
    }

    @Test
    public void tellsTheThreeCompareModesApart() throws Exception {
        write("modified.txt", "changed on disk\n");
        write("staged.txt", "changed and staged\n");
        git("add", "staged.txt");
        write("both.txt", "staged content\n");
        git("add", "both.txt");
        write("both.txt", "staged content\nand more on disk\n");
        git("mv", "renamed.txt", "moved.txt");
        Files.delete(root.resolve("deleted.txt"));
        git("rm", "--quiet", "removed.txt");
        write("new folder/untracked file.txt", "new\n");
        write("added.txt", "new and staged\n");
        git("add", "added.txt");

        VcsStatus status = GitClient.status(root);

        assertEquals(Map.of(
                "added.txt", VcsChangeKind.ADDED,
                "both.txt", VcsChangeKind.MODIFIED,
                "deleted.txt", VcsChangeKind.DELETED,
                "modified.txt", VcsChangeKind.MODIFIED,
                "moved.txt", VcsChangeKind.RENAMED,
                "new folder/untracked file.txt", VcsChangeKind.UNTRACKED,
                "removed.txt", VcsChangeKind.DELETED,
                "staged.txt", VcsChangeKind.MODIFIED),
                changes(status, VcsCompareMode.HEAD_VS_WORKING_TREE));
        assertEquals(Map.of(
                "added.txt", VcsChangeKind.ADDED,
                "both.txt", VcsChangeKind.MODIFIED,
                "moved.txt", VcsChangeKind.RENAMED,
                "removed.txt", VcsChangeKind.DELETED,
                "staged.txt", VcsChangeKind.MODIFIED),
                changes(status, VcsCompareMode.HEAD_VS_INDEX));
        assertEquals(Map.of(
                "both.txt", VcsChangeKind.MODIFIED,
                "deleted.txt", VcsChangeKind.DELETED,
                "modified.txt", VcsChangeKind.MODIFIED,
                "new folder/untracked file.txt", VcsChangeKind.UNTRACKED),
                changes(status, VcsCompareMode.INDEX_VS_WORKING_TREE));

        VcsFileStatus moved = status.files().stream()
                .filter(file -> file.path().equals("moved.txt")).findFirst().orElseThrow();
        assertEquals("renamed.txt", moved.originalPath());
    }

    @Test
    public void commitOfEveryChangeLeavesTheRepositoryClean() throws Exception {
        write("modified.txt", "changed on disk\n");
        write("untracked.txt", "new\n");

        assertEquals(0, GitClient.addAll(root).exitCode());
        assertEquals(Map.of("modified.txt", VcsChangeKind.MODIFIED, "untracked.txt", VcsChangeKind.ADDED),
                changes(GitClient.status(root), VcsCompareMode.HEAD_VS_INDEX));
        assertEquals(0, GitClient.commit(root, "second").exitCode());
        assertTrue(GitClient.status(root).isClean());
    }

    @Test
    public void statusAndCommitOfAFolderLeaveTheRestOfTheRepositoryAlone() throws Exception {
        write("project/src/App.java", "class App {}\n");
        write("other/Readme.txt", "first\n");
        git("add", "-A");
        git("commit", "--quiet", "-m", "two projects");
        write("project/src/App.java", "class App { int changed; }\n");
        write("project/new.txt", "new\n");
        write("other/Readme.txt", "changed\n");
        Path project = root.resolve("project");

        // The folder's changes only, with paths from the repository root.
        assertEquals(Map.of("project/new.txt", VcsChangeKind.UNTRACKED, "project/src/App.java", VcsChangeKind.MODIFIED),
                changes(GitClient.status(project), VcsCompareMode.HEAD_VS_WORKING_TREE));

        assertEquals(0, GitClient.addAll(project).exitCode());
        // Staged by hand in the other project: a commit of this one must not take it.
        git("add", "other/Readme.txt");
        GitClient.Result commit = GitClient.commit(project, "project only");
        assertEquals(commit.output(), 0, commit.exitCode());

        assertTrue(GitClient.status(project).isClean());
        assertEquals(Map.of("other/Readme.txt", VcsChangeKind.MODIFIED),
                changes(GitClient.status(root), VcsCompareMode.HEAD_VS_INDEX));
    }

    @Test
    public void aMergeIsConcludedFromAFolderOfTheRepository() throws Exception {
        write("project/App.java", "class App {}\n");
        write("other/Readme.txt", "first\n");
        git("add", "-A");
        git("commit", "--quiet", "-m", "two projects");
        git("checkout", "--quiet", "-b", "feature");
        write("project/App.java", "class App { int feature; }\n");
        write("other/Readme.txt", "feature\n");
        git("commit", "--quiet", "-am", "feature");
        git("checkout", "--quiet", "-");
        git("merge", "--quiet", "--no-ff", "--no-commit", "feature");
        Path project = root.resolve("project");
        assertTrue(GitClient.isMerging(project));

        assertEquals(0, GitClient.addAll(project).exitCode());
        // Git commits no part of a merge: the commit is of all of it, the other project as well.
        GitClient.Result commit = GitClient.commit(project, "merged");
        assertEquals(commit.output(), 0, commit.exitCode());

        assertFalse(GitClient.isMerging(project));
        assertTrue(GitClient.status(root).isClean());
    }

    @Test
    public void aFileRenamedGoneAndWrittenAgainWhereItWasIsOneChangedFile() throws Exception {
        git("mv", "renamed.txt", "moved.txt");
        Files.delete(root.resolve("moved.txt"));
        write("renamed.txt", "written again\n");

        VcsStatus status = GitClient.status(root);

        assertEquals(Map.of("renamed.txt", VcsChangeKind.MODIFIED),
                changes(status, VcsCompareMode.HEAD_VS_WORKING_TREE));
        assertEquals(1, status.files(VcsCompareMode.HEAD_VS_WORKING_TREE).size());
    }

    @Test
    public void nothingIsStagedOrCommittedWhileAFileIsConflicted() throws Exception {
        git("checkout", "--quiet", "-b", "feature");
        write("both.txt", "theirs\n");
        git("commit", "--quiet", "-am", "theirs");
        git("checkout", "--quiet", "-");
        write("both.txt", "ours\n");
        git("commit", "--quiet", "-am", "ours");
        // The merge stops at the conflict, with its markers in the file.
        assertTrue(gitFails("merge", "--quiet", "feature"));
        write("modified.txt", "another change\n");
        VcsStatus before = GitClient.status(root);
        assertTrue(before.hasConflicts());
        String head = head();

        GitClient.Result commit = GitClient.commitAll(root, "would call the conflict resolved");

        assertTrue(commit.exitCode() != 0);
        assertEquals("Resolve the conflicted files before committing", commit.output());
        assertEquals("no commit was made", head, head());
        // The file is still unmerged in the index, and nothing else was staged.
        assertEquals(before, GitClient.status(root));
        assertTrue(Files.readString(root.resolve("both.txt")).contains("<<<<<<<"));

        // Resolved by hand and told so to git, the merge is committed with every change.
        write("both.txt", "ours and theirs\n");
        git("add", "both.txt");
        commit = GitClient.commitAll(root, "merged");
        assertEquals(commit.output(), 0, commit.exitCode());
        assertTrue(GitClient.status(root).isClean());
        assertFalse(GitClient.isMerging(root));
    }

    @Test
    public void whatIsCommittedIsTheWorkingTreeWhateverWasStaged() throws Exception {
        // Staged and then undone on disk: no change. Deleted in the index: deleted.
        write("staged.txt", "changed and staged\n");
        git("add", "staged.txt");
        write("staged.txt", "first line of staged.txt\nsecond line\nthird line\n");
        git("rm", "--quiet", "removed.txt");
        // Deleted in the index and written again: the file stays, with what it holds now.
        git("rm", "--quiet", "deleted.txt");
        write("deleted.txt", "written again\n");
        write("untracked.txt", "new\n");

        GitClient.Result commit = GitClient.commitAll(root, "the working tree");

        assertEquals(commit.output(), 0, commit.exitCode());
        assertTrue(GitClient.status(root).isClean());
        assertEquals(List.of("deleted.txt", "removed.txt", "untracked.txt"), committedPaths());
        assertEquals("written again\n", Files.readString(root.resolve("deleted.txt")));
    }

    @Test
    public void aChangeStagedAndUndoneAloneLeavesNothingToCommit() throws Exception {
        write("staged.txt", "changed and staged\n");
        git("add", "staged.txt");
        write("staged.txt", "first line of staged.txt\nsecond line\nthird line\n");
        assertFalse(GitClient.status(root).isClean());
        String head = head();

        GitClient.Result commit = GitClient.commitAll(root, "nothing");

        // No commit and no failure: the index is back at the last commit, as the disk is.
        assertEquals(commit.output(), 0, commit.exitCode());
        assertEquals(head, head());
        assertTrue(GitClient.status(root).isClean());
    }

    @Test
    public void addStagesTheFileOrTheFolderSelectedAsItIsOnDiskAndNoOther() throws Exception {
        write("modified.txt", "changed on disk\n");
        write("staged.txt", "changed too\n");
        write("folder/new.txt", "new\n");
        write("folder/deep/other.txt", "new\n");
        Files.delete(root.resolve("deleted.txt"));

        // A file: that one, and no other.
        GitClient.Result add = GitClient.add(root, root.resolve("modified.txt"));
        assertEquals(add.output(), 0, add.exitCode());
        assertEquals(Map.of("modified.txt", VcsChangeKind.MODIFIED),
                changes(GitClient.status(root), VcsCompareMode.HEAD_VS_INDEX));

        // A folder: all that is in it, what is new as well.
        add = GitClient.add(root, root.resolve("folder"));
        assertEquals(add.output(), 0, add.exitCode());
        assertEquals(Map.of("modified.txt", VcsChangeKind.MODIFIED, "folder/new.txt", VcsChangeKind.ADDED,
                "folder/deep/other.txt", VcsChangeKind.ADDED),
                changes(GitClient.status(root), VcsCompareMode.HEAD_VS_INDEX));

        // A file that is gone: that it is.
        add = GitClient.add(root, root.resolve("deleted.txt"));
        assertEquals(add.output(), 0, add.exitCode());
        assertEquals(VcsChangeKind.DELETED,
                changes(GitClient.status(root), VcsCompareMode.HEAD_VS_INDEX).get("deleted.txt"));
        // Nothing where nothing changed, and no failure.
        add = GitClient.add(root, root.resolve("renamed.txt"));
        assertEquals(add.output(), 0, add.exitCode());
        assertFalse(changes(GitClient.status(root), VcsCompareMode.HEAD_VS_INDEX).containsKey("staged.txt"));

        // What is not in the tree is said, and git is not asked.
        add = GitClient.add(root, root.getParent().resolve("elsewhere.txt"));
        assertTrue(add.exitCode() != 0);
        assertTrue(add.output(), add.output().endsWith("is not in the working tree."));
    }

    @Test
    public void aFileIsAddedByItsNameAsItIsWrittenWhateverCharactersItHas() throws Exception {
        GitRefsTest.assumeNamed("a[1]*.txt");
        // To git a name with a star is a pattern, unless it is told to take it as written.
        write("a[1]*.txt", "new\n");
        write("a1x.txt", "new\n");
        write("a[1]b.txt", "new\n");

        GitClient.Result add = GitClient.add(root, root.resolve("a[1]*.txt"));
        assertEquals(add.output(), 0, add.exitCode());
        assertEquals(Map.of("a[1]*.txt", VcsChangeKind.ADDED),
                changes(GitClient.status(root), VcsCompareMode.HEAD_VS_INDEX));

        GitClient.Result commit = GitClient.commitOf(root, root.resolve("a[1]*.txt"), "one file");
        assertEquals(commit.output(), 0, commit.exitCode());
        assertEquals(List.of("a[1]*.txt"), committedPaths());
    }

    @Test
    public void commitOfAFileCommitsItsChangesAndLeavesTheOthersAsTheyWere() throws Exception {
        write("modified.txt", "changed on disk\n");
        write("staged.txt", "changed and staged\n");
        git("add", "staged.txt");
        write("untracked.txt", "new\n");

        GitClient.Result commit = GitClient.commitOf(root, root.resolve("modified.txt"), "one file");
        assertEquals(commit.output(), 0, commit.exitCode());
        assertEquals(List.of("modified.txt"), committedPaths());
        // What was staged elsewhere is still staged, and what was not is not.
        VcsStatus left = GitClient.status(root);
        assertEquals(Map.of("staged.txt", VcsChangeKind.MODIFIED), changes(left, VcsCompareMode.HEAD_VS_INDEX));
        assertEquals(Map.of("untracked.txt", VcsChangeKind.UNTRACKED),
                changes(left, VcsCompareMode.INDEX_VS_WORKING_TREE));

        // A new file, which git does not keep yet; one that is gone.
        commit = GitClient.commitOf(root, root.resolve("untracked.txt"), "a new file");
        assertEquals(commit.output(), 0, commit.exitCode());
        assertEquals(List.of("untracked.txt"), committedPaths());
        Files.delete(root.resolve("deleted.txt"));
        commit = GitClient.commitOf(root, root.resolve("deleted.txt"), "a file that is gone");
        assertEquals(commit.output(), 0, commit.exitCode());
        assertEquals(List.of("deleted.txt"), committedPaths());

        // Nothing where nothing changed: no commit, and no failure.
        String head = head();
        commit = GitClient.commitOf(root, root.resolve("renamed.txt"), "nothing");
        assertEquals(commit.output(), 0, commit.exitCode());
        assertEquals(head, head());
    }

    @Test
    public void commitOfAFolderCommitsAllThatChangedInItAndOfTheTreeEveryChange() throws Exception {
        write("folder/kept.txt", "kept\n");
        git("add", "-A");
        git("commit", "--quiet", "-m", "a folder");
        write("folder/kept.txt", "changed\n");
        write("folder/deep/new.txt", "new\n");
        write("modified.txt", "changed on disk\n");

        GitClient.Result commit = GitClient.commitOf(root, root.resolve("folder"), "the folder");
        assertEquals(commit.output(), 0, commit.exitCode());
        assertEquals(List.of("folder/deep/new.txt", "folder/kept.txt"), committedPaths());
        assertEquals(Map.of("modified.txt", VcsChangeKind.MODIFIED),
                changes(GitClient.status(root), VcsCompareMode.HEAD_VS_WORKING_TREE));

        // The tree itself: Commit All.
        commit = GitClient.commitOf(root, root, "the rest");
        assertEquals(commit.output(), 0, commit.exitCode());
        assertTrue(GitClient.status(root).isClean());
    }

    @Test
    public void commitOfASelectionIsRefusedWithAConflictInItAndWhileAMergeIsNotFinished() throws Exception {
        git("checkout", "--quiet", "-b", "feature");
        write("both.txt", "theirs\n");
        git("commit", "--quiet", "-am", "theirs");
        git("checkout", "--quiet", "-");
        write("both.txt", "ours\n");
        git("commit", "--quiet", "-am", "ours");
        assertTrue(gitFails("merge", "--quiet", "feature"));
        write("modified.txt", "another change\n");
        VcsStatus before = GitClient.status(root);
        String head = head();

        // The file in conflict: staging it would call the conflict resolved.
        GitClient.Result commit = GitClient.commitOf(root, root.resolve("both.txt"), "would resolve it");
        assertTrue(commit.exitCode() != 0);
        assertEquals("Resolve the conflicted files before committing", commit.output());
        // Another file: git commits a merge as a whole, so nothing is staged for a part of it.
        commit = GitClient.commitOf(root, root.resolve("modified.txt"), "a part of a merge");
        assertTrue(commit.exitCode() != 0);
        assertTrue(commit.output(), commit.output().startsWith("A merge is not finished"));
        assertEquals("no commit was made", head, head());
        assertEquals(before, GitClient.status(root));
    }

    /** The paths the last commit changed, in order. */
    @Test
    public void commitOfTheFilesChosenCommitsThoseAndLeavesTheOthersAsTheyWere() throws Exception {
        GitRefsTest.assumeNamed("we[i]rd *.txt");
        write("src/kept.txt", "first\n");
        write("src/moved.txt", "moved, with a text long enough for git to know it again\n");
        git("add", "-A");
        git("commit", "--quiet", "-m", "a folder");
        write("src/kept.txt", "changed\n");
        write("src/we[i]rd *.txt", "new, and named as no pattern\n");
        write("src/left.txt", "new, and not chosen\n");
        write("modified.txt", "changed and staged, elsewhere\n");
        git("add", "modified.txt");
        git("mv", "src/moved.txt", "src/renamed.txt");

        // A file that was moved goes with where it was: that it is gone from there is of the same change.
        GitClient.Result commit = GitClient.commitOf(root,
                List.of("src/kept.txt", "src/we[i]rd *.txt", "src/renamed.txt", "src/moved.txt"), "some of them");

        assertEquals(commit.output(), 0, commit.exitCode());
        // The file that was moved is told once, where it is now.
        assertEquals(List.of("src/kept.txt", "src/renamed.txt", "src/we[i]rd *.txt"),
                committedPaths().stream().sorted().toList());
        // Nothing of it is left staged: that it is gone from where it was is committed too.
        VcsStatus left = GitClient.status(root);
        assertEquals(Map.of("modified.txt", VcsChangeKind.MODIFIED), changes(left, VcsCompareMode.HEAD_VS_INDEX));
        assertEquals(Map.of("src/left.txt", VcsChangeKind.UNTRACKED), changes(left, VcsCompareMode.INDEX_VS_WORKING_TREE));
    }

    @Test
    public void moreFilesThanACommandLineHasRoomForAreCommittedAsAFew() throws Exception {
        List<String> chosen = new java.util.ArrayList<>();
        for (int i = 0; i < 1500; i++) {
            String path = "many/a-folder-with-a-name-long-enough-to-count/and-another-below-it/file-number-" + i + ".txt";
            write(path, "one of many\n");
            chosen.add(path);
        }
        write("many/left.txt", "not chosen\n");

        GitClient.Result commit = GitClient.commitOf(root, chosen, "many");

        assertEquals(commit.output(), 0, commit.exitCode());
        assertEquals(1500, committedPaths().size());
        assertEquals(Map.of("many/left.txt", VcsChangeKind.UNTRACKED),
                changes(GitClient.status(root), VcsCompareMode.HEAD_VS_WORKING_TREE));
    }

    private List<String> committedPaths() {
        GitClient.Result names = GitClient.result(root, Map.of(), "diff", "--name-only", "HEAD~1", "HEAD");
        assertEquals(names.output(), 0, names.exitCode());
        return names.output().lines().sorted().toList();
    }

    private String head() {
        GitClient.Result head = GitClient.result(root, Map.of(), "rev-parse", "HEAD");
        assertEquals(head.output(), 0, head.exitCode());
        return head.output().trim();
    }

    private boolean gitFails(String... args) {
        return GitClient.result(root, Map.of(), args).exitCode() != 0;
    }

    private static Map<String, VcsChangeKind> changes(VcsStatus status, VcsCompareMode mode) {
        Map<String, VcsChangeKind> changes = new TreeMap<>();
        for (VcsFileStatus file : status.files(mode)) {
            changes.put(file.path(mode), file.change(mode).orElseThrow());
        }
        return changes;
    }

    private void write(String name, String content) throws IOException {
        Path file = root.resolve(name);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content, StandardCharsets.UTF_8);
    }

    private void git(String... args) throws Exception {
        List<String> command = new ArrayList<>(List.of("git", "-C", root.toString()));
        command.addAll(List.of(args));
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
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
