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

    /**
     * Находит актуальный 36-символьный UID инструмента по его точному тикеру (например, NRZ6 или SBER).
     */
    public String resolveUidByTicker(String ticker) {
        if (ticker == null || ticker.trim().isEmpty()) return "";
        String cleanTicker = ticker.trim().toUpperCase();
        List<InstrumentItem> found = searchInstruments(cleanTicker);
        for (InstrumentItem item : found) {
            if (cleanTicker.equalsIgnoreCase(item.ticker()) && item.uid() != null && item.uid().contains("-")) {
                return item.uid();
            }
        }
        return "";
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
     * Загружает и склеивает многолетнюю историю дневных свечей по всем контрактам базового актива,
     * привязывая актуальный хвост строго к текущему боевому контракту (combatContractUid) через Back-adjustment.
     */
    public List<Candle> fetchStitchedFutureDayCandles(String basicAsset, String combatContractUid, Instant from, Instant to) {
        if (basicAsset == null || basicAsset.isEmpty()) return new ArrayList<>();
        String cleanAsset = basicAsset.trim().toUpperCase();

        // 1. Загружаем сохранённый архив с диска
        List<Candle> stitchedDaily = loadStitchedCache(cleanAsset);
        Instant fetchStart = from;

        if (stitchedDaily.size() > 10) {
            // Отрезаем последние 10 дней, чтобы гарантированно перезаписать зону экспирации свежим боевым контрактом
            Instant cutoff = to.minus(10, java.time.temporal.ChronoUnit.DAYS);
            stitchedDaily.removeIf(c -> !c.time().isBefore(cutoff));

            if (!stitchedDaily.isEmpty()) {
                fetchStart = stitchedDaily.get(stitchedDaily.size() - 1).time();
                System.out.println("[Кэш склейки] Загружено из cache/stitched_" + sanitizeCacheKey(cleanAsset) + ".json: " + stitchedDaily.size() + " свечей. Докачиваем хвост с " + fetchStart);
            }
        }

        // Если хвост свежий (меньше 2 часов с последней свечи) — возвращаем кэш
        if (!stitchedDaily.isEmpty() && fetchStart.isAfter(to.minus(2, java.time.temporal.ChronoUnit.HOURS))) {
            return stitchedDaily;
        }

        int initialSize = stitchedDaily.size();
        // Архивную цепочку контрактов ведём до (to - 7 дней), а последнюю неделю забираем строго из боевого combatContractUid
        Instant archiveLimit = to.minus(7, java.time.temporal.ChronoUnit.DAYS);

        try {
            if (fetchStart.isBefore(archiveLimit)) {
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
                if (response.statusCode() == 200) {
                    JSONObject json = new JSONObject(response.body());
                    if (json.has("instruments")) {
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
                                // Берём контракты, которые действовали в период до archiveLimit (с запасом 3 дня до экспирации)
                                if (exp.minus(3, java.time.temporal.ChronoUnit.DAYS).isAfter(fetchStart)) {
                                    chain.add(new FutureMeta(f.getString("uid"), ticker, exp));
                                }
                            }
                        }

                        chain.sort(Comparator.comparing(FutureMeta::expiration));
                        System.out.println("[Склейка фьючерсов] Архивных контрактов для (" + cleanAsset + "): " + chain.size());

                        Instant windowStart = fetchStart;

                        for (FutureMeta meta : chain) {
                            if (!windowStart.isBefore(archiveLimit)) break;

                            // Отступаем 3 дня от экспирации, чтобы не ловить неликвидные свечи закрытия контракта
                            Instant safeExp = meta.expiration().minus(3, java.time.temporal.ChronoUnit.DAYS);
                            Instant windowEnd = safeExp.isBefore(archiveLimit) ? safeExp : archiveLimit;
                            if (!windowStart.isBefore(windowEnd)) continue;

                            List<Candle> chunk = fetchCandles(meta.uid(), "CANDLE_INTERVAL_DAY", windowStart, windowEnd);
                            appendWithBackAdjustment(stitchedDaily, chunk);

                            if (!stitchedDaily.isEmpty()) {
                                windowStart = stitchedDaily.get(stitchedDaily.size() - 1).time();
                            }
                            Thread.sleep(60);
                        }
                    }
                } else {
                    System.err.println("[Склейка фьючерсов] Ошибка получения списка контрактов: " + response.statusCode());
                }
            }

            // 2. ФИНАЛЬНЫЙ ШОВ: Докачиваем актуальный хвост (последние 14 дней -> now) СТРОГО из боевого контракта!
            if (combatContractUid != null && !combatContractUid.isEmpty()) {
                Instant combatFrom = stitchedDaily.isEmpty()
                        ? from
                        : stitchedDaily.get(stitchedDaily.size() - 1).time().minus(2, java.time.temporal.ChronoUnit.DAYS);

                List<Candle> combatTail = fetchCandles(combatContractUid, "CANDLE_INTERVAL_DAY", combatFrom, to);
                if (!combatTail.isEmpty()) {
                    appendWithBackAdjustment(stitchedDaily, combatTail);
                    System.out.println("[Склейка фьючерсов] Хвост синхронизирован с боевым контрактом (" + combatContractUid + "), последняя цена: " + stitchedDaily.get(stitchedDaily.size() - 1).close());
                }
            }

            // Сохраняем обновлённый кэш на диск
            if (stitchedDaily.size() > initialSize) {
                saveStitchedCache(cleanAsset, stitchedDaily);
            }

        } catch (Exception e) {
            System.err.println("[Склейка фьючерсов] Сбой: " + e.getMessage());
        }

        return stitchedDaily;
    }

    /**
     * Вспомогательный метод склейки новой порции свечей к накопленному ряду с коррекцией разрыва (Back-adjustment).
     */
    private void appendWithBackAdjustment(List<Candle> target, List<Candle> incoming) {
        if (incoming == null || incoming.isEmpty()) return;

        if (!target.isEmpty()) {
            Instant lastTime = target.get(target.size() - 1).time();
            incoming.removeIf(c -> !c.time().isAfter(lastTime));
        }
        if (incoming.isEmpty()) return;

        if (!target.isEmpty()) {
            double prevClose = target.get(target.size() - 1).close();
            double nextOpen = incoming.get(0).open();
            double delta = nextOpen - prevClose;

            if (Math.abs(delta) > 1e-9) {
                for (int j = 0; j < target.size(); j++) {
                    Candle old = target.get(j);
                    target.set(j, new Candle(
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
        target.addAll(incoming);
    }

    private String sanitizeCacheKey(String rawKey) {
        if (rawKey == null || rawKey.isBlank()) return "UNKNOWN";
        return rawKey.trim()
                .toUpperCase()
                .replaceAll("[\\\\/:*?\"<>|\\s]+", "_")
                .replaceAll("_+", "_")
                .replaceAll("^_|_$", "");
    }

    private List<Candle> loadStitchedCache(String basicAsset) {
        List<Candle> list = new ArrayList<>();
        String safeKey = sanitizeCacheKey(basicAsset);
        try {
            java.nio.file.Path path = java.nio.file.Paths.get("cache", "stitched_" + safeKey + ".json");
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
            System.err.println("[Кэш склейки] Не удалось прочитать кэш для " + safeKey + ": " + e.getMessage());
        }
        return list;
    }

    private void saveStitchedCache(String basicAsset, List<Candle> candles) {
        String safeKey = sanitizeCacheKey(basicAsset);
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

            java.nio.file.Path path = dir.resolve("stitched_" + safeKey + ".json");
            java.nio.file.Files.writeString(path, arr.toString(), java.nio.charset.StandardCharsets.UTF_8);
            System.out.println("[Кэш склейки] Архив сохранён: " + path + " (" + candles.size() + " свечей)");
        } catch (Exception e) {
            System.err.println("[Кэш склейки] Ошибка сохранения кэша для " + safeKey + ": " + e.getMessage());
        }
    }

    public void saveShareDayCache(String ticker, List<Candle> candles) {
        if (ticker == null || ticker.isEmpty() || candles == null || candles.isEmpty()) return;
        String safeKey = sanitizeCacheKey(ticker);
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

            java.nio.file.Path path = dir.resolve("share_" + safeKey + ".json");
            java.nio.file.Files.writeString(path, arr.toString(), java.nio.charset.StandardCharsets.UTF_8);
            System.out.println("[Кэш акций] Дневной архив сохранён: " + path + " (" + candles.size() + " свечей)");
        } catch (Exception e) {
            System.err.println("[Кэш акций] Ошибка сохранения кэша для " + safeKey + ": " + e.getMessage());
        }
    }

    /**
     * ЭТАП 2 (Задачи 2.1–2.3): Сканирует активные сигналы Т-Инвестиций (SignalService/GetSignals),
     * сопоставляет акции с ближайшими живыми фьючерсами, считает Stochastic(5,3,3) и канал 20 баров на 1D
     * и сортирует по выгодности точки входа (BUY — min Stoch 1D, SELL — max Stoch 1D).
     */
    public List<SignalPairRow> scanActiveSignalsWithFutures() {
        List<SignalPairRow> resultRows = new ArrayList<>();

        try {
            // 1. Получаем активные сигналы (технические и фундаментальные)
            JSONObject sigReq = new JSONObject();
            sigReq.put("active", "SIGNAL_STATE_ACTIVE");
            sigReq.put("strategyType", "STRATEGY_TYPE_UNSPECIFIED");
            sigReq.put("direction", "SIGNAL_DIRECTION_UNSPECIFIED");
            JSONObject paging = new JSONObject();
            paging.put("limit", 100);
            paging.put("pageNumber", 0);
            sigReq.put("paging", paging);

            String signalsUrl = BASE_URL + "/tinkoff.public.invest.api.contract.v1.SignalService/GetSignals";
            HttpRequest sigHttpReq = HttpRequest.newBuilder()
                    .uri(URI.create(signalsUrl))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + token)
                    .POST(HttpRequest.BodyPublishers.ofString(sigReq.toString()))
                    .build();

            HttpResponse<String> sigResp = httpClient.send(sigHttpReq, HttpResponse.BodyHandlers.ofString());
            if (sigResp.statusCode() != 200) {
                System.err.println("[Скринер сигналов] Ошибка GetSignals: " + sigResp.statusCode() + " -> " + sigResp.body());
                return resultRows;
            }

            JSONObject sigJson = new JSONObject(sigResp.body());
            JSONArray signalsArr = sigJson.optJSONArray("signals");
            if (signalsArr == null || signalsArr.isEmpty()) {
                System.out.println("[Скринер сигналов] Активных сигналов сейчас нет.");
                return resultRows;
            }

            // 2. Загружаем справочник акций (uid -> ShareMeta)
            record ShareMeta(String uid, String positionUid, String ticker, String name) {}
            java.util.Map<String, ShareMeta> sharesByUid = new java.util.HashMap<>();

            JSONObject instrReq = new JSONObject();
            instrReq.put("instrumentStatus", "INSTRUMENT_STATUS_BASE");

            HttpRequest sharesHttpReq = HttpRequest.newBuilder()
                    .uri(URI.create(BASE_URL + "/tinkoff.public.invest.api.contract.v1.InstrumentsService/Shares"))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + token)
                    .POST(HttpRequest.BodyPublishers.ofString(instrReq.toString()))
                    .build();

            HttpResponse<String> sharesResp = httpClient.send(sharesHttpReq, HttpResponse.BodyHandlers.ofString());
            if (sharesResp.statusCode() == 200) {
                JSONArray sharesArr = new JSONObject(sharesResp.body()).optJSONArray("instruments");
                if (sharesArr != null) {
                    for (int i = 0; i < sharesArr.length(); i++) {
                        JSONObject s = sharesArr.getJSONObject(i);
                        String uid = s.optString("uid", "");
                        String posUid = s.optString("positionUid", "");
                        if (!uid.isEmpty() && !posUid.isEmpty()) {
                            sharesByUid.put(uid, new ShareMeta(
                                    uid,
                                    posUid,
                                    s.optString("ticker", "—"),
                                    s.optString("name", "Акция")
                            ));
                        }
                    }
                }
            }

            // 3. Загружаем справочник фьючерсов и собираем ВСЕ живые контракты (> 3 дней до экспирации) для каждого basicAssetPositionUid
            record FutureContractMeta(String uid, String ticker, String name, String basicAsset, Instant expiration) {}
            java.util.Map<String, List<FutureContractMeta>> futuresListByPosUid = new java.util.HashMap<>();

            HttpRequest futuresHttpReq = HttpRequest.newBuilder()
                    .uri(URI.create(BASE_URL + "/tinkoff.public.invest.api.contract.v1.InstrumentsService/Futures"))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + token)
                    .POST(HttpRequest.BodyPublishers.ofString(instrReq.toString()))
                    .build();

            HttpResponse<String> futuresResp = httpClient.send(futuresHttpReq, HttpResponse.BodyHandlers.ofString());
            if (futuresResp.statusCode() == 200) {
                JSONArray futArr = new JSONObject(futuresResp.body()).optJSONArray("instruments");
                Instant minSafeExpiration = Instant.now().plus(3, java.time.temporal.ChronoUnit.DAYS);

                if (futArr != null) {
                    for (int i = 0; i < futArr.length(); i++) {
                        JSONObject f = futArr.getJSONObject(i);
                        String classCode = f.optString("classCode", "").toUpperCase().trim();
                        boolean tradeAvailable = f.optBoolean("apiTradeAvailableFlag", false);
                        String ticker = f.optString("ticker", "").toUpperCase().trim();
                        String basicPosUid = f.optString("basicAssetPositionUid", "").trim();
                        String expStr = f.optString("expirationDate", "");

                        // Отсекаем не-SPBFUT, неторгуемые, вечные (*F) и без привязки к базовому активу
                        if (!"SPBFUT".equals(classCode) || !tradeAvailable || ticker.endsWith("F") || basicPosUid.isEmpty() || expStr.isEmpty()) {
                            continue;
                        }

                        Instant exp = Instant.parse(expStr);
                        // Отсеиваем контракты, истекающие в ближайшие 3 дня
                        if (!exp.isAfter(minSafeExpiration)) {
                            continue;
                        }

                        String basicAsset = f.optString("basicAsset", "").trim();
                        if (basicAsset.isEmpty() && ticker.length() >= 2) {
                            basicAsset = ticker.substring(0, 2);
                        }

                        FutureContractMeta candidate = new FutureContractMeta(
                                f.optString("uid", ""),
                                ticker,
                                f.optString("name", ticker),
                                basicAsset,
                                exp
                        );

                        futuresListByPosUid
                                .computeIfAbsent(basicPosUid, k -> new ArrayList<>())
                                .add(candidate);
                    }
                }

                // Сортируем цепочку контрактов по возрастанию даты экспирации (ближайший первый)
                for (List<FutureContractMeta> chain : futuresListByPosUid.values()) {
                    chain.sort(Comparator.comparing(FutureContractMeta::expiration));
                }
            }

            // 4. Фильтруем сигналы (оставляем только акции, у которых есть срочные контракты)
            java.util.Set<String> processedPairs = new java.util.HashSet<>();
            Instant now = Instant.now();
            Instant from60d = now.minus(60, java.time.temporal.ChronoUnit.DAYS);
            java.time.format.DateTimeFormatter dtFmt = java.time.format.DateTimeFormatter.ofPattern("dd.MM HH:mm")
                    .withZone(java.time.ZoneId.systemDefault());
            java.time.format.DateTimeFormatter expShortFmt = java.time.format.DateTimeFormatter.ofPattern("dd.MM.yy")
                    .withZone(java.time.ZoneId.systemDefault());

            for (int i = 0; i < signalsArr.length(); i++) {
                JSONObject sig = signalsArr.getJSONObject(i);
                String instrUid = sig.optString("instrumentUid", "");
                ShareMeta share = sharesByUid.get(instrUid);
                if (share == null) continue;

                List<FutureContractMeta> futureChain = futuresListByPosUid.get(share.positionUid());
                if (futureChain == null || futureChain.isEmpty()) continue;

                FutureContractMeta nearestFuture = futureChain.get(0);

                String rawDir = sig.optString("direction", "");
                String dir = rawDir.contains("BUY") ? "BUY" : (rawDir.contains("SELL") ? "SELL" : "");
                if (dir.isEmpty()) continue;

                String pairKey = nearestFuture.ticker() + "_" + dir;
                if (!processedPairs.add(pairKey)) continue;

                // Формируем список всех доступных фьючерсов в виде InstrumentItem с датой экспирации в названии
                List<InstrumentItem> allAvailableItems = new ArrayList<>();
                for (FutureContractMeta fc : futureChain) {
                    String labelName = fc.name() + " [эксп. " + expShortFmt.format(fc.expiration()) + "]";
                    allAvailableItems.add(new InstrumentItem(labelName, fc.ticker(), fc.uid(), "future", fc.basicAsset()));
                }

                // 5. Загружаем дневные свечи ближайшего фьючерса и считаем Stochastic(5,3,3) + канал 20 баров
                List<Candle> dayCandles = fetchCandles(nearestFuture.uid(), "CANDLE_INTERVAL_DAY", from60d, now);
                StochasticResult stoch1D = IndicatorsEngine.calculateStochastic533(dayCandles);
                PriceLevelsResult levels1D = IndicatorsEngine.calculatePriceLevels(dayCandles, 20);

                if (stoch1D.isError() || levels1D.isError()) continue;

                String createDtRaw = sig.optString("createDt", "");
                String createDtFormatted = createDtRaw.isEmpty() ? "—" : dtFmt.format(Instant.parse(createDtRaw));

                resultRows.add(new SignalPairRow(
                        sig.optString("signalId", ""),
                        sig.optString("strategyName", "Сигнал Т-Инвест"),
                        share.uid(),
                        share.ticker(),
                        share.name(),
                        dir,
                        sig.optInt("probability", 0),
                        parseQuotation(sig.optJSONObject("targetPrice")),
                        parseQuotation(sig.optJSONObject("stoploss")),
                        createDtFormatted,
                        nearestFuture.ticker(),
                        nearestFuture.name(),
                        nearestFuture.uid(),
                        nearestFuture.basicAsset(),
                        nearestFuture.expiration(),
                        allAvailableItems,
                        stoch1D.k(),
                        stoch1D.d(),
                        levels1D.positionInChannelPercent(),
                        levels1D.currentPrice()
                ));
                Thread.sleep(45);
            }

            // 6. Сортировка: сначала BUY по возрастанию Stoch %K (дно вверху), затем SELL по убыванию Stoch %K (пик вверху)
            resultRows.sort((a, b) -> {
                if (!a.direction().equals(b.direction())) {
                    return a.direction().equals("BUY") ? -1 : 1;
                }
                if ("BUY".equals(a.direction())) {
                    return Double.compare(a.stochK1D(), b.stochK1D());
                } else {
                    return Double.compare(b.stochK1D(), a.stochK1D());
                }
            });
            System.out.println("[Скринер сигналов] Найдено и отсортировано фьючерсных пар: " + resultRows.size());
        } catch (Exception e) {
            System.err.println("[Скринер сигналов] Критический сбой: " + e.getMessage());
        }
        return resultRows;
    }

    /**
     * Подбор живых срочных фьючерсов (SPBFUT), у которых макс. ГО (лонг/шорт) укладывается в бюджет.
     * Отсеивает вечные контракты (*F) и фьючерсы с экспирацией ближе 4 дней.
     */
    public List<InstrumentItem> findFuturesByBudget(double budgetRub, boolean reserve30Percent) {
        List<InstrumentItem> results = new ArrayList<>();
        if (budgetRub <= 0) return results;

        double maxAllowedMargin = reserve30Percent ? budgetRub * 0.70 : budgetRub;
        Instant minSafeExpiration = Instant.now().plus(4, java.time.temporal.ChronoUnit.DAYS);
        java.time.format.DateTimeFormatter expFmt = java.time.format.DateTimeFormatter.ofPattern("dd.MM.yy")
                .withZone(java.time.ZoneId.systemDefault());

        try {
            JSONObject reqBody = new JSONObject();
            reqBody.put("instrumentStatus", "INSTRUMENT_STATUS_BASE");

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(BASE_URL + "/tinkoff.public.invest.api.contract.v1.InstrumentsService/Futures"))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + token)
                    .POST(HttpRequest.BodyPublishers.ofString(reqBody.toString()))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                System.err.println("[Подбор фьючерсов] Ошибка API: " + response.statusCode());
                return results;
            }

            JSONArray arr = new JSONObject(response.body()).optJSONArray("instruments");
            if (arr == null) return results;

            record FutureBudgetCandidate(InstrumentItem item, double sortMargin) {}
            List<FutureBudgetCandidate> candidates = new ArrayList<>();

            for (int i = 0; i < arr.length(); i++) {
                JSONObject f = arr.getJSONObject(i);
                String classCode = f.optString("classCode", "").toUpperCase().trim();
                boolean tradeAvailable = f.optBoolean("apiTradeAvailableFlag", false);
                String ticker = f.optString("ticker", "").toUpperCase().trim();
                String expStr = f.optString("expirationDate", "");

                if (!"SPBFUT".equals(classCode) || !tradeAvailable || ticker.endsWith("F") || expStr.isEmpty()) {
                    continue;
                }

                Instant exp = Instant.parse(expStr);
                if (!exp.isAfter(minSafeExpiration)) {
                    continue;
                }

                double goBuy = parseQuotation(f.optJSONObject("initialMarginOnBuy"));
                double goSell = parseQuotation(f.optJSONObject("initialMarginOnSell"));
                double maxGo = Math.max(goBuy, goSell);

                if (maxGo > 0 && maxGo <= maxAllowedMargin) {
                    String basicAsset = f.optString("basicAsset", "").trim();
                    if (basicAsset.isEmpty() && ticker.length() >= 2) {
                        basicAsset = ticker.substring(0, 2);
                    }
                    String extra = String.format("ГО: %.0f руб. | эксп. %s", maxGo, expFmt.format(exp));
                    InstrumentItem item = new InstrumentItem(
                            f.optString("name", ticker),
                            ticker,
                            f.optString("uid", ""),
                            "future",
                            basicAsset,
                            extra
                    );
                    candidates.add(new FutureBudgetCandidate(item, maxGo));
                }
            }

            candidates.sort(Comparator.comparingDouble(FutureBudgetCandidate::sortMargin));
            for (FutureBudgetCandidate c : candidates) {
                results.add(c.item());
            }
        } catch (Exception e) {
            System.err.println("[Подбор фьючерсов] Сбой: " + e.getMessage());
        }
        return results;
    }

    /**
     * Подбор рублевых акций (TQBR), стоимость 1 лота которых не превышает заданный бюджет.
     */
    public List<InstrumentItem> findSharesByBudget(double budgetRub) {
        List<InstrumentItem> results = new ArrayList<>();
        if (budgetRub <= 0) return results;

        try {
            JSONObject reqBody = new JSONObject();
            reqBody.put("instrumentStatus", "INSTRUMENT_STATUS_BASE");

            HttpRequest sharesReq = HttpRequest.newBuilder()
                    .uri(URI.create(BASE_URL + "/tinkoff.public.invest.api.contract.v1.InstrumentsService/Shares"))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + token)
                    .POST(HttpRequest.BodyPublishers.ofString(reqBody.toString()))
                    .build();

            HttpResponse<String> sharesResp = httpClient.send(sharesReq, HttpResponse.BodyHandlers.ofString());
            if (sharesResp.statusCode() != 200) {
                System.err.println("[Подбор акций] Ошибка Shares: " + sharesResp.statusCode());
                return results;
            }

            JSONArray arr = new JSONObject(sharesResp.body()).optJSONArray("instruments");
            if (arr == null) return results;

            record ShareMeta(String uid, String ticker, String name, int lot) {}
            java.util.Map<String, ShareMeta> validShares = new java.util.HashMap<>();
            JSONArray uidsJson = new JSONArray();

            for (int i = 0; i < arr.length(); i++) {
                JSONObject s = arr.getJSONObject(i);
                String classCode = s.optString("classCode", "").toUpperCase().trim();
                String currency = s.optString("currency", "").toLowerCase().trim();
                boolean tradeAvailable = s.optBoolean("apiTradeAvailableFlag", false);
                String uid = s.optString("uid", "");
                int lot = s.optInt("lot", 1);

                if ("TQBR".equals(classCode) && "rub".equals(currency) && tradeAvailable && !uid.isEmpty() && lot > 0) {
                    validShares.put(uid, new ShareMeta(uid, s.optString("ticker", "—"), s.optString("name", "Акция"), lot));
                    uidsJson.put(uid);
                }
            }

            if (uidsJson.isEmpty()) return results;

            JSONObject pricesReqBody = new JSONObject();
            pricesReqBody.put("instrumentId", uidsJson);
            pricesReqBody.put("lastPriceType", "LAST_PRICE_EXCHANGE");

            HttpRequest pricesReq = HttpRequest.newBuilder()
                    .uri(URI.create(BASE_URL + "/tinkoff.public.invest.api.contract.v1.MarketDataService/GetLastPrices"))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + token)
                    .POST(HttpRequest.BodyPublishers.ofString(pricesReqBody.toString()))
                    .build();

            HttpResponse<String> pricesResp = httpClient.send(pricesReq, HttpResponse.BodyHandlers.ofString());
            if (pricesResp.statusCode() != 200) {
                System.err.println("[Подбор акций] Ошибка GetLastPrices: " + pricesResp.statusCode());
                return results;
            }

            JSONArray pricesArr = new JSONObject(pricesResp.body()).optJSONArray("lastPrices");
            if (pricesArr == null) return results;

            record ShareBudgetCandidate(InstrumentItem item, double lotCost) {}
            List<ShareBudgetCandidate> candidates = new ArrayList<>();

            for (int i = 0; i < pricesArr.length(); i++) {
                JSONObject p = pricesArr.getJSONObject(i);
                String uid = p.optString("instrumentUid", "");
                ShareMeta meta = validShares.get(uid);
                if (meta == null) continue;

                double price = parseQuotation(p.optJSONObject("price"));
                if (price <= 0) continue;

                double lotCost = price * meta.lot();
                if (lotCost <= budgetRub) {
                    String extra = String.format("Лот %d шт: %.2f руб.", meta.lot(), lotCost);
                    InstrumentItem item = new InstrumentItem(meta.name(), meta.ticker(), meta.uid(), "share", "", extra);
                    candidates.add(new ShareBudgetCandidate(item, lotCost));
                }
            }

            candidates.sort(Comparator.comparingDouble(ShareBudgetCandidate::lotCost));
            for (ShareBudgetCandidate c : candidates) {
                results.add(c.item());
            }
        } catch (Exception e) {
            System.err.println("[Подбор акций] Сбой: " + e.getMessage());
        }
        return results;
    }
}
