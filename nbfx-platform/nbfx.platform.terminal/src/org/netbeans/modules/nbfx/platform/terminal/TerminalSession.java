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
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Function;
import org.netbeans.api.nbfx.execution.ExecutionDescriptor;
import org.netbeans.api.nbfx.execution.ExecutionHandle;
import org.netbeans.api.nbfx.execution.ExecutionService;

/**
 * A terminal with what runs in it: a screen, the emulator that writes on it what the program
 * writes, and the connection that takes what is typed to the program. What the program writes
 * comes on a thread of its own and the screen is drawn on another, so the session keeps the
 * screen to one at a time: every use of it goes through {@link #read} or the methods here.
 * <p>
 * A view asks {@link #revision()} whether there is something new to draw; nothing calls it.
 * <p>
 * What is pasted is sent between the two sequences of xterm's bracketed paste (mode 2004) when
 * the program asked for it.
 */
public final class TerminalSession {

    /** Where what is typed goes, and what follows the size of the terminal. */
    public interface Connection {

        /** Takes {@code text}, what was typed or what the terminal answers. It does not wait. */
        void write(String text);

        /** The terminal is now {@code columns} by {@code rows}. */
        void resize(int columns, int rows);

        /** The terminal is closed: what runs in it is to end. */
        void close();
    }

    private static final Connection NONE = new Connection() {
        @Override
        public void write(String text) {
        }

        @Override
        public void resize(int columns, int rows) {
        }

        @Override
        public void close() {
        }
    };

    private static final String ESC = "\u001B";

    private final Object lock = new Object();
    private final TerminalScreen screen;
    private final TerminalEmulator emulator;
    private Connection connection = NONE;
    /** The folder what runs here was started in; {@code null} before anything was. */
    private volatile Path directory;
    /** The process whose folder the system can be asked for; 0 with none. */
    private volatile long pid;
    /** What the system last said its folder is. */
    private volatile Path asked;
    private Function<Long, Path> system = WorkingDirectory::of;
    /** Counts what happened to the screen; only changed under the lock. */
    private volatile long revision;
    private volatile boolean ended;
    private volatile Runnable bell = () -> { };

    /** A session of {@code columns} by {@code rows} with nothing running in it yet, see {@link #attach}. */
    public TerminalSession(int columns, int rows, int scrollbackLimit) {
        screen = new TerminalScreen(columns, rows, scrollbackLimit);
        emulator = new TerminalEmulator(screen, reply -> connection.write(reply));
        emulator.setBell(() -> bell.run());
    }

    /**
     * Starts the process of {@code descriptor} on a pseudo-terminal of {@code columns} by
     * {@code rows}, in a new session that shows it. When the process ends, the session says so
     * on its screen and {@linkplain #isEnded() has ended}.
     *
     * @param ended what the screen says then, given the exit value; {@code null} to say nothing
     * @throws IOException when the process cannot be started, or the service has no pseudo-terminals
     */
    public static TerminalSession start(ExecutionService service, ExecutionDescriptor descriptor, int columns, int rows,
            int scrollbackLimit, Function<Integer, String> ended) throws IOException {
        TerminalSession session = new TerminalSession(columns, rows, scrollbackLimit);
        ExecutionHandle process;
        // What the process writes waits here until it can be answered.
        synchronized (session.lock) {
            process = service.start(descriptor.withPty(columns, rows), session::output);
            session.directory = descriptor.directory();
            session.pid = process.pid();
            session.connection = new Connection() {
                @Override
                public void write(String text) {
                    process.write(text);
                }

                @Override
                public void resize(int columns, int rows) {
                    process.resize(columns, rows);
                }

                @Override
                public void close() {
                    process.stop();
                }
            };
        }
        process.onExit(exit -> session.ended(ended == null ? null : ended.apply(exit)));
        return session;
    }

    /**
     * Starts another process in this terminal, as large as the terminal now is: what it writes
     * is drawn here and what is typed goes to it until it ends, and the terminal is then as
     * before a process ran in it, for the next one or to be {@linkplain #ended ended}.
     */
    public ExecutionHandle run(ExecutionService service, ExecutionDescriptor descriptor) throws IOException {
        ExecutionHandle process;
        Connection running;
        synchronized (lock) {
            process = service.start(descriptor.withPty(screen.columns(), screen.rows()), this::output);
            directory = descriptor.directory();
            asked = null;
            pid = process.pid();
            ExecutionHandle started = process;
            running = new Connection() {
                @Override
                public void write(String text) {
                    started.write(text);
                }

                @Override
                public void resize(int columns, int rows) {
                    started.resize(columns, rows);
                }

                @Override
                public void close() {
                    started.stop();
                }
            };
            connection = running;
        }
        process.onExit(exit -> {
            synchronized (lock) {
                if (connection == running) {
                    connection = NONE;
                }
            }
        });
        return process;
    }

    /**
     * The folder the shell of the terminal is in, as far as is known without waiting: the one it
     * said it is in (OSC 7), or else the one the system last said when {@linkplain
     * #askDirectory() asked}, or else the one its process was started in. {@code null} before a
     * process was started.
     */
    public Path directory() {
        Path reported = WorkingDirectory.reported(read(TerminalScreen::workingDirectory));
        if (reported != null) {
            return reported;
        }
        Path known = asked;
        return known != null ? known : directory;
    }

