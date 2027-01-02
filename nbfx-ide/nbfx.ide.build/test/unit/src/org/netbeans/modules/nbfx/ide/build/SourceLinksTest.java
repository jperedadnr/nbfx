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
package org.netbeans.modules.nbfx.ide.build;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javafx.collections.FXCollections;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.netbeans.api.nbfx.editor.ContentManager;
import org.netbeans.api.nbfx.output.ConsolePanel;
import org.netbeans.api.nbfx.output.ConsoleRun;
import org.netbeans.api.nbfx.output.OutputKind;
import org.netbeans.api.nbfx.output.OutputLink;
import org.netbeans.api.nbfx.project.OpenProject;
import org.netbeans.api.nbfx.project.ProjectRegistry;
import org.netbeans.api.nbfx.project.ProjectSourceRoots;
import org.netbeans.api.nbfx.project.SourceRoot;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.LocalFileSystem;
import org.openide.util.test.MockLookup;

/**
 * Verifies the places the output of a build names: what is found in a line - the messages of
 * javac, Gradle and Maven, the frames of a stack trace -, what is not, and how the text reaches
 * the console around its links.
 */
public class SourceLinksTest {

    /** A console recording what is appended: the text of a link between braces. */
    private static final class Recorder implements ConsolePanel {

        final StringBuilder text = new StringBuilder();
        final List<String> calls = new ArrayList<>();
        final List<OutputKind> kinds = new ArrayList<>();

        @Override
        public String getName() {
            return "test";
        }

        @Override
        public void append(String delta) {
            append(delta, OutputKind.NORMAL);
        }

        @Override
        public void append(String delta, OutputKind kind) {
            text.append(delta);
            calls.add(delta);
            kinds.add(kind);
        }

        @Override
        public void append(String delta, OutputKind kind, OutputLink link) {
            assertNotNull(link);
            text.append(delta);
            calls.add("{" + delta + "}");
            kinds.add(kind);
        }

        @Override
        public void clear() {
        }

        @Override
        public void show() {
        }

        @Override
        public String text() {
            return text.toString();
        }

        @Override
        public void setRerun(Runnable rerun) {
        }

        @Override
        public ConsoleRun startRun(Runnable stop) {
            return () -> {
            };
        }
    }

    private Path dir;
    private Path foo;
    private Path spaced;

    @Before
    public void createSources() throws IOException {
        SourceLinks.forgetRecent();
        dir = Files.createTempDirectory("nbfx-source-links").toRealPath();
        foo = dir.resolve("src/main/java/org/example/Foo.java");
        Files.createDirectories(foo.getParent());
        Files.writeString(foo, "package org.example;\n\nclass Foo {\n}\n");
        spaced = dir.resolve("my app/src/Bar.java");
        Files.createDirectories(spaced.getParent());
        Files.writeString(spaced, "class Bar {\n}\n");
    }

    @After
    public void deleteSources() throws IOException {
        MockLookup.setInstances();
        try (var files = Files.walk(dir)) {
            files.sorted(java.util.Comparator.reverseOrder()).forEach(file -> file.toFile().delete());
        }
    }

    /**
     * The path of a file as a {@code file:} URI writes it: with its escapes and, on Windows, with a slash
     * before the drive and slashes after it.
     */
    private static String inUri(Path file) {
        String path = file.toUri().getRawPath();
        return path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
    }

    private void assertPlace(String line, String linked, Path file, int number, int column) {
        SourceLinks.Place place = SourceLinks.find(line, dir);
        assertNotNull(line, place);
        assertEquals(line, linked, line.substring(place.start(), place.end()));
        assertEquals(line, file, place.file());
        assertEquals(line, number, place.line());
        assertEquals(line, column, place.column());
    }

