package cz.cuni.mff.d3s.autodebugger.gate;

import cz.cuni.mff.d3s.autodebugger.fixcheck.Recording;
import cz.cuni.mff.d3s.autodebugger.store.EventCodec;
import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.jar.*;

/** Content identities. No path, timestamp, hash-table order or default charset enters a digest. */
public record Binding(
    String oldPath,
    String newPath,
    String predicatePath,
    String before,
    String after,
    String permission,
    String recording,
    String base,
    String to) {
  static Binding of(Gate gate, Contracts rules, String recording) throws IOException {
    String old = path(gate.oldPath()),
        next = path(gate.newPath()),
        helpers = path(gate.predicatePath());
    String left = contracts(rules.before()), right = contracts(rules.after());
    var permission = new Hash();
    rules
        .permissions()
        .forEach(
            p -> {
              permission.text(p.target().toString());
              permission.text(p.relation().method().toString());
              permission.text(p.relation().sha256());
              permission.text(Integer.toString(p.scope().paths().size()));
              p.scope().paths().forEach(permission::text);
            });
    return new Binding(
        old,
        next,
        helpers,
        left,
        right,
        permission.finish(),
        recording,
        version(old, left, rules.before().isEmpty() ? "" : helpers),
        version(next, right, rules.after().isEmpty() ? "" : helpers));
  }

  private static String version(String program, String rules, String helpers) {
    var hash = new Hash();
    hash.text(program);
    hash.text(rules);
    hash.text(helpers);
    return hash.finish();
  }

  private static String contracts(List<Contracts.Contract> rules) {
    var hash = new Hash();
    rules.stream()
        .sorted(Comparator.comparing(Contracts.Contract::toString))
        .forEach(
            c -> {
              hash.text(c.target().toString());
              hash.text(c.predicate().method().toString());
              hash.text(c.predicate().sha256());
            });
    return hash.finish();
  }

  static String path(List<Path> entries) throws IOException {
    var hash = new Hash();
    for (var entry : entries) {
      if (Files.isDirectory(entry)) {
        hash.text("directory");
        try (var files = Files.walk(entry, FileVisitOption.FOLLOW_LINKS)) {
          for (var file : files.filter(Files::isRegularFile).sorted().toList()) {
            hash.text(entry.relativize(file).toString().replace(File.separatorChar, '/'));
            hash.text(file(file));
          }
        }
        hash.text("");
      } else {
        // The JVM would load classes from these unbound paths, even for predicate helpers.
        try (var jar = new JarFile(entry.toFile())) {
          var manifest = jar.getManifest();
          if (manifest != null
              && manifest.getMainAttributes().containsKey(Attributes.Name.CLASS_PATH))
            throw new IOException("Indirect class path in " + entry);
        }
        hash.text("file");
        hash.text(file(entry));
      }
    }
    return hash.finish();
  }

  public static String file(Path file) throws IOException {
    var hash = new Hash();
    try (var input = new DigestInputStream(Files.newInputStream(file), hash.digest)) {
      input.transferTo(OutputStream.nullOutputStream());
    }
    return hash.finish();
  }

  static String batch(Recording recording) throws IOException {
    var hash = new Hash();
    recording.immutableOrder().ifPresent(o -> hash.text(o.toString()));
    for (var c : recording.calls()) hash.bytes(EventCodec.encode(new TraceEvent.CallRecorded(c)));
    hash.text(Long.toString(recording.dropped()));
    recording.crossings().stream().map(MethodRef::toString).sorted().forEach(hash::text);
    recording.problems().forEach(hash::text);
    return hash.finish();
  }

  static String key(CallRecord c, Optional<TraceEvent.ImmutableOrder> order) {
    var hash = new Hash();
    order.ifPresent(o -> hash.text(o.toString()));
    // A re-recording can have a different result. Reusing an ID for a different input
    // must not satisfy the requirement to compare a previous call again.
    var input =
        new CallRecord(
            c.id(),
            OptionalLong.empty(),
            c.method(),
            0,
            "",
            0,
            0,
            new CallSite("", "", "", 0),
            c.ambient(),
            CanonicalForm.of(c.before()),
            c.interactions(),
            new Outcome.Returned(new Snapshot(List.of(), List.of())),
            new Snapshot(List.of(), List.of()),
            c.before().isComplete()
                ? List.of()
                : List.of(new Loss(Loss.Kind.UNSUPPORTED_OBJECT, "before", "gap")));
    try {
      hash.bytes(EventCodec.encode(new TraceEvent.CallRecorded(input)));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return c.id() + "@" + hash.finish();
  }

  private static final class Hash {
    private final MessageDigest digest;

    Hash() {
      try {
        digest = MessageDigest.getInstance("SHA-256");
      } catch (NoSuchAlgorithmException missing) {
        throw new AssertionError(missing);
      }
    }

    void text(String text) {
      bytes(text.getBytes(StandardCharsets.UTF_8));
    }

    void bytes(byte[] value) {
      digest.update(ByteBuffer.allocate(4).putInt(value.length).array());
      digest.update(value);
    }

    String finish() {
      return HexFormat.of().formatHex(digest.digest());
    }
  }
}
