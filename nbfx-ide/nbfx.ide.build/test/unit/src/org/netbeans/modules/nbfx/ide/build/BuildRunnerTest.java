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
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.function.BiFunction;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.netbeans.api.nbfx.output.ConsolePanel;
import org.netbeans.api.nbfx.output.ConsoleRun;
import org.netbeans.api.nbfx.output.OutputConsole;
import org.netbeans.modules.nbfx.project.ui.api.BuildActionProvider;
import org.netbeans.modules.nbfx.test.fx.EscapeSequenceVectors;
import org.netbeans.modules.nbfx.project.ui.api.ProjectPropertiesDisplayer;
import org.netbeans.modules.nbfx.project.ui.api.BuildOutput;
import org.netbeans.modules.nbfx.project.ui.api.BuildProgress;
import org.openide.util.test.MockLookup;

/**
 * Verifies what the build runner tells the console of a build: how to run it again, and its run -
 * from the build's first progress report to its finish, and no other build's.
 */
public class BuildRunnerTest {

    /** A console recording what it is told; its runs end by identity, as the contract says. */
    private static final class FakeConsole implements ConsolePanel {

        private final String name;
        final StringBuilder text = new StringBuilder();
        final List<Runnable> stops = new ArrayList<>();
        Runnable rerun;
        Runnable rerunWith;
        Runnable settings;
        Runnable currentStop;
        ConsoleRun current;
        int shown;

        FakeConsole(String name) {
            this.name = name;
        }

        @Override
        public String getName() {
            return name;
        }

        @Override
        public void append(String delta) {
            text.append(delta);
        }

        @Override
        public void clear() {
            text.setLength(0);
        }

        @Override
        public void show() {
            shown++;
        }

        @Override
        public String text() {
            return text.toString();
        }

        @Override
        public void setRerun(Runnable rerun) {
            this.rerun = rerun;
        }

        @Override
        public void setRerunWith(Runnable rerunWith) {
            this.rerunWith = rerunWith;
        }

        @Override
        public void setToolSettings(Runnable settings) {
            this.settings = settings;
        }

        @Override
        public ConsoleRun startRun(Runnable stop) {
            stops.add(stop);
            ConsoleRun[] run = new ConsoleRun[1];
            run[0] = () -> {
                if (current == run[0]) {
                    current = null;
                    currentStop = null;
                }
            };
            current = run[0];
            currentStop = stop;
            return run[0];
        }

        boolean isRunning() {
            return current != null;
        }
    }

    private final List<FakeConsole> consoles = new ArrayList<>();
    private final Map<String, FakeConsole> byId = new HashMap<>();
    private final Path dir = Path.of(System.getProperty("java.io.tmpdir"), "nbfx-build-runner-test");

    @Before
    public void installConsoles() {
        MockLookup.setInstances(outputConsole());
    }

    private OutputConsole outputConsole() {
        return (id, name) -> {
            FakeConsole console = byId.get(id);
            if (console == null) {
                console = new FakeConsole(name);
                byId.put(id, console);
                consoles.add(console);
            }
            return console;
        };
    }

    @After
    public void removeConsoles() {
        MockLookup.setInstances();
    }

    /**
     * What a line is classified by is what the Output window shows of it: the lines both read,
     * each by a reader of its own.
     */
    @Test
    public void aLineIsReadAsTheOutputWindowShowsIt() {
        for (EscapeSequenceVectors.Line line : EscapeSequenceVectors.lines()) {
            assertEquals(line.what(), line.shown(), ProcessRunner.plain(line.written()));
        }
    }

    /** The kind of a line is asked for by what the line says, not by how its tool coloured it. */
    @Test
    public void aLineIsReadWithoutItsEscapeSequences() {
        assertEquals("[INFO] BUILD SUCCESS",
                ProcessRunner.plain("[\u001B[1;34mINFO\u001B[m] \u001B[1;32mBUILD SUCCESS\u001B[m"));
        assertEquals("> Task :run", ProcessRunner.plain("\u001B[1m> Task :run\u001B[m\u001B[0K"));
        // A hyperlink around its text, ended either way, and a sequence of two characters.
        assertEquals("a link b", ProcessRunner.plain("a \u001B]8;;http://localhost/\u001B\\link\u001B]8;;\u0007 b\u001B7"));
        assertEquals("plain", ProcessRunner.plain("plain"));
        // Cut short by the end of its line, a sequence is dropped as far as it goes, as the Output window drops it.
        assertEquals("before ", ProcessRunner.plain("before \u001B]0;a title with no end"));
        assertEquals("before after", ProcessRunner.plain("before \u001B]0;title\u001B[1mafter"));
        assertEquals("cut", ProcessRunner.plain("cut\u001B[38;5"));
        assertEquals("lone", ProcessRunner.plain("lone\u001B"));
    }

