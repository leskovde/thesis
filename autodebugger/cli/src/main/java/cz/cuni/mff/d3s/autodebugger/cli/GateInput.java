package cz.cuni.mff.d3s.autodebugger.cli;

import static com.fasterxml.jackson.core.JsonToken.*;

import com.fasterxml.jackson.core.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;

/** One closed schema. A typo must never silently omit a contract or a method. */
final class GateInput {
  private GateInput() {}

  static GateCommand load(Path file) throws IOException {
    var factory =
        JsonFactory.builder().enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build();
    var gate = new GateCommand();
    gate.json = true;
    Path dir = Objects.requireNonNull(file.toAbsolutePath().getParent());
    try (var in = factory.createParser(file.toFile())) {
      if (in.nextToken() != START_OBJECT)
        throw new IllegalArgumentException("Expected a gate object");
      while (in.nextToken() == FIELD_NAME) {
        String name = in.currentName();
        in.nextToken();
        switch (name) {
          case "recording" -> gate.trace = dir.resolve(text(in));
          case "old" -> gate.oldPath = path(dir, in);
          case "new" -> gate.newPath = path(dir, in);
          case "predicates" -> gate.predicates = path(dir, in);
          case "includeThrows" -> gate.includeThrows = flag(in, name);
          case "strictRecording" -> gate.strictRecording = flag(in, name);
          case "generate" -> {
            require(in, VALUE_NUMBER_INT);
            gate.generate = in.getIntValue();
          }
          case "seed" -> {
            require(in, VALUE_NUMBER_INT);
            gate.seed = in.getLongValue();
          }
          case "methods" -> gate.methods = strings(in);
          case "before" -> gate.before = strings(in);
          case "after" -> gate.after = strings(in);
          case "permissions" -> {
            require(in, START_ARRAY);
            while (in.nextToken() == START_OBJECT) gate.grants.add(grant(in));
            require(in, END_ARRAY);
          }
          case "known" -> gate.known = dir.resolve(text(in));
          case "saveKnown" -> gate.saveKnown = dir.resolve(text(in));
          case "output" -> gate.output = dir.resolve(text(in));
          default -> throw new IllegalArgumentException("Unknown gate option " + name);
        }
      }
      require(in, END_OBJECT);
      if (in.nextToken() != null) throw new IllegalArgumentException("Trailing JSON");
    }
    return gate;
  }

  private static GateCommand.Grant grant(JsonParser in) throws IOException {
    var result = new GateCommand.Grant();
    String method = "", relation = "";
    while (in.nextToken() == FIELD_NAME) {
      String name = in.currentName();
      in.nextToken();
      switch (name) {
        case "method" -> method = text(in);
        case "relation" -> relation = text(in);
        case "allow" -> result.paths = strings(in);
        default -> throw new IllegalArgumentException("Unknown permission option " + name);
      }
    }
    require(in, END_OBJECT);
    if (method.isEmpty() || relation.isEmpty() || method.contains("=") || result.paths.isEmpty())
      throw new IllegalArgumentException("Permission needs method, relation and allow");
    result.permission = method + "=" + relation;
    return result;
  }

  private static boolean flag(JsonParser in, String name) throws IOException {
    if (in.currentToken() != VALUE_TRUE && in.currentToken() != VALUE_FALSE)
      throw new IllegalArgumentException("Expected a boolean for " + name);
    return in.getBooleanValue();
  }

  private static String path(Path dir, JsonParser in) throws IOException {
    var result = new StringJoiner(File.pathSeparator);
    for (String part : strings(in)) {
      String resolved = dir.resolve(part).toString();
      if (resolved.contains(File.pathSeparator))
        throw new IllegalArgumentException("Class path separator in " + resolved);
      result.add(resolved);
    }
    return result.toString();
  }

  private static List<String> strings(JsonParser in) throws IOException {
    require(in, START_ARRAY);
    var result = new ArrayList<String>();
    while (in.nextToken() != END_ARRAY) result.add(text(in));
    return result;
  }

  private static String text(JsonParser in) throws IOException {
    require(in, VALUE_STRING);
    String result = in.getText();
    if (result.isBlank()) throw new IllegalArgumentException("Empty gate option");
    return result;
  }

  private static void require(JsonParser in, JsonToken token) {
    if (in.currentToken() != token)
      throw new IllegalArgumentException("Expected " + token + " at " + in.currentLocation());
  }
}