    /**
     * The folder the shell of the terminal is in now: the one it said it is in, or else what the
     * system says of its process, asked off the calling thread - a shell that was not set up to
     * say it has still gone where {@code cd} took it. It completes with {@link #directory()}
     * as it is once that is known, on another thread unless nothing was to be asked.
     */
    public CompletableFuture<Path> askDirectory() {
        long process = pid;
        if (process <= 0 || ended || WorkingDirectory.reported(read(TerminalScreen::workingDirectory)) != null) {
            return CompletableFuture.completedFuture(directory());
        }
        Function<Long, Path> ask = system;
        CompletableFuture<Path> answer = new CompletableFuture<>();
        Thread asking = new Thread(() -> {
            try {
                Path now = ask.apply(process);
                if (now != null && process == pid) {
                    asked = now;
                }
            } finally {
                answer.complete(directory());
            }
        }, "nbfx-terminal-directory");
        asking.setDaemon(true);
        asking.start();
        return answer;
    }

    /** A process whose folder is asked for with {@code system} and not of the system, for tests. */
    void setProcess(long pid, Function<Long, Path> system) {
        this.pid = pid;
        this.system = system;
    }

    /** What is typed goes to {@code connection} from now on, and the size of the terminal too. */
    public void attach(Connection connection) {
        synchronized (lock) {
            this.connection = connection == null ? NONE : connection;
        }
    }

    /** Takes {@code text}, the next of what the program wrote. Called on the thread that reads the program. */
    public void output(String text) {
        synchronized (lock) {
            emulator.write(text);
            revision++;
        }
    }

    /** What ran in the terminal has ended: nothing typed goes anywhere, and the screen says {@code message}, if any, on a line of its own. */
    public void ended(String message) {
        synchronized (lock) {
            connection = NONE;
            ended = true;
            if (message != null) {
                // Out of whatever the program left the terminal in.
                emulator.write((screen.isAlternate() ? ESC + "[?1049l" : "") + ESC + "[0m" + ESC + "[?25h"
                        + ESC + "[?1000l" + ESC + "[?1006l" + ESC + "[?1004l");
                emulator.write((screen.cursorColumn() > 0 ? "\r\n" : "") + message + "\r\n");
            }
            revision++;
        }
    }

    /**
     * Forgets what scrolled off the top and what is above the line of the cursor, which becomes
     * the first of the screen: the prompt stays, with what is typed at it. The screen of a
     * program that took it whole - an editor - is left as it is.
     */
    public void clear() {
        synchronized (lock) {
            if (screen.isAlternate()) {
                return;
            }
            int row = screen.cursorRow();
            int column = screen.cursorColumn();
            emulator.write(ESC + "[3J" + ESC + "[r" + ESC + "[H" + (row > 0 ? ESC + "[" + row + "M" : "")
                    + ESC + "[1;" + (column + 1) + "H");
            revision++;
        }
    }

    /** Whether what ran in the terminal has ended. */
    public boolean isEnded() {
        return ended;
    }

    /** Does {@code reader} with the screen, which nothing changes meanwhile, and gives what it gives. */
    public <T> T read(Function<TerminalScreen, T> reader) {
        synchronized (lock) {
            return reader.apply(screen);
        }
    }

    /** A number that is another when there is something new to draw. It can be asked from any thread. */
    public long revision() {
        return revision;
    }

    /** What rings when the program rings the bell, on the thread that reads the program. */
    public void setBell(Runnable bell) {
        this.bell = bell == null ? () -> { } : bell;
    }

    /** Sends {@code text} to the program as typed: the characters of keys, or their sequences. */
    public void type(String text) {
        if (text == null || text.isEmpty()) {
            return;
        }
        Connection to;
        synchronized (lock) {
            to = connection;
        }
        to.write(text);
    }

    /**
     * Sends {@code text} to the program as pasted: its line breaks as Enter, and between the
     * marks that tell it from what is typed when the program asked for them - a shell then
     * does not run the lines of what is pasted one by one.
     */
    public void paste(String text) {
        if (text == null || text.isEmpty()) {
            return;
        }
        String lines = text.replace("\r\n", "\r").replace('\n', '\r');
        boolean bracketed;
        Connection to;
        synchronized (lock) {
            bracketed = screen.isBracketedPaste();
            to = connection;
        }
        // A paste cannot end itself: the mark that ends one is taken out of it.
        to.write(bracketed ? ESC + "[200~" + lines.replace(ESC + "[201~", "") + ESC + "[201~" : lines);
    }

    /** Makes the terminal {@code columns} by {@code rows}, and tells the program. */
    public void resize(int columns, int rows) {
        if (columns <= 0 || rows <= 0) {
            return;
        }
        Connection to;
        synchronized (lock) {
            if (columns == screen.columns() && rows == screen.rows()) {
                return;
            }
            screen.resize(columns, rows);
            revision++;
            to = connection;
        }
        to.resize(columns, rows);
    }

    /** Closes the terminal: what runs in it is asked to end. */
    public void close() {
        Connection to;
        synchronized (lock) {
            to = connection;
        }
        to.close();
    }
}
