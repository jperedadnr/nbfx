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
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import javafx.scene.image.ImageView;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.netbeans.api.nbfx.actions.ActionContext;
import org.netbeans.api.nbfx.actions.Command;
import org.netbeans.junit.MockServices;
import org.netbeans.modules.nbfx.ide.vcs.model.VcsStatus;
import org.netbeans.modules.nbfx.test.fx.JavaFxTestSupport;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.util.Lookup;
import org.openide.util.lookup.AbstractLookup;
import org.openide.util.lookup.InstanceContent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** The commands of the Git tool bar: which they are, their icons, and what enables them. */
public class GitToolBarTest {

    @Rule
    public final TemporaryFolder temp = new TemporaryFolder();

    /** What is selected in the IDE: a file, or nothing. */
    public static final class Selected extends ActionContext {

        static final InstanceContent CONTENT = new InstanceContent();
        private static final Lookup LOOKUP = new AbstractLookup(CONTENT);

        @Override
        public <T> T lookup(Class<T> type) {
            return LOOKUP.lookup(type);
        }

        @Override
        public <T> Result<T> lookup(Template<T> template) {
            return LOOKUP.lookup(template);
        }
    }

    @Before
    public void services() {
        MockServices.setServices(Selected.class, OpenProjectsStub.class);
        OpenProjectsStub.reset();
        Selected.CONTENT.set(List.of(), null);
        INFOS.clear();
        READ.clear();
    }

    @After
    public void cleanUp() throws Exception {
        for (GitSelection selection : selections) {
            JavaFxTestSupport.onFx(selection::dispose);
        }
        Selected.CONTENT.set(List.of(), null);
        JavaFxTestSupport.onFx(() -> { });
        OpenProjectsStub.reset();
        MockServices.setServices();
    }

    @Test
    public void theBarHasTheCommandsOfNetBeansInItsOrderEachWithAnIconOfItsSize() throws Exception {
        List<Command> commands = JavaFxTestSupport.onFx(
                () -> List.copyOf(new GitCommandsProvider().createCommands())).subList(0, 13);

        assertEquals(List.of("selectGit", GitCommand.SHOW_ANNOTATIONS, GitCommand.SHOW_HISTORY, GitCommand.REVERT, GitCommand.COMMIT, GitCommand.ADD,
                GitCommand.SHOW_CHANGES, GitCommand.DIFF, GitCommand.CREATE_BRANCH, GitCommand.SWITCH_BRANCH,
                GitCommand.FETCH, GitCommand.PULL, GitCommand.PUSH),
                commands.stream().map(Command::getId).toList());
        assertEquals(List.of("Show Annotations", "Show History", "Revert Modifications...", "Commit...", "Add", "Show Changes", "Diff To HEAD", "Create Branch...",
                "Switch To Branch...", "Fetch from All Remotes", "Pull from Upstream", "Push to Upstream"),
                commands.stream().skip(1).map(Command::getText).toList());
        for (Command command : commands.subList(1, commands.size())) {
            ImageView icon = JavaFxTestSupport.onFx(() -> (ImageView) command.getIcon());
            assertEquals(command.getId(), GitIcons.TOOL_BAR_SIZE, icon.getFitWidth(), 0);
            // Drawn from the large image: not the small one of the menu bar, made larger.
            assertEquals(command.getId(), 64, icon.getImage().getWidth(), 0);
        }
    }

    @Test
    public void whatIsInTheMenusOnlyIsACommandTooForTheBarsTheUserPutsItOn() throws Exception {
        List<Command> commands = JavaFxTestSupport.onFx(
                () -> List.copyOf(new GitCommandsProvider().createCommands()));
        List<javafx.scene.control.MenuItem> entries = new java.util.ArrayList<>();
        JavaFxTestSupport.onFx(() -> addLeaves(new GitMenuEntries(false, GitActions.ofTheSelectedProject()).all(),
                entries));

        assertEquals(entries.stream().map(javafx.scene.control.MenuItem::getText).sorted().distinct().toList(),
                commands.stream().map(Command::getText).sorted().distinct().toList());
        assertEquals("each is one", commands.size(), commands.stream().map(Command::getId).distinct().count());
        for (Command command : commands.subList(1, commands.size())) {
            assertEquals(command.getId(), "Git", command.getCategory());
        }
        // Each with an icon of its own: one with none would be on no bar.
        java.util.Set<javafx.scene.image.Image> icons = new java.util.HashSet<>();
        for (Command command : commands.subList(1, commands.size())) {
            ImageView icon = JavaFxTestSupport.onFx(() -> (ImageView) command.getIcon());
            assertEquals(command.getId(), 64, icon.getImage().getWidth(), 0);
            assertTrue(command.getId(), icons.add(icon.getImage()));
        }
    }

