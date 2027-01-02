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
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.IntConsumer;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.netbeans.api.nbfx.execution.ExecutionDescriptor;
import org.netbeans.api.nbfx.execution.ExecutionHandle;
import org.netbeans.api.nbfx.execution.ExecutionOutput;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_SHORT;

/**
 * A process running on a pseudo-terminal of its own: the leader of a new session, with the
 * terminal as its controlling one, as a program started in a terminal window is. This side
 * holds the other end of the terminal, the master: what is read from it is what the process
 * and the terminal write, and what is written to it is what is typed.
 * <p>
 * The process is started with {@code posix_spawn}, and is not one the JDK started: its end is
 * waited for here, on a thread of its own. Another thread reads the terminal until the process
 * has ended and nothing more comes - a process it left behind may still hold the terminal, and
 * is hung up on when the master is closed. The master does not block: the reader and the
 * writer wait for it a moment at a time, so that neither is caught in a call when it is closed.
 * <p>
 * All of it is POSIX (IEEE Std 1003.1): the pseudo-terminal ({@code posix_openpt},
 * {@code grantpt}, {@code unlockpt}, {@code ptsname}), the session and its controlling terminal
 * (the General Terminal Interface), and {@code posix_spawn}. The size of the terminal is set
 * with {@code TIOCSWINSZ}, which is of BSD and of Linux and was not of the standard; the
 * terminal then tells the program with {@code SIGWINCH}.
 */
final class PtyExecution implements ExecutionHandle {

    private static final Logger LOG = Logger.getLogger(PtyExecution.class.getName());
    /** How long the reader and the writer wait for the terminal before looking whether to go on, in milliseconds. */
    private static final int WAIT = 100;
    /** The end of the input, typed: Ctrl-D. */
    private static final String END_OF_INPUT = "\u0004";
    /** {@code ptsname} gives a name in memory it uses again for the next. */
    private static final Object NAMING = new Object();

    private final int pid;
    private final int master;
    private final CompletableFuture<Integer> exit = new CompletableFuture<>();
    /** The exit value once the process exited; the terminal may still have what it wrote. */
    private volatile Integer exited;
    /** Writes to the terminal, which may be full: not on the thread of the caller. Created with the first input. */
    private ExecutorService writer;
    /** Whether the master is closed: its number may be that of another file from then on. */
    private boolean closed;

    private PtyExecution(int pid, int master, ExecutionOutput output) {
        this.pid = pid;
        this.master = master;
        daemon(this::await, "nbfx-pty-wait");
        daemon(() -> read(output), "nbfx-pty-out");
    }

    private void daemon(Runnable task, String name) {
        Thread thread = new Thread(task, name + "-" + pid);
        thread.setDaemon(true);
        thread.start();
    }

