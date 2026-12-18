package com.worldsync;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class CloudManager {
    private static final Logger log = LoggerFactory.getLogger("WorldSync-Cloud");
    private static final String apiUrl = "https://cloud-api.yandex.net/v1/disk/resources";
    private static final String folder = "disk:/WorldSync";

    private final Path cfgPath;
    private final HttpClient http;
    private String token = "";

    public CloudManager(Path configDir) {
        this.cfgPath = configDir.resolve("worldsync.properties");
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(15))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
        loadToken();
    }

    public void loadToken() {
            Path tokenFile = Path.of("C:\\Users\\fadpi\\WorldSync\\token.txt");
            if (!Files.exists(tokenFile)) {
                log.warn("[WorldSync] Файл токена не найден: {}", tokenFile);
                return;
            }

            try {
                String raw = Files.readString(tokenFile, StandardCharsets.UTF_8).trim();
                if (raw.isEmpty()) {
                    log.warn("[WorldSync] Файл токена пуст");
                    return;
                }
                this.token = raw;
            } catch (Exception e) {
                log.error("[WorldSync] Не удалось прочитать файл токена", e);
            }
        }

    public boolean uploadWorldArchive(Path zipFile, String remoteName) {
        if (zipFile == null || !Files.exists(zipFile)) {
            log.error("[WorldSync] Файл архива не найден: {}", zipFile);
            return false;
        }
        if (token.isEmpty()) {
            log.warn("[WorldSync] Нет токена в {}", cfgPath);
            return false;
        }

        try {
            makeFolder();

            String remotePath = folder + "/" + remoteName;
            String encoded = URLEncoder.encode(remotePath, StandardCharsets.UTF_8);
            String linkReqUrl = apiUrl + "/upload?path=" + encoded + "&overwrite=true";

            HttpRequest req1 = HttpRequest.newBuilder()
                    .uri(URI.create(linkReqUrl))
                    .header("Authorization", "OAuth " + token)
                    .GET()
                    .build();

            HttpResponse<String> resp1 = http.send(req1, HttpResponse.BodyHandlers.ofString());
            if (resp1.statusCode() != 200) {
                log.error("[WorldSync] Ошибка запроса ссылки: {}", resp1.statusCode());
                return false;
            }

            String href = findHref(resp1.body());
            if (href == null || href.isBlank()) {
                log.error("[WorldSync] Не найден href в ответе");
                return false;
            }

            HttpRequest req2 = HttpRequest.newBuilder()
                    .uri(URI.create(href))
                    .header("Content-Type", "application/zip")
                    .PUT(HttpRequest.BodyPublishers.ofFile(zipFile))
                    .build();

            HttpResponse<String> resp2 = http.send(req2, HttpResponse.BodyHandlers.ofString());
            if (resp2.statusCode() == 200 || resp2.statusCode() == 201) {
                log.info("[WorldSync] Загружено на Яндекс.Диск: {}", remoteName);
                return true;
            }

            log.error("[WorldSync] Ошибка загрузки архива: {}", resp2.statusCode());
            return false;
        } catch (Exception e) {
            log.error("[WorldSync] Сбой отправки на Яндекс.Диск", e);
            return false;
        }
    }

    private void makeFolder() {
        try {
            String encoded = URLEncoder.encode(folder, StandardCharsets.UTF_8);
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(apiUrl + "?path=" + encoded))
                    .header("Authorization", "OAuth " + token)
                    .PUT(HttpRequest.BodyPublishers.noBody())
                    .build();
            http.send(req, HttpResponse.BodyHandlers.ofString());
        } catch (Exception ignored) {
        }
    }

    private String findHref(String json) {
        Matcher m = Pattern.compile("\"href\"\\s*:\\s*\"([^\"]+)\"").matcher(json);
        return m.find() ? m.group(1) : null;
    }
}