    @Test
    public void aCompilerMessageNamesAFileAndALine() {
        // javac, and Gradle, which shows its messages as they are.
        assertPlace(foo + ":3: error: ';' expected\n", foo + ":3", foo, 3, 0);
        // Maven, coloured: the path follows an escape sequence and a bracket.
        assertPlace("[\u001b[1;31mERROR\u001b[m] " + foo + ":[3,12] ';' expected\n", foo + ":[3,12]", foo, 3, 12);
        assertPlace("[WARNING] " + foo + ":[4] deprecated\n", foo + ":[4]", foo, 4, 0);
        // A line and a column, as kotlinc and others write them.
        assertPlace("e: " + foo + ":3:7 Unresolved reference\n", foo + ":3:7", foo, 3, 7);
        assertPlace("e: file://" + foo + ":3:7 Unresolved reference\n", "file://" + foo + ":3:7", foo, 3, 7);
        assertPlace("see file:" + foo + ":3\n", "file:" + foo + ":3", foo, 3, 0);
        assertPlace("profile:" + foo + ":3\n", foo + ":3", foo, 3, 0);
        // A URI is read as one: its escapes, and a host that is this machine.
        String escaped = "file://" + inUri(spaced);
        assertPlace("w: " + escaped + ":1:2 unused\n", escaped + ":1:2", spaced, 1, 2);
        assertPlace("see file://localhost" + inUri(foo) + ":3\n", "file://localhost" + inUri(foo) + ":3", foo, 3, 0);
        assertPlace("see file://LOCALHOST" + inUri(spaced) + ":[1,2]\n",
                "file://LOCALHOST" + inUri(spaced) + ":[1,2]", spaced, 1, 2);
        assertNull("another host has no file here", SourceLinks.find("see file://elsewhere/no/such/Foo.java:3\n", dir));
        // Nor is its path taken for a file of this machine, as a URI or with a blank in it.
        assertNull(SourceLinks.find("see file://elsewhere" + inUri(foo) + ":3\n", dir));
        assertNull(SourceLinks.find("see FILE://Elsewhere" + inUri(spaced).replace("%20", " ") + ":1\n", dir));
        assertNull(SourceLinks.fileOf("file://elsewhere" + inUri(foo)));
        // A path of this machine after the file of another is a link as any other.
        assertPlace("compare file://elsewhere/share/x with " + foo + ":3\n", foo + ":3", foo, 3, 0);
        assertPlace("compare file://elsewhere/share/x with file://" + foo + ":3\n", "file://" + foo + ":3", foo, 3, 0);
        assertPlace("compare file://elsewhere/share/x with " + spaced + ":1\n", spaced + ":1", spaced, 1, 0);
        // The scheme is written in either case.
        assertPlace("see FILE://" + inUri(spaced) + ":1\n",
                "FILE://" + inUri(spaced) + ":1", spaced, 1, 0);
        assertPlace("see File://localhost" + inUri(foo) + ":3\n", "File://localhost" + inUri(foo) + ":3", foo, 3, 0);
        assertPlace("see File://" + spaced + ":1\n", "File://" + spaced + ":1", spaced, 1, 0);
        assertEquals(spaced, SourceLinks.fileOf("file://" + inUri(spaced)));
        assertEquals(dir.resolve("caf\u00e9.java"), SourceLinks.fileOf("file://" + inUri(dir) + "/caf%C3%A9.java"));
        assertNull(SourceLinks.fileOf("http://localhost/Foo.java"));
        assertNull(SourceLinks.fileOf("file:not a uri"));
        // A path with spaces is found by the file being there.
        assertPlace(spaced + ":1: warning: [serial] no serialVersionUID\n", spaced + ":1", spaced, 1, 0);
        // Relative to the folder of the build.
        assertPlace("src/main/java/org/example/Foo.java:2: error: x\n", "src/main/java/org/example/Foo.java:2", foo, 2, 0);
        assertPlace("\u001b[31msrc/main/java/org/example/Foo.java:2\u001b[0m: error: x\n",
                "src/main/java/org/example/Foo.java:2", foo, 2, 0);
        assertPlace("see (./src/main/java/org/example/Foo.java:2)\n", "./src/main/java/org/example/Foo.java:2", foo, 2, 0);
        // Relative, with spaces: from the first word from which it is a file.
        assertPlace("my app/src/Bar.java:1: error: x\n", "my app/src/Bar.java:1", spaced, 1, 0);
        assertPlace("[ERROR] my app/src/Bar.java:[1,7] x\n", "my app/src/Bar.java:[1,7]", spaced, 1, 7);
        assertPlace("warning:  \u001b[33mmy app/src/Bar.java:1\u001b[0m: x\n", "my app/src/Bar.java:1", spaced, 1, 0);
        assertNull(SourceLinks.find("in my other app/src/Bar.java:1: error: x\n", dir));
        // The first place of a line.
        assertPlace(foo + ":3: error: see " + spaced + ":1\n", foo + ":3", foo, 3, 0);
    }

