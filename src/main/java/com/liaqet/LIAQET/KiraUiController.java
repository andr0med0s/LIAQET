package com.liaqet.LIAQET;

import javafx.application.Platform;
import javafx.collections.ObservableList;
import javafx.scene.control.*;
import java.util.List;

/**
 * Контроллер управления бизнес-логикой и событиями интерфейса ЛИАКЭТ.
 */
public class KiraUiController {

    private final MainApp mainApp;
    private final FavoritesManager favoritesManager;
    private IndicatorPackage lastCalculatedPackage = null;
    private String currentActiveFigi = "BBG004730N88";
    private InstrumentItem currentlySelectedAsset = null;
    private SignalPairRow activeScreenerSignal = null;

    public KiraUiController(MainApp mainApp) {
        this.mainApp = mainApp;
        this.favoritesManager = new FavoritesManager();
        this.currentlySelectedAsset = new InstrumentItem("Сбербанк России", "SBER", "BBG004730N88", "share");
    }

    public void handleRefreshAction(String figi, TextArea aiResponseArea) {
        handleRefreshAction(figi, aiResponseArea, false);
    }

    public void handleRefreshAction(String figi, TextArea aiResponseArea, boolean silentMode) {
        if (figi != null && !figi.isEmpty()) {
            this.currentActiveFigi = figi;
            updateFavButtonState(mainApp.getFavBtn());
            if (!silentMode) {
                aiResponseArea.setText("Пересчет квантового ядра под новый инструмент...\nЗапрос отправлен к Т-Банку.");
            }
            executeAnalysis(figi, silentMode ? null : aiResponseArea, silentMode);
        }
    }

    public void executeAnalysis(String figi, TextArea aiResponseArea) {
        executeAnalysis(figi, aiResponseArea, false);
    }

    public void executeAnalysis(String figi, TextArea aiResponseArea, boolean silentMode) {
        String token = ConfigLoader.getToken();
        if (token != null && !token.isEmpty()) {
            InstrumentItem asset = (currentlySelectedAsset != null)
                    ? currentlySelectedAsset
                    : new InstrumentItem("Актив", figi, figi, "share", "");

            mainApp.getAssetNameLabel().setText("АКТИВ: " + asset.name() + " [" + asset.ticker() + "]");

            AssetAnalyticTask analyticTask = new AssetAnalyticTask(token, asset, mainApp, aiResponseArea, silentMode);
            Thread backgroundThread = new Thread(analyticTask);
            backgroundThread.setDaemon(true);
            backgroundThread.start();
        }
    }

    public void handleSearchAction(String searchQuery, ObservableList<InstrumentItem> searchObservableList, TextArea aiResponseArea) {
        if (searchQuery == null || searchQuery.trim().isEmpty()) {
            aiResponseArea.setText("Предупреждение: Введите тикер или название для поиска!");
            return;
        }

        aiResponseArea.setText("Сканирование реестра инструментов Московской Биржи...\nЗапрос отправлен к Т-Банку.");

        Thread searchThread = new Thread(() -> {
            try {
                String token = ConfigLoader.getToken();
                TInvestClient client = new TInvestClient(token);
                List<InstrumentItem> found = client.searchInstruments(searchQuery);

                Platform.runLater(() -> {
                    searchObservableList.setAll(found);
                    if (found.isEmpty()) {
                        aiResponseArea.setText("Поиск завершен: Боевые инструменты по запросу '" + searchQuery + "' не найдены.");
                    } else {
                        aiResponseArea.setText("Поиск успешно завершен. Найдено совпадений: " + found.size() + "\nВыберите инструмент в таблице поиска снизу.");
                    }
                });
            } catch (Exception e) {
                Platform.runLater(() -> aiResponseArea.setText("Ошибка при выполнении поиска: " + e.getMessage()));
            }
        });

        searchThread.setDaemon(true);
        searchThread.start();
    }

