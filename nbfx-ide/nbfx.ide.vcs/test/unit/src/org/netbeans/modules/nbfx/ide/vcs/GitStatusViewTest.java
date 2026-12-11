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
import java.util.function.BooleanSupplier;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Label;
import javafx.scene.control.TreeItem;
import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.netbeans.api.nbfx.project.OpenProject;
import org.netbeans.api.nbfx.project.ProjectRegistry;
import org.netbeans.junit.MockServices;
import org.netbeans.modules.nbfx.test.fx.JavaFxTestSupport;
import org.openide.util.Lookup;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

/**
 * The Git view over real repositories: what it shows of the folder it is opened for, that it moves to
 * another one without the rows of the last, and that it offers no commit over a conflict. Skipped
 * where git is not installed.
 */
public class GitStatusViewTest {

    @Rule
    public final TemporaryFolder temp = new TemporaryFolder();

    private Path first;
    private Path second;

    @Before
    public void createRepositories() throws Exception {
        Assume.assumeTrue("git is not installed", gitAvailable());
        first = repository("first");
        second = repository("second");
    }

    @After
    public void hideWindows() throws Exception {
        // Let go of, or the list of the open projects, which outlives a test, keeps them all.
        JavaFxTestSupport.onFx(() -> {
            views.forEach(GitStatusView::dispose);
            views.clear();
        });
        java.util.prefs.Preferences preferences = org.openide.util.NbPreferences.forModule(GitStatusView.class);
        preferences.remove("status.project");
        preferences.remove("status.folder.name");
        JavaFxTestSupport.hideWindows();
        MockServices.setServices();
        OpenProjectsStub.reset();
    }

    @Test
    public void followsTheOpenProjectsAndLeavesAFolderOfNoProject() throws Exception {
        MockServices.setServices(OpenProjectsStub.class);
        OpenProjectsStub.reset();
        // Two projects of one repository, and one of another.
        Path a = Files.createDirectories(first.resolve("a"));
        Path b = Files.createDirectories(first.resolve("b"));
        write(a, "x.txt", "new\n");
        write(b, "y.txt", "new\n");
        write(second, "new.txt", "new\n");
        GitStatusView view = view();
        assertEquals("Git", title(view));

        OpenProject ofA = JavaFxTestSupport.onFx(() -> OpenProjectsStub.open(a));
        OpenProject ofB = JavaFxTestSupport.onFx(() -> OpenProjectsStub.open(b));
        JavaFxTestSupport.onFx(() -> view.show(ofA));
        await(() -> rows(view).equals(List.of("x.txt")));
        assertTrue(title(view), title(view).startsWith("Git - a [first] - "));

        // Its project closed, the view moves to the one selected: the other of the same repository.
        JavaFxTestSupport.onFx(() -> registry().close(ofA));
        await(() -> rows(view).equals(List.of("y.txt")));
        assertTrue(title(view), title(view).startsWith("Git - b [first] - "));

        // Another project opened and selected does not move the view; closing the one shown does.
        JavaFxTestSupport.onFx(() -> OpenProjectsStub.open(second));
        JavaFxTestSupport.onFx(view::reload);
        await(() -> rows(view).equals(List.of("y.txt")));
        JavaFxTestSupport.onFx(() -> registry().close(ofB));
        await(() -> rows(view).equals(List.of("new.txt")));
        assertTrue(title(view), title(view).startsWith("Git - second [second] - "));

        // All closed: nothing to show, and a title without a project.
        JavaFxTestSupport.onFx(() -> registry().closeAll());
        await(() -> rows(view).isEmpty() && "Git".equals(view.titleProperty().get()));
        assertEquals("No project selected", placeholder(view));
        assertTrue(commit(view).isDisabled());

        // A folder shown that is no project - a repository above the projects - stays when they close.
        JavaFxTestSupport.onFx(() -> view.show(first, null));
        await(() -> rows(view).equals(List.of("a/x.txt", "b/y.txt")) || rows(view).equals(List.of("x.txt", "y.txt")));
        JavaFxTestSupport.onFx(() -> OpenProjectsStub.open(second));
        JavaFxTestSupport.onFx(() -> registry().closeAll());
        JavaFxTestSupport.onFx(() -> { });
        assertTrue(title(view), title(view).startsWith("Git - first [first] - "));
    }

