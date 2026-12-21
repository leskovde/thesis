package adbg;
import java.io.*; import java.lang.reflect.*; import java.util.*; import java.util.concurrent.atomic.*;
public final class Recorder {
  static final AtomicLong IDS=new AtomicLong(); static final ThreadLocal<Boolean> BUSY=new ThreadLocal<>();
  public static volatile PrintWriter out;
  public static String enter(String m,Object self,Object[] args){
    if(out==null||BUSY.get()!=null) return null; BUSY.set(true);
    try{ StringBuilder b=new StringBuilder(); b.append(IDS.incrementAndGet()).append('|').append(m).append('|').append(Thread.currentThread().getName()).append('|');
      b.append(state(self)); for(Object x:args) b.append('|').append(val(x));
      StackTraceElement[] st=new Throwable().getStackTrace(); // [0]=enter [1]=target [2]=caller
      return b.append("|@").append(st.length>2?st[2].getFileName()+":"+st[2].getLineNumber():"?").toString();
    }catch(Throwable t){return "ERR "+t;} finally{BUSY.remove();}
  }
  public static void exit(String head,Object ret,Throwable t){
    if(head==null) return; PrintWriter p=out; if(p==null) return; BUSY.set(true);
    try{ p.println(head+"|"+(t!=null?"thr:"+t.getMessage():"ret:"+val(ret))); }finally{BUSY.remove();}
  }
  static String val(Object x){ if(x==null) return "null"; if(x instanceof String s) return "s:"+s.replace("\n","\\n"); if(x instanceof int[] i) return Arrays.toString(i).replace(" ",""); return String.valueOf(x); }
  static String state(Object s) throws Exception { if(s==null) return "static"; for(Field f:s.getClass().getDeclaredFields()) if(f.getName().equals("balance")){ f.setAccessible(true); return ""+f.get(s);} return "obj"; }
}
