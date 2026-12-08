package org.hospital;

import static org.hospital.Domain.*;

import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import javafx.animation.*;
import javafx.application.*;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.concurrent.Task;
import javafx.geometry.*;
import javafx.scene.*;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.*;
import javafx.util.Duration;

public final class HospitalApp extends Application {
  private Stage stage;
  private StockService service;
  private BorderPane shell;
  private VBox content;
  private Label status;
  private String page = "Overview";
  private final ExecutorService worker =
      Executors.newSingleThreadExecutor(
          r -> {
            Thread t = new Thread(r, "hospital-database");
            t.setDaemon(true);
            return t;
          });
  private Timeline refresh;
  private boolean busy;
  private boolean automaticRefresh;
  private Runnable refreshAction;
  private int viewVersion;
  private boolean closing;
  private java.util.function.Consumer<List<Map<String, Object>>> refreshRows;
  private List<Map<String, Object>> visibleRows = new ArrayList<>();
  private final List<Button> controls = new ArrayList<>();

  @FunctionalInterface
  private interface Job<T> {
    T run() throws Exception;
  }

  private <T> void async(Job<T> job, java.util.function.Consumer<T> success) {
    if (busy) return;
    final boolean background = automaticRefresh;
    final int version = viewVersion;
    busy = true;
    if (!background) controls.forEach(b -> b.setDisable(true));
    if (status != null) status.setText("Working…");
    Task<T> t =
        new Task<>() {
          protected T call() throws Exception {
            return job.run();
          }
        };
    t.setOnSucceeded(
        e -> {
          busy = false;
          controls.forEach(b -> b.setDisable(false));
          if (status != null) status.setText("Up to date • " + LocalTime.now().withNano(0));
          try {
            if (!closing && version == viewVersion) { success.accept(t.getValue()); if (content != null) wrapLabels(content); }
          } catch (Exception ex) {
            error(ex);
          }
        });
    t.setOnFailed(
        e -> {
          busy = false;
          controls.forEach(b -> b.setDisable(false));
          if (status != null) status.setText("Action could not be completed");
          RuntimeLog.failure("Database task failed; background=" + background, t.getException());
          if (background) {
            if (status != null) status.setText("Database temporarily unavailable • retrying automatically");
          } else error(t.getException());
        });
    t.setOnCancelled(e -> { busy = false; controls.forEach(b -> b.setDisable(false)); });
    try { worker.submit(t); }
    catch (RejectedExecutionException ex) { busy = false; if (!closing) error(ex); }
  }

  private void error(Throwable e) {
    RuntimeLog.failure("User action failed", e);
    String message;
    if (e instanceof IllegalArgumentException || e instanceof SecurityException)
      message = e.getMessage();
    else if (e instanceof java.sql.SQLException sql
        && Objects.toString(sql.getMessage(), "").contains("UNIQUE constraint failed"))
      message =
          "This record already exists. Check its code, batch number, username, delivery note or"
              + " issue reference.";
    else if (e instanceof java.sql.SQLException sql
        && Objects.toString(sql.getMessage(), "").contains("SQLITE_BUSY"))
      message =
          "Another user was saving at the same moment. Wait a few seconds and retry; nothing was"
              + " saved.";
    else
      message =
          "Unable to complete this action. Check that the database file and its folder are"
              + " available, then retry. Your transaction was not confirmed.";
    Alert alert = new Alert(Alert.AlertType.ERROR, message, ButtonType.OK);
    alert.initOwner(stage);
    alert.show();
  }

  private void info(String message) {
    Alert alert = new Alert(Alert.AlertType.INFORMATION, message, ButtonType.OK);
    alert.initOwner(stage);
    alert.show();
  }

  public void start(Stage stage) {
    this.stage = stage;
    stage.setTitle("Hospital Medicine • Pharmacy Operations");
    RuntimeLog.install();
    Thread.currentThread().setUncaughtExceptionHandler((thread, error) -> RuntimeLog.failure("JavaFX uncaught exception", error));
    Platform.setImplicitExit(false);
    Rectangle2D bounds = Screen.getPrimary().getVisualBounds();
    stage.setMinWidth(Math.min(640, bounds.getWidth() - 24));
    stage.setMinHeight(Math.min(360, bounds.getHeight() - 24));
    stage.setWidth(Math.min(1280, bounds.getWidth() - 24));
    stage.setHeight(Math.min(820, bounds.getHeight() - 24));
    stage.setX(bounds.getMinX() + (bounds.getWidth() - stage.getWidth()) / 2);
    stage.setY(bounds.getMinY() + (bounds.getHeight() - stage.getHeight()) / 2);
    stage.setResizable(true);
    RuntimeLog.info("SCREEN visual=" + bounds + " dpi=" + Screen.getPrimary().getDpi());
    stage.setOnCloseRequest(e -> { closing = true; RuntimeLog.info("USER_CLOSE requested"); stop(); Platform.exit(); });
    login();
    stage.show();
  }

  private void scene(Parent root) {
    Scene scene = new Scene(root);
    scene
        .getStylesheets()
        .add(Objects.requireNonNull(getClass().getResource("/hospital.css")).toExternalForm());
    stage.setScene(scene);
  }

  private void wrapLabels(Parent parent) {
    for (Node child : parent.getChildrenUnmodifiable()) {
      if (child instanceof Label label && !(child instanceof TableCell)) {
        label.setWrapText(true);
        label.setMinWidth(0);
      }
      if (child instanceof Parent nested) wrapLabels(nested);
    }
  }

