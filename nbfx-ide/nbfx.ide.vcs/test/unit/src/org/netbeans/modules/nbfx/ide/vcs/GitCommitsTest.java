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
import java.util.concurrent.CancellationException;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.netbeans.api.nbfx.status.StatusMessageService;
import org.netbeans.junit.MockServices;
import org.netbeans.modules.nbfx.ide.vcs.GitHistory.Commit;
import org.netbeans.modules.nbfx.ide.vcs.GitHistory.Criteria;
import org.netbeans.modules.nbfx.ide.vcs.GitHistoryPane.CommitAction;
import org.netbeans.modules.nbfx.test.fx.JavaFxTestSupport;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

/**
 * Does to the commits of a real repository what the History view offers, through the {@code git}
 * command line. Skipped where git is not installed.
 * <p>
 * The repository has, the newest first: {@code merge} (of the branch {@code side}, which added
 * {@code side.txt}), {@code second} (which changed {@code a.txt}), {@code side} and {@code first}.
 */
public class GitCommitsTest {

    @Rule
    public final TemporaryFolder temp = new TemporaryFolder();

    private Path root;
    private Commit merge;
    private Commit second;
    private Commit first;

    @Before
    public void createRepository() throws Exception {
        Assume.assumeTrue("git is not installed", gitAvailable());
        root = temp.newFolder("repo").toPath();
        git("init", "--quiet", "--initial-branch=main");
        // The test must not depend on the machine's configuration.
        git("config", "user.name", "nbfx test");
        git("config", "user.email", "test@example.invalid");
        git("config", "commit.gpgsign", "false");
        // Nor a tag: what the user has set for their own is not what is tested.
        git("config", "tag.gpgSign", "false");
        git("config", "core.autocrlf", "false");
        write("a.txt", "one\n");
        git("add", "-A");
        git("commit", "--quiet", "-m", "first");
        git("checkout", "--quiet", "-b", "side");
        write("side.txt", "side\n");
        git("add", "-A");
        git("commit", "--quiet", "-m", "side");
        git("checkout", "--quiet", "main");
        write("a.txt", "one\ntwo\n");
        git("commit", "--quiet", "-am", "second");
        git("merge", "--quiet", "--no-ff", "side", "-m", "merge");
        List<Commit> commits = GitLog.read(root, Criteria.of(List.of())).commits();
        merge = commits.get(0);
        second = commits.stream().filter(commit -> commit.summary().equals("second")).findFirst().orElseThrow();
        first = commits.stream().filter(commit -> commit.summary().equals("first")).findFirst().orElseThrow();
    }

    @After
    public void hideWindows() throws InterruptedException {
        JavaFxTestSupport.hideWindows();
    }

    @Test
    public void aCommitIsCheckedOutOnNoBranchOrAsANewOne() throws Exception {
        assertEquals(0, GitCommits.checkout(root, first).exitCode());
        assertEquals(first.id(), gitOutput("rev-parse", "HEAD"));
        // On no branch: git names none.
        assertTrue(gitFails("symbolic-ref", "--quiet", "HEAD"));
        assertEquals("one\n", Files.readString(root.resolve("a.txt")));

        assertEquals(0, GitCommits.branch(root, "from-second", second, true).exitCode());
        assertEquals("refs/heads/from-second", gitOutput("symbolic-ref", "HEAD"));
        assertEquals(second.id(), gitOutput("rev-parse", "HEAD"));

        // A branch made and not checked out.
        assertEquals(0, GitCommits.branch(root, "kept", first, false).exitCode());
        assertEquals(first.id(), gitOutput("rev-parse", "refs/heads/kept"));
        assertEquals("refs/heads/from-second", gitOutput("symbolic-ref", "HEAD"));
        // What git refuses is said in its words.
        GitClient.Result again = GitCommits.branch(root, "kept", first, false);
        assertNotEquals(0, again.exitCode());
        assertTrue(again.output(), again.output().contains("already exists"));
    }

    @Test
    public void aCommitIsTaggedWithOrWithoutAMessage() throws Exception {
        assertEquals(0, GitCommits.tag(root, "plain", first, " ").exitCode());
        assertEquals(0, GitCommits.tag(root, "said", second, "The second one\n").exitCode());

        assertEquals(first.id(), gitOutput("rev-parse", "refs/tags/plain^{commit}"));
        assertEquals("commit", gitOutput("cat-file", "-t", "refs/tags/plain"));
        assertEquals(second.id(), gitOutput("rev-parse", "refs/tags/said^{commit}"));
        assertEquals("tag", gitOutput("cat-file", "-t", "refs/tags/said"));
        assertEquals("The second one", gitOutput("tag", "-l", "--format=%(contents:subject)", "said"));
    }

    @Test
    public void aCommitIsAppliedAgainElsewhereAndUndone() throws Exception {
        // Where the change of the second commit is not: the branch made from the first.
        git("checkout", "--quiet", "-b", "elsewhere", first.id());
        assertEquals("one\n", Files.readString(root.resolve("a.txt")));

        assertEquals(0, GitCommits.cherryPick(root, second).exitCode());
        assertEquals("one\ntwo\n", Files.readString(root.resolve("a.txt")));
        assertEquals("second", gitOutput("log", "-1", "--format=%s"));
        assertEquals("elsewhere", gitOutput("rev-parse", "--abbrev-ref", "HEAD"));

        assertEquals(0, GitCommits.revert(root, second).exitCode());
        assertEquals("one\n", Files.readString(root.resolve("a.txt")));
        assertEquals("Revert \"second\"", gitOutput("log", "-1", "--format=%s"));
    }

