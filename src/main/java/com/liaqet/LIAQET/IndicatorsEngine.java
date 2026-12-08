package com.liaqet.LIAQET;

import java.util.List;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;

public class IndicatorsEngine {

    /**
     * Точный расчет Экспоненциальной скользящей средней (EMA) с детекцией флэта
     * и адаптацией периода для короткой истории склеенных фьючерсов.
     */
    public static EmaResult calculateEma(List<Candle> candles, int period) {
        if (candles == null || candles.size() < 10) {
            return new EmaResult();
        }
        int size = candles.size();

        // Для длинной EMA 200 требуем минимум 100 свечей, чтобы не искажать макро-тренд
        if (period >= 200 && size < 100) {
            return new EmaResult();
        }

        // Для EMA 50 на молодой склейке фьючерсов (например, 32 недели) адаптируем период под доступную историю (минимум 10 свечей)
        int effectivePeriod = Math.min(period, size);

        double[] emaValues = new double[size];
        double sum = 0;
        for (int i = 0; i < effectivePeriod; i++) {
            sum += candles.get(i).close();
        }
        emaValues[effectivePeriod - 1] = sum / effectivePeriod;

        double multiplier = 2.0 / (effectivePeriod + 1);
        for (int i = effectivePeriod; i < size; i++) {
            emaValues[i] = (candles.get(i).close() - emaValues[i - 1]) * multiplier + emaValues[i - 1];
        }

        double currentEma = emaValues[size - 1];
        double prevEma = (size >= 2 && size > effectivePeriod) ? emaValues[size - 2] : currentEma;
        double currentClose = candles.get(size - 1).close();

        double delta = currentEma - prevEma;
        double threshold = currentEma * 0.0001;

        String trendDirection = "флэт";
        if (delta > threshold) trendDirection = "вверх";
        else if (delta < -threshold) trendDirection = "вниз";

        double distancePercent = ((currentClose - currentEma) / currentEma) * 100.0;

        return new EmaResult(currentEma, distancePercent, trendDirection);
    }

    /**
     * Возвращает массив значений EMA по всем свечам (для отрисовки линии на графике).
     */
    public static double[] calculateEmaSeries(List<Candle> candles, int period) {
        if (candles == null || candles.size() < 10) return new double[0];
        int size = candles.size();
        if (period >= 200 && size < 100) return new double[0];

        int effectivePeriod = Math.min(period, size);
        double[] emaValues = new double[size];
        double sum = 0;
        for (int i = 0; i < effectivePeriod; i++) {
            sum += candles.get(i).close();
            emaValues[i] = Double.NaN;
        }
        emaValues[effectivePeriod - 1] = sum / effectivePeriod;

        double multiplier = 2.0 / (effectivePeriod + 1);
        for (int i = effectivePeriod; i < size; i++) {
            emaValues[i] = (candles.get(i).close() - emaValues[i - 1]) * multiplier + emaValues[i - 1];
        }
        return emaValues;
    }

    /**
     * Полный расчет осциллятора Стохастик (5, 3, 3) со сглаживанием линий %K и %D
     */
    public static StochasticResult calculateStochastic533(List<Candle> candles) {
        int size = candles.size();
        if (candles == null || size < 9) { // Минимум 9 свечей для построения сглаживания (5 + 2 + 2)
            return new StochasticResult();
        }

        double[] fastK = new double[size];
        for (int i = 4; i < size; i++) {
            double maxH = candles.get(i).high();
            double minL = candles.get(i).low();
            for (int j = i - 4; j <= i; j++) {
                if (candles.get(j).high() > maxH) maxH = candles.get(j).high();
                if (candles.get(j).low() < minL) minL = candles.get(j).low();
            }
            fastK[i] = (maxH - minL == 0) ? 50.0 : ((candles.get(i).close() - minL) / (maxH - minL)) * 100.0;
        }

        double[] smoothK = new double[size];
        for (int i = 6; i < size; i++) {
            smoothK[i] = (fastK[i] + fastK[i - 1] + fastK[i - 2]) / 3.0;
        }

        for (int i = 8; i < size; i++) {
            double d = (smoothK[i] + smoothK[i - 1] + smoothK[i - 2]) / 3.0;
            if (i == size - 1) {
                return new StochasticResult(smoothK[i], d);
            }
        }
        return new StochasticResult();
    }