  private Label heading(String text) {
    Label label = new Label(text);
    label.getStyleClass().add("heading");
    return label;
  }

  private Button button(String text, Runnable action) {
    Button b = new Button(text);
    b.setOnAction(
        e -> {
          try {
            action.run();
          } catch (Exception ex) {
            error(ex);
          }
        });
    controls.add(b);
    return b;
  }

  private void resetView() {
    if (refresh != null) refresh.stop();
    refreshAction = null;
    viewVersion++;
    controls.clear();
  }

  private VBox entryCard(String eyebrow, String title, String text, Node... inputs) {
    Label intro = new Label(eyebrow);
    intro.getStyleClass().add("eyebrow");
    VBox card = new VBox(16, intro, heading(title), new Label(text));
    card.getChildren().addAll(inputs);
    card.setMaxWidth(430);
    card.getStyleClass().add("card");
    return card;
  }

  private void entryScene(VBox card) {
    VBox root = new VBox(18, card);
    root.setAlignment(Pos.CENTER);
    root.getStyleClass().add("login");
    root.setPadding(new Insets(16));
    ScrollPane scroll = new ScrollPane(root);
    scroll.setFitToWidth(true);
    scroll.setFitToHeight(true);
    scene(scroll);
    wrapLabels(card);
  }

  private void login() {
    resetView();
    TextField user = new TextField();
    user.setPromptText("Username");
    PasswordField password = new PasswordField();
    password.setPromptText("Password");
    VBox card =
        entryCard(
            "PHARMACY & STORES  /  SECURE ACCESS",
            "Hospital Medicine",
            "Sign in to manage medicine stock safely.",
            user,
            password);
    Button sign =
        button(
            "Sign in",
            () -> {
                String usernameValue = user.getText();
                String passwordValue = password.getText();
                async(
                    () -> {
                      service = new StockService(Database.configured());
                      return service.login(usernameValue, passwordValue);
                    },
                    u -> {
                      password.clear();
                      if (u.mustChange()) passwordChange(true);
                      else main();
                    });
            });
    sign.setMaxWidth(Double.MAX_VALUE);
    sign.getStyleClass().add("primary");
    password.setOnAction(e -> sign.fire());
    card.getChildren().addAll(sign, new Label("Contact your system administrator for access."));
    entryScene(card);
    // Opening the database also creates it on first launch; with no accounts, ask for the first
    // System Administrator instead of showing a sign-in nobody can use.
    async(() -> StockService.setupRequired(Database.configured()), required -> {
      if (required) setup();
    });
  }

  private void setup() {
    resetView();
    TextField user = new TextField();
    user.setPromptText("Administrator username");
    PasswordField password = new PasswordField(), confirm = new PasswordField();
    password.setPromptText("Password: 12+ characters, upper and lower case, a number");
    confirm.setPromptText("Confirm password");
    VBox card =
        entryCard(
            "FIRST-TIME SETUP",
            "Create the administrator",
            "This database has no accounts yet. Create the System Administrator account, then sign"
                + " in with it to add staff accounts.",
            user,
            password,
            confirm);
    Button create =
        button(
            "Create administrator account",
            () -> {
              if (!password.getText().equals(confirm.getText()))
                throw new IllegalArgumentException("Passwords do not match.");
              String usernameValue = user.getText(), passwordValue = password.getText();
              async(
                  () -> {
                    new StockService(Database.configured())
                        .createFirstAdministrator(usernameValue, passwordValue);
                    return true;
                  },
                  x -> {
                    login();
                    info("Administrator account created. Sign in to continue.");
                  });
            });
    create.setMaxWidth(Double.MAX_VALUE);
    create.getStyleClass().add("primary");
    confirm.setOnAction(e -> create.fire());
    card.getChildren().add(create);
    entryScene(card);
  }

  private void passwordChange(boolean required) {
    PasswordField current = new PasswordField(),
        next = new PasswordField(),
        confirm = new PasswordField();
    GridPane form = form();
    field(form, 0, "Current password", current);
    field(form, 1, "New password", next);
    field(form, 2, "Confirm password", confirm);
    Dialog<ButtonType> d = dialog("Change password", form);
    if (d.showAndWait().orElse(ButtonType.CANCEL) == ButtonType.OK) {
      if (!next.getText().equals(confirm.getText())) {
        error(new IllegalArgumentException("Passwords do not match."));
        if (required) passwordChange(true);
        return;
      }
      String currentValue = current.getText(), nextValue = next.getText();
      async(
          () -> {
            service.changePassword(currentValue, nextValue);
            return true;
          },
          x -> main());
    } else if (required) {
      service.logout();
      login();
    }
  }

