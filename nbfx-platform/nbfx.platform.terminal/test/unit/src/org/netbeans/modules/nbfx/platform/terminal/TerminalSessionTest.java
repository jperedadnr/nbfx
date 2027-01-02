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

import static org.junit.Assert.fail;
import org.netbeans.api.nbfx.execution.ExecutionHandle;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import org.netbeans.api.nbfx.execution.ExecutionDescriptor;
import org.netbeans.api.nbfx.execution.ExecutionService;
import org.openide.util.Lookup;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

/** A session keeps a screen and what runs in it together: what is written, typed, pasted and resized. */
public class TerminalSessionTest {

    private static final String ESC = "\u001B";

    /** A connection that keeps what it is asked. */
    private static final class Connected implements TerminalSession.Connection {

        final List<String> asked = new ArrayList<>();

        @Override
        public synchronized void write(String text) {
            asked.add("write " + text);
        }

        @Override
        public synchronized void resize(int columns, int rows) {
            asked.add("resize " + columns + "x" + rows);
        }

        @Override
        public synchronized void close() {
            asked.add("close");
        }
    }

    @Test
    public void whatTheProgramWritesIsOnTheScreenAndWhatItAsksIsAnswered() {
        TerminalSession session = new TerminalSession(20, 4, 10);
        Connected connected = new Connected();
        session.attach(connected);
        long before = session.revision();
        session.output("hello" + ESC + "[6n");
        assertNotEquals(before, session.revision());
        assertEquals("hello", session.read(screen -> screen.line(0).text()));
        assertEquals(List.of("write " + ESC + "[1;6R"), connected.asked);
    }

    @Test
    public void whatIsTypedPastedAndResizedGoesToTheConnection() {
        TerminalSession session = new TerminalSession(20, 4, 10);
        Connected connected = new Connected();
        // With nothing attached yet, nothing fails.
        session.type("lost");
        session.attach(connected);
        session.type("ls\r");
        session.type("");
        session.paste("one\r\ntwo\nthree");
        // Once the program asked for it, what is pasted is between its marks, and cannot end them itself.
        session.output(ESC + "[?2004h");
        session.paste("a\nb" + ESC + "[201~c");
        long before = session.revision();
        session.resize(30, 5);
        assertNotEquals(before, session.revision());
        // The same size, and no size, are not told.
        session.resize(30, 5);
        session.resize(0, 5);
        session.close();
        assertEquals(List.of("write ls\r", "write one\rtwo\rthree",
                "write " + ESC + "[200~a\rbc" + ESC + "[201~", "resize 30x5", "close"), connected.asked);
        assertEquals(30, (int) session.read(TerminalScreen::columns));
        assertEquals(5, (int) session.read(TerminalScreen::rows));
    }

    @Test
    public void aSessionThatEndedSaysSoAndTakesNothingMore() {
        TerminalSession session = new TerminalSession(40, 4, 10);
        Connected connected = new Connected();
        session.attach(connected);
        session.output("prompt$ " + ESC + "[?1049h" + ESC + "[31m" + "in an editor");
        assertFalse(session.isEnded());
        session.ended("[ended]");
        assertTrue(session.isEnded());
        // Back on the main screen, on a line of its own, in the colours of the terminal.
        assertEquals("prompt$", session.read(screen -> screen.line(0).text()));
        assertEquals("[ended]", session.read(screen -> screen.line(1).text()));
        assertEquals(CellStyle.DEFAULT_COLOR, (int) session.read(screen -> screen.line(1).foreground(0)));
        // One that ended on its main screen says so below what it shows, and not over it.
        TerminalSession plain = new TerminalSession(40, 4, 10);
        plain.output("one\r\ntwo\r\n");
        plain.ended("[ended]");
        assertEquals("one\ntwo\n[ended]\n\n", plain.read(TerminalScreen::text));
        session.type("late");
        session.resize(10, 2);
        session.close();
        assertEquals(List.of(), connected.asked);
    }

