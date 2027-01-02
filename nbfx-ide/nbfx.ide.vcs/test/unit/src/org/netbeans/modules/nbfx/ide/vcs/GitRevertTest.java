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

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Checkout Revision, Checkout Files and Revert Modifications do with a repository what they say,
 * to the file or the folder selected and to no other. Skipped where git is not installed.
 */
public class GitRevertTest {

    @Rule
    public final TemporaryFolder temp = new TemporaryFolder();

    private Path root;

    @Before
    public void createRepository() throws Exception {
        Assume.assumeTrue("git is not installed", GitRefsTest.gitAvailable());
        root = temp.newFolder("repository").toPath().toRealPath();
        GitRefsTest.git(root, "init", "--quiet", "--initial-branch=main");
        GitRefsTest.git(root, "config", "user.name", "nbfx test");
        GitRefsTest.git(root, "config", "user.email", "test@example.invalid");
        GitRefsTest.git(root, "config", "commit.gpgsign", "false");
        GitRefsTest.git(root, "config", "core.excludesFile", temp.newFile("no-rules").getAbsolutePath());
        write("a.txt", "first\n");
        write("src/b.txt", "first\n");
        write("src/c.txt", "first\n");
        GitRefsTest.git(root, "add", "-A");
        GitRefsTest.git(root, "commit", "--quiet", "-m", "initial");
        GitRefsTest.git(root, "tag", "v1");
        write("a.txt", "second\n");
        GitRefsTest.git(root, "commit", "--quiet", "-am", "second");
    }

    @Test
    public void revertOfAllTakesTheSelectionBackToTheLastCommitAndLeavesTheRest() throws Exception {
        write("src/b.txt", "staged\n");
        GitRefsTest.git(root, "add", "src/b.txt");
        write("src/b.txt", "staged, and changed again\n");
        write("src/c.txt", "changed\n");
        write("src/added.txt", "added\n");
        GitRefsTest.git(root, "add", "src/added.txt");
        write("src/new.txt", "new\n");
        write("a.txt", "changed elsewhere\n");

        GitClient.Result reverted = GitRevert.revert(root, root.resolve("src"), GitRevert.Kind.ALL, false);

        assertEquals(reverted.output(), 0, reverted.exitCode());
        assertEquals("first\n", read("src/b.txt"));
        assertEquals("first\n", read("src/c.txt"));
        // What was added and never committed is no longer staged, and stays as a new file.
        assertEquals(Map.of("a.txt", VcsChangeKind.MODIFIED, "src/added.txt", VcsChangeKind.UNTRACKED,
                "src/new.txt", VcsChangeKind.UNTRACKED), changes(VcsCompareMode.INDEX_VS_WORKING_TREE));
        assertTrue(changes(VcsCompareMode.HEAD_VS_INDEX).isEmpty());

        // With the new files removed as well: those of the selection, and no other.
        write("other.txt", "new elsewhere\n");
        reverted = GitRevert.revert(root, root.resolve("src"), GitRevert.Kind.ALL, true);
        assertEquals(reverted.output(), 0, reverted.exitCode());
        assertEquals(Map.of("a.txt", VcsChangeKind.MODIFIED, "other.txt", VcsChangeKind.UNTRACKED),
                changes(VcsCompareMode.INDEX_VS_WORKING_TREE));
    }

