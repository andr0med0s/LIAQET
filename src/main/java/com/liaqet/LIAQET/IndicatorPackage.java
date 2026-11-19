package com.liaqet.LIAQET;

public class IndicatorPackage {
    // Стохастик и MFI
    public StochasticResult tfWeek, tfDay, tf4h, tf1h, tf30m, tf15m, tf5m;
    public MfiResult tfWeekMfi, tfDayMfi, tf4hMfi, tf1hMfi, tf30mMfi, tf15mMfi, tf5mMfi;

    // Средний истинный диапазон ATR(14)
    public double tfWeekAtr, tfDayAtr, tf4hAtr, tf1hAtr, tf30mAtr, tf15mAtr, tf5mAtr;


    // EMA 50 и EMA 200
    public EmaResult tfWeekEma50, tfWeekEma200;
    public EmaResult tfDayEma50, tfDayEma200;
    public EmaResult tf4hEma50, tf4hEma200;
    public EmaResult tf1hEma50, tf1hEma200;
    public EmaResult tf30mEma50, tf30mEma200;
    public EmaResult tf15mEma50, tf15mEma200;
    public EmaResult tf5mEma50, tf5mEma200;


    // Уровни High/Low и текущая цена (за 20 свечей)
    public PriceLevelsResult tfWeekLevels, tfDayLevels, tf4hLevels, tf1hLevels, tf30mLevels, tf15mLevels, tf5mLevels;

    /**
     * Удобный геттер для получения нужной EMA в зависимости от настроек UI
     */
    public EmaResult getEmaForTimeframe(String tf, int period) {
        return switch (tf) {
            case "WEEK" -> (period == 50) ? tfWeekEma50 : tfWeekEma200;
            case "DAY" -> (period == 50) ? tfDayEma50 : tfDayEma200;
            case "4H" -> (period == 50) ? tf4hEma50 : tf4hEma200;
            case "1H" -> (period == 50) ? tf1hEma50 : tf1hEma200;
            case "30M" -> (period == 50) ? tf30mEma50 : tf30mEma200;
            case "15M" -> (period == 50) ? tf15mEma50 : tf15mEma200;
            case "5M" -> (period == 50) ? tf5mEma50 : tf5mEma200;
            default -> new EmaResult();
        };
    }
}
