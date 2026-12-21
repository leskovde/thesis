package org.example.warehouse;

public final class OrderFailedException extends Exception {
  public OrderFailedException(String message, Throwable cause) {
    super(message, cause);
  }
}