    /**
     * Starts the process of {@code descriptor} on a new pseudo-terminal of its size.
     *
     * @throws IOException when there is no terminal to have, or the process cannot be started
     */
    static PtyExecution start(ExecutionDescriptor descriptor, ExecutionOutput output) throws IOException {
        if (!Posix.AVAILABLE) {
            throw new IOException("No pseudo-terminal on this system");
        }
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment errno = Posix.errnoIn(arena);
            int master = (int) Posix.POSIX_OPENPT.invoke(errno, Posix.O_RDWR | Posix.O_NOCTTY | Posix.O_CLOEXEC);
            if (master < 0) {
                throw new IOException("No pseudo-terminal: error " + Posix.errno(errno));
            }
            boolean started = false;
            try {
                String slave = slave(master, errno);
                // Held open here until the process has it: a terminal nobody has open yet has no
                // size to set, and one that its last holder closed forgets what was written to it.
                int held = (int) Posix.OPEN.invoke(errno, arena.allocateFrom(slave),
                        Posix.O_RDWR | Posix.O_NOCTTY | Posix.O_CLOEXEC, 0);
                if (held < 0) {
                    throw new IOException("The pseudo-terminal " + slave + " cannot be opened: error " + Posix.errno(errno));
                }
                int pid;
                try {
                    resize(master, descriptor.ptyColumns(), descriptor.ptyRows(), arena);
                    pid = spawn(descriptor, slave, arena);
                } finally {
                    Posix.CLOSE.invoke(held);
                }
                if ((int) Posix.FCNTL.invoke(master, Posix.F_SETFL, Posix.O_RDWR | Posix.O_NONBLOCK) < 0) {
                    LOG.fine("The pseudo-terminal blocks: reading and writing wait for it");
                }
                started = true;
                return new PtyExecution(pid, master, output);
            } finally {
                if (!started) {
                    Posix.CLOSE.invoke(master);
                }
            }
        } catch (IOException | RuntimeException | Error ex) {
            throw ex;
        } catch (Throwable ex) {
            throw new IOException(ex);
        }
    }

    /** The name of the terminal device whose master is {@code master}, made ready to be opened. */
    @SuppressWarnings("restricted")
    private static String slave(int master, MemorySegment errno) throws Throwable {
        if ((int) Posix.GRANTPT.invoke(errno, master) != 0 || (int) Posix.UNLOCKPT.invoke(errno, master) != 0) {
            throw new IOException("The pseudo-terminal cannot be opened: error " + Posix.errno(errno));
        }
        synchronized (NAMING) {
            MemorySegment name = (MemorySegment) Posix.PTSNAME.invoke(master);
            if (MemorySegment.NULL.equals(name)) {
                throw new IOException("The pseudo-terminal has no name");
            }
            return name.reinterpret(1024).getString(0);
        }
    }

    private static void resize(int master, int columns, int rows, Arena arena) throws Throwable {
        // struct winsize: rows, columns, and the size in pixels, which nothing here knows.
        MemorySegment size = arena.allocate(JAVA_SHORT, 4);
        size.setAtIndex(JAVA_SHORT, 0, (short) Math.min(rows, 0xFFFF));
        size.setAtIndex(JAVA_SHORT, 1, (short) Math.min(columns, 0xFFFF));
        Posix.IOCTL.invoke(master, Posix.TIOCSWINSZ, size);
    }

    /**
     * Starts the process as the leader of a new session, whose first terminal opened - the
     * slave, as its input - becomes its controlling terminal; its output and its errors are that
     * terminal too. It handles every signal as a program does by default, whatever this JVM
     * does with them, and has no other file of this process.
     *
     * @return the process identifier
     */
    private static int spawn(ExecutionDescriptor descriptor, String slave, Arena arena) throws Throwable {
        List<String> command = new ArrayList<>(descriptor.commandLine());
        MemorySegment actions = arena.allocate(Posix.OPAQUE);
        MemorySegment attributes = arena.allocate(Posix.OPAQUE);
        check((int) Posix.ACTIONS_INIT.invoke(actions), "file actions");
        try {
            check((int) Posix.ATTR_INIT.invoke(attributes), "attributes");
            try {
                MemorySegment device = arena.allocateFrom(slave);
                int opened = Posix.MAC
                        ? (int) Posix.ACTIONS_ADDOPEN.invoke(actions, 0, device, Posix.O_RDWR, (short) 0)
                        : (int) Posix.ACTIONS_ADDOPEN.invoke(actions, 0, device, Posix.O_RDWR, 0);
                check(opened, "open");
                check((int) Posix.ACTIONS_ADDDUP2.invoke(actions, 0, 1), "dup2");
                check((int) Posix.ACTIONS_ADDDUP2.invoke(actions, 0, 2), "dup2");
                String directory = descriptor.directory().toAbsolutePath().toString();
                if (Posix.MAC) {
                    // macOS does the file actions before it makes the session: the terminal opened
                    // above is then not the controlling one, and a program that does not open it
                    // again - zsh - is left without one: no job control, and an interrupt key that
                    // interrupts nothing. A shell opens the terminal once more, as the leader of
                    // the session this time, and becomes the command. It would say on the terminal
                    // that the command is not there: that is an error of the start, found here.
                    requireExecutable(command.get(0), descriptor);
                    command.addAll(0, List.of("/bin/sh", "-c", "exec \"$@\" 0<>\"$0\" 1>&0 2>&0", slave));
                }
                if (Posix.ACTIONS_ADDCHDIR != null) {
                    check((int) Posix.ACTIONS_ADDCHDIR.invoke(actions, arena.allocateFrom(directory)), "chdir");
                } else {
                    // An older C library: a shell changes the directory, and becomes the command.
                    command.addAll(0, List.of("/bin/sh", "-c", "cd \"$0\" && exec \"$@\"", directory));
                }
                if (Posix.ACTIONS_ADDCLOSEFROM != null) {
                    check((int) Posix.ACTIONS_ADDCLOSEFROM.invoke(actions, 3), "closefrom");
                }
                MemorySegment signals = arena.allocate(Posix.OPAQUE);
                Posix.SIGFILLSET.invoke(signals);
                check((int) Posix.ATTR_SETSIGDEFAULT.invoke(attributes, signals), "signals");
                Posix.SIGEMPTYSET.invoke(signals);
                check((int) Posix.ATTR_SETSIGMASK.invoke(attributes, signals), "signal mask");
                check((int) Posix.ATTR_SETFLAGS.invoke(attributes, (short) (Posix.SPAWN_SETSID | Posix.SPAWN_SETSIGDEF
                        | Posix.SPAWN_SETSIGMASK | Posix.SPAWN_CLOEXEC_DEFAULT)), "flags");

                MemorySegment pid = arena.allocate(JAVA_INT);
                int failed = (int) Posix.SPAWNP.invoke(pid, arena.allocateFrom(command.get(0)), actions, attributes,
                        strings(command, arena), strings(environment(descriptor), arena));
                if (failed != 0) {
                    throw new IOException("Cannot run \"" + descriptor.commandLine().get(0) + "\" in " + directory
                            + ": error " + failed + (failed == 2 ? ", No such file or directory" : ""));
                }
                return pid.get(JAVA_INT, 0);
            } finally {
                Posix.ATTR_DESTROY.invoke(attributes);
            }
        } finally {
            Posix.ACTIONS_DESTROY.invoke(actions);
        }
    }

    private static void check(int failed, String what) throws IOException {
        if (failed != 0) {
            throw new IOException("Cannot start a process on a pseudo-terminal (" + what + "): error " + failed);
        }
    }

    /** Fails unless {@code name} is a program that can be run: a file, or one found on the path of the process. */
    private static void requireExecutable(String name, ExecutionDescriptor descriptor) throws IOException {
        boolean found;
        if (name.indexOf('/') >= 0) {
            found = Files.isExecutable(descriptor.directory().toAbsolutePath().resolve(name));
        } else {
            String path = descriptor.environment().getOrDefault("PATH", System.getenv("PATH"));
            found = false;
            for (String folder : (path == null ? "/usr/bin:/bin" : path).split(":")) {
                if (!folder.isEmpty() && Files.isExecutable(Path.of(folder, name))) {
                    found = true;
                    break;
                }
            }
        }
        if (!found) {
            throw new IOException("Cannot run \"" + name + "\" in " + descriptor.directory().toAbsolutePath()
                    + ": No such file or directory");
        }
    }

    /** The environment of this process with the variables of {@code descriptor}, and a {@code TERM} that says what the terminal understands. */
    private static List<String> environment(ExecutionDescriptor descriptor) {
        Map<String, String> variables = new LinkedHashMap<>(System.getenv());
        variables.put("TERM", "xterm-256color");
        variables.putAll(descriptor.environment());
        List<String> environment = new ArrayList<>(variables.size());
        variables.forEach((name, value) -> environment.add(name + "=" + value));
        return environment;
    }

    /** {@code strings} as C has an argument list: the address of each, and a null one last. */
    private static MemorySegment strings(List<String> strings, Arena arena) {
        MemorySegment array = arena.allocate(ADDRESS, strings.size() + 1L);
        for (int i = 0; i < strings.size(); i++) {
            array.setAtIndex(ADDRESS, i, arena.allocateFrom(strings.get(i)));
        }
        array.setAtIndex(ADDRESS, strings.size(), MemorySegment.NULL);
        return array;
    }

    /** Waits for the process to exit, which also lets the system forget it. */
    private void await() {
        int value = -1;
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment errno = Posix.errnoIn(arena);
            MemorySegment status = arena.allocate(JAVA_INT);
            while (true) {
                int waited = (int) Posix.WAITPID.invoke(errno, pid, status, 0);
                if (waited == pid) {
                    int raw = status.get(JAVA_INT, 0);
                    // Exited with a value, or ended by a signal: as a shell tells the second, 128 and the signal.
                    value = (raw & 0x7F) == 0 ? (raw >> 8) & 0xFF : 128 + (raw & 0x7F);
                    break;
                }
                if (waited < 0 && Posix.errno(errno) != Posix.EINTR) {
                    break;
                }
            }
        } catch (Throwable ex) {
            LOG.log(Level.WARNING, "The end of a process on a pseudo-terminal is not known", ex);
        }
        exited = value;
    }

    /**
     * Gives {@code output} what comes from the terminal until it ends: the terminal is closed
     * on the other side, or the process exited and nothing more comes.
     */
    private void read(ExecutionOutput output) {
        CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPLACE).onUnmappableCharacter(CodingErrorAction.REPLACE);
        ByteBuffer bytes = ByteBuffer.allocate(8192);
        CharBuffer chars = CharBuffer.allocate(8192);
        boolean failed = false;
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment errno = Posix.errnoIn(arena);
            MemorySegment buffer = arena.allocate(4096);
            while (true) {
                int ready = poll(Posix.POLLIN, arena, errno);
                if (ready == 0) {
                    if (exited != null) {
                        break;
                    }
                    continue;
                }
                long read = (long) Posix.READ.invoke(errno, master, buffer, buffer.byteSize());
                if (read < 0 && (Posix.errno(errno) == Posix.EINTR || Posix.errno(errno) == Posix.EAGAIN)) {
                    continue;
                }
                if (read <= 0) {
                    // Closed on the other side: the end on macOS, an error on Linux.
                    break;
                }
                bytes.put(buffer.asSlice(0, read).toArray(JAVA_BYTE));
                bytes.flip();
                // A character cut by the end of what was read waits in the bytes for its rest.
                decoder.decode(bytes, chars, false);
                bytes.compact();
                chars.flip();
                if (chars.hasRemaining() && !failed) {
                    try {
                        output.output(chars.toString());
                    } catch (RuntimeException ex) {
                        // Read on: a process whose terminal nobody reads stops.
                        failed = true;
                        LOG.log(Level.WARNING, "The output of a process is dropped: what takes it failed", ex);
                    }
                }
                chars.clear();
            }
        } catch (Throwable ex) {
            LOG.log(Level.WARNING, "The pseudo-terminal of a process is not read any more", ex);
        }
        ended();
    }

    /**
     * Waits for the terminal to have something to read, or room to write, for {@link #WAIT}.
     *
     * @return 0 when it has neither yet, another value when it has, is closed or failed: the read or the write then tells which
     */
    private int poll(short events, Arena arena, MemorySegment errno) throws Throwable {
        // struct pollfd: the file, what is waited for, what happened.
        MemorySegment request = arena.allocate(8, 4);
        request.set(JAVA_INT, 0, master);
        request.set(JAVA_SHORT, 4, events);
        request.set(JAVA_SHORT, 6, (short) 0);
        int ready = (int) Posix.POLL.invoke(errno, request, 1L, WAIT);
        return ready < 0 && Posix.errno(errno) == Posix.EINTR ? 0 : ready;
    }

    /** Nothing more comes from the terminal: once the process exited it has ended, and the terminal is closed. */
    private void ended() {
        Integer value;
        while ((value = exited) == null) {
            // The process closed its terminal and runs on: its end is still waited for.
            try {
                Thread.sleep(WAIT);
            } catch (InterruptedException ex) {
                // Nobody else knows this thread; the end is still told.
            }
        }
        ExecutorService writing;
        synchronized (this) {
            writing = writer;
            writer = null;
        }
        if (writing != null) {
            writing.shutdownNow();
        }
        synchronized (this) {
            // After the writer saw that the process exited, or before it writes again.
            closed = true;
            try {
                Posix.CLOSE.invoke(master);
            } catch (Throwable ex) {
                LOG.log(Level.FINE, "The pseudo-terminal is not closed", ex);
            }
        }
        exit.complete(value);
    }

    @Override
    public long pid() {
        return pid;
    }

    @Override
    public boolean isRunning() {
        return !exit.isDone();
    }

    @Override
    public synchronized void write(String text) {
        if (exited != null || closed || text.isEmpty()) {
            return;
        }
        if (writer == null) {
            writer = Executors.newSingleThreadExecutor(work -> {
                Thread thread = new Thread(work, "nbfx-pty-in-" + pid);
                thread.setDaemon(true);
                return thread;
            });
        }
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        writer.execute(() -> type(bytes));
    }

    /** Writes {@code bytes} to the terminal, waiting for room a moment at a time, until the process exits. */
    private void type(byte[] bytes) {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment errno = Posix.errnoIn(arena);
            MemorySegment buffer = arena.allocateFrom(JAVA_BYTE, bytes);
            long written = 0;
            while (written < bytes.length && exited == null) {
                synchronized (this) {
                    if (closed) {
                        return;
                    }
                    long now = (long) Posix.WRITE.invoke(errno, master, buffer.asSlice(written), bytes.length - written);
                    if (now > 0) {
                        written += now;
                        continue;
                    }
                    int error = Posix.errno(errno);
                    if (error != Posix.EAGAIN && error != Posix.EINTR) {
                        // The terminal is closed on the other side.
                        return;
                    }
                }
                poll(Posix.POLLOUT, arena, errno);
            }
        } catch (Throwable ex) {
            LOG.log(Level.FINE, "Nothing more is written to the pseudo-terminal", ex);
        }
    }

    @Override
    public void closeInput() {
        write(END_OF_INPUT);
    }

    @Override
    public synchronized void resize(int columns, int rows) {
        if (closed || columns <= 0 || rows <= 0) {
            return;
        }
        try (Arena arena = Arena.ofConfined()) {
            resize(master, columns, rows, arena);
        } catch (Throwable ex) {
            LOG.log(Level.FINE, "The pseudo-terminal is not resized", ex);
        }
    }

    @Override
    public void stop() {
        if (exited != null) {
            return;
        }
        ProcessHandle.of(pid).ifPresent(process -> {
            process.descendants().forEach(ProcessHandle::destroy);
            process.destroy();
        });
    }

    @Override
    public int waitFor() throws InterruptedException {
        try {
            return exit.get();
        } catch (ExecutionException ex) {
            // The end is only ever completed with a value.
            throw new IllegalStateException(ex.getCause());
        }
    }

    @Override
    public void onExit(IntConsumer listener) {
        exit.thenAccept(value -> {
            try {
                listener.accept(value);
            } catch (RuntimeException ex) {
                LOG.log(Level.WARNING, "A listener of the end of a process failed", ex);
            }
        });
    }
}