  private void main() {
    if (refresh != null) refresh.stop();
    controls.clear();
    shell = new BorderPane();
    VBox nav = new VBox(9);
    nav.getStyleClass().add("sidebar");
    Label logo = new Label("✚  Hospital\n     Medicine");
    logo.getStyleClass().add("brand");
    nav.getChildren().addAll(logo, new Label("PHARMACY OPERATIONS"));
    addNav(nav, "Overview", Permission.VIEW);
    addNav(nav, "Medicines", Permission.VIEW);
    addNav(nav, "Batches", Permission.VIEW);
    addNav(nav, "Receive stock", Permission.RECEIVE);
    addNav(nav, "Issue medicine", Permission.ISSUE);
    addNav(nav, "Requisitions", Permission.REQUISITION);
    addNav(nav, "Suppliers", Permission.VIEW);
    addNav(nav, "Movement history", Permission.VIEW);
    addNav(nav, "Stock counts", Permission.COUNT);
    addNav(nav, "Reports", Permission.REPORT);
    addNav(nav, "Users & audit", Permission.USERS);
    addNav(nav, "Database backup", Permission.BACKUP);
    VBox footer =
        new VBox(
            8,
            new Label(
                service.user().username() + "\n" + service.user().role().name().replace('_', ' ')),
            button("Change password", () -> passwordChange(false)),
            button(
                "Sign out",
                () -> {
                  service.logout();
                  login();
                }));
    footer.getStyleClass().add("sidebar");
    footer.setPadding(new Insets(12, 15, 15, 15));
    nav.setPrefWidth(223);
    ScrollPane navigation = new ScrollPane(nav);
    navigation.setFitToWidth(true);
    navigation.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
    navigation.getStyleClass().add("navigation-scroll");
    BorderPane sidebar = new BorderPane();
    sidebar.setCenter(navigation);
    sidebar.setBottom(footer);
    sidebar.setPrefWidth(225);
    shell.setLeft(sidebar);
    status = new Label("Connecting…");
    status.getStyleClass().add("status");
    shell.setBottom(status);
    scene(shell);
    show("Overview");
    refresh =
        new Timeline(
            new KeyFrame(
                Duration.seconds(15),
                e -> {
                  if (!busy && refreshAction != null && !closing) {
                    automaticRefresh = true;
                    try { refreshAction.run(); }
                    catch (Throwable ex) { RuntimeLog.failure("Refresh scheduling failed", ex); }
                    finally { automaticRefresh = false; }
                  }
                }));
    refresh.setCycleCount(Timeline.INDEFINITE);
    refresh.play();
  }

  private void addNav(VBox nav, String title, Permission p) {
    if (allowed(service.user().role(), p)) {
      Button b = button(title, () -> show(title));
      b.getStyleClass().add("nav");
      b.setMaxWidth(Double.MAX_VALUE);
      nav.getChildren().add(b);
    }
  }

  private void show(String title) {
    if (busy) return;
    viewVersion++;
    refreshAction = null;
    refreshRows = null;
    page = title;
    controls.stream()
        .filter(b -> b.getStyleClass().contains("nav"))
        .forEach(
            b -> {
              b.getStyleClass().remove("selected-nav");
              if (b.getText().equals(title)) b.getStyleClass().add("selected-nav");
            });
    content = new VBox(18);
    content.setPadding(new Insets(28));
    Label subtitle = new Label("Parirenyatwa Group of Hospitals  /  " + LocalDate.now());
    subtitle.getStyleClass().add("muted");
    content.getChildren().addAll(subtitle, heading(title));
    content.setMinWidth(0);
    ScrollPane scrolling = new ScrollPane(content);
    scrolling.setFitToWidth(true);
    shell.setCenter(scrolling);
    controls.removeIf(b -> b.getScene() != stage.getScene());
    switch (title) {
      case "Overview" -> overview();
      case "Medicines" -> medicines();
      case "Batches" -> { refreshAction = () -> async(service::batches, rows -> { if (refreshRows == null) display(rows); else refreshRows.accept(rows); }); refreshAction.run(); }
      case "Suppliers" -> suppliers();
      case "Receive stock" -> receipt();
      case "Issue medicine" -> issue();
      case "Requisitions" -> requisitions();
      case "Movement history" -> { refreshAction = () -> async(service::movements, rows -> { if (refreshRows == null) display(rows); else refreshRows.accept(rows); }); refreshAction.run(); }
      case "Stock counts" -> counts();
      case "Reports" -> reports();
      case "Users & audit" -> users();
      case "Database backup" -> backup();
      default -> throw new IllegalArgumentException("Unknown page");
    }
  }

  private void overview() {
    refreshAction = () -> async(
        () -> List.of(service.stock(), service.alerts()),
        data -> {
          var rows = data.get(0);
          var alerts = data.get(1);
          long units = rows.stream().mapToLong(r -> ((Number) r.get("available")).longValue()).sum();
          String[] values = { String.valueOf(rows.size()), String.format("%,d", units), String.valueOf(alerts.size()) };
          if (refreshRows == null) {
            FlowPane metrics = new FlowPane(18, 18,
                tile("Medicine catalogue", values[0]), tile("Available units", values[1]), tile("Needs attention", values[2]));
            content.getChildren().addAll(metrics, new Label("Live alerts - refreshed every 15 seconds"));
            display(alerts);
          } else {
            FlowPane metrics = (FlowPane) content.getChildren().get(2);
            for (int i = 0; i < values.length; i++) {
              Label label = (Label) ((VBox) metrics.getChildren().get(i)).getChildren().get(1);
              if (!label.getText().equals(values[i])) label.setText(values[i]);
            }
            refreshRows.accept(alerts);
          }
          RuntimeLog.info("REFRESH_OK Overview medicines=" + rows.size() + " alerts=" + alerts.size());
        });
    refreshAction.run();
  }

  private VBox tile(String title, String value) {
    Label big = heading(value);
    VBox box = new VBox(8, new Label(title), big);
    box.getStyleClass().add("card");
    box.setPrefWidth(260);
    return box;
  }

  private static String cell(Object value) {
    return value instanceof Boolean flag ? (flag ? "Yes" : "No") : Objects.toString(value, "");
  }

