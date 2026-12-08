package org.hospital;

import java.security.*;
import java.util.*;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

public final class Passwords {
  private static final int ITERATIONS = 210000;

  public static void validate(String p) {
    if (p == null
        || p.length() < 12
        || p.length() > 128
        || !p.matches(".*[A-Z].*")
        || !p.matches(".*[a-z].*")
        || !p.matches(".*[0-9].*"))
      throw new IllegalArgumentException(
          "Password needs 12–128 characters, uppercase, lowercase and a number.");
  }

  public static String hash(String password) {
    validate(password);
    byte[] salt = new byte[16];
    new SecureRandom().nextBytes(salt);
    return "pbkdf2$"
        + ITERATIONS
        + "$"
        + Base64.getEncoder().encodeToString(salt)
        + "$"
        + Base64.getEncoder().encodeToString(derive(password, salt, ITERATIONS));
  }

  public static boolean verify(String password, String stored) {
    try {
      String[] s = stored.split("\\$");
      int rounds = Integer.parseInt(s[1]);
      if (!s[0].equals("pbkdf2") || rounds < 100000 || rounds > 1000000) return false;
      return MessageDigest.isEqual(
          Base64.getDecoder().decode(s[3]),
          derive(password, Base64.getDecoder().decode(s[2]), rounds));
    } catch (RuntimeException e) {
      return false;
    }
  }

  private static byte[] derive(String p, byte[] salt, int rounds) {
    PBEKeySpec spec = new PBEKeySpec(p.toCharArray(), salt, rounds, 256);
    try {
      return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException(e);
    } finally {
      spec.clearPassword();
    }
  }
}
