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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import org.netbeans.modules.nbfx.ide.vcs.GitHistory.Change;
import org.netbeans.modules.nbfx.ide.vcs.GitHistory.Commit;
import org.netbeans.modules.nbfx.ide.vcs.GitHistory.Criteria;
import org.netbeans.modules.nbfx.ide.vcs.model.VcsChangeKind;
import org.openide.util.NbBundle;

/**
 * Reads the history of a repository with the {@code git} command line: the commits a search asks
 * for, each with the files it changed. It reads on the calling thread, which must not be the one
 * that draws.
 * <p>
 * A merge is compared with its first parent, so that it lists what it brought to the line of
 * history it was merged into; a moved file is told as renamed, also when the search is for the
 * folder it came from or went to only.
 * <p>
 * What git writes is read as UTF-8, which it is asked to write the messages in; the name of a
 * file that is not UTF-8 is not read as it is.
 *
 * @since 1.7
 */
final class GitLog {

    private static final char COMMIT_START = '\u0001';
    private static final char END = '\u0000';
    /**
     * A mark, then id, parents, author, address, author time and message, each ended by a NUL,
     * which none of them can hold. The mark is looked for only where a commit can start, so that
     * a message or the name of a file may hold it.
     */
    private static final String FORMAT = "--format=%x01%H%x00%P%x00%an%x00%ae%x00%at%x00%B%x00";
    private static final int FIELDS = 6;
    private static final String FIRST_PARENT = "--diff-merges=first-parent";
    /**
     * Not translated, and with letters that are not ASCII taken for letters, whose case a search
     * leaves aside: in the UTF-8 locale every machine of its kind has, where it has one. And the
     * paths searched are the names they read, not patterns.
     */
    private static final Map<String, String> ENVIRONMENT = Map.of(
            "LC_ALL", System.getProperty("os.name", "").startsWith("Mac") ? "en_US.UTF-8" : "C.UTF-8", "GIT_LITERAL_PATHSPECS", "1");

    private GitLog() {
    }

    /**
     * The commits {@code criteria} asks for in the repository at {@code root}, the newest first.
     *
     * @param root the folder of the working tree, which the paths searched are relative to. A
     *        folder in it is refused: the paths would be taken from the wrong place, and the
     *        commits found would list no file of them
     */
    static GitHistory read(Path root, Criteria criteria) throws IOException {
        return read(root, criteria, 0);
    }

    /**
     * As {@link #read(Path, Criteria)}, past the first {@code skip} commits of the search: the next
     * ones of a search that had {@link GitHistory#more() more}.
     *
     * @throws IOException with what git said, when it could not search: no repository, no such
     *         revision
     */
    static GitHistory read(Path root, Criteria criteria, int skip) throws IOException {
        return read(root, criteria, skip, () -> false);
    }

    /**
     * As {@link #read(Path, Criteria, int)}, unless {@code cancelled} says meanwhile that what is
     * read is no longer wanted: git is then ended, or not started.
     *
     * @throws IOException with what git said, when it could not search
     * @throws CancellationException when cancelled, or interrupted
     */
    static GitHistory read(Path root, Criteria criteria, int skip, BooleanSupplier cancelled) throws IOException {
        if (criteria.limit() < 1) {
            return new GitHistory(List.of(), false);
        }
        requireRoot(root, cancelled);
        GitClient.Result result = GitClient.result(root, ENVIRONMENT, cancelled, arguments(criteria, skip));
        if (result.exitCode() != 0) {
            if (!hasCommits(root, cancelled) && isCheckedOut(root, start(criteria), cancelled)
                    && isUnbornOrNone(root, criteria.from(), cancelled)) {
                // A repository just made: no history yet, and that is no failure - also when the
                // branch it will have is asked for by its name. A commit to start from that there
                // is none of is one, as in any repository.
                return new GitHistory(List.of(), false);
            }
            throw new IOException(result.output().strip());
        }
        List<Commit> commits = parse(result.output());
        if (!criteria.paths().isEmpty()) {
            // Read with all each commit changed, so that a file moved is told as moved: what is
            // not of the paths searched is left out here.
            commits = commits.stream().map(commit -> new Commit(commit.id(), commit.parents(), commit.author(),
                    commit.email(), commit.date(), commit.message(), commit.changes().stream()
                            .filter(change -> within(change, criteria.paths())).toList())).toList();
        }
        // One more than the limit was asked for, to tell whether there is more.
        boolean more = commits.size() > criteria.limit();
        // Where it started from, for the commits past these: only where there are any, and not
        // for those commits themselves, which were asked for from there already.
        String start = more && skip == 0 ? resolved(root, start(criteria), cancelled) : null;
        return new GitHistory(more ? commits.subList(0, criteria.limit()) : commits, more, start);
    }