  private TableView<Map<String, Object>> table(List<Map<String, Object>> rows) {
    TableView<Map<String, Object>> table = new TableView<>();
    table.setMinWidth(0);
    table.setMinHeight(220);
    table.setPrefHeight(360);
    table.setColumnResizePolicy(TableView.UNCONSTRAINED_RESIZE_POLICY);
    table.setPlaceholder(new Label("No records to display"));
    table.setRowFactory(
        view ->
            new TableRow<>() {
              protected void updateItem(Map<String, Object> row, boolean empty) {
                super.updateItem(row, empty);
                getStyleClass().removeAll("alert-warning", "alert-danger");
                if (!empty && row != null) {
                  if ("EXPIRED / HOLD".equals(row.get("type"))) getStyleClass().add("alert-danger");
                  else if (Set.of("LOW STOCK", "EXPIRING")
                          .contains(Objects.toString(row.get("type"), ""))
                      || row.get("available") instanceof Number available
                          && row.get("reorder_level") instanceof Number level
                          && available.longValue() <= level.longValue())
                    getStyleClass().add("alert-warning");
                }
              }
            });
    if (!rows.isEmpty())
      for (String key : rows.get(0).keySet()) {
        TableColumn<Map<String, Object>, String> col = new TableColumn<>(key.replace('_', ' '));
        col.setCellValueFactory(
            v -> new SimpleStringProperty(cell(v.getValue().get(key))));
        int longest =
            Math.max(
                key.length(),
                rows.stream()
                    .mapToInt(r -> Objects.toString(r.get(key), "").length())
                    .max()
                    .orElse(10));
        col.setPrefWidth(Math.max(90, Math.min(300, longest * 7.5 + 24)));
        col.setCellFactory(
            column ->
                new TableCell<>() {
                  @Override
                  protected void updateItem(String value, boolean empty) {
                    super.updateItem(value, empty);
                    setText(empty ? null : value);
                    setTooltip(empty || value == null ? null : new Tooltip(value));
                  }
                });
        table.getColumns().add(col);
      }
    table.setItems(FXCollections.observableArrayList(rows));
    VBox.setVgrow(table, Priority.ALWAYS);
    return table;
  }

  private void display(List<Map<String, Object>> rows) {
    visibleRows = new ArrayList<>(rows);
    TextField search = new TextField();
    search.setPromptText("Search these records…");
    TableView<Map<String, Object>> t = table(rows);
    search
        .textProperty()
        .addListener(
            (o, a, b) ->
                t.setItems(
                    FXCollections.observableArrayList(
                        visibleRows.stream()
                            .filter(
                                r ->
                                    r.values().stream()
                                        .anyMatch(
                                            v ->
                                                Objects.toString(v, "")
                                                    .toLowerCase()
                                                    .contains(b.toLowerCase())))
                            .toList())));
    refreshRows = updated -> {
      var selected = t.getSelectionModel().getSelectedItem();
      visibleRows.clear(); visibleRows.addAll(updated);
      String filter = search.getText().toLowerCase();
      var filtered = visibleRows.stream().filter(r -> r.values().stream().anyMatch(v -> Objects.toString(v, "").toLowerCase().contains(filter))).toList();
      if (!t.getItems().equals(filtered)) t.getItems().setAll(filtered);
      if (selected != null) t.getSelectionModel().select(selected);
    };
    content.getChildren().addAll(search, t);
  }

  private GridPane form() {
    GridPane grid = new GridPane();
    grid.setHgap(16);
    grid.setVgap(14);
    grid.setPadding(new Insets(20));
    ColumnConstraints label = new ColumnConstraints(); label.setPercentWidth(30);
    ColumnConstraints input = new ColumnConstraints(); input.setPercentWidth(70);
    grid.getColumnConstraints().addAll(label, input);
    grid.getStyleClass().add("card");
    return grid;
  }

  private void field(GridPane grid, int row, String title, Node input) {
    Label label = new Label(title); label.setWrapText(true); grid.add(label, 0, row);
    grid.add(input, 1, row);
    if (input instanceof Region region) { region.setMinWidth(0); region.setMaxWidth(Double.MAX_VALUE); GridPane.setHgrow(region, Priority.ALWAYS); }
  }

  private Dialog<ButtonType> dialog(String title, Node form) {
    Dialog<ButtonType> d = new Dialog<>();
    d.initOwner(stage);
    d.setTitle(title);
    ScrollPane scrolling = new ScrollPane(form);
    scrolling.setFitToWidth(true);
    Rectangle2D bounds = Screen.getPrimary().getVisualBounds();
    scrolling.setPrefViewportWidth(Math.min(580, bounds.getWidth() - 80));
    scrolling.setMaxHeight(Math.max(180, bounds.getHeight() - 180));
    d.getDialogPane().setContent(scrolling);
    d.setResizable(true);
    d.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
    d.getDialogPane()
        .getStylesheets()
        .add(getClass().getResource("/hospital.css").toExternalForm());
    return d;
  }

  private int integer(TextField t) {
    try {
      return Integer.parseInt(t.getText().trim());
    } catch (NumberFormatException e) {
      throw new IllegalArgumentException("Enter a whole number within the supported range.");
    }
  }

  private int id(Map<String, Object> r) {
    if (r == null) throw new IllegalArgumentException("Select a record first.");
    return ((Number) r.get("id")).intValue();
  }

  private TextField text(Map<String, Object> r, String key) {
    return new TextField(r == null ? "" : Objects.toString(r.get(key), ""));
  }

  private boolean enabled(Map<String, Object> r) {
    Object value = r == null ? true : r.get("active");
    return Boolean.TRUE.equals(value) || value instanceof Number n && n.intValue() == 1;
  }

