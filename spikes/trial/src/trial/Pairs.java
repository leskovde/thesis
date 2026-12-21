package trial;
import java.io.*; import java.lang.reflect.Array; import java.nio.file.*; import java.util.*;
/** gen: calls r1 r2 r3 triggers variants.bin plan.bin | score: name plan.bin vB.bin vF.bin */
public class Pairs {
  static class Unit { String path,from,to; Runnable toX,toY; } 
  static class Work { Call x,y; Snap.Graph gx,gy; List<Unit> units=new ArrayList<>(); boolean[] env=new boolean[2]; }
  static Snap.Graph copy(Snap.Graph g) throws Exception { ByteArrayOutputStream b=new ByteArrayOutputStream(); ObjectOutputStream o=new ObjectOutputStream(b); o.writeObject(g); o.flush(); return (Snap.Graph)new ObjectInputStream(new ByteArrayInputStream(b.toByteArray())).readObject(); }
  static boolean isRef(Object r){ return r instanceof int[]; }
  /** Lists differences as {nodeX, slotX, nodeY, slotY, kind, a,b,c,d}; kind 0 = replace slot, 1 = string hunk [a,b) of x vs [c,d) of y, 2 = array element. */
  static List<int[]> diff(Snap.Graph x,Snap.Graph y,List<String> names){ List<int[]> out=new ArrayList<>(); Set<Long> seen=new HashSet<>(); ArrayDeque<Object[]> q=new ArrayDeque<>(); q.add(new Object[]{x.root,y.root,-1,-1,-1,-1,"input"});
    while(!q.isEmpty()&&out.size()<5000){ Object[] e=q.poll(); Object a=e[0],b=e[1]; int nx=(int)e[2],sx=(int)e[3],ny=(int)e[4],sy=(int)e[5]; String p=(String)e[6];
      if(!isRef(a)||!isRef(b)){ if(!isRef(a)&&!isRef(b)&&Objects.equals(a,b)) continue; if(a instanceof String&&b instanceof String&&((String)a).length()*(long)((String)b).length()<4_000_000){ for(int[] h:hunks((String)a,(String)b)){ out.add(new int[]{nx,sx,ny,sy,1,h[0],h[1],h[2],h[3]}); names.add(p+" text"); } } else { out.add(new int[]{nx,sx,ny,sy,0,0,0,0,0}); names.add(p); } continue; }
      int i=((int[])a)[0],j=((int[])b)[0]; if(!seen.add(((long)i<<32)|j)) continue; Snap.Node m=x.nodes.get(i),n=y.nodes.get(j);
      if(m.kind.equals("parr")&&n.kind.equals("parr")&&m.type.equals(n.type)&&Array.getLength(m.vals[0])==Array.getLength(n.vals[0])){ for(int k=0;k<Array.getLength(m.vals[0]);k++) if(!Array.get(m.vals[0],k).equals(Array.get(n.vals[0],k))){ out.add(new int[]{i,k,j,k,2,0,0,0,0}); names.add(p+"["+k+"]"); } continue; }
      if(m.kind.equals("parr")||!m.kind.equals(n.kind)||!m.type.equals(n.type)||m.vals.length!=n.vals.length||m.kind.equals("enum")&&!m.vals[0].equals(n.vals[0])||m.kind.equals("class")&&!m.vals[0].equals(n.vals[0])){ if(nx>=0){ out.add(new int[]{nx,sx,ny,sy,0,0,0,0,0}); names.add(p); } continue; }
      for(int k=0;k<m.vals.length;k++){ String l=m.names!=null?"."+m.names[k].substring(m.names[k].indexOf('#')+1):"["+k+"]"; if(p.equals("input")) l=k==0?" receiver":" args"; q.add(new Object[]{m.vals[k],n.vals[k],i,k,j,k,p+l}); } } return out; }
  static List<int[]> hunks(String a,String b){ int n=a.length(),m=b.length(); int[][] L=new int[n+1][m+1]; for(int i=n-1;i>=0;i--) for(int j=m-1;j>=0;j--) L[i][j]=a.charAt(i)==b.charAt(j)?L[i+1][j+1]+1:Math.max(L[i+1][j],L[i][j+1]);
    List<int[]> r=new ArrayList<>(); int i=0,j=0; while(i<n||j<m){ if(i<n&&j<m&&a.charAt(i)==b.charAt(j)){i++;j++;continue;} int s=i,t=j; while((i<n||j<m)&&!(i<n&&j<m&&a.charAt(i)==b.charAt(j))){ if(j>=m||i<n&&L[i+1][j]>=L[i][j+1]) i++; else j++; } r.add(new int[]{s,i,t,j}); } return r; }
  /** dst with one difference taken from src. swap=true when dst is the y side. */
  static Snap.Graph apply(Snap.Graph dst0,Snap.Graph src,int[] u,boolean swap) throws Exception { Snap.Graph d=copy(dst0),s=copy(src); int dn=swap?u[2]:u[0],ds=swap?u[3]:u[1],sn=swap?u[0]:u[2],ss=swap?u[1]:u[3];
    if(u[4]==2){ Array.set(d.nodes.get(dn).vals[0],ds,Array.get(s.nodes.get(sn).vals[0],ss)); return d; }
    if(u[4]==1){ int a=swap?u[7]:u[5],b=swap?u[8]:u[6],c=swap?u[5]:u[7],e=swap?u[6]:u[8]; String v=(String)d.nodes.get(dn).vals[ds],w=(String)s.nodes.get(sn).vals[ss]; d.nodes.get(dn).vals[ds]=v.substring(0,a)+w.substring(c,e)+v.substring(b); return d; }
    int off=d.nodes.size(); for(Snap.Node n:s.nodes){ if(!n.kind.equals("parr")) for(int k=0;k<n.vals.length;k++) if(isRef(n.vals[k])) n.vals[k]=new int[]{((int[])n.vals[k])[0]+off}; } Object v=s.nodes.get(sn).vals[ss]; d.nodes.addAll(s.nodes); d.nodes.get(dn).vals[ds]=v; return d; }
  static int envDiff(Call a,Call b){ return (a.locale.equals(b.locale)?0:1)+(a.zone.equals(b.zone)?0:1); }
  static Call var(Call base,Snap.Graph g,int id){ Call c=new Call(); c.id=id; c.target=base.target; c.locale=base.locale; c.zone=base.zone; c.pre=g; return c; }
  public static void main(String[] a) throws Exception { if(a[0].equals("gen")) gen(a); else score(a); }
  static void gen(String[] a) throws Exception { List<Call> cs=Replay.read(a[1]); Map<Integer,String[]> b=Report.r(a[2]),b2=Report.r(a[3]),f=Report.r(a[4]); Set<String> trig=new HashSet<>(Files.readAllLines(Path.of(a[5]))); Call x=null; List<Call> ok=new ArrayList<>();
    for(Call c:cs){ if(c.skipped!=null) continue; String[] r=b.get(c.id),y=f.get(c.id); if(!r[0].equals(c.out)||!r[1].equals(c.post)||!Arrays.equals(r,b2.get(c.id))||y[0].startsWith("REPLAY-ERROR")) continue; if(!Arrays.equals(r,y)){ if(x==null&&trig.contains(c.test)) x=c; } else ok.add(c); }
    List<Call> vs=new ArrayList<>(); List<String> plan=new ArrayList<>(); if(x!=null){ final Call X=x; ok.removeIf(c->!c.target.equals(X.target)); Call best=null; int bd=Integer.MAX_VALUE; Random rnd=new Random(42); 
      for(Call c:ok){ int d=envDiff(x,c)+diff(x.pre,c.pre,new ArrayList<>()).size(); if(d<bd&&d>0){ bd=d; best=c; } }
      List<Call> ps=new ArrayList<>(); if(best!=null){ ps.add(best); for(int i=0;i<20;i++) ps.add(ok.get(rnd.nextInt(ok.size()))); }
      for(int p=0;p<ps.size();p++){ Call y=ps.get(p); List<String> nm=new ArrayList<>(); List<int[]> us=diff(x.pre,y.pre,nm); int tot=us.size()+envDiff(x,y),used=0;
        if(!x.locale.equals(y.locale)){ Call v=var(x,x.pre,vs.size()); v.locale=y.locale; vs.add(v); Call w=var(y,y.pre,vs.size()); w.locale=x.locale; vs.add(w); plan.add(p+"|"+tot+"|"+v.id+"|locale: failing="+x.locale+", passing="+y.locale); used++; }
        if(!x.zone.equals(y.zone)){ Call v=var(x,x.pre,vs.size()); v.zone=y.zone; vs.add(v); Call w=var(y,y.pre,vs.size()); w.zone=x.zone; vs.add(w); plan.add(p+"|"+tot+"|"+v.id+"|time zone"); used++; }
        for(int i=0;i<us.size()&&used<10;i++,used++){ int id=vs.size(); vs.add(var(x,apply(x.pre,y.pre,us.get(i),false),id)); vs.add(var(y,apply(y.pre,x.pre,us.get(i),true),id+1)); plan.add(p+"|"+tot+"|"+id+"|"+nm.get(i)+": "+show(x.pre,us.get(i),false)+" vs "+show(y.pre,us.get(i),true)); }
        if(tot==0) plan.add(p+"|0|-1|identical input"); } }
    try(ObjectOutputStream o=new ObjectOutputStream(new FileOutputStream(a[6]))){ o.writeInt(0); o.writeObject(new ArrayList<>(vs)); } Files.write(Path.of(a[7]),plan); System.out.println("partners available: "+ok.size()+(x==null?"  NO FAILING CALL":"")); }
  static String show(Snap.Graph g,int[] u,boolean y){ int n=y?u[2]:u[0],s=y?u[3]:u[1]; Object v=u[4]==2?Array.get(g.nodes.get(n).vals[0],s):g.nodes.get(n).vals[s]; String t=u[4]==1?"\""+((String)v).substring(y?u[7]:u[5],y?u[8]:u[6])+"\" in \""+v+"\"":isRef(v)?g.nodes.get(((int[])v)[0]).type:String.valueOf(v); t=t.replace("\n","\\n").replace("\r","\\r"); return t.length()>70?t.substring(0,70)+"..":t; }
  static void score(String[] a) throws Exception { Map<Integer,String[]> b=Report.r(a[3]),f=Report.r(a[4]); Map<Integer,Integer> tot=new TreeMap<>(); Map<Integer,String> win=new TreeMap<>(); for(String l:Files.readAllLines(Path.of(a[2]))){ String[] p=l.split("\\|",4); int k=Integer.parseInt(p[0]),id=Integer.parseInt(p[2]); tot.put(k,Integer.parseInt(p[1])); if(id<0) continue; int x=exp(b,f,id),y=exp(b,f,id+1); if(x==0&&y==1) win.putIfAbsent(k,p[3]); }
    if(tot.isEmpty()){ System.out.printf("%-8s no pair possible%n",a[1]); return; } int rw=0,rn=0; double rd=0; for(int k=1;k<=20;k++){ rd+=tot.get(k); if(win.containsKey(k)){ rw++; if(tot.get(k)>1) rn++; } } boolean w=win.containsKey(0);
    System.out.printf("%-8s ours: %d differences, %s | random: %.1f differences on average, reciprocal %d/20 (non-trivial %d)%n",a[1],tot.get(0),!w?"NO reciprocal pair":tot.get(0)==1?"reciprocal but TRIVIAL":"RECIPROCAL (non-trivial)",rd/20,rw,rn); if(w) System.out.println("      cause shown: "+win.get(0)); }
  /** 1 exposes the bug, 0 does not, -1 invalid */
  static int exp(Map<Integer,String[]> b,Map<Integer,String[]> f,int id){ String[] x=b.get(id),y=f.get(id); if(x[0].startsWith("REPLAY-ERROR")||y[0].startsWith("REPLAY-ERROR")) return -1; return Arrays.equals(x,y)?0:1; }
}