    /** The id of the commit {@code revision} stands at now, or {@code null} when git does not tell. */
    private static String resolved(Path root, String revision, BooleanSupplier cancelled) {
        GitClient.Result found = GitClient.result(root, ENVIRONMENT, cancelled, "rev-parse", "--quiet", "--verify",
                revision + "^{commit}");
        String id = found.output().strip();
        return found.exitCode() == 0 && id.matches("[0-9a-f]{40,64}") ? id : null;
    }

    /**
     * {@code criteria} for the commits past those a search found, started from {@code start},
     * the commit that search {@linkplain GitHistory#start() started from}: what it asks for is
     * then counted in the history as it was, whatever was committed to the branch since - a
     * commit made meanwhile would move every one after it down by one, and the next ones asked
     * for by how many are shown would start one too early. As it is, for {@code null}.
     */
    static Criteria startingAt(Criteria criteria, String start) {
        if (start == null) {
            return criteria;
        }
        boolean upTo = !blank(criteria.to()) && !isDate(criteria.to());
        return new Criteria(upTo ? criteria.revision() : start, criteria.message(), criteria.author(), criteria.from(),
                upTo ? start : criteria.to(), criteria.limit(), criteria.merges(), criteria.paths());
    }

    /**
     * All the files the commit {@code id} changed, whatever paths the search that found it was
     * for.
     */
    static List<Change> changes(Path root, String id) throws IOException {
        return changes(root, id, () -> false);
    }

    /**
     * As {@link #changes(Path, String)}, unless {@code cancelled} says meanwhile that what is read
     * is no longer wanted.
     *
     * @throws CancellationException when cancelled, or interrupted
     */
    static List<Change> changes(Path root, String id, BooleanSupplier cancelled) throws IOException {
        GitClient.Result result = GitClient.result(root, ENVIRONMENT, cancelled, "diff-tree", "-r", "-z", "-M", "-C", "--root",
                "--no-commit-id", "--name-status", FIRST_PARENT, revision(id));
        if (result.exitCode() != 0) {
            throw new IOException(result.output().strip());
        }
        return parseChanges(result.output());
    }

    /** The arguments of the {@code git log} that answers {@code criteria}. */
    static String[] arguments(Criteria criteria, int skip) throws IOException {
        // The messages as UTF-8, which is how they are read, whatever the configuration writes them in.
        List<String> args = new ArrayList<>(List.of("--no-pager", "-c", "i18n.logOutputEncoding=UTF-8", "log", "-z",
                "-M", "-C", "--name-status", FIRST_PARENT, FORMAT, "-n", String.valueOf(criteria.limit() + 1L)));
        if (!criteria.paths().isEmpty()) {
            // All a commit found changed, not only what is in the paths: a file moved out of them
            // or into them is one moved, not one deleted or added.
            args.add("--full-diff");
        }
        if (skip > 0) {
            args.add("--skip=" + skip);
        }
        if (!criteria.merges()) {
            args.add("--no-merges");
        }
        if (!blank(criteria.message()) || !blank(criteria.author())) {
            // As typed, not as a pattern, and whatever the case.
            args.add("--fixed-strings");
            args.add("--regexp-ignore-case");
        }
        if (!blank(criteria.message())) {
            args.add("--grep=" + criteria.message().strip());
        }
        if (!blank(criteria.author())) {
            args.add("--author=" + criteria.author().strip());
        }
        if (isDate(criteria.from())) {
            args.add("--since=" + criteria.from().strip() + " 00:00:00");
        }
        if (isDate(criteria.to())) {
            args.add("--until=" + criteria.to().strip() + " 23:59:59");
        }
        args.add(start(criteria));
        if (!blank(criteria.from()) && !isDate(criteria.from())) {
            // Down to the oldest wanted, itself included: not what it follows.
            args.add("--not");
            args.add(revision(criteria.from()) + "^@");
            args.add("--not");
        }
        args.add("--");
        args.addAll(criteria.paths());
        return args.toArray(String[]::new);
    }

