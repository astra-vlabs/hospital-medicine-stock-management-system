package org.hospital;

import static org.hospital.Domain.*;
import static org.junit.jupiter.api.Assertions.*;

import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;

class DomainTest {
  LocalDate day = LocalDate.of(2026, 10, 7);

  @Test
  void fefoSplitsAcrossBatches() {
    assertEquals(
        List.of(new Allocation(2, 30), new Allocation(1, 20)),
        fefo(
            List.of(new Batch(1, day.plusDays(20), 50), new Batch(2, day.plusDays(10), 30)),
            50,
            day));
  }

  @Test
  void expiredAndTodayCannotBeIssued() {
    assertThrows(
        IllegalArgumentException.class,
        () -> fefo(List.of(new Batch(1, day, 100), new Batch(2, day.minusDays(1), 100)), 1, day));
  }

  @Test
  void deterministicTieBreak() {
    assertEquals(
        List.of(new Allocation(1, 4)),
        fefo(List.of(new Batch(2, day.plusDays(2), 5), new Batch(1, day.plusDays(2), 5)), 4, day));
  }

  @Test
  void insufficientRejectsWholeRequest() {
    assertThrows(
        IllegalArgumentException.class,
        () -> fefo(List.of(new Batch(1, day.plusDays(1), 80)), 100, day));
  }

  @Test
  void lowThresholdIsInclusive() {
    assertTrue(low(10, 10));
    assertTrue(low(9, 10));
    assertFalse(low(11, 10));
    assertTrue(low(0, 0));
  }

  @Test
  void expiryBoundaryIsThirtyDays() {
    assertTrue(expiring(day.plusDays(30), day, 1));
    assertFalse(expiring(day.plusDays(31), day, 1));
    assertFalse(expiring(day.minusDays(1), day, 1));
    assertFalse(expiring(day.plusDays(3), day, 0));
  }

  @Test
  void invalidInputRejected() {
    assertThrows(IllegalArgumentException.class, () -> positive(0));
    assertThrows(IllegalArgumentException.class, () -> positive(-2));
    assertThrows(IllegalArgumentException.class, () -> required(" ", "Ward", 100));
    assertThrows(IllegalArgumentException.class, () -> required("abcd", "Code", 3));
    assertThrows(IllegalArgumentException.class, () -> nonnegative(-1));
  }

  @Test
  void dateValidation() {
    assertThrows(IllegalArgumentException.class, () -> receiptDates(day, day.minusDays(1), day));
    assertThrows(
        IllegalArgumentException.class, () -> receiptDates(day.plusDays(1), day.plusDays(20), day));
    assertThrows(IllegalArgumentException.class, () -> receiptDates(null, day.plusDays(20), day));
    assertDoesNotThrow(() -> receiptDates(day, day.plusDays(1), day));
  }

  @Test
  void roleMatrix() {
    assertTrue(allowed(Role.STOREKEEPER, Permission.RECEIVE));
    assertFalse(allowed(Role.STOREKEEPER, Permission.ISSUE));
    assertTrue(allowed(Role.PHARMACIST, Permission.ISSUE));
    assertFalse(allowed(Role.PHARMACIST, Permission.USERS));
    assertTrue(allowed(Role.ADMINISTRATOR, Permission.APPROVE));
    assertFalse(allowed(Role.ADMINISTRATOR, Permission.BACKUP));
    for (var p : Permission.values()) assertTrue(allowed(Role.SYSTEM_ADMINISTRATOR, p));
  }

  @Test
  void saltedHashAndVerification() {
    String a = Passwords.hash("DemoHospital2026!"), b = Passwords.hash("DemoHospital2026!");
    assertNotEquals(a, b);
    assertTrue(Passwords.verify("DemoHospital2026!", a));
    assertFalse(Passwords.verify("WrongPassword2026!", a));
    assertFalse(Passwords.verify("a", "corrupt"));
    assertThrows(IllegalArgumentException.class, () -> Passwords.hash("weak"));
  }
}