    @Test
    public void clearingForgetsWhatScrolledOffAndLeavesTheLineOfTheCursorFirst() {
        TerminalSession session = new TerminalSession(20, 4, 50);
        StringBuilder output = new StringBuilder();
        for (int i = 0; i < 10; i++) {
            output.append("line ").append(i).append("\r\n");
        }
        session.output(output + "prompt$ ls");
        assertTrue(session.read(TerminalScreen::scrollbackSize) > 0);
        long before = session.revision();
        session.clear();
        assertNotEquals(before, session.revision());
        assertEquals(0, (int) session.read(TerminalScreen::scrollbackSize));
        assertEquals("prompt$ ls\n\n\n\n", session.read(TerminalScreen::text));
        assertEquals(0, (int) session.read(TerminalScreen::cursorRow));
        assertEquals(10, (int) session.read(TerminalScreen::cursorColumn));
        // The screen of a program that took it whole is its own.
        session.output(ESC + "[?1049h" + ESC + "[2;1H" + "editor");
        session.clear();
        assertEquals("editor", session.read(screen -> screen.line(1).text()));
    }

    /** A real shell on a pseudo-terminal: what it writes is drawn, what is typed is read, and its end is told. */
    @Test
    public void aProcessRunsInASession() throws Exception {
        ExecutionService execution = Lookup.getDefault().lookup(ExecutionService.class);
        assertNotNull("the platform provides the execution service", execution);
        assumeTrue("needs pseudo-terminals", execution.isPtySupported());
        org.junit.Assume.assumeFalse("a shell of a POSIX system", System.getProperty("os.name").toLowerCase().contains("win"));
        TerminalSession session = TerminalSession.start(execution,
                ExecutionDescriptor.of(List.of("/bin/sh", "-c",
                        "stty size; printf '\\033[1;32mgreen\\033[0m\\n'; printf 'Name: '; read name; echo \"Hello $name\"; stty size"),
                        Path.of(System.getProperty("java.io.tmpdir"))),
                40, 10, 100, exit -> "[ended " + exit + "]");
        await(session, "Name:");
        assertEquals("10 40", session.read(screen -> screen.line(0).text()));
        assertEquals("green", session.read(screen -> screen.line(1).text()));
        assertEquals(CellStyle.indexed(2), (int) session.read(screen -> screen.line(1).foreground(0)));
        assertEquals(CellStyle.BOLD, (int) session.read(screen -> screen.line(1).attributes(0)));
        session.resize(50, 12);
        session.type("Duke\r");
        await(session, "[ended 0]");
        assertTrue(session.isEnded());
        String text = session.read(TerminalScreen::text);
        assertTrue(text, text.contains("Name: Duke\nHello Duke\n12 50\n[ended 0]\n"));
    }

    /** A real program on a pseudo-console of Windows: what it writes is drawn, what is typed is read, and its end is told. */
    @Test
    public void aProcessRunsInASessionOnWindows() throws Exception {
        assumeTrue("the pseudo-console of Windows", System.getProperty("os.name").toLowerCase().contains("win"));
        ExecutionService execution = Lookup.getDefault().lookup(ExecutionService.class);
        assertNotNull("the platform provides the execution service", execution);
        assertTrue("a Windows with pseudo-consoles", execution.isPtySupported());
        TerminalSession session = TerminalSession.start(execution,
                ExecutionDescriptor.of(List.of("powershell.exe", "-NoLogo", "-NoProfile", "-Command",
                        "Write-Host \"size $([Console]::WindowWidth)x$([Console]::WindowHeight)\"; "
                        + "Write-Host -ForegroundColor Green green; "
                        + "$name = Read-Host Name; Write-Host \"Hello $name\"; "
                        + "Write-Host \"size $([Console]::WindowWidth)x$([Console]::WindowHeight)\""),
                        Path.of(System.getProperty("java.io.tmpdir"))),
                40, 10, 100, exit -> "[ended " + exit + "]");
        await(session, "Name:");
        assertEquals("size 40x10", session.read(screen -> screen.line(0).text()));
        assertEquals("green", session.read(screen -> screen.line(1).text()));
        assertNotEquals("in a colour of its own", (int) session.read(screen -> screen.line(0).foreground(0)),
                (int) session.read(screen -> screen.line(1).foreground(0)));
        session.resize(50, 12);
        session.type("Duke\r");
        await(session, "[ended 0]");
        assertTrue(session.isEnded());
        String text = session.read(TerminalScreen::text);
        assertTrue(text, text.contains("Name: Duke\nHello Duke\nsize 50x12\n"));
    }