    @Test
    public void aMergeIsAppliedAndUndoneAsWhatItBroughtToItsBranch() throws Exception {
        // Undone on its own branch: the file the merged branch added goes.
        assertEquals(0, GitCommits.revert(root, merge).exitCode());
        assertFalse(Files.exists(root.resolve("side.txt")));
        assertEquals("one\ntwo\n", Files.readString(root.resolve("a.txt")));

        // And applied where that file is not.
        git("checkout", "--quiet", "-b", "elsewhere", first.id());
        assertEquals(0, GitCommits.cherryPick(root, merge).exitCode());
        assertEquals("side\n", Files.readString(root.resolve("side.txt")));
        assertEquals("one\n", Files.readString(root.resolve("a.txt")));
    }

    @Test
    public void aCommitIsWrittenAsAPatchThatAppliesElsewhere() throws Exception {
        GitClient.Result patch = GitCommits.patch(root, second);

        assertEquals(0, patch.exitCode());
        assertTrue(patch.output(), patch.output().startsWith("From " + second.id()));
        assertTrue(patch.output().contains("Subject: [PATCH] second"));
        assertTrue(patch.output().contains("+two"));
        // A commit that merges others has no changes of its own: refused, not the commits it merged.
        GitClient.Result ofMerge = GitCommits.patch(root, merge);
        assertNotEquals(0, ofMerge.exitCode());
        assertFalse(ofMerge.output(), ofMerge.output().contains("Subject:"));

        // The action says it is done on the FX thread, which must be there.
        JavaFxTestSupport.onFx(() -> { });
        Path file = temp.newFolder("out").toPath().resolve("second.patch");
        new GitCommitActions(root, () -> { }, () -> { }).export(second, file);
        for (int i = 0; i < 200 && !Files.exists(file); i++) {
            Thread.sleep(50);
        }
        assertEquals(patch.output(), Files.readString(file));
        git("checkout", "--quiet", "-b", "elsewhere", first.id());
        git("am", "--quiet", file.toString());
        assertEquals("one\ntwo\n", Files.readString(root.resolve("a.txt")));
    }

    @Test
    public void aCommitWithLettersThatAreNotAsciiIsExportedAndAppliedAsItIs() throws Exception {
        JavaFxTestSupport.onFx(() -> { });
        write("a.txt", "one\ntwo\ncaf\u00e9 \u65e5\u672c\n");
        git("add", "a.txt");
        git("commit", "--quiet", "-m", "R\u00e9sum\u00e9 \u65e5\u672c\u8a9e");
        Commit accented = GitLog.read(root, Criteria.of(List.of())).commits().get(0);
        Path file = temp.newFolder("accents").toPath().resolve("accented.patch");

        new GitCommitActions(root, () -> { }, () -> { }).export(accented, file);
        for (int i = 0; i < 200 && !Files.exists(file); i++) {
            Thread.sleep(50);
        }

        // The file as it was written: read back as UTF-8 it has the letters, in its text at least.
        String patch = Files.readString(file, StandardCharsets.UTF_8);
        assertTrue(patch, patch.contains("+caf\u00e9 \u65e5\u672c"));
        assertFalse(patch, patch.contains("\ufffd"));
        // And applied elsewhere, the commit is the one exported: its text and its message.
        git("checkout", "--quiet", "-b", "elsewhere", "HEAD~1");
        git("am", "--quiet", file.toString());
        assertEquals("one\ntwo\ncaf\u00e9 \u65e5\u672c\n", Files.readString(root.resolve("a.txt"), StandardCharsets.UTF_8));
        assertEquals("R\u00e9sum\u00e9 \u65e5\u672c\u8a9e", gitOutput("-c", "i18n.logOutputEncoding=UTF-8", "log", "-1", "--format=%s"));
    }

    @Test
    public void theActionsOfACommitAreThoseOfItsLinks() {
        GitCommitActions of = new GitCommitActions(root, () -> { }, () -> { });

        // Each asks before it does anything, and says so.
        assertEquals(List.of("Checkout " + second.shortId() + "...", "Tag Commit...", "Cherry Pick...",
                "Export Commit...", "Revert Commit..."), of.actions(second).stream().map(CommitAction::text).toList());
        // A commit that merges others has no patch of its own: that is not offered for it.
        assertEquals(List.of("Checkout " + merge.shortId() + "...", "Tag Commit...", "Cherry Pick...",
                "Revert Commit..."), of.actions(merge).stream().map(CommitAction::text).toList());
    }

    @Test
    public void aPatchIsWrittenInUtf8WhateverTheRepositoryWritesItsLogIn() throws Exception {
        git("config", "i18n.logOutputEncoding", "ISO-8859-1");
        write("a.txt", "one\ntwo\nthree\n");
        git("add", "a.txt");
        git("commit", "--quiet", "-m", "R\u00e9sum\u00e9 caf\u00e9");
        Commit accented = GitLog.read(root, GitHistory.Criteria.of(List.of()), 0).commits().get(0);

        GitClient.Result patch = GitCommits.patch(root, accented);

        assertEquals(0, patch.exitCode());
        // Told as UTF-8 in its headers, and read as such: not the bytes of another encoding.
        assertTrue(patch.output(), patch.output().contains("charset=UTF-8"));
        assertFalse(patch.output(), patch.output().contains("\ufffd"));
    }

    @Test
    public void onlyWhatChangedWhatIsCheckedOutHasTheViewSearchAgain() throws Exception {
        JavaFxTestSupport.onFx(() -> { });
        List<String> told = new CopyOnWriteArrayList<>();
        List<String> failures = new CopyOnWriteArrayList<>();
        GitCommitActions actions = new GitCommitActions(root, () -> told.add("files"), () -> told.add("history"),
                (title, said) -> failures.add(title));

        // A tag changes neither the files nor the commits shown: the view stays as the user has it.
        runOnceFree(actions, "Git.branch.tag.title", false, () -> GitCommits.tag(root, "v1", first, null));
        // A checkout that git refuses may have left files changed, and no other commit checked out.
        runOnceFree(actions, "Git.branch.checkout.title", true,
                () -> new GitClient.Result(1, "error: would be overwritten"));
        // One that is done changes both.
        runOnceFree(actions, "Git.branch.checkout.title", true, () -> GitCommits.checkout(root, first));
        for (int i = 0; i < 200 && !told.contains("history"); i++) {
            Thread.sleep(50);
        }
        JavaFxTestSupport.onFx(() -> { });

        assertEquals(List.of("files", "files", "history"), told);
        // Said once: by the one git refused.
        assertEquals(1, failures.size());
        assertEquals(first.id(), gitOutput("rev-parse", "refs/tags/v1^{commit}"));
        assertEquals(first.id(), gitOutput("rev-parse", "HEAD"));
    }