  private void medicines() {
    refreshAction = () -> async(
        service::stock,
        rows -> {
          if (refreshRows != null) { refreshRows.accept(rows); return; }
          visibleRows = new ArrayList<>(rows);
          TableView<Map<String, Object>> t = table(rows);
          if (allowed(service.user().role(), Permission.CATALOG))
            content
                .getChildren()
                .add(
                    new FlowPane(10,
                        10,
                        button("Add medicine", () -> medicineEdit(null)),
                        button(
                            "Edit selected",
                            () -> {
                              var row = t.getSelectionModel().getSelectedItem();
                              id(row);
                              medicineEdit(row);
                            })));
          TextField search = new TextField();
          search.setPromptText("Search by name or barcode / medicine code");
          search
              .textProperty()
              .addListener(
                  (o, a, b) ->
                      t.setItems(
                          FXCollections.observableArrayList(
                              visibleRows.stream()
                                  .filter(
                                      r ->
                                          (r.get("name") + " " + r.get("code"))
                                              .toLowerCase()
                                              .contains(b.toLowerCase()))
                                  .toList())));
          refreshRows = updated -> {
            var selected = t.getSelectionModel().getSelectedItem();
            visibleRows.clear(); visibleRows.addAll(updated);
            String filter = search.getText().toLowerCase();
            var filtered = visibleRows.stream().filter(r -> (r.get("name") + " " + r.get("code")).toLowerCase().contains(filter)).toList();
            if (!t.getItems().equals(filtered)) t.getItems().setAll(filtered);
            if (selected != null) t.getSelectionModel().select(selected);
          };
          content.getChildren().addAll(search, t);
        });
    refreshAction.run();
  }

  private void medicineEdit(Map<String, Object> r) {
    TextField code = text(r, "code"),
        name = text(r, "name"),
        unit = text(r, "unit"),
        reorder = text(r, "reorder_level");
    CheckBox active = new CheckBox("Active");
    active.setSelected(enabled(r));
    GridPane f = form();
    field(f, 0, "Medicine code / barcode", code);
    field(f, 1, "Medicine name", name);
    field(f, 2, "Unit", unit);
    field(f, 3, "Reorder level", reorder);
    field(f, 4, "Availability", active);
    if (dialog("Medicine", f).showAndWait().orElse(ButtonType.CANCEL) == ButtonType.OK) {
      int level = integer(reorder);
      async(
          () -> {
            service.saveMedicine(
                r == null ? null : id(r),
                code.getText(),
                name.getText(),
                unit.getText(),
                level,
                active.isSelected());
            return true;
          },
          x -> show(page));
    }
  }

  private void suppliers() {
    async(
        service::suppliers,
        rows -> {
          TableView<Map<String, Object>> t = table(rows);
          if (allowed(service.user().role(), Permission.CATALOG))
            content
                .getChildren()
                .add(
                    new FlowPane(10,
                        10,
                        button("Add supplier", () -> supplierEdit(null)),
                        button(
                            "Edit selected",
                            () -> {
                              var row = t.getSelectionModel().getSelectedItem();
                              id(row);
                              supplierEdit(row);
                            })));
          content.getChildren().add(t);
        });
  }

  private void supplierEdit(Map<String, Object> r) {
    TextField name = text(r, "name"),
        contact = text(r, "contact"),
        phone = text(r, "phone"),
        email = text(r, "email");
    CheckBox active = new CheckBox("Active");
    active.setSelected(enabled(r));
    GridPane f = form();
    field(f, 0, "Supplier name", name);
    field(f, 1, "Contact person", contact);
    field(f, 2, "Phone", phone);
    field(f, 3, "Email", email);
    field(f, 4, "Availability", active);
    if (dialog("Supplier", f).showAndWait().orElse(ButtonType.CANCEL) == ButtonType.OK)
      async(
          () -> {
            service.saveSupplier(
                r == null ? null : id(r),
                name.getText(),
                contact.getText(),
                phone.getText(),
                email.getText(),
                active.isSelected());
            return true;
          },
          x -> show(page));
  }

  private ComboBox<Map<String, Object>> choices(List<Map<String, Object>> rows, String label) {
    return choices(rows, r -> r.get("id") + " • " + r.get(label));
  }

  private ComboBox<Map<String, Object>> choices(
      List<Map<String, Object>> rows,
      java.util.function.Function<Map<String, Object>, String> label) {
    ComboBox<Map<String, Object>> c = new ComboBox<>(FXCollections.observableArrayList(rows));
    c.setConverter(
        new javafx.util.StringConverter<>() {
          public String toString(Map<String, Object> r) {
            return r == null ? "" : label.apply(r);
          }

          public Map<String, Object> fromString(String s) {
            return null;
          }
        });
    return c;
  }

  private List<Map<String, Object>> activeOnly(List<Map<String, Object>> rows) {
    return rows.stream().filter(this::enabled).toList();
  }

