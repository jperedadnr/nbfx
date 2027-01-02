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
import javafx.application.Platform;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Window;
import org.netbeans.modules.nbfx.ide.build.BuildProcesses;
import org.netbeans.modules.nbfx.java.maven.MavenRunGoals.Choice;
import org.openide.util.NbBundle;

/**
 * Asks what <em>Run</em> runs in a Maven project: a line to write what {@code mvn} is given,
 * with the main classes of the project to pick from, and whether to keep the answer.
 */
final class MavenRunGoalsDialog implements MavenRunGoals.Chooser {

    @Override
    public Choice choose(String name, List<String> candidates) {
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

        void withdraw() {
            withdrawn = true;
            if (dialog != null) {
                dialog.close();
            }
        }
    }

    private static Choice ask(String name, List<String> candidates) {
        return ask(name, candidates, new Question());
    }

    private static Choice ask(String name, List<String> candidates, Question asked) {
        Dialog<ButtonType> dialog = new Dialog<>();
        asked.dialog = dialog;
        dialog.setTitle(message("RunGoals.title"));
        dialog.setHeaderText(null);
        Window owner = Window.getWindows().stream().filter(Window::isFocused).findFirst().orElse(null);
        if (owner != null) {
            dialog.initOwner(owner);
            dialog.initModality(Modality.WINDOW_MODAL);
        }
        Label question = new Label(message(candidates.isEmpty() ? "RunGoals.question.none" : "RunGoals.question", name));
        question.setWrapText(true);
        ComboBox<String> goals = new ComboBox<>();
        goals.getItems().setAll(candidates);
        goals.setEditable(true);
        goals.setMaxWidth(Double.MAX_VALUE);
        goals.setPrefWidth(520);
        goals.getEditor().setPromptText(message("RunGoals.prompt"));
        if (!candidates.isEmpty()) {
            goals.getSelectionModel().selectFirst();
        }
        CheckBox keep = new CheckBox(message("RunGoals.keep"));
        keep.setSelected(true);
        VBox content = new VBox(10, question, goals, keep);
        content.setPrefWidth(540);
        dialog.getDialogPane().setContent(content);
        ButtonType run = new ButtonType(message("RunGoals.run"), ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().setAll(run, ButtonType.CANCEL);
        dialog.getDialogPane().lookupButton(run).disableProperty()
                .bind(goals.getEditor().textProperty().map(text -> text.isBlank()).orElse(true));
        Platform.runLater(goals::requestFocus);
        if (dialog.showAndWait().orElse(ButtonType.CANCEL) != run || asked.withdrawn) {
            return null;
        }
        List<String> chosen = MavenRunGoals.split(goals.getEditor().getText());
        return chosen == null ? null : new Choice(chosen, keep.isSelected());
    }

    private static String message(String key, Object... arguments) {
        return NbBundle.getMessage(MavenRunGoalsDialog.class, key, arguments);
    }
}
