package org.hospital;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.image.BufferedImage;
import java.lang.reflect.*;
import java.nio.file.*;
import java.util.concurrent.*;
import javafx.application.Platform;
import javafx.scene.image.WritableImage;
import javafx.stage.Stage;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.*;

class UiSmokeTest {
  static void fx(Runnable action) throws Exception {
    var future = new CompletableFuture<Void>();
    Platform.runLater(
        () -> {
          try {
            action.run();
            future.complete(null);
          } catch (Throwable e) {
            future.completeExceptionally(e);
          }
        });
    future.get(15, TimeUnit.SECONDS);
  }

  @Test
  void allScreensRenderWithData() throws Exception {
    CountDownLatch initialized = new CountDownLatch(1);
    Platform.startup(initialized::countDown);
    assertTrue(initialized.await(15, TimeUnit.SECONDS));
    Platform.setImplicitExit(false);
    // A new demonstration database configured the way the packaged application configures it.
    Path folder = Files.createTempDirectory("hospital-ui");
    Path config = folder.resolve("config/database.properties");
    Files.createDirectories(config.getParent());
    Files.writeString(
        config,
        "database.file=../data/HospitalMedicine.db\ndatabase.demo=true\nbackup.directory=../backups\n");
    String previousConfig = System.setProperty("hospital.config", config.toString());
    Database.ConnectionFactory demoFactory = Database.configured();
    try (var c = demoFactory.open()) {
      Database.update(c, "UPDATE app_user SET must_change=0 WHERE username='sysadmin'");
    }
    StockService stockService = new StockService(demoFactory);
    stockService.login("sysadmin", "DemoHospital2026!");
    HospitalApp app = new HospitalApp();
    Stage[] stage = {null};
    Field service = HospitalApp.class.getDeclaredField("service");
    service.setAccessible(true);
    Method main = HospitalApp.class.getDeclaredMethod("main");
    main.setAccessible(true);
    Method show = HospitalApp.class.getDeclaredMethod("show", String.class);
    show.setAccessible(true);
    Method setup = HospitalApp.class.getDeclaredMethod("setup");
    setup.setAccessible(true);
    Field busy = HospitalApp.class.getDeclaredField("busy");
    busy.setAccessible(true);
    Path screenshots = Path.of("target/ui-screenshots");
    Files.createDirectories(screenshots);
    fx(
        () -> {
          stage[0] = new Stage();
          app.start(stage[0]);
        });
    awaitIdle(app, busy);
    fx(
        () -> {
          assertNotNull(stage[0].getScene().getRoot().lookup(".heading"));
          capture(stage[0], screenshots.resolve("login.png"));
          try {
            setup.invoke(app);
            capture(stage[0], screenshots.resolve("first-run-setup.png"));
            service.set(app, stockService);
            main.invoke(app);
          } catch (Exception e) {
            throw new RuntimeException(e);
          }
        });
    try {
      for (String name :
          new String[] {
            "Overview",
            "Medicines",
            "Batches",
            "Receive stock",
            "Issue medicine",
            "Requisitions",
            "Suppliers",
            "Movement history",
            "Stock counts",
            "Reports",
            "Users & audit",
            "Database backup"
          }) {
        awaitIdle(app, busy);
        fx(
            () -> {
              try {
                show.invoke(app, name);
              } catch (Exception e) {
                throw new RuntimeException(e);
              }
            });
        awaitIdle(app, busy);
        if (name.equals("Overview")) {
          Field refreshAction = HospitalApp.class.getDeclaredField("refreshAction");
          refreshAction.setAccessible(true);
          Field automatic = HospitalApp.class.getDeclaredField("automaticRefresh");
          automatic.setAccessible(true);
          Field content = HospitalApp.class.getDeclaredField("content"); content.setAccessible(true);
          Object[] original = {null};
          fx(() -> { try { original[0] = content.get(app); } catch (Exception e) { throw new RuntimeException(e); } });
          for (int repetition = 0; repetition < 12; repetition++) {
            fx(() -> { try { automatic.setBoolean(app, true); ((Runnable) refreshAction.get(app)).run(); automatic.setBoolean(app, false); } catch (Exception e) { throw new RuntimeException(e); } });
            awaitIdle(app, busy);
            fx(() -> { try { assertSame(original[0], content.get(app), "Refresh must keep the existing view"); assertEquals(6, ((javafx.scene.layout.VBox) original[0]).getChildren().size(), "Refresh must not duplicate controls"); assertTrue(stage[0].isShowing()); } catch (Exception e) { throw new RuntimeException(e); } });
          }
          Field factory = StockService.class.getDeclaredField("factory"); factory.setAccessible(true);
          Object originalFactory = factory.get(stockService);
          try {
            factory.set(stockService, (Database.ConnectionFactory) () -> { throw new java.sql.SQLException("Simulated connection loss", "08S01"); });
            fx(() -> { try { automatic.setBoolean(app, true); ((Runnable) refreshAction.get(app)).run(); automatic.setBoolean(app, false); } catch (Exception e) { throw new RuntimeException(e); } });
            awaitIdle(app, busy);
            fx(() -> { assertTrue(stage[0].isShowing()); assertTrue(((javafx.scene.control.Label) stage[0].getScene().getRoot().lookup(".status")).getText().contains("temporarily unavailable")); assertEquals(1, javafx.stage.Window.getWindows().stream().filter(javafx.stage.Window::isShowing).count(), "Background failure must not open a modal"); });
          } finally { factory.set(stockService, originalFactory); }
          fx(() -> { try { automatic.setBoolean(app, true); ((Runnable) refreshAction.get(app)).run(); automatic.setBoolean(app, false); } catch (Exception e) { throw new RuntimeException(e); } });
          awaitIdle(app, busy);
          fx(() -> { assertTrue(((javafx.scene.control.Label) stage[0].getScene().getRoot().lookup(".status")).getText().startsWith("Up to date")); });
        }
        fx(
            () -> {
              stage[0].getScene().getRoot().applyCss();
              stage[0].getScene().getRoot().layout();
              assertNotNull(stage[0].getScene().getRoot().lookup(".heading"));
              var visual = javafx.stage.Screen.getPrimary().getVisualBounds();
              assertTrue(stage[0].getWidth() <= visual.getWidth(), "Window width must fit visual screen");
              assertTrue(stage[0].getHeight() <= visual.getHeight(), "Window height must fit visual screen");
              assertTrue(stage[0].isResizable());
              System.out.println("LAYOUT " + name + " stage=" + stage[0].getWidth() + "x" + stage[0].getHeight() + " scene=" + stage[0].getScene().getWidth() + "x" + stage[0].getScene().getHeight() + " output=" + stage[0].getOutputScaleX() + "," + stage[0].getOutputScaleY());
              assertTrue(stage[0].getScene().getWidth() <= stage[0].getWidth(), "Scene must fit the window width");
              assertTrue(stage[0].getScene().getHeight() <= stage[0].getHeight(), "Scene must fit the window height");
              assertEquals(javafx.stage.StageStyle.DECORATED, stage[0].getStyle());
              assertTrue(stage[0].getScene().getRoot().lookupAll(".scroll-pane").size() > 0, "Overflow must remain scrollable");
              capture(
                  stage[0],
                  screenshots.resolve(
                      name.toLowerCase().replace(' ', '-').replace('&', '-') + ".png"));
            });
      }
      fx(() -> {
        try {
          Method formMethod = HospitalApp.class.getDeclaredMethod("form"); formMethod.setAccessible(true);
          Method fieldMethod = HospitalApp.class.getDeclaredMethod("field", javafx.scene.layout.GridPane.class, int.class, String.class, javafx.scene.Node.class); fieldMethod.setAccessible(true);
          var passwordForm = (javafx.scene.layout.GridPane) formMethod.invoke(app);
          for (int row = 0; row < 3; row++) fieldMethod.invoke(app, passwordForm, row, new String[]{"Current password", "New password", "Confirm password"}[row], new javafx.scene.control.PasswordField());
          Method dialogMethod = HospitalApp.class.getDeclaredMethod("dialog", String.class, javafx.scene.Node.class); dialogMethod.setAccessible(true);
          var dialog = (javafx.scene.control.Dialog<?>) dialogMethod.invoke(app, "Change password", passwordForm);
          dialog.show();
          Stage dialogStage = (Stage) dialog.getDialogPane().getScene().getWindow();
          dialog.getDialogPane().applyCss(); dialog.getDialogPane().layout();
          var visual = javafx.stage.Screen.getPrimary().getVisualBounds();
          assertTrue(dialogStage.getWidth() <= visual.getWidth());
          assertTrue(dialogStage.getHeight() <= visual.getHeight());
          var button = dialog.getDialogPane().lookupButton(javafx.scene.control.ButtonType.OK);
          var buttonBounds = button.localToScene(button.getBoundsInLocal());
          assertTrue(buttonBounds.getMaxY() <= dialogStage.getScene().getHeight(), "Bottom dialog button must be reachable");
          capture(dialogStage, screenshots.resolve("change-password.png"));
          dialog.close();
        } catch (Exception e) { throw new RuntimeException(e); }
      });
    } finally {
      fx(
          () -> {
            app.stop();
            stage[0].close();
          });
      if (previousConfig == null) System.clearProperty("hospital.config");
      else System.setProperty("hospital.config", previousConfig);
    }
  }