    /** Where the search starts: the newest commit wanted, or the branch, or what is checked out. */
    private static String start(Criteria criteria) throws IOException {
        if (!blank(criteria.to()) && !isDate(criteria.to())) {
            return revision(criteria.to());
        }
        return blank(criteria.revision()) ? "HEAD" : revision(criteria.revision());
    }

    /**
     * Whether {@code revision} names what is checked out: {@code HEAD}, or the branch it is on,
     * which has no commit to be named by while the repository has none.
     */
    private static boolean isCheckedOut(Path root, String revision, BooleanSupplier cancelled) {
        if (revision.equals("HEAD")) {
            return true;
        }
        GitClient.Result head = GitClient.result(root, ENVIRONMENT, cancelled, "symbolic-ref", "--quiet", "HEAD");
        String ref = head.output().strip();
        return head.exitCode() == 0 && (revision.equals(ref) || ("refs/heads/" + revision).equals(ref));
    }

    /**
     * Whether {@code from}, the oldest commit wanted, is no reason for a repository without
     * commits to fail: none, a day, or what is checked out by its name.
     */
    private static boolean isUnbornOrNone(Path root, String from, BooleanSupplier cancelled) throws IOException {
        return blank(from) || isDate(from) || isCheckedOut(root, revision(from), cancelled);
    }

    /**
     * Refuses a folder inside a working tree: the paths of a search are relative to its root.
     * What is no repository at all is left for git to say.
     */
    private static void requireRoot(Path root, BooleanSupplier cancelled) throws IOException {
        if (Files.exists(root.resolve(".git"))) {
            return;
        }
        GitClient.Result top = GitClient.result(root, ENVIRONMENT, cancelled, "rev-parse", "--show-toplevel");
        if (top.exitCode() == 0 && !top.output().isBlank()) {
            Path found = Path.of(top.output().strip());
            boolean same;
            try {
                same = Files.isSameFile(found, root);
            } catch (IOException ex) {
                same = found.equals(root);
            }
            if (!same) {
                throw new IOException(NbBundle.getMessage(GitLog.class, "Git.history.notRoot", root, found));
            }
        }
    }

    /** Whether {@code change} is of one of {@code paths}, or of a file moved or copied from one. */
    private static boolean within(Change change, List<String> paths) {
        return paths.stream().anyMatch(path -> within(change.path(), path)
                || change.originalPath() != null && within(change.originalPath(), path));
    }

    /** Whether {@code file} is {@code path}, or in the folder it is. */
    private static boolean within(String file, String path) {
        String folder = path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
        return folder.isEmpty() || folder.equals(".") || file.equals(folder) || file.startsWith(folder + "/");
    }

    /** {@code text} as a revision git is given: not something it would take for an option. */
    private static String revision(String text) throws IOException {
        String revision = text.strip();
        if (revision.startsWith("-")) {
            throw new IOException("Not a revision: " + revision);
        }
        return revision;
    }

    /** Whether {@code text} is a day, as {@code YYYY-MM-DD}, and not a revision. */
    static boolean isDate(String text) {
        if (blank(text) || !text.strip().matches("\\d{4}-\\d{2}-\\d{2}")) {
            return false;
        }
        try {
            LocalDate.parse(text.strip());
            return true;
        } catch (DateTimeParseException ex) {
            return false;
        }
    }

    private static boolean hasCommits(Path root, BooleanSupplier cancelled) {
        GitClient.Result head = GitClient.result(root, ENVIRONMENT, cancelled, "rev-parse", "--quiet", "--verify", "HEAD");
        // Said with 1 and nothing else when there is none; anything else is a failure to tell.
        return !(head.exitCode() == 1 && head.output().isBlank());
    }

