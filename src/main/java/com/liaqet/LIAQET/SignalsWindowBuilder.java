package com.liaqet.LIAQET;

import javafx.application.Platform;
import javafx.beans.property.SimpleObjectProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * Строит отдельное окно скринера сигналов Т-Инвестиций с таблицей фьючерсных пар
 * и фоновым сканированием через TInvestClient.
 */
@SuppressWarnings("unchecked")
public class SignalsWindowBuilder {

    private static Stage currentStage;

    public static void openSignalsWindow(KiraUiController controller,
                                         TextField tickerInput,
                                         TextArea aiResponseArea) {
        Platform.runLater(() -> {
            if (currentStage != null && currentStage.isShowing()) {
                currentStage.requestFocus();
                return;
            }

            Stage stage = new Stage();
            stage.setTitle("📡 Скринер сигналов Т-Инвестиций -> Ближайшие фьючерсы");
            stage.initOwner(null);
            stage.setMinWidth(860);
            stage.setMinHeight(460);

            // ---------- Верхняя панель ----------
            Button refreshBtn = new Button("🔄 Обновить ленту");
            refreshBtn.setStyle("-fx-background-color: #1f6feb; -fx-text-fill: #ffffff; -fx-font-weight: bold; -fx-cursor: hand; -fx-padding: 6 16 6 16;");

            ComboBox<String> directionFilter = new ComboBox<>();
            directionFilter.getItems().addAll("Все", "Только BUY", "Только SELL");
            directionFilter.setValue("Все");
            directionFilter.setStyle("-fx-background-color: #21262d; -fx-border-color: #30363d; -fx-font-weight: bold;");
            directionFilter.setMinWidth(135);
            directionFilter.setButtonCell(new ListCell<>() {
                @Override
                protected void updateItem(String item, boolean empty) {
                    super.updateItem(item, empty);
                    setText(empty || item == null ? "" : item);
                    setStyle("-fx-text-fill: #58a6ff; -fx-background-color: #21262d; -fx-font-weight: bold;");
                }
            });

            Button calibrateBtn = new Button("📊 Калибровка");
            calibrateBtn.setStyle("-fx-background-color: #21262d; -fx-text-fill: #c9d1d9; -fx-border-color: #30363d; -fx-font-weight: bold; -fx-cursor: hand; -fx-padding: 6 16 6 16;");

            Label statusLabel = new Label("Готов к сканированию");
            statusLabel.setStyle("-fx-text-fill: #8b949e; -fx-font-size: 12px;");

            HBox topPanel = new HBox(12, refreshBtn, directionFilter, calibrateBtn, statusLabel);
            topPanel.setPadding(new Insets(10, 15, 10, 15));
            topPanel.setStyle("-fx-background-color: #161b22; -fx-border-color: #30363d; -fx-border-width: 0 0 1 0;");
            HBox.setHgrow(statusLabel, Priority.ALWAYS);
            topPanel.setAlignment(Pos.CENTER_LEFT);

            // ---------- Данные и фильтрация ----------
            ObservableList<SignalPairRow> masterData = FXCollections.observableArrayList();
            FilteredList<SignalPairRow> filteredData = new FilteredList<>(masterData, p -> true);

            directionFilter.valueProperty().addListener((obs, oldVal, newVal) -> {
                filteredData.setPredicate(row -> {
                    if (newVal == null || "Все".equals(newVal)) return true;
                    if ("Только BUY".equals(newVal)) return "BUY".equals(row.direction());
                    if ("Только SELL".equals(newVal)) return "SELL".equals(row.direction());
                    return true;
                });
            });

            // ---------- TableView ----------
            TableView<SignalPairRow> table = new TableView<>(filteredData);
            table.setEditable(false);
            table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
            table.setPlaceholder(new Label("Нет активных сигналов с привязанными фьючерсами (или идёт загрузка)..."));
            table.setStyle("-fx-background-color: transparent; -fx-control-inner-background: #0d1117; -fx-text-fill: #c9d1d9; -fx-font-family: 'Segoe UI'; -fx-border-color: #30363d;");
            table.setRowFactory(tv -> {
                TableRow<SignalPairRow> row = new TableRow<>() {
                    @Override
                    protected void updateItem(SignalPairRow item, boolean empty) {
                        super.updateItem(item, empty);
                        if (empty || item == null) {
                            setStyle("-fx-background-color: #0d1117;");
                        } else if (isSelected()) {
                            setStyle("-fx-background-color: #1c2d42; -fx-border-color: #388bfd; -fx-border-width: 1 0 1 0;");
                        } else {
                            setStyle(getIndex() % 2 == 0
                                    ? "-fx-background-color: #0d1117;"
                                    : "-fx-background-color: #121721;");
                        }
                    }
                };
                row.selectedProperty().addListener((obs, wasSelected, isNowSelected) -> {
                    if (row.getItem() != null) {
                        if (isNowSelected) {
                            row.setStyle("-fx-background-color: #1c2d42; -fx-border-color: #388bfd; -fx-border-width: 1 0 1 0;");
                        } else {
                            row.setStyle(row.getIndex() % 2 == 0
                                    ? "-fx-background-color: #0d1117;"
                                    : "-fx-background-color: #121721;");
                        }
                    }
                });
                return row;
            });
            table.getColumns().addAll(
                    createDirectionColumn(),
                    createTickerColumn(),
                    createFutureTickerColumn(),
                    createExpirationColumn(),
                    createPriceColumn(),
                    createStochasticColumn(),
                    createChannelColumn(),
                    createProbabilityColumn(),
                    createStrategyColumn()
            );

            VBox.setVgrow(table, Priority.ALWAYS);
            VBox centerLayout = new VBox(table);
            centerLayout.setPadding(new Insets(0));
            centerLayout.setStyle("-fx-background-color: #11141a;");

            VBox root = new VBox(topPanel, centerLayout);
            root.setStyle("-fx-background-color: #11141a;");

            Scene scene = new Scene(root, 1020, 520);
            stage.setScene(scene);

            // ---------- Логика сканирования ----------
            Runnable scanAction = () -> {
                statusLabel.setText("Сканирование сигналов и расчёт Stochastic 1D...");
                statusLabel.setStyle("-fx-text-fill: #58a6ff; -fx-font-size: 12px;");
                refreshBtn.setDisable(true);

                Thread scanThread = new Thread(() -> {
                    try {
                        List<SignalPairRow> rows = new TInvestClient(ConfigLoader.getToken()).scanActiveSignalsWithFutures();

                        Platform.runLater(() -> {
                            masterData.setAll(rows);
                            statusLabel.setText("Найдено пар: " + rows.size() + " (двойной клик по строке — открыть в LIAQET)");
                            statusLabel.setStyle("-fx-text-fill: #00ff96; -fx-font-size: 12px;");
                            refreshBtn.setDisable(false);
                        });
                    } catch (Exception e) {
                        Platform.runLater(() -> {
                            statusLabel.setText("Ошибка: " + e.getMessage());
                            statusLabel.setStyle("-fx-text-fill: #ff5858; -fx-font-size: 12px;");
                            refreshBtn.setDisable(false);
                        });
                    }
                });
                scanThread.setDaemon(true);
                scanThread.start();
            };

            refreshBtn.setOnAction(e -> scanAction.run());

            calibrateBtn.setOnAction(e -> {
                calibrateBtn.setDisable(true);
                statusLabel.setText("Пересчёт статистики backtest_stats.md...");
                statusLabel.setStyle("-fx-text-fill: #58a6ff; -fx-font-size: 12px;");

                Thread calThread = new Thread(() -> {
                    try {
                        String result = BacktestRunner.runAllCachedBacktests();
                        Platform.runLater(() -> {
                            statusLabel.setText(result);
                            statusLabel.setStyle("-fx-text-fill: #00ff96; -fx-font-size: 12px;");
                            calibrateBtn.setDisable(false);
                        });
                    } catch (Exception ex) {
                        Platform.runLater(() -> {
                            statusLabel.setText("Ошибка калибровки: " + ex.getMessage());
                            statusLabel.setStyle("-fx-text-fill: #ff5858; -fx-font-size: 12px;");
                            calibrateBtn.setDisable(false);
                        });
                    }
                });
                calThread.setDaemon(true);
                calThread.start();
            });

            // Двойной клик на строку -> выбор: загрузить выбранный фьючерс или базовую акцию на споте
            table.setOnMouseClicked(event -> {
                if (event.getClickCount() == 2) {
                    SignalPairRow row = table.getSelectionModel().getSelectedItem();
                    if (row != null) {
                        Alert choiceDialog = new Alert(Alert.AlertType.CONFIRMATION);
                        choiceDialog.initOwner(stage);
                        choiceDialog.setTitle("Выбор контура исполнения");
                        choiceDialog.setHeaderText("Сигнал Т-Инвестиций: " + row.shareName() + " [" + row.direction() + "]");

                        ComboBox<InstrumentItem> futuresCombo = new ComboBox<>();
                        if (row.availableFutures() != null && !row.availableFutures().isEmpty()) {
                            futuresCombo.getItems().setAll(row.availableFutures());
                        } else {
                            futuresCombo.getItems().add(row.toFutureInstrumentItem());
                        }
                        futuresCombo.getSelectionModel().selectFirst();
                        futuresCombo.setMaxWidth(Double.MAX_VALUE);

                        Label descLabel = new Label(
                                "Выберите срочный контракт для расчёта или откройте базовую акцию на споте:\n" +
                                "• Спот (акция): " + row.shareTicker() + " (" + row.shareName() + ")"
                        );
                        descLabel.setWrapText(true);

                        VBox dialogContent = new VBox(10, descLabel, new Label("Доступные фьючерсы (по дате экспирации):"), futuresCombo);
                        dialogContent.setPadding(new Insets(10, 0, 0, 0));
                        choiceDialog.getDialogPane().setContent(dialogContent);

                        ButtonType btnFuture = new ButtonType("Загрузить фьючерс");
                        ButtonType btnShare = new ButtonType("Акция / Спот (" + row.shareTicker() + ")");
                        ButtonType btnCancel = new ButtonType("Отмена", ButtonBar.ButtonData.CANCEL_CLOSE);

                        choiceDialog.getButtonTypes().setAll(btnFuture, btnShare, btnCancel);

                        choiceDialog.showAndWait().ifPresent(selected -> {
                            if (selected == btnFuture) {
                                InstrumentItem chosenFuture = futuresCombo.getValue();
                                controller.selectAssetFromScreener(row, chosenFuture, tickerInput, aiResponseArea);
                                aiResponseArea.setText(
                                        "📡 [Скринер -> Фьючерс] Выбран контракт " + chosenFuture.ticker() + " (" + chosenFuture.name() + ")" +
                                                "\nСигнал по акции " + row.shareTicker() + ": " + row.direction() +
                                                " | Вероятность: " + row.probability() + "% | Стратегия: " + row.strategyName() +
                                                "\nStoch 1D: " + String.format("%.1f / %.1f", row.stochK1D(), row.stochD1D()) +
                                                " | Канал 20D: " + String.format("%.0f%%", row.channelPos1D()) +
                                                "\n\nИдёт расчёт 3 экранов Элдера и склейка истории..."
                                );
                            } else if (selected == btnShare) {
                                controller.selectShareFromScreener(row, tickerInput, aiResponseArea);
                                aiResponseArea.setText(
                                        "📡 [Скринер -> Спот] Выбрана базовая акция " + row.shareTicker() + " (" + row.shareName() + ")" +
                                                "\nСигнал Т-Банка: " + row.direction() +
                                                " | Вероятность: " + row.probability() + "% | Стратегия: " + row.strategyName() +
                                                "\nЦель по сигналу: " + String.format("%.2f", row.targetPrice()) +
                                                " | Стоп-лосс: " + String.format("%.2f", row.stopLoss()) +
                                                "\n\nИдёт загрузка дневных свечей спота, кэширование и расчёт 3 экранов..."
                                );
                            }
                        });
                    }
                }
            });

            scanAction.run();

            currentStage = stage;
            stage.show();
        });
    }

