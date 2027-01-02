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
import org.junit.Test;
import org.netbeans.api.nbfx.execution.ExecutionDescriptor;
import org.netbeans.api.nbfx.execution.ExecutionHandle;
import org.netbeans.api.nbfx.execution.ExecutionOutput;
import org.netbeans.api.nbfx.execution.ExecutionService;
import org.openide.util.Lookup;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.junit.Assume.assumeTrue;

/**
 * A process on a pseudo-console of Windows: that it has a console, of the size asked; that what
 * is written is typed there; that the interrupt key interrupts; and how it ends. All but the
 * quoting of a command line runs on Windows only.
 */
public class ConPtyExecutionTest {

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

    private static final Path DIR = Path.of(System.getProperty("java.io.tmpdir")).toAbsolutePath();

    private static ExecutionService service() {
        assumeTrue("the pseudo-console of Windows", System.getProperty("os.name").toLowerCase().contains("win"));
        ExecutionService service = Lookup.getDefault().lookup(ExecutionService.class);
        assertNotNull("the platform provides the execution service", service);
        assertTrue("a Windows with pseudo-consoles", service.isPtySupported());
        return service;
    }

    private static ExecutionDescriptor cmd(String script) {
        return ExecutionDescriptor.of(List.of("cmd.exe", "/d", "/c", script), DIR).withPty(200, 24);
    }

    private static ExecutionDescriptor powershell(String script) {
        return ExecutionDescriptor.of(List.of("powershell.exe", "-NoLogo", "-NoProfile", "-Command", script), DIR).withPty(80, 24);
    }

    /** The exit value of {@code handle}, waited for so that a process that hangs fails the test. */
    private static int exit(ExecutionHandle handle) throws InterruptedException {
        CountDownLatch ended = new CountDownLatch(1);
        AtomicInteger value = new AtomicInteger(Integer.MIN_VALUE);
        handle.onExit(exit -> {
            value.set(exit);
            ended.countDown();
        });
        assertTrue("the process ends", ended.await(30, TimeUnit.SECONDS));
        return value.get();
    }

    @Test
    public void theArgumentsAreQuotedSoThatTheProgramTakesThemApartAgain() {
        assertEquals("cmd.exe /c dir", ConPtyExecution.commandLine(List.of("cmd.exe", "/c", "dir")));
        assertEquals("a \"b c\" \"\"", ConPtyExecution.commandLine(List.of("a", "b c", "")));
        assertEquals("\"say \\\"hi\\\"\"", ConPtyExecution.commandLine(List.of("say \"hi\"")));
        assertEquals("a backslash is itself where no quote follows", "C:\\dir\\file", ConPtyExecution.commandLine(List.of("C:\\dir\\file")));
        assertEquals("and doubled before the quote that closes", "\"C:\\my dir\\\\\"", ConPtyExecution.commandLine(List.of("C:\\my dir\\")));
        assertEquals("\"a\\\\\\\"b c\"", ConPtyExecution.commandLine(List.of("a\\\"b c")));
    }

    @Test
    public void theProcessHasAConsoleItsEnvironmentItsDirectoryAndItsExitValue() throws Exception {
        ExecutionService service = service();
        Output output = new Output();
        ExecutionHandle handle = service.start(cmd("echo it is %NBFX_TEST%& cd & exit 3").withEnvironment(Map.of("NBFX_TEST", "set")), output);
        assertTrue(handle.pid() > 0);
        assertEquals(3, exit(handle));
        assertFalse(handle.isRunning());
        assertTrue(output.text(), output.text().contains("it is set"));
        // As the command prompt names it: as it was given, which may be the short name of a folder, or in full.
        String said = output.text().toLowerCase();
        assertTrue(output.text(), said.contains(DIR.toString().toLowerCase())
                || said.contains(DIR.toRealPath().toString().toLowerCase()));
        assertFalse("a console has one stream", output.hadErrors());
    }

    @Test
    public void theConsoleHasTheSizeAskedAndTheSizeItIsResizedToAndWhatIsWrittenIsTyped() throws Exception {
        ExecutionService service = service();
        Output output = new Output();
        ExecutionHandle handle = service.start(powershell("Write-Host \"redirected=$([Console]::IsOutputRedirected) was=$([Console]::WindowWidth)x$([Console]::WindowHeight).\"; "
                + "$typed = [Console]::ReadLine(); "
                + "Write-Host \"typed=$typed now=$([Console]::WindowWidth)x$([Console]::WindowHeight).\""), output);
        assertTrue(output.text(), output.awaitText("redirected=False was=80x24."));
        handle.resize(100, 30);
        handle.write("hello\r");
        assertTrue(output.text(), output.awaitText("typed=hello now=100x30."));
        assertEquals(0, exit(handle));
    }

    @Test
    public void theInterruptKeyInterruptsWhatRuns() throws Exception {
        ExecutionService service = service();
        Output output = new Output();
        ExecutionHandle handle = service.start(cmd("ping -n 60 127.0.0.1"), output);
        assertTrue(output.text(), output.awaitText("127.0.0.1"));
        long before = System.currentTimeMillis();
        handle.write("\u0003");
        assertNotEquals(0, exit(handle));
        assertTrue("well before it would have ended", System.currentTimeMillis() - before < 20_000);
    }

    @Test
    public void stoppingEndsTheProcessAndTheProcessesItStarted() throws Exception {
        ExecutionService service = service();
        Output output = new Output();
        ExecutionHandle handle = service.start(cmd("ping -n 60 127.0.0.1"), output);
        assertTrue(output.text(), output.awaitText("127.0.0.1"));
        List<ProcessHandle> started = ProcessHandle.of(handle.pid()).orElseThrow().descendants().toList();
        handle.stop();
        exit(handle);
        assertEquals(handle.waitFor(), exit(handle));
        for (ProcessHandle child : started) {
            for (int i = 0; i < 50 && child.isAlive(); i++) {
                Thread.sleep(100);
            }
            assertFalse("what it started ended too", child.isAlive());
        }
    }

    @Test
    public void aProcessThatCannotStartIsAnError() {
        ExecutionService service = service();
        try {
            service.start(ExecutionDescriptor.of(List.of("no-such-program-anywhere.exe"), DIR).withPty(80, 24), new Output());
            fail("no such program");
        } catch (IOException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains("no-such-program-anywhere.exe"));
        }
    }
}