    @Test
    public void aBuildIsARunOfItsConsoleFromStartToFinish() {
        List<BuildProgress> progress = new ArrayList<>();
        AtomicInteger cancels = new AtomicInteger();
        BuildRunner.run(dir, "Build app", (output, buildProgress) -> {
            progress.add(buildProgress);
            output.append("building\n");
            return () -> {
            };
        });
        FakeConsole console = consoles.get(0);
        assertEquals("the console is shown, by the runner and not by asking for it", 1, console.shown);
        assertEquals("building\n", console.text());
        assertNotNull(console.rerun);
        assertFalse("nothing runs before the build reports its start", console.isRunning());

        Runnable cancel = cancels::incrementAndGet;
        progress.get(0).start("maven", cancel);
        assertTrue(console.isRunning());
        assertSame("Stop is the build's cancel action", cancel, console.currentStop);

        // A second report is a new message of the same build, not another run with another cancel.
        progress.get(0).start("maven: compile", () -> {
        });
        assertEquals(1, console.stops.size());
        assertSame(cancel, console.currentStop);

        progress.get(0).finish();
        assertFalse(console.isRunning());
        progress.get(0).finish();
        assertFalse(console.isRunning());
    }

    @Test
    public void reRunStartsTheBuildAgainInTheSameConsole() {
        AtomicInteger starts = new AtomicInteger();
        BuildRunner.run(dir, "Build app", (output, buildProgress) -> {
            output.append("run " + starts.incrementAndGet() + "\n");
            return () -> {
            };
        });
        FakeConsole console = consoles.get(0);

        console.rerun.run();

        assertEquals(2, starts.get());
        assertEquals(1, consoles.size());
        assertEquals("the console is cleared for the new run", "run 2\n", console.text());
    }

    /** The first build reports its end after the second one started: the second is still running. */
    @Test
    public void aBuildFinishingLateDoesNotEndTheNextOne() {
        List<BuildProgress> progress = new ArrayList<>();
        BuildRunner.Starter starter = (output, buildProgress) -> {
            progress.add(buildProgress);
            return () -> {
            };
        };
        BuildRunner.run(dir, "Build app", starter);
        FakeConsole console = consoles.get(0);
        Runnable cancelA = () -> {
        };
        Runnable cancelB = () -> {
        };
        progress.get(0).start("first", cancelA);

        console.rerun.run();
        progress.get(1).start("second", cancelB);
        progress.get(0).finish();

        assertTrue(console.isRunning());
        assertSame(cancelB, console.currentStop);
        progress.get(1).finish();
        assertFalse(console.isRunning());
    }

    /** Two projects called alike: the same command name, a console each; the same project again, the same console. */
    @Test
    public void projectsWithTheSameNameGetAConsoleEach() {
        BuildRunner.Starter starter = (output, buildProgress) -> () -> {
        };
        BuildRunner.run(dir.resolve("maven").resolve("hellofx"), "Run HelloFX", starter);
        BuildRunner.run(dir.resolve("gradle").resolve("hellofx"), "Run HelloFX", starter);
        BuildRunner.run(dir.resolve("maven").resolve("hellofx"), "Run HelloFX", starter);
        BuildRunner.run(dir.resolve("maven").resolve("hellofx"), "Build HelloFX", starter);

        assertEquals(3, consoles.size());
        assertEquals("Run HelloFX", consoles.get(0).getName());
        assertEquals("Run HelloFX", consoles.get(1).getName());
        assertEquals("Build HelloFX", consoles.get(2).getName());
    }

