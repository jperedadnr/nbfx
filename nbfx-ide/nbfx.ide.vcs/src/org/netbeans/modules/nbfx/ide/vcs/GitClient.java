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
package org.netbeans.modules.nbfx.ide.vcs;

import java.nio.file.Files;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;
import org.openide.util.NbBundle;
import org.netbeans.modules.nbfx.ide.vcs.model.VcsStatus;

/**
 * A thin client over the {@code git} command line: repository detection, branch, status and commit.
 * Runs the command in {@code dir} and captures its output apart from what it says beside it - the
 * warnings of a hook, a helper or the configuration - which is no part of what is read.
 *
 * @since 1.0
 */
final class GitClient {

    /**
     * The exit code of a git command and what it wrote: its standard output when it succeeded, and
     * what it said of its failure - its standard error, or its output when that is empty - when not.
     */
    record Result(int exitCode, String output) {
    }

    /** The threads that read what a command writes while it is waited for. */
    static final ExecutorService READERS = Executors.newVirtualThreadPerTaskExecutor();
    /** How long a wait for a command lasts before it is asked whether it is still wanted. */
    private static final int POLL_MILLIS = 50;

    private GitClient() {
    }

    static boolean isRepository(Path dir) {
        return result(dir, "rev-parse", "--is-inside-work-tree").exitCode() == 0;
    }

    static Path rootOf(Path dir) {
        Result result = result(dir, "rev-parse", "--show-toplevel");
        return result.exitCode() == 0 ? Path.of(result.output().trim()) : dir;
    }

    static String branch(Path root) {
        Result result = result(root, "rev-parse", "--abbrev-ref", "HEAD");
        return result.exitCode() == 0 ? result.output().trim() : "";
    }

    /**
     * The changed files in {@code dir} and under it, with the index and the working tree told apart, so
     * that one read serves every {@link org.netbeans.modules.nbfx.ide.vcs.model.VcsCompareMode}. Their
     * paths are relative to the repository root, whatever {@code dir} is. Untracked files are listed
     * one by one, not by folder.
     */
    /**
     * Whether git counts, in the repository at {@code root}, whether a file can be run:
     * {@code core.fileMode}, which is on unless it is set off - as on a disk that keeps no such
     * permission.
     */
    static boolean tracksFileMode(Path root, BooleanSupplier cancelled) {
        Output output = run(root, Map.of(), cancelled, "config", "--type=bool", "--get", "core.fileMode");
        return !(output.exitCode() == 0 && "false".equals(new String(output.output(), StandardCharsets.UTF_8).strip()));
    }

    static VcsStatus status(Path dir) throws IOException {
        return status(dir, () -> false);
    }

    /**
     * As {@link #status(Path)}, given up when {@code cancelled} says the status is no longer
     * wanted: git is ended.
     *
     * @throws CancellationException when {@code cancelled} answered {@code true}
     */
    static VcsStatus status(Path dir, BooleanSupplier cancelled) throws IOException {
        Output output = run(dir, Map.of(), cancelled, "status", "--porcelain=v2", "-z", "--untracked-files=all",
                "--", ".");
        // Read as is: the status records end with a NUL and their paths may hold any other character.
        Result result = new Result(output.exitCode(), output.exitCode() == 0 || output.error().isBlank()
                ? new String(output.output(), StandardCharsets.UTF_8) : output.error());
        if (result.exitCode() != 0) {
            throw new IOException(result.output());
        }
        try {
            return GitStatusParser.parse(result.output());
        } catch (IllegalArgumentException ex) {
            throw new IOException(ex.getMessage(), ex);
        }
    }

    /**
     * The content the file at {@code path}, relative to {@code root}, has in the last commit; see
     * {@link GitContentReader#head}. A file not in the commit, a binary one, one too large, and a
     * failure to read are each told as what they are.
     *
     * @param charset what the bytes git stores spell text in; see {@link #storedCharset}
     * @param maxBytes the largest file to read
     * @param cancelled whether the content is no longer wanted
     * @throws CancellationException when it was cancelled, or the thread interrupted
     */
    static GitContent headContent(Path root, String path, Charset charset, long maxBytes,
            BooleanSupplier cancelled) {
        return GitContentReader.head(root, path, charset, maxBytes, cancelled);
    }

    /**
     * The content the file at {@code path}, relative to {@code root}, has in the index - what the
     * next commit takes - as {@link #headContent} tells that of the commit; see
     * {@link GitContentReader#index}.
     */
    static GitContent indexContent(Path root, String path, Charset charset, long maxBytes,
            BooleanSupplier cancelled) {
        return GitContentReader.index(root, path, charset, maxBytes, cancelled);
    }

