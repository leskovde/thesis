package cz.cuni.mff.d3s.autodebugger.replay;

import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.function.Function;
import java.util.function.Predicate;
import net.bytebuddy.jar.asm.*;
import org.jspecify.annotations.Nullable;

/** A disposable application namespace. Only the bootstrap bridge is shared with the worker. */
final class ApplicationLoader extends URLClassLoader {
  private final Set<MethodRef> boundary;
  private final Crossings crossings;
  private final MethodRef target;
  private final Set<MethodRef> behindLambdas;
  private final Map<MethodRef, Integer> watched;
  private final BitSet entered;
  final Gaps gaps;
  final Restore restore;
  private Map<String, byte[]> hosted = Map.of();
  private @Nullable MethodRef forbidden;

  ApplicationLoader(
      URL[] urls,
      MethodRef target,
      Set<MethodRef> boundary,
      List<Interaction> interactions,
      CrossingPolicy policy,
      Function<Predicate<MethodRef>, Lambdas> lambdas,
      Programs programs,
      Map<MethodRef, Integer> watched,
      BitSet entered)
      throws ReflectiveOperationException {
    super(urls, ClassLoader.getPlatformClassLoader());
    this.watched = watched;
    this.entered = entered;
    this.target = target;
    this.boundary = boundary;
    gaps = new Gaps(this, lambdas.apply(method -> isCrossing(method, true)), programs);
    behindLambdas = gaps.lambdas.implementations();
    restore = new Restore(this, gaps);
    crossings = new Crossings(interactions, restore, gaps, policy);
  }

  void enter(int index) {
    if (index >= 0 && index < watched.size()) entered.set(index);
  }

  Crossings crossings() {
    return crossings;
  }

  /**
   * Adds the classes of a condition, and makes any call of the investigated method a failure that
   * no handler can hide. Asking the program would only repeat what it does.
   */
  void host(JavaCondition condition, MethodRef investigated) {
    hosted = condition.classes();
    forbidden = investigated;
  }

  @Override
  protected Class<?> findClass(String name) throws ClassNotFoundException {
    if (name.equals(Crossings.class.getName())) return Crossings.class;
    if (name.equals(Gaps.class.getName())) return Gaps.class;
    byte[] own = hosted.get(name);
    if (own == null) return define(name, null);
    if (findResource(name.replace('.', '/') + ".class") != null)
      throw crossings.blocked("The condition replaces the application class " + name);
    byte[] bytes = rewrite(own);
    return defineClass(name, bytes, 0, bytes.length);
  }

  Class<?> define(String name, @Nullable JavaProperty property) throws ClassNotFoundException {
    URL resource = findResource(name.replace('.', '/') + ".class");
    if (resource == null) throw new ClassNotFoundException(name);
    try (InputStream input = resource.openStream()) {
      byte[] raw = input.readAllBytes();
      if (property != null && !property.sha256().equals(JavaProperty.digest(raw)))
        throw new IllegalArgumentException("Property class digest mismatch");
      byte[] bytes = rewrite(raw);
      return defineClass(name, bytes, 0, bytes.length);
    } catch (IOException e) {
      throw new ClassNotFoundException(name, e);
    }
  }

  private static final Handle BOOTSTRAP =
      new Handle(
          Opcodes.H_INVOKESTATIC,
          Type.getInternalName(Crossings.class),
          "bootstrap",
          "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;Ljava/lang/String;Ljava/lang/String;I)Ljava/lang/invoke/CallSite;",
          false);