    /**
     * The process fallback asks the project type first: it knows what the project maps the command
     * to. The tool the folder's marker files name is the fallback for a command it has no command
     * line for, and for a folder without a project type.
     */
    @Test
    public void theProjectTypesCommandLineWinsOverTheMarkerFiles() throws Exception {
        Path maven = Files.createTempDirectory("nbfx-build-runner");
        Files.writeString(maven.resolve("pom.xml"), "<project/>");
        BuildActionProvider mapped = provider(List.of("mvn", "clean", "javafx:run"));
        BuildActionProvider silent = provider(null);
        List<String> markerFiles = BuildTool.detect(maven).commandLine(maven, "run");
        assertNotNull("the folder is a Maven one by its marker file", markerFiles);

        assertEquals(List.of(new BuildProcess(List.of("mvn", "clean", "javafx:run"), maven)),
                BuildRunner.processes(maven, "run", mapped));
        assertEquals(List.of(new BuildProcess(markerFiles, maven)), BuildRunner.processes(maven, "run", silent));
        assertEquals(List.of(new BuildProcess(markerFiles, maven)), BuildRunner.processes(maven, "run", null));
        assertNull(BuildRunner.processes(Files.createTempDirectory("nbfx-no-tool"), "run", silent));
    }

    private static BuildActionProvider provider(List<String> commandLine) {
        return new BuildActionProvider() {
            @Override
            public String projectTypeId() {
                return "test";
            }

            @Override
            public String[] getSupportedActions() {
                return new String[] {"run"};
            }

            @Override
            public List<String> commandLine(Path dir, String command) {
                return commandLine;
            }
        };
    }

    /** A build run as processes: each in its folder with its environment, the next only after a success, and stoppable. */
    @Test
    public void processesRunInOrderUntilOneFails() throws Exception {
        Path dir = Files.createTempDirectory("nbfx-build-processes");
        StringBuffer text = new StringBuffer();
        CountDownLatch finished = new CountDownLatch(1);
        List<String> started = new ArrayList<>();
        BuildOutput output = new BuildOutput() {
            @Override
            public void clear() {
            }

            @Override
            public void show() {
            }

            @Override
            public void append(String delta) {
                text.append(delta);
            }
        };
        BuildProgress progress = new BuildProgress() {
            @Override
            public void start(String name, Runnable cancel) {
                started.add(name);
            }

            @Override
            public void finish() {
                finished.countDown();
            }
        };
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();

        BuildProcesses.start("steps", () -> List.of(
                new BuildProcess(List.of(java, "-version"), dir),
                new BuildProcess(List.of(java, "--no-such-option-nbfx"), dir, Map.of("NBFX_TEST", "1")),
                new BuildProcess(List.of(java, "-version"), dir)), output, progress, line -> BuildOutput.Kind.NORMAL);

        assertTrue(finished.await(60, TimeUnit.SECONDS));
        assertEquals(List.of("steps"), started);
        assertEquals("the step after the failed one does not run: " + text, 2, count(text.toString(), "$ "));
        assertTrue(text.toString(), text.indexOf("[exit 0]") >= 0);
    }

    @Test
    public void aDisabledCommandSaysSoAndRunsNothing() throws Exception {
        StringBuffer text = new StringBuffer();
        CountDownLatch finished = new CountDownLatch(1);
        BuildOutput output = new BuildOutput() {
            @Override
            public void clear() {
            }

            @Override
            public void show() {
            }

            @Override
            public void append(String delta) {
                text.append(delta);
            }
        };
        BuildProgress progress = new BuildProgress() {
            @Override
            public void start(String name, Runnable cancel) {
            }

            @Override
            public void finish() {
                finished.countDown();
            }
        };

        BuildProcesses.start("disabled", List::of, output, progress, line -> BuildOutput.Kind.NORMAL);

        assertTrue(finished.await(30, TimeUnit.SECONDS));
        assertTrue(text.toString(), text.indexOf("not available") >= 0);
        assertEquals(0, count(text.toString(), "$ "));
    }

    private static int count(String text, String part) {
        int count = 0;
        for (int at = text.indexOf(part); at >= 0; at = text.indexOf(part, at + part.length())) {
            count++;
        }
        return count;
    }

