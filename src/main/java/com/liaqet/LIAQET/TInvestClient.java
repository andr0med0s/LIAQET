package com.liaqet.LIAQET;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Сетевой клиент для интеграции ЛИАКЭТ с T-Invest API.
 * Настроен на эталонный боевой REST-путь с обработкой отечественных SSL-сертификатов.
 */
public class TInvestClient {
    private final HttpClient httpClient;
    private final String token;

    // Чистый базовый адрес боевого API Т-Банка
    private static final String BASE_URL = "https://invest-public-api.tbank.ru/rest";

    public TInvestClient(String token) {
        this.token = token;

        try {
            javax.net.ssl.SSLContext sslContext = javax.net.ssl.SSLContext.getInstance("TLS");
            sslContext.init(null, new javax.net.ssl.TrustManager[]{
                    new javax.net.ssl.X509TrustManager() {
                        public java.security.cert.X509Certificate[] getAcceptedIssuers() {
                            return null;
                        }

                        public void checkClientTrusted(java.security.cert.X509Certificate[] certs, String authType) {
                        }

                        public void checkServerTrusted(java.security.cert.X509Certificate[] certs, String authType) {
                        }
                    }
            }, new java.security.SecureRandom());

            this.httpClient = HttpClient.newBuilder()
                    .version(HttpClient.Version.HTTP_2)
                    .sslContext(sslContext)
                    .followRedirects(HttpClient.Redirect.ALWAYS)
                    .build();

        } catch (Exception e) {
            throw new RuntimeException("[Сетевой шлюз] Не удалось настроить SSL: " + e.getMessage());
        }
    }

    /**
     * Запрашивает исторические свечи по FIGI или UID инструмента.
     * Универсальный адаптер: автоматически определяет тип идентификатора для Т-Банка.
     */
    public List<Candle> fetchCandles(String figiOrUid, String interval, Instant from, Instant to) {
        List<Candle> candles = new ArrayList<>();
        try {
            JSONObject requestBody = new JSONObject();

            // КВАНТОВЫЙ ХАК: Если строка содержит дефисы (длина 36 символов), значит это UID.
            // Для UID сервер Т-Банка требует строго поле "instrumentId"!
            // Если дефисов нет (например, BBG004731354), это FIGI — пишем в поле "figi".
            if (figiOrUid != null && figiOrUid.contains("-") && figiOrUid.length() == 36) {
                requestBody.put("instrumentId", figiOrUid);
            } else {
                requestBody.put("figi", figiOrUid);
            }

            requestBody.put("from", from.toString());
            requestBody.put("to", to.toString());
            requestBody.put("interval", interval);

            String fullUrl = BASE_URL + "/tinkoff.public.invest.api.contract.v1.MarketDataService/GetCandles";

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(fullUrl))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + token)
                    .POST(HttpRequest.BodyPublishers.ofString(requestBody.toString()))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

