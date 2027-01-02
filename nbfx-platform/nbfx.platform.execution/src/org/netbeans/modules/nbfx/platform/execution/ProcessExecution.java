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
import java.io.OutputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.netbeans.api.nbfx.execution.ExecutionHandle;
import org.netbeans.api.nbfx.execution.ExecutionOutput;

/**
 * A running process: its streams read on daemon threads into the output of its caller, what is
 * written to it sent on another, and its end told once it exited and its streams were read to
 * theirs.
 */
final class ProcessExecution implements ExecutionHandle {

    private static final Logger LOG = Logger.getLogger(ProcessExecution.class.getName());

    /** The encoding a process of this system reads its standard input in. */
    private static final Charset INPUT_CHARSET = inputCharset();

    private static Charset inputCharset() {
        try {
            return Charset.forName(System.getProperty("native.encoding", "UTF-8"));
        } catch (IllegalArgumentException ex) {
            return StandardCharsets.UTF_8;
        }
    }

    private final Process process;
    private final CompletableFuture<Integer> exit = new CompletableFuture<>();
    /** Writes to the process, which may not be reading: not on the thread of the caller. Created with the first input. */
    private ExecutorService writer;
    private boolean over;

    ProcessExecution(Process process, ExecutionOutput output, boolean errorsMerged) {
        this.process = process;
        Thread errors = errorsMerged ? null
                : daemon(() -> LinePump.pump(process.getErrorStream(), guarded(output::error)), "nbfx-exec-err");
        daemon(() -> {
            LinePump.pump(process.getInputStream(), guarded(output::output));
            ended(errors);
        }, "nbfx-exec-out");
    }

    private Thread daemon(Runnable task, String name) {
        Thread thread = new Thread(task, name + "-" + process.pid());
        thread.setDaemon(true);
        thread.start();
        return thread;
    }

    /**
     * {@code taker}, until it fails: the stream is read on all the same, as a process whose
     * output nobody reads stops, and what it writes from then on is dropped.
     */
    private static Consumer<String> guarded(Consumer<String> taker) {
        return new Consumer<>() {
            private boolean failed;

            @Override
            public void accept(String text) {
                if (failed) {
                    return;
                }
                try {
                    taker.accept(text);
                } catch (RuntimeException ex) {
                    failed = true;
                    LOG.log(Level.WARNING, "The output of a process is dropped: what takes it failed", ex);
                }
            }
        };
    }

    /** The output stream is at its end: once the error stream is too and the process exited, it has ended. */
    private void ended(Thread errors) {
        int value = -1;
        boolean interrupted = false;
        while (true) {
            try {
                if (errors != null) {
                    errors.join();
                }
                value = process.waitFor();
                break;
            } catch (InterruptedException ex) {
                // Nobody else knows this thread; the end is still told.
                interrupted = true;
            }
        }
        synchronized (this) {
            over = true;
            if (writer != null) {
                // A write that waits on a process that does not read is given up.
                writer.shutdownNow();
            }
        }
        exit.complete(value);
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public long pid() {
        return process.pid();
    }

    @Override
    public boolean isRunning() {
        return !exit.isDone();
    }

    @Override
    public void write(String text) {
        post(() -> {
            try {
                OutputStream input = process.getOutputStream();
                input.write(text.getBytes(INPUT_CHARSET));
                input.flush();
            } catch (IOException ex) {
                // The process ended, or closed its input.
            }
        });
    }

    @Override
    public void closeInput() {
        post(() -> {
            try {
                process.getOutputStream().close();
            } catch (IOException ex) {
                // Closed already.
            }
        });
    }

    private synchronized void post(Runnable task) {
        if (over) {
            return;
        }
        if (writer == null) {
            writer = Executors.newSingleThreadExecutor(work -> {
                Thread thread = new Thread(work, "nbfx-exec-in-" + process.pid());
                thread.setDaemon(true);
                return thread;
            });
        }
        writer.execute(task);
    }

    @Override
    public void stop() {
        process.descendants().forEach(ProcessHandle::destroy);
        process.destroy();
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