    public void handleBudgetFuturesSearch(double budgetRub, boolean reserve30Percent, ObservableList<InstrumentItem> searchObservableList, TextArea aiResponseArea) {
        if (budgetRub <= 0) {
            aiResponseArea.setText("Предупреждение: Укажите корректную сумму бюджета в рублях (> 0).");
            return;
        }
        double effectiveCap = reserve30Percent ? budgetRub * 0.70 : budgetRub;
        aiResponseArea.setText(String.format("Подбор фьючерсов SPBFUT под депозит %.0f ₽ (лимит ГО: %.0f ₽)...", budgetRub, effectiveCap));

        Thread thread = new Thread(() -> {
            try {
                TInvestClient client = new TInvestClient(ConfigLoader.getToken());
                List<InstrumentItem> found = client.findFuturesByBudget(budgetRub, reserve30Percent);

                Platform.runLater(() -> {
                    searchObservableList.setAll(found);
                    if (found.isEmpty()) {
                        aiResponseArea.setText(String.format("Подбор завершён: Живых фьючерсов с ГО <= %.0f ₽ не найдено.", effectiveCap));
                    } else {
                        aiResponseArea.setText(String.format("Найдено фьючерсов по бюджету: %d (отсортированы по росту ГО).\nКликните по строке в списке слева для загрузки.", found.size()));
                    }
                });
            } catch (Exception e) {
                Platform.runLater(() -> aiResponseArea.setText("Ошибка подбора фьючерсов: " + e.getMessage()));
            }
        });
        thread.setDaemon(true);
        thread.start();
    }

    public void handleBudgetSharesSearch(double budgetRub, ObservableList<InstrumentItem> searchObservableList, TextArea aiResponseArea) {
        if (budgetRub <= 0) {
            aiResponseArea.setText("Предупреждение: Укажите корректную сумму бюджета в рублях (> 0).");
            return;
        }
        aiResponseArea.setText(String.format("Подбор акций TQBR со стоимостью лота <= %.0f ₽...", budgetRub));

        Thread thread = new Thread(() -> {
            try {
                TInvestClient client = new TInvestClient(ConfigLoader.getToken());
                List<InstrumentItem> found = client.findSharesByBudget(budgetRub);

                Platform.runLater(() -> {
                    searchObservableList.setAll(found);
                    if (found.isEmpty()) {
                        aiResponseArea.setText(String.format("Подбор завершён: Рублёвых акций с лотом <= %.0f ₽ не найдено.", budgetRub));
                    } else {
                        aiResponseArea.setText(String.format("Найдено акций по бюджету: %d (от дешёвых лотов к дорогим).\nКликните по строке в списке слева для загрузки.", found.size()));
                    }
                });
            } catch (Exception e) {
                Platform.runLater(() -> aiResponseArea.setText("Ошибка подбора акций: " + e.getMessage()));
            }
        });
        thread.setDaemon(true);
        thread.start();
    }

    public void handleFavToggleAction(ObservableList<InstrumentItem> favObservableList, Button favBtn) {
        if (currentlySelectedAsset == null) return;

        String uid = currentlySelectedAsset.uid();
        if (favoritesManager.contains(uid)) {
            favoritesManager.remove(uid);
        } else {
            favoritesManager.add(currentlySelectedAsset);
        }
        favObservableList.setAll(favoritesManager.getFavoritesList());
        updateFavButtonState(favBtn);
    }

    public void selectAssetForAnalysis(InstrumentItem item, TextField tickerInput, TextArea aiResponseArea) {
        if (item == null) return;
        this.activeScreenerSignal = null;
        this.currentlySelectedAsset = item;
        this.currentActiveFigi = item.uid();

        tickerInput.setText(item.ticker());
        mainApp.getAssetNameLabel().setText("АКТИВ: " + item.name() + " [" + item.ticker() + "]");

        updateFavButtonState(mainApp.getFavBtn());
        handleRefreshAction(item.uid(), aiResponseArea);
    }

    /**
     * Выбор фьючерса из окна скринера с сохранением метаданных сигнала Т-Инвестиций для экспорта в Cherry Studio.
     */
    public void selectAssetFromScreener(SignalPairRow row, TextField tickerInput, TextArea aiResponseArea) {
        if (row == null) return;
        selectAssetForAnalysis(row.toFutureInstrumentItem(), tickerInput, aiResponseArea);
        this.activeScreenerSignal = row;
    }

