package com.liaqet.LIAQET;

import javafx.concurrent.Worker;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.scene.web.WebEngine;
import javafx.scene.web.WebView;
import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URL;
import java.util.List;
import java.util.function.Consumer;

/**
 * Компонент отображения свечного графика TradingView Lightweight Charts v5 на базе WebView.
 * Поддерживает автоматический fallback с CDN на локальный скрипт в resources/js/.
 */
public class ChartViewPane extends VBox {

    private final WebView webView;
    private final WebEngine webEngine;
    private final ToggleButton tfBtn1 = new ToggleButton("30M");
    private final ToggleButton tfBtn2 = new ToggleButton("15M");
    private final ToggleButton tfBtn3 = new ToggleButton("5M");
    private final Label chartTitleLabel = new Label("ГРАФИК: Ожидание данных...");

    private boolean pageLoaded = false;
    private String pendingJsCall = null;
    private String selectedTfKey = "5M";
    private String lastRenderedTicker = "";
    private String lastRenderedTf = "";

    public ChartViewPane(Consumer<String> onTimeframeSelected) {
        setSpacing(6);
        setPadding(new Insets(4, 0, 0, 0));
        VBox.setVgrow(this, Priority.ALWAYS);

        chartTitleLabel.setStyle("-fx-text-fill: #58a6ff; -fx-font-size: 12px; -fx-font-weight: bold;");

        ToggleGroup tfGroup = new ToggleGroup();
        String baseBtnStyle = "-fx-background-color: #21262d; -fx-text-fill: #8b949e; -fx-border-color: #30363d; -fx-border-radius: 4; -fx-background-radius: 4; -fx-font-size: 11px; -fx-font-weight: bold; -fx-cursor: hand; -fx-padding: 2 10 2 10;";
        String activeBtnStyle = "-fx-background-color: #162436; -fx-text-fill: #00ff96; -fx-border-color: #00ff96; -fx-border-radius: 4; -fx-background-radius: 4; -fx-font-size: 11px; -fx-font-weight: bold; -fx-cursor: hand; -fx-padding: 2 10 2 10;";

        for (ToggleButton btn : List.of(tfBtn1, tfBtn2, tfBtn3)) {
            btn.setToggleGroup(tfGroup);
            btn.setStyle(baseBtnStyle);
            btn.selectedProperty().addListener((obs, was, isNow) -> {
                btn.setStyle(isNow ? activeBtnStyle : baseBtnStyle);
                if (isNow && btn.getUserData() != null) {
                    selectedTfKey = btn.getUserData().toString();
                    onTimeframeSelected.accept(selectedTfKey);
                }
            });
        }

        HBox headerBar = new HBox(8, chartTitleLabel, tfBtn1, tfBtn2, tfBtn3);
        headerBar.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(chartTitleLabel, Priority.ALWAYS);

        webView = new WebView();
        webView.setContextMenuEnabled(false);
        webView.setMinHeight(340);
        VBox.setVgrow(webView, Priority.ALWAYS);

        webEngine = webView.getEngine();
        webEngine.getLoadWorker().stateProperty().addListener((obs, oldState, newState) -> {
            if (newState == Worker.State.SUCCEEDED) {
                pageLoaded = true;
                if (pendingJsCall != null) {
                    webEngine.executeScript(pendingJsCall);
                    pendingJsCall = null;
                }
            }
        });

        webEngine.loadContent(buildHtmlTemplate());
        getChildren().addAll(headerBar, webView);
    }

