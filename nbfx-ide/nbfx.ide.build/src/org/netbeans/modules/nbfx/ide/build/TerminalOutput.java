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

import java.io.IOException;
import org.netbeans.api.nbfx.execution.ExecutionDescriptor;
import org.netbeans.api.nbfx.execution.ExecutionHandle;
import org.netbeans.api.nbfx.terminal.TerminalRun;
import org.netbeans.modules.nbfx.project.ui.api.BuildOutput;

/**
 * The output of a run that is a terminal: its processes run on the pseudo-terminal, where they
 * read what is typed and draw as at a command line, and what the run itself has to say - the
 * command, how it ended - is written between them. The {@link ProcessRunner} knows it from the
 * output of a build, whose lines it reads one by one.
 */
final class TerminalOutput implements BuildOutput {

    private static final String ESC = "\u001B";
    /** How a terminal is told to write faint, in red, and as before. */
    private static final String MUTED = ESC + "[2m";
    private static final String ERROR = ESC + "[31m";
    private static final String PLAIN = ESC + "[0m";

    private final TerminalRun terminal;

    TerminalOutput(TerminalRun terminal) {
        this.terminal = terminal;
    }

    /** A terminal starts empty, and is shown as its run starts. */
    @Override
    public void clear() {
    }

    @Override
    public void show() {
    }

    @Override
    public void append(String text) {
        terminal.print(text);
    }

    @Override
    public void append(String text, Kind kind) {
        if (text == null || text.isEmpty()) {
            return;
        }
        String colour = kind == Kind.MUTED ? MUTED : kind == Kind.ERROR ? ERROR : null;
        if (colour == null) {
            terminal.print(text);
            return;
        }
        // The colour ends before the end of the line: a terminal would otherwise paint the next in it.
        String ending = text.endsWith("\n") ? "\n" : "";
        terminal.print(colour + text.substring(0, text.length() - ending.length()) + PLAIN + ending);
    }

    /** The run is over: nothing more starts in its terminal. */
    void finish() {
        terminal.finish();
    }

    /**
     * Runs {@code step} in the terminal to its end; the exit value, or -1 when it did not start
     * or was interrupted.
     */
    int execute(BuildProcess step, ProcessRunner.Control control) {
        append("$ " + String.join(" ", step.commandLine()) + "\n", Kind.MUTED);
        ExecutionHandle process = null;
        try {
            // Shown as it was asked for; started by the file a command prompt would find for it.
            process = terminal.start(ExecutionDescriptor.of(Programs.startable(step), step.directory())
                    .withEnvironment(step.environment()));
            control.running(process);
            if (control.isStopped()) {
                // Stopped while starting: the stop found no process to end.
                process.stop();
            }
            int exit = process.waitFor();
            append("\n[exit " + exit + "]\n", exit == 0 ? Kind.MUTED : Kind.ERROR);
            return exit;
        } catch (IOException ex) {
            append("\n[failed to start: " + ex.getMessage() + "]\n", Kind.ERROR);
            return -1;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            process.stop();
            append("\n[interrupted]\n", Kind.ERROR);
            return -1;
        } finally {
            control.running(null);
        }
    }
}
