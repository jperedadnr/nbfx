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
package org.netbeans.modules.nbfx.platform.execution;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Before;
import org.junit.Test;
import org.netbeans.api.nbfx.execution.ExecutionDescriptor;
import org.netbeans.api.nbfx.execution.ExecutionHandle;
import org.netbeans.api.nbfx.execution.ExecutionOutput;
import org.netbeans.api.nbfx.execution.ExecutionService;
import org.openide.util.Lookup;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

/**
 * A process on a pseudo-terminal, where the system has them: it finds a terminal, of the size
 * asked and of the size it is resized to, its output comes as a terminal gets it, what is
 * written is typed, and it stops and ends as any other process.
 */
public class PtyExecutionTest {

    /** An output that keeps what it is given, and can be waited on for a text. */
    private static final class Output implements ExecutionOutput {

        private final StringBuilder text = new StringBuilder();
        private boolean errors;

        @Override
        public synchronized void output(String delta) {
            text.append(delta);
            notifyAll();
        }

        @Override
        public synchronized void error(String delta) {
            errors = true;
            output(delta);
        }

        synchronized String text() {
            return text.toString();
        }

        synchronized boolean hadErrors() {
            return errors;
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

    private static final Path DIR = Path.of(System.getProperty("java.io.tmpdir"));

    private ExecutionService service;

    @Before
    public void aSystemWithPseudoTerminals() {
        service = Lookup.getDefault().lookup(ExecutionService.class);
        assertNotNull("the platform provides the execution service", service);
        assumeTrue("the pseudo-terminal of a POSIX system: that of Windows has a test of its own",
                !System.getProperty("os.name").toLowerCase().contains("win"));
        assumeTrue("needs pseudo-terminals", service.isPtySupported());
    }

    private static ExecutionDescriptor shell(String script) {
        return ExecutionDescriptor.of(List.of("/bin/sh", "-c", script), DIR).withPty(80, 24);
    }

    /**
     * Waits until the shell of {@code handle} runs {@code program}. A key typed before is the
     * shell's alone: one interrupted between two commands, with the next not started yet, may
     * note the interrupt and start it all the same, and then waits for it to end - a shell
     * goes by how the program it waits for took the interrupt, and that program never had it.
     */
    private static void awaitProgram(ExecutionHandle handle, String program) throws InterruptedException {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (System.nanoTime() < end) {
            boolean runs = ProcessHandle.of(handle.pid()).stream().flatMap(ProcessHandle::descendants)
                    // Where the system does not tell what a process runs, that the shell started one is all there is to see.
                    .anyMatch(child -> child.info().command().map(command -> command.endsWith("/" + program)).orElse(true));
            if (runs) {
                return;
            }
            Thread.sleep(20);
        }
        throw new AssertionError("the shell runs " + program);
    }

    /** The exit value of {@code handle}, waited for so that a process that hangs fails the test. */
    private static int exit(ExecutionHandle handle) throws InterruptedException {
        CountDownLatch ended = new CountDownLatch(1);
        AtomicInteger value = new AtomicInteger(Integer.MIN_VALUE);
        handle.onExit(exit -> {
            value.set(exit);
            ended.countDown();
        });
        assertTrue("the process ends", ended.await(20, TimeUnit.SECONDS));
        return value.get();
    }

    @Test
    public void theProcessFindsATerminalWhichIsItsControllingOne() throws Exception {
        Output output = new Output();
        ExecutionHandle handle = service.start(
                shell("test -t 0 && test -t 1 && test -t 2 && echo all-three; echo through > /dev/tty; echo \"$TERM\"; exit 3"),
                output);
        assertTrue(handle.pid() > 0);
        assertEquals(3, exit(handle));
        assertFalse(handle.isRunning());
        // As a terminal gets it: a line ends with a carriage return and a line feed.
        assertEquals("all-three\r\nthrough\r\nxterm-256color\r\n", output.text());
        assertFalse("a terminal is one stream", output.hadErrors());
    }

    /**
     * Also a program that never opens its terminal again has it as its controlling one: a shell
     * such as zsh needs it for its jobs, and without it the interrupt key interrupts nothing.
     * Another process asks the system which terminal the program has.
     */
    @Test
    public void aProgramThatOpensNothingHasTheTerminalAsItsControllingOne() throws Exception {
        Output output = new Output();
        ExecutionHandle handle = service.start(ExecutionDescriptor.of(List.of("sleep", "30"), DIR).withPty(80, 24), output);
        try {
            // The program has it from its start, which another process may ask about a moment early.
            String terminal = "";
            long until = System.nanoTime() + 10_000_000_000L;
            do {
                Process ps = new ProcessBuilder("ps", "-o", "tty=", "-p", Long.toString(handle.pid()))
                        .redirectErrorStream(true).start();
                terminal = new String(ps.getInputStream().readAllBytes()).strip();
                assertEquals(0, ps.waitFor());
                if (!terminal.isEmpty() && !terminal.startsWith("?")) {
                    break;
                }
                Thread.sleep(50);
            } while (System.nanoTime() < until);
            assertFalse("the terminal of the program: " + terminal, terminal.isEmpty() || terminal.startsWith("?"));
        } finally {
            handle.stop();
        }
        exit(handle);
    }

    @Test
    public void theTerminalHasTheSizeAskedAndTheSizeItIsResizedTo() throws Exception {
        Output output = new Output();
        ExecutionHandle handle = service.start(
                ExecutionDescriptor.of(List.of("/bin/sh", "-c", "stty size; read go; stty size"), DIR).withPty(132, 43),
                output);
        assertTrue(output.text(), output.awaitText("43 132\r\n"));
        handle.resize(100, 30);
        // Sizes that are none leave it as it is.
        handle.resize(0, 30);
        handle.write("go\r");
        assertEquals(0, exit(handle));
        assertTrue(output.text(), output.text().endsWith("30 100\r\n"));
        // Ended: nothing fails.
        handle.resize(80, 24);
    }

    @Test
    public void whatIsWrittenIsTypedEchoedAndReadAndTheEndOfTheInputIsTypedToo() throws Exception {
        Output output = new Output();
        ExecutionHandle handle = service.start(shell("printf 'Name: '; read name; echo \"Hello $name\"; cat; echo done"), output);
        assertTrue(output.awaitText("Name: "));
        handle.write("Du");
        handle.write("ke\r");
        // The terminal echoes what is typed, and the program answers.
        assertTrue(output.text(), output.awaitText("Name: Duke\r\nHello Duke\r\n"));
        handle.write("h\u00e9llo\r");
        assertTrue(output.text(), output.awaitText("h\u00e9llo\r\nh\u00e9llo\r\n"));
        handle.closeInput();
        assertEquals(0, exit(handle));
        assertTrue(output.text(), output.text().endsWith("done\r\n"));

        // Ended: what is written now goes nowhere, and nothing fails.
        handle.write("late\r");
        handle.closeInput();
        handle.stop();
    }

    @Test
    public void theInterruptKeyInterruptsWhatRunsInTheForeground() throws Exception {
        Output output = new Output();
        ExecutionHandle handle = service.start(shell("echo started; sleep 600; echo not-interrupted"), output);
        assertTrue(output.awaitText("started\r\n"));
        awaitProgram(handle, "sleep");
        handle.write("\u0003");
        assertTrue("ended by the signal", exit(handle) != 0);
        assertFalse(output.text(), output.text().contains("not-interrupted"));
    }

    @Test
    public void stoppingEndsTheProcessAndTheProcessesItStarted() throws Exception {
        Output output = new Output();
        ExecutionHandle handle = service.start(shell("echo started; sleep 600 & wait"), output);
        assertTrue(output.awaitText("started\r\n"));
        List<ProcessHandle> started = ProcessHandle.of(handle.pid()).orElseThrow().descendants().toList();
        assertFalse("the shell started the sleep", started.isEmpty());
        handle.stop();
        assertTrue("stopped, not ended by itself", exit(handle) != 0);
        for (ProcessHandle child : started) {
            child.onExit().get(20, TimeUnit.SECONDS);
            assertFalse(child.isAlive());
        }
    }

    @Test
    public void theProcessHasItsEnvironmentItsDirectoryAndAllItWroteBeforeItsEnd() throws Exception {
        Output output = new Output();
        ExecutionDescriptor descriptor = shell("echo \"$NBFX_PTY_TEST $TERM\"; pwd -P; i=0; while [ $i -lt 3000 ]; do echo line $i; i=$((i+1)); done")
                .withEnvironment(Map.of("NBFX_PTY_TEST", "set", "TERM", "dumb"));
        ExecutionHandle handle = service.start(descriptor, output);
        assertEquals(0, handle.waitFor());
        String text = output.text();
        assertTrue(text.substring(0, Math.min(200, text.length())),
                text.startsWith("set dumb\r\n" + DIR.toRealPath() + "\r\nline 0\r\n"));
        assertTrue(text.substring(Math.max(0, text.length() - 200)), text.endsWith("line 2999\r\n"));
    }

    @Test
    public void aProcessThatCannotStartIsAnError() {
        Output output = new Output();
        assertThrows(IOException.class, () -> service.start(
                ExecutionDescriptor.of(List.of(DIR.resolve("nbfx-no-such-executable").toString()), DIR).withPty(80, 24),
                output));
        assertThrows(IOException.class, () -> service.start(
                ExecutionDescriptor.of(List.of("/bin/sh", "-c", "echo never"), DIR.resolve("nbfx-no-such-directory"))
                        .withPty(80, 24), output));
        assertEquals("", output.text());
    }

    @Test
    public void anOutputThatFailsDoesNotStopTheProcess() throws Exception {
        CountDownLatch failed = new CountDownLatch(1);
        ExecutionHandle handle = service.start(shell("i=0; while [ $i -lt 3000 ]; do echo line $i; i=$((i+1)); done"),
                text -> {
                    failed.countDown();
                    throw new IllegalStateException("on purpose");
                });
        assertEquals(0, exit(handle));
        assertEquals(0, failed.getCount());
    }
}
