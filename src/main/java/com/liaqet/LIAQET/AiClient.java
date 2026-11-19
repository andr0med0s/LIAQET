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
 * Клиент интеграции ЛИАКЭТ с локальным сервером ИИ LM Studio в режиме AI Copilot (Три экрана Элдера + ATR + Приоритет).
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
     * Отправляет полный срез по Трем экранам Элдера с учетом приоритетного направления (AUTO / LONG / SHORT).
     */
    public String sendCopilotRequest(
            String targetModel,
            String assetName,
            String groupName,
            String priorityDirection, // "AUTO", "LONG" или "SHORT"
            ScreenSnapshot screen1,
            ScreenSnapshot screen2,
            ScreenSnapshot screen3,
            String userQuestion
    ) {
        try {
            String directionDirective = switch (priorityDirection) {
                case "LONG" ->
                        "ПРИОРИТЕТ ТРЕЙДЕРА: СТРОГО LONG (ПОКУПКА). Анализируй рынок исключительно с точки зрения поиска точки входа в LONG.\n" +
                                "- В блоке 'РЕЗЮМЕ И ПЛАН СДЕЛКИ' распиши ТОЛЬКО план покупки: триггер входа вверх, стоп-лосс СТРОГО НИЖЕ локального минимума (Low - 0.5..1.0 ATR) и цель наверху (EMA50/200 или High канала).\n" +
                                "- Не предлагай шорт, но в конфликтах честно предупреди, если тренд или перекупленность играют против покупки.\n";
                case "SHORT" ->
                        "ПРИОРИТЕТ ТРЕЙДЕРА: СТРОГО SHORT (ПРОДАЖА). Анализируй рынок исключительно с точки зрения поиска точки входа в SHORT.\n" +
                                "- В блоке 'РЕЗЮМЕ И ПЛАН СДЕЛКИ' распиши ТОЛЬКО план продажи: триггер входа вниз, стоп-лосс СТРОГО ВЫШЕ локального максимума (High + 0.5..1.0 ATR) и цель внизу (EMA50/200 или Low канала).\n" +
                                "- Не предлагай лонг, но в конфликтах честно предупреди, если сильный аптренд или перепроданность играют против продажи.\n";
                default ->
                        "ПРИОРИТЕТ ТРЕЙДЕРА: АВТО (НЕЙТРАЛЬНО). Сам выбери ОДНО наиболее логичное направление (LONG, SHORT или ОЖИДАНИЕ ВНЕ РЫНКА) и строй весь план строго под него, не смешивая сценарии.\n" +
                                "- Правило стопов: для SHORT стоп ТОЛЬКО ВЫШЕ High + 0.5..1.0 ATR; для LONG стоп ТОЛЬКО НИЖЕ Low - 0.5..1.0 ATR.\n";
            };

            String systemPrompt =
                    "Ты — AI Copilot терминала ЛИАКЭТ. Твоя задача — дать сжатый экспертный разбор по системе 'Три экрана Элдера + Mean Reversion'.\n" +
                            directionDirective +
                            "Жесткие правила:\n" +
                            "1. НЕ переписывай входные таблицы и списки цифр из запроса — переходи сразу к аналитическим выводам.\n" +
                            "2. Пиши чистым текстом БЕЗ символов Markdown (никаких ###, **, *). Используй заглавные буквы для заголовков и дефисы для списков.\n" +
                            "3. Зоны осцилляторов: Stochastic или MFI > 80 — ПЕРЕКУПЛЕННОСТЬ, < 20 — ПЕРЕПРОДАННОСТЬ, 20..80 — нейтральная зона.\n" +
                            "Формат ответа (строго 3 коротких блока):\n" +
                            "1. ДИАГНОЗ РЫНКА (перегрев/перепроданность и позиция у уровней High/Low)\n" +
                            "2. КОНФЛИКТЫ И ПОДТВЕРЖДЕНИЯ (согласованность 3 экранов и риски против выбранного направления)\n" +
                            "3. РЕЗЮМЕ И ПЛАН СДЕЛКИ (условие входа, точный стоп по ATR и цель к EMA)";

            String marketContext = String.format(
                    "ИНСТРУМЕНТ: %s | СЕТКА: %s | РЕЖИМ: %s\n\n" +
                            "=== ЭКРАН 1 (Старший — %s) ===\n%s\n" +
                            "=== ЭКРАН 2 (Рабочий — %s) ===\n%s\n" +
                            "=== ЭКРАН 3 (Младший — %s) ===\n%s\n",
                    assetName, groupName, priorityDirection,
                    screen1.tfName(), formatScreenData(screen1),
                    screen2.tfName(), formatScreenData(screen2),
                    screen3.tfName(), formatScreenData(screen3)
            );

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

    private String formatScreenData(ScreenSnapshot s) {
        if (s.stoch().isError() || s.levels().isError()) {
            return "Нет данных / низкая ликвидность на таймфрейме.";
        }
        double atrPercent = (s.levels().currentPrice() > 0) ? (s.atr() / s.levels().currentPrice()) * 100.0 : 0.0;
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
                s.mfi().value(), s.mfi().divergenceType()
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
