package com.liaqet.LIAQET;

import java.time.Instant;
import java.util.List;

/**
 * Модель строки скринера сигналов Т-Инвестиций с маппингом акции на список доступных фьючерсов
 * и техническим фильтром Stochastic(5,3,3) + 20-дневного канала на 1D.
 */
public record SignalPairRow(
        String signalId,
        String strategyName,
        String shareUid,
        String shareTicker,
        String shareName,
        String direction,
        int probability,
        double targetPrice,
        double stopLoss,
        String createDateStr,
        String futureTicker,
        String futureName,
        String futureUid,
        String futureBasicAsset,
        Instant futureExpiration,
        List<InstrumentItem> availableFutures,
        double stochK1D,
        double stochD1D,
        double channelPos1D,
        double currentPrice1D
) {
    /**
     * Преобразует строку скринера в стандартный InstrumentItem для мгновенного запуска
     * в основном окне анализа LIAQET.
     */
    public InstrumentItem toFutureInstrumentItem() {
        return new InstrumentItem(futureName, futureTicker, futureUid, "future", futureBasicAsset);
    }

    /**
     * Преобразует базовую акцию из строки скринера в InstrumentItem для запуска на споте.
     */
    public InstrumentItem toShareInstrumentItem() {
        return new InstrumentItem(shareName, shareTicker, shareUid, "share", "");
    }
}
