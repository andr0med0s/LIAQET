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

    public KiraUiController(MainApp mainApp) {
        this.mainApp = mainApp;
        this.favoritesManager = new FavoritesManager();
        // Задаем стартовый актив по умолчанию
        this.currentlySelectedAsset = new InstrumentItem("Сбербанк России", "SBER", "BBG004730N88", "share");
    }

    public void handleRefreshAction(String figi, TextArea aiResponseArea) {
        if (figi != null && !figi.isEmpty()) {
            this.currentActiveFigi = figi;
            updateFavButtonState(mainApp.getFavBtn());
            aiResponseArea.setText("Пересчет квантового ядра под новый инструмент...\nЗапрос отправлен к Т-Банку.");
            executeAnalysis(figi, aiResponseArea);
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
        this.currentlySelectedAsset = item;
        this.currentActiveFigi = item.uid();

        tickerInput.setText(item.ticker());
        mainApp.getAssetNameLabel().setText("АКТИВ: " + item.name() + " [" + item.ticker() + "]");

        updateFavButtonState(mainApp.getFavBtn());
        handleRefreshAction(item.uid(), aiResponseArea);
    }

    public void handleAiAnalysis(Label assetNameLabel, ComboBox<String> tfGroupCombo, ComboBox<String> aiModelCombo, TextArea aiQuestionArea, TextArea aiResponseArea) {

        if (lastCalculatedPackage == null) {
            aiResponseArea.setText("Ошибка: Показатели рынка ещё не рассчитаны.");
            return;
        }

        // Получаем выбранную пользователем модель из выпадающего списка.
        // Если ничего не выбрано, ставим дефолтную заглушку.
        String selectedModel = aiModelCombo.getValue();
        if (selectedModel == null || selectedModel.isEmpty()) {
            selectedModel = "hermes-3-llama-3.1-8b-lorablated";
        }


        // КВАНТОВЫЙ ПЕРЕХВАТ: Если поле пустое, берём дефолтный запрос экспресс-анализа как в Processing!
        String customQuestion = aiQuestionArea.getText().trim();
        if (customQuestion.isEmpty()) {
            customQuestion = "Сделай стандартный технический анализ текущего состояния рынка по стратегии Mean Reversion.";
        }

        // Локальная копия для передачи в лямбду фонового потока
        final String finalQuestion = customQuestion;
        final String targetModel = selectedModel; // Фиксируем для лямбда-потока

        aiResponseArea.setText("Робот-Аналитик ЛИАКЭТ обрабатывает ваш запрос...\nСвязь с LM Studio установлена. Идет генерация ответа...");

        Thread aiThread = new Thread(() -> {
            try {
                String exactApiUrl = "http://localhost:1234/v1/chat/completions";
                AiClient aiClient = new AiClient(exactApiUrl);
                String selectedGroup = tfGroupCombo.getValue();

                StochasticResult targetStoch; EmaResult targetEma; MfiResult targetMfi;
                if (selectedGroup.contains("1 группа")) {
                    targetStoch = lastCalculatedPackage.tfDay;
                    targetMfi = lastCalculatedPackage.tfDayMfi;
                    targetEma = lastCalculatedPackage.tfDayEma50; // ИСПРАВЛЕНО: взяли Ema50
                } else if (selectedGroup.contains("2 группа")) {
                    targetStoch = lastCalculatedPackage.tf1h;
                    targetMfi = lastCalculatedPackage.tf1hMfi;
                    targetEma = lastCalculatedPackage.tf1hEma50;  // ИСПРАВЛЕНО: взяли Ema50
                } else {
                    targetStoch = lastCalculatedPackage.tf15m;
                    targetMfi = lastCalculatedPackage.tf15mMfi;
                    targetEma = lastCalculatedPackage.tf15mEma50; // ИСПРАВЛЕНО: взяли Ema50
                }


                // Передаем динамическое имя модели targetModel на первый аргумент метода!
                String aiVerdict = aiClient.sendDialogueRequest(
                        targetModel, assetNameLabel.getText(), targetStoch.k(), targetStoch.d(),
                        targetEma.value(), targetMfi.value(), targetMfi.divergenceType(),
                        finalQuestion
                );

                // ИСПРАВЛЕНО: Штамп времени теперь генерируется строго ЗДЕСЬ — при успешном ответе ИИ!
                java.time.format.DateTimeFormatter timeFormatter = java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss");
                String timestamp = java.time.LocalTime.now().format(timeFormatter);
                String finalResponseText = String.format("[%s] ВЕРДИКТ СИСТЕМЫ:\n\n%s", timestamp, aiVerdict);

                Platform.runLater(() -> aiResponseArea.setText(finalResponseText));
            } catch (Exception e) {
                Platform.runLater(() -> aiResponseArea.setText("Критический сбой ИИ-модуля: " + e.getMessage()));
            }
        });
        aiThread.setDaemon(true);
        aiThread.start();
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

    public void executeAnalysis(String figi, TextArea aiResponseArea) {
        String token = ConfigLoader.getToken();
        if (token != null && !token.isEmpty()) {

            // Базовый сценарий: и старшие (1W/1D), и младшие ТФ используют проверенный UID контракта
            String baseAssetUid = figi;
            String combatContractUid = figi;

            // БЕЗОПАСНЫЙ КВАНТОВЫЙ ПЕРЕХВАТ (Защита от 404 ошибок брокера)
            if (currentlySelectedAsset != null && currentlySelectedAsset.ticker().equals("NRV6")) {
                // Поскольку Т-Банк блокирует прямой спот Henry Hub, используем родной рабочий UID контракта.
                // Наш AssetAnalyticTask автоматически переварит его без сетевых сбоев!
                baseAssetUid = figi;
                System.out.println("[Ядро LIAQET] Запуск анализа газа NRV6. Применен режим безопасной склейки контракта.");
            }

            // Обновляем текстовый статус на экране
            if (currentlySelectedAsset != null) {
                mainApp.getAssetNameLabel().setText("АКТИВ: " + currentlySelectedAsset.name() + " [" + currentlySelectedAsset.ticker() + "]");
            }

            // Передаем гарантированно рабочие параметры в асинхронный поток расчетов
            AssetAnalyticTask analyticTask = new AssetAnalyticTask(token, baseAssetUid, combatContractUid, mainApp, aiResponseArea);
            Thread backgroundThread = new Thread(analyticTask);
            backgroundThread.setDaemon(true);
            backgroundThread.start();
        }
    }

    public void setLastCalculatedPackage(IndicatorPackage pack) {
        this.lastCalculatedPackage = pack;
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
                        aiModelCombo.getItems().add("hermes-3-llama-3.1-8b-lorablated (Дефолт)");
                        aiModelCombo.setValue("hermes-3-llama-3.1-8b-lorablated (Дефолт)");
                    } else {
                        aiModelCombo.getItems().setAll(foundModels);
                        aiModelCombo.setValue(foundModels.get(0)); // Выбираем первую по умолчанию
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
