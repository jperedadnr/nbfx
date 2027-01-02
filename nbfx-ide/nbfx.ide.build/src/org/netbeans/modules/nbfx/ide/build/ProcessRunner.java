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
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import org.netbeans.api.nbfx.execution.ExecutionDescriptor;
import org.netbeans.api.nbfx.execution.ExecutionHandle;
import org.netbeans.api.nbfx.execution.ExecutionOutput;
import org.netbeans.api.nbfx.execution.ExecutionService;
import org.netbeans.modules.nbfx.project.ui.api.BuildInput;
import org.netbeans.modules.nbfx.project.ui.api.BuildOutput;
import org.netbeans.modules.nbfx.project.ui.api.BuildOutput.Kind;
import org.openide.util.Lookup;
import org.openide.util.NbBundle;

/**
 * Runs the processes of a build in the background, one after the other, each started through
 * the {@link ExecutionService}, and streams their output into the build's output: the error
 * stream as errors, each line of the output stream as the kind the caller gives it. The two
 * streams are read apart, so a line of one may come slightly before or after its neighbour of
 * the other.
 * <p>
 * A tool told to colour its output writes escape sequences in its lines. They go to the build's
 * output as they are, for the Output window to draw; the caller is asked for the kind of a line
 * {@linkplain #plain without them}, as it knows the line by what it says.
 * <p>
 * The output comes a line at a time, and the start of a line that is not ended yet once
 * nothing more comes for a moment, its kind then that of its own text: a process asking its
 * user something writes the question and waits on the same line. What the user answers goes to
 * the standard input of the process running then, through the {@link Control} of the run.
 *
 * @since 1.0
 */
final class ProcessRunner {

    /**
     * An escape sequence, by the rules of the Output window, so that what is asked the kind of
     * is the line as shown: a control one, {@code ESC [ ... m} and the like; a string up to its
     * terminator, such as the title of a window or a hyperlink; any other, of two or more
     * characters. One that its line cuts short is dropped as far as it goes: a string with no
     * terminator to the end of the line, or to the escape sequence that interrupts it.
     */
    private static final Pattern ESCAPE_SEQUENCE = Pattern.compile(
            "\u001B(?:\\[[ -?]*[@-~]?|[\\]PX^_][^\u0007\u001B\n]*(?:\u0007|\u001B\\\\)?|[ -/]*[0-~]?)");

    /** {@code line} without its escape sequences: what it says, however its writer coloured it. */
    static String plain(String line) {
        return line.indexOf('\u001B') < 0 ? line : ESCAPE_SEQUENCE.matcher(line).replaceAll("");
    }

    /**
     * A run that can be stopped and written to: the process running now, whether to go on to
     * the next, and the standard input of that process.
     */
    static final class Control implements BuildInput {

        private final AtomicReference<ExecutionHandle> current = new AtomicReference<>();
        private volatile boolean stopped;
        private Runnable whenStopped;

        /** The process running now is {@code process}; {@code null} between two processes and after the last. */
        void running(ExecutionHandle process) {
            current.set(process);
        }

        /**
         * Writes {@code text} to the standard input of the running process. Between two
         * processes, or with the process not reading any more, the text is lost.
         * <p>
         * The process is the one running as this is called: what was typed for a step of a
         * build that ended before it read it is lost, and is not what the next step reads.
         */
        @Override
        public void write(String text) {
            ExecutionHandle running = current.get();
            if (running != null) {
                running.write(text);
            }
        }

        /**
         * Closes the standard input of the running process: what reads it is at its end. As
         * {@link #write}, it is of the process running as this is called.
         */
        @Override
        public void end() {
            ExecutionHandle running = current.get();
            if (running != null) {
                running.closeInput();
            }
        }

        /**
         * Stops the run: the running process and the processes it started - a build tool starts
         * the compiler, the tests, the application - and no further step.
         */
        void stop() {
            Runnable told;
            synchronized (this) {
                stopped = true;
                told = whenStopped;
                whenStopped = null;
            }
            if (told != null) {
                told.run();
            }
            ExecutionHandle running = current.get();
            if (running != null) {
                running.stop();
            }
        }

        boolean isStopped() {
            return stopped;
        }

        /**
         * What to run when the run is stopped, once: now when it already is. {@code null}
         * forgets what was given before.
         */
        void onStop(Runnable action) {
            synchronized (this) {
                if (!stopped || action == null) {
                    whenStopped = action;
                    return;
                }
            }
            action.run();
        }
    }