  private void receipt() {
    async(
        () -> List.of(service.stock(), service.suppliers(), service.requisitions()),
        data -> {
          ComboBox<Map<String, Object>> m = choices(activeOnly(data.get(0)), "name"),
              s = choices(activeOnly(data.get(1)), "name"),
              req =
                  choices(
                      data.get(2).stream()
                          .filter(
                              r ->
                                  Set.of("APPROVED", "ORDERED", "PARTIAL")
                                      .contains(r.get("status")))
                          .toList(),
                      r ->
                          "RQ "
                              + r.get("id")
                              + " • "
                              + r.get("medicine")
                              + " • "
                              + r.get("supplier")
                              + " • "
                              + r.get("delivered")
                              + " of "
                              + r.get("quantity")
                              + " delivered");
          TextField batch = new TextField(), q = new TextField(), note = new TextField();
          DatePicker expiry = new DatePicker(), received = new DatePicker(LocalDate.now());
          GridPane f = form();
          field(f, 0, "Medicine", m);
          field(f, 1, "Supplier", s);
          field(f, 2, "Batch number", batch);
          field(f, 3, "Quantity", q);
          field(f, 4, "Expiry date", expiry);
          field(f, 5, "Received date", received);
          field(f, 6, "Delivery note", note);
          field(f, 7, "Requisition (optional)", req);
          Label hint =
              new Label(
                  "One matching open requisition is selected automatically. Multiple matches"
                      + " require a selection.");
          hint.setWrapText(true);
          Button save =
              button(
                  "Record stock receipt",
                  () -> {
                    int med = id(m.getValue()), supplier = id(s.getValue()), qty = integer(q);
                    Integer request = req.getValue() == null ? null : id(req.getValue());
                    async(
                        () -> {
                          service.receive(
                              med,
                              supplier,
                              batch.getText(),
                              expiry.getValue(),
                              qty,
                              received.getValue(),
                              note.getText(),
                              request);
                          return true;
                        },
                        x -> {
                          info("Stock receipt recorded and balance updated.");
                          show(page);
                        });
                  });
          save.getStyleClass().add("primary");
          content
              .getChildren()
              .addAll(
                  f,
                  hint,
                  new FlowPane(10,
                      12,
                      save,
                      button("Clear", () -> show(page)),
                      button("Cancel", () -> show("Overview"))));
        });
  }

  private void issue() {
    async(
        service::stock,
        rows -> {
          ComboBox<Map<String, Object>> m = choices(activeOnly(rows), "name");
          Label balance = new Label("Select a medicine to see available stock.");
          m.valueProperty()
              .addListener(
                  (o, a, b) ->
                      balance.setText(
                          b == null
                              ? ""
                              : "Available: "
                                  + b.get("available")
                                  + " "
                                  + b.get("unit")
                                  + " | on hand: "
                                  + b.get("on_hand")));
          TextField q = new TextField(), ward = new TextField(), ref = new TextField();
          GridPane f = form();
          field(f, 0, "Medicine", m);
          field(f, 1, "Availability", balance);
          field(f, 2, "Quantity to issue", q);
          field(f, 3, "Requesting ward", ward);
          field(f, 4, "Issue reference", ref);
          field(f, 5, "Issued by", new Label(service.user().username()));
          Button issue =
              button(
                  "Review FEFO & issue",
                  () -> {
                    var medicine = m.getValue();
                    int med = id(medicine), qty = integer(q);
                    String wardValue = required(ward.getText(), "Requesting ward", 100),
                        refValue = required(ref.getText(), "Issue reference", 200);
                    async(
                        () -> service.describe(service.previewIssue(med, qty)),
                        plan -> {
                          Alert confirmation =
                              new Alert(
                                  Alert.AlertType.CONFIRMATION,
                                  "Issue "
                                      + qty
                                      + " "
                                      + medicine.get("unit")
                                      + " of "
                                      + medicine.get("name")
                                      + " to "
                                      + wardValue
                                      + " (reference "
                                      + refValue
                                      + ").\n\nFEFO batch allocation:\n"
                                      + String.join("\n", plan)
                                      + "\n\nConfirm issue?",
                                  ButtonType.OK,
                                  ButtonType.CANCEL);
                          confirmation.initOwner(stage);
                          confirmation.setHeaderText("Confirm stock issue");
                          if (confirmation.showAndWait().orElse(ButtonType.CANCEL) == ButtonType.OK)
                            async(
                                () -> service.describe(service.issue(med, qty, wardValue, refValue)),
                                issued -> {
                                  info("Issued successfully from:\n" + String.join("\n", issued));
                                  show(page);
                                });
                        });
                  });
          issue.getStyleClass().add("primary");
          content
              .getChildren()
              .addAll(
                  f,
                  new Label(
                      "Batches expiring today or earlier are held. Allocation is rechecked when"
                          + " saved."),
                  issue);
        });
  }

