package org.example.warehouse;

public interface PickStation {
  PickList prepare(PickOrder order) throws OrderFailedException;
}
