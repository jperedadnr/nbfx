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
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;
import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.IntConsumer;
import org.junit.Test;
import org.netbeans.api.nbfx.execution.ExecutionHandle;
import org.netbeans.modules.nbfx.project.ui.api.BuildOutput;

/**
 * Verifies what the process runner does for a process that talks to its user: the question it
 * writes without ending the line is shown while it waits, and what is written to the run is what
 * it reads.
 */
public class ProcessRunnerTest {

    /** A build output that keeps what is appended, and can be waited on for a text. */
    private static final class Output implements BuildOutput {

        private final StringBuilder text = new StringBuilder();

        @Override
        public void clear() {
        }

        @Override
        public void show() {
        }

        @Override
        public synchronized void append(String delta) {
            text.append(delta);
            notifyAll();
        }

        synchronized String text() {
            return text.toString();
        }

        /** Waits until the output has {@code expected}; whether it does. */
        synchronized boolean awaitText(String expected) throws InterruptedException {
            long end = System.currentTimeMillis() + 20_000;
            while (text.indexOf(expected) < 0) {
                long left = end - System.currentTimeMillis();
                if (left <= 0) {
                    return false;
                }
                wait(left);
            }
            return true;
        }
    }

    private static void assumeShell() {
        assumeTrue("needs sh", new File("/bin/sh").canExecute());
    }

    private static CountDownLatch run(String script, Output output, ProcessRunner.Control control) {
        CountDownLatch finished = new CountDownLatch(1);
        Path dir = Path.of(System.getProperty("java.io.tmpdir"));
        ProcessRunner.run(() -> List.of(new BuildProcess(List.of("/bin/sh", "-c", script), dir)), output,
                line -> BuildOutput.Kind.NORMAL, control, finished::countDown);
        return finished;
    }

    @Test
    public void aProcessReadsWhatIsWrittenToItsRun() throws Exception {
        assumeShell();
        Output output = new Output();
        ProcessRunner.Control control = new ProcessRunner.Control();
        CountDownLatch finished = run("printf '%s: ' Name; read name; echo \"Hello $name\"; printf '%s: ' Again; read again; echo \"Bye $again\"",
                output, control);

        // The question is there while the process waits for its answer: its line is not ended.
        // Its command line, which the output starts with, does not have the question as it is asked.
        assertTrue(output.awaitText("Name: "));
        assertTrue(output.text(), output.text().endsWith("\nName: "));
        control.write("Duke\n");
        assertTrue(output.awaitText("Name: Hello Duke\nAgain: "));
        assertTrue(output.text(), output.text().endsWith("Again: "));
        control.write("Du");
        control.write("chess\n");
        assertTrue(output.awaitText("Again: Bye Duchess\n"));
        assertTrue(finished.await(20, TimeUnit.SECONDS));
        assertTrue(output.text(), output.text().endsWith("Bye Duchess\n\n[exit 0]\n"));

        // The run is over: what is written now goes nowhere, and nothing fails.
        control.write("late\n");
        control.end();
    }

    /** A running process that keeps what it is asked. */
    private static final class Running implements ExecutionHandle {

        final List<String> asked = new ArrayList<>();

        @Override
        public long pid() {
            return 1;
        }

        @Override
        public boolean isRunning() {
            return true;
        }

        @Override
        public void write(String text) {
            asked.add("write " + text);
        }

        @Override
        public void closeInput() {
            asked.add("close");
        }

        @Override
        public void stop() {
            asked.add("stop");
        }

        @Override
        public int waitFor() {
            return 0;
        }

        @Override
        public void onExit(IntConsumer listener) {
        }
    }

    /**
     * What is typed for a step of a build is that step's: it goes to the process running as it
     * is typed, and between two steps to no one. What a step that ended did not read is lost
     * with it, as the execution service gives up what waits for a process that ended.
     */
    @Test
    public void whatIsWrittenIsForTheProcessRunningThen() {
        ProcessRunner.Control control = new ProcessRunner.Control();
        Running first = new Running();
        Running second = new Running();

        // Before the first step there is no one to write to, nor to stop.
        control.write("too early\n");
        control.end();
        control.running(first);
        control.write("for the first\n");
        control.end();
        // Between the two steps there is no one to write to.
        control.running(null);
        control.write("for no one\n");
        control.end();
        control.running(second);
        control.write("for the second\n");
        assertFalse(control.isStopped());
        control.stop();

        assertEquals(List.of("write for the first\n", "close"), first.asked);
        assertEquals(List.of("write for the second\n", "stop"), second.asked);
        assertTrue(control.isStopped());
    }

