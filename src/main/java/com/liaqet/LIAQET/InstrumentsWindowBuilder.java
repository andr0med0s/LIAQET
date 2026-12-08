package com.liaqet.LIAQET;

import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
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
 * Отдельное окно управления инструментами: Поиск по реестру Мосбиржи, подбор по бюджету и Избранное.
 */
@SuppressWarnings("unchecked")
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
            stage.setTitle("🔍 Поиск, Подбор по бюджету и Избранное LIAQET");
            stage.setMinWidth(860);
            stage.setMinHeight(500);

            // --- Строка 1: Поиск по тикеру / названию ---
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

            HBox searchRow = new HBox(10, modalSearchInput, searchBtn, favBtn);
            searchRow.setAlignment(Pos.CENTER_LEFT);

            // --- Строка 2: Скринер-подборщик по бюджету (Фьючерсы по ГО / Акции по лоту) ---
            Label budgetLabel = new Label("Бюджет (руб.):");
            budgetLabel.setStyle("-fx-text-fill: #8b949e; -fx-font-size: 12px; -fx-font-weight: bold;");

            TextField budgetInput = new TextField("5000");
            budgetInput.setPrefWidth(85);
            budgetInput.setStyle("-fx-background-color: #0d1117; -fx-text-fill: #00ff96; -fx-font-weight: bold; -fx-border-color: #30363d; -fx-border-radius: 4; -fx-padding: 5 8 5 8;");

            CheckBox reserveCheck = new CheckBox("Запас 30% на маржу");
            reserveCheck.setSelected(true);
            reserveCheck.setStyle("-fx-text-fill: #c9d1d9; -fx-font-size: 12px; -fx-cursor: hand;");

            Button pickFuturesBtn = new Button("Подобрать фьючерсы");
            pickFuturesBtn.setStyle("-fx-background-color: #1f6feb; -fx-text-fill: #ffffff; -fx-font-weight: bold; -fx-cursor: hand; -fx-padding: 5 12 5 12;");

            Button pickSharesBtn = new Button("Акции по бюджету");
            pickSharesBtn.setStyle("-fx-background-color: #238636; -fx-text-fill: #ffffff; -fx-font-weight: bold; -fx-cursor: hand; -fx-padding: 5 12 5 12;");

            pickFuturesBtn.setOnAction(e -> {
                double budget = parseBudget(budgetInput, aiResponseArea);
                if (budget > 0) {
                    controller.handleBudgetFuturesSearch(budget, reserveCheck.isSelected(), searchObservableList, aiResponseArea);
                }
            });

            pickSharesBtn.setOnAction(e -> {
                double budget = parseBudget(budgetInput, aiResponseArea);
                if (budget > 0) {
                    controller.handleBudgetSharesSearch(budget, searchObservableList, aiResponseArea);
                }
            });

            HBox budgetRow = new HBox(10, budgetLabel, budgetInput, reserveCheck, pickFuturesBtn, pickSharesBtn);
            budgetRow.setAlignment(Pos.CENTER_LEFT);

            VBox topBar = new VBox(10, searchRow, budgetRow);
            topBar.setPadding(new Insets(12));
            topBar.setStyle("-fx-background-color: #161b22; -fx-border-color: #30363d; -fx-border-width: 0 0 1 0;");

            // --- Левая панель: Таблица результатов по столбцам ---
            TableView<InstrumentItem> searchTable = buildResultsTable(searchObservableList);
            searchTable.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, newVal) -> {
                if (newVal != null) {
                    controller.selectAssetForAnalysis(newVal, mainTickerInput, aiResponseArea);
                    controller.updateFavButtonState(favBtn);
                }
            });

            // --- Правая панель: Избранное ---
            ListView<InstrumentItem> favListView = new ListView<>(favObservableList);
            favListView.setStyle("-fx-control-inner-background: #0d1117; -fx-text-fill: #ffffff; -fx-font-family: 'Segoe UI'; -fx-font-size: 12px; -fx-border-color: #30363d;");
            favListView.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, newVal) -> {
                if (newVal != null) {
                    controller.selectAssetForAnalysis(newVal, mainTickerInput, aiResponseArea);
                    controller.updateFavButtonState(favBtn);
                }
            });

            VBox searchBox = new VBox(6);
            Label searchHeader = new Label("РЕЗУЛЬТАТЫ ПОИСКА / ПОДБОРА (Клик для загрузки)");
            searchHeader.setStyle("-fx-text-fill: #00a0ff; -fx-font-size: 11px; -fx-font-weight: bold;");
            VBox.setVgrow(searchTable, Priority.ALWAYS);
            searchBox.getChildren().addAll(searchHeader, searchTable);
            HBox.setHgrow(searchBox, Priority.ALWAYS);

            VBox favBox = new VBox(6);
            favBox.setPrefWidth(275);
            favBox.setMinWidth(240);
            Label favHeader = new Label("ИЗБРАННЫЕ ИНСТРУМЕНТЫ");
            favHeader.setStyle("-fx-text-fill: #00ff96; -fx-font-size: 11px; -fx-font-weight: bold;");
            VBox.setVgrow(favListView, Priority.ALWAYS);
            favBox.getChildren().addAll(favHeader, favListView);

            HBox listsPane = new HBox(14, searchBox, favBox);
            listsPane.setPadding(new Insets(14));
            VBox.setVgrow(listsPane, Priority.ALWAYS);

            VBox root = new VBox(topBar, listsPane);
            root.setStyle("-fx-background-color: #11141a;");

            stage.setScene(new Scene(root, 920, 520));
            currentStage = stage;
            stage.show();
        });
    }

    private static TableView<InstrumentItem> buildResultsTable(ObservableList<InstrumentItem> data) {
        TableView<InstrumentItem> table = new TableView<>(data);
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        table.setPlaceholder(new Label("Введите запрос или выберите подбор по бюджету..."));
        table.setStyle("-fx-background-color: transparent; -fx-control-inner-background: #0d1117; -fx-text-fill: #c9d1d9; -fx-font-family: 'Segoe UI'; -fx-font-size: 12px; -fx-border-color: #30363d;");

        table.setRowFactory(tv -> {
            TableRow<InstrumentItem> row = new TableRow<>() {
                @Override
                protected void updateItem(InstrumentItem item, boolean empty) {
                    super.updateItem(item, empty);
                    if (empty || item == null) {
                        setStyle("-fx-background-color: #0d1117;");
                    } else if (isSelected()) {
                        setStyle("-fx-background-color: #1c2d42; -fx-border-color: #388bfd; -fx-border-width: 1 0 1 0;");
                    } else {
                        setStyle(getIndex() % 2 == 0 ? "-fx-background-color: #0d1117;" : "-fx-background-color: #121721;");
                    }
                }
            };
            row.selectedProperty().addListener((obs, was, isNow) -> {
                if (row.getItem() != null) {
                    row.setStyle(isNow
                            ? "-fx-background-color: #1c2d42; -fx-border-color: #388bfd; -fx-border-width: 1 0 1 0;"
                            : (row.getIndex() % 2 == 0 ? "-fx-background-color: #0d1117;" : "-fx-background-color: #121721;"));
                }
            });
            return row;
        });

        TableColumn<InstrumentItem, String> tickerCol = new TableColumn<>("Тикер");
        tickerCol.setMinWidth(75);
        tickerCol.setMaxWidth(95);
        tickerCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().ticker()));
        tickerCol.setCellFactory(tc -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : item);
                setStyle("-fx-alignment: CENTER_LEFT; -fx-text-fill: #58a6ff; -fx-font-weight: bold;");
            }
        });
        TableColumn<InstrumentItem, String> nameCol = new TableColumn<>("Инструмент");
        nameCol.setMinWidth(170);
        nameCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().name()));
        nameCol.setCellFactory(tc -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : item);
                setStyle("-fx-alignment: CENTER_LEFT; -fx-text-fill: #ffffff;");
            }
        });
        TableColumn<InstrumentItem, String> costCol = new TableColumn<>("ГО / Лот");
        costCol.setMinWidth(125);
        costCol.setMaxWidth(155);
        costCol.setCellValueFactory(c -> new SimpleStringProperty(extractPart(c.getValue().extraInfo(), 0, c.getValue().type())));
        costCol.setCellFactory(tc -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : item);
                setStyle("-fx-alignment: CENTER_RIGHT; -fx-text-fill: #00ff96; -fx-font-weight: bold;");
            }
        });
        TableColumn<InstrumentItem, String> metaCol = new TableColumn<>("Эксп. / Тип");
        metaCol.setMinWidth(95);
        metaCol.setMaxWidth(125);
        metaCol.setCellValueFactory(c -> new SimpleStringProperty(extractPart(c.getValue().extraInfo(), 1, "—")));
        metaCol.setCellFactory(tc -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : item);
                setStyle("-fx-alignment: CENTER; -fx-text-fill: #8b949e; -fx-font-size: 11px;");
            }
        });
        table.getColumns().addAll(tickerCol, nameCol, costCol, metaCol);
        return table;
    }
    private static String extractPart(String extraInfo, int partIndex, String fallback) {
        if (extraInfo == null || extraInfo.isBlank()) {
            return fallback;
        }
        String[] parts = extraInfo.split("\\|");
        if (partIndex < parts.length) {
            return parts[partIndex].trim();
        }
        return partIndex == 0 ? extraInfo.trim() : fallback;
    }
    private static double parseBudget(TextField budgetInput, TextArea aiResponseArea) {
        try {
            String raw = budgetInput.getText().trim().replace(",", ".").replaceAll("\\s+", "");
            double val = Double.parseDouble(raw);
            if (val <= 0) {
                aiResponseArea.setText("Предупреждение: Бюджет должен быть больше 0 руб.");
                return -1;
            }
            return val;
        } catch (NumberFormatException e) {
            aiResponseArea.setText("Предупреждение: Введите корректное число в поле «Бюджет (руб.)».");
            return -1;
        }
    }
}