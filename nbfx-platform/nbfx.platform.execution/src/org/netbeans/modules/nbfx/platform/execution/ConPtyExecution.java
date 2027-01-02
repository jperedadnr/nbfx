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
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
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
import static java.lang.foreign.ValueLayout.JAVA_LONG;

/**
 * A process running on a pseudo-terminal of its own on Windows: a pseudo-console, with the
 * process attached to it as a program started in a console window is. What {@link PtyExecution}
 * is on a POSIX system.
 * <p>
 * A pseudo-console is a console of Windows with two pipes in the place of its window and its
 * keyboard: what the programs in it do to the console comes out of one as the text and the
 * control sequences of a terminal, in UTF-8, and what goes into the other is what is typed, as
 * a terminal sends it. Windows runs a host for it, which is what turns the one into the other;
 * it follows "Creating a Pseudoconsole session" of the documentation of Windows.
 * <p>
 * The process is started with {@code CreateProcessW}, and is not one the JDK started: its end is
 * waited for here, on a thread of its own, which then closes the pseudo-console - that ends
 * what the process left in it, and the pipe read from. Another thread reads that pipe to its
 * end, which is the end of this.
 */
final class ConPtyExecution implements ExecutionHandle {

    private static final Logger LOG = Logger.getLogger(ConPtyExecution.class.getName());
    /** The end of the input, typed: Ctrl-Z and Enter. */
    private static final String END_OF_INPUT = "\u001A\r";

    private final long pid;
    private final MemorySegment process;
    private final MemorySegment console;
    /** What is typed goes in here. */
    private final MemorySegment input;
    /** What the console writes comes out of here. */
    private final MemorySegment output;
    private final CompletableFuture<Integer> exit = new CompletableFuture<>();
    /** The exit value once the process exited; the console may still have what it wrote. */
    private volatile Integer exited;
    /** Writes to the console, whose pipe may be full: not on the thread of the caller. Created with the first input. */
    private ExecutorService writer;
    /** Whether the pseudo-console is closed, or about to be: nothing is asked of it from then on. */
    private boolean closed;

    private ConPtyExecution(long pid, MemorySegment process, MemorySegment console, MemorySegment input,
            MemorySegment output, ExecutionOutput to) {
        this.pid = pid;
        this.process = process;
        this.console = console;
        this.input = input;
        this.output = output;
        daemon(this::await, "nbfx-conpty-wait");
        daemon(() -> read(to), "nbfx-conpty-out");
    }

    private void daemon(Runnable task, String name) {
        Thread thread = new Thread(task, name + "-" + pid);
        thread.setDaemon(true);
        thread.start();
    }