    @Test
    public void anActionThatCouldNotBeRunOrThatGitRefusesIsSaidAndItsFilesLookedAtAgain() throws Exception {
        JavaFxTestSupport.onFx(() -> { });
        List<String> failures = new CopyOnWriteArrayList<>();
        // The first only is said to change files; the last tells when all three were run.
        CountDownLatch done = new CountDownLatch(1);
        CountDownLatch files = new CountDownLatch(1);
        GitCommitActions actions = new GitCommitActions(root, files::countDown, () -> { },
                (title, said) -> failures.add(title + ": " + said));

        // One that throws, one git refuses with an address in what it says, and one that is fine.
        runOnceFree(actions, "Git.branch.tag.title", true, () -> {
            throw new IllegalStateException("could not be run");
        });
        runOnceFree(actions, "Git.commit.revert.title", false,
                () -> new GitClient.Result(1, " fatal: unable to access 'https://user:secret@example.invalid/a.git/' \n"));
        runOnceFree(actions, "Git.branch.tag.title", false, () -> {
            try {
                return GitCommits.tag(root, "v2", first, null);
            } finally {
                done.countDown();
            }
        });

        assertTrue("not run to the end", done.await(10, TimeUnit.SECONDS));
        assertTrue("the files were not looked at again", files.await(10, TimeUnit.SECONDS));
        JavaFxTestSupport.onFx(() -> { });
        assertEquals(List.of("Create Tag: could not be run",
                "Revert Commit: fatal: unable to access 'https://***@example.invalid/a.git/'"), failures);
        assertEquals(first.id(), gitOutput("rev-parse", "refs/tags/v2^{commit}"));
    }

    @Test
    public void aPatchThatCannotBeWrittenIsSaid() throws Exception {
        JavaFxTestSupport.onFx(() -> { });
        List<String> failures = new CopyOnWriteArrayList<>();
        GitCommitActions actions = new GitCommitActions(root, () -> { }, () -> { },
                (title, said) -> failures.add(title + ": " + said));

        // Into a folder there is none of; and of a merge, which git has no patch for.
        // One after the other: an export is an action as the others, and has the repository to itself.
        actions.export(second, temp.getRoot().toPath().resolve("no-such-folder/second.patch"));
        for (int i = 0; i < 200 && failures.size() < 1; i++) {
            Thread.sleep(50);
            JavaFxTestSupport.onFx(() -> { });
        }
        actions.export(merge, temp.newFolder("merged").toPath().resolve("merge.patch"));
        for (int i = 0; i < 200 && failures.size() < 2; i++) {
            Thread.sleep(50);
            JavaFxTestSupport.onFx(() -> { });
        }

        assertEquals(failures.toString(), 2, failures.size());
        assertTrue(failures.toString(), failures.stream().allMatch(said -> said.startsWith("Export Commit: ")
                && said.length() > "Export Commit: ".length()));
    }

    @Test
    public void anActionAskedForWhileAnotherRunsIsRefusedNotRunBehindIt() throws Exception {
        JavaFxTestSupport.onFx(() -> { });
        GitCommitActions actions = new GitCommitActions(root, () -> { }, () -> { });
        CountDownLatch held = new CountDownLatch(1);
        CountDownLatch begun = new CountDownLatch(1);
        List<String> ran = new CopyOnWriteArrayList<>();
        try {
            assertTrue(actions.run("Git.branch.tag.title", false, () -> {
                begun.countDown();
                try {
                    held.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException ex) {
                    throw new IllegalStateException(ex);
                }
                ran.add("first");
                return new GitClient.Result(0, "");
            }));
            assertTrue(begun.await(10, TimeUnit.SECONDS));
            // Still running: the next is not begun, and never is.
            assertFalse(actions.run("Git.branch.tag.title", false, () -> {
                ran.add("refused");
                return new GitClient.Result(0, "");
            }));
            // Nor from another History of the same repository: git takes one at a time there.
            assertFalse(new GitCommitActions(root, () -> { }, () -> { }).run("Git.branch.tag.title", false, () -> {
                ran.add("refused elsewhere");
                return new GitClient.Result(0, "");
            }));
            // In another repository, it is.
            CountDownLatch elsewhere = new CountDownLatch(1);
            assertTrue(new GitCommitActions(temp.newFolder("other").toPath(), () -> { }, () -> { })
                    .run("Git.branch.tag.title", false, () -> {
                        elsewhere.countDown();
                        return new GitClient.Result(0, "");
                    }));
        } finally {
            held.countDown();
        }
        // Back, another one is taken.
        runOnceFree(actions, "Git.branch.tag.title", false, () -> {
            ran.add("second");
            return new GitClient.Result(0, "");
        });
        for (int i = 0; i < 200 && ran.size() < 2; i++) {
            Thread.sleep(50);
        }
        assertEquals(List.of("first", "second"), ran);
    }

