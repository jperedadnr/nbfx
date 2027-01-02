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
import java.util.List;
import javafx.scene.control.MenuItem;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.netbeans.modules.nbfx.ide.vcs.model.VcsFileStatus;
import org.netbeans.modules.nbfx.test.fx.JavaFxTestSupport;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Ignore and Unignore write a file or a folder to the {@code .gitignore} of its working tree and
 * take it out again, and leave alone what git keeps and what another rule ignores. Skipped where
 * git is not installed.
 */
public class GitIgnoreTest {

    @Rule
    public final TemporaryFolder temp = new TemporaryFolder();

    private Path root;

    @Before
    public void createRepository() throws Exception {
        Assume.assumeTrue("git is not installed", GitRefsTest.gitAvailable());
        root = temp.newFolder("repository").toPath().toRealPath();
        GitRefsTest.git(root, "init", "--quiet");
        GitRefsTest.git(root, "config", "user.name", "nbfx test");
        GitRefsTest.git(root, "config", "user.email", "test@example.invalid");
        GitRefsTest.git(root, "config", "commit.gpgsign", "false");
        // No rule of the machine: what the user ignores everywhere is not of the test.
        GitRefsTest.git(root, "config", "core.excludesFile", temp.newFile("no-rules").getAbsolutePath());
        write("pom.xml", "<project/>\n");
        GitRefsTest.git(root, "add", "-A");
        GitRefsTest.git(root, "commit", "--quiet", "-m", "initial");
        write("target/classes/App.class", "built\n");
        write("target/maven-status/inputFiles.lst", "built\n");
        write("notes.txt", "mine\n");
    }

    @Test
    public void aFolderIsIgnoredByItsPathFromTheRootInAFileThatIsMade() throws Exception {
        assertEquals(new GitIgnore.State(true, false), GitIgnore.state(root, root.resolve("target")));

        GitClient.Result ignored = GitIgnore.ignore(root, root.resolve("target"));

        assertEquals(ignored.output(), 0, ignored.exitCode());
        assertEquals("/target/\n", Files.readString(root.resolve(".gitignore")));
        // Out of the changes, with all that is in it: the file that ignores it is one itself.
        assertEquals(List.of(".gitignore", "notes.txt"), changed());
        assertEquals(new GitIgnore.State(false, true), GitIgnore.state(root, root.resolve("target")));
        assertEquals(new GitIgnore.State(false, true), GitIgnore.state(root, root.resolve("target/classes/App.class")));
    }

    @Test
    public void aFileIsWrittenAfterWhatTheFileHoldsWithTheEndsOfLineItHas() throws Exception {
        // Without an end of line after its last rule, and with those of Windows.
        Files.writeString(root.resolve(".gitignore"), "# built\r\n*.log", StandardCharsets.UTF_8);

        GitClient.Result ignored = GitIgnore.ignore(root, root.resolve("notes.txt"));

        assertEquals(ignored.output(), 0, ignored.exitCode());
        assertEquals("# built\r\n*.log\r\n/notes.txt\r\n", Files.readString(root.resolve(".gitignore")));

        // Taken out again: the file is as it was but for the end of its last line.
        GitClient.Result unignored = GitIgnore.unignore(root, root.resolve("notes.txt"));
        assertEquals(unignored.output(), 0, unignored.exitCode());
        assertEquals("# built\r\n*.log\r\n", Files.readString(root.resolve(".gitignore")));
        assertTrue(changed().contains("notes.txt"));
    }

    @Test
    public void aNameThatIsAPatternToGitIgnoresThatFileAndNoOther() throws Exception {
        GitRefsTest.assumeNamed("a[1]*.txt");
        write("a[1]*.txt", "mine\n");
        write("a1x.txt", "mine\n");

        assertEquals("/a\\[1]\\*.txt", GitIgnore.pattern(root, root.resolve("a[1]*.txt")));
        GitClient.Result ignored = GitIgnore.ignore(root, root.resolve("a[1]*.txt"));

        assertEquals(ignored.output(), 0, ignored.exitCode());
        assertFalse(changed().contains("a[1]*.txt"));
        assertTrue(changed().contains("a1x.txt"));
        // And a file of that name in a folder is not ignored by it: the path is from the root.
        write("deep/notes.txt", "other\n");
        GitIgnore.ignore(root, root.resolve("notes.txt"));
        assertTrue(changed().contains("deep/notes.txt"));
        assertFalse(changed().contains("notes.txt"));
    }

