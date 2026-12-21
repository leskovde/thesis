package cz.cuni.mff.d3s.autodebugger.trace;

/** The source position that made a call. {@code line} is negative when unknown. */
public record CallSite(String className, String methodName, String file, int line) {}