    @Test
    public void changesThatAreNotCommittedAreToldBeforeACheckout() throws Exception {
        assertFalse(GitCommits.hasChanges(root, () -> false));
        // A file git does not keep is no change of what it keeps.
        write("new.txt", "new\n");
        assertFalse(GitCommits.hasChanges(root, () -> false));
        write("a.txt", "one\ntwo\nthree\n");
        assertTrue(GitCommits.hasChanges(root, () -> false));
        // Staged, the same.
        git("add", "a.txt");
        assertTrue(GitCommits.hasChanges(root, () -> false));
        git("commit", "--quiet", "-m", "third");
        assertFalse(GitCommits.hasChanges(root, () -> false));
        // Where git cannot tell, there is nothing to warn of.
        assertFalse(GitCommits.hasChanges(temp.newFolder("plain").toPath().resolve("nowhere"), () -> false));
    }

    @Test
    public void aCherryPickOrARevertThatStopsHalfWayIsToldAndGivenUpOrGoneOnWith() throws Exception {
        assertEquals(null, GitCommits.unfinished(root));
        Commit clash = clash();

        // Applied where the same line was written otherwise: stopped, and told so.
        assertNotEquals(0, GitCommits.cherryPick(root, clash).exitCode());
        assertEquals(GitCommits.Unfinished.CHERRY_PICK, GitCommits.unfinished(root));
        // Not gone on with while the file is still in conflict.
        assertNotEquals(0, GitCommits.proceed(root, GitCommits.Unfinished.CHERRY_PICK).exitCode());
        assertEquals(GitCommits.Unfinished.CHERRY_PICK, GitCommits.unfinished(root));
        // Given up: as it was before.
        assertEquals(0, GitCommits.abort(root, GitCommits.Unfinished.CHERRY_PICK).exitCode());
        assertEquals(null, GitCommits.unfinished(root));
        assertEquals("one\ntwo\n", Files.readString(root.resolve("a.txt")));
        assertFalse(GitCommits.hasChanges(root, () -> false));

        // Again, and solved this time: gone on with, it is committed with the message it had.
        String before = gitOutput("rev-parse", "HEAD");
        assertNotEquals(0, GitCommits.cherryPick(root, clash).exitCode());
        write("a.txt", "one\ntwo\nother\n");
        git("add", "a.txt");
        assertEquals(0, GitCommits.proceed(root, GitCommits.Unfinished.CHERRY_PICK).exitCode());
        assertEquals(null, GitCommits.unfinished(root));
        assertEquals(before, gitOutput("rev-parse", "HEAD~1"));
        assertEquals("clash", gitOutput("log", "-1", "--format=%s"));

        // A revert of what was written over since: stopped the same way, and given up.
        write("a.txt", "one\nTWO\nother\n");
        git("commit", "--quiet", "-am", "shout");
        assertNotEquals(0, GitCommits.revert(root, second).exitCode());
        assertEquals(GitCommits.Unfinished.REVERT, GitCommits.unfinished(root));
        assertEquals(0, GitCommits.abort(root, GitCommits.Unfinished.REVERT).exitCode());
        assertEquals(null, GitCommits.unfinished(root));
        assertEquals("one\nTWO\nother\n", Files.readString(root.resolve("a.txt")));
    }

    @Test
    public void whatStopsHalfWayIsAskedToBeGivenUpAndElseSaidWithWhatCanBeDone() throws Exception {
        JavaFxTestSupport.onFx(() -> { });
        Commit clash = clash();
        List<String> failures = new CopyOnWriteArrayList<>();
        List<String> asked = new CopyOnWriteArrayList<>();
        List<String> told = new CopyOnWriteArrayList<>();
        boolean[] agree = {true};
        GitCommitActions actions = new GitCommitActions(root, () -> { }, () -> told.add("history"),
                (title, said) -> failures.add(title), (title, question) -> {
                    asked.add(question);
                    return agree[0];
                });
        actions.setOnUnfinished(unfinished -> told.add(String.valueOf(unfinished)));

        // Agreed to give it up: aborted at once, and nothing is left unfinished.
        runOnceFree(actions, "Git.commit.cherryPick.title", true, () -> GitCommits.cherryPick(root, clash));
        awaitTold(told, List.of("null", "null"));
        assertEquals(1, asked.size());
        assertTrue(asked.get(0), asked.get(0).contains("The cherry-pick stopped half way"));
        // In git's words too.
        assertTrue(asked.get(0), asked.get(0).toLowerCase().contains("conflict"));
        assertEquals(null, GitCommits.unfinished(root));
        assertEquals("one\ntwo\n", Files.readString(root.resolve("a.txt")));
        // The question said it: not said again as a failure. And the history is as it was.
        assertEquals(List.of(), failures);
        assertFalse(told.contains("history"));

        // Not agreed: left as it stopped, and told to who listens, with what goes on or gives up.
        told.clear();
        agree[0] = false;
        runOnceFree(actions, "Git.commit.cherryPick.title", true, () -> GitCommits.cherryPick(root, clash));
        awaitTold(told, List.of("CHERRY_PICK"));
        assertEquals(GitCommits.Unfinished.CHERRY_PICK, GitCommits.unfinished(root));
        assertEquals(List.of(), failures);
        assertEquals("A cherry-pick is not finished. Solve the conflicts and add the files, then continue; or abort it.",
                GitCommitActions.notice(GitCommits.Unfinished.CHERRY_PICK));
        List<CommitAction> offered = actions.actions(GitCommits.Unfinished.CHERRY_PICK);
        assertEquals(List.of("Continue", "Abort"), offered.stream().map(CommitAction::text).toList());

        // Abort is asked first, with what it loses: not agreed to, nothing is given up.
        int before = asked.size();
        JavaFxTestSupport.onFx(() -> offered.get(1).action().run());
        JavaFxTestSupport.onFx(() -> { });
        assertEquals(before + 1, asked.size());
        assertTrue(asked.get(before), asked.get(before).startsWith("Abort the cherry-pick?")
                && asked.get(before).contains("what was solved of its conflicts since then is lost"));
        assertEquals(GitCommits.Unfinished.CHERRY_PICK, GitCommits.unfinished(root));
        asked.remove(before);

        // Continue while the conflict is there: git refuses, said as a failure, and it is still unfinished.
        told.clear();
        JavaFxTestSupport.onFx(() -> offered.get(0).action().run());
        awaitTold(told, List.of("CHERRY_PICK"));
        assertEquals(List.of("Continue"), failures);
        assertEquals(2, asked.size());

        // Solved, and continued: committed, the view searches again, and nothing is unfinished.
        write("a.txt", "one\ntwo\nother\n");
        git("add", "a.txt");
        told.clear();
        JavaFxTestSupport.onFx(() -> offered.get(0).action().run());
        awaitTold(told, List.of("history", "null"));
        assertEquals("clash", gitOutput("log", "-1", "--format=%s"));

        // And asked as the view opens, it is told what there is.
        told.clear();
        actions.refreshUnfinished();
        awaitTold(told, List.of("null"));
        // Closed, it tells nothing more.
        actions.dispose();
        actions.refreshUnfinished();
        JavaFxTestSupport.onFx(() -> { });
        assertEquals(List.of("null"), told);
    }

