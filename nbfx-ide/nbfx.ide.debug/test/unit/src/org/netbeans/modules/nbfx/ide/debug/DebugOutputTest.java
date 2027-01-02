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
package org.netbeans.modules.nbfx.ide.debug;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.Test;
import org.netbeans.api.nbfx.execution.ExecutionDescriptor;
import org.netbeans.api.nbfx.execution.ExecutionHandle;
import org.netbeans.api.nbfx.execution.ExecutionService;
import org.netbeans.api.nbfx.output.ConsolePanel;
import org.netbeans.api.nbfx.output.ConsoleRun;
import org.openide.util.Lookup;

/** What a debuggee writes after the lines of its agent reaches its console, through a writer of the console. */
public class DebugOutputTest {

    private static final class Console implements ConsolePanel {

        private final StringBuffer text = new StringBuffer();

        @Override
        public String getName() {
            return "debug";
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

        boolean awaitText(String expected) throws InterruptedException {
            long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
            while (!text().equals(expected) && System.nanoTime() < until) {
                Thread.sleep(10);
            }
            return text().equals(expected);
        }
    }

    private static final String LISTENING = "Listening for transport dt_socket at address: 50505\n";

    @Test
    public void theLinesOfTheAgentGiveThePortAndWhatComesAfterIsInTheConsole() throws Exception {
        Console console = new Console();
        DebuggeeOutput output = new DebuggeeOutput(console);
        output.output("Picked up JAVA_TOOL_OPTIONS: address: none\n");
        // The start of the line, which came apart from its rest.
        output.output("Listening for transport dt_socket ");
        output.output("at address: 127.0.0.1:50505\n");
        assertEquals(50505, output.awaitPort());
        assertEquals("the lines of the agent are not shown", "", console.text());

        output.output("Hello\n");
        // A line that is not ended is there: the debuggee waits for its answer after it.
        output.output("Name: ");
        assertEquals("Hello\nName: ", console.text());
        output.output("Duke\n");
        // A line that looks like the agent's is the program's now.
        output.output(LISTENING);
        output.ended();
        assertEquals("Hello\nName: Duke\n" + LISTENING, console.text());
        assertEquals(50505, output.awaitPort());
    }

    @Test
    public void aDebuggeeThatEndsWithoutListeningDidNotStartAndSaysWhy() {
        DebuggeeOutput output = new DebuggeeOutput(new Console());
        output.output("Error: Could not find or load main class Missing\n");
        output.ended();
        IOException failure = assertThrows(IOException.class, output::awaitPort);
        assertTrue(failure.getMessage(), failure.getMessage().contains("Could not find or load main class Missing"));
    }

    @Test
    public void withNoConsoleTheOutputIsTakenAllTheSame() throws Exception {
        DebuggeeOutput output = new DebuggeeOutput(null);
        output.output(LISTENING);
        output.output("nobody reads this\n");
        assertEquals(50505, output.awaitPort());
    }

    /** Through the execution service, as a session starts its debuggee: errors with the output, a lone carriage return a line end. */
    @Test
    public void theOutputOfAProcessReachesTheConsoleThroughTheService() throws Exception {
        assumeTrue("needs sh", new File("/bin/sh").canExecute());
        ExecutionService execution = Lookup.getDefault().lookup(ExecutionService.class);
        assertNotNull("the platform provides the execution service", execution);
        Console console = new Console();
        DebuggeeOutput output = new DebuggeeOutput(console);
        ExecutionHandle process = execution.start(ExecutionDescriptor.of(List.of("/bin/sh", "-c",
                "echo '" + LISTENING.trim() + "'; printf '10%%\\r20%%\\r\\n'; echo oops >&2; printf 'Name: '; read name; echo \"Hello $name\""),
                Path.of(System.getProperty("java.io.tmpdir"))).withErrorsMerged(true), output);
        process.onExit(exit -> output.ended());
        assertEquals(50505, output.awaitPort());
        assertTrue(console.text(), console.awaitText("10%\n20%\noops\nName: "));
        process.write("Duke\n");
        assertEquals(0, process.waitFor());
        assertEquals("10%\n20%\noops\nName: Hello Duke\n", console.text());
    }

    /** A real JVM with the debug agent, started as a session starts it: it says where it listens, and waits there. */
    @Test
    public void aJvmWithTheDebugAgentSaysWhereItListens() throws Exception {
        ExecutionService execution = Lookup.getDefault().lookup(ExecutionService.class);
        assertNotNull("the platform provides the execution service", execution);
        Console console = new Console();
        DebuggeeOutput output = new DebuggeeOutput(console);
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        ExecutionHandle process = execution.start(ExecutionDescriptor.of(List.of(java,
                "-agentlib:jdwp=transport=dt_socket,server=y,suspend=y,address=127.0.0.1:0", "-version"),
                Path.of(System.getProperty("java.io.tmpdir"))).withErrorsMerged(true), output);
        process.onExit(exit -> output.ended());
        try {
            int port = output.awaitPort();
            assertTrue("a port: " + port, port > 0 && port < 65536);
            // Suspended until a debugger attaches: it runs, and has written nothing of its own.
            assertTrue(process.isRunning());
            assertEquals("", console.text());
        } finally {
            process.stop();
        }
        process.waitFor();
    }
}
