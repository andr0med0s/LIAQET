package com.liaqet.LIAQET;

public record MfiResult(
        double value,
        String divergenceType,
        double prevPivotMfi,
        double currPivotMfi,
        double prevPivotPrice,
        double currPivotPrice,
        int barsBetween,
        boolean isError
) {
    // Конструктор для ошибок
    public MfiResult() {
        this(50.0, "NONE", 0.0, 0.0, 0.0, 0.0, 0, true);
    }

    // Базовый конструктор (когда дивергенции нет)
    public MfiResult(double value, String divergenceType) {
        this(value, divergenceType, 0.0, 0.0, 0.0, 0.0, 0, false);
    }

    // Расширенный конструктор с координатами пивотов дивергенции для AI Copilot и Анары
    public MfiResult(double value, String divergenceType, double prevPivotMfi, double currPivotMfi, double prevPivotPrice, double currPivotPrice, int barsBetween) {
        this(value, divergenceType, prevPivotMfi, currPivotMfi, prevPivotPrice, currPivotPrice, barsBetween, false);
    }
}