    /** A run that is stopped goes no further: the running step is ended, and the next is not started. */
    @Test
    public void aStoppedRunDoesNotStartItsNextStep() throws Exception {
        assumeShell();
        Output output = new Output();
        ProcessRunner.Control control = new ProcessRunner.Control();
        CountDownLatch finished = new CountDownLatch(1);
        Path dir = Path.of(System.getProperty("java.io.tmpdir"));
        ProcessRunner.run(() -> List.of(
                new BuildProcess(List.of("/bin/sh", "-c", "echo first; sleep 600 & wait"), dir),
                new BuildProcess(List.of("/bin/sh", "-c", "echo second"), dir)),
                output, line -> BuildOutput.Kind.NORMAL, control, finished::countDown);
        assertTrue(output.awaitText("\nfirst\n"));
        control.stop();
        assertTrue(finished.await(20, TimeUnit.SECONDS));
        assertFalse(output.text(), output.text().contains("second"));
        assertTrue(output.text(), output.text().contains("\n[exit "));
    }

    /** A run with nothing to run says why, as it was told, and one with no steps that the command is disabled. */
    @Test
    public void aRunWithNothingToRunSaysWhy() throws Exception {
        Output output = new Output();
        CountDownLatch finished = new CountDownLatch(1);
        ProcessRunner.run(() -> {
            throw new NothingToRunException("An aggregator builds nothing to run.");
        }, output, line -> BuildOutput.Kind.NORMAL, new ProcessRunner.Control(), finished::countDown);
        assertTrue(finished.await(20, TimeUnit.SECONDS));
        assertEquals("An aggregator builds nothing to run.\n", output.text());

        Output disabled = new Output();
        CountDownLatch over = new CountDownLatch(1);
        ProcessRunner.run(List::of, disabled, line -> BuildOutput.Kind.NORMAL, new ProcessRunner.Control(), over::countDown);
        assertTrue(over.await(20, TimeUnit.SECONDS));
        assertTrue(disabled.text(), disabled.text().contains("its configuration disables it"));
        assertFalse(disabled.text(), disabled.text().contains("failed"));
    }

    /** A run stopped while what gives its processes waits tells it so, and runs none of them. */
    @Test
    public void aRunStoppedWhileItsProcessesAreResolvedEndsTheWait() throws Exception {
        Output output = new Output();
        ProcessRunner.Control control = new ProcessRunner.Control();
        CountDownLatch waiting = new CountDownLatch(1);
        CountDownLatch told = new CountDownLatch(1);
        CountDownLatch finished = new CountDownLatch(1);
        Path dir = Path.of(System.getProperty("java.io.tmpdir"));
        ProcessRunner.run(() -> {
            BuildProcesses.onStop(told::countDown);
            waiting.countDown();
            try {
                assertTrue(told.await(20, TimeUnit.SECONDS));
            } catch (InterruptedException ex) {
                throw new IllegalStateException(ex);
            }
            BuildProcesses.onStop(null);
            return List.of(new BuildProcess(List.of(dir.resolve("nbfx-no-such-executable").toString()), dir));
        }, output, line -> BuildOutput.Kind.NORMAL, control, finished::countDown);
        assertTrue(waiting.await(20, TimeUnit.SECONDS));
        control.stop();
        assertTrue(finished.await(20, TimeUnit.SECONDS));
        assertEquals("nothing was started, and nothing failed", "", output.text());

        // Stopped already: told at once. And on another thread than the one that resolves: nothing.
        CountDownLatch late = new CountDownLatch(1);
        CountDownLatch over = new CountDownLatch(1);
        ProcessRunner.run(() -> {
            BuildProcesses.onStop(late::countDown);
            return List.of();
        }, new Output(), line -> BuildOutput.Kind.NORMAL, control, over::countDown);
        assertTrue(over.await(20, TimeUnit.SECONDS));
        assertEquals(0, late.getCount());
        BuildProcesses.onStop(() -> {
            throw new AssertionError("no build is resolved on this thread");
        });
    }

    /** The environment and the errors of a step, and a step that cannot start. */
    @Test
    public void aStepHasItsEnvironmentItsErrorsAndItsFailureToStart() throws Exception {
        assumeShell();
        Output output = new Output();
        CountDownLatch finished = new CountDownLatch(1);
        Path dir = Path.of(System.getProperty("java.io.tmpdir"));
        ProcessRunner.run(() -> List.of(
                new BuildProcess(List.of("/bin/sh", "-c", "echo \"$NBFX_RUN_TEST\"; echo oops >&2"), dir,
                        Map.of("NBFX_RUN_TEST", "set")),
                new BuildProcess(List.of(dir.resolve("nbfx-no-such-executable").toString()), dir),
                new BuildProcess(List.of("/bin/sh", "-c", "echo never"), dir)),
                output, line -> BuildOutput.Kind.NORMAL, new ProcessRunner.Control(), finished::countDown);
        assertTrue(finished.await(20, TimeUnit.SECONDS));
        String text = output.text();
        assertTrue(text, text.contains("\nset\n"));
        assertTrue(text, text.contains("oops\n"));
        assertTrue(text, text.contains("\n[exit 0]\n"));
        assertTrue(text, text.contains("\n[failed to start: "));
        assertFalse(text, text.contains("never\n"));
    }

