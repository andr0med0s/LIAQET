package com.liaqet.LIAQET;

/**
 * Модель торгового инструмента для хранения в Избранном, поиска и подбора по бюджету.
 */
public record InstrumentItem(String name, String ticker, String uid, String type, String basicAsset, String extraInfo) {
    // Конструктор обратной совместимости (4 аргумента)
    public InstrumentItem(String name, String ticker, String uid, String type) {
        this(name, ticker, uid, type, "", "");
    }

    // Конструктор обратной совместимости (5 аргументов)
    public InstrumentItem(String name, String ticker, String uid, String type, String basicAsset) {
        this(name, ticker, uid, type, basicAsset, "");
    }

    @Override
    public String toString() {
        if (extraInfo != null && !extraInfo.isBlank()) {
            return String.format("%s (%s) | %s", name, ticker, extraInfo);
        }
        return String.format("%s (%s) | %s", name, ticker, type);
    }
}
