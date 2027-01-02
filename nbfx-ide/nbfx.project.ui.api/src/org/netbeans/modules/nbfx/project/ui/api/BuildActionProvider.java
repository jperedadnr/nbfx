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
package org.netbeans.modules.nbfx.project.ui.api;

import java.nio.file.Path;
import java.util.List;
import org.openide.util.Lookup;

/**
 * Service provider interface for the build/run commands of a project type, mirroring the original
 * {@code org.netbeans.spi.project.ActionProvider}: a project type declares the commands it supports
 * and how to run them, instead of the build runner hard-coding the tool.
 *
 * <p>Register implementations with {@code @ServiceProvider(service = BuildActionProvider.class)}.
 * The {@code projectTypeId} matches the id of the project's {@link ProjectKindProvider}.</p>
 *
 * @since 1.0
 */
public interface BuildActionProvider {

    /** The project-kind id this provider serves (see {@link ProjectKindProvider#id()}). */
    String projectTypeId();

    /**
     * The commands this provider supports, from the constants in {@link BuildCommands}. Mirrors
     * {@code ActionProvider.getSupportedActions()}.
     */
    String[] getSupportedActions();

    /**
     * Whether {@code command} can be invoked. Mirrors {@code ActionProvider.isActionEnabled()};
     * defaults to {@code true} for any supported command.
     */
    default boolean isActionEnabled(String command) {
        return true;
    }

    /**
     * The command line to run {@code command} in {@code dir}, or {@code null} when this provider does
     * not support it. Used as the fallback when {@link #start} returns {@code null}.
     */
    List<String> commandLine(Path dir, String command);

    /**
     * Starts {@code command} in-process, streaming output to {@code output} and reporting progress to
     * {@code progress}. Returns a handle to cancel the running build, or {@code null} to fall back to
     * {@link #commandLine(Path, String)} (the CLI runner).
     */
    default BuildExecution start(Path dir, String command, BuildOutput output, BuildProgress progress) {
        return null;
    }

    /**
     * What a line the tool of {@link #commandLine} wrote to its output stream is, so the CLI runner
     * can show it in its colour: the tool's own way of naming a step or reporting its result. The
     * lines of the error stream are errors without asking. Defaults to
     * {@link BuildOutput.Kind#NORMAL}. Called on the thread reading the process.
     *
     * @param line a line of the tool's output, without its line break and without the escape
     *             sequences of a tool that colours its output
     * @return the kind of the line, never {@code null}
     * @since 1.1
     */
    default BuildOutput.Kind lineKind(String line) {
        return BuildOutput.Kind.NORMAL;
    }

    /**
     * What the tool is given to run {@code command} in {@code dir}, as the user would type it
     * after the tool's name - goals, tasks or targets, with their options -: what
     * <em>Re-run with Different Parameters</em> offers to change, and {@link #startWith} takes
     * back. Defaults to the {@linkplain #commandLine command line} of the command without its
     * first word, the tool. The runner calls this off the user interface thread: it may read the
     * project.
     *
     * @return the arguments, or {@code null} when the command has none to change
     * @since 1.3
     */
    default List<String> arguments(Path dir, String command) {
        List<String> commandLine = commandLine(dir, command);
        return commandLine == null || commandLine.isEmpty() ? null : List.copyOf(commandLine.subList(1, commandLine.size()));
    }

    /**
     * Starts the tool in {@code dir} with {@code arguments}, what the user made of the
     * {@linkplain #arguments arguments} of a command, streaming output to {@code output} and
     * reporting progress to {@code progress}, as {@link #start} does for a command. Returns a
     * handle to cancel the running build, or {@code null} - the default - for the runner to run
     * the tool as a process: the first word of the command line of
     * {@link BuildCommands#BUILD}, followed by the arguments.
     *
     * @since 1.3
     */
    default BuildExecution startWith(Path dir, List<String> arguments, BuildOutput output, BuildProgress progress) {
        return null;
    }

    /**
     * Starts {@code command} in {@code dir} with {@code arguments} in the place of its own
     * {@linkplain #arguments arguments}: what the user made of them, for the same command. What
     * the command has besides its arguments - steps that run before it, an environment, another
     * folder to run in, as a project may map it - is what it has when {@link #start} runs it:
     * only the arguments are other. Defaults to {@link #startWith(Path, List, BuildOutput,
     * BuildProgress)}, for a tool whose commands are their arguments and nothing else.
     *
     * @return a handle to cancel the running build, or {@code null} for the runner to run the
     *         tool as a process with the arguments
     * @since 1.3
     */
    default BuildExecution startWith(Path dir, String command, List<String> arguments, BuildOutput output,
            BuildProgress progress) {
        return startWith(dir, arguments, output, progress);
    }

    /**
     * How to show the settings of the tool for the project at {@code dir}: what the
     * <em>Build Tool Settings</em> action of the build's console runs, on the user interface
     * thread. Defaults to the properties of the project, where a project type has the panels of
     * its tool, shown by the {@link ProjectPropertiesDisplayer} of the default lookup; a tool with
     * settings of its own returns how to show those.
     *
     * @return what shows the settings, or {@code null} when there is nothing to show them
     * @since 1.3
     */
    default Runnable settings(Path dir) {
        ProjectPropertiesDisplayer displayer = Lookup.getDefault().lookup(ProjectPropertiesDisplayer.class);
        return displayer == null || dir == null || !displayer.canShow(dir) ? null : () -> displayer.show(dir);
    }

    /**
     * Whether {@link #start} runs {@code command} as processes started from the command line -
     * through the build module's process runner - or leaves it to that runner by starting
     * nothing itself, and does not run it inside the IDE. What runs as a process can run on a
     * terminal: the Run of such a project type is given the terminal of the application to
     * run in, where the program reads what is typed, and the output this provider is handed is
     * then that terminal. The default implementation says no: the command runs as it did, in
     * the Output window.
     *
     * @since 1.5
     */
    default boolean runsAsProcesses(String command) {
        return false;
    }
}