    @Test
    public void theAbortOfTheNoticeIsAskedAndThenGivesItUp() throws Exception {
        JavaFxTestSupport.onFx(() -> { });
        Commit clash = clash();
        List<String> told = new CopyOnWriteArrayList<>();
        List<String> asked = new CopyOnWriteArrayList<>();
        boolean[] agree = {false};
        GitCommitActions actions = new GitCommitActions(root, () -> { }, () -> told.add("history"),
                (title, said) -> told.add("failed " + title), (title, question) -> {
                    asked.add(question);
                    return agree[0];
                });
        actions.setOnUnfinished(unfinished -> told.add(String.valueOf(unfinished)));
        runOnceFree(actions, "Git.commit.cherryPick.title", true, () -> GitCommits.cherryPick(root, clash));
        awaitTold(told, List.of("CHERRY_PICK"));
        // Solved meanwhile, as one who means to go on with it.
        write("a.txt", "one\ntwo\nother\n");
        git("add", "a.txt");

        told.clear();
        agree[0] = true;
        JavaFxTestSupport.onFx(() -> actions.actions(GitCommits.Unfinished.CHERRY_PICK).get(1).action().run());
        awaitTold(told, List.of("null"));
        assertEquals(2, asked.size());
        assertEquals(null, GitCommits.unfinished(root));
        assertEquals("one\ntwo\n", Files.readString(root.resolve("a.txt")));
    }

    @Test
    public void anActionThatEndsAfterItsViewIsClosedSaysAndAsksNothing() throws Exception {
        JavaFxTestSupport.onFx(() -> { });
        Commit clash = clash();
        List<String> told = new CopyOnWriteArrayList<>();
        CountDownLatch files = new CountDownLatch(1);
        CountDownLatch held = new CountDownLatch(1);
        GitCommitActions actions = new GitCommitActions(root, () -> {
            told.add("files");
            files.countDown();
        }, () -> told.add("history"), (title, said) -> told.add("failed"), (title, question) -> {
            told.add("asked");
            return true;
        });
        actions.setOnUnfinished(unfinished -> told.add("unfinished " + unfinished));

        // One that stops at a conflict, still running when the tab is closed.
        assertTrue(actions.run("Git.commit.cherryPick.title", true, () -> {
            try {
                held.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException ex) {
                throw new IllegalStateException(ex);
            }
            return GitCommits.cherryPick(root, clash);
        }));
        actions.dispose();
        held.countDown();
        assertTrue(files.await(10, TimeUnit.SECONDS));
        JavaFxTestSupport.onFx(() -> { });

        // The files were changed, and who marks them is told; nothing is asked or said, nor a view told.
        assertEquals(List.of("files"), told);
        // And the repository is free for the next action.
        runOnceFree(new GitCommitActions(root, () -> { }, () -> { }), "Git.commit.unfinished.abort", true,
                () -> GitCommits.abort(root, GitCommits.Unfinished.CHERRY_PICK));
    }

    @Test
    public void aCheckoutDoesNotWriteOverAFileGitIsToldToIgnore() throws Exception {
        // A commit that keeps a file where, on main, there is one git is told to ignore.
        git("checkout", "--quiet", "-b", "kept", first.id());
        write("made.txt", "as the commit has it\n");
        git("add", "made.txt");
        git("commit", "--quiet", "-m", "keep made.txt");
        Commit keeps = GitLog.read(root, Criteria.of(List.of())).commits().get(0);
        git("checkout", "--quiet", "main");
        // Told in the repository itself, not in a file of it: whatever the machine ignores besides.
        Files.createDirectories(root.resolve(".git/info"));
        Files.writeString(root.resolve(".git/info/exclude"), "made.txt\n");
        write("made.txt", "made here, and not kept anywhere\n");
        assertEquals("", gitOutput("status", "--porcelain"));
        assertFalse(GitCommits.hasChanges(root, () -> false));
        String before = gitOutput("rev-parse", "HEAD");

        // On no branch, and as a new one: refused both ways, with the file as it was.
        GitClient.Result detached = GitCommits.checkout(root, keeps);
        assertNotEquals(detached.output(), 0, detached.exitCode());
        GitClient.Result branched = GitCommits.branch(root, "over", keeps, true);
        assertNotEquals(branched.output(), 0, branched.exitCode());
        assertEquals("made here, and not kept anywhere\n", Files.readString(root.resolve("made.txt")));
        assertEquals(before, gitOutput("rev-parse", "HEAD"));
        // And git says which file it is about.
        assertTrue(detached.output(), detached.output().contains("made.txt"));

        // With the file out of the way, the same checkout is done.
        Files.delete(root.resolve("made.txt"));
        assertEquals(0, GitCommits.checkout(root, keeps).exitCode());
        assertEquals("as the commit has it\n", Files.readString(root.resolve("made.txt")));
    }

