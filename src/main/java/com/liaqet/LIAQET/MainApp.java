package com.liaqet.LIAQET;

import javafx.application.Application;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.Stage;

public class MainApp extends Application {

    // Глобальные компоненты интерфейса (Поля класса)
    private Label assetNameLabel;
    private Label tableHeader;
    private GridPane tableGrid;

    private TextArea aiQuestionArea;
    private TextArea aiResponseArea;
    private ComboBox<String> tfGroupCombo;
    private final TextField tickerInput = new TextField("SBER");
    private Button favBtn;

    private ComboBox<String> aiModelCombo;

    // Списки Избранного
    private ListView<InstrumentItem> favListView;
    private ObservableList<InstrumentItem> favObservableList;

    // Списки Поиска (Теперь они видны во всех методах класса!)
    private ListView<InstrumentItem> searchListView;
    private ObservableList<InstrumentItem> searchObservableList;

    private KiraUiController controller;

    private int currentEmaPeriod = 50; // По умолчанию используем EMA 50
    private String selectedPriorityDirection = "AUTO"; // "AUTO", "LONG" или "SHORT"
    private javafx.animation.Timeline autoRefreshTimeline;
    private String lastAlertSignature = ""; // Защита от повторного писка на одном и том же сигнале
    private ChartViewPane chartViewPane;