    @Test
    public void showsTheProjectOfTheLastSessionOnceItIsOpenAgainWhicheverProjectOpensFirst() throws Exception {
        MockServices.setServices(OpenProjectsStub.class);
        OpenProjectsStub.reset();
        Path a = Files.createDirectories(first.resolve("a"));
        Path b = Files.createDirectories(first.resolve("b"));
        write(a, "x.txt", "new\n");
        write(b, "y.txt", "new\n");
        // The last session ended with b shown; this one opens a first.
        java.util.prefs.Preferences preferences = org.openide.util.NbPreferences.forModule(GitStatusView.class);
        preferences.put("status.project", b.toString());
        GitStatusView view = view();
        assertEquals("Git", title(view));

        // Meanwhile a, opened and then selected - which the view without a project takes, as it
        // takes what is selected on screen - stands in, without taking b's place as the one to come back to.
        JavaFxTestSupport.onFx(() -> OpenProjectsStub.open(a));
        JavaFxTestSupport.onFx(view::reload);
        await(() -> rows(view).equals(List.of("x.txt")));
        assertEquals(b.toString(), preferences.get("status.project", null));

        // Open again, b is shown, and a further project opened and selected does not move the view.
        JavaFxTestSupport.onFx(() -> OpenProjectsStub.open(b));
        await(() -> rows(view).equals(List.of("y.txt")));
        JavaFxTestSupport.onFx(() -> OpenProjectsStub.open(second));
        JavaFxTestSupport.onFx(view::reload);
        await(() -> rows(view).equals(List.of("y.txt")));
        assertEquals(b.toString(), preferences.get("status.project", null));
    }

    @Test
    public void theProjectOfTheLastSessionIsTheOneAtThatPlaceHoweverItsFolderWasReached() throws Exception {
        MockServices.setServices(OpenProjectsStub.class);
        OpenProjectsStub.reset();
        Path a = Files.createDirectories(first.resolve("a"));
        Path b = Files.createDirectories(first.resolve("b"));
        write(a, "x.txt", "new\n");
        write(b, "y.txt", "new\n");
        Path link = temp.getRoot().toPath().resolve("link-to-b");
        try {
            Files.createSymbolicLink(link, b);
        } catch (IOException | UnsupportedOperationException ex) {
            Assume.assumeNoException("no links to make here", ex);
        }
        // Kept by where the disk has it; opened in this session through a link to it.
        java.util.prefs.Preferences preferences = org.openide.util.NbPreferences.forModule(GitStatusView.class);
        preferences.put("status.project", b.toRealPath().toString());
        GitStatusView view = view();

        JavaFxTestSupport.onFx(() -> OpenProjectsStub.open(a));
        JavaFxTestSupport.onFx(view::reload);
        await(() -> rows(view).equals(List.of("x.txt")));
        OpenProject linked = JavaFxTestSupport.onFx(() -> OpenProjectsStub.open(link));
        assertNotEquals("the project is known by the path of the link", b.toRealPath().toString(), linked.getPath());

        // The same place: it is the one to come back to, and a no longer stands in.
        await(() -> rows(view).equals(List.of("y.txt")));
        assertTrue(title(view), title(view).startsWith("Git - link-to-b [first] - "));
        JavaFxTestSupport.onFx(() -> OpenProjectsStub.open(second));
        JavaFxTestSupport.onFx(view::reload);
        await(() -> rows(view).equals(List.of("y.txt")));
    }

    @Test
    public void aFolderOfNoProjectShownInTheLastSessionIsShownAgainAndWaitsForNoProject() throws Exception {
        MockServices.setServices(OpenProjectsStub.class);
        OpenProjectsStub.reset();
        Path a = Files.createDirectories(first.resolve("a"));
        write(a, "x.txt", "new\n");
        write(second, "new.txt", "new\n");
        java.util.prefs.Preferences preferences = org.openide.util.NbPreferences.forModule(GitStatusView.class);

        // Shown in one session: kept with what its tab calls it, which a project is not.
        GitStatusView before = view();
        JavaFxTestSupport.onFx(() -> before.show(first, "The repository"));
        assertEquals(first.toString(), preferences.get("status.project", null));
        assertEquals("The repository", preferences.get("status.folder.name", null));
        JavaFxTestSupport.onFx(before::dispose);

        // The next one, with a project open and selected already: the folder, not the project.
        JavaFxTestSupport.onFx(() -> OpenProjectsStub.open(a));
        GitStatusView view = view();
        await(() -> view.titleProperty().get().startsWith("Git - The repository [first] - "));
        // And no project opened later takes its place, nor is it forgotten.
        JavaFxTestSupport.onFx(() -> OpenProjectsStub.open(second));
        JavaFxTestSupport.onFx(view::reload);
        JavaFxTestSupport.onFx(() -> registry().closeAll());
        JavaFxTestSupport.onFx(() -> { });
        assertTrue(title(view), title(view).startsWith("Git - The repository [first] - "));
        assertEquals(first.toString(), preferences.get("status.project", null));

        // A project shown after it is kept as a project: no name of a folder with it.
        OpenProject ofSecond = JavaFxTestSupport.onFx(() -> OpenProjectsStub.open(second));
        JavaFxTestSupport.onFx(() -> view.show(ofSecond));
        await(() -> rows(view).equals(List.of("new.txt")));
        assertEquals(second.toString(), preferences.get("status.project", null));
        assertEquals(null, preferences.get("status.folder.name", null));
    }

