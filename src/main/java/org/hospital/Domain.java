package org.hospital;

import java.time.LocalDate;
import java.util.*;

public final class Domain {
  private Domain() {}

  public enum Role {
    STOREKEEPER,
    PHARMACIST,
    ADMINISTRATOR,
    SYSTEM_ADMINISTRATOR
  }

  public enum Permission {
    VIEW,
    RECEIVE,
    ISSUE,
    CATALOG,
    REQUISITION,
    APPROVE,
    REPORT,
    COUNT,
    USERS,
    BACKUP
  }

  public record User(int id, String username, Role role, boolean mustChange) {}

  public record Batch(int id, LocalDate expiry, int quantity) {}

  public record Allocation(int batchId, int quantity) {}

  public static boolean allowed(Role role, Permission permission) {
    if (role == Role.SYSTEM_ADMINISTRATOR) return true;
    return switch (role) {
      case STOREKEEPER ->
          EnumSet.of(
                  Permission.VIEW,
                  Permission.RECEIVE,
                  Permission.CATALOG,
                  Permission.REQUISITION,
                  Permission.REPORT)
              .contains(permission);
      case PHARMACIST ->
          EnumSet.of(Permission.VIEW, Permission.ISSUE, Permission.REQUISITION, Permission.REPORT)
              .contains(permission);
      case ADMINISTRATOR ->
          EnumSet.of(
                  Permission.VIEW,
                  Permission.CATALOG,
                  Permission.REQUISITION,
                  Permission.APPROVE,
                  Permission.REPORT,
                  Permission.COUNT,
                  Permission.USERS)
              .contains(permission);
      default -> false;
    };
  }

  public static String required(String value, String label, int max) {
    if (value == null || value.isBlank())
      throw new IllegalArgumentException(label + " is required.");
    String v = value.trim();
    if (v.length() > max)
      throw new IllegalArgumentException(label + " must be at most " + max + " characters.");
    return v;
  }

  public static int positive(int q) {
    if (q <= 0) throw new IllegalArgumentException("Quantity must be a positive whole number.");
    return q;
  }

  public static int nonnegative(int q) {
    if (q < 0) throw new IllegalArgumentException("Value cannot be negative.");
    return q;
  }

  public static void receiptDates(LocalDate received, LocalDate expiry, LocalDate today) {
    if (received == null
        || expiry == null
        || received.isAfter(today)
        || expiry.isBefore(received)
        || !expiry.isAfter(today))
      throw new IllegalArgumentException(
          "Receipt must not be future dated; expiry must be after today and on or after receipt.");
  }

  public static boolean low(long balance, int reorder) {
    return balance <= reorder;
  }

  public static boolean expiring(LocalDate expiry, LocalDate today, int quantity) {
    return quantity > 0 && !expiry.isBefore(today) && !expiry.isAfter(today.plusDays(30));
  }

  public static List<Allocation> fefo(List<Batch> batches, int requested, LocalDate today) {
    positive(requested);
    var eligible =
        batches.stream()
            .filter(b -> b.quantity() > 0 && b.expiry().isAfter(today))
            .sorted(Comparator.comparing(Batch::expiry).thenComparingInt(Batch::id))
            .toList();
    if (eligible.stream().mapToLong(Batch::quantity).sum() < requested)
      throw new IllegalArgumentException("Insufficient unexpired stock available.");
    var result = new ArrayList<Allocation>();
    int left = requested;
    for (var b : eligible) {
      int take = Math.min(left, b.quantity());
      if (take > 0) result.add(new Allocation(b.id(), take));
      left -= take;
      if (left == 0) break;
    }
    return List.copyOf(result);
  }
}
