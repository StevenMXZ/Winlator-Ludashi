package com.winlator.cmod.core;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import androidx.preference.PreferenceManager;

import com.winlator.cmod.widget.LogView;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.io.InputStreamReader;

public final class WinlatorLogcatLogger implements Callback<String> {
    private static final String TAG = "WinlatorLogcatLogger";

    private static WinlatorLogcatLogger activeLogger;
    private static boolean activeIsAppSession;

    private final File outputFile;
    private final Object writerLock = new Object();
    private volatile boolean running;
    private java.lang.Process logcatProcess;
    private Thread workerThread;
    private BufferedWriter writer;

    public WinlatorLogcatLogger(File outputFile) {
        this.outputFile = outputFile;
    }

    public static synchronized void syncAppSession(Context context) {
        if (context == null) return;
        Context appContext = context.getApplicationContext();
        SharedPreferences preferences = PreferenceManager.getDefaultSharedPreferences(appContext);
        boolean enabled = preferences.getBoolean("enable_winlator_logs", false);

        if (enabled) {
            if (activeLogger == null) {
                WinlatorLogcatLogger logger = new WinlatorLogcatLogger(LogView.getUiWinlatorLogFile(appContext));
                activeLogger = logger;
                activeIsAppSession = true;
                logger.start();
            }
        } else if (activeLogger != null && activeIsAppSession) {
            WinlatorLogcatLogger logger = activeLogger;
            activeLogger = null;
            activeIsAppSession = false;
            logger.stop();
        }
    }

    public static synchronized WinlatorLogcatLogger startGameSession(Context context) {
        if (activeLogger != null) {
            activeLogger.stop();
            activeLogger = null;
            activeIsAppSession = false;
        }
        WinlatorLogcatLogger logger = new WinlatorLogcatLogger(LogView.getWinlatorLogFile(context));
        activeLogger = logger;
        activeIsAppSession = false;
        logger.start();
        return logger;
    }

    public static synchronized void stopGameSession(WinlatorLogcatLogger logger, Context context) {
        if (logger != null) {
            logger.stop();
            if (activeLogger == logger) {
                activeLogger = null;
                activeIsAppSession = false;
            }
        }
        if (context != null) {
            syncAppSession(context);
        }
    }

    public synchronized void start() {
        if (running) return;

        File parent = outputFile.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            Log.e(TAG, "Unable to create log directory: " + parent);
            return;
        }

        try {
            synchronized (writerLock) {
                writer = new BufferedWriter(new FileWriter(outputFile, true));
                writer.write("\n===== Winlator log session started =====");
                writer.newLine();
                writer.write("uid=" + android.os.Process.myUid()
                        + " pid=" + android.os.Process.myPid());
                writer.newLine();
                writer.flush();
            }
        } catch (IOException e) {
            Log.e(TAG, "Unable to open Winlator log file: " + outputFile, e);
            return;
        }

        running = true;
        workerThread = new Thread(this::captureLoop, "WinlatorLogcat");
        workerThread.setDaemon(true);
        workerThread.start();
    }

    private void captureLoop() {
        try {
            int result = runLogcat("--uid=" + android.os.Process.myUid());

            if (running && result != 0) {
                writeLine("===== UID logcat filter unavailable; falling back to app process =====");
                runLogcat("--pid=" + android.os.Process.myPid());
            }
        } catch (IOException e) {
            Log.e(TAG, "Unable to capture Winlator logcat: " + outputFile, e);
        } finally {
            closeWriter();
            synchronized (this) {
                logcatProcess = null;
                workerThread = null;
                running = false;
            }
        }
    }

    private int runLogcat(String processFilter) throws IOException {
        ProcessBuilder builder = new ProcessBuilder(
                "/system/bin/logcat",
                "-b", "all",
                processFilter,
                "-v", "threadtime",
                "-T", "1"
        );
        builder.redirectErrorStream(true);

        java.lang.Process process = builder.start();
        synchronized (this) {
            if (!running) {
                process.destroy();
                return 0;
            }
            logcatProcess = process;
        }

        try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
            String line;
            while (running && (line = reader.readLine()) != null) {
                writeLine(line);
            }
        }

        if (!running) {
            process.destroy();
            return 0;
        }

        try {
            return process.waitFor();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return 0;
        } finally {
            synchronized (this) {
                if (logcatProcess == process) logcatProcess = null;
            }
        }
    }

    @Override
    public void call(String line) {
        if (running && line != null) writeLine("[process] " + line);
    }

    private void writeLine(String line) {
        synchronized (writerLock) {
            if (writer == null) return;
            try {
                writer.write(line);
                writer.newLine();
                writer.flush();
            } catch (IOException e) {
                Log.e(TAG, "Unable to append Winlator log line", e);
            }
        }
    }

    private void closeWriter() {
        synchronized (writerLock) {
            if (writer == null) return;
            try {
                writer.flush();
                writer.close();
            } catch (IOException e) {
                Log.e(TAG, "Unable to close Winlator log file", e);
            } finally {
                writer = null;
            }
        }
    }

    public synchronized void stop() {
        if (!running) {
            closeWriter();
            return;
        }
        running = false;

        if (logcatProcess != null) {
            logcatProcess.destroy();
            logcatProcess = null;
        }

        if (workerThread != null) {
            workerThread.interrupt();
        }
    }
}