    @Test
    public void revertOfTheWorkingTreeKeepsWhatIsStagedAndOfTheIndexWhatIsOnDisk() throws Exception {
        write("src/b.txt", "staged\n");
        GitRefsTest.git(root, "add", "src/b.txt");
        write("src/b.txt", "staged, and changed again\n");

        // To the index: the file is what was staged, and that is still staged.
        GitClient.Result reverted = GitRevert.revert(root, root.resolve("src/b.txt"), GitRevert.Kind.WORKING_TREE, false);
        assertEquals(reverted.output(), 0, reverted.exitCode());
        assertEquals("staged\n", read("src/b.txt"));
        assertEquals(Map.of("src/b.txt", VcsChangeKind.MODIFIED), changes(VcsCompareMode.HEAD_VS_INDEX));

        // The index only: nothing is staged, and the file on disk is as it was.
        reverted = GitRevert.revert(root, root.resolve("src/b.txt"), GitRevert.Kind.INDEX, true);
        assertEquals(reverted.output(), 0, reverted.exitCode());
        assertEquals("staged\n", read("src/b.txt"));
        assertTrue(changes(VcsCompareMode.HEAD_VS_INDEX).isEmpty());
        assertEquals(Map.of("src/b.txt", VcsChangeKind.MODIFIED), changes(VcsCompareMode.INDEX_VS_WORKING_TREE));
    }

    @Test
    public void revertOfAFileThatGitDoesNotKeepIsNoFailureAndRemovesItOnlyWhenAskedTo() throws Exception {
        GitRefsTest.assumeNamed("new [1]*.txt");
        write("new [1]*.txt", "new\n");
        write("new 1x.txt", "new\n");

        GitClient.Result reverted = GitRevert.revert(root, root.resolve("new [1]*.txt"), GitRevert.Kind.ALL, false);
        assertEquals(reverted.output(), 0, reverted.exitCode());
        assertTrue(Files.exists(root.resolve("new [1]*.txt")));

        // By its name as it is written: the other file is no match of it.
        reverted = GitRevert.revert(root, root.resolve("new [1]*.txt"), GitRevert.Kind.WORKING_TREE, true);
        assertEquals(reverted.output(), 0, reverted.exitCode());
        assertFalse(Files.exists(root.resolve("new [1]*.txt")));
        assertTrue(Files.exists(root.resolve("new 1x.txt")));
        assertTrue(GitRevert.revert(root, root.getParent().resolve("elsewhere"), GitRevert.Kind.ALL, true).exitCode() != 0);
    }

    @Test
    public void checkoutFilesTakesTheSelectionBackToARevisionOrToTheIndex() throws Exception {
        write("src/b.txt", "staged\n");
        GitRefsTest.git(root, "add", "src/b.txt");
        write("src/b.txt", "changed again\n");

        // The index: what was staged, still staged.
        GitClient.Result checkedOut = GitRevert.checkoutFiles(root, root.resolve("src/b.txt"), null);
        assertEquals(checkedOut.output(), 0, checkedOut.exitCode());
        assertEquals("staged\n", read("src/b.txt"));

        // A revision: the file as it is there, on disk and in the index, and no other file.
        checkedOut = GitRevert.checkoutFiles(root, root.resolve("a.txt"), "v1");
        assertEquals(checkedOut.output(), 0, checkedOut.exitCode());
        assertEquals("first\n", read("a.txt"));
        assertEquals(Map.of("a.txt", VcsChangeKind.MODIFIED, "src/b.txt", VcsChangeKind.MODIFIED),
                changes(VcsCompareMode.HEAD_VS_INDEX));
        assertEquals("staged\n", read("src/b.txt"));

        // What names no revision is said by git; what could be taken for an option is not given to it.
        assertTrue(GitRevert.checkoutFiles(root, root.resolve("a.txt"), "no-such-revision").exitCode() != 0);
        GitClient.Result option = GitRevert.checkoutFiles(root, root.resolve("a.txt"), "--force");
        assertTrue(option.exitCode() != 0);
        assertEquals("\"--force\" names no revision or branch.", option.output());
    }