    /**
     * The commits in the output of the {@code git log} of {@link #arguments}: read one after the
     * other, each for as many fields as it has and then for its files, so that nothing a message
     * or the name of a file holds is taken for the start of the next.
     */
    static List<Commit> parse(String output) throws IOException {
        List<Commit> commits = new ArrayList<>();
        int at = 0;
        while (at < output.length()) {
            if (output.charAt(at) != COMMIT_START) {
                throw new IOException("Unexpected git log record: " + output.substring(at));
            }
            String[] fields = new String[FIELDS];
            int from = at + 1;
            for (int i = 0; i < FIELDS; i++) {
                int end = output.indexOf(END, from);
                if (end < 0) {
                    throw new IOException("Unexpected git log record: " + output.substring(at));
                }
                fields[i] = output.substring(from, end);
                from = end + 1;
            }
            if (from < output.length() && output.charAt(from) == END) {
                // The one git ends what it was told to write with, before the files.
                from++;
            }
            Instant date;
            try {
                date = Instant.ofEpochSecond(Long.parseLong(fields[4]));
            } catch (NumberFormatException ex) {
                throw new IOException("Unexpected git log date: " + fields[4], ex);
            }
            List<String> parents = fields[1].isBlank() ? List.of() : List.of(fields[1].split(" "));
            List<Change> changes = new ArrayList<>();
            at = readChanges(output, from, changes);
            // Without the line end git adds after the message, and nothing else of it.
            String message = fields[5].endsWith("\n") ? fields[5].substring(0, fields[5].length() - 1) : fields[5];
            commits.add(new Commit(fields[0], parents, fields[2], fields[3], date, message, changes));
        }
        return commits;
    }

    /**
     * The changes in what git lists with {@code --name-status -z}: a status and a path, each ended
     * by a NUL, and two paths - where it was, where it is - for a file renamed or copied.
     */
    static List<Change> parseChanges(String output) throws IOException {
        List<Change> changes = new ArrayList<>();
        int end = readChanges(output, 0, changes);
        if (end < output.length()) {
            throw new IOException("Unexpected git status record: " + output.substring(end));
        }
        return changes;
    }

    /**
     * Reads into {@code changes} those listed in {@code output} from {@code from} on, up to its end
     * or to where the next commit starts, and answers where that is.
     */
    private static int readChanges(String output, int from, List<Change> changes) throws IOException {
        int at = from;
        while (true) {
            // Between the message and the first status git leaves a line end.
            while (at < output.length() && Character.isWhitespace(output.charAt(at))) {
                at++;
            }
            if (at >= output.length() || output.charAt(at) == COMMIT_START) {
                return at;
            }
            int[] next = {at};
            String status = token(output, next).strip();
            if (status.isEmpty()) {
                at = next[0];
                continue;
            }
            VcsChangeKind kind = kind(status);
            boolean moved = kind == VcsChangeKind.RENAMED || kind == VcsChangeKind.COPIED;
            if (next[0] >= output.length()) {
                throw new IOException("Unexpected git status record: " + status);
            }
            String original = moved ? token(output, next) : null;
            if (next[0] >= output.length()) {
                throw new IOException("Unexpected git status record: " + status);
            }
            changes.add(new Change(kind, token(output, next), original));
            at = next[0];
        }
    }

    /** What {@code output} has from {@code at[0]} to the next NUL, or to its end; moves past it. */
    private static String token(String output, int[] at) {
        int end = output.indexOf(END, at[0]);
        String token = output.substring(at[0], end < 0 ? output.length() : end);
        at[0] = end < 0 ? output.length() : end + 1;
        return token;
    }

    private static VcsChangeKind kind(String status) throws IOException {
        return switch (status.charAt(0)) {
            case 'A' -> VcsChangeKind.ADDED;
            case 'M' -> VcsChangeKind.MODIFIED;
            case 'D' -> VcsChangeKind.DELETED;
            case 'R' -> VcsChangeKind.RENAMED;
            case 'C' -> VcsChangeKind.COPIED;
            case 'T' -> VcsChangeKind.TYPE_CHANGED;
            default -> throw new IOException("Unexpected git status: " + status);
        };
    }

    private static boolean blank(String text) {
        return text == null || text.isBlank();
    }
}