    @Test
    public void whileItIsAskedWhetherToGiveUpWhatStoppedTheRepositoryIsKeptForTheAbort() throws Exception {
        JavaFxTestSupport.onFx(() -> { });
        MockServices.setServices(Said.class);
        Said.TEXTS.clear();
        Commit clash = clash();
        List<String> told = new CopyOnWriteArrayList<>();
        List<String> ran = new CopyOnWriteArrayList<>();
        GitCommitActions other = new GitCommitActions(root, () -> { }, () -> { });
        GitCommitActions actions = new GitCommitActions(root, () -> { }, () -> { }, (title, said) -> told.add("failed"),
                (title, question) -> {
                    // While the user decides, another History of the repository is refused: the
                    // abort that is agreed to is not, then. And told that it is a dialog it waits for.
                    assertFalse(other.run("Git.branch.tag.title", false, () -> {
                        ran.add("meanwhile");
                        return new GitClient.Result(0, "");
                    }));
                    return true;
                });
        actions.setOnUnfinished(unfinished -> told.add(String.valueOf(unfinished)));
        try {
            runOnceFree(actions, "Git.commit.cherryPick.title", true, () -> GitCommits.cherryPick(root, clash));
            // Once by the cherry-pick, which passed it on to the abort, and once by that.
            awaitTold(told, List.of("null", "null"));
            assertEquals(null, GitCommits.unfinished(root));
            assertEquals("one\ntwo\n", Files.readString(root.resolve("a.txt")));
            assertEquals(List.of(), ran);
            assertEquals(List.of("Another Git action is waiting for an answer in this repository:"
                    + " finish its dialog first"), List.copyOf(Said.TEXTS));
            // And given back by the abort.
            runOnceFree(other, "Git.branch.tag.title", false, () -> new GitClient.Result(0, ""));
        } finally {
            MockServices.setServices();
        }
    }

    @Test
    public void anActionThatEndsInAnErrorGivesTheRepositoryBack() throws Exception {
        JavaFxTestSupport.onFx(() -> { });
        List<String> told = new CopyOnWriteArrayList<>();
        GitCommitActions actions = new GitCommitActions(root, () -> told.add("files"), () -> { },
                (title, said) -> told.add("failed"));

        // Not an exception, which is said as a failure: what is not caught as one anywhere.
        assertTrue(actions.run("Git.branch.tag.title", false, () -> {
            throw new StackOverflowError("as deep as it goes");
        }));

        // Nothing follows it on the FX thread to give the repository back: it is, all the same.
        CountDownLatch after = new CountDownLatch(1);
        runOnceFree(actions, "Git.branch.tag.title", false, () -> {
            after.countDown();
            return new GitClient.Result(0, "");
        });
        assertTrue(after.await(10, TimeUnit.SECONDS));
        JavaFxTestSupport.onFx(() -> { });
        assertEquals(List.of(), told);
    }

    @Test
    public void theFileOfAPatchIsChosenBeforeTheRepositoryIsTakenAndCheckedAgainAfter() throws Exception {
        JavaFxTestSupport.onFx(() -> { });
        MockServices.setServices(Said.class);
        Said.TEXTS.clear();
        Path file = temp.newFolder("chosen").toPath().resolve("second.patch");
        GitCommitActions other = new GitCommitActions(root, () -> { }, () -> { });
        GitCommitActions actions = new GitCommitActions(root, () -> { }, () -> { });
        CountDownLatch held = new CountDownLatch(1);
        List<String> ran = new CopyOnWriteArrayList<>();
        try {
            // While the file is chosen nothing has the repository: another History is not refused.
            actions.setChooser(commit -> {
                assertTrue(other.run("Git.branch.tag.title", false, () -> {
                    ran.add("meanwhile");
                    try {
                        held.await(10, TimeUnit.SECONDS);
                    } catch (InterruptedException ex) {
                        throw new IllegalStateException(ex);
                    }
                    return new GitClient.Result(0, "");
                }));
                return file;
            });
            JavaFxTestSupport.onFx(() -> actions.export(second));
            // Checked again once it is chosen: that other one has it now, and the patch is not written.
            assertEquals(List.of("Another Git action is still running in this repository"), List.copyOf(Said.TEXTS));
            // Nor is the file asked for at all while another action has the repository.
            actions.setChooser(commit -> {
                throw new AssertionError("asked for a file while the repository is taken");
            });
            JavaFxTestSupport.onFx(() -> actions.export(second));
            assertEquals(2, Said.TEXTS.size());
            held.countDown();

            // Free again, it is written to the file chosen.
            actions.setChooser(commit -> file);
            for (int i = 0; i < 400 && !Files.exists(file); i++) {
                JavaFxTestSupport.onFx(() -> actions.export(second));
                Thread.sleep(25);
            }
            assertTrue(Files.readString(file).contains("Subject: [PATCH] second"));
            assertEquals(List.of("meanwhile"), ran);
        } finally {
            held.countDown();
            MockServices.setServices();
        }
    }

