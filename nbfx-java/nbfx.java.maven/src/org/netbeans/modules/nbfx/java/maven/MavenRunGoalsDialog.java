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
package org.netbeans.modules.nbfx.java.maven;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Supplier;
import javafx.application.Platform;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Window;
import org.netbeans.modules.nbfx.ide.build.BuildProcesses;
import org.netbeans.modules.nbfx.java.maven.MavenRunGoals.Choice;
import org.openide.util.NbBundle;
import org.openide.util.RequestProcessor;

/**
 * Asks what <em>Run</em> runs in a Maven project: a line to write what {@code mvn} is given,
 * with the main classes of the project to pick from, and whether to keep the answer. It is
 * asked at once: the main classes are looked for meanwhile, and the user may write and run
 * before they are found.
 */
final class MavenRunGoalsDialog implements MavenRunGoals.Chooser {

    /** Looks for the main classes of a question that is open; its thread is interrupted when the question is answered first. */
    private static final RequestProcessor LOOKING = new RequestProcessor("Maven main classes", 1, true);

    @Override
    public Choice choose(String name, Supplier<List<String>> candidates) {
        if (Platform.isFxApplicationThread()) {
            return ask(name, candidates);
        }
        CompletableFuture<Choice> answer = new CompletableFuture<>();
        Question question = new Question();
        // Throws without a user interface: there is nobody to ask.
        Platform.runLater(() -> {
            try {
                answer.complete(question.withdrawn ? null : ask(name, candidates, question));
            } catch (RuntimeException ex) {
                answer.completeExceptionally(ex);
            }
        });
        // The build stopped while its question is open: the question goes, answered with nothing.
        BuildProcesses.onStop(() -> Platform.runLater(question::withdraw));
        try {
            return answer.join();
        } catch (CompletionException ex) {
            throw new IllegalStateException(ex.getCause());
        } finally {
            BuildProcesses.onStop(null);
        }
    }

    /** The question as it is asked, to take back; of the JavaFX thread. */
    private static final class Question {

        private Dialog<ButtonType> dialog;
        private boolean withdrawn;
        private boolean answered;

        void withdraw() {
            withdrawn = true;
            if (dialog != null) {
                dialog.close();
            }
        }
    }

    private static Choice ask(String name, Supplier<List<String>> candidates) {
        return ask(name, candidates, new Question());
    }

    /**
     * Asks at once, with nothing to pick from yet: the main classes are looked for while the
     * question is open, and offered when they are found - if it is still open then.
     */
    private static Choice ask(String name, Supplier<List<String>> candidates, Question asked) {
        Dialog<ButtonType> dialog = new Dialog<>();
        asked.dialog = dialog;
        dialog.setTitle(message("RunGoals.title"));
        dialog.setHeaderText(null);
        Window owner = Window.getWindows().stream().filter(Window::isFocused).findFirst().orElse(null);
        if (owner != null) {
            dialog.initOwner(owner);
            dialog.initModality(Modality.WINDOW_MODAL);
        }
        Label question = new Label(message("RunGoals.question.looking", name));
        question.setWrapText(true);
        ComboBox<String> goals = new ComboBox<>();
        goals.setEditable(true);
        goals.setMaxWidth(Double.MAX_VALUE);
        goals.setPrefWidth(520);
        goals.getEditor().setPromptText(message("RunGoals.prompt"));
        RequestProcessor.Task looking = LOOKING.post(() -> {
            List<String> found;
            try {
                found = candidates.get();
            } catch (RuntimeException | LinkageError ex) {
                found = List.of();
            }
            List<String> offered = found == null ? List.of() : found;
            Platform.runLater(() -> {
                if (asked.dialog != dialog || asked.answered) {
                    return;
                }
                question.setText(message(offered.isEmpty() ? "RunGoals.question.none" : "RunGoals.question", name));
                goals.getItems().setAll(offered);
                // Not over what the user wrote meanwhile.
                if (!offered.isEmpty() && goals.getEditor().getText().isBlank()) {
                    goals.getSelectionModel().selectFirst();
                }
            });
        });
        CheckBox keep = new CheckBox(message("RunGoals.keep"));
        keep.setSelected(true);
        // What Maven will not know what to do with is said as it is written: it can still be run.
        Label unknown = new Label();
        unknown.setWrapText(true);
        // The colour of what is wrong, of the theme: the theme styles every window, this one too.
        unknown.setStyle("-fx-text-fill: -nbfx-danger;");
        unknown.setMinHeight(Region.USE_PREF_SIZE);
        unknown.managedProperty().bind(unknown.visibleProperty());
        unknown.visibleProperty().bind(unknown.textProperty().isNotEmpty());
        unknown.textProperty().bind(goals.getEditor().textProperty().map(text -> {
            List<String> words = MavenRunGoals.unknown(MavenRunGoals.split(text));
            return words.isEmpty() ? "" : message("RunGoals.unknown", String.join(", ", words));
        }).orElse(""));
        // The dialog is as high as what it shows: with the line or without it, and with its lines.
        unknown.textProperty().addListener((text, was, now) -> Platform.runLater(() -> {
            Window window = dialog.getDialogPane().getScene() == null ? null : dialog.getDialogPane().getScene().getWindow();
            if (window != null && window.isShowing()) {
                window.sizeToScene();
            }
        }));
        VBox content = new VBox(10, question, goals, unknown, keep);
        content.setPrefWidth(540);
        dialog.getDialogPane().setContent(content);
        ButtonType run = new ButtonType(message("RunGoals.run"), ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().setAll(run, ButtonType.CANCEL);
        dialog.getDialogPane().lookupButton(run).disableProperty()
                .bind(goals.getEditor().textProperty().map(text -> text.isBlank()).orElse(true));
        Platform.runLater(goals::requestFocus);
        ButtonType pressed = dialog.showAndWait().orElse(ButtonType.CANCEL);
        // Answered, or taken back: nobody waits for the main classes any more.
        asked.answered = true;
        looking.cancel();
        if (pressed != run || asked.withdrawn) {
            return null;
        }
        List<String> chosen = MavenRunGoals.split(goals.getEditor().getText());
        return chosen == null ? null : new Choice(chosen, keep.isSelected());
    }

    private static String message(String key, Object... arguments) {
        return NbBundle.getMessage(MavenRunGoalsDialog.class, key, arguments);
    }
}