    @Test
    public void textThatNamesNoFileIsNoLink() {
        assertNull(SourceLinks.find("BUILD SUCCESSFUL in 2s\n", dir));
        assertNull(SourceLinks.find("Downloading org.example:lib.jar:1.2.3\n", dir));
        assertNull(SourceLinks.find(dir.resolve("Missing.java") + ":3: error: x\n", dir));
        assertNull(SourceLinks.find("Missing.java:3: error: x\n", dir));
        assertNull("a folder is no file", SourceLinks.find(dir + ".d:3\n", dir));
        assertNull("no line 0", SourceLinks.find(foo + ":0: error\n", dir));
        assertNull("relative, with no folder", SourceLinks.find("src/main/java/org/example/Foo.java:2: error: x\n", null));
        assertNull("too long a line", SourceLinks.find("x".repeat(5_000) + " " + foo + ":3: error\n", dir));
        // No project is open: the frame of a stack trace has no source.
        assertNull(SourceLinks.find("\tat org.example.Foo.main(Foo.java:3)\n", dir));
    }

    @Test
    public void aStackFrameNamesTheSourceOfItsClassInAnOpenProject() throws Exception {
        LocalFileSystem files = new LocalFileSystem();
        files.setRootDirectory(dir.toFile());
        FileObject root = files.getRoot().getFileObject("src/main/java");
        OpenProject project = new OpenProject(files.getRoot());
        ProjectRegistry registry = (ProjectRegistry) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[] {ProjectRegistry.class}, (proxy, method, args) -> {
                    assertEquals("getOpenProjects", method.getName());
                    return FXCollections.observableArrayList(project);
                });
        ProjectSourceRoots roots = new ProjectSourceRoots() {
            @Override
            public List<SourceRoot> roots(OpenProject of) {
                return of.equals(project) ? List.of(new SourceRoot(root, "Source Packages", false)) : List.of();
            }

            @Override
            public SourceRoot describe(FileObject file) {
                return null;
            }
        };
        MockLookup.setInstances(registry, roots);