    @Test
    public void whatCanBeDoneIsToldOfThoseTheActionsAreOfAndNotOfOneInsideAnother() throws Exception {
        write("out/a/kept.txt", "kept\n");
        GitRefsTest.git(root, "add", "out/a/kept.txt");
        GitRefsTest.git(root, "commit", "--quiet", "-m", "kept");
        write("out/a/made.txt", "made\n");
        // The file git keeps is in the folder, which is the one that is ignored: as the action does.
        List<Path> selected = List.of(root.resolve("out/a"), root.resolve("out/a/kept.txt"));
        assertEquals(List.of(root.resolve("out/a")), GitBrowserActions.Chosen.of(root, selected).paths());
        assertEquals(new GitIgnore.State(true, false), GitIgnore.state(root, selected));
        assertEquals("alone, it cannot be", new GitIgnore.State(false, false),
                GitIgnore.state(root, List.of(root.resolve("out/a/kept.txt"))));
        // Of nothing, and with one that is not in the working tree: nothing can be done.
        assertEquals(List.of(), GitBrowserActions.Chosen.of(root, List.of()).paths());
        assertEquals(new GitIgnore.State(false, false), GitIgnore.state(root, List.of()));
        assertEquals(new GitIgnore.State(false, false),
                GitIgnore.state(root, List.of(root.resolve("out/a"), root.getParent().resolve("elsewhere"))));
    }

    @Test
    public void whatGitKeepsAndWhatIsIgnoredAlreadyAreSaidAndNothingIsWritten() throws Exception {
        // A file git keeps is not ignored, whatever the file says.
        assertEquals(new GitIgnore.State(false, false), GitIgnore.state(root, root.resolve("pom.xml")));
        GitClient.Result kept = GitIgnore.ignore(root, root.resolve("pom.xml"));
        assertTrue(kept.exitCode() != 0);
        assertEquals("pom.xml is kept by git, which does not ignore a file it keeps: nothing was written.", kept.output());
        // The tree itself, and what is not in it.
        assertTrue(GitIgnore.ignore(root, root).exitCode() != 0);
        assertTrue(GitIgnore.ignore(root, root.getParent().resolve("elsewhere")).exitCode() != 0);
        assertFalse(Files.exists(root.resolve(".gitignore")));

        // Twice: once.
        assertEquals(0, GitIgnore.ignore(root, root.resolve("target")).exitCode());
        GitClient.Result again = GitIgnore.ignore(root, root.resolve("target"));
        assertTrue(again.exitCode() != 0);
        assertEquals("target is ignored already.", again.output());
        assertEquals("/target/\n", Files.readString(root.resolve(".gitignore")));
    }

    @Test
    public void whatIsNotIgnoredAndWhatAnotherRuleIgnoresAreNotUnignored() throws Exception {
        GitClient.Result not = GitIgnore.unignore(root, root.resolve("notes.txt"));
        assertTrue(not.exitCode() != 0);
        assertEquals("notes.txt is not ignored.", not.output());

        // By a pattern written by hand: the rule is told, and left where it is.
        Files.writeString(root.resolve(".gitignore"), "*.txt\n", StandardCharsets.UTF_8);
        GitClient.Result other = GitIgnore.unignore(root, root.resolve("notes.txt"));
        assertTrue(other.exitCode() != 0);
        assertEquals("notes.txt is ignored by a rule that Ignore did not write: .gitignore:1:*.txt", other.output());
        assertEquals("*.txt\n", Files.readString(root.resolve(".gitignore")));

        // A folder written by hand without the / at its end is the folder all the same.
        Files.writeString(root.resolve(".gitignore"), "/target\n", StandardCharsets.UTF_8);
        GitClient.Result folder = GitIgnore.unignore(root, root.resolve("target"));
        assertEquals(folder.output(), 0, folder.exitCode());
        assertEquals("", Files.readString(root.resolve(".gitignore")));
    }

    @Test
    public void aNameWithALineBreakIsNotWrittenAsItWouldBeTwoRules() throws Exception {
        Path broken;
        try {
            broken = Files.writeString(root.resolve("two\nlines.txt"), "text");
        } catch (java.io.IOException | java.nio.file.InvalidPathException ex) {
            org.junit.Assume.assumeNoException("no such names here", ex);
            return;
        }
        // Offered, so that it is said why it is not done.
        assertEquals(new GitIgnore.State(true, false), GitIgnore.state(root, broken));
        GitClient.Result refused = GitIgnore.ignore(root, broken);
        assertTrue(refused.exitCode() != 0);
        assertEquals("two lines.txt has a line break in its name, and a rule of .gitignore is one line: nothing was written.",
                refused.output());
        assertFalse(Files.exists(root.resolve(".gitignore")));
    }