    /** Re-run With asks for the arguments of the build and runs what the user makes of them, which Re-run then repeats. */
    @Test
    public void reRunWithRunsTheArgumentsTheUserMakesOfThoseOfTheBuild() {
        List<List<String>> runs = new ArrayList<>();
        List<List<String>> offered = new ArrayList<>();
        BiFunction<String, List<String>, List<String>> dialog = RerunWith.prompt;
        try {
            BuildRunner.run(dir, "install app", List.of("clean", "install"), (arguments, output, buildProgress) -> {
                runs.add(arguments);
                return () -> {
                };
            });
            FakeConsole console = consoles.get(0);
            assertNotNull(console.rerunWith);

            RerunWith.prompt = (tool, from) -> {
                offered.add(from);
                return List.of("clean", "verify", "-DskipTests");
            };
            console.rerunWith.run();
            assertEquals(List.of(List.of("clean", "install")), offered);
            assertEquals(List.of(List.of("clean", "install"), List.of("clean", "verify", "-DskipTests")), runs);
            assertEquals("in the same console", 1, consoles.size());

            // What ran last is what runs again, and what is offered to change next.
            console.rerun.run();
            assertEquals(List.of("clean", "verify", "-DskipTests"), runs.get(2));
            RerunWith.prompt = (tool, from) -> {
                offered.add(from);
                return null;
            };
            console.rerunWith.run();
            assertEquals(List.of("clean", "verify", "-DskipTests"), offered.get(1));
            assertEquals("cancelled: nothing runs", 3, runs.size());
        } finally {
            RerunWith.prompt = dialog;
        }
    }

    /** The dialog has the properties of the build apart, a line each, from what the tool runs. */
    @Test
    public void thePropertiesOfABuildAreAskedForApartFromWhatItRuns() {
        List<String> arguments = List.of("-Dname=Duke of Java", "-Pfast", "clean", "-DskipTests", "javafx:run", "-D");
        assertEquals("-Pfast clean javafx:run -D", RerunWith.command(arguments));
        assertEquals("name=Duke of Java\nskipTests\n", RerunWith.properties(arguments));
        assertEquals(List.of("-Dname=Duke of Java", "-DskipTests", "-Pfast", "clean", "javafx:run", "-D"),
                RerunWith.arguments(RerunWith.command(arguments), RerunWith.properties(arguments)));

        assertEquals(List.of("-Djavafx.args=--mode dark", "-Dstyle.color=never", "test", "--tests", "a b"),
                RerunWith.arguments(" test --tests 'a b' ", "javafx.args=--mode dark\r\n\n  -Dstyle.color=never \n"));
        assertEquals(List.of("run"), RerunWith.arguments("run", ""));
        assertEquals(List.of(), RerunWith.arguments("", null));

        // Nothing to run is not run, but by Ant, which has a default target.
        assertTrue(RerunWith.runs("maven", "clean verify"));
        assertFalse(RerunWith.runs("maven", ""));
        assertFalse(RerunWith.runs("gradle", "   "));
        assertFalse(RerunWith.runs(null, null));
        assertTrue(RerunWith.runs("ant", ""));
        // The properties are -D for every tool: system properties, as Gradle calls them.
        assertEquals("Properties:", RerunWith.message("RerunWith.properties", "maven"));
        assertEquals("System Properties:", RerunWith.message("RerunWith.properties", "gradle"));
        assertEquals("Properties:", RerunWith.message("RerunWith.properties", null));
        assertEquals("Tasks:", RerunWith.message("RerunWith.command", "gradle"));
        assertEquals("Command:", RerunWith.message("RerunWith.command", "make"));
        assertEquals("Nothing to run: enter at least one goal", RerunWith.message("RerunWith.empty", "maven"));
        assertEquals("Nothing to run: enter at least one word", RerunWith.message("RerunWith.empty", "make"));
    }

    /** The tool of a build, for the words of the dialog, is that of its project type, or else of its marker files. */
    @Test
    public void theToolOfABuildIsThatOfItsProjectType() throws Exception {
        Path maven = Files.createTempDirectory("nbfx-build-runner");
        Files.writeString(maven.resolve("pom.xml"), "<project/>");

        assertEquals("test", BuildRunner.tool(maven, provider(null)));
        assertEquals("maven", BuildRunner.tool(maven, null));
    }