    /**
     * Starts the process of {@code descriptor} on a new pseudo-console of its size.
     *
     * @throws IOException when there is no pseudo-console to have, or the process cannot be started
     */
    static ConPtyExecution start(ExecutionDescriptor descriptor, ExecutionOutput to) throws IOException {
        if (!ConPty.AVAILABLE) {
            throw new IOException("No pseudo-terminal on this system");
        }
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment error = ConPty.errorIn(arena);
            // Two pipes: the console reads what is typed from one, and writes to the other.
            MemorySegment[] typed = pipe(arena, error);
            MemorySegment[] written = pipe(arena, error);
            MemorySegment console = MemorySegment.NULL;
            boolean started = false;
            try {
                MemorySegment made = arena.allocate(ADDRESS);
                int failed = (int) ConPty.CREATE_PSEUDO_CONSOLE.invoke(
                        ConPty.size(arena, descriptor.ptyColumns(), descriptor.ptyRows()), typed[0], written[1], 0, made);
                if (failed != 0) {
                    throw new IOException("No pseudo-console: error 0x" + Integer.toHexString(failed));
                }
                console = made.get(ADDRESS, 0);
                MemorySegment[] spawned = spawn(descriptor, console, arena, error);
                // The console has its ends of the pipes: ours of those are closed, so that the
                // pipe read from ends when the console does.
                ConPty.CLOSE_HANDLE.invoke(typed[0]);
                typed[0] = MemorySegment.NULL;
                ConPty.CLOSE_HANDLE.invoke(written[1]);
                written[1] = MemorySegment.NULL;
                started = true;
                return new ConPtyExecution(spawned[1].address(), spawned[0], console, typed[1], written[0], to);
            } finally {
                if (!started) {
                    if (!MemorySegment.NULL.equals(console)) {
                        ConPty.CLOSE_PSEUDO_CONSOLE.invoke(console);
                    }
                    for (MemorySegment end : new MemorySegment[] {typed[0], typed[1], written[0], written[1]}) {
                        if (!MemorySegment.NULL.equals(end)) {
                            ConPty.CLOSE_HANDLE.invoke(end);
                        }
                    }
                }
            }
        } catch (IOException | RuntimeException | Error ex) {
            throw ex;
        } catch (Throwable ex) {
            throw new IOException(ex);
        }
    }

    /** A pipe: the end to read from, and the end to write to. */
    private static MemorySegment[] pipe(Arena arena, MemorySegment error) throws Throwable {
        MemorySegment read = arena.allocate(ADDRESS);
        MemorySegment write = arena.allocate(ADDRESS);
        if ((int) ConPty.CREATE_PIPE.invoke(error, read, write, MemorySegment.NULL, 0) == 0) {
            throw new IOException("No pipe for a pseudo-console: error " + ConPty.error(error));
        }
        return new MemorySegment[] {read.get(ADDRESS, 0), write.get(ADDRESS, 0)};
    }

    /**
     * Starts the process attached to {@code console}: the console is given to it as an attribute
     * of its start, and is then its console, and its input, its output and its errors.
     *
     * @return the handle of the process, and its identifier as an address
     */
    private static MemorySegment[] spawn(ExecutionDescriptor descriptor, MemorySegment console, Arena arena,
            MemorySegment error) throws Throwable {
        // The size of a list of one attribute is asked for first: that call fails, and tells it.
        MemorySegment size = arena.allocate(JAVA_LONG);
        ConPty.INITIALIZE_ATTRIBUTE_LIST.invoke(error, MemorySegment.NULL, 1, 0, size);
        MemorySegment attributes = arena.allocate(Math.max(size.get(JAVA_LONG, 0), 64), 16);
        if ((int) ConPty.INITIALIZE_ATTRIBUTE_LIST.invoke(error, attributes, 1, 0, size) == 0) {
            throw new IOException("Cannot start a process on a pseudo-console (attributes): error " + ConPty.error(error));
        }
        try {
            if ((int) ConPty.UPDATE_ATTRIBUTE.invoke(error, attributes, 0, ConPty.PROC_THREAD_ATTRIBUTE_PSEUDOCONSOLE,
                    console, ADDRESS.byteSize(), MemorySegment.NULL, MemorySegment.NULL) == 0) {
                throw new IOException("Cannot start a process on a pseudo-console (console): error " + ConPty.error(error));
            }
            MemorySegment startup = arena.allocate(ConPty.STARTUPINFOEX_SIZE, 8);
            startup.set(JAVA_INT, 0, (int) ConPty.STARTUPINFOEX_SIZE);
            // Standard handles that are none: without this, a process whose parent has its own
            // redirected - an IDE started from a script - writes to those and not to the console.
            startup.set(JAVA_INT, ConPty.STARTUPINFO_FLAGS, ConPty.STARTF_USESTDHANDLES);
            startup.set(ADDRESS, ConPty.STARTUPINFOEX_ATTRIBUTES, attributes);
            MemorySegment information = arena.allocate(ConPty.PROCESS_INFORMATION_SIZE, 8);
            // A process takes from the one that starts it whether Ctrl-C is ignored, and this one
            // may have been started so - in the background, or in a process group of its own:
            // the interrupt key would then interrupt nothing in the console. It is not ignored.
            ConPty.SET_CONSOLE_CTRL_HANDLER.invoke(MemorySegment.NULL, 0);
            String directory = descriptor.directory().toAbsolutePath().toString();
            int created = (int) ConPty.CREATE_PROCESS.invoke(error, MemorySegment.NULL,
                    arena.allocateFrom(commandLine(descriptor.commandLine()), StandardCharsets.UTF_16LE),
                    MemorySegment.NULL, MemorySegment.NULL, 0,
                    ConPty.EXTENDED_STARTUPINFO_PRESENT | ConPty.CREATE_UNICODE_ENVIRONMENT,
                    environment(descriptor, arena), arena.allocateFrom(directory, StandardCharsets.UTF_16LE),
                    startup, information);
            if (created == 0) {
                int why = ConPty.error(error);
                throw new IOException("Cannot run \"" + descriptor.commandLine().get(0) + "\" in " + directory + ": error " + why
                        + (why == ConPty.ERROR_FILE_NOT_FOUND || why == ConPty.ERROR_PATH_NOT_FOUND
                                ? ", No such file or directory" : ""));
            }
            ConPty.CLOSE_HANDLE.invoke(information.get(ADDRESS, ConPty.PROCESS_INFORMATION_THREAD));
            return new MemorySegment[] {information.get(ADDRESS, 0),
                MemorySegment.ofAddress(Integer.toUnsignedLong(information.get(JAVA_INT, ConPty.PROCESS_INFORMATION_PID)))};
        } finally {
            ConPty.DELETE_ATTRIBUTE_LIST.invoke(attributes);
        }
    }

    /**
     * The arguments as the one line Windows starts a process with, each quoted so that the C
     * runtime of the program takes it apart into the same arguments again: in quotes when it has
     * a blank or a quote or is empty, a quote in it after a backslash, and the backslashes before
     * a quote doubled.
     */
    static String commandLine(List<String> arguments) {
        StringBuilder line = new StringBuilder();
        for (String argument : arguments) {
            if (line.length() > 0) {
                line.append(' ');
            }
            if (!argument.isEmpty() && argument.chars().noneMatch(c -> c == ' ' || c == '\t' || c == '"' || c == '\n')) {
                line.append(argument);
                continue;
            }
            line.append('"');
            int backslashes = 0;
            for (int i = 0; i < argument.length(); i++) {
                char c = argument.charAt(i);
                if (c == '\\') {
                    backslashes++;
                } else if (c == '"') {
                    line.append("\\".repeat(2 * backslashes + 1)).append('"');
                    backslashes = 0;
                } else {
                    line.append("\\".repeat(backslashes)).append(c);
                    backslashes = 0;
                }
            }
            // Those before the quote that closes: doubled, so that it closes.
            line.append("\\".repeat(2 * backslashes)).append('"');
        }
        return line.toString();
    }

    /**
     * The environment of this process with the variables of {@code descriptor}, as Windows takes
     * it: each {@code name=value} ended by a zero, in the order of the names whatever their
     * case, and a zero more at the end. A name is the same variable whatever its case.
     */
    private static MemorySegment environment(ExecutionDescriptor descriptor, Arena arena) {
        Map<String, String> variables = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        variables.putAll(System.getenv());
        variables.putAll(descriptor.environment());
        StringBuilder block = new StringBuilder();
        variables.forEach((name, value) -> block.append(name).append('=').append(value).append('\0'));
        // The string is ended by another zero when it is allocated.
        return arena.allocateFrom(block.toString(), StandardCharsets.UTF_16LE);
    }

    /** Waits for the process to exit, and closes its console: what it left there ends, and what is read. */
    private void await() {
        int value = -1;
        try (Arena arena = Arena.ofConfined()) {
            ConPty.WAIT_FOR_SINGLE_OBJECT.invoke(process, ConPty.INFINITE);
            MemorySegment code = arena.allocate(JAVA_INT);
            if ((int) ConPty.GET_EXIT_CODE_PROCESS.invoke(ConPty.errorIn(arena), process, code) != 0) {
                value = code.get(JAVA_INT, 0);
            }
        } catch (Throwable ex) {
            LOG.log(Level.WARNING, "The end of a process on a pseudo-console is not known", ex);
        }
        exited = value;
        synchronized (this) {
            closed = true;
        }
        try {
            // Not under the lock: on an older Windows this waits for all it wrote to be read.
            ConPty.CLOSE_PSEUDO_CONSOLE.invoke(console);
        } catch (Throwable ex) {
            LOG.log(Level.FINE, "The pseudo-console is not closed", ex);
        }
    }

    /** Gives {@code to} what comes from the console until it ends: the console is closed. */
    private void read(ExecutionOutput to) {
        CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPLACE).onUnmappableCharacter(CodingErrorAction.REPLACE);
        ByteBuffer bytes = ByteBuffer.allocate(8192);
        CharBuffer chars = CharBuffer.allocate(8192);
        boolean failed = false;
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment error = ConPty.errorIn(arena);
            MemorySegment buffer = arena.allocate(4096);
            MemorySegment count = arena.allocate(JAVA_INT);
            while (true) {
                int read = (int) ConPty.READ_FILE.invoke(error, output, buffer, (int) buffer.byteSize(), count, MemorySegment.NULL);
                int length = count.get(JAVA_INT, 0);
                if (read == 0 || length <= 0) {
                    // The other end is closed: the console is.
                    break;
                }
                bytes.put(buffer.asSlice(0, length).toArray(JAVA_BYTE));
                bytes.flip();
                // A character cut by the end of what was read waits in the bytes for its rest.
                decoder.decode(bytes, chars, false);
                bytes.compact();
                chars.flip();
                if (chars.hasRemaining() && !failed) {
                    try {
                        to.output(chars.toString());
                    } catch (RuntimeException ex) {
                        // Read on: a process whose console nobody reads stops.
                        failed = true;
                        LOG.log(Level.WARNING, "The output of a process is dropped: what takes it failed", ex);
                    }
                }
                chars.clear();
            }
        } catch (Throwable ex) {
            LOG.log(Level.WARNING, "The pseudo-console of a process is not read any more", ex);
        }
        ended();
    }

    /** Nothing more comes from the console: the process exited, and all it has is closed. */
    private void ended() {
        Integer value;
        while ((value = exited) == null) {
            try {
                Thread.sleep(50);
            } catch (InterruptedException ex) {
                // Nobody else knows this thread; the end is still told.
            }
        }
        ExecutorService writing;
        synchronized (this) {
            writing = writer;
            writer = null;
            closed = true;
        }
        if (writing != null) {
            writing.shutdownNow();
        }
        try {
            ConPty.CLOSE_HANDLE.invoke(output);
            ConPty.CLOSE_HANDLE.invoke(input);
            ConPty.CLOSE_HANDLE.invoke(process);
        } catch (Throwable ex) {
            LOG.log(Level.FINE, "A pseudo-console is not let go of", ex);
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
                Thread thread = new Thread(work, "nbfx-conpty-in-" + pid);
                thread.setDaemon(true);
                return thread;
            });
        }
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        writer.execute(() -> type(bytes));
    }

    /** Writes {@code bytes} to the console, waiting for room in its pipe. */
    private void type(byte[] bytes) {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment error = ConPty.errorIn(arena);
            MemorySegment buffer = arena.allocateFrom(JAVA_BYTE, bytes);
            MemorySegment count = arena.allocate(JAVA_INT);
            int written = 0;
            while (written < bytes.length && exited == null) {
                if ((int) ConPty.WRITE_FILE.invoke(error, input, buffer.asSlice(written), bytes.length - written, count,
                        MemorySegment.NULL) == 0) {
                    // The console is closed.
                    return;
                }
                written += count.get(JAVA_INT, 0);
            }
        } catch (Throwable ex) {
            LOG.log(Level.FINE, "Nothing more is written to the pseudo-console", ex);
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
            ConPty.RESIZE_PSEUDO_CONSOLE.invoke(console, ConPty.size(arena, columns, rows));
        } catch (Throwable ex) {
            LOG.log(Level.FINE, "The pseudo-console is not resized", ex);
        }
    }

    @Override
    public void stop() {
        if (exited != null) {
            return;
        }
        ProcessHandle.of(pid).ifPresent(started -> {
            started.descendants().forEach(ProcessHandle::destroy);
            started.destroy();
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
