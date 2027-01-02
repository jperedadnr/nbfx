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

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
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

/** The execution service runs real processes: their output, their input, their stop and their end. */
public class ProcessExecutionServiceTest {

    /** An output that keeps what it is given, the errors marked, and can be waited on for a text. */
    private static final class Output implements ExecutionOutput {

        private final StringBuilder text = new StringBuilder();
        private final List<String> parts = new ArrayList<>();

        @Override
        public synchronized void output(String delta) {
            text.append(delta);
            parts.add(delta);
            notifyAll();
        }

        @Override
        public void error(String delta) {
            output("E:" + delta);
        }

        synchronized String text() {
            return text.toString();
        }

        synchronized List<String> parts() {
            return List.copyOf(parts);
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

    private static ExecutionService service() {
        ExecutionService service = Lookup.getDefault().lookup(ExecutionService.class);
        assertNotNull("the platform provides the execution service", service);
        return service;
    }

    private static ExecutionDescriptor shell(String script) {
        assumeTrue("needs sh", new File("/bin/sh").canExecute());
        return ExecutionDescriptor.of(List.of("/bin/sh", "-c", script), DIR);
    }

    /** The exit value of {@code handle}, waited for on another thread so that a process that hangs fails the test. */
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
    public void theOutputOfAProcessComesALineAtATimeAndItsEndAfterIt() throws Exception {
        Output output = new Output();
        ExecutionHandle handle = service().start(shell("echo one; echo two; exit 3"), output);
        assertTrue(handle.pid() > 0);
        assertEquals(3, handle.waitFor());
        // Ended: all it wrote is there already.
        assertEquals("one\ntwo\n", output.text());
        assertEquals(List.of("one\n", "two\n"), output.parts());
        assertFalse(handle.isRunning());
        assertEquals("a listener added after the end is told at once", 3, exit(handle));
    }

    @Test
    public void errorsComeApartUnlessMerged() throws Exception {
        Output apart = new Output();
        assertEquals(0, exit(service().start(shell("echo out; echo err >&2"), apart)));
        assertTrue(apart.text(), apart.text().contains("E:err\n"));
        assertTrue(apart.text(), apart.parts().contains("out\n"));

        Output merged = new Output();
        assertEquals(0, exit(service().start(shell("echo out; echo err >&2; echo more").withErrorsMerged(true), merged)));
        assertEquals("out\nerr\nmore\n", merged.text());
    }

    @Test
    public void linesEndAsTheirWriterEndsThemAndTheLastIsEnded() throws Exception {
        Output output = new Output();
        assertEquals(0, exit(service().start(shell("printf 'one\\r\\ntwo\\rthree\\n\\nlast'"), output)));
        assertEquals("one\ntwo\nthree\n\nlast\n", output.text());
    }

    @Test
    public void aProcessReadsWhatIsWrittenToItAndItsPromptIsShownWhileItWaits() throws Exception {
        Output output = new Output();
        ExecutionHandle handle = service().start(
                shell("printf '%s: ' Name; read name; echo \"Hello $name\"; cat; echo done"), output);
        // The question is there while the process waits for its answer: its line is not ended.
        assertTrue(output.awaitText("Name: "));
        assertEquals("Name: ", output.text());
        assertTrue(handle.isRunning());
        handle.write("Du");
        handle.write("ke\n");
        assertTrue(output.awaitText("Name: Hello Duke\n"));
        handle.write("more\n");
        assertTrue(output.awaitText("more\n"));
        handle.closeInput();
        assertEquals(0, exit(handle));
        assertTrue(output.text(), output.text().endsWith("more\ndone\n"));

        // Ended: what is written now goes nowhere, and nothing fails.
        handle.write("late\n");
        handle.closeInput();
        handle.stop();
    }

    @Test
    public void stoppingEndsTheProcessAndTheProcessesItStarted() throws Exception {
        Output output = new Output();
        ExecutionHandle handle = service().start(shell("echo started; sleep 600 & wait"), output);
        assertTrue(output.awaitText("started\n"));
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
    public void theProcessFindsWhatTheDescriptorSetsInItsEnvironmentAndRunsInItsDirectory() throws Exception {
        Output output = new Output();
        ExecutionDescriptor descriptor = shell("echo \"$NBFX_EXECUTION_TEST\"; pwd -P")
                .withEnvironment(Map.of("NBFX_EXECUTION_TEST", "set"));
        assertEquals(0, exit(service().start(descriptor, output)));
        assertEquals(List.of("set\n", DIR.toRealPath() + "\n"), output.parts());
    }

    @Test
    public void aProcessThatCannotStartIsAnError() {
        Output output = new Output();
        assertThrows(IOException.class, () -> service().start(
                ExecutionDescriptor.of(List.of(DIR.resolve("nbfx-no-such-executable").toString()), DIR), output));
        assertEquals("", output.text());
    }

    @Test
    public void anOutputThatFailsDoesNotStopTheProcess() throws Exception {
        CountDownLatch failed = new CountDownLatch(1);
        ExecutionHandle handle = service().start(shell("i=0; while [ $i -lt 2000 ]; do echo line $i; i=$((i+1)); done"),
                text -> {
                    failed.countDown();
                    throw new IllegalStateException("on purpose");
                });
        assertEquals(0, exit(handle));
        assertEquals(0, failed.getCount());
    }

    @Test
    public void theStartOfALineIsGivenOnceNothingMoreComesAndItsRestLater() {
        List<String> parts = new ArrayList<>();
        LinePump.pump(new ByteArrayInputStream("h\u00e9llo\r\nlast".getBytes(StandardCharsets.UTF_8)), parts::add);
        // A stream at its end has no more to come: the last line is given, and then ended.
        assertEquals(List.of("h\u00e9llo\n", "last", "\n"), parts);
    }
}
