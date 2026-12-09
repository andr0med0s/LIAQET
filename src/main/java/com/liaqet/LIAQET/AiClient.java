package com.liaqet.LIAQET;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Клиент интеграции ЛИАКЭТ с локальным сервером ИИ LM Studio и экспортом в Cherry Studio.
 */
public class AiClient {
    private final HttpClient httpClient;
    private final String apiUrl;

    public record ScreenSnapshot(
            String tfName,
            StochasticResult stoch,
            MfiResult mfi,
            EmaResult ema50,
            EmaResult ema200,
            PriceLevelsResult levels,
            double atr
    ) {}

    public AiClient(String apiUrl) {
        this.apiUrl = apiUrl;
        this.httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_2)
                .build();
    }

    /**
     * Формирует единый структурированный срез рынка (используется и для LM Studio, и для экспорта в Cherry Studio).
     */
    public static String buildMarketSnapshotText(
            String assetName,
            String groupName,
            String priorityDirection,
            ScreenSnapshot screen1,
            ScreenSnapshot screen2,
            ScreenSnapshot screen3
    ) {
        return buildMarketSnapshotText(assetName, groupName, priorityDirection, null, screen1, screen2, screen3);
    }

    /**
     * Формирует единый структурированный срез рынка с детектором режима (для Cherry Studio / LM Studio).
     */
    public static String buildMarketSnapshotText(
            String assetName,
            String groupName,
            String priorityDirection,
            SignalEngine.GridSetupDiagnosis diagnosis,
            ScreenSnapshot screen1,
            ScreenSnapshot screen2,
            ScreenSnapshot screen3
    ) {
        String detectorLine = (diagnosis != null)
                ? "Аппаратный детектор режима: " + diagnosis.toSnapshotTag() + "\n"
                : "";

        return String.format(
                "ИНСТРУМЕНТ: %s | СЕТКА: %s | ПРИОРИТЕТ: %s\n" +
                        "%s" +
                        "=== ЭКРАН 1 (Старший — %s) ===\n%s\n" +
                        "=== ЭКРАН 2 (Рабочий — %s) ===\n%s\n" +
                        "=== ЭКРАН 3 (Младший — %s) ===\n%s\n",
                assetName, groupName, priorityDirection,
                detectorLine,
                screen1.tfName(), formatScreenData(screen1),
                screen2.tfName(), formatScreenData(screen2),
                screen3.tfName(), formatScreenData(screen3)
        );
    }

    public String sendCopilotRequest(
            String targetModel,
            String assetName,
            String groupName,
            String priorityDirection,
            ScreenSnapshot screen1,
            ScreenSnapshot screen2,
            ScreenSnapshot screen3,
            String userQuestion
    ) {
        return sendCopilotRequest(targetModel, assetName, groupName, priorityDirection, 50, null, screen1, screen2, screen3, userQuestion);
    }

    public String sendCopilotRequest(
            String targetModel,
            String assetName,
            String groupName,
            String priorityDirection, // "AUTO", "LONG" или "SHORT"
            int activeEmaPeriod,      // 50 или 200
            ScreenSnapshot screen1,
            ScreenSnapshot screen2,
            ScreenSnapshot screen3,
            String userQuestion
    ) {
        return sendCopilotRequest(targetModel, assetName, groupName, priorityDirection, activeEmaPeriod, null, screen1, screen2, screen3, userQuestion);
    }

    public String sendCopilotRequest(
            String targetModel,
            String assetName,
            String groupName,
            String priorityDirection, // "AUTO", "LONG" или "SHORT"
            int activeEmaPeriod,      // 50 или 200
            SignalEngine.GridSetupDiagnosis diagnosis,
            ScreenSnapshot screen1,
            ScreenSnapshot screen2,
            ScreenSnapshot screen3,
            String userQuestion
    ) {
        try {
            String directionDirective = switch (priorityDirection) {
                case "LONG" ->
                        "ПРИОРИТЕТ ТРЕЙДЕРА: СТРОГО LONG (ПОКУПКА по Mean Reversion / тренду).\n" +
                                "- ТРИГГЕР ВХОДА LONG: ищи в НИЖНЕЙ зоне канала (отбой от Low, выход Stochastic вверх из зоны <20 или бычья дивергенция MFI), а НЕ после того, как цена уже улетела к High.\n" +
                                "- СТОП-ЛОСС: СТРОГО НИЖЕ локального минимума (Low - 0.5..1.0 ATR).\n" +
                                "- ЦЕЛЬ: возврат вверх к EMA50/200 или верхней границе канала (High). Точка входа и цель обязаны отличаться!\n";
                case "SHORT" ->
                        "ПРИОРИТЕТ ТРЕЙДЕРА: СТРОГО SHORT (ПРОДАЖА по Mean Reversion / откату).\n" +
                                "- ТРИГГЕР ВХОДА SHORT: ищи в ВЕРХНЕЙ зоне канала (отбой от High, разворот Stochastic вниз из зоны >80, медвежья дивергенция MFI или пробой локальной поддержки сверху вниз), а НЕ после того, как цена уже упала до дна (Low).\n" +
                                "- СТОП-ЛОСС: СТРОГО ВЫШЕ локального максимума (High + 0.5..1.0 ATR).\n" +
                                "- ЦЕЛЬ: возврат вниз к EMA50/200 или нижней границе канала (Low). Точка входа и цель обязаны отличаться!\n";
                default ->
                        "ПРИОРИТЕТ ТРЕЙДЕРА: АВТО (НЕЙТРАЛЬНО). Выбери ОДНО логичное направление (LONG, SHORT или ОЖИДАНИЕ) и строй план строго под него.\n" +
                                "- Логика Mean Reversion: в SHORT входим из верхней зоны канала (у High) с целью к EMA" + activeEmaPeriod + "/Low и стопом выше High + ATR; в LONG входим из нижней зоны (у Low) с целью к EMA" + activeEmaPeriod + "/High и стопом ниже Low - ATR. Никогда не ставь вход и цель на один и тот же уровень.\n";
            };

            String emaDirective = "ОПОРНАЯ СКОЛЬЗЯЩАЯ ТРЕЙДЕРА: EMA" + activeEmaPeriod + " (используй её как главный ориентир тренда и цель возврата к среднему).\n";
            String detectorDirective = (diagnosis != null)
                    ? "АППАРАТНЫЙ ДЕТЕКТОР СЕТКИ (Слой 1): " + diagnosis.toSnapshotTag() + ". Опирайся на этот рыночный режим при оценке входа.\n"
                    : "";

            String systemPrompt =
                    "Ты — AI Copilot терминала ЛИАКЭТ. Твоя задача — дать сжатый экспертный разбор по системе 'Три экрана Элдера + 12 стратегий'.\n" +
                            directionDirective +
                            emaDirective +
                            detectorDirective +
                            "Жесткие правила:\n" +
                            "1. НЕ переписывай входные таблицы и списки цифр из запроса — переходи сразу к аналитическим выводам.\n" +
                            "2. Пиши чистым текстом БЕЗ символов Markdown (никаких ###, **, *). Используй заглавные буквы для заголовков и дефисы для списков.\n" +
                            "3. Зоны осцилляторов: Stochastic или MFI > 80 — ПЕРЕКУПЛЕННОСТЬ, < 20 — ПЕРЕПРОДАННОСТЬ, 20..80 — нейтральная зона.\n" +
                            "4. Трейдер использует EMA " + activeEmaPeriod + " как опорную скользящую среднюю — именно её рассматривай в первую очередь.\n" +
                            "Формат ответа (строго 3 коротких блока):\n" +
                            "1. ДИАГНОЗ РЫНКА (перегрев/перепроданность и позиция у уровней High/Low)\n" +
                            "2. КОНФЛИКТЫ И ПОДТВЕРЖДЕНИЯ (согласованность 3 экранов и риски против выбранного направления)\n" +
                            "3. РЕЗЮМЕ И ПЛАН СДЕЛКИ (условие входа у нужного края канала, точный стоп по ATR и цель к EMA " + activeEmaPeriod + ")";

            String marketContext = buildMarketSnapshotText(assetName, groupName, priorityDirection, diagnosis, screen1, screen2, screen3);
            String finalUserMessage = marketContext + "\n[ЗАПРОС ТРЕЙДЕРА]: " + userQuestion;

            JSONObject requestBody = new JSONObject();
            requestBody.put("model", targetModel);
            requestBody.put("temperature", 0.1);

            JSONArray messages = new JSONArray();
            messages.put(new JSONObject().put("role", "system").put("content", systemPrompt));
            messages.put(new JSONObject().put("role", "user").put("content", finalUserMessage));
            requestBody.put("messages", messages);

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(apiUrl))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(requestBody.toString()))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

            if (response.statusCode() == 200) {
                JSONObject jsonResponse = new JSONObject(response.body());
                JSONArray choices = jsonResponse.getJSONArray("choices");
                String rawContent = choices.getJSONObject(0).getJSONObject("message").getString("content").trim();
                return rawContent.replace("**", "").replace("### ", "").replace("## ", "");
            } else {
                return "[Ошибка ИИ] Сервер LM Studio вернул код: " + response.statusCode();
            }

        } catch (Exception e) {
            return "[Ошибка Сети ИИ] Не удалось связаться с LM Studio: " + e.getMessage();
        }
    }

    private static String formatScreenData(ScreenSnapshot s) {
        if (s.stoch().isError() || s.levels().isError()) {
            return "Нет данных / низкая ликвидность на таймфрейме.";
        }
        double atrPercent = (s.levels().currentPrice() > 0) ? (s.atr() / s.levels().currentPrice()) * 100.0 : 0.0;

        String divDetails = s.mfi().divergenceType();
        if (!"NONE".equals(divDetails) && s.mfi().barsBetween() > 0) {
            double mfiDiff = s.mfi().currPivotMfi() - s.mfi().prevPivotMfi();
            divDetails = String.format(
                    "%s [Пивоты MFI: %.0f -> %.0f (%+.0f п.) | Цена пивотов: %.2f -> %.2f | Разрыв: %d баров]",
                    s.mfi().divergenceType(),
                    s.mfi().prevPivotMfi(), s.mfi().currPivotMfi(), mfiDiff,
                    s.mfi().prevPivotPrice(), s.mfi().currPivotPrice(),
                    s.mfi().barsBetween()
            );
        }

        return String.format(
                "- Цена: %.2f | Канал 20 свечей: [Low: %.2f .. High: %.2f] (Позиция: %.0f%%) | ATR(14): %.2f (%.2f%%)\n" +
                        "- EMA50: %.2f (откл: %+.2f%%, тренд: %s) | EMA200: %.2f (откл: %+.2f%%)\n" +
                        "- Stochastic (5,3,3): %%K=%.1f / %%D=%.1f\n" +
                        "- MFI v2: %.0f | Дивергенция: %s",
                s.levels().currentPrice(), s.levels().periodLow(), s.levels().periodHigh(), s.levels().positionInChannelPercent(),
                s.atr(), atrPercent,
                s.ema50().value(), s.ema50().distancePercent(), s.ema50().trendDirection(),
                s.ema200().value(), s.ema200().distancePercent(),
                s.stoch().k(), s.stoch().d(),
                s.mfi().value(), divDetails
        );
    }

    public List<String> fetchAvailableModels() {
        List<String> models = new ArrayList<>();
        try {
            String modelsUrl = apiUrl.replace("/chat/completions", "/models");
            HttpRequest request = HttpRequest.newBuilder().uri(URI.create(modelsUrl)).GET().build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

            if (response.statusCode() == 200) {
                JSONObject jsonResponse = new JSONObject(response.body());
                if (jsonResponse.has("data")) {
                    JSONArray dataArray = jsonResponse.getJSONArray("data");
                    for (int i = 0; i < dataArray.length(); i++) {
                        models.add(dataArray.getJSONObject(i).getString("id"));
                    }
                }
            }
        } catch (Exception e) {
            System.err.println("[ИИ Шлюз] Ошибка при опросе моделей LM Studio: " + e.getMessage());
        }
        return models;
    }
}