    /**
     * The charset of what git stores of the file at {@code path}, whose text in the working tree
     * is in {@code working}: that one, unless the file has a {@code working-tree-encoding}
     * attribute, with which git converts it on checkout and stores it as UTF-8. The attribute is
     * read where the content is: from the attributes of the last commit for
     * {@link #headContent}, from those in the index for {@link #indexContent} - not from the
     * working tree, whose attributes may have changed since.
     *
     * @param committed whether the content is that of the last commit, not of the index
     */
    static Charset storedCharset(Path root, String path, Charset working, boolean committed) {
        return storedCharset(root, path, working, committed, () -> false);
    }

    /**
     * As {@link #storedCharset(Path, String, Charset, boolean)}, given up when {@code cancelled}
     * says the content is no longer wanted: git is not started for it, or is ended.
     *
     * @throws CancellationException when {@code cancelled} answered {@code true}
     */
    static Charset storedCharset(Path root, String path, Charset working, boolean committed,
            BooleanSupplier cancelled) {
        return storedCharset(root, path, working, committed ? "HEAD" : null, cancelled);
    }

    /**
     * As {@link #storedCharset(Path, String, Charset, boolean, BooleanSupplier)}, of what the
     * commit {@code revision} names has of the file: the attribute is read from the attributes of
     * that commit. For {@code null} it is read from those in the index.
     * <p>
     * The attributes of a commit are asked with {@code git check-attr --source}, which git has
     * since 2.40. An older one - the git of Xcode was 2.39 for long - refuses the option: it is
     * then asked for the attributes in the index, which every git knows. Those are the ones of
     * the commit unless the attribute of the file was changed since: a file git converts is then
     * read as converted all the same, and only one whose attribute came or went between that
     * commit and the index is read in the wrong charset, as nothing better is known of it.
     *
     * @throws CancellationException when {@code cancelled} answered {@code true}
     */
    static Charset storedCharset(Path root, String path, Charset working, String revision,
            BooleanSupplier cancelled) {
        Output attribute = attribute(root, path, revision != null ? commitAttributes + revision : "--cached",
                cancelled);
        if (revision != null && attribute.exitCode() == UNKNOWN_OPTION) {
            attribute = attribute(root, path, "--cached", cancelled);
        }
        // "<path> NUL <attribute> NUL <value> NUL"; no commit yet is no attribute.
        String[] fields = new String(attribute.output(), StandardCharsets.UTF_8).split("\u0000");
        boolean converted = attribute.exitCode() == 0 && fields.length == 3
                && !List.of("unspecified", "unset", "set").contains(fields[2]);
        return converted ? StandardCharsets.UTF_8 : working;
    }

    /** What git ends with when it is given an option it does not know: its usage, and this. */
    private static final int UNKNOWN_OPTION = 129;
    /**
     * The option of {@code check-attr} that names the commit whose attributes are asked for, up
     * to the commit. Another one in tests, for a git that does not know it.
     */
    static String commitAttributes = "--source=";

    private static Output attribute(Path root, String path, String from, BooleanSupplier cancelled) {
        return run(root, Map.of("GIT_LITERAL_PATHSPECS", "1"), cancelled, "check-attr", from, "-z",
                "working-tree-encoding", "--", path);
    }

    /** Creates a repository in {@code dir}, as {@code git init}. */
    static Result init(Path dir) {
        return result(dir, "init");
    }

    /**
     * Commits every change in {@code dir} and under it as the working tree has it, the untracked files
     * as well: what the index held of them before does not matter. A change staged and undone on disk
     * is therefore no change, and nothing is committed where no other is left.
     *
     * <p>Nothing is staged or committed while a file in {@code dir} is conflicted: staging it would
     * tell git the conflict is resolved, with the conflict markers as its content.
     *
     * @return the result of the command that failed, or of the commit
     */
    static Result commitAll(Path dir, String message) {
        try {
            if (status(dir).hasConflicts()) {
                return new Result(1, NbBundle.getMessage(GitClient.class, "Git.commit.conflicts"));
            }
        } catch (IOException ex) {
            return new Result(1, ex.getMessage());
        }
        Result add = addAll(dir);
        if (add.exitCode() != 0) {
            return add;
        }
        // A merge is concluded by its commit, even one that changes nothing here.
        if (!isMerging(dir) && result(dir, "diff", "--cached", "--quiet", "--", ".").exitCode() == 0) {
            return new Result(0, "");
        }
        return commit(dir, message);
    }

    /** Stages every change in {@code dir} and under it. */
    static Result addAll(Path dir) {
        return result(dir, "add", "-A", "--", ".");
    }

    /**
     * Commits what {@link #addAll(Path)} staged. In a folder below the repository root only the changes in that folder
     * are committed, as NetBeans commits a project that shares its repository with others. At the
     * root it is a plain commit, and so it is while merging, wherever {@code dir} is: git concludes
     * a merge as a whole or not at all, and refuses the commit of a part of it.
     */
    static Result commit(Path dir, String message) {
        return isRoot(dir) || isMerging(dir) ? result(dir, "commit", "-m", message)
                : result(dir, "commit", "-m", message, "--", ".");
    }