  private void requisitions() {
    async(
        () -> List.of(service.requisitions(), service.stock(), service.suppliers()),
        data -> {
          TableView<Map<String, Object>> t = table(data.get(0));
          FlowPane actions =
              new FlowPane(10,
                  10,
                  button(
                      "Raise requisition",
                      () -> {
                        ComboBox<Map<String, Object>> m = choices(activeOnly(data.get(1)), "name"),
                            s = choices(activeOnly(data.get(2)), "name");
                        TextField quantity = new TextField();
                        DatePicker due = new DatePicker(LocalDate.now().plusDays(7));
                        GridPane f = form();
                        field(f, 0, "Medicine", m);
                        field(f, 1, "Supplier", s);
                        field(f, 2, "Quantity", quantity);
                        field(f, 3, "Due date", due);
                        if (dialog("Purchase requisition", f)
                                .showAndWait()
                                .orElse(ButtonType.CANCEL)
                            == ButtonType.OK) {
                          int med = id(m.getValue()),
                              supplier = id(s.getValue()),
                              q = integer(quantity);
                          async(
                              () -> service.raiseRequisition(med, supplier, q, due.getValue()),
                              x -> show(page));
                        }
                      }),
                  button(
                      "Export selected order PDF",
                      () -> {
                        var row = t.getSelectionModel().getSelectedItem();
                        id(row);
                        FileChooser fc = new FileChooser();
                        fc.setInitialFileName("purchase-order-" + row.get("id") + ".pdf");
                        var file = fc.showSaveDialog(stage);
                        if (file != null)
                          async(
                              () -> {
                                PdfReports.export(
                                    file.toPath(),
                                    "Purchase requisition",
                                    "Supplier delivery request",
                                    List.of(row));
                                return true;
                              },
                              x -> info("PDF created for sending to the supplier."));
                      }));
          if (allowed(service.user().role(), Permission.APPROVE))
            actions
                .getChildren()
                .addAll(
                    button(
                        "Approve",
                        () -> {
                          int req = id(t.getSelectionModel().getSelectedItem());
                          async(
                              () -> {
                                service.requisitionStatus(req, true);
                                return true;
                              },
                              x -> show(page));
                        }),
                    button(
                        "Mark ordered",
                        () -> {
                          int req = id(t.getSelectionModel().getSelectedItem());
                          async(
                              () -> {
                                service.orderRequisition(req);
                                return true;
                              },
                              x -> show(page));
                        }),
                    button(
                        "Cancel requisition",
                        () -> {
                          int req = id(t.getSelectionModel().getSelectedItem());
                          async(
                              () -> {
                                service.requisitionStatus(req, false);
                                return true;
                              },
                              x -> show(page));
                        }));
          content.getChildren().addAll(actions, t);
        });
  }

  private void counts() {
    async(
        service::batches,
        rows -> {
          ComboBox<Map<String, Object>> batch =
              choices(
                  rows,
                  r ->
                      r.get("batch_number")
                          + " • "
                          + r.get("name")
                          + " • "
                          + r.get("quantity")
                          + " on record • expires "
                          + r.get("expiry_date"));
          TextField counted = new TextField(), reason = new TextField();
          GridPane f = form();
          field(f, 0, "Batch", batch);
          field(f, 1, "Physical quantity", counted);
          field(f, 2, "Reason / count reference", reason);
          content
              .getChildren()
              .addAll(
                  new Label(
                      "Reconcile a physical count. Every variance is recorded in the audit and"
                          + " movement trail."),
                  f,
                  button(
                      "Record count & reconcile",
                      () -> {
                        int b = id(batch.getValue()), q = integer(counted);
                        async(
                            () -> {
                              service.count(b, q, reason.getText());
                              return true;
                            },
                            x -> show(page));
                      }));
        });
  }

  private void reports() {
    ComboBox<String> type =
        new ComboBox<>(
            FXCollections.observableArrayList(
                "Stock", "Consumption", "Variance", "Supplier", "Expiry"));
    if (!allowed(service.user().role(), Permission.COUNT)) type.getItems().remove("Variance");
    type.setValue("Stock");
    DatePicker from = new DatePicker(LocalDate.now().withDayOfMonth(1)),
        to = new DatePicker(LocalDate.now());
    VBox results = new VBox(12);
    VBox.setVgrow(results, Priority.ALWAYS);
    final List<Map<String, Object>>[] generated = new List[] {List.of()};
    final String[] title = {""}, range = {""};
    Button export =
        button(
            "Export PDF",
            () -> {
              if (title[0].isEmpty())
                throw new IllegalArgumentException("Generate a report first.");
              FileChooser fc = new FileChooser();
              fc.setInitialFileName(title[0].toLowerCase() + "-report.pdf");
              var file = fc.showSaveDialog(stage);
              if (file != null)
                async(
                    () -> {
                      PdfReports.export(
                          file.toPath(), title[0] + " report", range[0], generated[0]);
                      return true;
                    },
                    x -> info("Report exported to " + file));
            });
    content
        .getChildren()
        .addAll(
            new FlowPane(10,
                10,
                type,
                from,
                to,
                button(
                    "Generate",
                    () -> {
                      String chosen = type.getValue();
                      LocalDate start = from.getValue(), end = to.getValue();
                      async(
                          () -> service.report(chosen, start, end),
                          rows -> {
                            generated[0] = rows;
                            title[0] = chosen;
                            range[0] = start + " to " + end;
                            results.getChildren().setAll(table(rows));
                          });
                    }),
                export),
            new Label(
                "Supplier on-time / late metrics count matched delivery lines. Accuracy and price"
                    + " variance come from dated supplier reviews. Unmatched receipts remain"
                    + " visible."),
            results);
  }

  private void users() {
    async(
        () -> List.of(service.users(), service.audits()),
        data -> {
          TableView<Map<String, Object>> t = table(data.get(0));
          content
              .getChildren()
              .addAll(
                  new FlowPane(10,
                      10,
                      button("Add user", () -> userEdit(null)),
                      button(
                          "Edit selected",
                          () -> {
                            var row = t.getSelectionModel().getSelectedItem();
                            id(row);
                            userEdit(row);
                          }),
                      button(
                          "Reset password",
                          () -> {
                            int user = id(t.getSelectionModel().getSelectedItem());
                            PasswordField temp = new PasswordField();
                            GridPane f = form();
                            field(f, 0, "Temporary password", temp);
                            if (dialog("Reset account password", f)
                                    .showAndWait()
                                    .orElse(ButtonType.CANCEL)
                                == ButtonType.OK)
                              async(
                                  () -> {
                                    service.resetPassword(user, temp.getText());
                                    return true;
                                  },
                                  x -> show(page));
                          })),
                  t,
                  new Label("Security audit trail"),
                  table(data.get(1)));
        });
  }

