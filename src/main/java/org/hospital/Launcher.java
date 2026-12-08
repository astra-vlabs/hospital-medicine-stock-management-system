package org.hospital;

public final class Launcher {
  public static void main(String[] args) {
    if (args.length == 2 && args[0].equals("--self-test")) {
      try {
        Class.forName("javafx.application.Application");
        try (var pdf = new org.apache.pdfbox.pdmodel.PDDocument();
            var connection = Database.configured().open()) {
          var rows = Database.query(connection, "SELECT COUNT(*) AS medicines FROM medicine");
          java.nio.file.Files.writeString(
              java.nio.file.Path.of(args[1]),
              "PASS\nJava: "
                  + System.getProperty("java.version")
                  + "\nJavaFX and PDF libraries loaded\nDatabase: "
                  + connection.getMetaData().getDatabaseProductName()
                  + " "
                  + connection.getMetaData().getDatabaseProductVersion()
                  + "\nDatabase file: "
                  + Database.settings().databaseFile()
                  + "\nMedicine records: "
                  + rows.get(0).get("medicines")
                  + "\n");
        }
      } catch (Exception exception) {
        try {
          java.nio.file.Files.writeString(
              java.nio.file.Path.of(args[1]),
              "FAIL: " + exception.getClass().getSimpleName() + ": " + exception.getMessage() + "\n");
        } catch (java.io.IOException ignored) {
        }
        System.exit(1);
      }
      return;
    }
    HospitalApp.main(args);
  }
}