    @Override
    public void start(Stage primaryStage) {
        controller = new KiraUiController(this);

        // Инициализируем стартовый инструмент по умолчанию (Сбербанк)
        controller.setCurrentlySelectedAsset(new InstrumentItem("Сбербанк России", "SBER", "BBG004730N88", "share"));

        BorderPane mainLayout = new BorderPane();
        mainLayout.setStyle("-fx-background-color: #11141a;");

        // Инициализация кнопок управления
        tfGroupCombo = new ComboBox<>();

        tfGroupCombo.getItems().addAll("1 группа: неделя / день / 4ч", "2 группа: 4ч / 1ч / 30м", "3 группа: 30м / 15м / 5м");
        tfGroupCombo.setValue("3 группа: 30м / 15м / 5м");

        // ВОЗВРАЩАЕМ КНОПКУ ОБНОВИТЬ ДАННЫЕ
        Button refreshBtn = new Button("Обновить данные");
        refreshBtn.setStyle("-fx-background-color: #238636; -fx-text-fill: #ffffff; -fx-font-weight: bold;"); // Зеленый стиль

        Button searchBtn = new Button("🔍 Инструменты");
        searchBtn.setStyle("-fx-background-color: #00a0ff; -fx-text-fill: #ffffff; -fx-font-weight: bold; -fx-cursor: hand;");
        searchBtn.setOnAction(e -> InstrumentsWindowBuilder.openInstrumentsWindow(
                controller, tickerInput, searchObservableList, favObservableList, favBtn, aiResponseArea
        ));

        Button aiBtn = new Button("Робот-Аналитик");
        aiBtn.setStyle("-fx-background-color: #1f6feb; -fx-text-fill: #ffffff; -fx-font-weight: bold;");

        favBtn = new Button();
        controller.updateFavButtonState(favBtn);


        // Инициализация списков (используем глобальные поля вместо локальных переменных)
        searchObservableList = FXCollections.observableArrayList();
        searchListView = new ListView<>(searchObservableList);
        searchListView.setPrefHeight(220);
        searchListView.setPrefWidth(285);
        searchListView.setStyle("-fx-control-inner-background: #0d1117; -fx-text-fill: #ffffff; -fx-font-family: 'Consolas'; -fx-border-color: #30363d;");

        favObservableList = FXCollections.observableArrayList(controller.getFavoritesManager().getFavoritesList());
        favListView = new ListView<>(favObservableList);
        favListView.setPrefHeight(220);
        favListView.setPrefWidth(285);
        favListView.setStyle("-fx-control-inner-background: #0d1117; -fx-text-fill: #ffffff; -fx-font-family: 'Consolas'; -fx-border-color: #30363d;");

        aiQuestionArea = new TextArea("Сделай комплексный анализ среднесрочных трендов и проверь силу дивергенции объема.");
        aiQuestionArea.setWrapText(true);
        aiQuestionArea.setPrefHeight(80);
        aiQuestionArea.setStyle("-fx-control-inner-background: #0d1117; -fx-text-fill: #ffffff; -fx-font-family: 'Consolas'; -fx-border-color: #30363d;");

        aiResponseArea = new TextArea("Ожидание запуска аналитического потока или отправки вопроса...");
        aiResponseArea.setWrapText(true);
        aiResponseArea.setEditable(false);
        aiResponseArea.setPrefHeight(420);
        aiResponseArea.setStyle("-fx-control-inner-background: #0d1117; -fx-text-fill: #d1d5db; -fx-font-family: 'Consolas'; -fx-border-color: #30363d;");

        assetNameLabel = new Label("АКТИВ: " + controller.getCurrentlySelectedAsset().name());
        assetNameLabel.setStyle("-fx-text-fill: #ffffff; -fx-font-size: 20px; -fx-font-weight: bold; -fx-font-family: 'Arial';");

        tableHeader = new Label("АНАЛИТИЧЕСКИЕ ИНДИКАТОРЫ (Сетка таймфреймов)");
        tableHeader.setStyle("-fx-text-fill: #58a6ff; -fx-font-size: 14px; -fx-font-weight: bold;");

        tableGrid = new GridPane();
        TerminalViewBuilder.setupTableGrid(tableGrid);
        buildTableHeaders();
        clearTableRows();

        ToggleButton emaToggleBtn = new ToggleButton("EMA 50");
        emaToggleBtn.setStyle("-fx-background-color: #1f5326; -fx-text-fill: #9effa6; -fx-font-weight: bold;");

        emaToggleBtn.selectedProperty().addListener((observable, oldValue, newValue) -> {
            if (newValue) {
                currentEmaPeriod = 200;
                emaToggleBtn.setText("EMA 200");
                emaToggleBtn.setStyle("-fx-background-color: #531f1f; -fx-text-fill: #ff9e9e; -fx-font-weight: bold;");
            } else {
                currentEmaPeriod = 50;
                emaToggleBtn.setText("EMA 50");
                emaToggleBtn.setStyle("-fx-background-color: #1f5326; -fx-text-fill: #9effa6; -fx-font-weight: bold;");
            }
            // Мгновенно перерисовываем таблицу с новым периодом скользящей средней без лагов!
            controller.exportSnapshotToMarkdownFile();
            refreshUiDisplay();
        });


        // Сборка верхней панели управления
        HBox topBar = TerminalViewBuilder.buildTopBar(tfGroupCombo, refreshBtn, aiBtn);
        topBar.getChildren().add(2, searchBtn);

        topBar.getChildren().add(emaToggleBtn); // Добавляем переключатель EMA в верхний тулбар

        ComboBox<String> radarIntervalCombo = new ComboBox<>();
        radarIntervalCombo.getItems().addAll("Радар: ВЫКЛ", "Радар: 1 мин", "Радар: 5 мин", "Радар: 15 мин");
        radarIntervalCombo.setValue("Радар: ВЫКЛ");
        radarIntervalCombo.setStyle("-fx-background-color: #21262d; -fx-text-fill: #8b949e; -fx-border-color: #30363d; -fx-font-weight: bold;");

        radarIntervalCombo.setButtonCell(new ListCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText("");
                } else {
                    setText(item);
                    boolean active = !item.contains("ВЫКЛ");
                    setStyle(active
                            ? "-fx-text-fill: #00ff96; -fx-background-color: #162436; -fx-font-weight: bold;"
                            : "-fx-text-fill: #8b949e; -fx-background-color: #21262d; -fx-font-weight: bold;");
                }
            }
        });

        radarIntervalCombo.valueProperty().addListener((obs, oldVal, newVal) -> {
            if (autoRefreshTimeline != null) {
                autoRefreshTimeline.stop();
            }
            if (newVal == null || newVal.contains("ВЫКЛ")) {
                radarIntervalCombo.setStyle("-fx-background-color: #21262d; -fx-border-color: #30363d; -fx-font-weight: bold;");
                return;
            }

            int seconds = switch (newVal) {
                case "Радар: 1 мин" -> 60;
                case "Радар: 5 мин" -> 300;
                case "Радар: 15 мин" -> 900;
                default -> 60;
            };

            lastAlertSignature = "";
            radarIntervalCombo.setStyle("-fx-background-color: #162436; -fx-border-color: #00ff96; -fx-font-weight: bold;");

            autoRefreshTimeline = new javafx.animation.Timeline(
                    new javafx.animation.KeyFrame(javafx.util.Duration.seconds(seconds), event -> {
                        String currentFigi = controller.getCurrentActiveFigi();
                        controller.handleRefreshAction(currentFigi, aiResponseArea, true); // true = тихое обновление без затирания текста
                    })
            );
            autoRefreshTimeline.setCycleCount(javafx.animation.Animation.INDEFINITE);
            autoRefreshTimeline.play();

            aiResponseArea.setText("[АВТО-РАДАР: " + newVal.replace("Радар: ", "") + "] Фоновый мониторинг запущен. Таблица обновляется тихо, звуковой сигнал сработает при появлении ★ СИЛЬНЫЙ BUY/SELL.");
        });

        topBar.getChildren().add(radarIntervalCombo);

        Button signalsScreenerBtn = new Button("📡 Сигналы Т-Инвест");
        signalsScreenerBtn.setStyle("-fx-background-color: #162436; -fx-text-fill: #58a6ff; -fx-border-color: #1f6feb; -fx-font-weight: bold; -fx-cursor: hand;");
        signalsScreenerBtn.setOnAction(e -> SignalsWindowBuilder.openSignalsWindow(controller, tickerInput, aiResponseArea));
        topBar.getChildren().add(signalsScreenerBtn);

        // Сборка центральной панели
        VBox centerLayout = new VBox(12);
        centerLayout.setPadding(new Insets(20));

        chartViewPane = new ChartViewPane(tfKey -> renderActiveChart());
        chartViewPane.syncGroupButtons(tfGroupCombo.getValue());

        centerLayout.getChildren().addAll(assetNameLabel, tableHeader, tableGrid, chartViewPane);

        // Сборка правой панели (ИИ)
        VBox rightLayout = new VBox(10);
        rightLayout.setPadding(new Insets(20));
        rightLayout.setPrefWidth(480);
        rightLayout.setStyle("-fx-background-color: #161b22; -fx-border-color: #30363d; -fx-border-width: 0 0 0 1;");

        // ИНИЦИАЛИЗАЦИЯ И СТИЛИЗАЦИЯ СЕЛЕКТОРА МОДЕЛЕЙ ИИ (Назначение глобального поля класса)
        aiModelCombo = new ComboBox<>();
        aiModelCombo.setMaxWidth(Double.MAX_VALUE);
        aiModelCombo.setStyle("-fx-background-color: #0d1117; -fx-text-fill: #ffffff; -fx-border-color: #30363d; -fx-font-weight: bold;");
        aiModelCombo.setButtonCell(new ListCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? "" : item);
                setStyle("-fx-text-fill: #58a6ff; -fx-background-color: #0d1117; -fx-font-weight: bold;");
            }
        });

        Label aiModelLabel = new Label("Активная нейросеть ядра:");
        aiModelLabel.setStyle("-fx-text-fill: #8b949e; -fx-font-size: 11px;");

        // Заголовок + кнопки выбора приоритетного направления (LONG / SHORT)
        BorderPane questionHeaderBar = new BorderPane();
        Label aiQuestionHeader = new Label("1. БЫСТРЫЕ КОМАНДЫ И ЗАПРОС");
        aiQuestionHeader.setStyle("-fx-text-fill: #58a6ff; -fx-font-size: 12px; -fx-font-weight: bold;");

        ToggleButton btnLong = new ToggleButton("▲ LONG");
        ToggleButton btnShort = new ToggleButton("▼ SHORT");

        String neutralToggleStyle = "-fx-background-color: #21262d; -fx-text-fill: #8b949e; -fx-border-color: #30363d; -fx-border-radius: 4; -fx-background-radius: 4; -fx-font-size: 11px; -fx-font-weight: bold; -fx-cursor: hand; -fx-padding: 2 8 2 8;";
        String activeLongStyle = "-fx-background-color: #1f5326; -fx-text-fill: #00ff96; -fx-border-color: #00ff96; -fx-border-radius: 4; -fx-background-radius: 4; -fx-font-size: 11px; -fx-font-weight: bold; -fx-cursor: hand; -fx-padding: 2 8 2 8;";
        String activeShortStyle = "-fx-background-color: #531f1f; -fx-text-fill: #ff5858; -fx-border-color: #ff5858; -fx-border-radius: 4; -fx-background-radius: 4; -fx-font-size: 11px; -fx-font-weight: bold; -fx-cursor: hand; -fx-padding: 2 8 2 8;";

        btnLong.setStyle(neutralToggleStyle);
        btnShort.setStyle(neutralToggleStyle);

        btnLong.setOnAction(e -> {
            if (btnLong.isSelected()) {
                btnShort.setSelected(false);
                btnShort.setStyle(neutralToggleStyle);
                btnLong.setStyle(activeLongStyle);
                selectedPriorityDirection = "LONG";
            } else {
                btnLong.setStyle(neutralToggleStyle);
                selectedPriorityDirection = "AUTO";
            }
        });

        btnShort.setOnAction(e -> {
            if (btnShort.isSelected()) {
                btnLong.setSelected(false);
                btnLong.setStyle(neutralToggleStyle);
                btnShort.setStyle(activeShortStyle);
                selectedPriorityDirection = "SHORT";
            } else {
                btnShort.setStyle(neutralToggleStyle);
                selectedPriorityDirection = "AUTO";
            }
        });

        HBox directionBox = new HBox(6, btnLong, btnShort);
        questionHeaderBar.setLeft(aiQuestionHeader);
        questionHeaderBar.setRight(directionBox);

        // Панель быстрых сценариев (чипсы AI Copilot)
        FlowPane quickPromptsPane = new FlowPane(6, 6);
        String chipStyle = "-fx-background-color: #21262d; -fx-text-fill: #c9d1d9; -fx-border-color: #30363d; -fx-border-radius: 4; -fx-background-radius: 4; -fx-font-size: 11px; -fx-cursor: hand;";

        Button btnCheckSetup = new Button("Проверка сетапа");
        btnCheckSetup.setStyle(chipStyle);
        btnCheckSetup.setOnAction(e -> {
            aiQuestionArea.setText("Оцени согласованность трех экранов. Есть ли сейчас перекос от EMA " + currentEmaPeriod + " и подтверждение по MFI для входа в Mean Reversion?");
            controller.handleAiAnalysis(assetNameLabel, tfGroupCombo, aiModelCombo, selectedPriorityDirection, currentEmaPeriod, aiQuestionArea, aiResponseArea);
        });

        Button btnFindRisks = new Button("Поиск противоречий");
        btnFindRisks.setStyle(chipStyle);
        btnFindRisks.setOnAction(e -> {
            aiQuestionArea.setText("Найди слабые места и противоречия между старшим трендом (Экран 1) и рабочим сигналом (Экран 2). Что может пойти не так?");
            controller.handleAiAnalysis(assetNameLabel, tfGroupCombo, aiModelCombo, selectedPriorityDirection, currentEmaPeriod, aiQuestionArea, aiResponseArea);
        });

        Button btnTradePlan = new Button("Уровни и план сделки");
        btnTradePlan.setStyle(chipStyle);
        btnTradePlan.setOnAction(e -> {
            aiQuestionArea.setText("Опираясь на уровни High/Low канала, EMA " + currentEmaPeriod + " и ATR, сформулируй триггер для входа, логичный стоп за экстремум и цель возврата к среднему.");
            controller.handleAiAnalysis(assetNameLabel, tfGroupCombo, aiModelCombo, selectedPriorityDirection, currentEmaPeriod, aiQuestionArea, aiResponseArea);
        });

        Button btnPositionReview = new Button("Оценка позиции");
        btnPositionReview.setStyle(chipStyle);
        btnPositionReview.setOnAction(e -> {
            aiQuestionArea.setText("Я уже в позиции по текущему сигналу. Оцени, не исчерпан ли импульс по Стохастику и пора ли переносить стоп в безубыток.");
            controller.handleAiAnalysis(assetNameLabel, tfGroupCombo, aiModelCombo, selectedPriorityDirection, currentEmaPeriod, aiQuestionArea, aiResponseArea);
        });

        Button btnCherryExport = new Button("📋 В Cherry Studio");
        btnCherryExport.setStyle("-fx-background-color: #162436; -fx-text-fill: #58a6ff; -fx-border-color: #1f6feb; -fx-border-radius: 4; -fx-background-radius: 4; -fx-font-size: 11px; -fx-font-weight: bold; -fx-cursor: hand;");
        btnCherryExport.setOnAction(e -> {
            controller.copySnapshotForCherryStudio(assetNameLabel, tfGroupCombo, selectedPriorityDirection, currentEmaPeriod, aiQuestionArea, aiResponseArea);
        });

        quickPromptsPane.getChildren().addAll(btnCheckSetup, btnFindRisks, btnTradePlan, btnPositionReview, btnCherryExport);

        Label aiResponseHeader = new Label("2. КВАНТОВЫЙ ВЕРДИКТ НЕЙРОСЕТИ");
        aiResponseHeader.setStyle("-fx-text-fill: #ff5858; -fx-font-size: 12px; -fx-font-weight: bold;");

        // Слушатель смены модели: меняет заголовок на лету!
        aiModelCombo.valueProperty().addListener((obs, oldModel, newModel) -> {
            if (newModel != null) {
                String shortName = newModel.contains("/") ? newModel.substring(newModel.lastIndexOf("/") + 1) : newModel;
                shortName = shortName.replace(".gguf", "").toUpperCase();
                aiResponseHeader.setText("2. ВЕРДИКТ AI COPILOT (" + shortName + ")");
            }
        });

        // Вставляем все компоненты в правую панель (с возвращенной панелью чипсов)
        rightLayout.getChildren().addAll(
                aiModelLabel, aiModelCombo, new Separator(),
                questionHeaderBar, quickPromptsPane, aiQuestionArea, new Separator(),
                aiResponseHeader, aiResponseArea
        );


        mainLayout.setTop(topBar);
        mainLayout.setCenter(centerLayout);
        mainLayout.setRight(rightLayout);

        // === ПРИВЯЗКА СЛУШАТЕЛЕЙ К КОНТРОЛЛЕРУ ===
        tfGroupCombo.setOnAction(e -> {
            chartViewPane.syncGroupButtons(tfGroupCombo.getValue());
            refreshUiDisplay();
        });

        // ИСПРАВЛЕНО: Кнопка обновляет данные строго по текущему зафиксированному FIGI из контроллера
        refreshBtn.setOnAction(e -> {
            String currentFigi = controller.getCurrentActiveFigi();
            controller.handleRefreshAction(currentFigi, aiResponseArea);
        });

        favBtn.setOnAction(e -> controller.handleFavToggleAction(favObservableList, favBtn));

        // Фикс вызова: передаем ровно три параметра, как требует KiraUiController
        // КВАНТОВЫЙ ПЕРЕХВАТ: Явно вытаскиваем ссылку на ComboBox для лямбда-потока кнопки
        final ComboBox<String> finalAiModelCombo = this.aiModelCombo;
        aiBtn.setOnAction(e -> controller.handleAiAnalysis(assetNameLabel, tfGroupCombo, finalAiModelCombo, selectedPriorityDirection, currentEmaPeriod, aiQuestionArea, aiResponseArea));

        Scene scene = new Scene(mainLayout, 1180, 750);
        primaryStage.setTitle("LIAQET Evolution Terminal v2.3 [JavaFX Edition]");
        primaryStage.setScene(scene);

        // ДОБАВЛЕНО: Асинхронно опрашиваем LM Studio и выводим модели на экран терминала при запуске!
        controller.loadAvailableAiModels(aiModelCombo);

        primaryStage.show();

        controller.handleRefreshAction(controller.getCurrentlySelectedAsset().uid(), aiResponseArea);
    }

    public void updateUiWithPackage(IndicatorPackage pack) {
        controller.setLastCalculatedPackage(pack);
        refreshUiDisplay();
    }

    private void refreshUiDisplay() {
        if (controller.getLastCalculatedPackage() == null) return;

        // ИСПРАВЛЕНО: Выводим нормальное человеческое имя и тикер вместо страшного UID!
        InstrumentItem activeAsset = controller.getCurrentlySelectedAsset();
        if (activeAsset != null) {
            assetNameLabel.setText("АКТИВ: " + activeAsset.name() + " [" + activeAsset.ticker() + "]");
        }

        buildTableHeaders();
        String selectedGroup = tfGroupCombo.getValue();
        IndicatorPackage lp = controller.getLastCalculatedPackage();

        // ИСПРАВЛЕНО: Теперь динамически вытаскиваем нужную EMA (50 или 200) в зависимости от положения тоггла
        if (selectedGroup.contains("1 группа")) {
            tableHeader.setText("АНАЛИТИЧЕСКИЕ ИНДИКАТОРЫ (ИНВЕСТИЦИОННАЯ ГРУППА) | Мувинг: EMA " + currentEmaPeriod);
            renderGridRow(1, "Неделя (1w)", lp.tfWeek, lp.getEmaForTimeframe("WEEK", currentEmaPeriod), lp.tfWeekMfi);
            renderGridRow(2, "День (1d)  ", lp.tfDay, lp.getEmaForTimeframe("DAY", currentEmaPeriod), lp.tfDayMfi);
            renderGridRow(3, "4 Часа (4h) ", lp.tf4h, lp.getEmaForTimeframe("4H", currentEmaPeriod), lp.tf4hMfi);
        } else if (selectedGroup.contains("2 группа")) {
            tableHeader.setText("АНАЛИТИЧЕСКИЕ ИНДИКАТОРЫ (СРЕДНЕСРОЧНАЯ ГРУППА) | Мувинг: EMA " + currentEmaPeriod);
            renderGridRow(1, "4 Часа (4h) ", lp.tf4h, lp.getEmaForTimeframe("4H", currentEmaPeriod), lp.tf4hMfi);
            renderGridRow(2, "1 Час (1h)  ", lp.tf1h, lp.getEmaForTimeframe("1H", currentEmaPeriod), lp.tf1hMfi);
            renderGridRow(3, "30 Мин (30m)", lp.tf30m, lp.getEmaForTimeframe("30M", currentEmaPeriod), lp.tf30mMfi);
        } else {
            tableHeader.setText("АНАЛИТИЧЕСКИЕ ИНДИКАТОРЫ (СКАЛЬПЕРСКАЯ ГРУППА) | Мувинг: EMA " + currentEmaPeriod);
            renderGridRow(1, "30 Мин (30m)", lp.tf30m, lp.getEmaForTimeframe("30M", currentEmaPeriod), lp.tf30mMfi);
            renderGridRow(2, "15 Мин (15m)", lp.tf15m, lp.getEmaForTimeframe("15M", currentEmaPeriod), lp.tf15mMfi);
            renderGridRow(3, "5 Мин (5m)  ", lp.tf5m, lp.getEmaForTimeframe("5M", currentEmaPeriod), lp.tf5mMfi);
        }

        // Обновляем заголовок с диагнозом аппаратного детектора 12 стратегий
        AiClient.ScreenSnapshot[] screens = controller.buildScreensForGroup(lp, selectedGroup);
        SignalEngine.GridSetupDiagnosis diagnosis = SignalEngine.classifyGridSetup(
                screens[0], screens[1], screens[2], selectedGroup, currentEmaPeriod
        );
        String dirBadge = "NEUTRAL".equals(diagnosis.direction()) ? "" : " [" + diagnosis.direction() + "]";
        tableHeader.setText(String.format("РЕЖИМ: %s%s — %s | EMA %d",
                diagnosis.baseMode(), dirBadge, diagnosis.strategyTitle(), currentEmaPeriod));
        tableHeader.setStyle("-fx-text-fill: " + diagnosis.badgeColor() + "; -fx-font-size: 13px; -fx-font-weight: bold;");

        checkAndAlertStrongSignals(selectedGroup, lp);
        renderActiveChart();
    }

    private void checkAndAlertStrongSignals(String selectedGroup, IndicatorPackage lp) {
        String[] tfNames;
        StochasticResult[] stochs;
        EmaResult[] emas;
        MfiResult[] mfis;

        if (selectedGroup.contains("1 группа")) {
            tfNames = new String[]{"1W", "1D", "4H"};
            stochs = new StochasticResult[]{lp.tfWeek, lp.tfDay, lp.tf4h};
            emas = new EmaResult[]{lp.getEmaForTimeframe("WEEK", currentEmaPeriod), lp.getEmaForTimeframe("DAY", currentEmaPeriod), lp.getEmaForTimeframe("4H", currentEmaPeriod)};
            mfis = new MfiResult[]{lp.tfWeekMfi, lp.tfDayMfi, lp.tf4hMfi};
        } else if (selectedGroup.contains("2 группа")) {
            tfNames = new String[]{"4H", "1H", "30M"};
            stochs = new StochasticResult[]{lp.tf4h, lp.tf1h, lp.tf30m};
            emas = new EmaResult[]{lp.getEmaForTimeframe("4H", currentEmaPeriod), lp.getEmaForTimeframe("1H", currentEmaPeriod), lp.getEmaForTimeframe("30M", currentEmaPeriod)};
            mfis = new MfiResult[]{lp.tf4hMfi, lp.tf1hMfi, lp.tf30mMfi};
        } else {
            tfNames = new String[]{"30M", "15M", "5M"};
            stochs = new StochasticResult[]{lp.tf30m, lp.tf15m, lp.tf5m};
            emas = new EmaResult[]{lp.getEmaForTimeframe("30M", currentEmaPeriod), lp.getEmaForTimeframe("15M", currentEmaPeriod), lp.getEmaForTimeframe("5M", currentEmaPeriod)};
            mfis = new MfiResult[]{lp.tf30mMfi, lp.tf15mMfi, lp.tf5mMfi};
        }

        StringBuilder foundStrong = new StringBuilder();
        boolean isBullish = true;

        for (int i = 0; i < 3; i++) {
            if (stochs[i].isError() || emas[i].isError() || mfis[i].isError()) continue;
            SignalEngine.StrategySignal sig = SignalEngine.generateSignal(stochs[i], emas[i], mfis[i]);
            if (sig.text().contains("СИЛЬНЫЙ")) {
                foundStrong.append(tfNames[i]).append(": ").append(sig.text()).append(" | ");
                isBullish = sig.text().contains("BUY");
            }
        }

        String activeTicker = (controller.getCurrentlySelectedAsset() != null) ? controller.getCurrentlySelectedAsset().ticker() : "";
        String currentSignature = activeTicker + "_" + foundStrong;

        if (foundStrong.length() > 0 && !currentSignature.equals(lastAlertSignature)) {
            lastAlertSignature = currentSignature;
            SoundAlertService.playStrongSignalAlert(isBullish);
            NtfyNotifier.sendSignalAlert(activeTicker, foundStrong.toString(), isBullish);
            String timeStr = java.time.LocalTime.now().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss"));
            aiResponseArea.setText("🔔 [" + timeStr + "] ОБНАРУЖЕН СИЛЬНЫЙ СИГНАЛ ПО " + activeTicker + "!\n" + foundStrong + "\n\nМожешь нажать [📋 В Cherry Studio], чтобы Анара сразу проверила сетап.");
        } else if (foundStrong.length() == 0) {
            lastAlertSignature = ""; // Сигнал ушёл — разрешаем сработать при появлении нового
        }
    }

    private void renderGridRow(int rowIndex, String tfName, StochasticResult stoch, EmaResult ema, MfiResult mfi) {
        // УМНЫЙ ПЕРЕХВАТ: Если по фьючерсу брокер вернул 0 свечей (нет ликвидности)
        if (stoch.isError() || ema.isError() || mfi.isError()) {
            tableGrid.add(TerminalViewBuilder.createCellLabel(tfName, "#ffffff", "#141923"), 0, rowIndex);
            tableGrid.add(TerminalViewBuilder.createCellLabel("—", "#8b949e", "#161b22"), 1, rowIndex);
            tableGrid.add(TerminalViewBuilder.createCellLabel("—", "#8b949e", "#131a26"), 2, rowIndex);
            tableGrid.add(TerminalViewBuilder.createCellLabel("—", "#8b949e", "#1b1418"), 3, rowIndex);
            tableGrid.add(TerminalViewBuilder.createCellLabel("Нет ликвидности", "#ff9e22", "#261f11"), 4, rowIndex);
            return;
        }

        tableGrid.add(TerminalViewBuilder.createCellLabel(tfName, "#ffffff", "#141923"), 0, rowIndex);

        // Отрисовка Стохастика
        String stochArrow = "";
        String stochColor = "#ffffff";
        if (stoch.k() > stoch.d() + 0.5) {
            stochArrow = " ▲";
            stochColor = "#00ff96";
        } else if (stoch.k() < stoch.d() - 0.5) {
            stochArrow = " ▼";
            stochColor = "#ff5858";
        }
        tableGrid.add(TerminalViewBuilder.createCellLabel(String.format("%.1f / %.1f%s", stoch.k(), stoch.d(), stochArrow), stochColor, "#161b22"), 1, rowIndex);

        // Отрисовка MFI v2
        String divText = mfi.divergenceType().equals("BULLISH") ? " [Δ Бычья]" : (mfi.divergenceType().equals("BEARISH") ? " [Δ Медв]" : "");
        String mfiColor = mfi.divergenceType().equals("BULLISH") ? "#00ffff" : (mfi.divergenceType().equals("BEARISH") ? "#ff10ff" : "#b4d7ff");
        tableGrid.add(TerminalViewBuilder.createCellLabel(String.format("MFI:%.0f%s", mfi.value(), divText), mfiColor, "#131a26"), 2, rowIndex);

        // Отрисовка отклонения от EMA
        String sign = ema.distancePercent() >= 0 ? "+" : "";
        String emaTextColor = ema.distancePercent() >= 0 ? "#ff6e6e" : "#00ff96";
        tableGrid.add(TerminalViewBuilder.createCellLabel(String.format("%s%.2f%%", sign, ema.distancePercent()), emaTextColor, "#1b1418"), 3, rowIndex);

        // ИСПРАВЛЕНО: Вызываем чистый расчет торгового сигнала из ядра ядра (SignalEngine)
        SignalEngine.StrategySignal signal = SignalEngine.generateSignal(stoch, ema, mfi);
        tableGrid.add(TerminalViewBuilder.createCellLabel(signal.text(), signal.textColor(), signal.backgroundColor()), 4, rowIndex);
    }


    private void buildTableHeaders() {
        tableGrid.getChildren().clear();
        tableGrid.add(TerminalViewBuilder.createCellLabel("Таймфрейм\n(Интервал)", "#00a0ff", "#161b22"), 0, 0);
        tableGrid.add(TerminalViewBuilder.createCellLabel("Stochastic\nLines %K / %D", "#ffffff", "#161b22"), 1, 0);
        tableGrid.add(TerminalViewBuilder.createCellLabel("MFI v2 Дивер\nОсциллятор", "#b4d7ff", "#161b22"), 2, 0);

        // ИСПРАВЛЕНО: Динамический заголовок в зависимости от текущего периода EMA
        tableGrid.add(TerminalViewBuilder.createCellLabel("до EMA " + currentEmaPeriod + "\nОтклонение", "#ff6e6e", "#161b22"), 3, 0);

        tableGrid.add(TerminalViewBuilder.createCellLabel("Стратегия\nMean Reversion", "#00ff96", "#161b22"), 4, 0);
    }

    private void clearTableRows() {
        for (int row = 1; row <= 3; row++) {
            for (int col = 0; col < 5; col++) {
                tableGrid.add(TerminalViewBuilder.createCellLabel("Ожидание...", "#8b949e", "#11141a"), col, row);
            }
        }
    }
    public Label getAssetNameLabel() { return assetNameLabel; }
    public Button getFavBtn() { return favBtn; }
    public KiraUiController getController() { return controller; }
    public int getCurrentEmaPeriod() { return currentEmaPeriod; }

    private void renderActiveChart() {
        IndicatorPackage lp = controller.getLastCalculatedPackage();
        if (lp == null || chartViewPane == null) return;

        String tfKey = chartViewPane.getSelectedTfKey();
        String ticker = (controller.getCurrentlySelectedAsset() != null)
                ? controller.getCurrentlySelectedAsset().ticker()
                : "";
        chartViewPane.renderChart(
                ticker,
                tfKey,
                lp.getCandlesForTimeframe(tfKey),
                currentEmaPeriod,
                lp.getLevelsForTimeframe(tfKey)
        );
    }

    public static void main(String[] args) {
        launch(args);
    }
}
