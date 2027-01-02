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

import org.netbeans.api.nbfx.progress.Progress;
import org.netbeans.api.nbfx.terminal.TerminalRun;
import org.netbeans.api.nbfx.terminal.TerminalService;
import org.netbeans.api.nbfx.output.ConsolePanel;
import org.netbeans.api.nbfx.output.ConsoleRun;
import org.netbeans.api.nbfx.output.OutputConsole;
import org.netbeans.api.nbfx.output.ConsoleInput;
import org.netbeans.api.nbfx.output.OutputKind;
import org.netbeans.modules.nbfx.project.ui.api.BuildActionProvider;
import org.netbeans.modules.nbfx.project.ui.api.BuildCommands;
import org.netbeans.modules.nbfx.project.ui.api.BuildExecution;
import org.netbeans.modules.nbfx.project.ui.api.BuildInput;
import org.netbeans.modules.nbfx.project.ui.api.BuildOutput;
import org.netbeans.modules.nbfx.project.ui.api.BuildProgress;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import java.util.function.Function;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.openide.util.Lookup;
import org.openide.util.NbBundle;

/**
 * Runs a build action for a project directory. It first asks the project-type
 * {@link BuildActionProvider} to run the command in-process (streaming to the Fx console); when the
 * provider does not support in-process execution, it falls back to the CLI runner. Shared by the
 * Build menu command and the navigator context menu.
 *
 * @since 1.0
 */
public final class BuildRunner {

    private static final Logger LOG = Logger.getLogger(BuildRunner.class.getName());

    private BuildRunner() {
    }

    /**
     * How an in-process build is started once its console and progress exist; see
     * {@link #run(Path, String, Starter)}.
     *
     * @since 1.0
     */
    @FunctionalInterface
    public interface Starter {

        /** Starts the build, streaming to {@code output} and reporting to {@code progress}; {@code null} when it cannot. */
        BuildExecution start(BuildOutput output, BuildProgress progress);
    }

    /**
     * Runs an in-process build that is not one of the {@code BuildCommands} - a Maven goal picked
     * in the Navigator - in the console {@code consoleName}, cleared and shown first, with
     * cancellable progress: what {@link #run(Path, String, String)} does for a command, without the
     * CLI fallback.
     * <p>
     * The console keeps {@code starter} for its <em>Re-run</em> action until the console or the
     * project of {@code dir} is closed, so the starter should hold what names the build - the
     * folder, the goals - and not the project's own objects.
     *
     * @since 1.0
     */
    public static void run(Path dir, String consoleName, Starter starter) {
        if (dir == null) {
            return;
        }
        OutputConsole output = Lookup.getDefault().lookup(OutputConsole.class);
        if (output == null) {
            LOG.warning("No OutputConsole service; build output cannot be shown");
            return;
        }
        ConsolePanel console = output.console(consoleId(dir, consoleName), consoleName);
        console.clear();
        console.show();
        // What the starter runs is its own: there are no arguments to offer to change.
        Reruns.set(console, dir, () -> run(dir, consoleName, starter), settings(BuildActions.providerFor(dir), dir));
        Progress progress = Lookup.getDefault().lookup(Progress.class);
        try {
            if (starter.start(output(console, dir), progress(progress, consoleName, console)) == null) {
                console.append(NbBundle.getMessage(BuildRunner.class, "BuildCommand.noTool") + "\n");
            }
        } catch (RuntimeException | LinkageError t) {
            LOG.log(Level.WARNING, "In-process build failed", t);
            console.append("\n[in-process build failed: " + t + "]\n");
        }
    }

    public static void run(Path dir, String command, String consoleName) {
        run(dir, command, consoleName, dir != null && BuildCommands.RUN.equals(command) && runsInTerminal(dir));
    }

    /**
     * Whether the Run of the project in {@code dir} can run in a terminal of the application:
     * there are terminals on this system, and the project type runs it as processes. Its tool
     * run inside the IDE has no terminal to run on.
     *
     * @since 1.2
     */
    public static boolean canRunInTerminal(Path dir) {
        if (dir == null) {
            return false;
        }
        TerminalService terminals = Lookup.getDefault().lookup(TerminalService.class);
        if (terminals == null || !terminals.isSupported()) {
            return false;
        }
        BuildActionProvider provider = BuildActions.providerFor(dir);
        try {
            return provider == null || provider.runsAsProcesses(BuildCommands.RUN);
        } catch (RuntimeException | LinkageError ex) {
            LOG.log(Level.WARNING, "No answer from " + provider.getClass().getName(), ex);
            return false;
        }
    }

