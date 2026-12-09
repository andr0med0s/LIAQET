package com.liaqet.LIAQET;

/**
 * Квантовое аналитическое ядро сигналов LIAQET.
 * Содержит построчный классификатор Mean Reversion и мульти-экранный детектор 12 стратегий (4 режима x 3 сетки Элдера).
 */
public class SignalEngine {

    // Параметры отображения построчного сигнала в таблице
    public record StrategySignal(String text, String textColor, String backgroundColor) {}

    // Результат аппаратного детектора 12 стратегий по 3 экранам
    public record GridSetupDiagnosis(
            String baseMode,       // MEAN_REVERSION, TREND_PULLBACK, RANGE_BREAKOUT, LIQUIDITY_SWEEP, WAIT
            String strategyTitle,  // Конкретное название из 12 стратегий под выбранную сетку
            String direction,      // LONG, SHORT, NEUTRAL
            String rationale,      // Краткое математическое обоснование для UI и AI Copilot
            String badgeColor      // HEX-цвет бейджа для интерфейса
    ) {
        public String toSnapshotTag() {
            if ("WAIT".equals(baseMode)) {
                return String.format("WAIT (%s) — %s", strategyTitle, rationale);
            }
            return String.format("%s [%s] -> %s (%s)", baseMode, direction, strategyTitle, rationale);
        }
    }

    /**
     * Генерирует построчный торговый вердикт по стратегии возврата к средней (для ячеек таблицы).
     */
    public static StrategySignal generateSignal(StochasticResult stoch, EmaResult ema, MfiResult mfi) {
        if (stoch.isError() || ema.isError() || mfi.isError()) {
            return new StrategySignal("Нет ликвидности", "#ff9e22", "#261f11");
        }

        String text = "Поиск паттерна";
        String textColor = "#8b949e";
        String backgroundColor = "#161b22";

        if ("BULLISH".equals(mfi.divergenceType()) && ema.distancePercent() < -0.8) {
            text = "★ СИЛЬНЫЙ BUY";
            textColor = "#00ff96";
            backgroundColor = "#11261a";
        } else if ("BEARISH".equals(mfi.divergenceType()) && ema.distancePercent() > 0.8) {
            text = "★ СИЛЬНЫЙ SELL";
            textColor = "#ff3b3b";
            backgroundColor = "#2b1414";
        } else if (stoch.k() <= 20 && ema.distancePercent() < -1.5) {
            text = "BUY (Скальп)";
            textColor = "#00c878";
            backgroundColor = "#141923";
        } else if (stoch.k() >= 80 && ema.distancePercent() > 1.5) {
            text = "SELL (Скальп)";
            textColor = "#c83232";
            backgroundColor = "#141923";
        }

        return new StrategySignal(text, textColor, backgroundColor);
    }

