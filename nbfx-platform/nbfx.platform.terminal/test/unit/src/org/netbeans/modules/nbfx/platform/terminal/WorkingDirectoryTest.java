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
package org.netbeans.modules.nbfx.platform.terminal;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/** Where the shell of a terminal is: what it says, of which machine, and what the system says of a process. */
public class WorkingDirectoryTest {

    private static final String ESC = "\u001B";

    private Path folder;

    @Before
    public void setUp() throws IOException {
        folder = Files.createTempDirectory("working dir").toRealPath();
    }

    @After
    public void tearDown() throws IOException {
        Files.deleteIfExists(folder);
    }

    @Test
    public void theFolderAShellSaysIsOfThisMachineOrOfNone() {
        String path = folder.toUri().getRawPath();
        assertEquals("a blank in the name is written as %20", folder, WorkingDirectory.reported("file://" + path, "mac.local"));
        assertEquals(folder, WorkingDirectory.reported("file://localhost" + path, "mac.local"));
        assertEquals(folder, WorkingDirectory.reported("file://Mac.local" + path, "mac.local"));
        assertEquals("the name up to its first dot", folder, WorkingDirectory.reported("file://mac" + path, "mac.local"));
        assertNull("another machine, as over ssh", WorkingDirectory.reported("file://server.example.org" + path, "mac.local"));
        assertNull("a machine not known yet is not taken for this one", WorkingDirectory.reported("file://mac" + path, ""));
        assertNull(WorkingDirectory.reported("https://example.org" + path, "mac.local"));
        assertNull("no folder here", WorkingDirectory.reported("file://" + path + "/gone", "mac.local"));
        assertNull(WorkingDirectory.reported("", "mac.local"));
        assertNull(WorkingDirectory.reported("not an address at all %", "mac.local"));
        if (System.getProperty("os.name").toLowerCase().contains("win")) {
            assertEquals("a path of Windows, as OSC 9;9 has it", folder, WorkingDirectory.reported(folder.toString(), "mac.local"));
        }
    }

    @Test
    public void theSystemTellsTheFolderOfAProcess() throws Exception {
        boolean windows = System.getProperty("os.name").toLowerCase().contains("win");
        Process sleeper = (windows ? new ProcessBuilder("ping", "-n", "30", "127.0.0.1") : new ProcessBuilder("sleep", "30"))
                .directory(folder.toFile()).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        try {
            Path told = null;
            // The process is there at once, its folder a moment later.
            for (int i = 0; i < 50 && told == null; i++) {
                told = WorkingDirectory.of(sleeper.pid());
                if (told == null) {
                    Thread.sleep(100);
                }
            }
            assertEquals(folder, told == null ? null : told.toRealPath());
        } finally {
            sleeper.destroyForcibly();
            sleeper.waitFor(5, TimeUnit.SECONDS);
        }
        assertNull("of no process", WorkingDirectory.of(0));
    }

    @Test
    public void aSessionIsWhereItsShellSaysOrWhereTheSystemSaysOrWhereItStarted() throws Exception {
        TerminalSession session = new TerminalSession(80, 24, 10);
        assertNull(session.directory());
        assertNull("nothing to ask, nothing to wait for", session.askDirectory().get(5, TimeUnit.SECONDS));
        // A process the system knows the folder of.
        Path[] system = {folder};
        session.setProcess(42, pid -> system[0]);
        assertNull("not known before it is asked", session.directory());
        assertEquals(folder, session.askDirectory().get(5, TimeUnit.SECONDS));
        assertEquals("and known from then on", folder, session.directory());
        // The system cannot tell any more: the last it said holds.
        system[0] = null;
        assertEquals(folder, session.askDirectory().get(5, TimeUnit.SECONDS));
        // What the shell says comes first, and nothing is asked then.
        Path said = Files.createTempDirectory("said").toRealPath();
        try {
            system[0] = Path.of("/");
            session.output(ESC + "]7;file://" + said.toUri().getRawPath() + ESC + "\\");
            assertEquals(said, session.directory());
            assertEquals(said, session.askDirectory().get(5, TimeUnit.SECONDS));
            // Another machine's is not a folder here: back to what the system says.
            session.output(ESC + "]7;file://elsewhere.example.org/tmp\u0007");
            assertEquals(Path.of("/"), session.askDirectory().get(5, TimeUnit.SECONDS));
        } finally {
            Files.deleteIfExists(said);
        }
    }
}
