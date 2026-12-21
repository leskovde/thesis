package adbg;
import java.io.*; import java.lang.instrument.*; import java.util.*; import java.util.jar.JarFile;
import net.bytebuddy.agent.builder.*; import net.bytebuddy.asm.Advice; import net.bytebuddy.implementation.bytecode.assign.Assigner;
import static net.bytebuddy.matcher.ElementMatchers.*;
public class Agent {
  static ResettableClassFileTransformer active; static Instrumentation inst;
  public static void agentmain(String args,Instrumentation i) throws Exception {
    String[] a=args.split(",");
    if(a[0].equals("stop")){ boolean ok=active.reset(inst,AgentBuilder.RedefinitionStrategy.RETRANSFORMATION); Recorder.out.println("#reset="+ok); Recorder.out.flush(); return; }
    inst=i; inst.appendToBootstrapClassLoaderSearch(new JarFile(a[1])); Start.go(a[2]);
  }
  static class Start { static void go(String file) throws Exception {
    Recorder.out=new PrintWriter(new BufferedWriter(new FileWriter(file)),false); long t=System.nanoTime();
    active=new AgentBuilder.Default().disableClassFormatChanges().ignore(none())
      .with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION).with(AgentBuilder.Listener.StreamWriting.toSystemError().withErrorsOnly())
      .type(named("Shop$Account")).transform((b,td,cl,m,pd)->b.visit(Advice.to(Probe.class).on(named("withdraw"))))
      .type(named("java.nio.file.Files")).transform((b,td,cl,m,pd)->b.visit(Advice.to(Probe.class).on(named("readString").and(takesArguments(1)))))
      .installOn(inst);
    Recorder.out.println("#installMs="+(System.nanoTime()-t)/1e6);
  } }
  static class Probe {
    @Advice.OnMethodEnter static String in(@Advice.Origin("#t.#m#s") String m,@Advice.This(optional=true) Object self,@Advice.AllArguments Object[] args){ return Recorder.enter(m,self,args); }
    @Advice.OnMethodExit(onThrowable=Throwable.class) static void out(@Advice.Enter String h,@Advice.Return(typing=Assigner.Typing.DYNAMIC) Object r,@Advice.Thrown Throwable t){ Recorder.exit(h,r,t); }
  }
}