    /**
     * Настоящий TradingView MFI Divergence v2 движок с фрактальным поиском пиков (плечо 5 свечей)
     * и выгрузкой координат пивотов для оценки силы дивергенции.
     */
    public static MfiResult calculateMfiDivergenceV2(List<Candle> candles, int mfiPeriod) {
        if (candles == null || candles.size() < mfiPeriod + 6) {
            return new MfiResult();
        }
        int size = candles.size();

        double[] typicalPrices = new double[size];
        double[] moneyFlow = new double[size];
        double[] mfi = new double[size];

        // Шаг 1: Расчет типичной цены и объема денежного потока
        for (int i = 0; i < size; i++) {
            typicalPrices[i] = (candles.get(i).high() + candles.get(i).low() + candles.get(i).close()) / 3.0;
            moneyFlow[i] = typicalPrices[i] * candles.get(i).volume();
        }

        // Шаг 2: Расчет стандартного осциллятора MFI
        for (int i = mfiPeriod; i < size; i++) {
            double posFlow = 0, negFlow = 0;
            for (int j = i - mfiPeriod + 1; j <= i; j++) {
                if (typicalPrices[j] > typicalPrices[j - 1]) posFlow += moneyFlow[j];
                else if (typicalPrices[j] < typicalPrices[j - 1]) negFlow += moneyFlow[j];
            }
            mfi[i] = (negFlow == 0) ? 100.0 : 100.0 - (100.0 / (1.0 + (posFlow / negFlow)));
        }

        // Шаг 3: Математический поиск Pivot Points (Фракталов) плечом в 5 свечей
        String divType = "NONE";
        double prevMfi = 0.0, currMfi = 0.0, prevPrice = 0.0, currPrice = 0.0;
        int barsBetween = 0;

        int current = size - 1;
        int leftLeft = 5;

        // Ищем последний подтвержденный Pivot High цены
        int currentPivotHighIdx = -1;
        for (int i = current - leftLeft; i > mfiPeriod + leftLeft; i--) {
            boolean isPivot = true;
            for (int j = 1; j <= leftLeft; j++) {
                if (candles.get(i).high() < candles.get(i - j).high() || candles.get(i).high() < candles.get(i + j).high()) {
                    isPivot = false;
                    break;
                }
            }
            if (isPivot) { currentPivotHighIdx = i; break; }
        }

        // Ищем предыдущий Pivot High для сравнения вершин
        int prevPivotHighIdx = -1;
        if (currentPivotHighIdx != -1) {
            for (int i = currentPivotHighIdx - leftLeft - 1; i > mfiPeriod + leftLeft; i--) {
                boolean isPivot = true;
                for (int j = 1; j <= leftLeft; j++) {
                    if (candles.get(i).high() < candles.get(i - j).high() || candles.get(i).high() < candles.get(i + j).high()) {
                        isPivot = false;
                        break;
                    }
                }
                if (isPivot) { prevPivotHighIdx = i; break; }
            }
        }

        // Детекция Медвежьей Дивергенции (с окном поиска пика MFI [pivotIdx - 2 ... pivotIdx + 1])
        if (currentPivotHighIdx != -1 && prevPivotHighIdx != -1) {
            double currPeakMfi = findLocalMfiExtreme(mfi, currentPivotHighIdx, mfiPeriod, size, true);
            double prevPeakMfi = findLocalMfiExtreme(mfi, prevPivotHighIdx, mfiPeriod, size, true);

            if (candles.get(currentPivotHighIdx).high() > candles.get(prevPivotHighIdx).high() &&
                    currPeakMfi < prevPeakMfi) {
                if (current - currentPivotHighIdx <= 8) {
                    divType = "BEARISH";
                    prevMfi = prevPeakMfi;
                    currMfi = currPeakMfi;
                    prevPrice = candles.get(prevPivotHighIdx).high();
                    currPrice = candles.get(currentPivotHighIdx).high();
                    barsBetween = currentPivotHighIdx - prevPivotHighIdx;
                }
            }
        }

        // Ищем последний подтвержденный Pivot Low цены
        int currentPivotLowIdx = -1;
        for (int i = current - leftLeft; i > mfiPeriod + leftLeft; i--) {
            boolean isPivot = true;
            for (int j = 1; j <= leftLeft; j++) {
                if (candles.get(i).low() > candles.get(i - j).low() || candles.get(i).low() > candles.get(i + j).low()) {
                    isPivot = false;
                    break;
                }
            }
            if (isPivot) { currentPivotLowIdx = i; break; }
        }

        // Ищем предыдущий Pivot Low для сравнения низин
        int prevPivotLowIdx = -1;
        if (currentPivotLowIdx != -1) {
            for (int i = currentPivotLowIdx - leftLeft - 1; i > mfiPeriod + leftLeft; i--) {
                boolean isPivot = true;
                for (int j = 1; j <= leftLeft; j++) {
                    if (candles.get(i).low() > candles.get(i - j).low() || candles.get(i).low() > candles.get(i + j).low()) {
                        isPivot = false;
                        break;
                    }
                }
                if (isPivot) { prevPivotLowIdx = i; break; }
            }
        }

        // Детекция Бычьей Дивергенции (с окном поиска дна MFI [pivotIdx - 2 ... pivotIdx + 1])
        if (currentPivotLowIdx != -1 && prevPivotLowIdx != -1 && divType.equals("NONE")) {
            double currTroughMfi = findLocalMfiExtreme(mfi, currentPivotLowIdx, mfiPeriod, size, false);
            double prevTroughMfi = findLocalMfiExtreme(mfi, prevPivotLowIdx, mfiPeriod, size, false);

            if (candles.get(currentPivotLowIdx).low() < candles.get(prevPivotLowIdx).low() &&
                    currTroughMfi > prevTroughMfi) {
                if (current - currentPivotLowIdx <= 8) {
                    divType = "BULLISH";
                    prevMfi = prevTroughMfi;
                    currMfi = currTroughMfi;
                    prevPrice = candles.get(prevPivotLowIdx).low();
                    currPrice = candles.get(currentPivotLowIdx).low();
                    barsBetween = currentPivotLowIdx - prevPivotLowIdx;
                }
            }
        }

        return new MfiResult(mfi[current], divType, prevMfi, currMfi, prevPrice, currPrice, barsBetween);
    }