    /**
     * Whether the Run of the project in {@code dir} runs in a terminal when nothing says where:
     * it {@linkplain #canRunInTerminal can}, and the user has their programs there and not in
     * the Output window.
     *
     * @since 1.2
     */
    public static boolean runsInTerminal(Path dir) {
        TerminalService terminals = Lookup.getDefault().lookup(TerminalService.class);
        return terminals != null && terminals.runsPrograms() && canRunInTerminal(dir);
    }

    /**
     * Runs {@code command} as {@link #run(Path, String, String)} does, in the place told and not
     * the one the user has their programs in: with {@code terminal}, a Run that
     * {@linkplain #canRunInTerminal can} runs in a terminal of the application; without, or for
     * any other command, in the Output window. Running it again - from its console, or with
     * Enter in its terminal - runs it in the same place.
     *
     * @since 1.2
     */
    public static void run(Path dir, String command, String consoleName, boolean terminal) {
        if (dir == null) {
            return;
        }
        OutputConsole output = Lookup.getDefault().lookup(OutputConsole.class);
        if (output == null) {
            LOG.warning("No OutputConsole service; build output cannot be shown");
            return;
        }
        BuildActionProvider provider = BuildActions.providerFor(dir);
        if (terminal && runInTerminal(dir, command, consoleName, provider)) {
            return;
        }
        ConsolePanel console = output.console(consoleId(dir, consoleName), consoleName);
        console.clear();
        console.show();
        // Re-run asks for the project's build action again: it holds the folder and the command only.
        Object build = Reruns.set(console, dir, () -> run(dir, command, consoleName, false), settings(provider, dir));
        offerArguments(console, build, dir, consoleName, command, tool(dir, provider),
                () -> arguments(dir, command, provider));

        Progress progress = Lookup.getDefault().lookup(Progress.class);
        LOG.info(() -> "Build " + command + " in " + dir + " via "
                + (provider == null ? "CLI" : provider.getClass().getName()));
        if (provider != null) {
            try {
                BuildExecution execution = provider.start(dir, command,
                        output(console, dir), progress(progress, consoleName, console));
                if (execution != null) {
                    return;
                }
                LOG.info(() -> provider.getClass().getName() + " has no in-process executor; using CLI");
            } catch (Throwable t) {
                LOG.log(Level.WARNING, "In-process build failed; falling back to CLI", t);
                console.append("\n[in-process build failed: " + t + "]\n");
            }
        }
        runCli(dir, consoleName, console, progress, provider, () -> processes(dir, command, provider));
    }

    /**
     * Runs the Run of a project in a terminal of the application, where the program reads what
     * is typed and draws as at a command line - the Output window stays the home of builds.
     * Only what runs as processes can: a project type that runs its tool inside the IDE keeps
     * the Output window, and so does every run where the application has no terminal.
     *
     * @return whether the run was started there
     */
    private static boolean runInTerminal(Path dir, String command, String consoleName, BuildActionProvider provider) {
        if (!BuildCommands.RUN.equals(command)) {
            return false;
        }
        boolean processes;
        try {
            processes = provider == null || provider.runsAsProcesses(command);
        } catch (RuntimeException | LinkageError ex) {
            LOG.log(Level.WARNING, "No answer from " + provider.getClass().getName(), ex);
            return false;
        }
        TerminalService terminals = processes ? Lookup.getDefault().lookup(TerminalService.class) : null;
        TerminalRun terminal = terminals == null ? null
                : terminals.run(consoleId(dir, consoleName), consoleName, () -> run(dir, command, consoleName, true));
        if (terminal == null) {
            return false;
        }
        TerminalOutput output = new TerminalOutput(terminal);
        Progress progress = Lookup.getDefault().lookup(Progress.class);
        LOG.info(() -> "Run in " + dir + " in a terminal via "
                + (provider == null ? "CLI" : provider.getClass().getName()));
        if (provider != null) {
            try {
                if (provider.start(dir, command, output, terminalProgress(progress, output)) != null) {
                    return true;
                }
            } catch (Throwable t) {
                LOG.log(Level.WARNING, "The project type did not start the run; falling back to CLI", t);
                output.append("\n[failed: " + t + "]\n", BuildOutput.Kind.ERROR);
            }
        }
        ProcessRunner.Control control = new ProcessRunner.Control();
        Progress.Handle handle = progress == null ? null : progress.start(consoleName, control::stop);
        ProcessRunner.run(() -> processes(dir, command, provider), output, text -> BuildOutput.Kind.NORMAL, control, () -> {
            output.finish();
            if (handle != null) {
                handle.finish();
            }
        });
        return true;
    }

