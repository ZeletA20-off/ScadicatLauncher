package com.scadicat.launcher;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

public class Downloader {

    private static final String USER_AGENT = "ScadicatLauncher/1.0";
    private static final int BUFFER_SIZE = 256 * 1024;
    private static final int THREADS = 16;
    private static final long MIN_CHUNK_SIZE = 2 * 1024 * 1024;

    public static final class ReleaseAssetInfo {
        public final String tagName;
        public final String downloadUrl;
        public final String digest;
        public final long size;

        private ReleaseAssetInfo(String tagName, String downloadUrl, String digest, long size) {
            this.tagName = tagName;
            this.downloadUrl = downloadUrl;
            this.digest = digest;
            this.size = size;
        }
    }

    /**
     * Resolves an asset from GitHub's current latest (non-draft, non-prerelease) release.
     * The release is looked up dynamically, so the launcher never needs a hardcoded tag.
     */
    public static ReleaseAssetInfo findLatestReleaseAsset(String owner, String repo, String assetName)
            throws IOException {
        if (owner == null || !owner.matches("[A-Za-z0-9_.-]+")
                || repo == null || !repo.matches("[A-Za-z0-9_.-]+")) {
            throw new IOException("Некорректное имя GitHub-репозитория.");
        }

        String apiUrl = "https://api.github.com/repos/" + owner + "/" + repo + "/releases/latest";
        HttpURLConnection conn = (HttpURLConnection) new URL(apiUrl).openConnection();
        conn.setRequestProperty("User-Agent", USER_AGENT);
        conn.setRequestProperty("Accept", "application/vnd.github+json");
        conn.setRequestProperty("X-GitHub-Api-Version", "2022-11-28");
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(30000);

        JsonObject release;
        try {
            int code = conn.getResponseCode();
            if (code != 200) {
                String detail = "";
                try (InputStream error = conn.getErrorStream()) {
                    if (error != null) detail = new String(error.readAllBytes(), StandardCharsets.UTF_8);
                } catch (Exception ignored) {}
                throw new IOException("Не удалось получить последний Release GitHub (HTTP "
                        + code + "). " + detail);
            }
            try (InputStream input = conn.getInputStream()) {
                release = JsonParser.parseString(new String(input.readAllBytes(), StandardCharsets.UTF_8))
                        .getAsJsonObject();
            }
        } catch (IllegalStateException ex) {
            throw new IOException("GitHub вернул некорректные данные о последнем Release.", ex);
        } finally {
            conn.disconnect();
        }

        String tagName = release.has("tag_name") ? release.get("tag_name").getAsString() : "";
        if (release.has("draft") && release.get("draft").getAsBoolean()) {
            throw new IOException("Последний Release модпака ещё не опубликован.");
        }
        if (release.has("prerelease") && release.get("prerelease").getAsBoolean()) {
            throw new IOException("Последний Release модпака помечен как предварительный.");
        }

        JsonArray assets = release.has("assets") && release.get("assets").isJsonArray()
                ? release.getAsJsonArray("assets") : new JsonArray();

        for (JsonElement element : assets) {
            if (!element.isJsonObject()) continue;
            JsonObject asset = element.getAsJsonObject();
            String name = asset.has("name") ? asset.get("name").getAsString() : "";
            if (!assetName.equalsIgnoreCase(name)) continue;

            String downloadUrl = asset.has("browser_download_url")
                    ? asset.get("browser_download_url").getAsString() : "";
            if (downloadUrl.isBlank() || !downloadUrl.startsWith("https://")) {
                throw new IOException("В последнем Release найден " + assetName
                        + ", но у него отсутствует корректная ссылка для скачивания.");
            }

            String digest = asset.has("digest") && !asset.get("digest").isJsonNull()
                    ? asset.get("digest").getAsString() : "";
            long size = asset.has("size") ? asset.get("size").getAsLong() : -1L;
            System.out.println("Найден последний Release модпака: " + tagName
                    + ", файл " + assetName + ", размер " + size + " байт.");
            return new ReleaseAssetInfo(tagName, downloadUrl, digest, size);
        }

        throw new IOException("В последнем Release " + tagName + " не найден файл "
                + assetName + ". Проверь GitHub Actions и публикацию архива.");
    }

    /** Downloads the asset resolved from the current latest GitHub Release. */
    public static void downloadLatestReleaseAsset(ReleaseAssetInfo asset, Path target,
                                                   java.util.function.Consumer<Integer> progressCallback)
            throws IOException {
        if (asset == null || asset.downloadUrl == null || asset.downloadUrl.isBlank()) {
            throw new IOException("Не задан файл последнего Release для скачивания.");
        }
        downloadForceFast(asset.downloadUrl, target, progressCallback);
    }

    public static void download(String url, Path target) throws IOException {
        if (Files.exists(target) && Files.size(target) > 0) return;
        downloadForce(url, target);
    }

    public static void downloadForce(String url, Path target) throws IOException {
        downloadForceFast(url, target, null);
    }

