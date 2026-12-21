package cz.cuni.mff.d3s.autodebugger.boundary;

import cz.cuni.mff.d3s.autodebugger.boundary.BoundaryMethod.Category;
import cz.cuni.mff.d3s.autodebugger.boundary.BoundaryMethod.Reach;
import java.util.ArrayList;
import java.util.List;

/** The catalogue. The module's README states what it does not cover. */
public final class JdkBoundary {
  private static final List<BoundaryMethod> METHODS = build();

  private JdkBoundary() {}

  /** Every known crossing, in a fixed order. */
  public static List<BoundaryMethod> methods() {
    return METHODS;
  }

  /** JDK classes whose own calls to native boundary methods must be redirected. */
  public static List<String> callersOfNatives() {
    return List.of("java.util.Date", "java.util.GregorianCalendar", "java.util.Random");
  }

  /** Types whose instances, subtypes included, stand for a resource outside the heap. */
  public static List<String> handles() {
    return List.of(
        "java.io.FileDescriptor",
        "java.lang.Process",
        "java.lang.ProcessHandle",
        "java.net.DatagramSocket",
        "java.net.ServerSocket",
        "java.net.Socket",
        "java.net.URLConnection",
        "java.net.http.HttpClient",
        "java.nio.channels.Channel",
        "java.nio.channels.Selector",
        "java.nio.file.DirectoryStream",
        "java.nio.file.WatchService",
        "java.security.SecureRandom",
        "java.sql.Array",
        "java.sql.Blob",
        "java.sql.Clob",
        "java.sql.Connection",
        "java.sql.DatabaseMetaData",
        "java.sql.Driver",
        "java.sql.ResultSet",
        "java.sql.ResultSetMetaData",
        "java.sql.Statement",
        "java.util.zip.ZipFile",
        "javax.sql.DataSource");
  }