    /**
     * Выбор конкретного фьючерса из списка доступных контрактов в скринере с сохранением метаданных сигнала.
     */
    public void selectAssetFromScreener(SignalPairRow row, InstrumentItem selectedFuture, TextField tickerInput, TextArea aiResponseArea) {
        if (row == null) return;
        InstrumentItem target = (selectedFuture != null) ? selectedFuture : row.toFutureInstrumentItem();
        selectAssetForAnalysis(target, tickerInput, aiResponseArea);
        this.activeScreenerSignal = row;
    }

    /**
     * Выбор базовой акции (спот) из окна скринера с сохранением метаданных сигнала Т-Инвестиций.
     */
    public void selectShareFromScreener(SignalPairRow row, TextField tickerInput, TextArea aiResponseArea) {
        if (row == null) return;
        selectAssetForAnalysis(row.toShareInstrumentItem(), tickerInput, aiResponseArea);
        this.activeScreenerSignal = row;
    }

    public void handleAiAnalysis(
            Label assetNameLabel,
            ComboBox<String> tfGroupCombo,
            ComboBox<String> aiModelCombo,
            String priorityDirection,
            int activeEmaPeriod,
            TextArea aiQuestionArea,
            TextArea aiResponseArea
    ) {

        if (lastCalculatedPackage == null) {
            aiResponseArea.setText("Ошибка: Показатели рынка ещё не рассчитаны.");
            return;
        }

        String selectedModel = aiModelCombo.getValue();
        if (selectedModel == null || selectedModel.isEmpty()) {
            selectedModel = "granite-4.1-8b-i1";
        }

        String customQuestion = aiQuestionArea.getText().trim();
        if (customQuestion.isEmpty()) {
            customQuestion = "Оцени согласованность трех экранов, положение цены относительно EMA " + activeEmaPeriod + " и уровней High/Low, укажи риски входа.";
        }

        final String finalQuestion = customQuestion;
        final String targetModel = selectedModel;
        final String selectedGroup = tfGroupCombo.getValue();
        final String assetTitle = assetNameLabel.getText();
        final String activePriority = (priorityDirection == null || priorityDirection.isEmpty()) ? "AUTO" : priorityDirection;

        aiResponseArea.setText("AI Copilot [Режим: " + activePriority + " | EMA " + activeEmaPeriod + "] собирает срез по 3 экранам и ATR...\nСвязь с LM Studio установлена. Идет анализ...");

        Thread aiThread = new Thread(() -> {
            try {
                String exactApiUrl = "http://localhost:1234/v1/chat/completions";
                AiClient aiClient = new AiClient(exactApiUrl);
                IndicatorPackage lp = lastCalculatedPackage;

                AiClient.ScreenSnapshot s1, s2, s3;

                if (selectedGroup.contains("1 группа")) {
                    s1 = new AiClient.ScreenSnapshot("Неделя (1W)", lp.tfWeek, lp.tfWeekMfi, lp.tfWeekEma50, lp.tfWeekEma200, lp.tfWeekLevels, lp.tfWeekAtr);
                    s2 = new AiClient.ScreenSnapshot("День (1D)", lp.tfDay, lp.tfDayMfi, lp.tfDayEma50, lp.tfDayEma200, lp.tfDayLevels, lp.tfDayAtr);
                    s3 = new AiClient.ScreenSnapshot("4 Часа (4H)", lp.tf4h, lp.tf4hMfi, lp.tf4hEma50, lp.tf4hEma200, lp.tf4hLevels, lp.tf4hAtr);
                } else if (selectedGroup.contains("2 группа")) {
                    s1 = new AiClient.ScreenSnapshot("4 Часа (4H)", lp.tf4h, lp.tf4hMfi, lp.tf4hEma50, lp.tf4hEma200, lp.tf4hLevels, lp.tf4hAtr);
                    s2 = new AiClient.ScreenSnapshot("1 Час (1H)", lp.tf1h, lp.tf1hMfi, lp.tf1hEma50, lp.tf1hEma200, lp.tf1hLevels, lp.tf1hAtr);
                    s3 = new AiClient.ScreenSnapshot("30 Мин (30M)", lp.tf30m, lp.tf30mMfi, lp.tf30mEma50, lp.tf30mEma200, lp.tf30mLevels, lp.tf30mAtr);
                } else {
                    s1 = new AiClient.ScreenSnapshot("30 Мин (30M)", lp.tf30m, lp.tf30mMfi, lp.tf30mEma50, lp.tf30mEma200, lp.tf30mLevels, lp.tf30mAtr);
                    s2 = new AiClient.ScreenSnapshot("15 Мин (15M)", lp.tf15m, lp.tf15mMfi, lp.tf15mEma50, lp.tf15mEma200, lp.tf15mLevels, lp.tf15mAtr);
                    s3 = new AiClient.ScreenSnapshot("5 Мин (5M)", lp.tf5m, lp.tf5mMfi, lp.tf5mEma50, lp.tf5mEma200, lp.tf5mLevels, lp.tf5mAtr);
                }

                String aiVerdict = aiClient.sendCopilotRequest(
                        targetModel,
                        assetTitle,
                        selectedGroup,
                        activePriority,
                        activeEmaPeriod,
                        s1, s2, s3,
                        finalQuestion
                );

                java.time.format.DateTimeFormatter timeFormatter = java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss");
                String timestamp = java.time.LocalTime.now().format(timeFormatter);
                String finalResponseText = String.format("[%s] AI COPILOT [%s | EMA %d] (%s):\n\n%s", timestamp, activePriority, activeEmaPeriod, selectedGroup, aiVerdict);

                appendToCopilotJournal(assetTitle, selectedGroup, activePriority + " | EMA " + activeEmaPeriod, targetModel, finalQuestion, aiVerdict);

                Platform.runLater(() -> aiResponseArea.setText(finalResponseText));
            } catch (Exception e) {
                Platform.runLater(() -> aiResponseArea.setText("Критический сбой ИИ-модуля: " + e.getMessage()));
            }
        });
        aiThread.setDaemon(true);
        aiThread.start();
    }

