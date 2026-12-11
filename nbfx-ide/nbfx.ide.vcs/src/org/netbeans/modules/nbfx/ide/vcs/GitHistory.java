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

import java.io.File;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.netbeans.modules.nbfx.ide.vcs.model.VcsChangeKind;

/**
 * What a search of the history of a repository found: the commits, the newest first, and whether
 * there are more than were asked for.
 *
 * @param commits the commits found, no more than the limit of the search, in the order git
 *        lists them: by when each was committed, the newest first. The {@link Commit#date() date}
 *        a commit is told with is that of its author, so that one rebased or picked from another
 *        branch may be told with a date older than that of the commit after it
 * @param more whether the search would have found more commits with a higher limit
 * @param start the id of the commit the search started from - what the branch or the revision it
 *        was asked for stood at - or {@code null} when that is not known: the commits past those
 *        found are asked for from it, so that they are those of the same history, also once the
 *        branch has moved
 * @since 1.7
 */
record GitHistory(List<Commit> commits, boolean more, String start) {

    /** What was found, with where the search started from not known. */
    GitHistory(List<Commit> commits, boolean more) {
        this(commits, more, null);
    }

    /**
     * How many characters of the id of a commit tell it to the user: the seven git starts from,
     * whatever more it would take to tell the commit from every other in a large repository.
     */
    private static final int SHORT_ID_LENGTH = 7;

    GitHistory {
        commits = List.copyOf(commits);
    }

    /** The start of {@code id}, the id of a commit, as the user is told one. */
    static String shortId(String id) {
        return id.length() <= SHORT_ID_LENGTH ? id : id.substring(0, SHORT_ID_LENGTH);
    }

    /**
     * One commit.
     *
     * @param id its full id
     * @param parents the ids of the commits it follows: none for the first of a repository, two or
     *        more for a merge
     * @param author who wrote the change. Read as UTF-8, as is the message: git writes both so
     *        for a commit that says what it was written in, but one of an old repository, in
     *        another encoding and without saying which, is read with the letters that are not
     *        ASCII lost. So is the name of a file that is not UTF-8
     * @param email the address of the author
     * @param date when the author wrote it: not when it was committed, which is later for a
     *        commit that was rebased or picked from another branch
     * @param message the whole message, without the line end git adds after it
     * @param changes the files it changed, compared with its first parent; when the search was
     *        for some paths, only those among them, and those moved or copied from or to them.
     *        None for a commit made with no change, and for a merge that brought nothing to the
     *        branch it was made on. A search for some paths may find such a merge too, when the
     *        branch it merged changed them: it is then listed with no file
     */
    record Commit(String id, List<String> parents, String author, String email, Instant date, String message,
            List<Change> changes) {

        Commit {
            parents = List.copyOf(parents);
            changes = List.copyOf(changes);
        }

        /** The start of the id, as the user is told a commit. */
        String shortId() {
            return GitHistory.shortId(id);
        }

        /**
         * The first line of the message that says something: what the commit is called in a list.
         * Empty for a commit without a message.
         */
        String summary() {
            return message.lines().map(String::strip).filter(line -> !line.isEmpty()).findFirst().orElse("");
        }

        /** Whether the commit joins two or more lines of history. */
        boolean isMerge() {
            return parents.size() > 1;
        }
    }

    /**
     * A file a commit changed.
     *
     * @param kind how: added, modified, deleted, renamed, copied, or changed in type. A file is
     *        told as copied when what it was copied from changed in the same commit, which is
     *        where git looks for it; a copy of a file left as it was is one added
     * @param path the file, relative to the repository root, with {@code /} between its folders
     * @param originalPath where a renamed file was, or what a copied one was copied from; else
     *        {@code null}
     */
    record Change(VcsChangeKind kind, String path, String originalPath) {
    }

    /**
     * What to search the history for. Every text may be {@code null} or blank for no such limit.
     *
     * @param revision the branch, tag or commit whose history is searched; that checked out if
     *        none. Left aside when {@code to} is a revision: the history searched is then that
     *        one's, whatever branch it is of
     * @param message text the message of a commit holds, whatever the case of its letters - of all
     *        letters where the machine has the UTF-8 locale git is run in, else of those of ASCII
     * @param author text the name or the address of the author holds, whatever the case, as
     *        {@code message}
     * @param from the oldest commit wanted: a revision, itself included, or a date as
     *        {@code YYYY-MM-DD}, that day included. A day is one of the time of the machine, and
     *        of when the commit was made, as git has it: not of the date of the author a commit
     *        is {@link Commit#date() told with}, which is another for one rebased or picked
     * @param to the newest commit wanted: a revision or a date, as {@code from}
     * @param limit how many commits to find at most; none for less than one
     * @param merges whether the commits that merge others are wanted too
     * @param paths the files and folders, relative to the repository root, whose changes are
     *        searched; all the repository if empty. Each is the name it reads, not a pattern,
     *        and is kept as git tells a path: {@code ./src}, {@code src//a} and {@code src/} are
     *        {@code src} and {@code src/a}, and the root itself ({@code .}) is all the
     *        repository; {@code a/../b} is {@code b}. One that is absolute, or that leaves the
     *        root with {@code ..}, is refused, wherever it stands among the others
     * @throws IllegalArgumentException for a path that is not one inside the repository
     */
    record Criteria(String revision, String message, String author, String from, String to, int limit,
            boolean merges, List<String> paths) {

        /** How many commits a search finds unless told otherwise, as in NetBeans. */
        static final int DEFAULT_LIMIT = 50;

        Criteria {
            paths = normalized(paths);
        }

        /**
         * {@code paths} as git tells them, to be compared with the files of a commit; none when
         * one of them is the root, which is all there is to search.
         */
        private static List<String> normalized(List<String> paths) {
            List<String> kept = new ArrayList<>();
            boolean whole = false;
            // Each of them is looked at, whatever the others are: one that is no path of the
            // repository is refused wherever it stands among them.
            for (String path : paths) {
                // The separator of the machine is no part of a name there; elsewhere it may be,
                // as may a letter and a colon at the start, which is a drive on Windows only.
                boolean windows = File.separatorChar == '\\';
                String slashed = windows ? path.replace('\\', '/') : path;
                if (slashed.startsWith("/") || windows && slashed.matches("[A-Za-z]:.*")) {
                    throw new IllegalArgumentException("Not relative to the repository root: " + path);
                }
                List<String> names = new ArrayList<>();
                for (String name : slashed.split("/")) {
                    if (name.equals("..")) {
                        // Up one folder, while there is one to go up from inside the repository.
                        if (names.isEmpty()) {
                            throw new IllegalArgumentException("Outside the repository root: " + path);
                        }
                        names.remove(names.size() - 1);
                    } else if (!name.isEmpty() && !name.equals(".")) {
                        names.add(name);
                    }
                }
                if (names.isEmpty()) {
                    whole = true;
                    continue;
                }
                String joined = String.join("/", names);
                if (windows && joined.matches("[A-Za-z]:.*")) {
                    // A drive it comes to once its dots are gone: "a/../C:/x".
                    throw new IllegalArgumentException("Not relative to the repository root: " + path);
                }
                if (!kept.contains(joined)) {
                    kept.add(joined);
                }
            }
            return whole ? List.of() : List.copyOf(kept);
        }

        /** The last commits of what is checked out that changed {@code paths}, merges included. */
        static Criteria of(List<String> paths) {
            return new Criteria(null, null, null, null, null, DEFAULT_LIMIT, true, paths);
        }
    }
}