    @Test
    public void checkoutRevisionIsOnABranchOfTheRepositoryAndOnNoneForAnythingElse() throws Exception {
        GitRefsTest.git(root, "branch", "feature", "v1");

        GitClient.Result checkedOut = GitRevert.checkoutRevision(root, "feature", null);
        assertEquals(checkedOut.output(), 0, checkedOut.exitCode());
        assertEquals("feature", GitClient.branch(root));
        assertEquals("first\n", read("a.txt"));

        // A tag is none to be on: its commit, on no branch.
        checkedOut = GitRevert.checkoutRevision(root, "main", null);
        assertEquals(checkedOut.output(), 0, checkedOut.exitCode());
        checkedOut = GitRevert.checkoutRevision(root, "v1", null);
        assertEquals(checkedOut.output(), 0, checkedOut.exitCode());
        assertTrue(git("symbolic-ref", "--quiet", "HEAD").exitCode() != 0);
        assertEquals("first\n", read("a.txt"));

        // As a new branch, started there and checked out.
        checkedOut = GitRevert.checkoutRevision(root, "main", "topic");
        assertEquals(checkedOut.output(), 0, checkedOut.exitCode());
        assertEquals("refs/heads/topic", git("symbolic-ref", "HEAD").output().strip());
        assertEquals("second\n", read("a.txt"));

        assertTrue(GitRevert.checkoutRevision(root, "no-such-revision", null).exitCode() != 0);
        assertTrue(GitRevert.checkoutRevision(root, "-f", null).exitCode() != 0);
        assertTrue(GitRevert.checkoutRevision(root, "main", "two words").exitCode() != 0);
        assertFalse(GitRevert.valid(" "));
        assertTrue(GitRevert.valid("HEAD~2"));
    }

    @Test
    public void revertOfTheFilesChosenTakesThoseBackAndLeavesTheOthersOfTheFolder() throws Exception {
        write("src/b.txt", "staged\n");
        GitRefsTest.git(root, "add", "src/b.txt");
        write("src/b.txt", "staged, and changed again\n");
        write("src/c.txt", "changed, and not chosen\n");
        write("src/added.txt", "added\n");
        GitRefsTest.git(root, "add", "src/added.txt");
        write("src/new.txt", "new\n");
        write("src/new, not chosen.txt", "new\n");

        GitClient.Result reverted = GitRevert.revert(root, java.util.List.of("src/b.txt", "src/added.txt", "src/new.txt"),
                GitRevert.Kind.ALL, false);

        assertEquals(reverted.output(), 0, reverted.exitCode());
        assertEquals("first\n", read("src/b.txt"));
        assertEquals("changed, and not chosen\n", read("src/c.txt"));
        // What was added and never committed is no longer staged, and stays as a new file.
        assertTrue(changes(VcsCompareMode.HEAD_VS_INDEX).isEmpty());
        assertEquals(Map.of("src/c.txt", VcsChangeKind.MODIFIED, "src/added.txt", VcsChangeKind.UNTRACKED,
                "src/new.txt", VcsChangeKind.UNTRACKED, "src/new, not chosen.txt", VcsChangeKind.UNTRACKED),
                changes(VcsCompareMode.INDEX_VS_WORKING_TREE));

        // With the new files removed as well: those chosen, and no other.
        reverted = GitRevert.revert(root, java.util.List.of("src/added.txt", "src/new.txt"), GitRevert.Kind.ALL, true);
        assertEquals(reverted.output(), 0, reverted.exitCode());
        assertEquals(Map.of("src/c.txt", VcsChangeKind.MODIFIED, "src/new, not chosen.txt", VcsChangeKind.UNTRACKED),
                changes(VcsCompareMode.INDEX_VS_WORKING_TREE));

        // The index only: what is staged of the one chosen is not, and the file is as it was.
        write("src/b.txt", "staged again\n");
        GitRefsTest.git(root, "add", "src/b.txt", "src/c.txt");
        reverted = GitRevert.revert(root, java.util.List.of("src/b.txt"), GitRevert.Kind.INDEX, false);
        assertEquals(reverted.output(), 0, reverted.exitCode());
        assertEquals("staged again\n", read("src/b.txt"));
        assertEquals(Map.of("src/c.txt", VcsChangeKind.MODIFIED), changes(VcsCompareMode.HEAD_VS_INDEX));
    }