    public static void downloadRawGithub(String owner, String repo, String branch, String path, Path target) throws IOException {
        String decoded = URLDecoder.decode(path, StandardCharsets.UTF_8);
        String encoded = decoded.replace(" ", "%20").replace("#", "%23");
        String url = "https://raw.githubusercontent.com/" + owner + "/" + repo + "/" + branch + "/" + encoded;
        downloadForceFast(url, target, null);
    }

    public static void downloadForceFast(String url, Path target, java.util.function.Consumer<Integer> progressCallback) throws IOException {
        if (target.getParent() != null) Files.createDirectories(target.getParent());

        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setRequestProperty("User-Agent", USER_AGENT);
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(60000);
        conn.setInstanceFollowRedirects(true);

        int code = conn.getResponseCode();
        if (code == 404) {
            conn.disconnect();
            throw new IOException("HTTP 404 (Файл не найден)");
        }
        if (code != 200) {
            conn.disconnect();
            throw new IOException("HTTP " + code);
        }

        long fileSize = conn.getContentLengthLong();
        String acceptRanges = conn.getHeaderField("Accept-Ranges");

        if (fileSize < MIN_CHUNK_SIZE || acceptRanges == null || !acceptRanges.toLowerCase().contains("bytes")) {
            downloadSingleThread(conn, target, progressCallback);
            return;
        }
        // The metadata request is no longer needed; each worker opens its own byte range.
        conn.disconnect();

        try (RandomAccessFile raf = new RandomAccessFile(target.toFile(), "rw")) {
            raf.setLength(fileSize);
        }

        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        List<Callable<Void>> tasks = new ArrayList<>();
        long chunkSize = fileSize / THREADS;
        AtomicLong totalDownloaded = new AtomicLong(0);

        for (int i = 0; i < THREADS; i++) {
            long start = i * chunkSize;
            long end = (i == THREADS - 1) ? fileSize - 1 : (start + chunkSize - 1);

            tasks.add(() -> {
                HttpURLConnection chunkConn = (HttpURLConnection) new URL(url).openConnection();
                chunkConn.setRequestProperty("User-Agent", USER_AGENT);
                chunkConn.setInstanceFollowRedirects(true);
                chunkConn.setConnectTimeout(15000);
                chunkConn.setReadTimeout(60000);
                chunkConn.setRequestProperty("Range", "bytes=" + start + "-" + end);

                int chunkCode = chunkConn.getResponseCode();
                String contentRange = chunkConn.getHeaderField("Content-Range");
                String expectedRange = "bytes " + start + "-" + end + "/";
                if (chunkCode != 206 || contentRange == null || !contentRange.startsWith(expectedRange)) {
                    chunkConn.disconnect();
                    throw new IOException("Сервер не подтвердил диапазон " + start + "-" + end
                            + " (HTTP " + chunkCode + ", Content-Range: " + contentRange + ")");
                }

                try (InputStream in = new BufferedInputStream(chunkConn.getInputStream(), BUFFER_SIZE);
                     RandomAccessFile chunkRaf = new RandomAccessFile(target.toFile(), "rw")) {
                    chunkRaf.seek(start);
                    byte[] buf = new byte[BUFFER_SIZE];
                    int n;
                    long written = 0;
                    long toWrite = end - start + 1;
                    while (written < toWrite && (n = in.read(buf, 0, (int) Math.min(buf.length, toWrite - written))) != -1) {
                        chunkRaf.write(buf, 0, n);
                        written += n;
                        if (progressCallback != null) {
                            long current = totalDownloaded.addAndGet(n);
                            int percent = (int) ((current * 100) / fileSize);
                            progressCallback.accept(percent);
                        }
                    }
                    if (written != toWrite) {
                        throw new IOException("Чанк загружен не полностью: " + written + " из " + toWrite + " байт");
                    }
                } finally {
                    chunkConn.disconnect();
                }
                return null;
            });
        }

        try {
            List<Future<Void>> results = pool.invokeAll(tasks);
            for (Future<Void> f : results) f.get();
        } catch (Exception ex) {
            throw new IOException("Ошибка многопоточной загрузки: " + ex.getMessage());
        } finally {
            pool.shutdown();
            try { pool.awaitTermination(1, TimeUnit.MINUTES); } catch (Exception ignored) {}
        }
    }

    private static void downloadSingleThread(HttpURLConnection conn, Path target, java.util.function.Consumer<Integer> progressCallback) throws IOException {
        long fileSize = conn.getContentLengthLong();
        try (InputStream in = new BufferedInputStream(conn.getInputStream(), BUFFER_SIZE);
             OutputStream out = new BufferedOutputStream(Files.newOutputStream(target), BUFFER_SIZE)) {
            byte[] buf = new byte[BUFFER_SIZE];
            int n;
            long total = 0;
            while ((n = in.read(buf)) != -1) {
                out.write(buf, 0, n);
                total += n;
                if (progressCallback != null && fileSize > 0) {
                    int percent = (int) ((total * 100) / fileSize);
                    progressCallback.accept(percent);
                }
            }
            if (fileSize >= 0 && total != fileSize) {
                throw new IOException("Файл загружен не полностью: " + total + " из " + fileSize + " байт");
            }
        } finally {
            conn.disconnect();
        }
    }
}