  private byte[] rewrite(byte[] bytes) {
    ClassReader reader = new ClassReader(bytes);
    Map<String, Integer> variables = variables(reader);
    ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);
    reader.accept(
        new ClassVisitor(Opcodes.ASM9, writer) {
          @Override
          public MethodVisitor visitMethod(
              int access,
              String method,
              String type,
              @Nullable String signature,
              String @Nullable [] exceptions) {
            var self = new MethodRef(reader.getClassName().replace('/', '.'), method, type);
            boolean isGiven = self.equals(target) || behindLambdas.contains(self);
            int index = watched.getOrDefault(self, -1);
            int arguments = Type.getArgumentsAndReturnSizes(type) >> 2;
            if ((access & Opcodes.ACC_STATIC) != 0) arguments--;
            var destination = super.visitMethod(access, method, type, signature, exceptions);
            var checked =
                new GapReads(
                    destination,
                    gaps,
                    reader.getClassName(),
                    access,
                    method,
                    isGiven ? arguments : 0,
                    variables.getOrDefault(method + type, 0));
            return new MethodVisitor(Opcodes.ASM9, checked) {
              @Override
              public void visitCode() {
                super.visitCode();
                if (index >= 0) {
                  destination.visitLdcInsn(Type.getObjectType(reader.getClassName()));
                  destination.visitLdcInsn(index);
                  destination.visitMethodInsn(
                      Opcodes.INVOKESTATIC,
                      Type.getInternalName(Crossings.class),
                      "entered",
                      "(Ljava/lang/Class;I)V",
                      false);
                }
                if (self.equals(forbidden))
                  reject("The condition calls the investigated method " + self);
              }

              private void reject(String reason) {
                super.visitLdcInsn(Type.getObjectType(reader.getClassName()));
                super.visitLdcInsn(reason);
                super.visitMethodInsn(
                    Opcodes.INVOKESTATIC,
                    Type.getInternalName(Crossings.class),
                    "reject",
                    "(Ljava/lang/Class;Ljava/lang/String;)V",
                    false);
              }

              @Override
              public void visitMethodInsn(
                  int opcode, String owner, String name, String desc, boolean itf) {
                MethodRef ref = new MethodRef(owner.replace('/', '.'), name, desc);
                if (!boundary.contains(ref) && JdkCalls.adapts(ref)) {
                  JdkCalls.rewrite(ref, mv, BOOTSTRAP);
                  return;
                }
                boolean direct =
                    boundary.contains(ref) || Catalogue.direct(ref) || indirect(owner, name);
                boolean dispatch =
                    !direct
                        && (opcode == Opcodes.INVOKEVIRTUAL || opcode == Opcodes.INVOKEINTERFACE)
                        && !owner.startsWith("[")
                        && Catalogue.virtual(ref);
                if (!direct && !dispatch) {
                  super.visitMethodInsn(opcode, owner, name, desc, itf);
                  return;
                }
                if (ref.isConstructor()) {
                  // The uninitialized receiver must never be passed to a helper. Throw before
                  // invokespecial, leaving the original instruction for the verifier.
                  reject("Unsupported crossing constructor " + ref);
                  super.visitMethodInsn(opcode, owner, name, desc, itf);
                  return;
                }
                boolean stat = opcode == Opcodes.INVOKESTATIC;
                String site = stat ? desc : "(L" + owner + ";" + desc.substring(1);
                super.visitInvokeDynamicInsn(
                    name,
                    site,
                    BOOTSTRAP,
                    ref.className(),
                    desc,
                    dispatch ? Crossings.DISPATCH : stat ? Crossings.STATIC : Crossings.INSTANCE);
              }

              @Override
              public void visitInvokeDynamicInsn(
                  String name, String descriptor, Handle bootstrap, Object... args) {
                check(bootstrap);
                for (Object arg : args) check(arg);
                super.visitInvokeDynamicInsn(name, descriptor, bootstrap, args);
              }

              @Override
              public void visitLdcInsn(Object value) {
                check(value);
                super.visitLdcInsn(value);
              }

              private void check(Object value) {
                if (value instanceof Handle h && h.getDesc().startsWith("(")) {
                  var ref = new MethodRef(h.getOwner().replace('/', '.'), h.getName(), h.getDesc());
                  if (isCrossing(
                      ref,
                      h.getTag() == Opcodes.H_INVOKEINTERFACE
                          || h.getTag() == Opcodes.H_INVOKEVIRTUAL))
                    throw crossings.blocked("Unsupported crossing handle " + h);
                }
              }
            };
          }
        },
        0);
    return writer.toByteArray();
  }

  private boolean isCrossing(MethodRef method, boolean isVirtual) {
    return boundary.contains(method)
        || Catalogue.direct(method)
        || JdkCalls.adapts(method)
        || (isVirtual && !method.isConstructor() && Catalogue.virtual(method))
        || indirect(method.className().replace('.', '/'), method.name());
  }

  /** How many local variables each method uses. */
  private static Map<String, Integer> variables(ClassReader reader) {
    Map<String, Integer> variables = new HashMap<>();
    reader.accept(
        new ClassVisitor(Opcodes.ASM9) {
          @Override
          public MethodVisitor visitMethod(
              int access,
              String name,
              String desc,
              @Nullable String signature,
              String @Nullable [] exceptions) {
            return new MethodVisitor(Opcodes.ASM9) {
              @Override
              public void visitMaxs(int maxStack, int maxLocals) {
                variables.put(name + desc, maxLocals);
              }
            };
          }
        },
        ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
    return variables;
  }

  private static boolean indirect(String owner, String name) {
    return (owner.equals(Type.getInternalName(Crossings.class)) && name.equals("entered"))
        || (owner.equals("java/lang/reflect/Method") && name.equals("invoke"))
        || (owner.equals("java/lang/reflect/Constructor") && name.equals("newInstance"))
        || (owner.equals("java/lang/invoke/MethodHandle") && name.startsWith("invoke"))
        || (owner.equals("java/lang/Thread") && name.equals("start"));
  }
}