    @Test
    public void checkoutOfTheFilesChosenTakesThoseBackAndLeavesTheOthersOfTheFolder() throws Exception {
        write("src/b.txt", "changed\n");
        write("src/c.txt", "changed, and not chosen\n");
        write("a.txt", "changed since v1, and chosen\n");

        // From a revision: on disk and in the index.
        GitClient.Result done = GitRevert.checkoutFiles(root, java.util.List.of("src/b.txt", "a.txt"), "v1");
        assertEquals(done.output(), 0, done.exitCode());
        assertEquals("first\n", read("src/b.txt"));
        assertEquals("first\n", read("a.txt"));
        assertEquals("changed, and not chosen\n", read("src/c.txt"));

        // From the index: what is staged of the one chosen is the file again.
        write("src/b.txt", "staged\n");
        GitRefsTest.git(root, "add", "src/b.txt");
        write("src/b.txt", "changed again\n");
        done = GitRevert.checkoutFiles(root, java.util.List.of("src/b.txt"), null);
        assertEquals(done.output(), 0, done.exitCode());
        assertEquals("staged\n", read("src/b.txt"));
        assertEquals("changed, and not chosen\n", read("src/c.txt"));

        // Never given to git as an option.
        assertFalse(GitRevert.checkoutFiles(root, java.util.List.of("src/b.txt"), "--force").exitCode() == 0);
    }


    private GitClient.Result git(String... args) {
        return GitClient.result(root, Map.of(), args);
    }

    private Map<String, VcsChangeKind> changes(VcsCompareMode mode) throws Exception {
        Map<String, VcsChangeKind> changes = new TreeMap<>();
        for (VcsFileStatus file : GitClient.status(root).files(mode)) {
            changes.put(file.path(mode), file.change(mode).orElseThrow());
        }
        return changes;
    }

    @Test
    public void aLinkIsRevertedAndCheckedOutItselfAndNotWhatItLeadsTo() throws Exception {
        GitRefsTest.assumeGitKeepsLinks(root);
        Path outside = temp.newFolder("elsewhere").toPath().toRealPath();
        link("to-file", "a.txt");
        link("to-folder", "src");
        link("to-outside", outside.toString());
        GitRefsTest.git(root, "add", "-A");
        GitRefsTest.git(root, "commit", "--quiet", "-m", "links");
        write("a.txt", "not committed\n");
        write("src/b.txt", "not committed\n");

        for (String name : java.util.List.of("to-file", "to-folder", "to-outside")) {
            // Leads elsewhere than committed, and then taken back.
            for (boolean revert : new boolean[] {true, false}) {
                Files.delete(root.resolve(name));
                link(name, "src/c.txt");
                GitClient.Result done = revert
                        ? GitRevert.revert(root, root.resolve(name), GitRevert.Kind.ALL, true)
                        : GitRevert.checkoutFiles(root, root.resolve(name), "HEAD");
                assertEquals(done.output(), 0, done.exitCode());
                assertEquals(name.equals("to-file") ? "a.txt" : name.equals("to-folder") ? "src" : outside.toString(),
                        Files.readSymbolicLink(root.resolve(name)).toString());
            }
        }

        assertEquals("not committed\n", read("a.txt"));
        assertEquals("not committed\n", read("src/b.txt"));
    }

    private void link(String name, String to) throws Exception {
        try {
            Files.createSymbolicLink(root.resolve(name), Path.of(to));
        } catch (java.io.IOException | UnsupportedOperationException ex) {
            Assume.assumeNoException("links cannot be made here", ex);
        }
    }

    private String read(String name) throws Exception {
        return Files.readString(root.resolve(name), StandardCharsets.UTF_8);
    }

    private void write(String name, String content) throws Exception {
        Path file = root.resolve(name);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content, StandardCharsets.UTF_8);
    }
}
