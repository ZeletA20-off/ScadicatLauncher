package com.scadicat.launcher;

import com.google.gson.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.function.Consumer;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;
import java.util.prefs.Preferences;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.net.URI;

public class Starter {
    private static final String GAME_DIR = Paths.get(System.getenv().getOrDefault("LOCALAPPDATA", System.getProperty("user.home") + "\\AppData\\Local"), "Scadicat").toString();
    private static final Preferences PREFS = Preferences.userNodeForPackage(Starter.class);
    private static String javaExecutable() { String custom=PREFS.get("javaPath", "").trim(); if(!custom.isEmpty() && Files.isRegularFile(Paths.get(custom))) return custom; return Paths.get(System.getProperty("java.home"), "bin", "java.exe").toString(); }
    // A small JSON file in the GitHub repository lists individual mod JAR downloads.
    // Kept only as a temporary fallback until the per-mod manifest is published.
    private static final String MODPACK_URL = "https://github.com/ZeletA20-off/NeoScadiForge/releases/download/v1.1/NeoScadi.zip";
    private static final String MODPACK_MANIFEST_URL =
            "https://raw.githubusercontent.com/ZeletA20-off/NeoScadiForge/main/modpack/manifest.json";
    private static final String MANAGED_STATE_FILE = ".scadicat-managed-files.json";
    private static final String NEOFORGE_MAVEN_URL = "https://maven.neoforged.net/releases/net/neoforged/neoforge/%s/neoforge-%s-installer.jar";
    private static final String RESOURCES_URL = "https://resources.download.minecraft.net/";
    private static final String MOJANG_VERSION_MANIFEST = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json";

    public static void start(String versionUI, String nickname, boolean forceUpdate, boolean isPlay, Consumer<Integer> progressCallback) throws Exception {
        System.out.println("=== НАЧАЛО УСТАНОВКИ (ТАКТИКА MILLIDA) ===");

        Path gameDirPath = Paths.get(GAME_DIR);
        if (!Files.exists(gameDirPath)) Files.createDirectories(gameDirPath);

        Path profilesFile = gameDirPath.resolve("launcher_profiles.json");
        if (!Files.exists(profilesFile)) {
            String fakeProfile = "{\n  \"profiles\": {},\n  \"selectedProfile\": \"\",\n  \"clientToken\": \"\",\n  \"authenticationDatabase\": {},\n  \"launcherVersion\": { \"name\": \"1.0.0\", \"format\": 1 },\n  \"settings\": {},\n  \"analyticsToken\": \"\"\n}";
            Files.write(profilesFile, fakeProfile.getBytes());
        }

        if (versionUI.contains("NeoForge")) {
            String neoforgeVersion = mapToNeoForgeVersion(versionUI);
            installNeoForge(neoforgeVersion, progressCallback);
        }

        downloadAllGameFiles(versionUI, progressCallback);
        downloadAndSyncModpack(forceUpdate, progressCallback);

        progressCallback.accept(100);
        System.out.println("=== УСТАНОВКА ЗАВЕРШЕНА ===");

        if (isPlay) {
            System.out.println("=== ЗАПУСК ИГРЫ ===");
            launchGame(versionUI, nickname);
        }
    }

    private static String mapToNeoForgeVersion(String uiVersion) {
        if (uiVersion.contains("1.21.1")) return "21.1.268";
        return "21.1.268";
    }

    private static void installNeoForge(String nfVersion, Consumer<Integer> progressCallback) throws Exception {
        Path nfJsonPath = Paths.get(GAME_DIR, "versions", "neoforge-" + nfVersion, "neoforge-" + nfVersion + ".json");

        if (Files.exists(nfJsonPath)) {
            System.out.println("NeoForge " + nfVersion + " уже установлен! Пропускаем.");
            progressCallback.accept(40);
            return;
        }

        String urlString = String.format(NEOFORGE_MAVEN_URL, nfVersion, nfVersion);
        Path tempInstaller = Files.createTempFile("neoforge-installer-", ".jar");

        Downloader.downloadForceFast(urlString, tempInstaller, p -> progressCallback.accept((int)(p * 0.4)));

        progressCallback.accept(40);
        System.out.println("Запуск установщика NeoForge " + nfVersion + "...");
        String javaPath = javaExecutable();

        ProcessBuilder pb = new ProcessBuilder(javaPath, "-jar", tempInstaller.toAbsolutePath().toString(), "--installClient", GAME_DIR);
        pb.redirectErrorStream(true);
        Process process = pb.start();

        try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
            String line;
            while ((line = reader.readLine()) != null) System.out.println("[NeoForge] " + line);
        }

        int exitCode = process.waitFor();
        if (exitCode != 0) throw new RuntimeException("Ошибка установки NeoForge. Код выхода: " + exitCode);

