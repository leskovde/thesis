package trial;
import java.io.*; import java.util.*;
public final class Rec {
  public static volatile String test="?"; static final int CAP=100000; static boolean busy; static int n,depth; public static final List<Call> CALLS=new ArrayList<>(); static int over;
  public static synchronized Call enter(String target,Object self,Object[] args){ if(busy) return null; busy=true; try{ if(n>=CAP){over++; return null;} Call c=new Call(); c.id=n++; c.target=target.replace('|','#'); c.test=test; c.depth=depth++; c.locale=Locale.getDefault().toLanguageTag(); c.zone=TimeZone.getDefault().getID();
      StackTraceElement[] st=new Throwable().getStackTrace(); if(st.length>2) c.site=st[2].getFileName()+":"+st[2].getLineNumber();
      try{ if(self!=null) Snap.constants(self.getClass()); c.pre=Snap.save(new Object[]{self,args}); }catch(Throwable t){ c.skipped=t.getClass().getSimpleName()+": "+t.getMessage(); } CALLS.add(c); return c; } finally{busy=false;} }
  public static synchronized void exit(Call c,Object ret,Throwable t,Object self,Object[] args){ if(c==null) return; busy=true; try{ depth--; c.threw=t!=null; try{ c.out=out(ret,t); c.post=Snap.text(Snap.save(new Object[]{self,args})); }catch(Throwable x){ c.skipped="outcome "+x.getClass().getSimpleName()+": "+x.getMessage(); } }finally{busy=false;} }
  public static String out(Object ret,Throwable t){ return t!=null?"THROW "+t.getClass().getName()+": "+t.getMessage():"RET "+Snap.text(Snap.save(ret)); }
  public static void dump(String f) throws IOException { try(ObjectOutputStream o=new ObjectOutputStream(new BufferedOutputStream(new FileOutputStream(f)))){ o.writeInt(over); o.writeObject(new ArrayList<>(CALLS)); } }
}