    /**
     * Ищет экстремум MFI в окне вокруг pivotIdx: для пика — максимум, для дна — минимум.
     * Окно: [pivotIdx - 2 ... pivotIdx + 1], с защитой от выхода за границы массива.
     */
    private static double findLocalMfiExtreme(double[] mfi, int pivotIdx, int minIdx, int size, boolean findMax) {
        int from = Math.max(minIdx, pivotIdx - 2);
        int to = Math.min(size - 1, pivotIdx + 1);
        double extreme = mfi[pivotIdx];
        for (int k = from; k <= to; k++) {
            if (findMax) {
                if (mfi[k] > extreme) extreme = mfi[k];
            } else {
                if (mfi[k] < extreme) extreme = mfi[k];
            }
        }
        return extreme;
    }

    public record MfiMarker(
            long timeEpochSec,
            boolean isBullish,
            boolean isConfirmed,
            double mfiValue
    ) {}

    /**
     * Возвращает массив сглаженного %K Stochastic(5,3,3) по всем свечам для проверки исторических пивотов.
     */
    public static double[] calculateStochasticKSeries(List<Candle> candles) {
        if (candles == null) return new double[0];
        int size = candles.size();
        double[] smoothK = new double[size];
        Arrays.fill(smoothK, Double.NaN);
        if (size < 9) return smoothK;

        double[] fastK = new double[size];
        for (int i = 4; i < size; i++) {
            double maxH = candles.get(i).high();
            double minL = candles.get(i).low();
            for (int j = i - 4; j <= i; j++) {
                if (candles.get(j).high() > maxH) maxH = candles.get(j).high();
                if (candles.get(j).low() < minL) minL = candles.get(j).low();
            }
            fastK[i] = (maxH - minL == 0) ? 50.0 : ((candles.get(i).close() - minL) / (maxH - minL)) * 100.0;
        }

        for (int i = 6; i < size; i++) {
            smoothK[i] = (fastK[i] + fastK[i - 1] + fastK[i - 2]) / 3.0;
        }
        return smoothK;
    }