        assertPlace("\tat org.example.Foo.main(Foo.java:3)\n", "Foo.java:3", foo, 3, 0);
        assertPlace("\tat org.example.Foo$Inner.lambda$run$0(Foo.java:4)\n", "Foo.java:4", foo, 4, 0);
        assertPlace("\tat app//org.example.Foo.<init>(Foo.java:1)\n", "Foo.java:1", foo, 1, 0);
        assertPlace("Exception in thread \"main\" java.lang.Error\n\tat org.example.Foo.main(Foo.java:3)".split("\n")[1],
                "Foo.java:3", foo, 3, 0);
        // The JDK and the libraries have no source in the project; nor has a class of another package.
        assertNull(SourceLinks.find("\tat java.base/java.lang.Thread.run(Thread.java:1583)\n", dir));
        assertNull(SourceLinks.find("\tat org.other.Foo.main(Foo.java:3)\n", dir));
        assertNull(SourceLinks.find("\tat org.example.Foo.main(Native Method)\n", dir));
    }

    /** Two open projects have a class of the same name: a frame of a build leads to the source of its project. */
    @Test
    public void aStackFrameNamesTheSourceOfTheProjectOfItsBuild() throws Exception {
        Path other = dir.resolve("other");
        Path otherFoo = other.resolve("src/main/java/org/example/Foo.java");
        Files.createDirectories(otherFoo.getParent());
        Files.writeString(otherFoo, "package org.example;\n\nclass Foo {\n}\n");
        Path nested = other.resolve("module");
        Path nestedFoo = nested.resolve("src/main/java/org/example/Foo.java");
        Files.createDirectories(nestedFoo.getParent());
        Files.writeString(nestedFoo, "package org.example;\n\nclass Foo {\n}\n");

        LocalFileSystem files = new LocalFileSystem();
        files.setRootDirectory(dir.toFile());
        OpenProject first = new OpenProject(files.getRoot());
        OpenProject second = new OpenProject(files.getRoot().getFileObject("other"));
        OpenProject inner = new OpenProject(files.getRoot().getFileObject("other/module"));
        assertEquals("a project is where its folder is", other.toString(), second.getPath());
        javafx.collections.ObservableList<OpenProject> open = FXCollections.observableArrayList(first, second);
        ProjectRegistry registry = (ProjectRegistry) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[] {ProjectRegistry.class}, (proxy, method, args) -> {
                    assertEquals("getOpenProjects", method.getName());
                    return open;
                });
        ProjectSourceRoots roots = new ProjectSourceRoots() {
            @Override
            public List<SourceRoot> roots(OpenProject of) {
                FileObject root = of.getRoot().getFileObject("src/main/java");
                return root == null ? List.of() : List.of(new SourceRoot(root, "Source Packages", false));
            }

            @Override
            public SourceRoot describe(FileObject file) {
                return null;
            }
        };
        MockLookup.setInstances(registry, roots);
        String frame = "\tat org.example.Foo.main(Foo.java:3)\n";

        // Each build its own project, whatever the order they were opened in.
        assertEquals(foo, SourceLinks.find(frame, dir).file());
        assertEquals(otherFoo, SourceLinks.find(frame, other).file());
        assertEquals(otherFoo, SourceLinks.find(frame, other.resolve("src")).file());
        // A build of no open project: the first that has the class.
        assertEquals(foo, SourceLinks.find(frame, dir.getParent()).file());
        assertEquals(foo, SourceLinks.find(frame, null).file());

        // A project opened since is seen, and the innermost project around the build comes first.
        open.add(inner);
        assertEquals(nestedFoo, SourceLinks.find(frame, nested).file());
        assertEquals(otherFoo, SourceLinks.find(frame, other).file());
        assertEquals(List.of(inner, second, first), SourceLinks.nearestFirst(List.of(first, second, inner), nested));
        // One closed is not looked in.
        open.remove(second);
        open.remove(inner);
        assertEquals(foo, SourceLinks.find(frame, other).file());
    }

    @Test
    public void theTextReachesTheConsoleAroundItsLinks() {
        Recorder console = new Recorder();
        String text = "Compiling 2 source files\n"
                + foo + ":3: error: ';' expected\n"
                + "    int x\n"
                + spaced + ":1: warning: unused\n"
                + "2 problems\n";
        SourceLinks.append(console, dir, text, OutputKind.ERROR);
        assertEquals(text, console.text());
        assertEquals(List.of(
                "Compiling 2 source files\n",
                "{" + foo + ":3}",
                ": error: ';' expected\n    int x\n",
                "{" + spaced + ":1}",
                ": warning: unused\n2 problems\n"), console.calls);
        assertEquals(List.of(OutputKind.ERROR, OutputKind.ERROR, OutputKind.ERROR, OutputKind.ERROR, OutputKind.ERROR),
                console.kinds);

        // Text with no link is appended as it comes, a part of a line too.
        Recorder plain = new Recorder();
        SourceLinks.append(plain, dir, "Building", OutputKind.NORMAL);
        SourceLinks.append(plain, dir, "", OutputKind.NORMAL);
        SourceLinks.append(plain, dir, "...\n\n", OutputKind.MUTED);
        assertEquals(List.of("Building", "...\n\n"), plain.calls);

        // A link at the very start and at the very end.
        Recorder edges = new Recorder();
        SourceLinks.append(edges, dir, foo + ":3", OutputKind.NORMAL);
        assertEquals(List.of("{" + foo + ":3}"), edges.calls);
    }

    /**
     * A link opens the editor where its line is in the file as the editor has it - in the
     * encoding of the file, a line break one character -, and reads the file off the thread
     * it is followed on.
     */
    @Test
    public void aLinkOpensTheEditorAtItsPlaceOffTheThreadItIsFollowedOn() throws Exception {
        Path source = dir.resolve("Crlf.java");
        Files.write(source, "// caf\u00e9\r\ntwo\r\nthree\r\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        LocalFileSystem files = new LocalFileSystem();
        files.setRootDirectory(dir.toFile());
        FileObject file = files.getRoot().getFileObject("Crlf.java");
        assertEquals("// caf\u00e9\ntwo\n".length() + 2, SourceLinks.offsetIn(file, 3, 3));

        List<Object> opened = new java.util.concurrent.CopyOnWriteArrayList<>();
        java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        ContentManager editors = (ContentManager) java.lang.reflect.Proxy.newProxyInstance(
                ContentManager.class.getClassLoader(), new Class<?>[] {ContentManager.class}, (proxy, method, args) -> {
                    if (method.getName().equals("openFile") && args.length == 3) {
                        opened.add(args[0]);
                        opened.add(args[1]);
                        opened.add(Thread.currentThread());
                        done.countDown();
                    }
                    return null;
                });

        SourceLinks.open(editors, () -> file, 3, 3);
        assertTrue(done.await(20, java.util.concurrent.TimeUnit.SECONDS));
        assertEquals(file, opened.get(0));
        assertEquals("// caf\u00e9\ntwo\n".length() + 2, opened.get(1));
        assertNotSame("read off the thread the link is followed on", Thread.currentThread(), opened.get(2));

        // A file whose lines end with a carriage return alone, as the editor reads those too.
        Files.write(dir.resolve("Cr.java"), "one\rtwo\rthree\r".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        files.refresh(false);
        assertEquals("one\ntwo\n".length() + 2, SourceLinks.offsetIn(files.getRoot().getFileObject("Cr.java"), 3, 3));
    }

    /** Of the links followed while the file of one is read, the last is the one that opens. */
    @Test
    public void theLastLinkFollowedIsTheOneThatOpens() throws Exception {
        Files.writeString(dir.resolve("First.java"), "first\n");
        Files.writeString(dir.resolve("Last.java"), "last\n");
        LocalFileSystem files = new LocalFileSystem();
        files.setRootDirectory(dir.toFile());
        FileObject first = files.getRoot().getFileObject("First.java");
        FileObject last = files.getRoot().getFileObject("Last.java");
        List<Object> opened = new java.util.concurrent.CopyOnWriteArrayList<>();
        java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        ContentManager editors = (ContentManager) java.lang.reflect.Proxy.newProxyInstance(
                ContentManager.class.getClassLoader(), new Class<?>[] {ContentManager.class}, (proxy, method, args) -> {
                    if (method.getName().equals("openFile") && args.length == 3) {
                        opened.add(args[0]);
                        if (args[0].equals(last)) {
                            done.countDown();
                        }
                    }
                    return null;
                });
        java.util.concurrent.CountDownLatch reading = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch followed = new java.util.concurrent.CountDownLatch(1);

        // The first is being read when the others are followed; the second never starts.
        SourceLinks.open(editors, () -> {
            reading.countDown();
            try {
                followed.await(20, java.util.concurrent.TimeUnit.SECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
            return first;
        }, 1, 0);
        assertTrue(reading.await(20, java.util.concurrent.TimeUnit.SECONDS));
        SourceLinks.open(editors, () -> {
            opened.add("the second was read");
            return first;
        }, 1, 0);
        SourceLinks.open(editors, () -> last, 1, 0);
        followed.countDown();

        assertTrue(done.await(20, java.util.concurrent.TimeUnit.SECONDS));
        assertEquals(List.of(last), opened);
    }

    /**
     * What a line asks of the disk is asked once for a burst of lines: the answer of a moment
     * ago is given again, for a short while and for the paths asked last.
     */
    @Test
    public void whatWasFoundOutAMomentAgoIsNotAskedAgain() throws Exception {
        long[] now = {0};
        List<String> asked = new ArrayList<>();
        Recent<String, Boolean> recent = new Recent<>(2, 1_000, () -> now[0]);
        java.util.function.Function<String, Boolean> find = key -> {
            asked.add(key);
            return key.startsWith("a") ? Boolean.TRUE : null;
        };

        assertEquals(Boolean.TRUE, recent.get("a", find));
        assertEquals(Boolean.TRUE, recent.get("a", find));
        assertNull(recent.get("b", find));
        assertNull("no answer is an answer", recent.get("b", find));
        assertEquals(List.of("a", "b"), asked);
        // For a short while only: the build writes files too.
        now[0] = 999_999_999L;
        recent.get("a", find);
        assertEquals(2, asked.size());
        now[0] = 1_000_000_000L;
        recent.get("a", find);
        assertEquals(List.of("a", "b", "a"), asked);
        // Only so many are kept, the ones asked last: "b" goes for "c".
        recent.get("c", find);
        recent.get("a", find);
        recent.get("b", find);
        assertEquals(List.of("a", "b", "a", "c", "b"), asked);
        recent.clear();
        recent.get("b", find);
        assertEquals(6, asked.size());

        // A file that comes to be is a link once the answer of before is old: at once, forgotten.
        Path late = dir.resolve("Late.java");
        assertNull(SourceLinks.find(late + ":1: error: x\n", dir));
        Files.writeString(late, "class Late {\n}\n");
        assertNull("for a moment still", SourceLinks.find(late + ":1: error: x\n", dir));
        SourceLinks.forgetRecent();
        assertNotNull(SourceLinks.find(late + ":1: error: x\n", dir));
    }

    @Test
    public void aPlaceIsAnOffsetInTheTextOfItsFile() {
        String text = "one\ntwo\n\nfour";
        assertEquals(0, SourceLinks.offset(text, 1, 0));
        assertEquals(4, SourceLinks.offset(text, 2, 0));
        assertEquals(4, SourceLinks.offset(text, 2, 1));
        assertEquals(6, SourceLinks.offset(text, 2, 3));
        assertEquals("the end of a line shorter than the column", 7, SourceLinks.offset(text, 2, 40));
        assertEquals(8, SourceLinks.offset(text, 3, 5));
        assertEquals(9, SourceLinks.offset(text, 4, 0));
        assertEquals("the end of a text with fewer lines", 13, SourceLinks.offset(text, 9, 0));
        assertEquals(0, SourceLinks.offset("", 1, 1));
    }
}