    /**
     * The progress of a run in a terminal: it can be cancelled from the status bar from its
     * first report to its finish, which also finishes the run in the terminal. What is typed
     * goes to the process through the terminal, and not through the input of the run.
     */
    private static BuildProgress terminalProgress(Progress progress, TerminalOutput output) {
        return new BuildProgress() {
            private Progress.Handle handle;
            private boolean started;

            @Override
            public synchronized void start(String displayName, Runnable cancel) {
                if (started) {
                    if (handle != null) {
                        handle.setMessage(displayName);
                    }
                    return;
                }
                started = true;
                if (progress != null) {
                    handle = progress.start(displayName, cancel);
                }
            }

            @Override
            public synchronized void finish() {
                if (started) {
                    started = false;
                    output.finish();
                }
                if (handle != null) {
                    handle.finish();
                    handle = null;
                }
            }
        };
    }

    /**
     * How a build is started with arguments once its console and progress exist; see
     * {@link #run(Path, String, List, ArgumentsStarter)}.
     *
     * @since 1.1
     */
    @FunctionalInterface
    public interface ArgumentsStarter {

        /**
         * Starts the build tool with {@code arguments}, streaming to {@code output} and reporting
         * to {@code progress}; {@code null} when it cannot.
         */
        BuildExecution start(List<String> arguments, BuildOutput output, BuildProgress progress);
    }

    /**
     * Runs a build tool with {@code arguments} as {@code starter} starts it - a goal or a task
     * picked in the Navigator, by the tool that listed it - in the console {@code consoleName},
     * cleared and shown first, with cancellable progress. The console's <em>Re-run</em> runs the
     * same arguments again and its <em>Re-run with Different Parameters</em> asks the user to
     * change them and gives {@code starter} what they make of them. The console keeps
     * {@code starter} as {@link #run(Path, String, Starter)} keeps its own. Called on the user
     * interface thread.
     *
     * @since 1.1
     */
    public static void run(Path dir, String consoleName, List<String> arguments, ArgumentsStarter starter) {
        runWith(dir, consoleName, arguments, java.util.Objects.requireNonNull(starter, "starter"), null);
    }

    /**
     * Runs the build tool of the project in {@code dir} with {@code arguments} - goals, tasks or
     * targets and their options, as after the tool's name on a command line - in the console
     * {@code consoleName}, cleared and shown first, with cancellable progress. The project type
     * {@linkplain BuildActionProvider#startWith starts} them, or else the tool runs as a process.
     * <p>
     * The console's <em>Re-run</em> runs the same arguments again and its <em>Re-run with
     * Different Parameters</em> asks the user to change them: this is what that action runs.
     * Called on the user interface thread.
     *
     * @since 1.1
     */
    public static void run(Path dir, String consoleName, List<String> arguments) {
        runWith(dir, consoleName, arguments, null, null);
    }

    /**
     * Runs {@code arguments}: as {@code starter} starts them, or without one as the project type
     * does or else as a process. With {@code command}, they are what the user made of the
     * arguments of that command, and the project type runs the command with them: what it has
     * besides its arguments stays.
     */
    private static void runWith(Path dir, String consoleName, List<String> arguments, ArgumentsStarter starter,
            String command) {
        if (dir == null) {
            return;
        }
        OutputConsole output = Lookup.getDefault().lookup(OutputConsole.class);
        if (output == null) {
            LOG.warning("No OutputConsole service; build output cannot be shown");
            return;
        }
        List<String> with = List.copyOf(arguments);
        ConsolePanel console = output.console(consoleId(dir, consoleName), consoleName);
        console.clear();
        console.show();
        BuildActionProvider provider = BuildActions.providerFor(dir);
        Object build = Reruns.set(console, dir, () -> runWith(dir, consoleName, with, starter, command),
                settings(provider, dir));
        Reruns.setRerunWith(console, build, RerunWith.action(tool(dir, provider), with,
                changed -> runWith(dir, consoleName, changed, starter, command)));

        Progress progress = Lookup.getDefault().lookup(Progress.class);
        if (starter != null) {
            try {
                if (starter.start(with, output(console, dir), progress(progress, consoleName, console)) == null) {
                    console.append(NbBundle.getMessage(BuildRunner.class, "BuildCommand.noTool") + "\n");
                }
            } catch (RuntimeException | LinkageError t) {
                LOG.log(Level.WARNING, "In-process build failed", t);
                console.append("\n[in-process build failed: " + t + "]\n");
            }
            return;
        }
        LOG.info(() -> "Build with " + with + " in " + dir + " via "
                + (provider == null ? "CLI" : provider.getClass().getName()));
        if (provider != null) {
            try {
                BuildOutput to = output(console, dir);
                BuildProgress reporting = progress(progress, consoleName, console);
                BuildExecution execution = command == null
                        ? provider.startWith(dir, with, to, reporting)
                        : provider.startWith(dir, command, with, to, reporting);
                if (execution != null) {
                    return;
                }
            } catch (Throwable t) {
                LOG.log(Level.WARNING, "In-process build failed; falling back to CLI", t);
                console.append("\n[in-process build failed: " + t + "]\n");
            }
        }
        runCli(dir, consoleName, console, progress, provider, () -> processesWith(dir, with, provider));
    }

