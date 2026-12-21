/**
 * The ubiquitous language of Auto-Debugger: what was observed in one execution, as immutable
 * values.
 *
 * <p>Nothing here performs I/O, reflection or time lookups, so the same vocabulary can be mirrored
 * by the proof model in {@code proofs/}.
 */
@NullMarked
package cz.cuni.mff.d3s.autodebugger.trace;

import org.jspecify.annotations.NullMarked;
