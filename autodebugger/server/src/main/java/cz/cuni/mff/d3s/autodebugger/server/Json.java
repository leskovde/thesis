package cz.cuni.mff.d3s.autodebugger.server;

import com.fasterxml.jackson.core.*;
import com.fasterxml.jackson.core.json.JsonWriteFeature;
import java.io.*;
import java.util.*;

/** Output only. Keep variant names and every bit of Java longs across the JavaScript boundary. */
public final class Json {
  private static final JsonFactory FACTORY =
      JsonFactory.builder().enable(JsonWriteFeature.ESCAPE_NON_ASCII).build();

  private Json() {}

  public static String encode(Object data) {
    var out = new StringWriter();
    try (var g = FACTORY.createGenerator(out)) {
      write(g, data);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return out.toString();
  }

  private static void write(JsonGenerator g, Object data) throws IOException {
    if (data instanceof Integer n) g.writeNumber(n);
    else if (data instanceof Double n) g.writeNumber(n);
    else if (data instanceof Boolean b) g.writeBoolean(b);
    else if (data instanceof OptionalLong o) {
      if (o.isPresent()) g.writeString(Long.toString(o.getAsLong()));
      else g.writeNull();
    } else if (data instanceof Optional<?> o) {
      if (o.isPresent()) write(g, o.get());
      else g.writeNull();
    } else if (data instanceof Iterable<?> items) {
      g.writeStartArray();
      for (Object value : items) write(g, value);
      g.writeEndArray();
    } else if (data instanceof Map<?, ?> map) {
      g.writeStartObject();
      for (var entry : map.entrySet()) {
        g.writeFieldName(entry.getKey().toString());
        write(g, entry.getValue());
      }
      g.writeEndObject();
    } else if (data instanceof Record) {
      var type = data.getClass();
      g.writeStartObject();
      g.writeStringField("tag", type.getSimpleName());
      for (var field : type.getRecordComponents()) {
        g.writeFieldName(field.getName());
        try {
          write(g, field.getAccessor().invoke(data));
        } catch (ReflectiveOperationException e) {
          throw new IllegalStateException(e);
        }
      }
      g.writeEndObject();
    } else g.writeString(data.toString());
  }
}
