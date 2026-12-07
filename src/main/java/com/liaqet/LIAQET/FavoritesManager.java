package com.liaqet.LIAQET;

import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.io.FileWriter;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

/**
 * Управляет локальным кэшем избранных инструментов через JSON локальное хранилище.
 */
public class FavoritesManager {
    private static final String FILE_NAME = "favorites.json";
    private final List<InstrumentItem> favoritesList = new ArrayList<>();

    public FavoritesManager() {
        loadFavorites();
    }

    /**
     * Загружает список инструментов из файла JSON с автоматической миграцией устаревших UID.
     */
    public void loadFavorites() {
        favoritesList.clear();
        File file = new File(FILE_NAME);
        if (!file.exists()) {
            System.out.println("[Избранное] Локальный файл конфигурации favorites.json не найден. Будет создан новый при добавлении.");
            return;
        }

        try {
            String content = new String(Files.readAllBytes(Paths.get(FILE_NAME)));
            JSONArray jsonArray = new JSONArray(content);
            boolean migrated = false;

            for (int i = 0; i < jsonArray.length(); i++) {
                JSONObject obj = jsonArray.getJSONObject(i);
                String name = obj.optString("name", "Без названия");
                String ticker = obj.optString("ticker", "—");
                String uid = obj.optString("uid", "—");
                String type = obj.optString("type", "share");
                String basicAsset = obj.optString("basicAsset", "");

                // Авто-подхват базового актива для уже сохраненных в избранном фьючерсов
                if (basicAsset.isEmpty() && ("future".equalsIgnoreCase(type) || "futures".equalsIgnoreCase(type)) && ticker.length() >= 2) {
                    basicAsset = ticker.substring(0, 2).toUpperCase();
                }

                // Миграция: если UID не является 36-символьным UUID (не содержит '-') и не FIGI (не BBG), резолвим через API
                String normUid = normalizeId(uid);
                if (!normUid.isEmpty() && !normUid.contains("-") && !normUid.startsWith("BBG")) {
                    try {
                        String token = ConfigLoader.getToken();
                        if (token != null && !token.isEmpty()) {
                            TInvestClient client = new TInvestClient(token);
                            String resolved = client.resolveUidByTicker(ticker);
                            if (!resolved.isEmpty()) {
                                uid = normalizeId(resolved);
                                obj.put("uid", uid);
                                migrated = true;
                                System.out.println("[Избранное] Миграция UID: " + ticker + " -> " + uid);
                            }
                        }
                    } catch (Exception e) {
                        System.err.println("[Избранное] Ошибка миграции UID для " + ticker + ": " + e.getMessage());
                    }
                }

                favoritesList.add(new InstrumentItem(name, ticker, uid, type, basicAsset));
            }

            if (migrated) {
                saveFavorites();
                System.out.println("[Избранное] Миграция завершена, обновлённый список сохранён.");
            }

            System.out.println("[Избранное] Успешно загружено инструментов из кэша: " + favoritesList.size());
        } catch (Exception e) {
            System.err.println("[Избранное] Ошибка при чтении файла JSON: " + e.getMessage());
        }
    }

    /**
     * Сохраняет текущую коллекцию в локальный файл JSON
     */
    public void saveFavorites() {
        try {
            JSONArray jsonArray = new JSONArray();
            for (InstrumentItem item : favoritesList) {
                JSONObject obj = new JSONObject();
                obj.put("name", item.name());
                obj.put("ticker", item.ticker());
                obj.put("uid", item.uid());
                obj.put("type", item.type());
                obj.put("basicAsset", item.basicAsset() != null ? item.basicAsset() : "");
                jsonArray.put(obj);
            }

            try (FileWriter writer = new FileWriter(FILE_NAME)) {
                writer.write(jsonArray.toString(2)); // Сохраняем с красивыми отступами в 2 пробела
            }
            System.out.println("[Избранное] Изменения успешно зафиксированы в локальном JSON хранилище.");
        } catch (Exception e) {
            System.err.println("[Избранное] Ошибка записи в файл конфигурации: " + e.getMessage());
        }
    }

    private String normalizeId(String id) {
        return (id == null) ? "" : id.trim().toUpperCase();
    }

    public void add(InstrumentItem item) {
        if (item == null || normalizeId(item.uid()).isEmpty()) return;
        if (!contains(item.uid())) {
            favoritesList.add(item);
            saveFavorites();
        }
    }

    public void remove(String uid) {
        String norm = normalizeId(uid);
        favoritesList.removeIf(item -> normalizeId(item.uid()).equals(norm));
        saveFavorites();
    }

    public boolean contains(String uid) {
        String norm = normalizeId(uid);
        if (norm.isEmpty()) return false;
        return favoritesList.stream().anyMatch(item -> normalizeId(item.uid()).equals(norm));
    }

    public List<InstrumentItem> getFavoritesList() {
        return favoritesList;
    }
}
