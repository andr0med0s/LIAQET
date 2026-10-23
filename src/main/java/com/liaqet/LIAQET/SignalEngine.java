package com.liaqet.LIAQET;

/**
 * Квантовое аналитическое ядро сигналов LIAQET.
 * Изолирует торговую логику Mean Reversion от графического интерфейса UI.
 */
public class SignalEngine {

    // Вспомогательный рекорд для хранения параметров отображения сигнала
    public record StrategySignal(String text, String textColor, String backgroundColor) {}

    /**
     * Генерирует торговый вердикт по стратегии возврата к средней.
     */
    public static StrategySignal generateSignal(StochasticResult stoch, EmaResult ema, MfiResult mfi) {
        // УМНЫЙ ПЕРЕХВАТ: Если по фьючерсу брокер вернул ошибку ликвидности
        if (stoch.isError() || ema.isError() || mfi.isError()) {
            return new StrategySignal("Нет ликвидности", "#ff9e22", "#261f11");
        }

        String text = "Поиск паттерна";
        String textColor = "#8b949e";
        String backgroundColor = "#161b22";

        // Квантовые фильтры Mean Reversion (твоя кастомная логика с TradingView)
        if (mfi.divergenceType().equals("BULLISH") && ema.distancePercent() < -0.8) {
            text = "★ СИЛЬНЫЙ BUY";
            textColor = "#00ff96";
            backgroundColor = "#11261a";
        } else if (mfi.divergenceType().equals("BEARISH") && ema.distancePercent() > 0.8) {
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
}
