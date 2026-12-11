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

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import javafx.geometry.HPos;
import javafx.geometry.VPos;
import javafx.scene.Node;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.Pane;
import org.openide.util.NbBundle;

/**
 * The way to what a history is of, in the bar of the history: the repository and each folder
 * down to it a link that opens the history of that one, and at its end the name of the file or
 * folder the history is of, which is no link - it is the one shown. Folders may be left out of
 * it: those between a project and its sources, which every file of the project is under.
 * <p>
 * It takes the room that is left in the bar, down to none. With less room than the way is long,
 * the folders give way from the repository on, whole ones, and what is left out is said by three
 * dots before the rest: the folders next to what is shown are the ones gone to most. The name at
 * its end is the last to give way, and is cut when it has not the room of its own.
 * Must be made and used on the JavaFX Application Thread.
 */
final class GitHistoryPathWay extends Pane {

    /** Said in place of the folders left out. */
    private final Label more = new Label("…");
    /** A link and what parts it from the next, for each folder, and the name at the end. */
    private final List<Node> parts = new ArrayList<>();
    private final List<Hyperlink> links = new ArrayList<>();

    /**
     * @param repository what the repository is called: its first link
     * @param path the way in the repository, with {@code /} between its folders; not empty
     * @param opener handed the way of the link chosen: empty for the repository
     */
    GitHistoryPathWay(String repository, String path, Consumer<String> opener) {
        this(repository, path, opener, Set.of());
    }

    /**
     * As the constructor above, with folders that are on the way and are not shown.
     *
     * @param omitted the ways, in the repository, of the folders that have no link
     */
    GitHistoryPathWay(String repository, String path, Consumer<String> opener, Set<String> omitted) {
        Objects.requireNonNull(opener);
        getStyleClass().add("git-history-path-way");
        more.getStyleClass().add("git-history-path-separator");
        // Until the way is laid out with less room than it is long, nothing is left out.
        more.setVisible(false);
        List<String> names = new ArrayList<>();
        for (String name : path.split("/")) {
            if (!name.isEmpty()) {
                names.add(name);
            }
        }
        StringBuilder way = new StringBuilder();
        for (int i = 0; i < names.size(); i++) {
            String to = way.toString();
            way.append(i == 0 ? "" : "/").append(names.get(i));
            if (i > 0 && omitted.contains(to)) {
                continue;
            }
            parts.add(link(i == 0 ? repository : names.get(i - 1), to, i == 0 ? repository : to, opener));
            Label parting = new Label("/");
            parting.getStyleClass().add("git-history-path-separator");
            parts.add(parting);
        }
        Label name = new Label(names.isEmpty() ? "" : names.get(names.size() - 1));
        name.getStyleClass().add("git-history-path-name");
        // Names are user data: an underscore in one is no mnemonic.
        name.setMnemonicParsing(false);
        parts.add(name);
        getChildren().add(more);
        getChildren().addAll(parts);
    }

    private Hyperlink link(String text, String way, String told, Consumer<String> opener) {
        Hyperlink link = new Hyperlink(text);
        link.setMnemonicParsing(false);
        String tip = NbBundle.getMessage(GitHistoryPathWay.class, "Git.history.path.open", told);
        link.setTooltip(new Tooltip(tip));
        link.setAccessibleText(tip);
        link.setOnAction(event -> {
            // Chosen once, it is not shown as a link followed.
            link.setVisited(false);
            opener.accept(way);
        });
        links.add(link);
        return link;
    }

    /** The links, from the repository on. */
    List<Hyperlink> links() {
        return List.copyOf(links);
    }

    /** What is read of the way as it is laid out, each part by a space from the next. */
    String shown() {
        List<String> texts = new ArrayList<>();
        for (Node child : getChildren()) {
            if (child.isVisible()) {
                texts.add(child instanceof Hyperlink link ? link.getText() : ((Label) child).getText());
            }
        }
        return String.join(" ", texts);
    }

    @Override
    protected double computeMinWidth(double height) {
        return 0;
    }

    @Override
    protected double computePrefWidth(double height) {
        double width = snappedLeftInset() + snappedRightInset();
        for (Node part : parts) {
            width += widthOf(part);
        }
        return width;
    }

    @Override
    protected double computeMinHeight(double width) {
        return computePrefHeight(width);
    }

    @Override
    protected double computePrefHeight(double width) {
        double height = 0;
        for (Node child : getChildren()) {
            height = Math.max(height, snapSizeY(child.prefHeight(-1)));
        }
        return snappedTopInset() + height + snappedBottomInset();
    }

    private double widthOf(Node part) {
        return snapSizeX(part.prefWidth(-1));
    }

    @Override
    protected void layoutChildren() {
        double left = snappedLeftInset();
        double top = snappedTopInset();
        double width = Math.max(0, getWidth() - left - snappedRightInset());
        double height = Math.max(0, getHeight() - top - snappedBottomInset());
        double needed = 0;
        for (Node part : parts) {
            needed += widthOf(part);
        }
        // The first part that is shown: a link, or the name at the end.
        int first = 0;
        boolean cut = needed > width + 0.5;
        if (cut) {
            first = parts.size() - 1;
            double room = width - widthOf(more);
            double taken = widthOf(parts.get(first));
            while (first >= 2 && taken + widthOf(parts.get(first - 1)) + widthOf(parts.get(first - 2)) <= room) {
                taken += widthOf(parts.get(first - 1)) + widthOf(parts.get(first - 2));
                first -= 2;
            }
        }
        double x = left;
        more.setVisible(cut);
        if (cut) {
            double dots = Math.min(widthOf(more), width);
            layoutInArea(more, x, top, dots, height, 0, HPos.LEFT, VPos.CENTER);
            x += dots;
        }
        for (int i = 0; i < parts.size(); i++) {
            Node part = parts.get(i);
            // One that is not shown is not gone to with the keyboard either.
            part.setVisible(i >= first);
            if (i >= first) {
                double room = Math.max(0, Math.min(widthOf(part), left + width - x));
                layoutInArea(part, x, top, room, height, 0, HPos.LEFT, VPos.CENTER);
                x += room;
            }
        }
    }
}
