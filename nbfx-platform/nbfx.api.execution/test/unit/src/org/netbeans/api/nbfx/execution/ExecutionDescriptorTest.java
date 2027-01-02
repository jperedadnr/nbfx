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
package org.netbeans.api.nbfx.execution;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

/** A descriptor keeps what it was given and does not change, and the contract has its defaults. */
public class ExecutionDescriptorTest {

    private static final Path DIR = Path.of("work");

    @Test
    public void aDescriptorIsOfAProcessWithTheEnvironmentOfTheApplicationAndItsErrorsApart() {
        ExecutionDescriptor descriptor = ExecutionDescriptor.of(List.of("tool", "--flag"), DIR);
        assertEquals(List.of("tool", "--flag"), descriptor.commandLine());
        assertEquals(DIR, descriptor.directory());
        assertEquals(Map.of(), descriptor.environment());
        assertFalse(descriptor.errorsMerged());
    }

    @Test
    public void aDescriptorDoesNotChange() {
        List<String> command = new ArrayList<>(List.of("tool"));
        Map<String, String> environment = new HashMap<>(Map.of("HOME", "/home"));
        ExecutionDescriptor plain = ExecutionDescriptor.of(command, DIR);
        ExecutionDescriptor with = plain.withEnvironment(environment).withErrorsMerged(true);
        command.add("later");
        environment.put("LATER", "x");

        assertEquals(List.of("tool"), plain.commandLine());
        assertEquals(Map.of(), plain.environment());
        assertFalse(plain.errorsMerged());
        assertEquals(List.of("tool"), with.commandLine());
        assertEquals(Map.of("HOME", "/home"), with.environment());
        assertTrue(with.errorsMerged());
        assertThrows(UnsupportedOperationException.class, () -> with.commandLine().add("x"));
        assertThrows(UnsupportedOperationException.class, () -> with.environment().put("X", "x"));
    }

    @Test
    public void descriptorsOfTheSameProcessAreEqual() {
        ExecutionDescriptor one = ExecutionDescriptor.of(List.of("tool"), DIR).withEnvironment(Map.of("A", "b"));
        assertEquals(one, ExecutionDescriptor.of(List.of("tool"), DIR).withEnvironment(Map.of("A", "b")));
        assertEquals(one.hashCode(),
                ExecutionDescriptor.of(List.of("tool"), DIR).withEnvironment(Map.of("A", "b")).hashCode());
        assertNotEquals(one, one.withErrorsMerged(true));
        assertNotEquals(one, ExecutionDescriptor.of(List.of("tool", "x"), DIR).withEnvironment(Map.of("A", "b")));
    }

    @Test
    public void aDescriptorNeedsACommandAndADirectory() {
        assertThrows(IllegalArgumentException.class, () -> ExecutionDescriptor.of(List.of(), DIR));
        assertThrows(NullPointerException.class, () -> ExecutionDescriptor.of(List.of("tool"), null));
    }

    @Test
    public void aDescriptorWithAPseudoTerminalHasItsSizeAndItsErrorsMerged() {
        ExecutionDescriptor pipes = ExecutionDescriptor.of(List.of("tool"), DIR);
        assertFalse(pipes.isPty());
        assertEquals(0, pipes.ptyColumns());
        assertEquals(0, pipes.ptyRows());

        ExecutionDescriptor terminal = pipes.withPty(132, 43).withEnvironment(Map.of("A", "b"));
        assertTrue(terminal.isPty());
        assertEquals(132, terminal.ptyColumns());
        assertEquals(43, terminal.ptyRows());
        assertTrue("a terminal is one stream", terminal.errorsMerged());
        assertEquals(Map.of("A", "b"), terminal.environment());
        assertNotEquals(terminal, terminal.withPty(80, 24));
        assertEquals(terminal, pipes.withEnvironment(Map.of("A", "b")).withPty(132, 43));

        // Back on pipes, its errors are apart again, as they were asked.
        assertEquals(pipes.withEnvironment(Map.of("A", "b")), terminal.withoutPty());
        assertFalse(terminal.withoutPty().errorsMerged());
        assertTrue(terminal.withErrorsMerged(true).withoutPty().errorsMerged());
        assertThrows(IllegalArgumentException.class, () -> pipes.withPty(0, 24));
        assertThrows(IllegalArgumentException.class, () -> pipes.withPty(80, -1));
    }

    @Test
    public void aServiceHasNoPseudoTerminalsAndAHandleNoSizeUnlessTheySaySo() throws Exception {
        ExecutionHandle handle = new ExecutionHandle() {
            @Override
            public long pid() {
                return 1;
            }

            @Override
            public boolean isRunning() {
                return false;
            }

            @Override
            public void write(String text) {
            }

            @Override
            public void closeInput() {
            }

            @Override
            public void stop() {
            }

            @Override
            public int waitFor() {
                return 0;
            }

            @Override
            public void onExit(java.util.function.IntConsumer listener) {
            }
        };
        ExecutionService service = (descriptor, output) -> handle;
        assertFalse(service.isPtySupported());
        // Nothing to resize, and nothing fails.
        service.start(ExecutionDescriptor.of(List.of("tool"), DIR), text -> { }).resize(80, 24);
    }

    @Test
    public void errorsAreOutputForAnOutputThatDoesNotTellThemApart() {
        StringBuilder taken = new StringBuilder();
        ExecutionOutput output = taken::append;
        output.output("out\n");
        output.error("err\n");
        assertEquals("out\nerr\n", taken.toString());
    }
}
