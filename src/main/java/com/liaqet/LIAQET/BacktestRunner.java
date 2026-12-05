package com.liaqet.LIAQET;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Stream;

/**
 * Автономный калибратор-бэктестер LIAQET.
 * Прогоняет стратегию Mean Reversion по локальным кэшам склеенных фьючерсов (cache/stitched_*.json)
 * и генерирует калибровочный паспорт backtest_stats.md для Киры (теханализ) и Мии (риск-менеджмент).
 */
public class BacktestRunner {

    private static final int LOOKFORWARD_BARS = 5; // Горизонт удержания/проверки отскока (5 торговых дней)
    private static final int COOLDOWN_BARS = 3;    // Защита от дублирования одного и того же сетапа подряд

    public static void main(String[] args) {
        System.out.println(runAllCachedBacktests());
    }

    /**
     * Основной метод расчёта бэктестов по всем кэшам в cache/stitched_*.json.
     * Возвращает текстовый статус: успех или описание ошибки.
     */
    public static String runAllCachedBacktests() {
        Path cacheDir = Paths.get("cache");
        if (!Files.exists(cacheDir) || !Files.isDirectory(cacheDir)) {
            String msg = "[Бэктестер] Папка cache/ не найдена. Сначала откройте нужные инструменты в LIAQET.";
            System.err.println(msg);
            return msg;
        }

        List<Path> cacheFiles;
        try (Stream<Path> stream = Files.list(cacheDir)) {
            cacheFiles = stream
                    .filter(p -> {
                        String name = p.getFileName().toString();
                        return (name.startsWith("stitched_") || name.startsWith("share_")) && name.endsWith(".json");
                    })
                    .sorted()
                    .toList();
        } catch (Exception e) {
            String msg = "[Бэктестер] Ошибка чтения папки cache/: " + e.getMessage();
            System.err.println(msg);
            return msg;
        }

        if (cacheFiles.isEmpty()) {
            String msg = "[Бэктестер] В папке cache/ пока нет файлов stitched_*.json или share_*.json.";
            System.out.println(msg);
            return msg;
        }

        StringBuilder md = new StringBuilder();
        String nowStr = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));

        md.append("# Калибровочный паспорт инструментов LIAQET (Бэктест 1D Mean Reversion)\n");
        md.append("- **Дата расчёта:** ").append(nowStr).append("\n");
        md.append("- **Базовые правила фильтра:** Дивергенция MFI v2 + отклонение от EMA50 (> 0.8%) | Горизонт: ").append(LOOKFORWARD_BARS).append(" дн.\n");
        md.append("- **Назначение:** Для Киры (пороги отклонения от EMA) и Мии (статистический стоп в долях ATR14) по фьючерсам и акциям.\n\n");

        md.append("| Инструмент | Свечей 1D | Сигналов (L/S) | Винрейт (возврат к EMA50) | Среднее откл. от EMA50 | Реком. стоп Мии (80% MAE) | Ср. импульс профита (MFE) |\n");
        md.append("| :--- | :---: | :---: | :---: | :---: | :---: | :---: |\n");

        StringBuilder detailsBlock = new StringBuilder("\n## Детализация по инструментам\n");
        int processedCount = 0;

        for (Path file : cacheFiles) {
            String fileName = file.getFileName().toString();
            boolean isShare = fileName.startsWith("share_");
            String rawCode = fileName
                    .replace("stitched_", "")
                    .replace("share_", "")
                    .replace(".json", "")
                    .toUpperCase();
            String displayLabel = isShare ? rawCode + " [Акция]" : rawCode + " [Фьюч]";

            List<Candle> candles = loadCandles(file);

            if (candles.size() < 80) {
                System.out.println("[Бэктестер] Пропуск " + displayLabel + ": недостаточно свечей (" + candles.size() + ")");
                continue;
            }

            AssetBacktestStats stats = runBacktestForAsset(displayLabel, candles);
            md.append(stats.toTableRow()).append("\n");
            detailsBlock.append(stats.toDetailedNotes()).append("\n");
            System.out.println("[Бэктестер] Обработан " + displayLabel + ": сделок = " + stats.totalTrades + ", винрейт = " + String.format("%.0f%%", stats.winRate()));
            processedCount++;
        }

        md.append(detailsBlock);

        try {
            Path outPath = Paths.get("backtest_stats.md");
            Files.writeString(outPath, md.toString(), StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
            String result = "[Калибровка завершена] Обработано активов: " + processedCount + ". Файл backtest_stats.md обновлён!";
            System.out.println("\n" + result);
            return result;
        } catch (Exception e) {
            String msg = "[Бэктестер] Ошибка сохранения backtest_stats.md: " + e.getMessage();
            System.err.println(msg);
            return msg;
        }
    }

    private static AssetBacktestStats runBacktestForAsset(String asset, List<Candle> candles) {
        int total = 0, longs = 0, shorts = 0, wins = 0;
        double sumAbsEmaDist = 0.0;
        double maxAbsEmaDist = 0.0;
        List<Double> maeInAtrList = new ArrayList<>();
        List<Double> mfeInAtrList = new ArrayList<>();

        int lastSignalIdx = -COOLDOWN_BARS;

        // Проходим по истории, оставляя запас в конце для оценки исхода сделки
        for (int i = 60; i < candles.size() - LOOKFORWARD_BARS; i++) {
            if (i - lastSignalIdx < COOLDOWN_BARS) continue;

            List<Candle> slice = candles.subList(0, i + 1);
            EmaResult ema50 = IndicatorsEngine.calculateEma(slice, 50);
            MfiResult mfi = IndicatorsEngine.calculateMfiDivergenceV2(slice, 14);
            double atr = IndicatorsEngine.calculateAtr(slice, 14);

            if (ema50.isError() || mfi.isError() || atr <= 0) continue;

            boolean isBullSetup = "BULLISH".equals(mfi.divergenceType()) && ema50.distancePercent() < -0.8;
            boolean isBearSetup = "BEARISH".equals(mfi.divergenceType()) && ema50.distancePercent() > 0.8;

            if (!isBullSetup && !isBearSetup) continue;

            lastSignalIdx = i;
            total++;
            if (isBullSetup) longs++; else shorts++;

            double entryPrice = candles.get(i).close();
            double absDist = Math.abs(ema50.distancePercent());
            sumAbsEmaDist += absDist;
            if (absDist > maxAbsEmaDist) maxAbsEmaDist = absDist;

            double maxAdverse = 0.0;   // Максимальный уход против нас (MAE)
            double maxFavorable = 0.0; // Максимальный ход в нашу сторону (MFE)
            boolean reachedTarget = false;

            for (int f = 1; f <= LOOKFORWARD_BARS; f++) {
                Candle futureBar = candles.get(i + f);
                if (isBullSetup) {
                    maxAdverse = Math.max(maxAdverse, entryPrice - futureBar.low());
                    maxFavorable = Math.max(maxFavorable, futureBar.high() - entryPrice);
                    // Считаем успехом возврат к EMA50 или движение в плюс >= 1.0 ATR
                    if (futureBar.high() >= ema50.value() || (futureBar.high() - entryPrice) >= atr) {
                        reachedTarget = true;
                    }
                } else {
                    maxAdverse = Math.max(maxAdverse, futureBar.high() - entryPrice);
                    maxFavorable = Math.max(maxFavorable, entryPrice - futureBar.low());
                    if (futureBar.low() <= ema50.value() || (entryPrice - futureBar.low()) >= atr) {
                        reachedTarget = true;
                    }
                }
            }

            if (reachedTarget) wins++;
            maeInAtrList.add(maxAdverse / atr);
            mfeInAtrList.add(maxFavorable / atr);
        }

        double avgDist = total > 0 ? sumAbsEmaDist / total : 0.0;
        double safeStopAtr = percentile(maeInAtrList, 0.80); // Стоп, который выдерживает 80% откатов
        double avgMfeAtr = mfeInAtrList.stream().mapToDouble(Double::doubleValue).average().orElse(0.0);

        return new AssetBacktestStats(asset, candles.size(), total, longs, shorts, wins, avgDist, maxAbsEmaDist, safeStopAtr, avgMfeAtr);
    }

    private static double percentile(List<Double> values, double p) {
        if (values == null || values.isEmpty()) return 1.0;
        List<Double> sorted = new ArrayList<>(values);
        Collections.sort(sorted);
        int idx = (int) Math.ceil(p * sorted.size()) - 1;
        idx = Math.max(0, Math.min(sorted.size() - 1, idx));
        return sorted.get(idx);
    }

    private static List<Candle> loadCandles(Path path) {
        List<Candle> list = new ArrayList<>();
        try {
            String raw = Files.readString(path, StandardCharsets.UTF_8);
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                list.add(new Candle(
                        Instant.parse(o.getString("t")),
                        o.getDouble("o"),
                        o.getDouble("h"),
                        o.getDouble("l"),
                        o.getDouble("c"),
                        o.getLong("v")
                ));
            }
        } catch (Exception e) {
            System.err.println("[Бэктестер] Ошибка чтения " + path + ": " + e.getMessage());
        }
        return list;
    }

    private record AssetBacktestStats(
            String asset,
            int barsCount,
            int totalTrades,
            int longTrades,
            int shortTrades,
            int wins,
            double avgEmaDistPct,
            double maxEmaDistPct,
            double recommendedStopAtr,
            double avgProfitImpulseAtr
    ) {
        double winRate() {
            return totalTrades > 0 ? (wins * 100.0) / totalTrades : 0.0;
        }

        String toTableRow() {
            if (totalTrades == 0) {
                return String.format("| **%s** | %d | 0 | — | — | 1.00 ATR (база) | — |", asset, barsCount);
            }
            return String.format(
                    "| **%s** | %d | %d (%dL / %dS) | **%.0f%%** | %.2f%% (пик %.2f%%) | **%.2f ATR** | +%.2f ATR |",
                    asset, barsCount, totalTrades, longTrades, shortTrades,
                    winRate(), avgEmaDistPct, maxEmaDistPct, recommendedStopAtr, avgProfitImpulseAtr
            );
        }

        String toDetailedNotes() {
            if (totalTrades == 0) {
                return String.format("- **%s:** На дневном графике строгих дивергенций MFI v2 с отклонением >0.8%% не зафиксировано (использовать стандартные фильтры 4H/1H).", asset);
            }
            return String.format(
                    "- %s: В среднем разворот по MFI v2 происходит при отклонении %.2f%% от EMA50 (экстремум до %.2f%%). " +
                            "Для Мии: стоп %.2f ATR(14) покрывает 80%% шумовых выносов; средний потенциал хода в прибыль составляет +%.2f ATR.",
                    asset, avgEmaDistPct, maxEmaDistPct, recommendedStopAtr, avgProfitImpulseAtr
            );
        }
    }
}