    @Test
    public void anExportAskedForWhileACheckoutIsBeingPreparedIsRefused() throws Exception {
        JavaFxTestSupport.onFx(() -> { });
        MockServices.setServices(Said.class);
        Said.TEXTS.clear();
        Path file = temp.newFolder("refused").toPath().resolve("second.patch");
        GitCommitActions actions = new GitCommitActions(root, () -> { }, () -> { });
        // What runs git for the actions is one thread: held by another repository, the working
        // tree of this one is not read yet, and its checkout waits, with the repository taken.
        CountDownLatch held = new CountDownLatch(1);
        CountDownLatch begun = new CountDownLatch(1);
        try {
            assertTrue(new GitCommitActions(temp.newFolder("elsewhere").toPath(), () -> { }, () -> { })
                    .run("Git.branch.tag.title", false, () -> {
                        begun.countDown();
                        try {
                            held.await(10, TimeUnit.SECONDS);
                        } catch (InterruptedException ex) {
                            throw new IllegalStateException(ex);
                        }
                        return new GitClient.Result(0, "");
                    }));
            assertTrue(begun.await(10, TimeUnit.SECONDS));
            JavaFxTestSupport.onFx(() -> actions.checkout(second));

            // From its own History, and from another of the repository.
            JavaFxTestSupport.onFx(() -> actions.export(second, file));
            JavaFxTestSupport.onFx(() -> new GitCommitActions(root, () -> { }, () -> { }).export(second, file));
            assertEquals(List.of("Another Git action is still running in this repository",
                    "Another Git action is still running in this repository"), List.copyOf(Said.TEXTS));

            // Closed with its view before its dialog: nothing is asked, and the repository is given back.
            actions.dispose();
        } finally {
            held.countDown();
            MockServices.setServices();
        }
        runOnceFree(new GitCommitActions(root, () -> { }, () -> { }), "Git.branch.tag.title", false,
                () -> new GitClient.Result(0, ""));
        assertFalse(Files.exists(file));
    }

    /** The status line, as a list of what it was told. */
    public static final class Said implements StatusMessageService {
        static final List<String> TEXTS = new CopyOnWriteArrayList<>();

        @Override
        public void setMessage(String message) {
            TEXTS.add(message);
        }

        @Override
        public String getMessage() {
            return TEXTS.isEmpty() ? "" : TEXTS.get(TEXTS.size() - 1);
        }

        @Override
        public void addListener(Consumer<String> listener) {
        }

        @Override
        public void removeListener(Consumer<String> listener) {
        }
    }

    @Test
    public void aPatchStillToBeWrittenWhenTheViewClosesIsGivenUp() throws Exception {
        JavaFxTestSupport.onFx(() -> { });
        List<String> failures = new CopyOnWriteArrayList<>();
        GitCommitActions actions = new GitCommitActions(root, () -> { }, () -> { },
                (title, said) -> failures.add(title + ": " + said));
        Path file = temp.newFolder("late").toPath().resolve("second.patch");

        actions.dispose();
        actions.export(second, file);
        // What comes after it is run once the repository is given back: the patch was not
        // written before it, and the export that was given up does not keep the repository.
        CountDownLatch after = new CountDownLatch(1);
        runOnceFree(new GitCommitActions(root, () -> { }, () -> { }), "Git.branch.tag.title", false, () -> {
            after.countDown();
            return new GitClient.Result(0, "");
        });
        assertTrue(after.await(10, TimeUnit.SECONDS));
        JavaFxTestSupport.onFx(() -> { });

        assertFalse(Files.exists(file));
        assertEquals(List.of(), failures);
    }

    @Test
    public void anExportGivenUpWhileItsPatchIsReadWritesNoFileAndSaysNothing() throws Exception {
        JavaFxTestSupport.onFx(() -> { });
        MockServices.setServices(Said.class);
        Said.TEXTS.clear();
        List<String> failures = new CopyOnWriteArrayList<>();
        GitCommitActions actions = new GitCommitActions(root, () -> { }, () -> { },
                (title, said) -> failures.add(title + ": " + said));
        Path file = temp.newFolder("half").toPath().resolve("second.patch");
        CountDownLatch reading = new CountDownLatch(1);
        List<String> ended = new CopyOnWriteArrayList<>();
        try {
            // As git that is still writing the patch: ended when told that it is no longer wanted.
            actions.setPatches((in, commit, cancelled) -> {
                reading.countDown();
                for (int i = 0; i < 400 && !cancelled.getAsBoolean(); i++) {
                    sleep(25);
                }
                ended.add(cancelled.getAsBoolean() ? "given up" : "never told");
                throw new CancellationException();
            });
            actions.export(second, file);
            assertTrue(reading.await(10, TimeUnit.SECONDS));
            // The History is closed with the patch half read.
            actions.dispose();

            // The repository is given back, to an action of another History of it.
            runsOnceFree();
            assertEquals(List.of("given up"), ended);
            assertFalse(Files.exists(file));
            // Nothing is said of it: not as failed, and not as exported.
            assertEquals(List.of(), failures);
            assertEquals(List.of(), saidOfTheExport());
        } finally {
            MockServices.setServices();
        }
    }

    @Test
    public void anExportGivenUpOnceItsPatchIsReadWritesNoFileEither() throws Exception {
        JavaFxTestSupport.onFx(() -> { });
        MockServices.setServices(Said.class);
        Said.TEXTS.clear();
        List<String> failures = new CopyOnWriteArrayList<>();
        GitCommitActions actions = new GitCommitActions(root, () -> { }, () -> { },
                (title, said) -> failures.add(title + ": " + said));
        Path file = temp.newFolder("read").toPath().resolve("second.patch");
        try {
            // Closed as git ends, with the patch whole: between the two halves of the export.
            actions.setPatches((in, commit, cancelled) -> {
                GitClient.Result patch = GitCommits.patch(in, commit, cancelled);
                actions.dispose();
                return patch;
            });
            actions.export(second, file);

            runsOnceFree();
            assertFalse(Files.exists(file));
            assertEquals(List.of(), failures);
            assertEquals(List.of(), saidOfTheExport());
        } finally {
            MockServices.setServices();
        }
    }

