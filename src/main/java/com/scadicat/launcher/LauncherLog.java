package com.scadicat.launcher;

import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Captures launcher stdout/stderr from the earliest point in Main.main().
 * Output continues to the original console and is also appended to a persistent log.
 */
public final class LauncherLog {
    private static final Object OUTPUT_LOCK = new Object();
    private static volatile Path logFile;
    private static volatile boolean initialized;

    private LauncherLog() {}

    public static synchronized void initialize() {
        if (initialized) return;

        PrintStream originalOut = System.out;
        PrintStream originalErr = System.err;
        Path preferred = Paths.get("C:\\scadicat", "logs", "launcher.log");
        FileOutputStream fileStream;

        try {
            Files.createDirectories(preferred.getParent());
            fileStream = new FileOutputStream(preferred.toFile(), true);
            logFile = preferred;
        } catch (IOException firstError) {
            Path fallback = Paths.get(System.getProperty("user.home"), ".scadicat", "logs", "launcher.log");
            try {
                Files.createDirectories(fallback.getParent());
                fileStream = new FileOutputStream(fallback.toFile(), true);
                logFile = fallback;
                originalErr.println("[Scadicat] Не удалось писать лог в " + preferred
                        + "; используется резервная папка: " + fallback);
                firstError.printStackTrace(originalErr);
            } catch (IOException fallbackError) {
                originalErr.println("[Scadicat] Не удалось создать файл журнала.");
                firstError.printStackTrace(originalErr);
                fallbackError.printStackTrace(originalErr);
                initialized = true;
                return;
            }
        }

        System.setOut(new PrintStream(new TeeOutputStream(originalOut, fileStream), true, StandardCharsets.UTF_8));
        System.setErr(new PrintStream(new TeeOutputStream(originalErr, fileStream), true, StandardCharsets.UTF_8));
        initialized = true;

        String startedAt = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
        System.out.println();
        System.out.println("============================================================");
        System.out.println("Scadicat launcher session started: " + startedAt);
        System.out.println("Java: " + System.getProperty("java.version"));
        System.out.println("OS: " + System.getProperty("os.name") + " " + System.getProperty("os.arch"));
        System.out.println("Log file: " + logFile);
        System.out.println("============================================================");

        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            System.err.println("[UNCAUGHT] Поток " + thread.getName() + ": " + error);
            error.printStackTrace(System.err);
        });
    }

    public static Path getLogFile() {
        if (logFile == null) {
            return Paths.get(System.getProperty("user.home"), ".scadicat", "logs", "launcher.log");
        }
        return logFile;
    }

    /** Reads only the last part of the log, keeping the viewer responsive for large files. */
    public static String readRecentText(int maxBytes) {
        Path file = getLogFile();
        if (!Files.isRegularFile(file)) {
            return "Файл журнала пока не создан.\n";
        }

        int safeLimit = Math.max(4096, Math.min(maxBytes, 2 * 1024 * 1024));
        try (RandomAccessFile input = new RandomAccessFile(file.toFile(), "r")) {
            long length = input.length();
            long start = Math.max(0, length - safeLimit);
            input.seek(start);
            byte[] data = new byte[(int) (length - start)];
            input.readFully(data);

            String content = new String(data, StandardCharsets.UTF_8);
            if (start > 0) {
                int firstLine = content.indexOf('\n');
                content = firstLine >= 0 ? content.substring(firstLine + 1) : content;
                content = "[Показана последняя часть журнала; начало файла пропущено.]\n" + content;
            }
            return content;
        } catch (IOException ex) {
            return "Не удалось прочитать журнал: " + ex.getMessage() + "\n";
        }
    }

    private static final class TeeOutputStream extends OutputStream {
        private final OutputStream console;
        private final OutputStream file;

        private TeeOutputStream(OutputStream console, OutputStream file) {
            this.console = console;
            this.file = file;
        }

        @Override
        public void write(int value) throws IOException {
            synchronized (OUTPUT_LOCK) {
                try { console.write(value); } catch (IOException ignored) {}
                file.write(value);
            }
        }

        @Override
        public void write(byte[] data, int offset, int length) throws IOException {
            synchronized (OUTPUT_LOCK) {
                try { console.write(data, offset, length); } catch (IOException ignored) {}
                file.write(data, offset, length);
            }
        }

        @Override
        public void flush() throws IOException {
            synchronized (OUTPUT_LOCK) {
                try { console.flush(); } catch (IOException ignored) {}
                file.flush();
            }
        }
    }
}