    @Test
    public void aViewLetGoOfFollowsTheOpenProjectsNoMore() throws Exception {
        MockServices.setServices(OpenProjectsStub.class);
        OpenProjectsStub.reset();
        Path a = Files.createDirectories(first.resolve("a"));
        write(a, "x.txt", "new\n");
        write(second, "new.txt", "new\n");
        OpenProject ofA = JavaFxTestSupport.onFx(() -> OpenProjectsStub.open(a));
        OpenProject ofSecond = JavaFxTestSupport.onFx(() -> OpenProjectsStub.open(second));
        Counted counted = new Counted();
        counted.addAll(ofA, ofSecond);
        GitStatusView view = JavaFxTestSupport.onFx(() -> new GitStatusView(counted));
        assertEquals(1, counted.listeners);
        JavaFxTestSupport.onFx(() -> view.show(ofA));
        await(() -> rows(view).equals(List.of("x.txt")));
        String shown = title(view);

        JavaFxTestSupport.onFx(view::dispose);
        assertEquals("the listener on the open projects is taken back", 0, counted.listeners);
        // Its project closed: it would have moved to the other one.
        JavaFxTestSupport.onFx(() -> {
            registry().close(ofA);
            counted.removeAll(ofA);
        });
        JavaFxTestSupport.onFx(view::reload);
        Thread.sleep(400);
        assertEquals(shown, title(view));
        assertEquals(List.of("x.txt"), JavaFxTestSupport.onFx(() -> rows(view)));
    }

    /** Open projects of its own, counting who listens to them. */
    private static final class Counted extends java.util.AbstractList<OpenProject>
            implements javafx.collections.ObservableList<OpenProject> {
        private final javafx.collections.ObservableList<OpenProject> delegate =
                javafx.collections.FXCollections.observableArrayList();
        int listeners;

        @Override
        public OpenProject get(int index) {
            return delegate.get(index);
        }

        @Override
        public int size() {
            return delegate.size();
        }

        @Override
        public void addListener(javafx.collections.ListChangeListener<? super OpenProject> listener) {
            listeners++;
            delegate.addListener(listener);
        }

        @Override
        public void removeListener(javafx.collections.ListChangeListener<? super OpenProject> listener) {
            listeners--;
            delegate.removeListener(listener);
        }

        @Override
        public void addListener(javafx.beans.InvalidationListener listener) {
            delegate.addListener(listener);
        }

        @Override
        public void removeListener(javafx.beans.InvalidationListener listener) {
            delegate.removeListener(listener);
        }

        @Override
        public boolean addAll(OpenProject... elements) {
            return delegate.addAll(elements);
        }

        @Override
        public boolean setAll(OpenProject... elements) {
            return delegate.setAll(elements);
        }

        @Override
        public boolean setAll(java.util.Collection<? extends OpenProject> col) {
            return delegate.setAll(col);
        }

        @Override
        public boolean removeAll(OpenProject... elements) {
            return delegate.removeAll(elements);
        }

        @Override
        public boolean retainAll(OpenProject... elements) {
            return delegate.retainAll(elements);
        }

        @Override
        public void remove(int from, int to) {
            delegate.remove(from, to);
        }
    }

    /** A view, let go of when the test ends. */
    private GitStatusView view() throws InterruptedException {
        GitStatusView view = JavaFxTestSupport.onFx(() -> new GitStatusView());
        views.add(view);
        return view;
    }

    private final List<GitStatusView> views = new java.util.ArrayList<>();

    private static ProjectRegistry registry() {
        return Lookup.getDefault().lookup(ProjectRegistry.class);
    }