    @Test
    public void anExportWhoseHistoryClosesAsItsFileIsWrittenLeavesTheFileWholeAndSaysNothing() throws Exception {
        JavaFxTestSupport.onFx(() -> { });
        MockServices.setServices(Said.class);
        Said.TEXTS.clear();
        List<String> failures = new CopyOnWriteArrayList<>();
        GitCommitActions actions = new GitCommitActions(root, () -> { }, () -> { },
                (title, said) -> failures.add(title + ": " + said));
        Path file = temp.newFolder("written").toPath().resolve("second.patch");
        CountDownLatch busy = new CountDownLatch(1);
        CountDownLatch let = new CountDownLatch(1);
        try {
            // The FX thread is kept busy, so that what the export says in the end waits: the
            // History is closed after the file is written and before that.
            javafx.application.Platform.runLater(() -> {
                busy.countDown();
                try {
                    let.await(20, TimeUnit.SECONDS);
                } catch (InterruptedException ex) {
                    throw new IllegalStateException(ex);
                }
            });
            assertTrue(busy.await(10, TimeUnit.SECONDS));
            actions.export(second, file);
            for (int i = 0; i < 400 && !(Files.exists(file) && Files.size(file) > 0); i++) {
                Thread.sleep(25);
            }
            String written = Files.readString(file);
            actions.dispose();
            let.countDown();

            runsOnceFree();
            // Not taken back, and not half of it: the file was asked for, and is as git wrote it.
            assertEquals(written, Files.readString(file));
            assertTrue(written, written.contains("Subject: [PATCH] second") && written.contains("diff --git"));
            assertEquals(GitCommits.patch(root, second).output(), written);
            // To a History that is no longer there, nothing is said.
            assertEquals(List.of(), failures);
            assertEquals(List.of(), saidOfTheExport());
        } finally {
            let.countDown();
            MockServices.setServices();
        }
    }

    @Test
    public void anExportEndedFromOutsideIsSaidAsNotWrittenAndGivesTheRepositoryBack() throws Exception {
        JavaFxTestSupport.onFx(() -> { });
        MockServices.setServices(Said.class);
        Said.TEXTS.clear();
        List<String> failures = new CopyOnWriteArrayList<>();
        GitCommitActions actions = new GitCommitActions(root, () -> { }, () -> { },
                (title, said) -> failures.add(title + ": " + said));
        Path file = temp.newFolder("ended").toPath().resolve("second.patch");
        try {
            // Not given up by the History, which is still open: ended from outside.
            actions.setPatches((in, commit, cancelled) -> {
                throw new CancellationException();
            });
            actions.export(second, file);
            for (int i = 0; i < 400 && failures.isEmpty(); i++) {
                Thread.sleep(25);
                JavaFxTestSupport.onFx(() -> { });
            }

            assertEquals(List.of("Export Commit: The patch was not written: reading the commit was interrupted"),
                    failures);
            assertFalse(Files.exists(file));
            // Not told as exported; and asked for again, it is written.
            assertEquals(List.of(), saidOfTheExport());
            actions.setPatches(GitCommits::patch);
            for (int i = 0; i < 400 && !Files.exists(file); i++) {
                JavaFxTestSupport.onFx(() -> actions.export(second, file));
                Thread.sleep(25);
            }
            assertTrue(Files.readString(file).contains("Subject: [PATCH] second"));
        } finally {
            MockServices.setServices();
        }
    }

    /** Waits for the repository to be given back: an action of another History of it is run then. */
    private void runsOnceFree() throws Exception {
        CountDownLatch after = new CountDownLatch(1);
        runOnceFree(new GitCommitActions(root, () -> { }, () -> { }), "Git.branch.tag.title", false, () -> {
            after.countDown();
            return new GitClient.Result(0, "");
        });
        assertTrue(after.await(10, TimeUnit.SECONDS));
        // And what the export had to say on the FX thread, if anything, is said by now.
        JavaFxTestSupport.onFx(() -> { });
    }

    /** What was said, but for the action that waited for the repository being told that it is taken. */
    private static List<String> saidOfTheExport() {
        return Said.TEXTS.stream().filter(said -> !said.equals("Another Git action is still running in this repository"))
                .toList();
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException ex) {
            throw new IllegalStateException(ex);
        }
    }

    /** A commit, on a branch of its own, that writes the second line of {@code a.txt} otherwise than main has it. */
    private Commit clash() throws Exception {
        git("checkout", "--quiet", "-b", "clash", first.id());
        write("a.txt", "one\nother\n");
        git("commit", "--quiet", "-am", "clash");
        Commit clash = GitLog.read(root, Criteria.of(List.of())).commits().get(0);
        assertEquals("clash", clash.summary());
        git("checkout", "--quiet", "main");
        return clash;
    }

    /** Runs {@code command} as an action once the one before it is back: one at a time is taken. */
    private static void runOnceFree(GitCommitActions actions, String titleKey, boolean changesFiles,
            java.util.function.Supplier<GitClient.Result> command) throws Exception {
        for (int i = 0; i < 400; i++) {
            if (actions.run(titleKey, changesFiles, command)) {
                return;
            }
            Thread.sleep(25);
            JavaFxTestSupport.onFx(() -> { });
        }
        throw new AssertionError("never free for " + titleKey);
    }

    private static void awaitTold(List<String> told, List<String> expected) throws Exception {
        for (int i = 0; i < 400 && told.size() < expected.size(); i++) {
            Thread.sleep(25);
        }
        JavaFxTestSupport.onFx(() -> { });
        assertEquals(expected, List.copyOf(told));
    }

    private void write(String name, String content) throws IOException {
        Files.writeString(root.resolve(name), content, StandardCharsets.UTF_8);
    }

    private void git(String... args) throws Exception {
        GitClient.Result result = run(args);
        assertEquals(String.join(" ", args) + "\n" + result.output(), 0, result.exitCode());
    }

    private boolean gitFails(String... args) throws Exception {
        return run(args).exitCode() != 0;
    }

    private String gitOutput(String... args) throws Exception {
        return run(args).output().strip();
    }

    private GitClient.Result run(String... args) throws Exception {
        List<String> command = new ArrayList<>(List.of("git", "-C", root.toString()));
        command.addAll(List.of(args));
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        return new GitClient.Result(process.waitFor(), output);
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
