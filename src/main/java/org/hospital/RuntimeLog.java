package org.hospital;

import java.nio.file.*;
import java.util.logging.*;

final class RuntimeLog {
  private static final Logger LOG = Logger.getLogger("HospitalMedicine");
  private static boolean installed;
  static synchronized void install() {
    if (installed) return;
    installed = true;
    try {
      Path folder = Path.of(System.getenv().getOrDefault("LOCALAPPDATA", System.getProperty("user.home")), "HospitalMedicine", "logs");
      Files.createDirectories(folder);
      FileHandler handler = new FileHandler(folder.resolve("app.log").toString(), 5_000_000, 1, true);
      handler.setFormatter(new SimpleFormatter());
      LOG.addHandler(handler);
      LOG.setUseParentHandlers(false);
    } catch (Exception error) { LOG.log(Level.SEVERE, "Cannot create persistent log", error); }
    Thread.setDefaultUncaughtExceptionHandler((thread, error) -> failure("Uncaught exception on " + thread.getName(), error));
    Runtime.getRuntime().addShutdownHook(new Thread(() -> info("JVM_SHUTDOWN"), "hospital-shutdown-log"));
    info("APPLICATION_START Java=" + System.getProperty("java.version"));
  }
  static void info(String message) { LOG.info(message); }
  static void failure(String message, Throwable error) { LOG.log(Level.SEVERE, message, error); }
}