    /** The shell of a terminal on Windows: PowerShell where there is one, the one installed apart first, or else the command prompt. */
    @Test
    public void theShellOnWindowsIsPowerShellOrElseTheCommandPrompt() throws Exception {
        Path folder = java.nio.file.Files.createTempDirectory("shells");
        Path other = java.nio.file.Files.createTempDirectory("shells");
        try {
            String path = "nowhere at all" + java.io.File.pathSeparator + folder + java.io.File.pathSeparator + other;
            assertEquals(List.of("C:\\Windows\\cmd.exe"), TerminalViewProvider.windowsShell(path, "C:\\Windows\\cmd.exe"));
            assertEquals(List.of("cmd.exe"), TerminalViewProvider.windowsShell(null, null));
            java.nio.file.Files.createFile(other.resolve("powershell.exe"));
            assertEquals(List.of(other.resolve("powershell.exe").toString(), "-NoLogo", "-NoExit", "-Command", TerminalViewProvider.POWERSHELL_SAYS_ITS_FOLDER), TerminalViewProvider.windowsShell(path, "cmd.exe"));
            java.nio.file.Files.createFile(other.resolve("pwsh.exe"));
            assertEquals("wherever it is on the path", List.of(other.resolve("pwsh.exe").toString(), "-NoLogo", "-NoExit", "-Command", TerminalViewProvider.POWERSHELL_SAYS_ITS_FOLDER),
                    TerminalViewProvider.windowsShell(path, "cmd.exe"));
        } finally {
            java.nio.file.Files.deleteIfExists(other.resolve("powershell.exe"));
            java.nio.file.Files.deleteIfExists(other.resolve("pwsh.exe"));
            java.nio.file.Files.deleteIfExists(other);
            java.nio.file.Files.deleteIfExists(folder);
        }
    }

    /** The terminal of a run: its processes one after the other on the pseudo-terminal, and what the run says between them. */
    @Test
    public void theStepsOfARunFollowOneAnotherInOneTerminal() throws Exception {
        ExecutionService execution = Lookup.getDefault().lookup(ExecutionService.class);
        assumeTrue("needs pseudo-terminals", execution != null && execution.isPtySupported());
        org.junit.Assume.assumeFalse("a shell of a POSIX system", System.getProperty("os.name").toLowerCase().contains("win"));
        Path dir = Path.of(System.getProperty("java.io.tmpdir"));
        TerminalSession session = new TerminalSession(40, 10, 100);
        DefaultTerminalRun run = new DefaultTerminalRun(execution, session, true);
        run.print("$ first\n");
        ExecutionHandle first = run.start(ExecutionDescriptor.of(List.of("/bin/sh", "-c",
                "test -t 0 && echo terminal; echo $TERM_PROGRAM; printf 'Name: '; read name; echo \"Hello $name\""), dir));
        await(session, "Name:");
        session.type("Duke\r");
        assertEquals(0, first.waitFor());
        run.print("[exit 0]\n$ second\n");
        // Between two processes what is typed goes nowhere, and the next starts as large as the terminal now is.
        session.type("lost\r");
        session.resize(50, 12);
        ExecutionHandle second = run.start(ExecutionDescriptor.of(List.of("/bin/sh", "-c", "stty size; exit 3"), dir));
        assertEquals(3, second.waitFor());
        assertFalse(session.isEnded());
        run.print("[exit 3]\n");
        run.finish();
        assertTrue(session.isEnded());
        String text = session.read(TerminalScreen::text);
        assertTrue(text, text.contains("$ first\nterminal\nnbfx\nName: Duke\nHello Duke\n[exit 0]\n$ second\n12 50\n[exit 3]\n"
                + "[Press Enter to run it again.]\n"));
        // Once its tab is closed nothing more starts in it.
        run.close();
        try {
            run.start(ExecutionDescriptor.of(List.of("/bin/sh", "-c", "true"), dir));
            fail("a closed terminal starts nothing");
        } catch (IOException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains("closed"));
        }
    }

    private static void await(TerminalSession session, String expected) throws InterruptedException {
        long until = System.nanoTime() + 20_000_000_000L;
        while (!session.read(TerminalScreen::text).contains(expected)) {
            assertTrue("the terminal shows " + expected + ": " + session.read(TerminalScreen::text), System.nanoTime() < until);
            Thread.sleep(20);
        }
    }
}