    private static void addLeaves(List<javafx.scene.control.MenuItem> entries,
            List<javafx.scene.control.MenuItem> leaves) {
        for (javafx.scene.control.MenuItem entry : entries) {
            if (entry instanceof javafx.scene.control.Menu menu) {
                addLeaves(menu.getItems(), leaves);
            } else if (!(entry instanceof javafx.scene.control.SeparatorMenuItem)) {
                leaves.add(entry);
            }
        }
    }

    @Test
    public void everyCommandOfTheBarIsReferredToInTheLayerAndBack() throws Exception {
        // The layer of this module, among those of all on the class path.
        org.w3c.dom.Document layer = null;
        for (java.net.URL url : java.util.Collections.list(
                GitCommand.class.getClassLoader().getResources("META-INF/generated-layer.xml"))) {
            byte[] bytes;
            try (var in = url.openStream()) {
                bytes = in.readAllBytes();
            }
            if (new String(bytes, java.nio.charset.StandardCharsets.UTF_8)
                    .contains(GitToolbarRegistrations.class.getName())) {
                layer = parsed(bytes);
            }
        }
        assertNotNull("the layer of the module", layer);
        List<Command> commands = JavaFxTestSupport.onFx(
                () -> List.copyOf(new GitCommandsProvider().createCommands()));
        // The folder of the bar, read as what it is: its references and no others, whatever
        // comes after it in the layer - another tool bar, a menu.
        List<String> references = referencesOf(layer, "NbFx", "Toolbars", "git");
        assertEquals("every command of the bar is referred to, and no command that is not there",
                commands.subList(1, 13).stream().map(command -> command.getId() + ".ref").sorted().toList(),
                references.stream().sorted().toList());
    }

    @Test
    public void theReferencesOfABarAreThoseOfItsFolderAndNotOfWhatComesAfterIt() throws Exception {
        org.w3c.dom.Document layer = parsed(("""
                <filesystem>
                  <folder name="NbFx">
                    <folder name="Toolbars">
                      <folder name="git">
                        <attr name="position" intvalue="60"/>
                        <file name="gitDiff.ref"><attr name="actionId" stringvalue="gitDiff"/></file>
                        <file name="gitPush.ref"/>
                        <file name="notes.txt"/>
                      </folder>
                      <folder name="later">
                        <file name="other.ref"/>
                      </folder>
                    </folder>
                    <folder name="Menu">
                      <folder name="git">
                        <file name="menu.ref"/>
                      </folder>
                    </folder>
                  </folder>
                </filesystem>
                """).getBytes(java.nio.charset.StandardCharsets.UTF_8));

        assertEquals(List.of("gitDiff.ref", "gitPush.ref"), referencesOf(layer, "NbFx", "Toolbars", "git"));
        assertEquals(List.of("other.ref"), referencesOf(layer, "NbFx", "Toolbars", "later"));
        assertEquals("a folder that is not there has none", List.of(), referencesOf(layer, "NbFx", "Toolbars", "nope"));
    }

    /** A layer, read as XML: its DTD is not fetched. */
    private static org.w3c.dom.Document parsed(byte[] layer) throws Exception {
        javax.xml.parsers.DocumentBuilder builder =
                javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder();
        builder.setEntityResolver((publicId, systemId) -> new org.xml.sax.InputSource(new java.io.StringReader("")));
        return builder.parse(new java.io.ByteArrayInputStream(layer));
    }

