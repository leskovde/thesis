package trial;
import org.junit.runner.*; import org.junit.runner.notification.*;
public class RunTests { public static void main(String[] a) throws Exception { JUnitCore c=new JUnitCore(); c.addListener(new RunListener(){ public void testStarted(Description d){ Rec.test=d.getClassName()+"::"+d.getMethodName(); } });
  Class<?>[] k=new Class<?>[a.length-1]; for(int i=1;i<a.length;i++) k[i-1]=Class.forName(a[i]); Result r=c.run(k); System.out.println("tests="+r.getRunCount()+" failures="+r.getFailureCount()); Rec.dump(a[0]); System.exit(0);} }