    @Test
    public void theEntriesOfAMenuAreToldApartAsItOpensAndIgnoreWhatTheMenuIsOf() throws Exception {
        FileObject target = FileUtil.toFileObject(root.resolve("target").toFile());
        GitMenuEntries entries = JavaFxTestSupport.onFx(() -> new GitMenuEntries(false,
                new GitActions(new GitRepositoryReads(GitRefs::read), () -> root, () -> { }, () -> List.of(target),
                        () -> { }, () -> { })));
        assertEquals(List.of("Ignore", "Unignore"), entries.ignore.getItems().stream().map(MenuItem::getText).toList());
        // Until it is read both can be chosen.
        assertFalse(entries.ignoreIt.isDisable() || entries.unignoreIt.isDisable());

        JavaFxTestSupport.onFx(entries::lookAtTheRepository);
        GitToolBarTest.await("not ignored", () -> entries.unignoreIt.isDisable());
        assertFalse(entries.ignoreIt.isDisable());

        JavaFxTestSupport.onFx(() -> entries.ignoreIt.fire());
        GitToolBarTest.await("ignored", () -> Files.exists(root.resolve(".gitignore")));
        assertEquals("/target/\n", Files.readString(root.resolve(".gitignore")));

        JavaFxTestSupport.onFx(entries::lookAtTheRepository);
        GitToolBarTest.await("ignored", () -> entries.ignoreIt.isDisable());
        assertFalse(entries.unignoreIt.isDisable());
        JavaFxTestSupport.onFx(() -> entries.unignoreIt.fire());
        GitToolBarTest.await("unignored", () -> {
            try {
                return Files.readString(root.resolve(".gitignore")).isEmpty();
            } catch (java.io.IOException ex) {
                return false;
            }
        });
    }

    /** The paths of the changes of the working tree, in order. */
    private List<String> changed() throws Exception {
        return GitClient.status(root).files().stream().map(VcsFileStatus::path).sorted().toList();
    }

    @Test
    public void aLinkIsNamedAddedCommittedAndIgnoredItselfAndNotWhatItLeadsTo() throws Exception {
        Path outside = temp.newFolder("elsewhere").toPath().toRealPath();
        write("docs/guide.txt", "mine\n");
        Path throughLink = temp.getRoot().toPath().toRealPath().resolve("project");
        try {
            Files.createSymbolicLink(root.resolve("to-file"), Path.of("pom.xml"));
            Files.createSymbolicLink(root.resolve("to-folder"), Path.of("docs"));
            Files.createSymbolicLink(root.resolve("to-outside"), outside);
            Files.createSymbolicLink(throughLink, root);
        } catch (java.io.IOException | UnsupportedOperationException ex) {
            Assume.assumeNoException("links cannot be made here", ex);
        }
        // What is reached through a link is where it is on disk, and so is the tree.
        assertEquals("docs/guide.txt", GitClient.named(root, root.resolve("to-folder/guide.txt")));
        assertEquals(".", GitClient.named(root, throughLink));
        assertEquals(".", GitClient.named(throughLink, throughLink));
        assertEquals("to-file", GitClient.named(throughLink, throughLink.resolve("to-file")));
        assertTrue(GitClient.isFolder(throughLink, throughLink));

        for (String name : List.of("to-file", "to-folder", "to-outside")) {
            Path link = root.resolve(name);
            assertEquals(name, GitClient.named(root, link));
            assertFalse(name, GitClient.isFolder(root, link));
            // A link to a folder is a file to git: a rule with a / at its end is not of it.
            assertEquals("/" + name, GitIgnore.pattern(root, link));
            GitClient.Result done = GitIgnore.ignore(root, link);
            assertEquals(done.output(), 0, done.exitCode());
            assertEquals(name, new GitIgnore.State(false, true), GitIgnore.state(root, link));
            done = GitIgnore.unignore(root, link);
            assertEquals(done.output(), 0, done.exitCode());
            assertTrue(changed().contains(name));

            write("pom.xml", "<project>" + name + "</project>\n");
            done = GitClient.commitOf(root, link, "the link " + name);
            assertEquals(done.output(), 0, done.exitCode());
            assertFalse(changed().contains(name));
            assertTrue("what it leads to is not committed", changed().contains("pom.xml"));
        }
        assertTrue(changed().stream().anyMatch(path -> path.startsWith("docs")));
    }

    private void write(String name, String content) throws Exception {
        Path file = root.resolve(name);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content, StandardCharsets.UTF_8);
    }
}
