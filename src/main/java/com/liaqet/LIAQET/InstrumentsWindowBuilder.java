package com.liaqet.LIAQET;

import javafx.application.Platform;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

/**
 * Отдельное окно управления инструментами: Поиск по реестру Мосбиржи и Избранное.
 */
public class InstrumentsWindowBuilder {

    private static Stage currentStage;

    public static void openInstrumentsWindow(KiraUiController controller,
                                             TextField mainTickerInput,
                                             ObservableList<InstrumentItem> searchObservableList,
                                             ObservableList<InstrumentItem> favObservableList,
                                             Button favBtn,
                                             TextArea aiResponseArea) {
        Platform.runLater(() -> {
            if (favBtn.getParent() instanceof javafx.scene.layout.Pane p) {
                p.getChildren().remove(favBtn);
            }
            if (currentStage != null && currentStage.isShowing()) {
                controller.updateFavButtonState(favBtn);
                currentStage.requestFocus();
                return;
            }

            Stage stage = new Stage();
            stage.setTitle("🔍 Поиск и Избранные инструменты LIAQET");
            stage.setMinWidth(680);
            stage.setMinHeight(420);

            TextField modalSearchInput = new TextField(mainTickerInput.getText());
            modalSearchInput.setPromptText("Введите тикер или название (например, SBER, NG, Si)...");
            modalSearchInput.setStyle("-fx-background-color: #0d1117; -fx-text-fill: #ffffff; -fx-border-color: #30363d; -fx-border-radius: 4; -fx-padding: 6 10 6 10;");
            HBox.setHgrow(modalSearchInput, Priority.ALWAYS);

            Button searchBtn = new Button("Найти");
            searchBtn.setStyle("-fx-background-color: #00a0ff; -fx-text-fill: #ffffff; -fx-font-weight: bold; -fx-cursor: hand; -fx-padding: 6 16 6 16;");

            searchBtn.setOnAction(e -> {
                String q = modalSearchInput.getText().trim();
                mainTickerInput.setText(q);
                controller.handleSearchAction(q, searchObservableList, aiResponseArea);
            });

            modalSearchInput.setOnKeyPressed(event -> {
                if (event.getCode() == javafx.scene.input.KeyCode.ENTER) {
                    searchBtn.fire();
                }
            });

            controller.updateFavButtonState(favBtn);

            // Порядок слева направо: [Поле поиска] -> [Найти] -> [В Избранном]
            HBox topBar = new HBox(10, modalSearchInput, searchBtn, favBtn);
            topBar.setPadding(new Insets(12));
            topBar.setAlignment(Pos.CENTER_LEFT);
            topBar.setStyle("-fx-background-color: #161b22; -fx-border-color: #30363d; -fx-border-width: 0 0 1 0;");

            ListView<InstrumentItem> searchListView = new ListView<>(searchObservableList);
            searchListView.setStyle("-fx-control-inner-background: #0d1117; -fx-text-fill: #ffffff; -fx-font-family: 'Consolas'; -fx-border-color: #30363d;");

            ListView<InstrumentItem> favListView = new ListView<>(favObservableList);
            favListView.setStyle("-fx-control-inner-background: #0d1117; -fx-text-fill: #ffffff; -fx-font-family: 'Consolas'; -fx-border-color: #30363d;");

            searchListView.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, newVal) -> {
                if (newVal != null) {
                    controller.selectAssetForAnalysis(newVal, mainTickerInput, aiResponseArea);
                    controller.updateFavButtonState(favBtn);
                }
            });

            favListView.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, newVal) -> {
                if (newVal != null) {
                    controller.selectAssetForAnalysis(newVal, mainTickerInput, aiResponseArea);
                    controller.updateFavButtonState(favBtn);
                }
            });

            VBox searchBox = new VBox(6);
            Label searchHeader = new Label("РЕЗУЛЬТАТЫ ПОИСКА (Клик для загрузки)");
            searchHeader.setStyle("-fx-text-fill: #00a0ff; -fx-font-size: 11px; -fx-font-weight: bold;");
            VBox.setVgrow(searchListView, Priority.ALWAYS);
            searchBox.getChildren().addAll(searchHeader, searchListView);
            HBox.setHgrow(searchBox, Priority.ALWAYS);

            VBox favBox = new VBox(6);
            Label favHeader = new Label("ИЗБРАННЫЕ ИНСТРУМЕНТЫ (Клик для загрузки)");
            favHeader.setStyle("-fx-text-fill: #00ff96; -fx-font-size: 11px; -fx-font-weight: bold;");
            VBox.setVgrow(favListView, Priority.ALWAYS);
            favBox.getChildren().addAll(favHeader, favListView);
            HBox.setHgrow(favBox, Priority.ALWAYS);

            HBox listsPane = new HBox(14, searchBox, favBox);
            listsPane.setPadding(new Insets(14));
            VBox.setVgrow(listsPane, Priority.ALWAYS);

            VBox root = new VBox(topBar, listsPane);
            root.setStyle("-fx-background-color: #11141a;");

            stage.setScene(new Scene(root, 720, 460));
            currentStage = stage;
            stage.show();
        });
    }
}