    /**
     * Рассчитывает список всех исторических дивергенций MFI v2 по переданному ряду свечей
     * для отрисовки маркеров на графике Lightweight Charts.
     */
    public static List<MfiMarker> calculateMfiDivergenceHistory(List<Candle> candles, int mfiPeriod) {
        List<MfiMarker> markers = new ArrayList<>();
        if (candles == null || candles.size() < mfiPeriod + 12) {
            return markers;
        }

        int size = candles.size();
        int leftRight = 5;
        double[] typicalPrices = new double[size];
        double[] moneyFlow = new double[size];
        double[] mfi = new double[size];

        for (int i = 0; i < size; i++) {
            typicalPrices[i] = (candles.get(i).high() + candles.get(i).low() + candles.get(i).close()) / 3.0;
            moneyFlow[i] = typicalPrices[i] * candles.get(i).volume();
        }

        for (int i = mfiPeriod; i < size; i++) {
            double posFlow = 0, negFlow = 0;
            for (int j = i - mfiPeriod + 1; j <= i; j++) {
                if (typicalPrices[j] > typicalPrices[j - 1]) posFlow += moneyFlow[j];
                else if (typicalPrices[j] < typicalPrices[j - 1]) negFlow += moneyFlow[j];
            }
            mfi[i] = (negFlow == 0) ? 100.0 : 100.0 - (100.0 / (1.0 + (posFlow / negFlow)));
        }

        double[] stochK = calculateStochasticKSeries(candles);

        int prevHighIdx = -1;
        int prevLowIdx = -1;

        for (int i = mfiPeriod + leftRight; i <= size - 1 - leftRight; i++) {
            // Проверка на Pivot High
            boolean isHigh = true;
            for (int j = 1; j <= leftRight; j++) {
                if (candles.get(i).high() < candles.get(i - j).high() || candles.get(i).high() < candles.get(i + j).high()) {
                    isHigh = false;
                    break;
                }
            }
            if (isHigh) {
                if (prevHighIdx != -1) {
                    double currPeakMfi = findLocalMfiExtreme(mfi, i, mfiPeriod, size, true);
                    double prevPeakMfi = findLocalMfiExtreme(mfi, prevHighIdx, mfiPeriod, size, true);
                    if (candles.get(i).high() > candles.get(prevHighIdx).high() && currPeakMfi < prevPeakMfi) {
                        boolean confirmed = hasStochConfirmation(stochK, i, true);
                        markers.add(new MfiMarker(candles.get(i).time().getEpochSecond(), false, confirmed, currPeakMfi));
                    }
                }
                prevHighIdx = i;
            }

            // Проверка на Pivot Low
            boolean isLow = true;
            for (int j = 1; j <= leftRight; j++) {
                if (candles.get(i).low() > candles.get(i - j).low() || candles.get(i).low() > candles.get(i + j).low()) {
                    isLow = false;
                    break;
                }
            }
            if (isLow) {
                if (prevLowIdx != -1) {
                    double currTroughMfi = findLocalMfiExtreme(mfi, i, mfiPeriod, size, false);
                    double prevTroughMfi = findLocalMfiExtreme(mfi, prevLowIdx, mfiPeriod, size, false);
                    if (candles.get(i).low() < candles.get(prevLowIdx).low() && currTroughMfi > prevTroughMfi) {
                        boolean confirmed = hasStochConfirmation(stochK, i, false);
                        markers.add(new MfiMarker(candles.get(i).time().getEpochSecond(), true, confirmed, currTroughMfi));
                    }
                }
                prevLowIdx = i;
            }
        }

        markers.sort(Comparator.comparingLong(MfiMarker::timeEpochSec));
        return markers;
    }

