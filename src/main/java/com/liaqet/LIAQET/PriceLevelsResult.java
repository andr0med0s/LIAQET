package com.liaqet.LIAQET;

public record PriceLevelsResult(double currentPrice, double periodHigh, double periodLow, double positionInChannelPercent, boolean isError) {
    // Конструктор для ошибок/отсутствия данных
    public PriceLevelsResult() {
        this(0.0, 0.0, 0.0, 50.0, true);
    }

    // Конструктор для успешного расчета
    public PriceLevelsResult(double currentPrice, double periodHigh, double periodLow, double positionInChannelPercent) {
        this(currentPrice, periodHigh, periodLow, positionInChannelPercent, false);
    }
}