    @Test
    public void theEndOfTheInputEndsWhatReadsIt() throws Exception {
        assumeShell();
        Output output = new Output();
        ProcessRunner.Control control = new ProcessRunner.Control();
        CountDownLatch finished = run("echo ready; cat; echo done", output, control);
        assertTrue(output.awaitText("\nready\n"));
        control.write("one\n");
        assertTrue(output.awaitText("\none\n"));
        control.end();
        assertTrue(output.awaitText("\ndone\n"));
        assertTrue(finished.await(20, TimeUnit.SECONDS));
    }

    @Test
    public void linesEndAsTheirWriterEndsThem() throws Exception {
        assumeShell();
        Output output = new Output();
        CountDownLatch finished = run("printf 'one\\r\\ntwo\\rthree\\n\\nlast'", output, new ProcessRunner.Control());
        assertTrue(finished.await(20, TimeUnit.SECONDS));
        String text = output.text();
        assertEquals(text, "one\ntwo\nthree\n\nlast\n\n[exit 0]\n", text.substring(text.indexOf('\n') + 1));
    }

    /** A terminal that runs its processes on a pseudo-terminal and keeps all that is written on it. */
    private static final class Terminal implements org.netbeans.api.nbfx.terminal.TerminalRun {

        private final StringBuilder written = new StringBuilder();
        private boolean finished;

        @Override
        public ExecutionHandle start(org.netbeans.api.nbfx.execution.ExecutionDescriptor descriptor) throws java.io.IOException {
            return org.openide.util.Lookup.getDefault().lookup(org.netbeans.api.nbfx.execution.ExecutionService.class)
                    .start(descriptor.withPty(80, 24), text -> {
                        synchronized (this) {
                            written.append(text);
                        }
                    });
        }

        @Override
        public synchronized void print(String text) {
            written.append(text);
        }

        @Override
        public synchronized void finish() {
            finished = true;
        }

        synchronized String written() {
            return written.toString().replace("\r", "");
        }

        synchronized boolean isFinished() {
            return finished;
        }
    }

    /** With a terminal for its output, a run starts its processes there: they have a terminal, and the run says what it runs and how it ended. */
    @Test
    public void theStepsOfARunInATerminalRunOnItOneAfterTheOther() throws Exception {
        assumeShell();
        org.netbeans.api.nbfx.execution.ExecutionService execution
                = org.openide.util.Lookup.getDefault().lookup(org.netbeans.api.nbfx.execution.ExecutionService.class);
        assumeTrue("needs pseudo-terminals", execution != null && execution.isPtySupported());
        Path dir = Path.of(System.getProperty("java.io.tmpdir"));
        Terminal terminal = new Terminal();
        TerminalOutput output = new TerminalOutput(terminal);
        CountDownLatch finished = new CountDownLatch(1);
        ProcessRunner.run(() -> List.of(
                new BuildProcess(List.of("/bin/sh", "-c", "test -t 0 && test -t 1 && echo on a terminal"), dir),
                new BuildProcess(List.of("/bin/sh", "-c", "echo $GREETING; exit 4"), dir, Map.of("GREETING", "hello")),
                new BuildProcess(List.of("/bin/sh", "-c", "echo never"), dir)),
                output, line -> BuildOutput.Kind.NORMAL, new ProcessRunner.Control(), () -> {
                    output.finish();
                    finished.countDown();
                });
        assertTrue(finished.await(20, TimeUnit.SECONDS));
        assertTrue(terminal.isFinished());
        String faint = "\u001B[2m";
        String red = "\u001B[31m";
        String plain = "\u001B[0m";
        assertEquals(faint + "$ /bin/sh -c test -t 0 && test -t 1 && echo on a terminal" + plain + "\n"
                + "on a terminal\n"
                + faint + "\n[exit 0]" + plain + "\n"
                + faint + "$ /bin/sh -c echo $GREETING; exit 4" + plain + "\n"
                + "hello\n"
                + red + "\n[exit 4]" + plain + "\n", terminal.written());
    }
}