    /** The run whose processes the current thread is resolving. */
    private static final ThreadLocal<Control> RESOLVING = new ThreadLocal<>();

    private ProcessRunner() {
    }

    /** As {@link BuildProcesses#onStop}. */
    static void onStop(Runnable action) {
        Control control = RESOLVING.get();
        if (control != null) {
            control.onStop(action);
        }
    }

    private static List<BuildProcess> resolved(Supplier<List<BuildProcess>> steps, Control control) {
        RESOLVING.set(control);
        try {
            return steps.get();
        } finally {
            RESOLVING.remove();
            control.onStop(null);
        }
    }

    /**
     * Resolves the processes of a build and runs them, in order, on a daemon thread, streaming
     * into {@code console}, the output of the build. A step that fails ends the run, and so does {@link Control#stop()}.
     *
     * @param steps    gives the processes; called on the daemon thread, as resolving them may read
     *                 the project. {@code null} from it is "no build tool", an empty list "the
     *                 project has this command disabled": either is said in the console, and so
     *                 is the reason of a {@link NothingToRunException} it throws
     * @param kinds    the kind of a line of the output stream
     * @param control  stops the run
     * @param onFinish invoked once the run is over; may be {@code null}
     */
    static void run(Supplier<List<BuildProcess>> steps, BuildOutput console, Function<String, Kind> kinds,
            Control control, Runnable onFinish) {
        Thread thread = new Thread(() -> {
            try {
                execute(resolved(steps, control), console, kinds, control);
            } catch (NothingToRunException ex) {
                // Not a failure: the project has nothing for the command, and says why.
                console.append(ex.getMessage() + "\n");
            } catch (RuntimeException ex) {
                console.append("\n[failed: " + ex + "]\n", Kind.ERROR);
            } finally {
                if (onFinish != null) {
                    onFinish.run();
                }
            }
        }, "nbfx-run");
        thread.setDaemon(true);
        thread.start();
    }

    private static void execute(List<BuildProcess> steps, BuildOutput console,
            Function<String, Kind> kinds, Control control) {
        if (steps == null) {
            console.append(NbBundle.getMessage(ProcessRunner.class, "BuildCommand.noTool") + "\n");
            return;
        }
        if (steps.isEmpty()) {
            console.append(NbBundle.getMessage(ProcessRunner.class, "BuildCommand.disabled") + "\n");
            return;
        }
        for (BuildProcess step : steps) {
            if (control.isStopped() || execute(step, console, kinds, control) != 0) {
                return;
            }
        }
    }

    /** Runs {@code step} to its end; the exit value, or -1 when it did not start or was interrupted. */
    private static int execute(BuildProcess step, BuildOutput console, Function<String, Kind> kinds,
            Control control) {
        if (console instanceof TerminalOutput terminal) {
            // On the terminal: the process writes there itself, and reads what is typed there.
            return terminal.execute(step, control);
        }
        console.append("$ " + String.join(" ", step.commandLine()) + "\n", Kind.MUTED);
        ExecutionService service = Lookup.getDefault().lookup(ExecutionService.class);
        if (service == null) {
            console.append("\n[failed to start: no execution service]\n", Kind.ERROR);
            return -1;
        }
        ExecutionHandle process = null;
        try {
            // Shown as it was asked for; started by the file a command prompt would find for it.
            process = service.start(ExecutionDescriptor.of(Programs.startable(step), step.directory())
                    .withEnvironment(step.environment()), new ExecutionOutput() {
                @Override
                public void output(String text) {
                    console.append(text, kinds.apply(plain(said(text))));
                }

                @Override
                public void error(String text) {
                    console.append(text, Kind.ERROR);
                }
            });
            control.running(process);
            if (control.isStopped()) {
                // Stopped while starting: the stop found no process to end.
                process.stop();
            }
            // Its end comes after the last of its output.
            int exit = process.waitFor();
            console.append("\n[exit " + exit + "]\n", exit == 0 ? Kind.MUTED : Kind.ERROR);
            return exit;
        } catch (IOException ex) {
            console.append("\n[failed to start: " + ex.getMessage() + "]\n", Kind.ERROR);
            return -1;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            process.stop();
            console.append("\n[interrupted]\n", Kind.ERROR);
            return -1;
        } finally {
            control.running(null);
        }
    }

    /** What {@code text} says: a line of a process without its line break, or the part of one as it came. */
    private static String said(String text) {
        return text.endsWith("\n") ? text.substring(0, text.length() - 1) : text;
    }
}
