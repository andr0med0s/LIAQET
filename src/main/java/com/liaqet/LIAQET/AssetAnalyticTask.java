package com.liaqet.LIAQET;

import javafx.application.Platform;
import javafx.scene.control.TextArea;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * Фоновый движок сбора и многоконтурного расчета показателей рынка.
 * Поддерживает автоматическую Back-adjusted склейку фьючерсов для старшего контура (1W / 1D).
 */
public class AssetAnalyticTask implements Runnable {
    private final TInvestClient client;
    private final InstrumentItem targetAsset;
    private final MainApp mainApp;
    private final TextArea aiArea;
    private final boolean silentMode;

    public AssetAnalyticTask(String token, InstrumentItem targetAsset, MainApp mainApp, TextArea aiArea) {
        this(token, targetAsset, mainApp, aiArea, false);
    }

    public AssetAnalyticTask(String token, InstrumentItem targetAsset, MainApp mainApp, TextArea aiArea, boolean silentMode) {
        this.client = new TInvestClient(token);
        this.targetAsset = targetAsset;
        this.mainApp = mainApp;
        this.aiArea = aiArea;
        this.silentMode = silentMode;
    }

    @Override
    public void run() {
        String combatContractUid = targetAsset.uid();
        if (combatContractUid == null || !combatContractUid.contains("-") || combatContractUid.length() != 36) {
            String resolvedUid = client.resolveUidByTicker(targetAsset.ticker());
            if (!resolvedUid.isEmpty()) {
                combatContractUid = resolvedUid;
                System.out.println("[AssetAnalyticTask] Восстановлен актуальный UID для " + targetAsset.ticker() + ": " + combatContractUid);
            }
        }
        Instant now = Instant.now();

        try {
            IndicatorPackage pack = new IndicatorPackage();
            List<Candle> cDay;

            // КОНТУР 1: СТАРШИЕ ТАЙМФРЕЙМЫ (1W / 1D)
            boolean isFuture = "future".equalsIgnoreCase(targetAsset.type()) || "futures".equalsIgnoreCase(targetAsset.type());
            String baseCode = (targetAsset.basicAsset() != null) ? targetAsset.basicAsset().trim().toUpperCase() : "";

            // Авто-определение базового актива по первым 2 буквам тикера, если поле пришло пустым
            if (isFuture && baseCode.isEmpty() && targetAsset.ticker() != null && targetAsset.ticker().length() >= 2) {
                baseCode = targetAsset.ticker().substring(0, 2).toUpperCase();
            }

            if (isFuture && !baseCode.isEmpty()) {
                final String logBase = baseCode;
                Platform.runLater(() -> {
                    if (!silentMode) aiArea.setText("Запущена квантовая склейка фьючерсов (" + logBase + ") за 4 года...");
                });
                cDay = client.fetchStitchedFutureDayCandles(baseCode, combatContractUid, now.minus(1500, ChronoUnit.DAYS), now);

                if ("NR".equals(baseCode) && cDay.size() < 1000) {
                    Platform.runLater(() -> {
                        if (!silentMode) aiArea.setText("Добираем многолетнюю историю газа (NG) для недельного контура...");
                    });
                    List<Candle> ngStitched = client.fetchStitchedFutureDayCandles("NG", combatContractUid, now.minus(1500, ChronoUnit.DAYS), now);
                    if (ngStitched.size() > cDay.size()) {
                        cDay = ngStitched;
                    }
                }

                if (cDay.size() < 50) {
                    cDay = client.fetchCandles(combatContractUid, "CANDLE_INTERVAL_DAY", now.minus(1500, ChronoUnit.DAYS), now);
                }
            } else {
                cDay = client.fetchCandles(combatContractUid, "CANDLE_INTERVAL_DAY", now.minus(1500, ChronoUnit.DAYS), now);
                String shareTicker = (targetAsset.ticker() != null) ? targetAsset.ticker().trim().toUpperCase() : "";
                if (!shareTicker.isEmpty() && cDay.size() >= 80) {
                    client.saveShareDayCache(shareTicker, cDay);
                }
            }

            List<Candle> cWeek = IndicatorsEngine.aggregateDaysToWeeks(cDay);
            pack.candlesDay = cDay;
            pack.candlesWeek = cWeek;

            // Неделя (1W)
            pack.tfWeek = IndicatorsEngine.calculateStochastic533(cWeek);
            pack.tfWeekMfi = IndicatorsEngine.calculateMfiDivergenceV2(cWeek, 14);
            pack.tfWeekEma50 = IndicatorsEngine.calculateEma(cWeek, 50);
            pack.tfWeekEma200 = IndicatorsEngine.calculateEma(cWeek, 200);
            pack.tfWeekLevels = IndicatorsEngine.calculatePriceLevels(cWeek, 20);
            pack.tfWeekAtr = IndicatorsEngine.calculateAtr(cWeek, 14);

            // День (1D)
            pack.tfDay = IndicatorsEngine.calculateStochastic533(cDay);
            pack.tfDayMfi = IndicatorsEngine.calculateMfiDivergenceV2(cDay, 14);
            pack.tfDayEma50 = IndicatorsEngine.calculateEma(cDay, 50);
            pack.tfDayEma200 = IndicatorsEngine.calculateEma(cDay, 200);
            pack.tfDayLevels = IndicatorsEngine.calculatePriceLevels(cDay, 20);
            pack.tfDayAtr = IndicatorsEngine.calculateAtr(cDay, 14);

            // КОНТУР 2: МЛАДШИЕ ТАЙМФРЕЙМЫ (строго по боевому контракту combatContractUid)
            // 4 Часа (4h)
            List<Candle> c4h = client.fetchCandles(combatContractUid, "CANDLE_INTERVAL_4_HOUR", now.minus(60, ChronoUnit.DAYS), now);
            pack.candles4h = c4h;
            pack.tf4h = IndicatorsEngine.calculateStochastic533(c4h);
            pack.tf4hMfi = IndicatorsEngine.calculateMfiDivergenceV2(c4h, 14);
            pack.tf4hEma50 = IndicatorsEngine.calculateEma(c4h, 50);
            pack.tf4hEma200 = IndicatorsEngine.calculateEma(c4h, 200);
            pack.tf4hLevels = IndicatorsEngine.calculatePriceLevels(c4h, 20);
            pack.tf4hAtr = IndicatorsEngine.calculateAtr(c4h, 14);

            // 1 Час (1h)
            List<Candle> c1h = client.fetchCandles(combatContractUid, "CANDLE_INTERVAL_HOUR", now.minus(20, ChronoUnit.DAYS), now);
            pack.candles1h = c1h;
            pack.tf1h = IndicatorsEngine.calculateStochastic533(c1h);
            pack.tf1hMfi = IndicatorsEngine.calculateMfiDivergenceV2(c1h, 14);
            pack.tf1hEma50 = IndicatorsEngine.calculateEma(c1h, 50);
            pack.tf1hEma200 = IndicatorsEngine.calculateEma(c1h, 200);
            pack.tf1hLevels = IndicatorsEngine.calculatePriceLevels(c1h, 20);
            pack.tf1hAtr = IndicatorsEngine.calculateAtr(c1h, 14);

            // 30 Минут (30m)
            List<Candle> c30m = client.fetchCandles(combatContractUid, "CANDLE_INTERVAL_30_MIN", now.minus(10, ChronoUnit.DAYS), now);
            pack.candles30m = c30m;
            pack.tf30m = IndicatorsEngine.calculateStochastic533(c30m);
            pack.tf30mMfi = IndicatorsEngine.calculateMfiDivergenceV2(c30m, 14);
            pack.tf30mEma50 = IndicatorsEngine.calculateEma(c30m, 50);
            pack.tf30mEma200 = IndicatorsEngine.calculateEma(c30m, 200);
            pack.tf30mLevels = IndicatorsEngine.calculatePriceLevels(c30m, 20);
            pack.tf30mAtr = IndicatorsEngine.calculateAtr(c30m, 14);

            // 15 Минут (15m)
            List<Candle> c15m = client.fetchCandles(combatContractUid, "CANDLE_INTERVAL_15_MIN", now.minus(5, ChronoUnit.DAYS), now);
            pack.candles15m = c15m;
            pack.tf15m = IndicatorsEngine.calculateStochastic533(c15m);
            pack.tf15mMfi = IndicatorsEngine.calculateMfiDivergenceV2(c15m, 14);
            pack.tf15mEma50 = IndicatorsEngine.calculateEma(c15m, 50);
            pack.tf15mEma200 = IndicatorsEngine.calculateEma(c15m, 200);
            pack.tf15mLevels = IndicatorsEngine.calculatePriceLevels(c15m, 20);
            pack.tf15mAtr = IndicatorsEngine.calculateAtr(c15m, 14);

            // 5 Минут (5m)
            List<Candle> c5m = client.fetchCandles(combatContractUid, "CANDLE_INTERVAL_5_MIN", now.minus(2, ChronoUnit.DAYS), now);
            pack.candles5m = c5m;
            pack.tf5m = IndicatorsEngine.calculateStochastic533(c5m);
            pack.tf5mMfi = IndicatorsEngine.calculateMfiDivergenceV2(c5m, 14);
            pack.tf5mEma50 = IndicatorsEngine.calculateEma(c5m, 50);
            pack.tf5mEma200 = IndicatorsEngine.calculateEma(c5m, 200);
            pack.tf5mLevels = IndicatorsEngine.calculatePriceLevels(c5m, 20);
            pack.tf5mAtr = IndicatorsEngine.calculateAtr(c5m, 14);

            final int finalDayCount = cDay.size();
            final int finalWeekCount = cWeek.size();

            Platform.runLater(() -> {
                InstrumentItem current = mainApp.getController().getCurrentlySelectedAsset();
                if (current != null && !current.uid().equals(targetAsset.uid())) {
                    System.out.println("[AssetAnalyticTask] Отброшен устаревший поток для " + targetAsset.ticker());
                    return;
                }
                mainApp.updateUiWithPackage(pack);
                if (!silentMode) {
                    aiArea.setText("Данные успешно пересчитаны и загружены (склеено дневных свечей: " + finalDayCount + ", недельных: " + finalWeekCount + "). Выберите сценарий и задайте вопрос Копайлоту.");
                }
            });

        } catch (Exception e) {
            Platform.runLater(() -> aiArea.setText("Ошибка сети или математического ядра: " + e.getMessage()));
        }
    }
}