    /**
     * Аппаратный классификатор 12 стратегий (Слой 1): анализирует 3 экрана выбранной сетки Элдера.
     */
    public static GridSetupDiagnosis classifyGridSetup(
            AiClient.ScreenSnapshot s1,
            AiClient.ScreenSnapshot s2,
            AiClient.ScreenSnapshot s3,
            String groupName,
            int activeEmaPeriod
    ) {
        int gridGroup = resolveGridGroup(groupName); // 1 = Позиционка, 2 = Среднесрок, 3 = Скальпинг

        if (isInvalidScreen(s1) || isInvalidScreen(s2) || isInvalidScreen(s3)) {
            return new GridSetupDiagnosis(
                    "WAIT",
                    "Ожидание ликвидности",
                    "NEUTRAL",
                    "Недостаточно свечей на одном из 3 экранов сетки",
                    "#ff9e22"
            );
        }

        EmaResult ema1 = getActiveEma(s1, activeEmaPeriod);
        EmaResult ema2 = getActiveEma(s2, activeEmaPeriod);

        double pos1 = s1.levels().positionInChannelPercent();
        double pos2 = s2.levels().positionInChannelPercent();
        double pos3 = s3.levels().positionInChannelPercent();

        String div1 = s1.mfi().divergenceType();
        String div2 = s2.mfi().divergenceType();

        // -------------------------------------------------------------------------
        // 1. LIQUIDITY_SWEEP (Ложный пробой / Stop-Hunt за High/Low 20 + возврат на Экране 3)
        // -------------------------------------------------------------------------
        boolean bullSweep = ("BULLISH".equals(div1) || "BULLISH".equals(div2))
                && (pos1 <= 20.0 || pos2 <= 20.0)
                && pos3 > 22.0 && pos3 < 65.0
                && s3.stoch().k() > s3.stoch().d();

        boolean bearSweep = ("BEARISH".equals(div1) || "BEARISH".equals(div2))
                && (pos1 >= 80.0 || pos2 >= 80.0)
                && pos3 < 78.0 && pos3 > 35.0
                && s3.stoch().k() < s3.stoch().d();

        if (bullSweep || bearSweep) {
            String dir = bullSweep ? "LONG" : "SHORT";
            String title = switch (gridGroup) {
                case 1 -> "Макро-ловушка (Spring / Upthrust) на 1W/1D";
                case 2 -> "Свинговый Fakeout / Stop-Hunt на 4H";
                default -> "Захват ликвидности за High/Low 20";
            };
            String reason = String.format("Прокол края (Э1:%.0f%%/Э2:%.0f%%) + дивер MFI + возврат Э3 (%.0f%%)", pos1, pos2, pos3);
            return new GridSetupDiagnosis("LIQUIDITY_SWEEP", title, dir, reason, bullSweep ? "#00ff96" : "#ff5858");
        }

        // -------------------------------------------------------------------------
        // 2. MEAN_REVERSION (Отбой от границ 20-свечного канала к EMA 50/200)
        // -------------------------------------------------------------------------
        boolean bullMr = (pos1 <= 15.0 || pos2 <= 15.0)
                && !ema2.isError() && ema2.distancePercent() < -0.8
                && ("BULLISH".equals(div1) || "BULLISH".equals(div2) || s2.stoch().k() <= 20.0);

        boolean bearMr = (pos1 >= 85.0 || pos2 >= 85.0)
                && !ema2.isError() && ema2.distancePercent() > 0.8
                && ("BEARISH".equals(div1) || "BEARISH".equals(div2) || s2.stoch().k() >= 80.0);

        if (bullMr || bearMr) {
            String dir = bullMr ? "LONG" : "SHORT";
            String title = switch (gridGroup) {
                case 1 -> "Институциональный Mean Reversion (1W/1D)";
                case 2 -> "Свинговый возврат к EMA " + activeEmaPeriod + " (4H/1H)";
                default -> "Отбой от High/Low 20 к EMA " + activeEmaPeriod;
            };
            String reason = String.format("Край канала (Э2:%.0f%%), откл. от EMA%d: %+.2f%%, Stoch Э2: %.0f",
                    pos2, activeEmaPeriod, ema2.distancePercent(), s2.stoch().k());
            return new GridSetupDiagnosis("MEAN_REVERSION", title, dir, reason, bullMr ? "#00ff96" : "#ff5858");
        }

        // -------------------------------------------------------------------------
        // 3. TREND_PULLBACK (Классические 3 экрана Элдера: откат к EMA по старшему тренду)
        // -------------------------------------------------------------------------
        if (!ema1.isError() && !ema2.isError()) {
            double ema2DistAbsPrice = Math.abs(s2.levels().currentPrice() - ema2.value());
            boolean nearEma2 = s2.atr() > 0 && ema2DistAbsPrice <= (1.2 * s2.atr());

            boolean bullTrend = "вверх".equals(ema1.trendDirection())
                    && ema1.distancePercent() > 0.2
                    && (s2.stoch().k() <= 25.0 || (nearEma2 && s2.stoch().k() <= 35.0))
                    && !"BEARISH".equals(div1);

            boolean bearTrend = "вниз".equals(ema1.trendDirection())
                    && ema1.distancePercent() < -0.2
                    && (s2.stoch().k() >= 75.0 || (nearEma2 && s2.stoch().k() >= 65.0))
                    && !"BULLISH".equals(div1);

            if (bullTrend || bearTrend) {
                String dir = bullTrend ? "LONG" : "SHORT";
                String title = switch (gridGroup) {
                    case 1 -> "Позиционный добор по тренду 1W";
                    case 2 -> "Классические 3 экрана Элдера вдоль 4H";
                    default -> "Откат по тренду 30M к EMA " + activeEmaPeriod;
                };
                String reason = String.format("Тренд Э1 EMA%d: %s (%+.2f%%) + откат Э2 (Stoch %.0f)",
                        activeEmaPeriod, ema1.trendDirection(), ema1.distancePercent(), s2.stoch().k());
                return new GridSetupDiagnosis("TREND_PULLBACK", title, dir, reason, bullTrend ? "#58a6ff" : "#ff7b72");
            }
        }

        // -------------------------------------------------------------------------
        // 4. RANGE_BREAKOUT (Пробой сжатого диапазона <= 2.5 ATR на Экране 1)
        // -------------------------------------------------------------------------
        double channelWidth1 = s1.levels().periodHigh() - s1.levels().periodLow();
        boolean isCompressed1 = s1.atr() > 0 && channelWidth1 > 0 && channelWidth1 <= (2.5 * s1.atr());

        if (isCompressed1) {
            boolean bullBreakout = (pos1 >= 80.0 || pos2 >= 82.0)
                    && !"BEARISH".equals(div1) && !"BEARISH".equals(div2)
                    && s2.stoch().k() > s2.stoch().d();

            boolean bearBreakout = (pos1 <= 20.0 || pos2 <= 18.0)
                    && !"BULLISH".equals(div1) && !"BULLISH".equals(div2)
                    && s2.stoch().k() < s2.stoch().d();

            if (bullBreakout || bearBreakout) {
                String dir = bullBreakout ? "LONG" : "SHORT";
                String title = switch (gridGroup) {
                    case 1 -> "Пробой многонедельного накопления 1W/1D";
                    case 2 -> "Пробой многодневной консолидации 4H";
                    default -> "Пробой сжатого канала (Скальпинг)";
                };
                double widthInAtr = channelWidth1 / s1.atr();
                String reason = String.format("Сжатие Э1: %.2f ATR, поджатие к границе (Э1:%.0f%% / Э2:%.0f%%)", widthInAtr, pos1, pos2);
                return new GridSetupDiagnosis("RANGE_BREAKOUT", title, dir, reason, "#d2a8ff");
            }
        }

        // -------------------------------------------------------------------------
// 5. WAIT (Середина канала без перекоса, сжатия или импульса)
// -------------------------------------------------------------------------
        String waitReason = String.format("Канал Э1: %.0f%% | Э2: %.0f%% | Stoch Э2: %.0f (нет крайнего условия)", pos1, pos2, s2.stoch().k());
        return new GridSetupDiagnosis("WAIT", "Вне рынка / Фильтр шума", "NEUTRAL", waitReason, "#8b949e");
    }
    private static int resolveGridGroup(String groupName) {
        if (groupName == null) return 3;
        if (groupName.contains("1 группа")) return 1;
        if (groupName.contains("2 группа")) return 2;
        return 3;
    }
    private static boolean isInvalidScreen(AiClient.ScreenSnapshot s) {
        return s == null || s.stoch() == null || s.levels() == null || s.mfi() == null
                || s.stoch().isError() || s.levels().isError() || s.mfi().isError();
    }
    private static EmaResult getActiveEma(AiClient.ScreenSnapshot s, int period) {
        if (period == 200 && s.ema200() != null && !s.ema200().isError()) {
            return s.ema200();
        }
        return s.ema50() != null ? s.ema50() : new EmaResult();
    }
}