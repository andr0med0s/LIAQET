package com.liaqet.LIAQET;

/**
 * Модель торгового инструмента для хранения в Избранном и работы контуров анализа.
 */
public record InstrumentItem(String name, String ticker, String uid, String type, String basicAsset) {
    // Конструктор обратной совместимости
    public InstrumentItem(String name, String ticker, String uid, String type) {
        this(name, ticker, uid, type, "");
    }

    @Override
    public String toString() {
        return String.format("%s (%s) | %s", name, ticker, type);
    }
}