    /** The names of the files that end in {@code .ref} in the folder of {@code path}, in their order. */
    private static List<String> referencesOf(org.w3c.dom.Document layer, String... path) {
        org.w3c.dom.Element folder = layer.getDocumentElement();
        for (String name : path) {
            folder = child(folder, "folder", name);
            if (folder == null) {
                return List.of();
            }
        }
        List<String> references = new java.util.ArrayList<>();
        for (org.w3c.dom.Node node = folder.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof org.w3c.dom.Element file && "file".equals(file.getTagName())
                    && file.getAttribute("name").endsWith(".ref")) {
                references.add(file.getAttribute("name"));
            }
        }
        return references;
    }

    private static org.w3c.dom.Element child(org.w3c.dom.Element parent, String tag, String name) {
        for (org.w3c.dom.Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof org.w3c.dom.Element element && tag.equals(element.getTagName())
                    && name.equals(element.getAttribute("name"))) {
                return element;
            }
        }
        return null;
    }

    @Test
    public void aCommandRunsWhatItDoesWhileItIsEnabledAndNothingWhileItIsNot() throws Exception {
        javafx.beans.property.SimpleBooleanProperty disabled = new javafx.beans.property.SimpleBooleanProperty(true);
        List<String> ran = new java.util.ArrayList<>();
        GitCommand diff = JavaFxTestSupport.onFx(() -> new GitCommand(GitCommand.DIFF, "Git.diff", GitIcons.DIFF,
                () -> ran.add("diff"), disabled));

        // Disabled: run by its id - a key, a script - it does nothing, as its button does.
        assertTrue(diff.isDisabled());
        JavaFxTestSupport.onFx(diff::run);
        assertEquals(List.of(), ran);

        // Enabled: it does what it is for, once for each time it is run.
        JavaFxTestSupport.onFx(() -> disabled.set(false));
        assertFalse(diff.isDisabled());
        JavaFxTestSupport.onFx(diff::run);
        JavaFxTestSupport.onFx(diff::run);
        assertEquals(List.of("diff", "diff"), ran);

        // And disabled again, nothing again.
        JavaFxTestSupport.onFx(() -> disabled.set(true));
        JavaFxTestSupport.onFx(diff::run);
        assertEquals(List.of("diff", "diff"), ran);
    }

    @Test
    public void theCommandsAreOfARepository() throws Exception {
        Path repository = repository("repo");
        File inside = Files.writeString(repository.resolve("App.java"), "class App {}").toFile();
        Path plain = temp.newFolder("plain").toPath().toRealPath();
        File outside = Files.writeString(plain.resolve("notes.txt"), "notes").toFile();

        GitSelection selection = selection();
        GitCommand history = history(selection);
        GitCommand diff = JavaFxTestSupport.onFx(() -> new GitCommand(GitCommand.DIFF, "Git.diff", GitIcons.DIFF,
                () -> { }, selection.nothingToDiffProperty()));
        JavaFxTestSupport.onFx(() -> { });

        assertTrue("nothing is selected", history.isDisabled());
        assertTrue(diff.isDisabled());

        // A file of a project in a working tree.
        JavaFxTestSupport.onFx(() -> OpenProjectsStub.open(repository));
        select(FileUtil.toFileObject(inside));
        assertFalse(history.isDisabled());
        assertFalse(diff.isDisabled());

        // And one of a project in none.
        JavaFxTestSupport.onFx(() -> OpenProjectsStub.open(plain));
        select(FileUtil.toFileObject(outside));
        assertTrue(history.isDisabled());
        assertTrue(diff.isDisabled());
    }

    @Test
    public void aFileOfNoOpenProjectIsAddedInTheWorkingTreeItIsIn() throws Exception {
        org.junit.Assume.assumeTrue("git is not installed", GitRefsTest.gitAvailable());
        Path repository = temp.newFolder("repo").toPath().toRealPath();
        GitRefsTest.git(repository, "init", "--quiet");
        File inside = Files.writeString(repository.resolve("App.java"), "class App {}").toFile();
        select(FileUtil.toFileObject(inside));
        List<Command> commands = JavaFxTestSupport.onFx(
                () -> List.copyOf(new GitCommandsProvider().createCommands()));
        // The selection of the bar is one for all the tests: it may be told a moment later.
        for (String id : List.of(GitCommand.ADD, GitCommand.COMMIT, GitCommand.REVERT, GitCommand.DIFF)) {
            await(id, () -> !find(commands, id).isDisabled());
        }
        assertTrue("there is no project to show the changes of", find(commands, GitCommand.SHOW_CHANGES).isDisabled());

        JavaFxTestSupport.onFx(() -> find(commands, GitCommand.ADD).run());

        await("staged", () -> {
            try {
                return GitClient.status(repository).files().stream()
                        .anyMatch(file -> file.path().equals("App.java") && file.unstaged() == null);
            } catch (java.io.IOException ex) {
                throw new java.io.UncheckedIOException(ex);
            }
        });
    }

    @Test
    public void aSelectedFileThatCannotBeComparedIsNotTakenAsItsProject() throws Exception {
        Path repository = repository("repo");
        File inside = Files.writeString(repository.resolve("App.java"), "class App {}").toFile();
        File outside = Files.writeString(temp.newFolder("plain").toPath().toRealPath().resolve("notes.txt"), "notes").toFile();
        FileObject notOnDisk = FileUtil.createMemoryFileSystem().getRoot().createData("Generated.java");
        FileObject project = FileUtil.toFileObject(repository.toFile());
        JavaFxTestSupport.onFx(() -> OpenProjectsStub.open(repository));
        GitSelection selection = selection();
        GitCommand revert = command(GitCommand.REVERT, selection.nothingToDiffProperty());

        // With nothing selected they are of nothing; of a project when its folder is selected.
        assertEquals(List.of(), GitActions.targets());
        select(project);
        assertEquals(List.of(project), GitActions.targets());
        assertFalse(revert.isDisabled());

        for (FileObject file : List.of(FileUtil.toFileObject(outside), notOnDisk)) {
            select(file);
            assertEquals(file.getPath(), List.of(), GitActions.targets());
            assertTrue(file.getPath(), revert.isDisabled());
            // Nor is it left out from among others.
            Selected.CONTENT.set(List.of(FileUtil.toFileObject(inside), file), null);
            JavaFxTestSupport.onFx(() -> { });
            assertEquals(file.getPath(), List.of(), GitActions.targets());
            assertTrue(file.getPath(), revert.isDisabled());
        }
        select(FileUtil.toFileObject(inside));
        assertFalse(revert.isDisabled());
    }

    @Test
    public void inTheTeamMenuNothingIsOfAFileThatCannotBeComparedAndTheRestIsOfTheRepository() throws Exception {
        Path repository = repository("repo");
        File inside = Files.writeString(repository.resolve("App.java"), "class App {}").toFile();
        JavaFxTestSupport.onFx(() -> OpenProjectsStub.open(repository));
        select(FileUtil.toFileObject(inside));
        GitTeamMenuFactory.TeamMenu menu = JavaFxTestSupport.onFx(GitTeamMenuFactory.TeamMenu::new);
        try {
            GitMenuEntries entries = menu.entries();
            List<javafx.scene.control.MenuItem> ofFiles = List.of(entries.diff, entries.add, entries.commit,
                    entries.checkoutFiles, entries.revert, entries.recoverFiles, entries.ignore, entries.exportChanges);
            assertTrue(ofFiles.stream().allMatch(javafx.scene.control.MenuItem::isVisible));

            JavaFxTestSupport.onFx(() -> entries.setOfFilesVisible(false));
            assertTrue(ofFiles.stream().noneMatch(javafx.scene.control.MenuItem::isVisible));
            assertTrue("of the repository", entries.checkoutRevision.isVisible() && entries.branches.isVisible()
                    && entries.reset.isVisible() && entries.applyPatch.isVisible());

            select(FileUtil.createMemoryFileSystem().getRoot().createData("Generated.java"));
            JavaFxTestSupport.onFx(menu::refresh);
            assertTrue(ofFiles.stream().noneMatch(javafx.scene.control.MenuItem::isVisible));
        } finally {
            JavaFxTestSupport.onFx(menu::dispose);
        }
    }

    @Test
    public void theBarIsOfEveryFileSelectedTogether() throws Exception {
        org.junit.Assume.assumeTrue("git is not installed", GitRefsTest.gitAvailable());
        Path repository = temp.newFolder("several").toPath().toRealPath();
        GitRefsTest.git(repository, "init", "--quiet");
        List<FileObject> files = new java.util.ArrayList<>();
        for (String name : List.of("One.java", "Two.java", "Left.java")) {
            files.add(FileUtil.toFileObject(Files.writeString(repository.resolve(name), "class A {}").toFile()));
        }
        Selected.CONTENT.set(files.subList(0, 2), null);
        List<Command> commands = JavaFxTestSupport.onFx(() -> List.copyOf(new GitCommandsProvider().createCommands()));
        await("of them", () -> !find(commands, GitCommand.ADD).isDisabled());

        JavaFxTestSupport.onFx(() -> find(commands, GitCommand.ADD).run());

        await("staged", () -> {
            try {
                return List.of("One.java", "Two.java").equals(GitClient.status(repository).files().stream()
                        .filter(file -> file.unstaged() == null).map(file -> file.path()).sorted().toList());
            } catch (java.io.IOException ex) {
                throw new java.io.UncheckedIOException(ex);
            }
        });
    }

    private static Command find(List<Command> commands, String id) {
        return commands.stream().filter(command -> command.getId().equals(id)).findFirst().orElseThrow();
    }

    @Test
    public void aContextThatComesAfterTheCommandsAreMadeIsFollowed() throws Exception {
        Path repository = repository("repo");
        File inside = Files.writeString(repository.resolve("App.java"), "class App {}").toFile();
        // The commands are made once, and here before there is a context to follow.
        MockServices.setServices(OpenProjectsStub.class);
        GitSelection selection = selection();
        GitCommand history = history(selection);
        JavaFxTestSupport.onFx(() -> { });
        assertTrue(history.isDisabled());

        MockServices.setServices(Selected.class, OpenProjectsStub.class);
        JavaFxTestSupport.onFx(() -> OpenProjectsStub.open(repository));
        select(FileUtil.toFileObject(inside));

        await("followed from when it came", () -> !history.isDisabled());
        Selected.CONTENT.set(List.of(), null);
        await("and from then on", history::isDisabled);
    }

    @Test
    public void aProjectOpenedOrClosedIsSeenWithNoChangeOfTheFileSelected() throws Exception {
        Path repository = repository("repo");
        File inside = Files.writeString(repository.resolve("App.java"), "class App {}").toFile();
        GitSelection selection = selection();
        GitCommand history = history(selection);

        // A file of a working tree, and of no project: there is none selected.
        select(FileUtil.toFileObject(inside));
        assertTrue(history.isDisabled());

        // Its project is opened: whose the file is changes, and not the file.
        JavaFxTestSupport.onFx(() -> OpenProjectsStub.PROJECTS.add(OpenProjectsStub.project(repository)));
        await("the project that was opened", () -> !history.isDisabled());

        JavaFxTestSupport.onFx(OpenProjectsStub.PROJECTS::clear);
        await("and closed", history::isDisabled);
    }

    @Test
    public void aRepositoryMadeOrRemovedOutsideTheIdeIsSeenWhenAWindowOfItIsFocused() throws Exception {
        Path folder = temp.newFolder("plain").toPath().toRealPath();
        File inside = Files.writeString(folder.resolve("App.java"), "class App {}").toFile();
        GitSelection selection = selection();
        GitCommand history = history(selection);
        JavaFxTestSupport.onFx(() -> OpenProjectsStub.open(folder));
        select(FileUtil.toFileObject(inside));
        assertTrue("in no working tree", history.isDisabled());

        // git init in a terminal: nothing tells the IDE, and nothing selected changes.
        Files.createDirectories(folder.resolve(".git"));
        JavaFxTestSupport.onFx(() -> { });
        assertTrue("not seen yet", history.isDisabled());
        // Back in the IDE.
        javafx.stage.Stage window = JavaFxTestSupport.onFx(() -> {
            javafx.stage.Stage stage = new javafx.stage.Stage();
            stage.setScene(new javafx.scene.Scene(new javafx.scene.layout.Pane(), 100, 100));
            stage.show();
            stage.requestFocus();
            return stage;
        });
        try {
            await("seen when a window is focused", () -> !history.isDisabled());

            // And the .git removed there, with the IDE left and come back to.
            Files.delete(folder.resolve(".git"));
            javafx.stage.Stage other = JavaFxTestSupport.onFx(() -> {
                javafx.stage.Stage stage = new javafx.stage.Stage();
                stage.setScene(new javafx.scene.Scene(new javafx.scene.layout.Pane(), 100, 100));
                stage.show();
                stage.requestFocus();
                return stage;
            });
            try {
                await("no repository any more", history::isDisabled);
            } finally {
                JavaFxTestSupport.onFx(other::hide);
            }
        } finally {
            JavaFxTestSupport.onFx(window::hide);
        }
    }

    @Test
    public void aCommandThatNeedsWhatTheRepositoryHasNotIsDisabledAsInTheRepositoryBrowser() throws Exception {
        Path repository = repository("repo");
        File inside = Files.writeString(repository.resolve("App.java"), "class App {}").toFile();
        // On no branch, and with no remote.
        INFOS.put(repository, info(repository, null, null, false));
        GitSelection selection = selection();
        GitCommand history = history(selection);
        GitCommand create = command(GitCommand.CREATE_BRANCH, selection.noBranchProperty());
        GitCommand fetch = command(GitCommand.FETCH, selection.noRemoteProperty());
        GitCommand push = command(GitCommand.PUSH, selection.notTrackingProperty());
        JavaFxTestSupport.onFx(() -> { });
        assertTrue("in no working tree", create.isDisabled() && fetch.isDisabled() && push.isDisabled());

        JavaFxTestSupport.onFx(() -> OpenProjectsStub.open(repository));
        select(FileUtil.toFileObject(inside));
        await("read", () -> create.isDisabled() && fetch.isDisabled() && push.isDisabled());
        assertFalse("what needs none of it", history.isDisabled());
        assertEquals("one read for all the commands", List.of(repository), readOf(repository));

        // A branch is checked out, which tracks none; and a remote is added.
        INFOS.put(repository, info(repository, "main", null, true));
        selection.reread();
        await("a branch and a remote", () -> !create.isDisabled() && !fetch.isDisabled());
        assertTrue("nothing to push to", push.isDisabled());

        INFOS.put(repository, info(repository, "main", "origin/main", true));
        selection.reread();
        await("tracking", () -> !push.isDisabled());

        // Another file of the same repository: what was read of it stands, and is not read again.
        int reads = READ.size();
        File other = Files.writeString(repository.resolve("Other.java"), "class Other {}").toFile();
        select(FileUtil.toFileObject(other));
        assertFalse(push.isDisabled());
        assertEquals(reads, READ.size());
    }

    @Test
    public void theFilesOfAnotherRepositoryChangingDoNotHaveTheOneSelectedReadAgain() throws Exception {
        Path repository = repository("repo");
        Path another = repository("another");
        File inside = Files.writeString(repository.resolve("App.java"), "class App {}").toFile();
        Path elsewhere = Files.writeString(another.resolve("Lib.java"), "class Lib {}");
        INFOS.put(repository, info(repository, "main", null, true));
        GitSelection selection = selection();
        GitCommand create = command(GitCommand.CREATE_BRANCH, selection.noBranchProperty());
        JavaFxTestSupport.onFx(() -> OpenProjectsStub.open(repository));
        select(FileUtil.toFileObject(inside));
        // Enabled while nothing is known of the repository yet: the read is what is waited for.
        await("read", () -> !create.isDisabled() && READ.contains(repository));
        assertEquals(List.of(repository), readOf(repository));

        // The cache is asked about each for the first time, and tells of it when it is read.
        List<Path> told = new java.util.concurrent.CopyOnWriteArrayList<>();
        cache.addRepositoryListener(told::add);
        cache.statusOf(elsewhere);
        await("another one read", () -> told.contains(another));
        JavaFxTestSupport.onFx(() -> { });
        JavaFxTestSupport.onFx(() -> { });
        assertEquals("not read for what changed in another", List.of(repository), readOf(repository));

        cache.statusOf(inside.toPath());
        await("its own read", () -> told.contains(repository));
        await("read again", () -> List.of(repository, repository).equals(readOf(repository)));
    }

    @Test
    public void onABarPullFromAndPushToNeedABranchAndIgnoreAndUnignoreSomethingSelected() throws Exception {
        Path repository = repository("repo");
        File inside = Files.writeString(repository.resolve("App.java"), "class App {}").toFile();
        File other = Files.writeString(repository.resolve("Other.java"), "class Other {}").toFile();
        // A remote, and on no branch.
        INFOS.put(repository, info(repository, null, null, true));
        GitSelection selection = selection();
        List<Command> commands = JavaFxTestSupport.onFx(
                () -> GitCommandsProvider.commands(GitActions.ofTheSelectedProject(), selection));
        Command fetchFrom = find(commands, GitCommand.FETCH_FROM);
        Command pullFrom = find(commands, GitCommand.PULL_FROM);
        Command pushTo = find(commands, GitCommand.PUSH_TO);
        Command ignore = find(commands, GitCommand.IGNORE);
        Command unignore = find(commands, GitCommand.UNIGNORE);

        JavaFxTestSupport.onFx(() -> { });
        assertTrue("nothing is selected", ignore.isDisabled() && unignore.isDisabled());
        JavaFxTestSupport.onFx(() -> OpenProjectsStub.open(repository));
        select(FileUtil.toFileObject(inside));
        await("read: of a branch", () -> !fetchFrom.isDisabled() && pullFrom.isDisabled() && pushTo.isDisabled());
        assertFalse("as their entries, until git is asked: and it is not, for a button",
                ignore.isDisabled() || unignore.isDisabled());

        INFOS.put(repository, info(repository, "main", null, true));
        selection.reread();
        await("a branch", () -> !pullFrom.isDisabled() && !pushTo.isDisabled());
    }

    @Test
    public void inARepositoryThatCannotBeReadTheCommandsAreAsInAnyAndSayWhatIsMissingWhenChosen() throws Exception {
        // A .git entry and nothing in it: nothing is read of it.
        Path repository = repository("repo");
        File inside = Files.writeString(repository.resolve("App.java"), "class App {}").toFile();
        GitSelection selection = selection();
        GitCommand create = command(GitCommand.CREATE_BRANCH, selection.noBranchProperty());
        GitCommand push = command(GitCommand.PUSH, selection.notTrackingProperty());

        JavaFxTestSupport.onFx(() -> OpenProjectsStub.open(repository));
        select(FileUtil.toFileObject(inside));
        await("asked", () -> READ.contains(repository));
        JavaFxTestSupport.onFx(() -> { });

        assertFalse(create.isDisabled());
        assertFalse(push.isDisabled());
    }

    @Test
    public void aRepositoryThatCanNoLongerBeReadDoesNotKeepTheCommandsAsItLastHadThem() throws Exception {
        Path repository = repository("repo");
        File inside = Files.writeString(repository.resolve("App.java"), "class App {}").toFile();
        INFOS.put(repository, info(repository, null, null, false));
        GitSelection selection = selection();
        GitCommand create = command(GitCommand.CREATE_BRANCH, selection.noBranchProperty());
        GitCommand fetch = command(GitCommand.FETCH, selection.noRemoteProperty());
        GitCommand push = command(GitCommand.PUSH, selection.notTrackingProperty());
        JavaFxTestSupport.onFx(() -> OpenProjectsStub.open(repository));
        select(FileUtil.toFileObject(inside));
        await("read", () -> create.isDisabled() && fetch.isDisabled() && push.isDisabled());

        // The same selection, and git cannot read it now: nothing is known to be missing.
        INFOS.remove(repository);
        selection.reread();
        await("as in any repository", () -> !create.isDisabled() && !fetch.isDisabled() && !push.isDisabled());
    }

    @Test
    public void aSelectionThatIsLetGoOfTellsNoMore() throws Exception {
        Path repository = repository("repo");
        File inside = Files.writeString(repository.resolve("App.java"), "class App {}").toFile();
        GitSelection selection = selection();
        GitCommand history = history(selection);
        JavaFxTestSupport.onFx(() -> OpenProjectsStub.open(repository));
        select(FileUtil.toFileObject(inside));
        assertFalse(history.isDisabled());

        JavaFxTestSupport.onFx(selection::dispose);
        Selected.CONTENT.set(List.of(), null);
        JavaFxTestSupport.onFx(OpenProjectsStub.PROJECTS::clear);
        selection.reread();
        JavaFxTestSupport.onFx(() -> { });
        JavaFxTestSupport.onFx(() -> { });

        assertFalse("as it was when it was let go of", history.isDisabled());
    }

    /** What the repositories of a test are read to have; one that is not here cannot be read. */
    private static final java.util.Map<Path, GitRepositoryInfo> INFOS = new java.util.concurrent.ConcurrentHashMap<>();
    /** The repositories read, in the order they were. */
    private static final List<Path> READ = new java.util.concurrent.CopyOnWriteArrayList<>();

    /**
     * The reads of {@code repository} alone, in their order: a read asked for by the test before
     * may end during this one, on a slow machine, and is of a repository of its own.
     */
    private static List<Path> readOf(Path repository) {
        return READ.stream().filter(repository::equals).toList();
    }
    private final List<GitSelection> selections = new java.util.ArrayList<>();
    /** A repository reached through a link is the one selected all the same: its files changing have it read again. */
    @Test
    public void theRepositorySelectedIsReadAgainForItsFilesNamedThroughALink() throws Exception {
        Path repository = repository("repo");
        File inside = Files.writeString(repository.resolve("App.java"), "class App {}").toFile();
        Path link = repository.resolveSibling("link");
        try {
            Files.createSymbolicLink(link, repository);
        } catch (java.io.IOException | UnsupportedOperationException ex) {
            org.junit.Assume.assumeNoException("needs links", ex);
        }
        assertTrue(GitSelection.sameTree(link, repository));
        assertTrue("normalized paths for the same folder match without disk lookup",
                GitSelection.sameTree(repository.resolve("absent").resolve(".."), repository));
        assertFalse(GitSelection.sameTree(repository("another"), repository));
        assertFalse(GitSelection.sameTree(link, null));
        assertFalse(GitSelection.sameTree(null, repository));
        INFOS.put(repository, info(repository, "main", null, true));
        GitSelection selection = selection();
        GitCommand create = command(GitCommand.CREATE_BRANCH, selection.noBranchProperty());
        JavaFxTestSupport.onFx(() -> OpenProjectsStub.open(repository));
        select(FileUtil.toFileObject(inside));
        // Enabled while nothing is known of the repository yet: the read is what is waited for.
        await("read", () -> !create.isDisabled() && READ.contains(repository));
        assertEquals(List.of(repository), readOf(repository));

        // The cache finds the repository by the name it was asked with: the link.
        List<Path> told = new java.util.concurrent.CopyOnWriteArrayList<>();
        cache.addRepositoryListener(told::add);
        cache.statusOf(link.resolve("App.java"));
        await("read by its other name", () -> told.contains(link));
        await("read again", () -> List.of(repository, repository).equals(readOf(repository)));
    }

    /**
     * The state of the files a selection of a test is told of: not that of the IDE, which keeps
     * the repositories of the tests before, and tells of them when it finds them gone.
     */
    private final GitStatusCache cache = new GitStatusCache(root -> new VcsStatus(List.of()));

    /** A selection of its own, which reads {@link #INFOS}; let go of after the test. */
    private GitSelection selection() throws InterruptedException {
        GitSelection selection = JavaFxTestSupport.onFx(() -> new GitSelection(new GitRepositoryReads(root -> {
            READ.add(root);
            GitRepositoryInfo info = INFOS.get(root);
            if (info == null) {
                throw new java.io.IOException("not a git repository");
            }
            return info;
        }), cache));
        selections.add(selection);
        return selection;
    }

    private static GitCommand history(GitSelection selection) throws InterruptedException {
        return command(GitCommand.SHOW_HISTORY, selection.unversionedProperty());
    }

    private static GitCommand command(String id, javafx.beans.value.ObservableValue<Boolean> disabled)
            throws InterruptedException {
        return JavaFxTestSupport.onFx(() -> new GitCommand(id, "Git.history.menu", GitIcons.SHOW_HISTORY,
                () -> { }, disabled));
    }

    /** A folder told to be a working tree from its .git entry, as the menus do: git is not run to find it. */
    private Path repository(String name) throws Exception {
        Path repository = temp.newFolder(name).toPath().toRealPath();
        Files.createDirectories(repository.resolve(".git"));
        return repository;
    }

    /**
     * What is read of a repository.
     *
     * @param branch the branch checked out, or {@code null} on none
     * @param upstream the branch it tracks, or {@code null}
     */
    static GitRepositoryInfo info(Path root, String branch, String upstream, boolean remote) {
        List<GitRepositoryInfo.Branch> local = new java.util.ArrayList<>();
        local.add(new GitRepositoryInfo.Branch("other", "1234567", false, false, null, 0, 0));
        if (branch != null) {
            local.add(new GitRepositoryInfo.Branch(branch, "1234567", false, true, upstream, 0, 0));
        }
        return new GitRepositoryInfo(root, branch == null ? "1234567" : branch, local, List.of(), List.of(), List.of(),
                remote ? List.of(new GitRepositoryInfo.Remote("origin", List.of("url"), List.of("url"))) : List.of());
    }

    /** Waits for what is told on the FX thread after a read off it. */
    static void await(String what, java.util.function.BooleanSupplier holds) throws InterruptedException {
        for (long end = System.currentTimeMillis() + 5000; System.currentTimeMillis() < end && !holds.getAsBoolean();) {
            Thread.sleep(20);
            JavaFxTestSupport.onFx(() -> { });
        }
        assertTrue(what, holds.getAsBoolean());
    }

    /** Selects {@code file}, and lets the selection be told on the FX thread. */
    private static void select(FileObject file) throws InterruptedException {
        assertNotNull(file);
        Selected.CONTENT.set(List.of(file), null);
        JavaFxTestSupport.onFx(() -> { });
        JavaFxTestSupport.onFx(() -> { });
    }
}
