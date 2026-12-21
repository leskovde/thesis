import com.sun.tools.attach.*;
public class AttachTool { public static void main(String[] a) throws Exception { VirtualMachine v=VirtualMachine.attach(a[0]); try{ v.loadAgent(a[1],a[2]); } finally { v.detach(); } } }