    /**
     * Обновляет кнопки таймфреймов при смене группы Элдера (1, 2 или 3 группа).
     */
    public void syncGroupButtons(String groupName) {
        if (groupName == null) {
            groupName = "3 группа";
        }
        if (groupName.contains("1 группа")) {
            setBtnMeta(tfBtn1, "1W", "WEEK");
            setBtnMeta(tfBtn2, "1D", "DAY");
            setBtnMeta(tfBtn3, "4H", "4H");
            tfBtn2.setSelected(true);
            selectedTfKey = "DAY";
        } else if (groupName.contains("2 группа")) {
            setBtnMeta(tfBtn1, "4H", "4H");
            setBtnMeta(tfBtn2, "1H", "1H");
            setBtnMeta(tfBtn3, "30M", "30M");
            tfBtn2.setSelected(true);
            selectedTfKey = "1H";
        } else {
            setBtnMeta(tfBtn1, "30M", "30M");
            setBtnMeta(tfBtn2, "15M", "15M");
            setBtnMeta(tfBtn3, "5M", "5M");
            tfBtn2.setSelected(true);
            selectedTfKey = "15M";
        }
    }

    private void setBtnMeta(ToggleButton btn, String label, String tfKey) {
        btn.setText(label);
        btn.setUserData(tfKey);
    }

    public String getSelectedTfKey() {
        return selectedTfKey;
    }

    /**
     * Передаёт свечи, EMA и уровни High/Low в Lightweight Charts v5.
     */
    public void renderChart(String ticker, String tfKey, List<Candle> candles, int emaPeriod, PriceLevelsResult levels) {
        chartTitleLabel.setText(String.format("ГРАФИК: %s [%s] | EMA %d + Канал 20", ticker, tfKey, emaPeriod));

        if (candles == null || candles.isEmpty()) {
            String clearCmd = "if (window.updateLiaqetChart) { window.updateLiaqetChart([], [], [], 0, 0, " + emaPeriod + ", false); }";
            if (pageLoaded) {
                webEngine.executeScript(clearCmd);
            } else {
                pendingJsCall = clearCmd;
            }
            return;
        }

        // Берём последние 160 свечей для высокой скорости отрисовки и чистого масштаба
        int startIdx = Math.max(0, candles.size() - 160);
        double[] fullEma = IndicatorsEngine.calculateEmaSeries(candles, emaPeriod);

        JSONArray candlesJson = new JSONArray();
        JSONArray emaJson = new JSONArray();

        for (int i = startIdx; i < candles.size(); i++) {
            Candle c = candles.get(i);
            long unixSec = c.time().getEpochSecond();

            JSONObject cObj = new JSONObject();
            cObj.put("time", unixSec);
            cObj.put("open", c.open());
            cObj.put("high", c.high());
            cObj.put("low", c.low());
            cObj.put("close", c.close());
            candlesJson.put(cObj);

            if (fullEma.length > i && !Double.isNaN(fullEma[i])) {
                JSONObject eObj = new JSONObject();
                eObj.put("time", unixSec);
                eObj.put("value", fullEma[i]);
                emaJson.put(eObj);
            }
        }

        boolean resetScale = !ticker.equals(lastRenderedTicker) || !tfKey.equals(lastRenderedTf);
        lastRenderedTicker = ticker;
        lastRenderedTf = tfKey;

        long firstVisibleTime = candles.get(startIdx).time().getEpochSecond();
        List<IndicatorsEngine.MfiMarker> allMarkers = IndicatorsEngine.calculateMfiDivergenceHistory(candles, 14);
        JSONArray markersJson = new JSONArray();

        for (IndicatorsEngine.MfiMarker m : allMarkers) {
            if (m.timeEpochSec() < firstVisibleTime) continue;

            JSONObject mObj = new JSONObject();
            mObj.put("time", m.timeEpochSec());
            mObj.put("position", m.isBullish() ? "belowBar" : "aboveBar");
            mObj.put("shape", m.isBullish() ? "arrowUp" : "arrowDown");
            mObj.put("size", m.isConfirmed() ? 2 : 1);

            String color = m.isBullish()
                    ? (m.isConfirmed() ? "#00ff96" : "rgba(0, 255, 150, 0.42)")
                    : (m.isConfirmed() ? "#ff5858" : "rgba(255, 88, 88, 0.42)");
            mObj.put("color", color);
            mObj.put("text", String.format("MFI %.0f", m.mfiValue()));
            markersJson.put(mObj);
        }

        double highLevel = (levels != null && !levels.isError()) ? levels.periodHigh() : 0.0;
        double lowLevel = (levels != null && !levels.isError()) ? levels.periodLow() : 0.0;

        String jsCommand = String.format(
                "if (window.updateLiaqetChart) { window.updateLiaqetChart(%s, %s, %s, %s, %s, %d, %b); }",
                candlesJson.toString(),
                emaJson.toString(),
                markersJson.toString(),
                Double.toString(highLevel),
                Double.toString(lowLevel),
                emaPeriod,
                resetScale
        );

        if (pageLoaded) {
            webEngine.executeScript(jsCommand);
        } else {
            pendingJsCall = jsCommand;
        }
    }