            if (response.statusCode() == 200) {
                JSONObject jsonResponse = new JSONObject(response.body());
                if (jsonResponse.has("candles")) {
                    JSONArray candlesArray = jsonResponse.getJSONArray("candles");
                    for (int i = 0; i < candlesArray.length(); i++) {
                        JSONObject c = candlesArray.getJSONObject(i);

                        double open = parseQuotation(c.getJSONObject("open"));
                        double high = parseQuotation(c.getJSONObject("high"));
                        double low = parseQuotation(c.getJSONObject("low"));
                        double close = parseQuotation(c.getJSONObject("close"));
                        long volume = c.getLong("volume");
                        Instant time = Instant.parse(c.getString("time"));

                        candles.add(new Candle(time, open, high, low, close, volume));
                    }
                }
            } else {
                System.err.println("[Сетевой шлюз свечей] Ошибка API Т-Банка: " + response.statusCode() + " -> " + response.body());
            }
        } catch (Exception e) {
            System.err.println("[Сетевой шлюз свечей] Критический сбой при запросе свечей: " + e.getMessage());
        }
        return candles;
    }


    /**
     * Выполняет gRPC-совместимый REST-поиск инструментов на Московской Бирже.
     * Реализует двухпроходную селекцию: сначала акции TQBR, затем актуальные фьючерсы SPBFUT.
     */
    public List<InstrumentItem> searchInstruments(String query) {
        List<InstrumentItem> results = new ArrayList<>();
        if (query == null || query.trim().isEmpty()) return results;

        try {
            // Формируем тело запроса по спецификации T-Invest API v2
            JSONObject requestBody = new JSONObject();
            requestBody.put("query", query.trim());
            requestBody.put("instrumentKind", "INSTRUMENT_KIND_UNSPECIFIED"); // Поиск по всем типам

            String fullUrl = BASE_URL + "/tinkoff.public.invest.api.contract.v1.InstrumentsService/FindInstrument";

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(fullUrl))
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .header("Authorization", "Bearer " + token)
                    .POST(HttpRequest.BodyPublishers.ofString(requestBody.toString()))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

            if (response.statusCode() == 200) {
                JSONObject jsonResponse = new JSONObject(response.body());
                if (!jsonResponse.has("instruments")) return results;

                JSONArray instrumentsArray = jsonResponse.getJSONArray("instruments");
                int addedCount = 0;

                // Пасс 1: Акции основного режима торгов (TQBR)
                for (int i = 0; i < instrumentsArray.length(); i++) {
                    if (addedCount >= 15) break; // Увеличим общий лимит выдачи, чтобы влезли все инструменты
                    JSONObject asset = instrumentsArray.getJSONObject(i);
                    String classCode = asset.optString("classCode", "").toUpperCase().trim();
                    String ticker = asset.optString("ticker", "").toUpperCase().trim();

                    // Исключаем служебные индексы (базовые активы)
                    if (ticker.startsWith("F") && ticker.length() > 5) {
                        continue;
                    }

                    if (classCode.equals("TQBR")) {
                        results.add(parseInstrumentFromJson(asset));
                        addedCount++;
                    }
                }

                // Пасс 2: ВСЕ ЖИВЫЕ, АКТИВНЫЕ И ТОРГУЕМЫЕ ФЬЮЧЕРСЫ
                java.time.Instant currentTime = java.time.Instant.now();

                for (int i = 0; i < instrumentsArray.length(); i++) {
                    if (addedCount >= 15) break;
                    JSONObject asset = instrumentsArray.getJSONObject(i);
                    String classCode = asset.optString("classCode", "").toUpperCase().trim();

                    if (classCode.equals("SPBFUT")) {
                        // 1. Проверяем флаг доступности торгов через API
                        boolean isTradeAvailable = asset.optBoolean("apiTradeAvailableFlag", false);

                        // 2. Проверяем дату экспирации (если она есть в ответе)
                        boolean isExpired = false;
                        if (asset.has("expirationDate")) {
                            try {
                                java.time.Instant expTime = java.time.Instant.parse(asset.getString("expirationDate"));
                                if (expTime.isBefore(currentTime)) {
                                    isExpired = true; // Контракт уже в прошлом, пропускаем
                                }
                            } catch (Exception e) {
                                // Если формат даты нестандартный, пропускаем ошибку
                            }
                        }

                        // Пропускаем мертвые или архивные инструменты
                        if (isExpired || !isTradeAvailable) {
                            continue;
                        }

                        // Дополнительный санитарный фильтр по тикеру от старых хвостов
                        String ticker = asset.optString("ticker", "").toUpperCase().trim();
                        if (ticker.endsWith("2") || ticker.endsWith("3") || ticker.endsWith("4") || ticker.endsWith("5") ||
                                ticker.contains(".22") || ticker.contains(".23") || ticker.contains(".24") || ticker.contains(".25")) {
                            continue;
                        }

                        // Инструмент полностью живой — добавляем в результаты поиска!
                        results.add(parseInstrumentFromJson(asset));
                        addedCount++;
                    }
                }
            }
            else {
                System.err.println("[Сетевой шлюз Поиска] Ошибка брокера: " + response.statusCode());
            }
        } catch (Exception e) {
            System.err.println("[Сетевой шлюз Поиска] Критический сбой сети: " + e.getMessage());
        }
        return results;
    }

    private InstrumentItem parseInstrumentFromJson(JSONObject asset) {
        String rawKind = asset.optString("instrumentKind", "UNKNOWN");
        String cleanType = rawKind.replace("INSTRUMENT_TYPE_", "")
                .replace("INSTRUMENT_KIND_", "")
                .toLowerCase().trim();

        String correctId = asset.optString("uid", "—");
        String basicAsset = asset.optString("basicAsset", "").trim();

        return new InstrumentItem(
                asset.optString("name", "Без названия"),
                asset.optString("ticker", "—"),
                correctId,
                cleanType,
                basicAsset
        );
    }


    private double parseQuotation(JSONObject quotation) {
        if (quotation == null) return 0.0;
        long units = quotation.optLong("units", 0);
        int nano = quotation.optInt("nano", 0);
        return units + (double) nano / 1_000_000_000.0;
    }

    /**
     * Загружает и склеивает многолетнюю историю дневных свечей по всем контрактам базового актива.
     * Использует локальный дисковый кэш (cache/stitched_<ASSET>.json) и докачивает только свежие данные.
     */
    public List<Candle> fetchStitchedFutureDayCandles(String basicAsset, Instant from, Instant to) {
        if (basicAsset == null || basicAsset.isEmpty()) return new ArrayList<>();
        String cleanAsset = basicAsset.trim().toUpperCase();

        // 1. Загружаем сохранённый архив с диска
        List<Candle> stitchedDaily = loadStitchedCache(cleanAsset);
        Instant fetchStart = from;

        if (stitchedDaily.size() > 10) {
            // Отрезаем последние 4 дня, чтобы безопасно пересчитать актуальный хвост текущего контракта
            Instant cutoff = to.minus(4, java.time.temporal.ChronoUnit.DAYS);
            stitchedDaily.removeIf(c -> !c.time().isBefore(cutoff));

            if (!stitchedDaily.isEmpty()) {
                fetchStart = stitchedDaily.get(stitchedDaily.size() - 1).time();
                System.out.println("[Кэш склейки] Загружено из cache/stitched_" + cleanAsset + ".json: " + stitchedDaily.size() + " свечей. Докачиваем хвост с " + fetchStart);
            }
        }

        // Если хвост уже актуален (меньше 4 часов с последней свечи) — возвращаем кэш без лишних запросов
        if (!stitchedDaily.isEmpty() && fetchStart.isAfter(to.minus(4, java.time.temporal.ChronoUnit.HOURS))) {
            return stitchedDaily;
        }

        int initialSize = stitchedDaily.size();

        try {
            JSONObject reqBody = new JSONObject();
            reqBody.put("instrumentStatus", "INSTRUMENT_STATUS_ALL");

            String futuresUrl = BASE_URL + "/tinkoff.public.invest.api.contract.v1.InstrumentsService/Futures";
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(futuresUrl))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + token)
                    .POST(HttpRequest.BodyPublishers.ofString(reqBody.toString()))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                System.err.println("[Склейка фьючерсов] Ошибка получения списка контрактов: " + response.statusCode());
                return stitchedDaily;
            }

            JSONObject json = new JSONObject(response.body());
            if (!json.has("instruments")) return stitchedDaily;

            JSONArray arr = json.getJSONArray("instruments");
            record FutureMeta(String uid, String ticker, Instant expiration) {}
            List<FutureMeta> chain = new ArrayList<>();

            for (int i = 0; i < arr.length(); i++) {
                JSONObject f = arr.getJSONObject(i);
                String ticker = f.optString("ticker", "").toUpperCase().trim();
                String expStr = f.optString("expirationDate", "");
                String asset = f.optString("basicAsset", "").toUpperCase().trim();

                boolean matchesAsset = asset.equals(cleanAsset) || ticker.startsWith(cleanAsset);

                if (matchesAsset && !expStr.isEmpty() && !ticker.endsWith("F")) {
                    Instant exp = Instant.parse(expStr);
                    if (exp.isAfter(fetchStart)) {
                        chain.add(new FutureMeta(f.getString("uid"), ticker, exp));
                    }
                }
            }

            chain.sort(Comparator.comparing(FutureMeta::expiration));
            System.out.println("[Склейка фьючерсов] Активных контрактов для дозагрузки (" + cleanAsset + "): " + chain.size());

            Instant windowStart = fetchStart;

            for (FutureMeta meta : chain) {
                Instant windowEnd = meta.expiration().isBefore(to) ? meta.expiration() : to;
                if (!windowStart.isBefore(windowEnd)) continue;

                List<Candle> chunk = fetchCandles(meta.uid(), "CANDLE_INTERVAL_DAY", windowStart, windowEnd);

                if (!chunk.isEmpty()) {
                    if (!stitchedDaily.isEmpty()) {
                        Instant lastTime = stitchedDaily.get(stitchedDaily.size() - 1).time();
                        chunk.removeIf(c -> !c.time().isAfter(lastTime));
                    }

                    // Back-adjustment на стыке архива и новой порции свечей
                    if (!chunk.isEmpty() && !stitchedDaily.isEmpty()) {
                        double prevClose = stitchedDaily.get(stitchedDaily.size() - 1).close();
                        double nextOpen = chunk.get(0).open();
                        double delta = nextOpen - prevClose;

                        if (Math.abs(delta) > 1e-9) {
                            for (int j = 0; j < stitchedDaily.size(); j++) {
                                Candle old = stitchedDaily.get(j);
                                stitchedDaily.set(j, new Candle(
                                        old.time(),
                                        old.open() + delta,
                                        old.high() + delta,
                                        old.low() + delta,
                                        old.close() + delta,
                                        old.volume()
                                ));
                            }
                        }
                    }

                    stitchedDaily.addAll(chunk);
                    windowStart = windowEnd;
                }

                Thread.sleep(60);
            }

            // Сохраняем обновлённый кэш на диск, если добавились новые свечи
            if (stitchedDaily.size() > initialSize) {
                saveStitchedCache(cleanAsset, stitchedDaily);
            }

        } catch (Exception e) {
            System.err.println("[Склейка фьючерсов] Сбой: " + e.getMessage());
        }

        return stitchedDaily;
    }

    private List<Candle> loadStitchedCache(String basicAsset) {
        List<Candle> list = new ArrayList<>();
        try {
            java.nio.file.Path path = java.nio.file.Paths.get("cache", "stitched_" + basicAsset + ".json");
            if (!java.nio.file.Files.exists(path)) return list;

            String raw = java.nio.file.Files.readString(path, java.nio.charset.StandardCharsets.UTF_8);
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                list.add(new Candle(
                        Instant.parse(o.getString("t")),
                        o.getDouble("o"),
                        o.getDouble("h"),
                        o.getDouble("l"),
                        o.getDouble("c"),
                        o.getLong("v")
                ));
            }
        } catch (Exception e) {
            System.err.println("[Кэш склейки] Не удалось прочитать кэш для " + basicAsset + ": " + e.getMessage());
        }
        return list;
    }

    private void saveStitchedCache(String basicAsset, List<Candle> candles) {
        try {
            java.nio.file.Path dir = java.nio.file.Paths.get("cache");
            if (!java.nio.file.Files.exists(dir)) {
                java.nio.file.Files.createDirectories(dir);
            }

            JSONArray arr = new JSONArray();
            for (Candle c : candles) {
                JSONObject o = new JSONObject();
                o.put("t", c.time().toString());
                o.put("o", c.open());
                o.put("h", c.high());
                o.put("l", c.low());
                o.put("c", c.close());
                o.put("v", c.volume());
                arr.put(o);
            }

            java.nio.file.Path path = dir.resolve("stitched_" + basicAsset + ".json");
            java.nio.file.Files.writeString(path, arr.toString(), java.nio.charset.StandardCharsets.UTF_8);
            System.out.println("[Кэш склейки] Архив сохранён: " + path + " (" + candles.size() + " свечей)");
        } catch (Exception e) {
            System.err.println("[Кэш склейки] Ошибка сохранения кэша для " + basicAsset + ": " + e.getMessage());
        }
    }
}