  private void userEdit(Map<String, Object> r) {
    TextField username = text(r, "username");
    ComboBox<Role> role =
        new ComboBox<>(
            FXCollections.observableArrayList(
                Arrays.stream(Role.values())
                    .filter(
                        v ->
                            v != Role.SYSTEM_ADMINISTRATOR
                                || service.user().role() == Role.SYSTEM_ADMINISTRATOR)
                    .toList()));
    role.setValue(r == null ? Role.STOREKEEPER : Role.valueOf((String) r.get("role")));
    CheckBox active = new CheckBox("Active");
    active.setSelected(enabled(r));
    PasswordField password = new PasswordField();
    GridPane f = form();
    field(f, 0, "Username", username);
    field(f, 1, "Role", role);
    field(f, 2, "Status", active);
    if (r == null) field(f, 3, "Temporary password", password);
    if (dialog("User account", f).showAndWait().orElse(ButtonType.CANCEL) == ButtonType.OK)
      async(
          () -> {
            service.saveUser(
                r == null ? null : id(r),
                username.getText(),
                role.getValue(),
                active.isSelected(),
                password.getText());
            return true;
          },
          x -> show(page));
  }

  private record BackupView(Database.Settings settings, List<Map<String, Object>> files) {}

  private static final java.time.format.DateTimeFormatter STAMP =
      java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

  private Label section(String text) {
    Label label = new Label(text);
    label.getStyleClass().add("section");
    return label;
  }

  private FileChooser backupChooser(String title, Path folder) {
    FileChooser chooser = new FileChooser();
    chooser.setTitle(title);
    chooser
        .getExtensionFilters()
        .add(new FileChooser.ExtensionFilter("Hospital Medicine backup (*.db)", "*.db"));
    if (Files.isDirectory(folder)) chooser.setInitialDirectory(folder.toFile());
    return chooser;
  }

  private void backup() {
    async(
        () -> {
          var settings = Database.settings();
          return new BackupView(settings, Database.listBackups(settings.backupDirectory()));
        },
        view -> {
          Path folder = view.settings().backupDirectory();
          TextField path =
              new TextField(
                  folder
                      .resolve("HospitalMedicine-" + LocalDateTime.now().format(STAMP) + ".db")
                      .toString());
          Button browse =
              button(
                  "Browse…",
                  () -> {
                    FileChooser chooser = backupChooser("Save backup as", folder);
                    chooser.setInitialFileName(Path.of(path.getText().trim()).getFileName().toString());
                    var file = chooser.showSaveDialog(stage);
                    if (file != null) path.setText(file.toString());
                  });
          HBox target = new HBox(10, path, browse);
          HBox.setHgrow(path, Priority.ALWAYS);
          GridPane f = form();
          field(f, 0, "Backup file", target);
          Button create =
              button(
                  "Create verified backup",
                  () -> {
                    String file = path.getText();
                    async(
                        () -> service.backup(file),
                        saved -> {
                          info(
                              "Backup saved and verified:\n"
                                  + saved
                                  + "\n\nCopy backups to separate storage, such as a USB drive,"
                                  + " regularly.");
                          show(page);
                        });
                  });
          create.getStyleClass().add("primary");
          Button restore = button("Restore from backup…", () -> restore(folder));
          restore.getStyleClass().add("danger");
          content
              .getChildren()
              .addAll(
                  new Label(
                      "All stock data is stored in one SQLite database file on this computer: "
                          + view.settings().databaseFile()),
                  new Label(
                      view.settings().dailyBackup()
                          ? "Automatic backup: the first time the application opens each day, a"
                              + " verified copy is saved to "
                              + folder
                              + ". The newest "
                              + view.settings().keepBackups()
                              + " automatic copies are kept."
                          : "Automatic daily backups are turned off (backup.daily=false in"
                              + " config/database.properties)."),
                  f,
                  create,
                  section("Restore"),
                  new Label(
                      "Restoring replaces all current stock, catalogue, user and audit records with"
                          + " the chosen backup. The current data is first saved to a safety copy,"
                          + " and everyone must sign in again."),
                  restore,
                  section("Saved backups in " + folder),
                  table(view.files()));
        });
  }

  private void restore(Path folder) {
    var file = backupChooser("Choose a backup to restore", folder).showOpenDialog(stage);
    if (file == null) return;
    Path safety =
        folder.resolve("HospitalMedicine-before-restore-" + LocalDateTime.now().format(STAMP) + ".db");
    Alert confirm =
        new Alert(
            Alert.AlertType.WARNING,
            "Replace ALL current data with:\n"
                + file
                + "\n\nThe current data will first be saved to:\n"
                + safety
                + "\n\nEveryone will need to sign in again.",
            ButtonType.OK,
            ButtonType.CANCEL);
    confirm.initOwner(stage);
    confirm.setHeaderText("Restore the database from this backup?");
    if (confirm.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) return;
    async(
        () -> {
          service.restore(file.toPath(), safety);
          return true;
        },
        x -> {
          login();
          info(
              "Restore complete. The previous data was saved to:\n"
                  + safety
                  + "\n\nSign in again to continue.");
        });
  }

  public void stop() {
    if (refresh != null) refresh.stop();
    worker.shutdownNow();
    RuntimeLog.info("APPLICATION_STOP closing=" + closing);
  }

  public static void main(String[] args) {
    launch(args);
  }
}
