package com.liaqet.LIAQET;

import javafx.application.Platform;
import javafx.scene.control.TextArea;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * Комплексный диспетчер расчетов LIAQET.
 * Асинхронно собирает данные с базового актива и боевого фьючерса,
 * рассчитывая индикаторы для всех групп таймфреймов.
 */
public class AssetAnalyticTask implements Runnable {
    private final TInvestClient client;
    private final String baseAssetUid;      // UID спота / индекса (для 1W и 1D)
    private final String combatContractUid;  // UID торгуемого фьючерса (для мелких TF)
    private final MainApp mainApp;
    private final TextArea aiArea;

    public AssetAnalyticTask(String token, String baseAssetUid, String combatContractUid, MainApp mainApp, TextArea aiArea) {
        this.client = new TInvestClient(token);
        this.baseAssetUid = baseAssetUid;
        this.combatContractUid = combatContractUid;
        this.mainApp = mainApp;
        this.aiArea = aiArea;
    }

    @Override
    public void run() {
        System.out.println("[Диспетчер] Запуск двухконтурного квантового расчета.");
        System.out.println("Базовый актив: " + baseAssetUid + " | Боевой контракт: " + combatContractUid);
        Instant now = Instant.now();

        try {
            IndicatorPackage pack = new IndicatorPackage();

            // =========================================================================
            // КОНТУР 1: СТАРШИЕ ТАЙМФРЕЙМЫ (Берем с БАЗОВОГО АКТИВА, чтобы убрать гэпы)
            // =========================================================================

            // Недельный таймфрейм (1W)

// =========================================================================
// КОНТУР 1: СТАРШИЕ ТАЙМФРЕЙМЫ (С полной автономной агрегацией)
// =========================================================================

// Расширяем до ~4 лет истории, чтобы aggregateDaysToWeeks собрал больше 200 недель для EMA 200!
            List<Candle> cDay = client.fetchCandles(baseAssetUid, "CANDLE_INTERVAL_DAY", now.minus(1500, ChronoUnit.DAYS), now);

// 2. АВТОНОМНЫЙ ПЕРЕХВАТ: Собираем недели прямо в памяти вашего ноутбука!
            List<Candle> cWeek = IndicatorsEngine.aggregateDaysToWeeks(cDay);

// Расчёт индикаторов для Недели (1W) по агрегированным данным
            pack.tfWeek = IndicatorsEngine.calculateStochastic533(cWeek);
            pack.tfWeekMfi = IndicatorsEngine.calculateMfiDivergenceV2(cWeek, 14);
            pack.tfWeekEma50 = IndicatorsEngine.calculateEma(cWeek, 50);
            pack.tfWeekEma200 = IndicatorsEngine.calculateEma(cWeek, 200);
            pack.tfWeekLevels = IndicatorsEngine.calculatePriceLevels(cWeek, 20);
            pack.tfWeekAtr = IndicatorsEngine.calculateAtr(cWeek, 14);

// Расчёт индикаторов для Дня (1D) по скачанным данным
            pack.tfDay = IndicatorsEngine.calculateStochastic533(cDay);
            pack.tfDayMfi = IndicatorsEngine.calculateMfiDivergenceV2(cDay, 14);
            pack.tfDayEma50 = IndicatorsEngine.calculateEma(cDay, 50);
            pack.tfDayEma200 = IndicatorsEngine.calculateEma(cDay, 200);
            pack.tfDayLevels = IndicatorsEngine.calculatePriceLevels(cDay, 20);
            pack.tfDayAtr = IndicatorsEngine.calculateAtr(cDay, 14);

            // =========================================================================
            // КОНТУР 2: МЛАДШИЕ ТАЙМФРЕЙМЫ (Берем с БОЕВОГО КОНТРАКТА фьючерса)
            // =========================================================================

            // 4 Часа (4h)
            List<Candle> c4h = client.fetchCandles(combatContractUid, "CANDLE_INTERVAL_4_HOUR", now.minus(60, ChronoUnit.DAYS), now);
            pack.tf4h = IndicatorsEngine.calculateStochastic533(c4h);
            pack.tf4hMfi = IndicatorsEngine.calculateMfiDivergenceV2(c4h, 14);
            pack.tf4hEma50 = IndicatorsEngine.calculateEma(c4h, 50);
            pack.tf4hEma200 = IndicatorsEngine.calculateEma(c4h, 200);
            pack.tf4hLevels = IndicatorsEngine.calculatePriceLevels(c4h, 20);
            pack.tf4hAtr = IndicatorsEngine.calculateAtr(c4h, 14);

            // 1 Час (1h)
            List<Candle> c1h = client.fetchCandles(combatContractUid, "CANDLE_INTERVAL_HOUR", now.minus(20, ChronoUnit.DAYS), now);
            pack.tf1h = IndicatorsEngine.calculateStochastic533(c1h);
            pack.tf1hMfi = IndicatorsEngine.calculateMfiDivergenceV2(c1h, 14);
            pack.tf1hEma50 = IndicatorsEngine.calculateEma(c1h, 50);
            pack.tf1hEma200 = IndicatorsEngine.calculateEma(c1h, 200);
            pack.tf1hLevels = IndicatorsEngine.calculatePriceLevels(c1h, 20);
            pack.tf1hAtr = IndicatorsEngine.calculateAtr(c1h, 14);

            // 30 Минут (30m)
            List<Candle> c30m = client.fetchCandles(combatContractUid, "CANDLE_INTERVAL_30_MIN", now.minus(10, ChronoUnit.DAYS), now);
            pack.tf30m = IndicatorsEngine.calculateStochastic533(c30m);
            pack.tf30mMfi = IndicatorsEngine.calculateMfiDivergenceV2(c30m, 14);
            pack.tf30mEma50 = IndicatorsEngine.calculateEma(c30m, 50);
            pack.tf30mEma200 = IndicatorsEngine.calculateEma(c30m, 200);
            pack.tf30mLevels = IndicatorsEngine.calculatePriceLevels(c30m, 20);
            pack.tf30mAtr = IndicatorsEngine.calculateAtr(c30m, 14);

            // 15 Минут (15m)
            List<Candle> c15m = client.fetchCandles(combatContractUid, "CANDLE_INTERVAL_15_MIN", now.minus(5, ChronoUnit.DAYS), now);
            pack.tf15m = IndicatorsEngine.calculateStochastic533(c15m);
            pack.tf15mMfi = IndicatorsEngine.calculateMfiDivergenceV2(c15m, 14);
            pack.tf15mEma50 = IndicatorsEngine.calculateEma(c15m, 50);
            pack.tf15mEma200 = IndicatorsEngine.calculateEma(c15m, 200);
            pack.tf15mLevels = IndicatorsEngine.calculatePriceLevels(c15m, 20);
            pack.tf15mAtr = IndicatorsEngine.calculateAtr(c15m, 14);

            // 5 Минут (5m)
            List<Candle> c5m = client.fetchCandles(combatContractUid, "CANDLE_INTERVAL_5_MIN", now.minus(2, ChronoUnit.DAYS), now);
            pack.tf5m = IndicatorsEngine.calculateStochastic533(c5m);
            pack.tf5mMfi = IndicatorsEngine.calculateMfiDivergenceV2(c5m, 14);
            pack.tf5mEma50 = IndicatorsEngine.calculateEma(c5m, 50);
            pack.tf5mEma200 = IndicatorsEngine.calculateEma(c5m, 200);
            pack.tf5mLevels = IndicatorsEngine.calculatePriceLevels(c5m, 20);
            pack.tf5mAtr = IndicatorsEngine.calculateAtr(c5m, 14);

            // Безопасный проброс результатов в JavaFX UI thread
            Platform.runLater(() -> {
                mainApp.updateUiWithPackage(pack);
                aiArea.setText("Двухконтурный расчет завершен без гэпов экспирации!\nВсе таймфреймы получили EMA 50 и EMA 200.");
            });

        } catch (Exception e) {
            Platform.runLater(() -> aiArea.setText("Критический сбой в аналитическом потоке: " + e.getMessage()));
        }
    }
}
