package com.liaqet.LIAQET;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * Автономный сервис пуш-уведомлений LIAQET через ntfy.sh.
 */
public class NtfyNotifier {

    private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    public static void sendSignalAlert(String ticker, String signalSummary, boolean isBullish) {
        String topic = ConfigLoader.getNtfyTopic();
        if (topic == null || topic.isEmpty()) {
            return;
        }

        Thread pushThread = new Thread(() -> {
            try {
                String title = isBullish
                        ? "LIAQET BUY: " + ticker
                        : "LIAQET SELL: " + ticker;
                String tag = isBullish ? "chart_with_upwards_trend" : "chart_with_downwards_trend";

                HttpRequest request = HttpRequest.newBuilder()
                        .uri(URI.create("https://ntfy.sh/" + topic))
                        .timeout(Duration.ofSeconds(10))
                        .header("Title", title)
                        .header("Priority", "high")
                        .header("Tags", tag)
                        .header("Content-Type", "text/plain; charset=utf-8")
                        .POST(HttpRequest.BodyPublishers.ofString(signalSummary, StandardCharsets.UTF_8))
                        .build();

                HttpResponse<String> response = HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() == 200) {
                    System.out.println("[ntfy] Пуш-уведомление доставлено: " + title);
                } else {
                    System.err.println("[ntfy] Ошибка сервера: " + response.statusCode());
                }
            } catch (Exception e) {
                System.err.println("[ntfy] Сбой отправки пуша: " + e.getMessage());
            }
        });
        pushThread.setDaemon(true);
        pushThread.start();
    }
}