        Files.deleteIfExists(tempInstaller);
        progressCallback.accept(45);
    }

    private static void downloadAllGameFiles(String versionUI, Consumer<Integer> progressCallback) throws Exception {
        Path gameDir = Paths.get(GAME_DIR);

        String nfVersion = "neoforge-21.1.268";

        Path nfJsonPath = gameDir.resolve("versions").resolve(nfVersion).resolve(nfVersion + ".json");
        JsonObject nfJson = JsonParser.parseString(Files.readString(nfJsonPath)).getAsJsonObject();
        String inheritsFrom = nfJson.get("inheritsFrom").getAsString();

        Path vanillaJsonPath = gameDir.resolve("versions").resolve(inheritsFrom).resolve(inheritsFrom + ".json");
        if (!Files.exists(vanillaJsonPath)) {
            downloadVanillaVersionJson(inheritsFrom, vanillaJsonPath);
        }
        JsonObject vanillaJson = JsonParser.parseString(Files.readString(vanillaJsonPath)).getAsJsonObject();

        System.out.println("Проверка библиотек...");
        progressCallback.accept(50);
        downloadLibrariesFromJson(nfJson, gameDir);
        downloadLibrariesFromJson(vanillaJson, gameDir);

        progressCallback.accept(60);

        System.out.println("Проверка клиента...");
        Path clientJar = gameDir.resolve("versions").resolve(inheritsFrom).resolve(inheritsFrom + ".jar");
        if (!Files.exists(clientJar)) {
            if (vanillaJson.has("downloads") && vanillaJson.getAsJsonObject("downloads").has("client")) {
                String url = vanillaJson.getAsJsonObject("downloads").getAsJsonObject("client").get("url").getAsString();
                System.out.println("Скачивание клиента " + inheritsFrom + "...");
                Downloader.downloadForce(url, clientJar);
            } else {
                throw new IOException("Не удалось найти URL клиента в JSON версии.");
            }
        }

        System.out.println("Проверка ассетов...");
        if (vanillaJson.has("assetIndex")) {
            JsonObject assetIndex = vanillaJson.getAsJsonObject("assetIndex");
            String assetIndexUrl = assetIndex.get("url").getAsString();
            String assetIndexId = assetIndex.get("id").getAsString();

            Path indexFile = gameDir.resolve("assets").resolve("indexes").resolve(assetIndexId + ".json");
            if (!Files.exists(indexFile)) {
                Files.createDirectories(indexFile.getParent());
                Downloader.downloadForce(assetIndexUrl, indexFile);
            }

            JsonObject indexJson = JsonParser.parseString(Files.readString(indexFile)).getAsJsonObject();
            JsonObject objects = indexJson.getAsJsonObject("objects");

            if (objects != null) {
                int total = objects.size();
                int current = 0;
                for (Map.Entry<String, JsonElement> entry : objects.entrySet()) {
                    String hash = entry.getValue().getAsJsonObject().get("hash").getAsString();
                    String subDir = hash.substring(0, 2);
                    Path dest = gameDir.resolve("assets").resolve("objects").resolve(subDir).resolve(hash);

                    if (!Files.exists(dest)) {
                        Files.createDirectories(dest.getParent());
                        String url = RESOURCES_URL + subDir + "/" + hash;
                        Downloader.downloadForce(url, dest);
                    }
                    current++;
                    if (current % 100 == 0 || current == total) {
                        int overallPercent = 60 + (int)((current / (double)total) * 20);
                        progressCallback.accept(overallPercent);
                    }
                }
            }
        }
        progressCallback.accept(80);
    }

    private static void downloadVanillaVersionJson(String versionId, Path destJson) throws Exception {
        System.out.println("Скачивание манифеста версии " + versionId + " с Mojang...");
        Path manifestPath = Files.createTempFile("version_manifest-", ".json");
        Downloader.downloadForce(MOJANG_VERSION_MANIFEST, manifestPath);
        JsonObject manifest = JsonParser.parseString(Files.readString(manifestPath)).getAsJsonObject();
        String versionUrl = null;
        for (JsonElement el : manifest.getAsJsonArray("versions")) {
            JsonObject v = el.getAsJsonObject();
            if (v.get("id").getAsString().equals(versionId)) {
                versionUrl = v.get("url").getAsString();
                break;
            }
        }
        Files.deleteIfExists(manifestPath);
        if (versionUrl == null) throw new IOException("Версия " + versionId + " не найдена в манифесте Mojang.");
        Files.createDirectories(destJson.getParent());
        Downloader.downloadForce(versionUrl, destJson);
    }

    private static void downloadLibrariesFromJson(JsonObject json, Path gameDir) {
        if (!json.has("libraries")) return;

        for (JsonElement el : json.getAsJsonArray("libraries")) {
            JsonObject lib = el.getAsJsonObject();
            if (!checkRules(lib)) continue;

            if (lib.has("downloads")) {
                JsonObject downloads = lib.getAsJsonObject("downloads");

                if (downloads.has("artifact")) {
                    JsonObject art = downloads.getAsJsonObject("artifact");
                    String path = art.get("path").getAsString();
                    String url = art.get("url").getAsString();
                    Path dest = gameDir.resolve("libraries").resolve(path);
                    if (!Files.exists(dest)) {
                        try {
                            System.out.println("Скачивание библиотеки: " + path);
                            Downloader.downloadForce(url, dest);
                        } catch (Exception e) {
                            System.err.println("Не удалось скачать " + path + ": " + e.getMessage());
                        }
                    }
                }

                if (downloads.has("classifiers")) {
                    JsonObject classifiers = downloads.getAsJsonObject("classifiers");
                    if (classifiers.has("natives-windows")) {
                        JsonObject nat = classifiers.getAsJsonObject("natives-windows");
                        String path = nat.get("path").getAsString();
                        String url = nat.get("url").getAsString();
                        Path dest = gameDir.resolve("libraries").resolve(path);
                        if (!Files.exists(dest)) {
                            try {
                                System.out.println("Скачивание натива: " + path);
                                Downloader.downloadForce(url, dest);
                            } catch (Exception e) {
                                System.err.println("Не удалось скачать натив " + path + ": " + e.getMessage());
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * Synchronizes mod JARs from manifest.json. Only files whose SHA-256 changed
     * are downloaded. The local state file tracks only files installed by Scadicat,
     * so unrelated user mods are never removed.
     */
    private static void downloadAndSyncModpack(boolean forceUpdate, Consumer<Integer> progressCallback) throws Exception {
        Path modsDir = Paths.get(GAME_DIR, "mods").toAbsolutePath().normalize();
        Files.createDirectories(modsDir);

        Path manifestTemp = Files.createTempFile("scadicat-mod-manifest-", ".json");
        JsonObject manifest;
        try {
            System.out.println("Проверка списка модов Scadicat...");
            Downloader.downloadForceFast(MODPACK_MANIFEST_URL, manifestTemp, null);
        } catch (IOException manifestError) {
            Files.deleteIfExists(manifestTemp);
            String message = manifestError.getMessage();
            if (message != null && message.contains("HTTP 404")) {
                System.out.println("manifest.json ещё не опубликован. Временно используем старый ZIP-способ.");
                downloadAndExtractModpackLegacy(forceUpdate, progressCallback);
                return;
            }
            throw manifestError;
        }
        try {
            manifest = JsonParser.parseString(Files.readString(manifestTemp)).getAsJsonObject();
        } finally {
            Files.deleteIfExists(manifestTemp);
        }

        if (!manifest.has("files") || !manifest.get("files").isJsonArray()) {
            throw new IOException("В manifest.json отсутствует массив files.");
        }

        List<ModDownload> downloads = new ArrayList<>();
        Set<String> currentFiles = new HashSet<>();
        for (JsonElement element : manifest.getAsJsonArray("files")) {
            if (!element.isJsonObject()) {
                throw new IOException("Некорректная запись в manifest.json: ожидался объект файла.");
            }
            JsonObject item = element.getAsJsonObject();
            String relativePath = requiredString(item, "path");
            String url = requiredString(item, "url");
            String sha256 = requiredString(item, "sha256").toLowerCase(Locale.ROOT);
            if (!sha256.matches("[0-9a-f]{64}")) {
                throw new IOException("Некорректный SHA-256 для файла: " + relativePath);
            }
            validateDownloadUrl(url);
            Path target = resolveModPath(modsDir, relativePath);
            String storedPath = modsDir.relativize(target).toString().replace('\\', '/');
            String key = storedPath.toLowerCase(Locale.ROOT);
            if (!currentFiles.add(key)) {
                throw new IOException("Повторяющийся путь в manifest.json: " + relativePath);
            }
            long expectedSize = item.has("size") ? item.get("size").getAsLong() : -1L;
            downloads.add(new ModDownload(storedPath, url, sha256, expectedSize, target));
        }

        if (downloads.isEmpty()) {
            throw new IOException("В manifest.json нет модов. Добавь файлы в массив files.");
        }

        Path stateFile = modsDir.resolve(MANAGED_STATE_FILE);
        Set<String> previouslyManaged = readManagedFiles(stateFile);
        progressCallback.accept(80);

        int total = downloads.size();
        for (int i = 0; i < total; i++) {
            ModDownload mod = downloads.get(i);
            Files.createDirectories(mod.target.getParent());

            boolean alreadyCurrent = Files.isRegularFile(mod.target)
                    && mod.sha256.equalsIgnoreCase(sha256(mod.target));
            if (alreadyCurrent) {
                System.out.println("Без изменений: " + mod.path);
                progressCallback.accept(80 + (int) (((i + 1) / (double) total) * 20));
                continue;
            }

            System.out.println("Скачивание изменённого мода: " + mod.path);
            Path temporaryFile = Files.createTempFile(mod.target.getParent(), "scadicat-", ".part");
            final int fileIndex = i;
            try {
                Downloader.downloadForceFast(mod.url, temporaryFile, p -> {
                    double part = fileIndex + (p / 100.0);
                    progressCallback.accept(80 + (int) ((part / total) * 20));
                });

                long actualSize = Files.size(temporaryFile);
                if (mod.expectedSize >= 0 && actualSize != mod.expectedSize) {
                    throw new IOException("Размер файла не совпадает с manifest.json: " + mod.path);
                }
                String actualHash = sha256(temporaryFile);
                if (!mod.sha256.equalsIgnoreCase(actualHash)) {
                    throw new IOException("SHA-256 не совпадает для " + mod.path
                            + ". Файл не заменён, проверь ссылку и manifest.json.");
                }

                try {
                    Files.move(temporaryFile, mod.target,
                            StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException ignored) {
                    Files.move(temporaryFile, mod.target, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(temporaryFile);
            }
        }

        // Remove old managed files that disappeared from the new manifest.
        for (String oldPath : previouslyManaged) {
            String key = oldPath.toLowerCase(Locale.ROOT);
            if (!currentFiles.contains(key)) {
                Path oldFile = resolveModPath(modsDir, oldPath);
                Files.deleteIfExists(oldFile);
                System.out.println("Удалён устаревший файл Scadicat: " + oldPath);
            }
        }

        // Optional explicit cleanup list for known files from older ZIP-based packs.
        // It is intentionally opt-in so that personal mods are not deleted by mistake.
        if (manifest.has("remove") && manifest.get("remove").isJsonArray()) {
            for (JsonElement item : manifest.getAsJsonArray("remove")) {
                if (!item.isJsonPrimitive()) continue;
                String oldPath = item.getAsString();
                Path oldFile = resolveModPath(modsDir, oldPath);
                String key = modsDir.relativize(oldFile).toString().replace('\\', '/').toLowerCase(Locale.ROOT);
                if (!currentFiles.contains(key)) {
                    Files.deleteIfExists(oldFile);
                    System.out.println("Удалён файл из списка remove: " + oldPath);
                }
            }
        }

        JsonObject state = new JsonObject();
        JsonArray managed = new JsonArray();
        for (ModDownload mod : downloads) managed.add(mod.path);
        state.addProperty("manifestUrl", MODPACK_MANIFEST_URL);
        state.add("files", managed);
        Files.writeString(stateFile, new GsonBuilder().setPrettyPrinting().create().toJson(state));
        progressCallback.accept(100);
        System.out.println("Синхронизация модов завершена. Всего в списке: " + downloads.size());
    }

    private static String requiredString(JsonObject object, String key) throws IOException {
        if (!object.has(key) || !object.get(key).isJsonPrimitive()) {
            throw new IOException("В manifest.json отсутствует поле " + key + ".");
        }
        String value = object.get(key).getAsString().trim();
        if (value.isEmpty()) throw new IOException("Пустое поле " + key + " в manifest.json.");
        return value;
    }

    private static void validateDownloadUrl(String value) throws IOException {
        try {
            String scheme = URI.create(value).getScheme();
            if (!"https".equalsIgnoreCase(scheme) && !"http".equalsIgnoreCase(scheme)) {
                throw new IOException("Разрешены только HTTP/HTTPS ссылки в manifest.json: " + value);
            }
        } catch (IllegalArgumentException ex) {
            throw new IOException("Некорректная ссылка в manifest.json: " + value, ex);
        }
    }

    private static Path resolveModPath(Path modsDir, String relativePath) throws IOException {
        if (relativePath == null || relativePath.trim().isEmpty()) {
            throw new IOException("Пустой путь к моду в manifest.json.");
        }
        String portable = relativePath.trim().replace('\\', '/');
        if (portable.startsWith("/") || portable.contains(":")) {
            throw new IOException("Недопустимый путь мода: " + relativePath);
        }
        Path relative = Paths.get(portable).normalize();
        if (relative.isAbsolute() || relative.startsWith("..") || relative.toString().equals(".")) {
            throw new IOException("Путь мода выходит за пределы папки mods: " + relativePath);
        }
        if (!relative.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jar")) {
            throw new IOException("В manifest.json разрешены только JAR-файлы модов: " + relativePath);
        }
        Path root = modsDir.toAbsolutePath().normalize();
        Path resolved = root.resolve(relative).normalize();
        if (!resolved.startsWith(root)) {
            throw new IOException("Путь мода выходит за пределы папки mods: " + relativePath);
        }
        return resolved;
    }

    private static Set<String> readManagedFiles(Path stateFile) {
        Set<String> result = new HashSet<>();
        if (!Files.isRegularFile(stateFile)) return result;
        try {
            JsonObject state = JsonParser.parseString(Files.readString(stateFile)).getAsJsonObject();
            if (state.has("files") && state.get("files").isJsonArray()) {
                for (JsonElement file : state.getAsJsonArray("files")) {
                    if (file.isJsonPrimitive()) result.add(file.getAsString());
                }
            }
        } catch (Exception ex) {
            // Fail safe: if the local state is damaged, do not delete any old files.
            System.err.println("Не удалось прочитать список установленных Scadicat-модов: " + ex.getMessage());
        }
        return result;
    }

    private static String sha256(Path file) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (InputStream input = Files.newInputStream(file)) {
                byte[] buffer = new byte[64 * 1024];
                int read;
                while ((read = input.read(buffer)) != -1) digest.update(buffer, 0, read);
            }
            StringBuilder result = new StringBuilder(64);
            for (byte value : digest.digest()) result.append(String.format(Locale.ROOT, "%02x", value & 0xff));
            return result.toString();
        } catch (NoSuchAlgorithmException ex) {
            throw new IOException("SHA-256 недоступен в Java.", ex);
        }
    }

    private static final class ModDownload {
        final String path;
        final String url;
        final String sha256;
        final long expectedSize;
        final Path target;

        ModDownload(String path, String url, String sha256, long expectedSize, Path target) {
            this.path = path;
            this.url = url;
            this.sha256 = sha256;
            this.expectedSize = expectedSize;
            this.target = target;
        }
    }

    private static void downloadAndExtractModpackLegacy(boolean forceUpdate, Consumer<Integer> progressCallback) throws Exception {
        Path modsDir = Paths.get(GAME_DIR, "mods");

        if (!forceUpdate && Files.exists(modsDir)) {
            try (Stream<Path> files = Files.walk(modsDir)) {
                if (files.anyMatch(p -> p.toString().endsWith(".jar"))) {
                    System.out.println("Моды уже установлены. Пропускаем скачивание.");
                    progressCallback.accept(100);
                    return;
                }
            } catch (IOException ignored) {}
        }

        if (forceUpdate && Files.exists(modsDir)) {
            System.out.println("Очистка старых модов...");
            try (Stream<Path> files = Files.walk(modsDir)) {
                files.filter(Files::isRegularFile)
                        .filter(p -> p.toString().endsWith(".jar"))
                        .forEach(p -> {
                            try { Files.delete(p); } catch (IOException e) { /* ignore */ }
                        });
            }
        }

        System.out.println("Скачивание модпака...");
        Path tempZip = Files.createTempFile("modpack-", ".zip");

        progressCallback.accept(80);
        Downloader.downloadForceFast(MODPACK_URL, tempZip, p -> {
            int overallPercent = 80 + (int)(p * 0.15);
            progressCallback.accept(overallPercent);
        });

        byte[] header = new byte[4];
        try (InputStream is = Files.newInputStream(tempZip)) {
            if (is.read(header) != 4 || header[0] != 0x50 || header[1] != 0x4B) {
                throw new IOException("Скачанный файл не является ZIP-архивом.");
            }
        }

        System.out.println("Распаковка модов...");
        progressCallback.accept(95);

        Files.createDirectories(modsDir);

        try (ZipInputStream zis = new ZipInputStream(new FileInputStream(tempZip.toFile()))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                String entryName = entry.getName();
                if (entryName.startsWith("mods/") || entryName.startsWith("mods\\")) entryName = entryName.substring(5);
                if (entryName.isEmpty()) continue;

                Path newPath = modsDir.resolve(entryName).normalize();
                if (!newPath.startsWith(modsDir)) throw new IOException("Плохой zip-файл: " + entryName);

                if (entry.isDirectory()) {
                    Files.createDirectories(newPath);
                } else {
                    Files.createDirectories(newPath.getParent());
                    Files.copy(zis, newPath, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
        Files.deleteIfExists(tempZip);
        progressCallback.accept(100);
    }

    private static void launchGame(String versionUI, String nickname) throws Exception {
        Path gameDir = Paths.get(GAME_DIR);
        String nfVersion = versionUI.contains("1.20.1") ? "neoforge-20.4.237" : "neoforge-21.1.268";
        Path nfJsonPath = gameDir.resolve("versions").resolve(nfVersion).resolve(nfVersion + ".json");
        if (!Files.isRegularFile(nfJsonPath)) {
            throw new FileNotFoundException("Не найден профиль NeoForge: " + nfJsonPath);
        }

        JsonObject nfJson = JsonParser.parseString(Files.readString(nfJsonPath)).getAsJsonObject();
        String inheritsFrom = nfJson.get("inheritsFrom").getAsString();
        Path vanillaJsonPath = gameDir.resolve("versions").resolve(inheritsFrom).resolve(inheritsFrom + ".json");
        if (!Files.isRegularFile(vanillaJsonPath)) {
            throw new FileNotFoundException("Не найден профиль Minecraft: " + vanillaJsonPath);
        }
        JsonObject vanillaJson = JsonParser.parseString(Files.readString(vanillaJsonPath)).getAsJsonObject();

        Path nativesDir = gameDir.resolve("versions").resolve(nfVersion).resolve("natives");
        Files.createDirectories(nativesDir);
        extractNativesFromLibraries(nfJson, gameDir, nativesDir);
        extractNativesFromLibraries(vanillaJson, gameDir, nativesDir);

        String libraryDir = gameDir.resolve("libraries").toAbsolutePath().normalize().toString();
        String cpSep = File.pathSeparator;

        // NeoForge's production client provider discovers the SRG client JAR itself
        // from libraries/net/minecraft/client/<mcVersion>-<neoFormVersion>.
        // Validate that the file exists, but do NOT add it to -cp: doing so loads
        // the same game JAR twice (as module "minecraft" and as provider module "client"),
        // which causes the split-package ResolutionException.
        String neoFormVersion = findGameArgumentValue(nfJson, "--fml.neoFormVersion");
        if (neoFormVersion == null || neoFormVersion.isBlank()) {
            throw new IOException("В профиле NeoForge отсутствует аргумент --fml.neoFormVersion.");
        }
        Path srgClientJar = findNeoForgeSrgClientJar(gameDir, inheritsFrom, neoFormVersion);
        System.out.println("SRG-клиент найден (загрузит NeoForge): " + srgClientJar);

        List<String> cmd = new ArrayList<>();
        cmd.add(javaExecutable());
        cmd.add("-Xmx" + PREFS.get("ram", "4G"));

        // Inherit vanilla JVM properties (native extraction paths, launcher metadata),
        // but ignore the vanilla -cp placeholder because we construct a safe classpath below.
        addJvmArgs(vanillaJson, cmd, gameDir, nativesDir, Collections.emptyList(), inheritsFrom);

        JsonObject arguments = nfJson.getAsJsonObject("arguments");
        if (arguments == null || !arguments.has("jvm")) {
            throw new IOException("В профиле NeoForge отсутствуют JVM-аргументы.");
        }
        JsonArray jvmArgs = arguments.getAsJsonArray("jvm");
        List<String> modulePathFiles = new ArrayList<>();

        for (int i = 0; i < jvmArgs.size(); i++) {
            JsonElement el = jvmArgs.get(i);
            if (!el.isJsonPrimitive()) {
                // NeoForge 21.1.268 profile currently uses primitive JVM values.
                // Rule objects are supported by addJvmArgs for inherited vanilla args.
                continue;
            }

            String a = el.getAsString();
            if (a.equals("-p") || a.equals("--module-path")) {
                if (i + 1 >= jvmArgs.size() || !jvmArgs.get(i + 1).isJsonPrimitive()) {
                    throw new IOException("В профиле NeoForge указан module-path без списка JAR-файлов.");
                }
                String value = replaceJvmPlaceholders(jvmArgs.get(++i).getAsString(), libraryDir, nativesDir, nfVersion);
                List<String> filtered = new ArrayList<>();
                Set<String> seenModuleEntries = new HashSet<>();

                for (String entry : value.split(java.util.regex.Pattern.quote(cpSep))) {
                    if (entry == null || entry.isBlank()) continue;
                    Path candidate = Paths.get(entry).toAbsolutePath().normalize();
                    if (!Files.isRegularFile(candidate)) {
                        throw new FileNotFoundException("Не найдена библиотека из module-path: " + candidate);
                    }
                    String key = canonicalPathKey(candidate);
                    if (seenModuleEntries.add(key)) {
                        filtered.add(candidate.toString());
                        modulePathFiles.add(candidate.toString());
                    }
                }
                if (filtered.isEmpty()) {
                    throw new IOException("После проверки module-path оказался пустым.");
                }
                cmd.add(a);
                cmd.add(String.join(cpSep, filtered));
            } else if (a.equals("--add-modules") || a.equals("--add-opens") || a.equals("--add-exports")) {
                if (i + 1 < jvmArgs.size() && jvmArgs.get(i + 1).isJsonPrimitive()) {
                    cmd.add(a);
                    cmd.add(jvmArgs.get(++i).getAsString());
                } else {
                    throw new IOException("У JVM-аргумента " + a + " отсутствует значение.");
                }
            } else if (!a.equals("-cp") && !a.equals("-classpath")) {
                cmd.add(replaceJvmPlaceholders(a, libraryDir, nativesDir, inheritsFrom));
            }
        }

        // Build a de-duplicated classpath from libraries only.
        // Neither the vanilla client JAR nor the SRG client JAR belongs here:
        // NeoForge's production client provider loads the SRG JAR itself.
        List<String> classpath = new ArrayList<>();
        Set<String> added = new HashSet<>();

        addLibrariesToClasspath(nfJson, gameDir, classpath, added, modulePathFiles);
        addLibrariesToClasspath(vanillaJson, gameDir, classpath, added, modulePathFiles);

        cmd.add("-cp");
        cmd.add(String.join(cpSep, classpath));
        cmd.add(nfJson.has("mainClass") ? nfJson.get("mainClass").getAsString()
                : "cpw.mods.bootstraplauncher.BootstrapLauncher");

        String assetsIndex = vanillaJson.has("assetIndex")
                ? vanillaJson.getAsJsonObject("assetIndex").get("id").getAsString() : "17";
        List<String> gameArgs = new ArrayList<>();
        addGameArgs(vanillaJson, gameArgs, nickname, inheritsFrom, gameDir, assetsIndex);
        addGameArgs(nfJson, gameArgs, nickname, inheritsFrom, gameDir, assetsIndex);
        cmd.addAll(gameArgs);

        System.out.println("Запуск Minecraft через NeoForge " + nfVersion + "...");
        System.out.println("Module-path JAR: " + modulePathFiles.size());
        System.out.println("Classpath JAR: " + classpath.size());
        System.out.println("Клиентский SRG JAR не добавлялся в classpath: его загрузит production client provider NeoForge.");

        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.directory(gameDir.toFile());
        pb.inheritIO();
        Process process = pb.start();
        int exitCode = process.waitFor();
        if (exitCode != 0) {
            System.err.println("Minecraft завершился с кодом " + exitCode);
        }
    }

    private static String findGameArgumentValue(JsonObject versionJson, String argumentName) {
        if (versionJson == null || !versionJson.has("arguments")) return null;
        JsonObject arguments = versionJson.getAsJsonObject("arguments");
        if (!arguments.has("game")) return null;
        JsonArray gameArgs = arguments.getAsJsonArray("game");
        for (int i = 0; i + 1 < gameArgs.size(); i++) {
            JsonElement current = gameArgs.get(i);
            JsonElement next = gameArgs.get(i + 1);
            if (current.isJsonPrimitive() && next.isJsonPrimitive()
                    && argumentName.equals(current.getAsString())) {
                return next.getAsString();
            }
        }
        return null;
    }

    private static Path findNeoForgeSrgClientJar(Path gameDir,
                                                 String minecraftVersion, String neoFormVersion) throws IOException {
        String fileName = "client-" + minecraftVersion + "-" + neoFormVersion + "-srg.jar";
        Path librariesDir = gameDir.resolve("libraries");
        Path expected = librariesDir.resolve(Paths.get("net", "minecraft", "client",
                minecraftVersion + "-" + neoFormVersion, fileName));

        List<Path> candidates = new ArrayList<>();
        if (Files.isRegularFile(expected)) candidates.add(expected);
        if (Files.isDirectory(librariesDir)) {
            try (Stream<Path> paths = Files.walk(librariesDir)) {
                paths.filter(Files::isRegularFile)
                        .filter(path -> path.getFileName().toString().equalsIgnoreCase(fileName))
                        .filter(path -> !candidates.contains(path))
                        .forEach(candidates::add);
            }
        }

        // The installer creates this artifact under net/minecraft/client.
        // Do not download it from the NeoForge-version Maven coordinate: that is
        // not the artifact's actual coordinate. A missing file means installation
        // is incomplete and should be repaired by rerunning the NeoForge installer.
        if (candidates.isEmpty()) {
            throw new FileNotFoundException(
                    "Не найден SRG-клиент NeoForge: " + expected
                    + "\nПереустанови NeoForge для восстановления этого файла.");
        }

        for (Path candidate : candidates) {
            try (java.util.jar.JarFile jar = new java.util.jar.JarFile(candidate.toFile())) {
                // Validate that this is the readable SRG client artifact that
                // NeoForge's production client provider will load.
                if (jar.getEntry("net/minecraft/client/main/Main.class") == null
                        && jar.getEntry("net/minecraft/client/Minecraft.class") == null) {
                    System.err.println("SRG JAR не содержит ожидаемые клиентские классы: " + candidate);
                    continue;
                }
                // Return the original SRG artifact. Do not create another minecraft.jar
                // copy in the version directory: ModLauncher/SecureJarHandler can discover
                // both and resolve two modules with the same name (minecraft).
                return candidate.toAbsolutePath().normalize();
            } catch (IOException e) {
                System.err.println("Не удалось проверить SRG JAR " + candidate + ": " + e.getMessage());
            }
        }

        throw new IOException("Не найден читаемый SRG-клиент NeoForge " + fileName + ". Проверь установку NeoForge.");
    }

    private static String canonicalPathKey(Path path) throws IOException {
        Path absolute = path.toAbsolutePath().normalize();
        return (Files.exists(absolute) ? absolute.toRealPath() : absolute)
                .toString().toLowerCase(Locale.ROOT);
    }

    private static String replaceJvmPlaceholders(String value, String libraryDir, Path nativesDir, String versionName) {
        return value
                .replace("${library_directory}", libraryDir)
                .replace("${classpath_separator}", File.pathSeparator)
                .replace("{classpath_separator}", File.pathSeparator)
                .replace("${version_name}", versionName)
                .replace("${natives_directory}", nativesDir.toAbsolutePath().toString())
                .replace("${launcher_name}", "Scadicat")
                .replace("${launcher_version}", "1.0");
    }

    private static void addLibraryToModulePath(JsonObject json, String namePrefix, Path gameDir, List<String> modulePath) {
        if (!json.has("libraries")) return;
        for (JsonElement el : json.getAsJsonArray("libraries")) {
            JsonObject lib = el.getAsJsonObject();
            if (lib.has("name") && lib.get("name").getAsString().startsWith(namePrefix)) {
                if (lib.has("downloads") && lib.getAsJsonObject("downloads").has("artifact")) {
                    String path = lib.getAsJsonObject("downloads").getAsJsonObject("artifact").get("path").getAsString();
                    Path libPath = gameDir.resolve("libraries").resolve(path);
                    if (Files.exists(libPath) && !modulePath.contains(libPath.toString())) {
                        modulePath.add(libPath.toString());
                    }
                }
            }
        }
    }

    private static boolean checkRules(JsonObject obj) {
        if (!obj.has("rules")) return true;
        JsonArray rules = obj.getAsJsonArray("rules");
        boolean allowed = false;
        for (JsonElement ruleEl : rules) {
            JsonObject rule = ruleEl.getAsJsonObject();
            String action = rule.get("action").getAsString();
            boolean apply = true;

            if (rule.has("os")) {
                JsonObject os = rule.getAsJsonObject("os");
                if (os.has("name") && !os.get("name").getAsString().equals("windows")) apply = false;
            }
            if (rule.has("features")) {
                JsonObject features = rule.getAsJsonObject("features");
                for (Map.Entry<String, JsonElement> entry : features.entrySet()) {
                    if (entry.getValue().getAsBoolean()) {
                        apply = false; // Мы не поддерживаем фичи вроде кастомного разрешения
                    }
                }
            }

            if (apply) {
                allowed = action.equals("allow");
            }
        }
        return allowed;
    }

    private static void cleanDuplicateLibraries(Path modsDir) {
        if (!Files.exists(modsDir)) return;

        String[] forbiddenLibs = {
                "log4j", "slf4j", "mixin", "bootstraplauncher", "securejarhandler",
                "modlauncher", "gson", "guava", "commons-lang3", "netty"
        };

        try (Stream<Path> files = Files.list(modsDir)) {
            files.filter(Files::isRegularFile)
                    .filter(p -> p.toString().endsWith(".jar"))
                    .forEach(p -> {
                        String fileName = p.getFileName().toString().toLowerCase();
                        for (String forbidden : forbiddenLibs) {
                            if (fileName.contains(forbidden)) {
                                try {
                                    System.out.println("Удаление дубликата библиотеки из mods: " + p.getFileName());
                                    Files.delete(p);
                                } catch (IOException e) {
                                    System.err.println("Не удалось удалить " + p.getFileName() + ": " + e.getMessage());
                                }
                                break;
                            }
                        }
                    });
        } catch (IOException e) {
            System.err.println("Ошибка при очистке mods: " + e.getMessage());
        }
    }

    private static void extractNativesFromLibraries(JsonObject json, Path gameDir, Path nativesDir) {
        if (!json.has("libraries")) return;

        for (JsonElement el : json.getAsJsonArray("libraries")) {
            JsonObject lib = el.getAsJsonObject();
            if (!checkRules(lib)) continue;

            if (lib.has("downloads") && lib.getAsJsonObject("downloads").has("classifiers")) {
                JsonObject classifiers = lib.getAsJsonObject("downloads").getAsJsonObject("classifiers");
                if (classifiers.has("natives-windows")) {
                    String path = classifiers.getAsJsonObject("natives-windows").get("path").getAsString();
                    Path jarPath = gameDir.resolve("libraries").resolve(path);

                    if (Files.exists(jarPath)) {
                        try (ZipFile zipFile = new ZipFile(jarPath.toFile())) {
                            Enumeration<? extends ZipEntry> entries = zipFile.entries();
                            while (entries.hasMoreElements()) {
                                ZipEntry entry = entries.nextElement();
                                if (entry.getName().endsWith(".dll") && !entry.getName().startsWith("META-INF")) {
                                    Path destFile = nativesDir.resolve(entry.getName());
                                    Files.createDirectories(destFile.getParent());
                                    try (InputStream is = zipFile.getInputStream(entry)) {
                                        Files.copy(is, destFile, StandardCopyOption.REPLACE_EXISTING);
                                    }
                                }
                            }
                        } catch (IOException e) {
                            System.err.println("Не удалось распаковать нативы из " + jarPath + ": " + e.getMessage());
                        }
                    }
                }
            }
        }
    }

    private static void addLibrariesToClasspath(JsonObject json, Path gameDir, List<String> classpath, Set<String> added, List<String> modulePath) throws IOException {
        if (json.has("libraries")) {
            for (JsonElement el : json.getAsJsonArray("libraries")) {
                JsonObject lib = el.getAsJsonObject();
                if (!checkRules(lib)) continue;

                if (lib.has("name")) {
                    String name = lib.get("name").getAsString();
                    if (name.contains("minecraft:minecraft") || name.contains("net.minecraft:client")) {
                        continue;
                    }
                }

                if (lib.has("downloads") && lib.getAsJsonObject("downloads").has("artifact")) {
                    String path = lib.getAsJsonObject("downloads").getAsJsonObject("artifact").get("path").getAsString();
                    Path libPath = gameDir.resolve("libraries").resolve(path);
                    if (!Files.isRegularFile(libPath)) {
                        throw new FileNotFoundException("Не найдена библиотека из version.json: " + libPath);
                    }
                    String normalizedLibrary = canonicalPathKey(libPath);
                    boolean onModulePath = modulePath.stream().anyMatch(mp -> {
                        try {
                            return canonicalPathKey(Paths.get(mp)).equals(normalizedLibrary);
                        } catch (IOException ignored) {
                            return false;
                        }
                    });
                    if (!onModulePath && added.add(normalizedLibrary)) {
                        classpath.add(libPath.toAbsolutePath().normalize().toString());
                    }
                }
            }
        }
    }

    private static void addJvmArgs(JsonObject json, List<String> cmd, Path gameDir, Path nativesDir, List<String> classpath, String versionName) {
        if (json.has("arguments") && json.getAsJsonObject("arguments").has("jvm")) {
            JsonArray jvmArgs = json.getAsJsonObject("arguments").getAsJsonArray("jvm");
            boolean skipNext = false;
            for (JsonElement el : jvmArgs) {
                if (el.isJsonPrimitive()) {
                    String originalArg = el.getAsString();
                    if (skipNext) {
                        skipNext = false;
                        continue;
                    }
                    if (originalArg.equals("-cp")) {
                        skipNext = true;
                        continue;
                    }

                    String arg = originalArg
                            .replace("${library_directory}", gameDir.resolve("libraries").toAbsolutePath().toString())
                            .replace("${classpath_separator}", File.pathSeparator)
                            .replace("{classpath_separator}", File.pathSeparator)
                            .replace("${natives_directory}", nativesDir.toAbsolutePath().toString())
                            .replace("${launcher_name}", "Scadicat")
                            .replace("${launcher_version}", "1.0")
                            .replace("${version_name}", versionName);
                    cmd.add(arg);
                } else if (el.isJsonObject()) {
                    JsonObject obj = el.getAsJsonObject();
                    if (!checkRules(obj)) continue;
                    if (obj.has("value")) {
                        JsonElement val = obj.get("value");
                        if (val.isJsonPrimitive()) {
                            String arg = val.getAsString()
                                    .replace("${library_directory}", gameDir.resolve("libraries").toAbsolutePath().toString())
                                    .replace("${classpath_separator}", File.pathSeparator)
                                    .replace("{classpath_separator}", File.pathSeparator)
                                    .replace("${natives_directory}", nativesDir.toAbsolutePath().toString())
                                    .replace("${launcher_name}", "Scadicat")
                                    .replace("${launcher_version}", "1.0")
                                    .replace("${version_name}", versionName);
                            cmd.add(arg);
                        } else if (val.isJsonArray()) {
                            for (JsonElement v : val.getAsJsonArray()) {
                                String arg = v.getAsString()
                                        .replace("${library_directory}", gameDir.resolve("libraries").toAbsolutePath().toString())
                                        .replace("${classpath_separator}", File.pathSeparator)
                                        .replace("{classpath_separator}", File.pathSeparator)
                                        .replace("${natives_directory}", nativesDir.toAbsolutePath().toString())
                                        .replace("${launcher_name}", "Scadicat")
                                        .replace("${launcher_version}", "1.0")
                                        .replace("${version_name}", versionName);
                                cmd.add(arg);
                            }
                        }
                    }
                }
            }
        }
    }

    private static void addGameArgs(JsonObject json, List<String> args, String nickname, String version, Path gameDir, String assetsIndex) {
        if (json.has("arguments") && json.getAsJsonObject("arguments").has("game")) {
            for (JsonElement el : json.getAsJsonObject("arguments").getAsJsonArray("game")) {
                if (el.isJsonPrimitive()) {
                    args.add(replacePlaceholders(el.getAsString(), nickname, version, gameDir, assetsIndex));
                } else if (el.isJsonObject()) {
                    JsonObject obj = el.getAsJsonObject();
                    if (!checkRules(obj)) continue;
                    if (obj.has("value")) {
                        JsonElement val = obj.get("value");
                        if (val.isJsonPrimitive()) {
                            args.add(replacePlaceholders(val.getAsString(), nickname, version, gameDir, assetsIndex));
                        } else if (val.isJsonArray()) {
                            for (JsonElement v : val.getAsJsonArray()) {
                                args.add(replacePlaceholders(v.getAsString(), nickname, version, gameDir, assetsIndex));
                            }
                        }
                    }
                }
            }
        }
    }

    private static String replacePlaceholders(String arg, String nickname, String version, Path gameDir, String assetsIndex) {
        return arg
                .replace("${auth_player_name}", nickname)
                .replace("${version_name}", version)
                .replace("${game_directory}", gameDir.toAbsolutePath().toString())
                .replace("${assets_root}", gameDir.resolve("assets").toAbsolutePath().toString())
                .replace("${assets_index_name}", assetsIndex)
                .replace("${auth_uuid}", "00000000-0000-0000-0000-000000000000")
                .replace("${auth_access_token}", "0")
                .replace("${user_type}", "legacy")
                .replace("${version_type}", "release")
                .replace("${user_properties}", "{}")
                .replace("${resolution_width}", "854")
                .replace("${resolution_height}", "480");
    }
}