    private String buildHtmlTemplate() {
        String inlineJs = "";
        try (java.io.InputStream is = getClass().getResourceAsStream("/js/lightweight-charts.standalone.production.js")) {
            if (is != null) {
                inlineJs = new String(is.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            }
        } catch (Exception e) {
            System.err.println("[ChartViewPane] Не удалось прочитать локальный JS: " + e.getMessage());
        }

        String cdnFallbackTag = inlineJs.isEmpty()
                ? "<script src=\"https://unpkg.com/lightweight-charts@4.1.1/dist/lightweight-charts.standalone.production.js\"></script>"
                : "";

        return """
            <!DOCTYPE html>
            <html lang="ru">
            <head>
                <meta charset="UTF-8">
                <style>
                    html, body {
                        margin: 0; padding: 0; width: 100%%; height: 100%%;
                        background-color: #0d1117; overflow: hidden;
                    }
                    #chart-container {
                        width: 100%%; height: 100%%; min-height: 320px;
                        border: 1px solid #30363d; border-radius: 6px; box-sizing: border-box;
                    }
                    #fallback-msg {
                        color: #ff9e22; font-family: 'Segoe UI', sans-serif; font-size: 13px;
                        padding: 20px; display: none;
                    }
                </style>
                %s
                <script>%s</script>
            </head>
            <body>
                <div id="chart-container"></div>
                <div id="fallback-msg">Ошибка инициализации графика. Проверьте файл src/main/resources/js/lightweight-charts.standalone.production.js</div>

                <script>
                    var chart = null;
                    var candleSeries = null;
                    var emaSeries = null;
                    var highPriceLine = null;
                    var lowPriceLine = null;
                    var bufferedArgs = null;

                    function showError(msg) {
                        document.getElementById('chart-container').style.display = 'none';
                        var el = document.getElementById('fallback-msg');
                        el.textContent = msg;
                        el.style.display = 'block';
                    }

                    function initChartEngine() {
                        if (typeof LightweightCharts === 'undefined') {
                            showError('Библиотека LightweightCharts не найдена (проверьте размер файла lightweight-charts.standalone.production.js в resources/js/).');
                            return;
                        }

                        try {
                            var container = document.getElementById('chart-container');
                            var w = container.clientWidth || 620;
                            var h = container.clientHeight || 360;

                            chart = LightweightCharts.createChart(container, {
                                width: w,
                                height: h,
                                layout: {
                                    background: { type: 'solid', color: '#0d1117' },
                                    textColor: '#8b949e',
                                    fontFamily: "'Segoe UI', sans-serif"
                                },
                                grid: {
                                    vertLines: { color: '#161b22' },
                                    horzLines: { color: '#161b22' }
                                },
                                crosshair: { mode: 0 },
                                rightPriceScale: { borderColor: '#30363d' },
                                timeScale: {
                                    borderColor: '#30363d',
                                    timeVisible: true,
                                    secondsVisible: false
                                }
                            });

                            // Поддержка и v4 (addCandlestickSeries), и v5 (addSeries)
                            if (typeof chart.addCandlestickSeries === 'function') {
                                candleSeries = chart.addCandlestickSeries({
                                    upColor: '#00ff96',
                                    downColor: '#ff5858',
                                    borderVisible: false,
                                    wickUpColor: '#00ff96',
                                    wickDownColor: '#ff5858'
                                });
                                emaSeries = chart.addLineSeries({
                                    color: '#58a6ff',
                                    lineWidth: 2,
                                    priceLineVisible: false
                                });
                            } else {
                                candleSeries = chart.addSeries(LightweightCharts.CandlestickSeries, {
                                    upColor: '#00ff96',
                                    downColor: '#ff5858',
                                    borderVisible: false,
                                    wickUpColor: '#00ff96',
                                    wickDownColor: '#ff5858'
                                });
                                emaSeries = chart.addSeries(LightweightCharts.LineSeries, {
                                    color: '#58a6ff',
                                    lineWidth: 2,
                                    priceLineVisible: false
                                });
                            }

                            var resizeTimer = null;
                            window.addEventListener('resize', function() {
                                clearTimeout(resizeTimer);
                                resizeTimer = setTimeout(function() {
                                    if (chart && container.clientWidth > 0 && container.clientHeight > 0) {
                                        chart.applyOptions({
                                            width: container.clientWidth,
                                            height: container.clientHeight
                                        });
                                    }
                                }, 120);
                            });

                            if (bufferedArgs) {
                                window.updateLiaqetChart.apply(null, bufferedArgs);
                                bufferedArgs = null;
                            }
                        } catch (e) {
                            showError('Ошибка JS при создании графика: ' + e.message);
                        }
                    }

                    window.updateLiaqetChart = function(candles, emaData, markersData, highLvl, lowLvl, emaPeriod, resetScale) {
                        if (!chart || !candleSeries) {
                            bufferedArgs = [candles, emaData, markersData, highLvl, lowLvl, emaPeriod, resetScale];
                            return;
                        }

                        var lastPrice = (candles && candles.length > 0) ? candles[candles.length - 1].close : 100;
                        var prec = lastPrice < 10 ? 4 : (lastPrice < 100 ? 3 : 2);
                        var minMove = Math.pow(10, -prec);

                        candleSeries.applyOptions({
                            priceFormat: { type: 'price', precision: prec, minMove: minMove }
                        });
                        emaSeries.applyOptions({
                            color: emaPeriod === 200 ? '#ff9e9e' : '#58a6ff',
                            priceFormat: { type: 'price', precision: prec, minMove: minMove }
                        });

                        candleSeries.setData(candles);
                        emaSeries.setData(emaData);
                        if (typeof candleSeries.setMarkers === 'function') {
                            candleSeries.setMarkers(markersData || []);
                        }

                        if (highPriceLine) { candleSeries.removePriceLine(highPriceLine); highPriceLine = null; }
                        if (lowPriceLine) { candleSeries.removePriceLine(lowPriceLine); lowPriceLine = null; }

                        if (highLvl > 0) {
                            highPriceLine = candleSeries.createPriceLine({
                                price: highLvl,
                                color: '#ff6e6e',
                                lineWidth: 1,
                                lineStyle: 2,
                                axisLabelVisible: true,
                                title: 'High 20'
                            });
                        }
                        if (lowLvl > 0) {
                            lowPriceLine = candleSeries.createPriceLine({
                                price: lowLvl,
                                color: '#00ff96',
                                lineWidth: 1,
                                lineStyle: 2,
                                axisLabelVisible: true,
                                title: 'Low 20'
                            });
                        }

                        if (resetScale) {
                            chart.priceScale('right').applyOptions({ autoScale: true });
                            chart.timeScale().fitContent();
                        }
                    };

                    window.addEventListener('DOMContentLoaded', initChartEngine);
                </script>
            </body>
            </html>
            """.formatted(cdnFallbackTag, inlineJs);
    }
}