    private static boolean hasStochConfirmation(double[] stochK, int pivotIdx, boolean checkOverbought) {
        if (stochK.length == 0) return false;
        int from = Math.max(0, pivotIdx - 1);
        int to = Math.min(stochK.length - 1, pivotIdx + 3);
        for (int k = from; k <= to; k++) {
            double val = stochK[k];
            if (Double.isNaN(val)) continue;
            if (checkOverbought && val >= 75.0) return true;
            if (!checkOverbought && val <= 25.0) return true;
        }
        return false;
    }

    /**
     * Квантовый агрегатор: собирает список дневных свечей в недельные.
     * Решает проблему отсутствия поддержки недельных интервалов в T-Invest API.
     */
    public static List<Candle> aggregateDaysToWeeks(List<Candle> dayCandles) {
        List<Candle> weekCandles = new java.util.ArrayList<>();
        if (dayCandles == null || dayCandles.isEmpty()) return weekCandles;

        java.time.ZoneId mskZone = java.time.ZoneId.of("Europe/Moscow");
        java.time.temporal.WeekFields isoWeek = java.time.temporal.WeekFields.ISO;

        List<Candle> currentWeekGroup = new java.util.ArrayList<>();
        int currentWeekKey = -1;

        for (Candle day : dayCandles) {
            java.time.ZonedDateTime zdt = day.time().atZone(mskZone);
            int week = zdt.get(isoWeek.weekOfWeekBasedYear());
            int weekYear = zdt.get(isoWeek.weekBasedYear());
            int weekKey = weekYear * 100 + week;

            if (currentWeekKey != -1 && weekKey != currentWeekKey) {
                weekCandles.add(combineCandlesToOne(currentWeekGroup));
                currentWeekGroup.clear();
            }

            currentWeekKey = weekKey;
            currentWeekGroup.add(day);
        }

        if (!currentWeekGroup.isEmpty()) {
            weekCandles.add(combineCandlesToOne(currentWeekGroup));
        }

        return weekCandles;
    }

    private static Candle combineCandlesToOne(List<Candle> group) {
        double open = group.get(0).open();
        double close = group.get(group.size() - 1).close();
        double high = group.stream().mapToDouble(Candle::high).max().orElse(open);
        double low = group.stream().mapToDouble(Candle::low).min().orElse(open);
        long volume = group.stream().mapToLong(Candle::volume).sum();
        java.time.Instant time = group.get(0).time(); // Время начала недели

        return new Candle(time, open, high, low, close, volume);
    }

    /**
     * Расчет локальных уровней High/Low за последние N свечей и позиции цены в диапазоне.
     */
    public static PriceLevelsResult calculatePriceLevels(List<Candle> candles, int lookback) {
        if (candles == null || candles.isEmpty()) {
            return new PriceLevelsResult();
        }

        int size = candles.size();
        int startIdx = Math.max(0, size - lookback);
        double currentClose = candles.get(size - 1).close();

        double maxHigh = Double.MIN_VALUE;
        double minLow = Double.MAX_VALUE;

        for (int i = startIdx; i < size; i++) {
            if (candles.get(i).high() > maxHigh) maxHigh = candles.get(i).high();
            if (candles.get(i).low() < minLow) minLow = candles.get(i).low();
        }

        double range = maxHigh - minLow;
        double posPercent = (range == 0) ? 50.0 : ((currentClose - minLow) / range) * 100.0;

        return new PriceLevelsResult(currentClose, maxHigh, minLow, posPercent);
    }

    /**
     * Расчет среднего истинного диапазона ATR(period) в абсолютных единицах.
     */
    public static double calculateAtr(List<Candle> candles, int period) {
        if (candles == null || candles.size() <= period) {
            return 0.0;
        }
        int size = candles.size();
        double sumTr = 0.0;
        for (int i = size - period; i < size; i++) {
            double high = candles.get(i).high();
            double low = candles.get(i).low();
            double prevClose = candles.get(i - 1).close();
            double tr = Math.max(high - low, Math.max(Math.abs(high - prevClose), Math.abs(low - prevClose)));
            sumTr += tr;
        }
        return sumTr / period;
    }

}
