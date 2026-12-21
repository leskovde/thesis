package org.example.billing;

public final class BillingException extends Exception {
  public BillingException(String message, Throwable cause) {
    super(message, cause);
  }
}