    /**
     * The settings action of the console of a build in {@code dir}: what its project type gives.
     * A provider that fails has none.
     */
    private static Runnable settings(BuildActionProvider provider, Path dir) {
        try {
            return provider == null ? null : provider.settings(dir);
        } catch (RuntimeException | LinkageError ex) {
            LOG.log(Level.WARNING, "No settings from " + provider.getClass().getName(), ex);
            return null;
        }
    }

    /**
     * Gives {@code console} its <em>Re-run with Different Parameters</em> action once the
     * arguments of its build are known: a project type may read the project to tell them, so they
     * are asked for off the user interface thread, while the build runs.
     */
    private static void offerArguments(ConsolePanel console, Object build, Path dir, String consoleName,
            String command, String tool, Supplier<List<String>> arguments) {
        Thread thread = new Thread(() -> {
            List<String> found;
            try {
                found = arguments.get();
            } catch (RuntimeException | LinkageError ex) {
                LOG.log(Level.WARNING, "No arguments for the build in " + dir, ex);
                return;
            }
            if (found != null) {
                Reruns.setRerunWith(console, build,
                        RerunWith.action(tool, found, changed -> runWith(dir, consoleName, changed, null, command)));
            }
        }, "nbfx-build-arguments");
        thread.setDaemon(true);
        thread.start();
    }

    /**
     * The build tool of {@code dir}, by the id of its project type - {@code maven},
     * {@code gradle}, {@code ant} -: that of {@code provider}, or else the tool the folder's
     * marker files name. For the words the tool has for what it runs.
     */
    static String tool(Path dir, BuildActionProvider provider) {
        return provider != null ? provider.projectTypeId() : BuildTool.detect(dir).name().toLowerCase(java.util.Locale.ROOT);
    }

    /**
     * What the build tool is given to run {@code command} in {@code dir}: what {@code provider},
     * the project type, says, or else the command line of the tool the folder's marker files
     * name, without the tool. {@code null} when neither has any.
     */
    static List<String> arguments(Path dir, String command, BuildActionProvider provider) {
        List<String> arguments = provider == null ? null : provider.arguments(dir, command);
        if (arguments == null) {
            List<String> commandLine = BuildTool.detect(dir).commandLine(dir, command);
            if (commandLine != null && !commandLine.isEmpty()) {
                arguments = commandLine.subList(1, commandLine.size());
            }
        }
        return arguments == null ? null : List.copyOf(arguments);
    }

    /**
     * The process that runs the tool of {@code dir} with {@code arguments}: the tool is the first
     * word of the command line that {@code provider}, or else the folder's marker files, give for
     * a build. {@code null} when neither has one.
     */
    static List<BuildProcess> processesWith(Path dir, List<String> arguments, BuildActionProvider provider) {
        List<String> build = provider == null ? null : provider.commandLine(dir, BuildCommands.BUILD);
        if (build == null || build.isEmpty()) {
            build = BuildTool.detect(dir).commandLine(dir, BuildCommands.BUILD);
        }
        if (build == null || build.isEmpty()) {
            return null;
        }
        List<String> commandLine = new ArrayList<>(arguments.size() + 1);
        commandLine.add(build.get(0));
        commandLine.addAll(arguments);
        return List.of(new BuildProcess(commandLine, dir));
    }

    /**
     * What identifies the console of a build: its folder with its name, so that the same command
     * on two projects called alike fills two consoles, and on one project the same console again.
     */
    static String consoleId(Path dir, String consoleName) {
        return dir.toAbsolutePath().normalize() + "\n" + consoleName;
    }

