package org.example.billing;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Reads {@code order <number> <card|cash>} followed by lines of {@code sku quantity price vat%}.
 */
public final class TextOrderParser implements OrderParser {
  @Override
  public Order parse(String content) throws OrderFormatException {
    List<String> rows = content.lines().filter(row -> !row.isBlank()).toList();
    if (rows.isEmpty()) {
      throw new OrderFormatException("empty order");
    }
    String[] header = rows.get(0).split(" ", -1);
    if (header.length != 3 || !header[0].equals("order")) {
      throw new OrderFormatException("bad header: " + rows.get(0));
    }
    List<Line> lines = new ArrayList<>();
    for (String row : rows.subList(1, rows.size())) {
      lines.add(line(row));
    }
    try {
      return new Order(header[1], Payment.valueOf(header[2].toUpperCase(Locale.ROOT)), lines);
    } catch (IllegalArgumentException e) {
      throw new OrderFormatException("unknown payment: " + header[2], e);
    }
  }

  private static Line line(String row) throws OrderFormatException {
    String[] field = row.split(" ", -1);
    if (field.length != 4) {
      throw new OrderFormatException("bad line: " + row);
    }
    try {
      return new Line(
          field[0],
          Integer.parseInt(field[1]),
          hellers(field[2]),
          Integer.parseInt(field[3].replace("%", "")));
    } catch (NumberFormatException e) {
      throw new OrderFormatException("bad number in line: " + row, e);
    }
  }

  /** {@code 12.50} is 1250 hellers. */
  private static long hellers(String price) {
    int point = price.indexOf('.');
    if (point < 0 || price.length() - point != 3) {
      throw new NumberFormatException("not an amount: " + price);
    }
    return Long.parseLong(price.substring(0, point)) * 100
        + Long.parseLong(price.substring(point + 1));
  }
}
