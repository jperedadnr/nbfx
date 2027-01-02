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

import java.util.Objects;
import javafx.css.PseudoClass;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Label;
import javafx.scene.control.Separator;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import org.openide.util.NbBundle;

/**
 * The find bar of a terminal, under it: the one of the consoles of the Output view, less the
 * regular expressions. What is typed is looked for at once in what the terminal shows and in
 * what scrolled off it; the matches are marked, and the one gone to is selected, so that Copy
 * takes it. Enter goes to the next match, Shift+Enter to the previous one, Escape closes the bar
 * and gives the terminal the keyboard.
 */
final class TerminalFindBar extends HBox {

    private static final PseudoClass NOT_FOUND = PseudoClass.getPseudoClass("not-found");

    private final TerminalView view;
    private final TextField field = new TextField();
    private final Button previous = button("find_previous", "TIP_FindPrevious");
    private final Button next = button("find_next", "TIP_FindNext");
    private final ToggleButton matchCase = toggle("matchCase", "TIP_MatchCase");
    private final Label counter = new Label();

    TerminalFindBar(TerminalView view) {
        this.view = view;
        getStyleClass().add("terminal-find-bar");
        setAlignment(Pos.CENTER_LEFT);
        setMinWidth(0);
        setVisible(false);
        setManaged(false);

        Label label = new Label(message("LBL_Find"));
        label.getStyleClass().add("find-label");
        label.setLabelFor(field);
        field.getStyleClass().add("find-field");
        field.setTooltip(new Tooltip(message("TIP_FindField")));
        field.setPrefColumnCount(24);
        counter.getStyleClass().add("find-counter");
        counter.setMinWidth(Region.USE_PREF_SIZE);
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        spacer.setMinWidth(0);
        Button close = new Button("\u2715");
        close.getStyleClass().add("find-close");
        close.setFocusTraversable(false);
        close.setTooltip(new Tooltip(message("TIP_CloseFind")));
        close.setAccessibleText(message("TIP_CloseFind"));
        getChildren().addAll(label, field, previous, next, new Separator(Orientation.VERTICAL),
                matchCase, spacer, counter, close);

        field.textProperty().subscribe(value -> search());
        matchCase.selectedProperty().subscribe(value -> search());
        previous.setOnAction(event -> view.findPrevious());
        next.setOnAction(event -> view.findNext());
        close.setOnAction(event -> view.closeFind());
        addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ESCAPE) {
                view.closeFind();
                event.consume();
            } else if (event.getCode() == KeyCode.ENTER) {
                if (event.isShiftDown()) {
                    view.findPrevious();
                } else {
                    view.findNext();
                }
                event.consume();
            }
        });
    }

    /** Shows the bar with the keyboard in its field, what was looked for last selected: what is typed takes its place. */
    void open() {
        setManaged(true);
        setVisible(true);
        search();
        field.requestFocus();
        field.selectAll();
    }

    /** Hides the bar; the marks are the view's to take off. */
    void close() {
        setVisible(false);
        setManaged(false);
    }

    private void search() {
        if (isVisible()) {
            view.find(field.getText(), matchCase.isSelected());
        }
    }

    /** Says which of how many matches the view is at; that there are none, when something is looked for. */
    void showCount(int current, int total) {
        boolean looking = field.getText() != null && !field.getText().isEmpty();
        pseudoClassStateChanged(NOT_FOUND, looking && total == 0);
        previous.setDisable(total == 0);
        next.setDisable(total == 0);
        counter.setText(!looking ? "" : total == 0 ? message("MSG_NoMatches")
                : current < 0 ? NbBundle.getMessage(TerminalFindBar.class, "MSG_Matches", total)
                : NbBundle.getMessage(TerminalFindBar.class, "MSG_MatchOf", current + 1, total));
    }

    /** The field what is looked for is typed in, for tests. */
    TextField field() {
        return field;
    }

    /** What the bar says of the matches, for tests. */
    String counterText() {
        return counter.getText();
    }

    ToggleButton matchCaseToggle() {
        return matchCase;
    }

    private static Button button(String icon, String tooltipKey) {
        Button button = new Button();
        decorate(button, icon, tooltipKey);
        return button;
    }

    private static ToggleButton toggle(String icon, String tooltipKey) {
        ToggleButton button = new ToggleButton();
        decorate(button, icon, tooltipKey);
        return button;
    }

    /** The icons are those of the find bar of the code editor and of the consoles, NetBeans' (Apache 2.0). */
    private static void decorate(ButtonBase button, String icon, String tooltipKey) {
        ImageView image = new ImageView(new Image(Objects.requireNonNull(
                TerminalFindBar.class.getResource("icons/" + icon + ".png")).toExternalForm()));
        image.setFitWidth(16);
        image.setFitHeight(16);
        image.setPreserveRatio(true);
        button.setGraphic(image);
        button.setTooltip(new Tooltip(message(tooltipKey)));
        button.setAccessibleText(message(tooltipKey));
        button.getStyleClass().add("find-tool-button");
        button.setFocusTraversable(false);
    }

    private static String message(String key) {
        return NbBundle.getMessage(TerminalFindBar.class, key);
    }
}