  private static List<BoundaryMethod> build() {
    List<BoundaryMethod> all = new ArrayList<>();
    natives(all, Category.CLOCK, "java.lang.System", "currentTimeMillis()J", "nanoTime()J");
    // Every java.time "now" method and every system clock ends in one of these.
    declared(all, Category.CLOCK, "java.time.Clock", "currentInstant");
    declared(all, Category.CLOCK, "java.time.Clock$SystemClock", "instant", "millis");

    declared(all, Category.RANDOM, "java.util.Random", "seedUniquifier");
    declared(all, Category.RANDOM, "java.lang.Math", "random");
    declared(all, Category.RANDOM, "java.lang.StrictMath", "random");
    declared(all, Category.RANDOM, "java.util.UUID", "randomUUID");
    declared(all, Category.RANDOM, "java.util.Collections", "shuffle(Ljava/util/List;)V");
    declared(
        all,
        Category.RANDOM,
        "java.util.concurrent.ThreadLocalRandom",
        "next",
        "nextBoolean",
        "nextInt",
        "nextLong",
        "nextFloat",
        "nextDouble");
    declared(
        all,
        Category.RANDOM,
        "java.security.SecureRandom",
        "nextBytes",
        "next",
        "generateSeed",
        "getSeed");

    declared(
        all,
        Category.FILE,
        "java.nio.file.Files",
        "copy",
        "createDirectories",
        "createDirectory",
        "createFile",
        "createLink",
        "createSymbolicLink",
        "createTempDirectory",
        "createTempFile",
        "delete",
        "deleteIfExists",
        "exists",
        "getAttribute",
        "getFileStore",
        "getLastModifiedTime",
        "getOwner",
        "getPosixFilePermissions",
        "isDirectory",
        "isExecutable",
        "isHidden",
        "isReadable",
        "isRegularFile",
        "isSameFile",
        "isSymbolicLink",
        "isWritable",
        "mismatch",
        "move",
        "newBufferedReader",
        "newBufferedWriter",
        "newByteChannel",
        "newDirectoryStream",
        "newInputStream",
        "newOutputStream",
        "notExists",
        "probeContentType",
        "readAllBytes",
        "readAllLines",
        "readAttributes",
        "readString",
        "readSymbolicLink",
        "setAttribute",
        "setLastModifiedTime",
        "setOwner",
        "setPosixFilePermissions",
        "size",
        "write",
        "writeString");
    declared(
        all,
        Category.FILE,
        "java.io.File",
        "canExecute",
        "canRead",
        "canWrite",
        "createNewFile",
        "createTempFile",
        "delete",
        "exists",
        "getCanonicalFile",
        "getCanonicalPath",
        "getFreeSpace",
        "getTotalSpace",
        "getUsableSpace",
        "isDirectory",
        "isFile",
        "isHidden",
        "lastModified",
        "length",
        "list",
        "listFiles",
        "mkdir",
        "mkdirs",
        "renameTo",
        "setExecutable",
        "setLastModified",
        "setReadOnly",
        "setReadable",
        "setWritable");
    declared(
        all,
        Category.FILE,
        "java.io.FileInputStream",
        "<init>(Ljava/io/File;)V",
        "available",
        "close",
        "read",
        "readAllBytes",
        "readNBytes",
        "skip");
    declared(
        all,
        Category.FILE,
        "java.io.FileOutputStream",
        "<init>(Ljava/io/File;Z)V",
        "close",
        "write(I)V",
        "write([B)V",
        "write([BII)V");
    declared(
        all,
        Category.FILE,
        "java.io.RandomAccessFile",
        "<init>(Ljava/io/File;Ljava/lang/String;)V",
        "close",
        "read",
        "seek",
        "write");
    declared(
        all,
        Category.FILE,
        "sun.nio.ch.FileChannelImpl",
        "force",
        "position",
        "read",
        "size",
        "transferFrom",
        "transferTo",
        "truncate",
        "write");

    declared(all, Category.SOCKET, "java.net.Socket", "close", "connect");
    declared(
        all, Category.SOCKET, "java.net.Socket$SocketInputStream", "available", "close", "read");
    declared(all, Category.SOCKET, "java.net.Socket$SocketOutputStream", "close", "write");
    declared(all, Category.SOCKET, "java.net.ServerSocket", "accept", "bind", "close");
    declared(all, Category.SOCKET, "java.net.DatagramSocket", "close", "receive", "send");
    declared(
        all,
        Category.SOCKET,
        "java.net.InetAddress",
        "getAllByName",
        "getByName",
        "getCanonicalHostName",
        "getHostName",
        "getLocalHost",
        "isReachable");
    declared(
        all,
        Category.SOCKET,
        "sun.nio.ch.SocketChannelImpl",
        "connect",
        "finishConnect",
        "read",
        "write");
    declared(all, Category.SOCKET, "jdk.internal.net.http.HttpClientImpl", "send");

    declared(all, Category.ENVIRONMENT, "java.lang.System", "getenv");
    natives(
        all,
        Category.ENVIRONMENT,
        "java.lang.Runtime",
        "availableProcessors()I",
        "freeMemory()J",
        "maxMemory()J",
        "totalMemory()J");

    declared(all, Category.PROCESS, "java.lang.ProcessBuilder", "start", "startPipeline");
    declared(
        all,
        Category.PROCESS,
        "java.lang.ProcessImpl",
        "destroy",
        "destroyForcibly",
        "exitValue",
        "isAlive",
        "pid",
        "waitFor");
    declared(all, Category.PROCESS, "java.lang.ProcessHandleImpl", "isAlive", "pid");

    declared(all, Category.DATABASE, "java.sql.DriverManager", "getConnection");
    for (String owner :
        List.of(
            "java.sql.CallableStatement",
            "java.sql.Connection",
            "java.sql.DatabaseMetaData",
            "java.sql.Driver",
            "java.sql.PreparedStatement",
            "java.sql.ResultSet",
            "java.sql.ResultSetMetaData",
            "java.sql.Statement",
            "javax.sql.DataSource")) {
      all.add(
          new BoundaryMethod(
              Category.DATABASE, owner, "*", "", Reach.IMPLEMENTATIONS, /* isNative= */ false));
    }
    return List.copyOf(all);
  }

  private static void declared(
      List<BoundaryMethod> all, Category category, String owner, String... methods) {
    for (String method : methods) {
      all.add(entry(category, owner, method, /* isNative= */ false));
    }
  }

  private static void natives(
      List<BoundaryMethod> all, Category category, String owner, String... methods) {
    for (String method : methods) {
      all.add(entry(category, owner, method, /* isNative= */ true));
    }
  }

  private static BoundaryMethod entry(
      Category category, String owner, String method, boolean isNative) {
    int split = method.indexOf('(');
    String name = split < 0 ? method : method.substring(0, split);
    String descriptor = split < 0 ? "" : method.substring(split);
    return new BoundaryMethod(category, owner, name, descriptor, Reach.DECLARED, isNative);
  }
}