  static void awaitIdle(HospitalApp app, Field busy) throws Exception {
    for (int i = 0; i < 100; i++) {
      boolean[] value = {true};
      fx(
          () -> {
            try {
              value[0] = busy.getBoolean(app);
            } catch (Exception e) {
              throw new RuntimeException(e);
            }
          });
      if (!value[0]) return;
      Thread.sleep(50);
    }
    fail("UI task did not finish");
  }

  static void capture(Stage stage, Path path) {
    try {
      stage.getScene().getRoot().applyCss();
      stage.getScene().getRoot().layout();
      // Scene snapshots otherwise remeasure a Scene constructed without explicit dimensions.
      // Fix the root preference to the current viewport while capturing, then restore it.
      javafx.scene.layout.Region root = (javafx.scene.layout.Region) stage.getScene().getRoot();
      double oldWidth = root.getPrefWidth(), oldHeight = root.getPrefHeight();
      root.setPrefSize(stage.getScene().getWidth(), stage.getScene().getHeight());
      WritableImage image;
      try { image = stage.getScene().snapshot(null); }
      finally { root.setPrefSize(oldWidth, oldHeight); }
      BufferedImage output =
          new BufferedImage(
              (int) image.getWidth(), (int) image.getHeight(), BufferedImage.TYPE_INT_ARGB);
      for (int y = 0; y < output.getHeight(); y++)
        for (int x = 0; x < output.getWidth(); x++)
          output.setRGB(x, y, image.getPixelReader().getArgb(x, y));
      ImageIO.write(output, "png", path.toFile());
    } catch (Exception e) {
      throw new RuntimeException(e);
    }
  }
}