    /** A command with other arguments is, for a project type that has nothing else to say of it, the arguments. */
    @Test
    public void aCommandWithOtherArgumentsIsItsArgumentsByDefault() {
        List<List<String>> started = new ArrayList<>();
        BuildActionProvider provider = new BuildActionProvider() {
            @Override
            public String projectTypeId() {
                return "test";
            }

            @Override
            public String[] getSupportedActions() {
                return new String[] {"run"};
            }

            @Override
            public List<String> commandLine(Path dir, String command) {
                return null;
            }

            @Override
            public org.netbeans.modules.nbfx.project.ui.api.BuildExecution startWith(Path dir, List<String> arguments,
                    BuildOutput output, BuildProgress progress) {
                started.add(arguments);
                return () -> {
                };
            }
        };

        assertNotNull(provider.startWith(dir, "run", List.of("verify"), null, null));
        assertEquals(List.of(List.of("verify")), started);
        assertNull(provider(null).startWith(dir, "run", List.of("verify"), null, null));
    }

    /** A build whose starter says nothing of its arguments has none to change. */
    @Test
    public void aBuildWithoutArgumentsHasNoReRunWith() {
        BuildRunner.run(dir, "Build app", (output, buildProgress) -> () -> {
        });

        assertNotNull(consoles.get(0).rerun);
        assertNull(consoles.get(0).rerunWith);
    }

    /** The arguments of a command are the project type's, or else the tool's own; they run after the tool's name. */
    @Test
    public void theArgumentsOfACommandAreItsCommandLineWithoutTheTool() throws Exception {
        Path maven = Files.createTempDirectory("nbfx-build-runner");
        Files.writeString(maven.resolve("pom.xml"), "<project/>");
        BuildActionProvider mapped = provider(List.of("./mvnw", "clean", "javafx:run"));
        BuildActionProvider silent = provider(null);
        List<String> markerFiles = BuildTool.detect(maven).commandLine(maven, "run");

        assertEquals(List.of("clean", "javafx:run"), BuildRunner.arguments(maven, "run", mapped));
        assertEquals(markerFiles.subList(1, markerFiles.size()), BuildRunner.arguments(maven, "run", silent));
        assertEquals(markerFiles.subList(1, markerFiles.size()), BuildRunner.arguments(maven, "run", null));
        assertNull(BuildRunner.arguments(Files.createTempDirectory("nbfx-no-tool"), "run", silent));

        assertEquals("the tool is the one the project type builds with",
                List.of(new BuildProcess(List.of("./mvnw", "verify", "-DskipTests"), maven)),
                BuildRunner.processesWith(maven, List.of("verify", "-DskipTests"), mapped));
        assertEquals(List.of(new BuildProcess(List.of(markerFiles.get(0), "verify"), maven)),
                BuildRunner.processesWith(maven, List.of("verify"), null));
        assertNull(BuildRunner.processesWith(Files.createTempDirectory("nbfx-no-tool"), List.of("verify"), silent));
    }

    /** The settings of a build's tool are, unless its project type has others, the properties of the project. */
    @Test
    public void theSettingsOfAToolAreThePropertiesOfTheProject() {
        BuildActionProvider provider = provider(null);
        assertNull("nothing shows them", provider.settings(dir));

        List<Path> shown = new ArrayList<>();
        MockLookup.setInstances((ProjectPropertiesDisplayer) shown::add);
        Runnable settings = provider.settings(dir);
        assertNotNull(settings);
        settings.run();
        assertEquals(List.of(dir), shown);

        // Where there are none to show, as in a folder that is no project, there is no action.
        Path project = dir.resolve("project");
        MockLookup.setInstances(new ProjectPropertiesDisplayer() {
            @Override
            public void show(Path at) {
                shown.add(at);
            }

            @Override
            public boolean canShow(Path at) {
                return at.equals(project);
            }
        });
        assertNull(provider.settings(dir));
        assertNotNull(provider.settings(project));
        assertEquals("asking shows nothing", List.of(dir), shown);
    }

    /** Closing a project takes the re-run actions of the builds under its folder away. */
    @Test
    public void closingAProjectForgetsItsReRuns() {
        BuildRunner.Starter starter = (output, buildProgress) -> () -> {
        };
        BuildRunner.run(dir.resolve("app"), "Build app", starter);
        BuildRunner.run(dir.resolve("app").resolve("module"), "Build module", starter);
        BuildRunner.run(dir.resolve("other"), "Build other", starter);
        BuildRunner.run(dir.resolve("app"), "install app", List.of("install"), (arguments, output, buildProgress) -> () -> {
        });
        assertNotNull(consoles.get(3).rerunWith);

        Reruns.forget(dir.resolve("app"));

        assertNull(consoles.get(3).rerun);
        assertNull(consoles.get(3).rerunWith);
        assertNull(consoles.get(0).rerun);
        assertNull(consoles.get(1).rerun);
        assertNotNull(consoles.get(2).rerun);
    }