    /** Whether a merge was started in the repository of {@code dir} and is not yet committed. */
    static boolean isMerging(Path dir) {
        return result(dir, "rev-parse", "--quiet", "--verify", "MERGE_HEAD").exitCode() == 0;
    }

    private static boolean isRoot(Path dir) {
        try {
            return Files.isSameFile(dir, rootOf(dir));
        } catch (IOException ex) {
            return false;
        }
    }

    private static Result result(Path dir, String... args) {
        return result(dir, Map.of(), args);
    }

    /** As {@link #result(Path, String...)}, with {@code environment} added to that of the command. */
    static Result result(Path dir, Map<String, String> environment, String... args) {
        return result(run(dir, environment, args));
    }

    /**
     * As {@link #result(Path, Map, String...)}, unless {@code cancelled} says meanwhile that the
     * result is no longer wanted: the command is then ended, or not started.
     *
     * @throws CancellationException when cancelled or interrupted; the thread stays interrupted
     */
    static Result result(Path dir, Map<String, String> environment, BooleanSupplier cancelled, String... args) {
        return result(run(dir, environment, cancelled, args));
    }

    private static Result result(Output output) {
        // Read as is: the status records end with a NUL and their paths may hold any other character.
        return new Result(output.exitCode(), output.exitCode() == 0 || output.error().isBlank()
                ? new String(output.output(), StandardCharsets.UTF_8) : output.error());
    }

    /** What a command wrote, as bytes, what it said beside it, and its exit code. */
    record Output(int exitCode, byte[] output, String error) {
    }

    /**
     * Runs a command to its end. A thread interrupted while it waits ends the command, stays
     * interrupted, and gets a failure for a result.
     */
    private static Output run(Path dir, Map<String, String> environment, String... args) {
        try {
            return run(dir, environment, () -> false, args);
        } catch (CancellationException ex) {
            return new Output(1, new byte[0], "Interrupted");
        }
    }

    /**
     * Runs a command to its end, unless {@code cancelled} says meanwhile that its result is no
     * longer wanted, or the thread is interrupted: the command is then ended. What cannot be read
     * of its output is a failure, never an output with less in it.
     *
     * @throws CancellationException when cancelled or interrupted; the thread stays interrupted
     */
    static Output run(Path dir, Map<String, String> environment, BooleanSupplier cancelled, String... args) {
        // Not started for a result nobody wants.
        if (cancelled.getAsBoolean()) {
            throw new CancellationException();
        }
        Process process;
        try {
            process = start(dir, environment, args);
        } catch (IOException ex) {
            return new Output(1, new byte[0], String.valueOf(ex.getMessage()));
        }
        // Both read while the command writes: one that fills a stream waits for it to be read.
        Future<byte[]> error = READERS.submit(() -> process.getErrorStream().readAllBytes());
        Future<byte[]> output = READERS.submit(() -> process.getInputStream().readAllBytes());
        try {
            byte[] written = await(output, process, cancelled);
            String said = new String(await(error, process, cancelled), StandardCharsets.UTF_8);
            while (!process.waitFor(POLL_MILLIS, TimeUnit.MILLISECONDS)) {
                if (cancelled.getAsBoolean()) {
                    throw new CancellationException();
                }
            }
            return new Output(process.exitValue(), written, said);
        } catch (IOException ex) {
            return new Output(1, new byte[0], NbBundle.getMessage(GitClient.class, "Git.output.unread",
                    String.valueOf(ex.getMessage())));
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new CancellationException();
        } finally {
            // Ended if it still runs: after a cancellation, or what could not be read.
            process.destroyForcibly();
            error.cancel(true);
            output.cancel(true);
        }
    }

    /** Starts {@code git} with {@code args} in {@code dir}. */
    static Process start(Path dir, Map<String, String> environment, String... args) throws IOException {
        List<String> command = new ArrayList<>(args.length + 3);
        command.add("git");
        command.add("-C");
        command.add(dir.toString());
        command.addAll(List.of(args));
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.environment().putAll(environment);
        return builder.start();
    }

    /**
     * What {@code reading} reads of {@code process}, waited for while asking whether it is still
     * wanted: when it is not, or the thread is interrupted, the process is ended, which ends the
     * read too.
     *
     * @throws IOException when the read failed
     * @throws CancellationException when cancelled or interrupted; the thread stays interrupted
     */
    static <T> T await(Future<T> reading, Process process, BooleanSupplier cancelled) throws IOException {
        while (true) {
            try {
                return reading.get(POLL_MILLIS, TimeUnit.MILLISECONDS);
            } catch (TimeoutException ex) {
                if (cancelled.getAsBoolean()) {
                    process.destroyForcibly();
                    reading.cancel(true);
                    throw new CancellationException();
                }
            } catch (ExecutionException ex) {
                throw ex.getCause() instanceof IOException failed ? failed : new IOException(ex.getCause());
            } catch (InterruptedException ex) {
                process.destroyForcibly();
                reading.cancel(true);
                Thread.currentThread().interrupt();
                throw new CancellationException();
            }
        }
    }
}
