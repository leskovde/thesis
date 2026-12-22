package org.example.billing;

public interface OrderParser {
  Order parse(String content) throws OrderFormatException;
}
