package org.example.billing;

public final class OrderFormatException extends Exception {
  public OrderFormatException(String message, Throwable cause) {
    super(message, cause);
  }

  public OrderFormatException(String message) {
    super(message);
  }
}
