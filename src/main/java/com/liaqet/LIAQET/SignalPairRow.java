package com.liaqet.LIAQET;

import java.time.Instant;

/**
 * Модель строки скринера сигналов Т-Инвестиций с маппингом акции на ближайший фьючерс
 * и техническим фильтром Stochastic(5,3,3) + 20-дневного канала на 1D.
 */
public record SignalPairRow(
        String signalId,
        String strategyName,
        String shareTicker,
        String shareName,
        String direction,        // "BUY" или "SELL"
        int probability,         // Вероятность от стратегии Т-Банка (%)
        double targetPrice,      // Целевая цена по акции
        double stopLoss,         // Стоп по акции
        String createDateStr,    // Дата создания сигнала
        String futureTicker,     // Тикер ближайшего фьючерса (например, SRZ6)
        String futureName,       // Название фьючерса
        String futureUid,        // UID фьючерса для открытия в LIAQET
        String futureBasicAsset, // Базовый актив фьючерса для склейки (например, SR)
        Instant futureExpiration,// Дата экспирации фьючерса
        double stochK1D,         // Stochastic %K на 1D фьючерса
        double stochD1D,         // Stochastic %D на 1D фьючерса
        double channelPos1D,     // Позиция в 20-дневном канале (0..100%)
        double currentPrice1D    // Текущая цена фьючерса
) {
    /**
     * Преобразует строку скринера в стандартный InstrumentItem для мгновенного запуска
     * в основном окне анализа LIAQET.
     */
    public InstrumentItem toFutureInstrumentItem() {
        return new InstrumentItem(futureName, futureTicker, futureUid, "future", futureBasicAsset);
    }
}