    // ---------- Колонки таблицы ----------

    private static TableColumn<SignalPairRow, String> createDirectionColumn() {
        TableColumn<SignalPairRow, String> col = new TableColumn<>("Сигнал");
        col.setMinWidth(75);
        col.setMaxWidth(95);
        col.setCellValueFactory(cellData -> new SimpleObjectProperty<>(cellData.getValue().direction()));
        col.setCellFactory(tc -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setStyle("");
                } else {
                    setText(item);
                    if ("BUY".equals(item)) {
                        setStyle("-fx-text-fill: #00ff96; -fx-font-weight: bold; -fx-alignment: CENTER;");
                    } else if ("SELL".equals(item)) {
                        setStyle("-fx-text-fill: #ff5858; -fx-font-weight: bold; -fx-alignment: CENTER;");
                    } else {
                        setStyle("-fx-alignment: CENTER;");
                    }
                }
            }
        });
        return col;
    }

    private static TableColumn<SignalPairRow, String> createTickerColumn() {
        TableColumn<SignalPairRow, String> col = new TableColumn<>("Акция");
        col.setMinWidth(75);
        col.setMaxWidth(95);
        col.setCellValueFactory(cellData -> new SimpleObjectProperty<>(cellData.getValue().shareTicker()));
        col.setCellFactory(tc -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : item);
                setStyle("-fx-alignment: CENTER; -fx-text-fill: #c9d1d9;");
            }
        });
        return col;
    }

    private static TableColumn<SignalPairRow, String> createFutureTickerColumn() {
        TableColumn<SignalPairRow, String> col = new TableColumn<>("Фьючерс");
        col.setMinWidth(85);
        col.setMaxWidth(105);
        col.setCellValueFactory(cellData -> new SimpleObjectProperty<>(cellData.getValue().futureTicker()));
        col.setCellFactory(tc -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : item);
                setStyle("-fx-alignment: CENTER; -fx-text-fill: #ffffff; -fx-font-weight: bold;");
            }
        });
        return col;
    }
    private static TableColumn<SignalPairRow, String> createExpirationColumn() {
        TableColumn<SignalPairRow, String> col = new TableColumn<>("Экспирация");
        col.setMinWidth(95);
        col.setMaxWidth(115);
        col.setCellValueFactory(cellData -> {
            SignalPairRow row = cellData.getValue();
            String formatted = row.futureExpiration() != null
                    ? row.futureExpiration().atZone(ZoneId.systemDefault())
                    .format(DateTimeFormatter.ofPattern("dd.MM.yyyy"))
                    : "—";
            return new SimpleObjectProperty<>(formatted);
        });
        col.setCellFactory(tc -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : item);
                setStyle("-fx-alignment: CENTER; -fx-text-fill: #d1d5db;");
            }
        });
        return col;
    }
    private static TableColumn<SignalPairRow, String> createPriceColumn() {
        TableColumn<SignalPairRow, String> col = new TableColumn<>("Цена 1D");
        col.setMinWidth(85);
        col.setMaxWidth(110);
        col.setCellValueFactory(cellData ->
                new SimpleObjectProperty<>(String.format("%.2f", cellData.getValue().currentPrice1D())));
        col.setCellFactory(tc -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : item);
                setStyle("-fx-alignment: CENTER_RIGHT; -fx-text-fill: #c9d1d9;");
            }
        });
        return col;
    }
    private static TableColumn<SignalPairRow, String> createStochasticColumn() {
        TableColumn<SignalPairRow, String> col = new TableColumn<>("Stoch 1D (%K/%D)");
        col.setMinWidth(115);
        col.setMaxWidth(135);
        col.setCellValueFactory(cellData -> {
            SignalPairRow row = cellData.getValue();
            return new SimpleObjectProperty<>(String.format("%.1f / %.1f", row.stochK1D(), row.stochD1D()));
        });
        col.setCellFactory(tc -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null || getIndex() < 0 || getIndex() >= getTableView().getItems().size()) {
                    setText(null);
                    setStyle("");
                } else {
                    setText(item);
                    SignalPairRow row = getTableView().getItems().get(getIndex());
                    if ("BUY".equals(row.direction()) && row.stochK1D() <= 25.0) {
                        setStyle("-fx-alignment: CENTER; -fx-text-fill: #00ff96; -fx-font-weight: bold;");
                    } else if ("SELL".equals(row.direction()) && row.stochK1D() >= 75.0) {
                        setStyle("-fx-alignment: CENTER; -fx-text-fill: #ff5858; -fx-font-weight: bold;");
                    } else {
                        setStyle("-fx-alignment: CENTER; -fx-text-fill: #c9d1d9;");
                    }
                }
            }
        });
        return col;
    }
    private static TableColumn<SignalPairRow, String> createChannelColumn() {
        TableColumn<SignalPairRow, String> col = new TableColumn<>("Канал 20D");
        col.setMinWidth(85);
        col.setMaxWidth(105);
        col.setCellValueFactory(cellData ->
                new SimpleObjectProperty<>(String.format("%.0f%%", cellData.getValue().channelPos1D())));
        col.setCellFactory(tc -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : item);
                setStyle("-fx-alignment: CENTER; -fx-text-fill: #d1d5db;");
            }
        });
        return col;
    }
    private static TableColumn<SignalPairRow, String> createProbabilityColumn() {
        TableColumn<SignalPairRow, String> col = new TableColumn<>("Вер. %");
        col.setMinWidth(65);
        col.setMaxWidth(85);
        col.setCellValueFactory(cellData ->
                new SimpleObjectProperty<>(String.format("%d%%", cellData.getValue().probability())));
        col.setCellFactory(tc -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : item);
                setStyle("-fx-alignment: CENTER; -fx-text-fill: #58a6ff; -fx-font-weight: bold;");
            }
        });
        return col;
    }
    private static TableColumn<SignalPairRow, String> createStrategyColumn() {
        TableColumn<SignalPairRow, String> col = new TableColumn<>("Стратегия");
        col.setMinWidth(160);
        col.setCellValueFactory(cellData -> new SimpleObjectProperty<>(cellData.getValue().strategyName()));
        col.setCellFactory(tc -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : item);
                setStyle("-fx-alignment: CENTER_LEFT; -fx-text-fill: #8b949e; -fx-font-size: 11px;");
            }
        });
        return col;
    }
}