    /**
     * The console the builds named {@code consoleName} in {@code dir} write to, or {@code null}
     * without the output service: for whoever follows the output of a build it starts here.
     */
    public static ConsolePanel console(Path dir, String consoleName) {
        OutputConsole output = Lookup.getDefault().lookup(OutputConsole.class);
        return output == null ? null : output.console(consoleId(dir, consoleName), consoleName);
    }

    /**
     * The CLI fallback: run {@code processes}, the command line the project type gives, or else
     * that of the tool the folder's marker files name. It is resolved on the thread that runs it,
     * not here on the user interface thread: a project type may read the project for it.
     */
    private static void runCli(Path dir, String consoleName, ConsolePanel console, Progress progress,
            BuildActionProvider provider, Supplier<List<BuildProcess>> processes) {
        ProcessRunner.Control control = new ProcessRunner.Control();
        Progress.Handle handle = progress == null ? null : progress.start(consoleName, control::stop);
        ConsoleRun run = console.startRun(control::stop, input(control));
        // The project type knows how its tool names its steps and reports its result.
        Function<String, BuildOutput.Kind> kinds = provider == null ? text -> BuildOutput.Kind.NORMAL : provider::lineKind;
        ProcessRunner.run(processes, output(console, dir), kinds, control, () -> {
            run.finish();
            if (handle != null) {
                handle.finish();
            }
        });
    }

    /**
     * The process that runs {@code command} in {@code dir}: the command line of {@code provider},
     * the project type, which knows the project's own settings for the command; without a
     * provider, or for a command it has no command line for, the plain command line of the tool
     * the folder's marker files name. {@code null} when neither has one.
     */
    static List<BuildProcess> processes(Path dir, String command, BuildActionProvider provider) {
        List<String> commandLine = provider == null ? null : provider.commandLine(dir, command);
        if (commandLine == null) {
            commandLine = BuildTool.detect(dir).commandLine(dir, command);
        }
        return commandLine == null ? null : List.of(new BuildProcess(commandLine, dir));
    }

    /** What the console of a build gives the user's input to: {@code input}, or {@code null} for a build that reads none. */
    private static ConsoleInput input(BuildInput input) {
        if (input == null) {
            return null;
        }
        return new ConsoleInput() {
            @Override
            public void write(String text) {
                input.write(text);
            }

            @Override
            public void end() {
                input.end();
            }
        };
    }

    private static OutputKind outputKind(BuildOutput.Kind kind) {
        return switch (kind) {
            case ERROR -> OutputKind.ERROR;
            case WARNING -> OutputKind.WARNING;
            case SUCCESS -> OutputKind.SUCCESS;
            case MUTED -> OutputKind.MUTED;
            case NORMAL -> OutputKind.NORMAL;
        };
    }

    /**
     * The output of a build in {@code dir}, into {@code console}: the places in source files it
     * names - a compiler error, the frame of a stack trace - are {@linkplain SourceLinks links}.
     */
    private static BuildOutput output(ConsolePanel console, Path dir) {
        // The projects its stack frames are looked for in, taken now: this is the user interface
        // thread, and the thread that reads the output is not to wait for it.
        SourceLinks.watchProjects();
        return new BuildOutput() {
            @Override
            public void clear() {
                console.clear();
            }

            @Override
            public void show() {
                console.show();
            }

            @Override
            public void append(String text) {
                SourceLinks.append(console, dir, text, OutputKind.NORMAL);
            }

            @Override
            public void append(String text, Kind kind) {
                SourceLinks.append(console, dir, text, outputKind(kind));
            }
        };
    }

    /**
     * The progress of an in-process build, which is also the build's run in {@code console}: the
     * build can be stopped from the Output window with the cancel action it first reports, the one
     * its progress handle has, from that first report to its finish. A build reports its progress
     * more than once - a new message - without becoming another run, and finishing ends this
     * build's run only: the console may be running the next build by then.
     */
    static BuildProgress progress(Progress progress, String name, ConsolePanel console) {
        return new BuildProgress() {
            private ConsoleRun run;
            private Progress.Handle handle;

            @Override
            public void start(String displayName, Runnable cancel) {
                start(displayName, cancel, null);
            }

            @Override
            public synchronized void start(String displayName, Runnable cancel, BuildInput input) {
                if (run != null) {
                    if (handle != null) {
                        handle.setMessage(displayName);
                    }
                    return;
                }
                run = console.startRun(cancel, input(input));
                if (progress != null) {
                    handle = progress.start(displayName, cancel);
                }
            }

            @Override
            public synchronized void finish() {
                if (run != null) {
                    run.finish();
                    run = null;
                }
                if (handle != null) {
                    handle.finish();
                    handle = null;
                }
            }
        };
    }
}