    private static String placeholder(GitStatusView view) throws InterruptedException {
        return JavaFxTestSupport.onFx(() -> ((Label) ((GitStatusPane) view.getCenter()).table().getPlaceholder()).getText());
    }

    @Test
    public void showsTheFolderItIsOpenedForAndThenAnother() throws Exception {
        write(first, "a.txt", "changed\n");
        write(second, "new.txt", "new\n");
        write(second, "b.txt", "changed\n");
        GitStatusView view = view();

        JavaFxTestSupport.onFx(() -> view.show(first, "First"));
        await(() -> rows(view).equals(List.of("a.txt")));
        assertTrue(title(view), title(view).startsWith("Git - First [first] - "));
        assertFalse(commit(view).isDisabled());

        // Asked for several times in a row, and for another folder: what is shown is the last one.
        JavaFxTestSupport.onFx(() -> {
            view.reload();
            view.show(second, null);
            // The rows of the first folder are no changes of this one, and nothing of them is committed.
            assertTrue(rows(view).isEmpty());
            assertTrue(commit(view).isDisabled());
            view.reload();
        });
        await(() -> rows(view).equals(List.of("b.txt", "new.txt")));
        assertTrue(title(view), title(view).startsWith("Git - second [second] - "));
        assertFalse(commit(view).isDisabled());
    }

    @Test
    public void offersNoCommitWhileAFileIsConflicted() throws Exception {
        git(first, "checkout", "--quiet", "-b", "feature");
        write(first, "a.txt", "theirs\n");
        git(first, "commit", "--quiet", "-am", "theirs");
        git(first, "checkout", "--quiet", "-");
        write(first, "a.txt", "ours\n");
        git(first, "commit", "--quiet", "-am", "ours");
        assertTrue(GitClient.result(first, java.util.Map.of(), "merge", "--quiet", "feature").exitCode() != 0);
        GitStatusView view = view();

        JavaFxTestSupport.onFx(() -> view.show(first, "First"));
        await(() -> rows(view).equals(List.of("a.txt")));

        assertTrue("staging the file would call its conflict resolved", commit(view).isDisabled());
        assertEquals("Resolve the conflicted files before committing", commit(view).getAccessibleText());

        // Resolved and told so to git: there is a merge to commit.
        write(first, "a.txt", "ours and theirs\n");
        git(first, "add", "a.txt");
        JavaFxTestSupport.onFx(view::reload);
        await(() -> !commit(view).isDisabled());
        assertEquals("Commit All", commit(view).getAccessibleText());
    }

    private static String title(GitStatusView view) throws InterruptedException {
        return JavaFxTestSupport.onFx(() -> view.titleProperty().get());
    }

    private static ButtonBase commit(GitStatusView view) {
        GitStatusPane pane = (GitStatusPane) view.getCenter();
        return pane.barItems().stream()
                .filter(ButtonBase.class::isInstance).map(ButtonBase.class::cast).toList().get(6);
    }

    /** The names of the file rows, in the order of the table. */
    private static List<String> rows(GitStatusView view) {
        List<String> names = new ArrayList<>();
        collect(((GitStatusPane) view.getCenter()).table().getRoot(), names);
        return names;
    }

    private static void collect(TreeItem<StatusRow> parent, List<String> names) {
        for (TreeItem<StatusRow> item : parent.getChildren()) {
            if (item.getValue() instanceof StatusRow.File file) {
                names.add(file.name());
            }
            collect(item, names);
        }
    }

    /** Waits for what the view reads off the FX thread to arrive on it. */
    private static void await(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + 20_000_000_000L;
        while (!JavaFxTestSupport.onFx(condition::getAsBoolean)) {
            assertTrue("the view did not get there in time", System.nanoTime() < deadline);
            Thread.sleep(50);
        }
    }

    private Path repository(String name) throws Exception {
        Path root = temp.newFolder(name).toPath();
        git(root, "init", "--quiet");
        // The test must not depend on the machine's configuration.
        git(root, "config", "user.name", "nbfx test");
        git(root, "config", "user.email", "test@example.invalid");
        git(root, "config", "commit.gpgsign", "false");
        git(root, "config", "core.autocrlf", "false");
        write(root, "a.txt", "first\n");
        write(root, "b.txt", "first\n");
        git(root, "add", "-A");
        git(root, "commit", "--quiet", "-m", "initial");
        return root;
    }

    private static void write(Path root, String name, String content) throws IOException {
        Files.writeString(root.resolve(name), content, StandardCharsets.UTF_8);
    }

    private static void git(Path root, String... args) throws Exception {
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