    /** Terminals that keep the runs asked of them, and what each run was told. */
    private static final class FakeTerminals implements org.netbeans.api.nbfx.terminal.TerminalService {

        boolean supported = true;
        boolean programs;
        final List<String> titles = new ArrayList<>();
        final List<Runnable> again = new ArrayList<>();
        final StringBuffer printed = new StringBuffer();
        final CountDownLatch finished = new CountDownLatch(1);

        @Override
        public boolean isSupported() {
            return supported;
        }

        @Override
        public void open(Path directory) {
        }

        @Override
        public boolean runsPrograms() {
            return supported && programs;
        }

        @Override
        public org.netbeans.api.nbfx.terminal.TerminalRun run(String id, String title, Runnable runAgain) {
            if (!supported) {
                return null;
            }
            titles.add(title);
            again.add(runAgain);
            return new org.netbeans.api.nbfx.terminal.TerminalRun() {
                @Override
                public org.netbeans.api.nbfx.execution.ExecutionHandle start(
                        org.netbeans.api.nbfx.execution.ExecutionDescriptor descriptor) throws java.io.IOException {
                    throw new java.io.IOException("nothing runs here");
                }

                @Override
                public void print(String text) {
                    printed.append(text);
                }

                @Override
                public void finish() {
                    finished.countDown();
                }
            };
        }
    }

    /**
     * Run goes where the user has their programs, a terminal or the Output window, and to the
     * place told when one is; anything else that is run stays in the Output window.
     */
    @Test
    public void aRunGoesToATerminalOrToTheOutputWindowAsToldOrAsTheUserHasIt() throws Exception {
        FakeTerminals terminals = new FakeTerminals();
        MockLookup.setInstances(outputConsole(), terminals);
        assertTrue(BuildRunner.canRunInTerminal(dir));
        assertFalse("the user has their programs in the Output window", BuildRunner.runsInTerminal(dir));

        BuildRunner.run(dir, "run", "Run demo");
        assertEquals(1, consoles.size());
        assertEquals(List.of(), terminals.titles);

        // Told to: in a terminal, named as its console would be, and with no console of its own.
        BuildRunner.run(dir, "run", "Run other", true);
        assertEquals(List.of("Run other"), terminals.titles);
        assertEquals(1, consoles.size());
        // There is no build tool in this folder: the terminal says so, and the run finishes there.
        assertTrue(terminals.finished.await(30, TimeUnit.SECONDS));
        assertTrue(terminals.printed.toString(), terminals.printed.length() > 0);
        // Enter in the terminal runs it again, there.
        terminals.again.get(0).run();
        assertEquals(List.of("Run other", "Run other"), terminals.titles);

        // The user has their programs in a terminal: Run goes there, unless told otherwise.
        terminals.programs = true;
        assertTrue(BuildRunner.runsInTerminal(dir));
        BuildRunner.run(dir, "run", "Run third");
        assertEquals(List.of("Run other", "Run other", "Run third"), terminals.titles);
        BuildRunner.run(dir, "run", "Run fourth", false);
        assertEquals(3, terminals.titles.size());
        assertEquals(2, consoles.size());
        // Run again from that console stays in the Output window.
        consoles.get(1).rerun.run();
        assertEquals(3, terminals.titles.size());
        // A build is no program of the user: the Output window, whatever is told.
        BuildRunner.run(dir, "build", "Build demo", true);
        assertEquals(3, terminals.titles.size());
        assertEquals(3, consoles.size());

        // No terminals on this system: the Output window.
        terminals.supported = false;
        assertFalse(BuildRunner.canRunInTerminal(dir));
        assertFalse(BuildRunner.runsInTerminal(dir));
        BuildRunner.run(dir, "run", "Run fifth", true);
        assertEquals(3, terminals.titles.size());
        assertEquals(4, consoles.size());
    }
}