    private void appendToCopilotJournal(String asset, String group, String priority, String model, String question, String verdict) {
        try {
            String dateTime = java.time.LocalDateTime.now()
                    .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
            String entry = String.format(
                    "====================================================================\n" +
                            "ДАТА: %s | %s\n" +
                            "СЕТКА: %s | ПРИОРИТЕТ: %s | МОДЕЛЬ: %s\n" +
                            "ЗАПРОС: %s\n" +
                            "--------------------------------------------------------------------\n" +
                            "%s\n\n",
                    dateTime, asset, group, priority, model, question, verdict
            );
            java.nio.file.Files.writeString(
                    java.nio.file.Paths.get("copilot_journal.txt"),
                    entry,
                    java.nio.charset.StandardCharsets.UTF_8,
                    java.nio.file.StandardOpenOption.CREATE,
                    java.nio.file.StandardOpenOption.APPEND
            );
        } catch (Exception e) {
            System.err.println("[Дневник ИИ] Не удалось сохранить запись в журнал: " + e.getMessage());
        }
    }
    /**
     * Формирует полный промпт и срез 3 экранов и копирует их в системный буфер обмена для вставки в Cherry Studio.
     */
    public void copySnapshotForCherryStudio(Label assetNameLabel, ComboBox<String> tfGroupCombo, String priorityDirection, TextArea aiQuestionArea, TextArea aiResponseArea) {
        if (lastCalculatedPackage == null) {
            aiResponseArea.setText("Ошибка: Сначала обновите данные по инструменту, чтобы собрать срез.");
            return;
        }
        String selectedGroup = tfGroupCombo.getValue();
        String assetTitle = assetNameLabel.getText();
        String activePriority = (priorityDirection == null || priorityDirection.isEmpty()) ? "AUTO" : priorityDirection;
        String customQuestion = aiQuestionArea.getText().trim();
        if (customQuestion.isEmpty()) {
            customQuestion = "Проведи глубокий разбор сетапа по Трем экранам Элдера и Mean Reversion, проверь новостной фон по активу через веб-поиск и предложи план сделки со стопом по ATR.";
        }
        IndicatorPackage lp = lastCalculatedPackage;
        AiClient.ScreenSnapshot s1, s2, s3;
        if (selectedGroup.contains("1 группа")) {
            s1 = new AiClient.ScreenSnapshot("Неделя (1W)", lp.tfWeek, lp.tfWeekMfi, lp.tfWeekEma50, lp.tfWeekEma200, lp.tfWeekLevels, lp.tfWeekAtr);
            s2 = new AiClient.ScreenSnapshot("День (1D)", lp.tfDay, lp.tfDayMfi, lp.tfDayEma50, lp.tfDayEma200, lp.tfDayLevels, lp.tfDayAtr);
            s3 = new AiClient.ScreenSnapshot("4 Часа (4H)", lp.tf4h, lp.tf4hMfi, lp.tf4hEma50, lp.tf4hEma200, lp.tf4hLevels, lp.tf4hAtr);
        } else if (selectedGroup.contains("2 группа")) {
            s1 = new AiClient.ScreenSnapshot("4 Часа (4H)", lp.tf4h, lp.tf4hMfi, lp.tf4hEma50, lp.tf4hEma200, lp.tf4hLevels, lp.tf4hAtr);
            s2 = new AiClient.ScreenSnapshot("1 Час (1H)", lp.tf1h, lp.tf1hMfi, lp.tf1hEma50, lp.tf1hEma200, lp.tf1hLevels, lp.tf1hAtr);
            s3 = new AiClient.ScreenSnapshot("30 Мин (30M)", lp.tf30m, lp.tf30mMfi, lp.tf30mEma50, lp.tf30mEma200, lp.tf30mLevels, lp.tf30mAtr);
        } else {
            s1 = new AiClient.ScreenSnapshot("30 Мин (30M)", lp.tf30m, lp.tf30mMfi, lp.tf30mEma50, lp.tf30mEma200, lp.tf30mLevels, lp.tf30mAtr);
            s2 = new AiClient.ScreenSnapshot("15 Мин (15M)", lp.tf15m, lp.tf15mMfi, lp.tf15mEma50, lp.tf15mEma200, lp.tf15mLevels, lp.tf15mAtr);
            s3 = new AiClient.ScreenSnapshot("5 Мин (5M)", lp.tf5m, lp.tf5mMfi, lp.tf5mEma50, lp.tf5mEma200, lp.tf5mLevels, lp.tf5mAtr);
        }
        String snapshotText = AiClient.buildMarketSnapshotText(assetTitle, selectedGroup, activePriority, s1, s2, s3);
        String cherryExportPayload =
                "Ты — старший аналитик и риск-менеджер (режим рассуждений + веб-поиск). " +
                        "Ниже актуальный технический срез из терминала ЛИАКЭТ по системе 'Три экрана Элдера + Mean Reversion'.\n" +
                        "1) Проанализируй согласованность 3 экранов, уровни High/Low и волатильность ATR.\n" +
                        "2) Если доступен поиск в интернете — проверь свежие новости и драйверы по этому инструменту за последние 24–48 часов.\n" +
                        "3) Учти приоритет направления (" + activePriority + "): для SHORT вход ищем в верхней зоне канала (у High) с целью к EMA/Low и стопом выше High + ATR; для LONG — в нижней зоне (у Low) с целью к EMA/High и стопом ниже Low - ATR.\n\n" +
                        formatScreenerSignalBlock() +
                        snapshotText +
                        "\n[ЗАДАЧА]: " + customQuestion;
        javafx.scene.input.ClipboardContent content = new javafx.scene.input.ClipboardContent();
        content.putString(cherryExportPayload);
        javafx.scene.input.Clipboard.getSystemClipboard().setContent(content);
        aiResponseArea.setText(
                "[ГОТОВО ДЛЯ CHERRY STUDIO]\n" +
                        "Полный срез рынка (" + assetTitle + " | " + selectedGroup + " | Приоритет: " + activePriority + ") скопирован в буфер обмена!\n\n" +
                        "Переключайся в Cherry Studio, нажимай Ctrl+V и запускай глубокий разбор с веб-поиском."
        );
    }
    /**
     * Автоматически перезаписывает файл latest_market_snapshot.md для автономной работы Cherry Studio (модульный RAG-мост).
     */
    public void exportSnapshotToMarkdownFile() {
        if (lastCalculatedPackage == null) return;
        try {
            IndicatorPackage lp = lastCalculatedPackage;
            String assetTitle = (currentlySelectedAsset != null)
                    ? currentlySelectedAsset.name() + " [" + currentlySelectedAsset.ticker() + "]"
                    : mainApp.getAssetNameLabel().getText();
            String dateTime = java.time.LocalDateTime.now()
                    .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
            AiClient.ScreenSnapshot w = new AiClient.ScreenSnapshot("Неделя (1W)", lp.tfWeek, lp.tfWeekMfi, lp.tfWeekEma50, lp.tfWeekEma200, lp.tfWeekLevels, lp.tfWeekAtr);
            AiClient.ScreenSnapshot d = new AiClient.ScreenSnapshot("День (1D)", lp.tfDay, lp.tfDayMfi, lp.tfDayEma50, lp.tfDayEma200, lp.tfDayLevels, lp.tfDayAtr);
            AiClient.ScreenSnapshot h4 = new AiClient.ScreenSnapshot("4 Часа (4H)", lp.tf4h, lp.tf4hMfi, lp.tf4hEma50, lp.tf4hEma200, lp.tf4hLevels, lp.tf4hAtr);
            AiClient.ScreenSnapshot h1 = new AiClient.ScreenSnapshot("1 Час (1H)", lp.tf1h, lp.tf1hMfi, lp.tf1hEma50, lp.tf1hEma200, lp.tf1hLevels, lp.tf1hAtr);
            AiClient.ScreenSnapshot m30 = new AiClient.ScreenSnapshot("30 Мин (30M)", lp.tf30m, lp.tf30mMfi, lp.tf30mEma50, lp.tf30mEma200, lp.tf30mLevels, lp.tf30mAtr);
            AiClient.ScreenSnapshot m15 = new AiClient.ScreenSnapshot("15 Мин (15M)", lp.tf15m, lp.tf15mMfi, lp.tf15mEma50, lp.tf15mEma200, lp.tf15mLevels, lp.tf15mAtr);
            AiClient.ScreenSnapshot m5 = new AiClient.ScreenSnapshot("5 Мин (5M)", lp.tf5m, lp.tf5mMfi, lp.tf5mEma50, lp.tf5mEma200, lp.tf5mLevels, lp.tf5mAtr);
            String mdContent = String.format(
                    "# Актуальный срез рынка LIAQET\n" +
                            "- Инструмент: %s\n" +
                            "- Время обновления: %s\n\n" +
                            "%s" +
                            "## 1. Инвестиционная сетка (1W / 1D / 4H)\n%s\n" +
                            "## 2. Среднесрочная сетка (4H / 1H / 30M)\n%s\n" +
                            "## 3. Скальперская сетка (30M / 15M / 5M)\n%s\n",
                    assetTitle, dateTime,
                    formatScreenerSignalBlock(),
                    AiClient.buildMarketSnapshotText(assetTitle, "1 группа (1W/1D/4H)", "AUTO", w, d, h4),
                    AiClient.buildMarketSnapshotText(assetTitle, "2 группа (4H/1H/30M)", "AUTO", h4, h1, m30),
                    AiClient.buildMarketSnapshotText(assetTitle, "3 группа (30M/15M/5M)", "AUTO", m30, m15, m5)
            );
            java.nio.file.Files.writeString(
                    java.nio.file.Paths.get("latest_market_snapshot.md"),
                    mdContent,
                    java.nio.charset.StandardCharsets.UTF_8,
                    java.nio.file.StandardOpenOption.CREATE,
                    java.nio.file.StandardOpenOption.TRUNCATE_EXISTING
            );
        } catch (Exception e) {
            System.err.println("[Модуль Cherry Studio] Ошибка записи latest_market_snapshot.md: " + e.getMessage());
        }
    }
    private String formatScreenerSignalBlock() {
        SignalPairRow row = this.activeScreenerSignal;
        if (row == null) return "";
        return String.format(
                "## 0. Активный сигнал Т-Инвестиций (Базовая акция)\n" +
                        "- Базовая акция: %s [%s]\n" +
                        "- Стратегия Т-Банка: %s (Создан: %s)\n" +
                        "- Направление и вероятность: %s | Вероятность: %d%%\n" +
                        "- Ориентиры по акции: Цель: %.2f | Стоп-лосс: %.2f\n" +
                        "- Снимок 1D при отборе: Stoch %%K=%.1f / %%D=%.1f | Канал 20D: %.0f%%\n\n",
                row.shareName(), row.shareTicker(),
                row.strategyName(), row.createDateStr(),
                row.direction(), row.probability(),
                row.targetPrice(), row.stopLoss(),
                row.stochK1D(), row.stochD1D(), row.channelPos1D()
        );
    }
    public void updateFavButtonState(Button favBtn) {
        if (favBtn == null) return;
        if (favoritesManager != null && favoritesManager.contains(currentActiveFigi)) {
            favBtn.setText("[+] В Избранном");
            favBtn.setStyle("-fx-background-color: #531f1f; -fx-text-fill: #ff9e9e; -fx-font-weight: bold;");
        } else {
            favBtn.setText("[-] Добавить");
            favBtn.setStyle("-fx-background-color: #1f5326; -fx-text-fill: #9effa6; -fx-font-weight: bold;");
        }
    }
    public void setLastCalculatedPackage(IndicatorPackage pack) {
        this.lastCalculatedPackage = pack;
        exportSnapshotToMarkdownFile();
    }
    public IndicatorPackage getLastCalculatedPackage() {
        return lastCalculatedPackage;
    }
    public FavoritesManager getFavoritesManager() {
        return favoritesManager;
    }
    public String getCurrentActiveFigi() {
        return currentActiveFigi;
    }
    public InstrumentItem getCurrentlySelectedAsset() {
        return currentlySelectedAsset;
    }
    public void setCurrentlySelectedAsset(InstrumentItem item) {
        this.currentlySelectedAsset = item;
        if (item != null) {
            this.currentActiveFigi = item.uid();
        }
    }
    /**
     * Асинхронно опрашивает LM Studio и заполняет выпадающий список доступными моделями.
     */
    public void loadAvailableAiModels(ComboBox<String> aiModelCombo) {
        Thread loadThread = new Thread(() -> {
            try {
                AiClient aiClient = new AiClient("http://localhost:1234/v1/chat/completions");
                List<String> foundModels = aiClient.fetchAvailableModels();
                Platform.runLater(() -> {
                    if (foundModels.isEmpty()) {
                        aiModelCombo.getItems().add("granite-4.1-8b-i1 (Дефолт)");
                        aiModelCombo.setValue("granite-4.1-8b-i1 (Дефолт)");
                    } else {
                        aiModelCombo.getItems().setAll(foundModels);
                        String defaultModel = foundModels.stream()
                                .filter(m -> m.toLowerCase().contains("granite-4.1-8b"))
                                .findFirst()
                                .orElse(foundModels.get(0));
                        aiModelCombo.setValue(defaultModel);
                    }
                });
            } catch (Exception e) {
                Platform.runLater(() -> {
                    aiModelCombo.getItems().add("Ошибка подключения к LM Studio");
                    aiModelCombo.setValue("Ошибка подключения к LM Studio");
                });
            }
        });
        loadThread.setDaemon(true);
        loadThread.start();
    }
}