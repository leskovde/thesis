import java.io.*; import java.nio.file.*; import java.util.*; import java.util.concurrent.atomic.*;
/** Long-running app. Launched WITHOUT any agent. Writes its own ground truth of every call. */
public class Shop {
  static class Account {
    private int balance; private final String owner;
    Account(String o,int b){owner=o;balance=b;}
    int withdraw(String who,int amount,int[] tags){
      if(amount>balance) throw new IllegalStateException("insufficient:"+balance+"<"+amount);
      balance-=amount; tags[0]=-1; return balance;
    }
  }
  public static void main(String[] a) throws Exception {
    Path f=Path.of(a[0],"data.txt"); Files.writeString(f,"x");
    for(int t=0;t<3;t++){ final int id=t;
      Thread th=new Thread(()->run(id,a[0],f),"worker-"+t); th.start(); }
  }
  static void run(int id,String dir,Path f){
    try(PrintWriter truth=new PrintWriter(new FileWriter(dir+"/truth-"+id+".log"))){
      Random r=new Random(id); Account acc=new Account("owner-"+id,500); long last=System.nanoTime(), maxGap=0;
      for(int i=0;!Files.exists(Path.of(dir,"stop"));i++){
        int amt=r.nextInt(300), before=acc.balance; String who=(i%7==0)?null:"c\"\u010d\n"+i; String out;
        int[] tags={i,id};
        try{ out="ret:"+acc.withdraw(who,amt,tags); }catch(IllegalStateException e){ out="thr:"+e.getMessage(); acc=new Account("owner-"+id,500+i%50); }
        truth.println("worker-"+id+"|"+before+"|"+(who==null?"null":"s:"+who.replace("\n","\\n"))+"|"+amt+"|["+i+","+id+"]|"+out);
        if(i%50==0) Files.readString(f);
        long n=System.nanoTime(); maxGap=Math.max(maxGap,n-last); last=n; Thread.sleep(1);
        last=System.nanoTime();
      }
      truth.println("#maxGapMs="+maxGap/1e6);
    }catch(Exception e){e.printStackTrace();}
  }
}
