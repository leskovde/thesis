package trial;
import java.io.*; import java.lang.reflect.*; import java.util.*;
/** Portable object-graph snapshot: keeps aliasing and cycles, restores in a fresh JVM. Refuses what it cannot save. */
public final class Snap {
  public static final class Unsupported extends RuntimeException { public Unsupported(String m){super(m,null,false,false);} }
  static final int MAX=200_000; static final sun.misc.Unsafe U;
  static { try{ Field f=sun.misc.Unsafe.class.getDeclaredField("theUnsafe"); f.setAccessible(true); U=(sun.misc.Unsafe)f.get(null);}catch(Exception e){throw new Error(e);} }
  /** nodes[0..]; ref encoding: value objects are stored directly, graph objects as int[]{index}. */
  public static final class Node implements Serializable { public String kind,type; public String[] names; public Object[] vals; }
  public static final class Graph implements Serializable { public List<Node> nodes=new ArrayList<>(); public Object root; }
  static final Map<Class<?>,Field[]> FIELDS=new HashMap<>();
  static synchronized Field[] fields(Class<?> c){ return FIELDS.computeIfAbsent(c,k->{ List<Field> l=new ArrayList<>();
    for(Class<?> x=k;x!=null&&x!=Object.class;x=x.getSuperclass()) for(Field f:x.getDeclaredFields()){ if(Modifier.isStatic(f.getModifiers())) continue;
      if(Throwable.class.isAssignableFrom(x)&&x==Throwable.class&&!f.getName().equals("detailMessage")&&!f.getName().equals("cause")) continue; f.setAccessible(true); l.add(f);} 
    l.sort(Comparator.comparing((Field f)->f.getDeclaringClass().getName()).thenComparing(Field::getName)); return l.toArray(new Field[0]); }); }
  /** Objects held in static final fields keep their identity: they are saved as a reference to that field. */
  static final IdentityHashMap<Object,String> CONST=new IdentityHashMap<>(); static final Set<Class<?>> SEEN=new HashSet<>();
  static synchronized void constants(Class<?> c){ for(Class<?> x=c;x!=null&&SEEN.add(x);x=x.getSuperclass()) for(Field f:x.getDeclaredFields()){ int m=f.getModifiers(); if(!Modifier.isStatic(m)||!Modifier.isFinal(m)||f.getType().isPrimitive()) continue;
      try{ f.setAccessible(true); Object v=f.get(null); if(!direct(v)&&!(v instanceof Class)&&!(v instanceof Enum)) CONST.putIfAbsent(v,x.getName()+"#"+f.getName()); }catch(Exception|LinkageError e){} } }
  static boolean direct(Object o){ return o==null||o instanceof String||o instanceof Number&&o.getClass().getName().matches("java\\.lang\\.(Integer|Long|Short|Byte|Float|Double)")||o instanceof Character||o instanceof Boolean; }
  public static Graph save(Object root){ Graph g=new Graph(); IdentityHashMap<Object,Integer> ids=new IdentityHashMap<>(); ArrayDeque<Object> q=new ArrayDeque<>(); g.root=ref(root,g,ids,q);
    while(!q.isEmpty()){ Object o=q.poll(); fill(o,g.nodes.get(ids.get(o)),g,ids,q);} return g; }
  static Object ref(Object o,Graph g,IdentityHashMap<Object,Integer> ids,ArrayDeque<Object> q){
    if(direct(o)) return o; Integer i=ids.get(o); if(i==null){ if(g.nodes.size()>=MAX) throw new Unsupported("graph too large"); i=g.nodes.size(); ids.put(o,i); Node nn=new Node(); g.nodes.add(nn); String k; synchronized(Snap.class){ k=CONST.get(o);} if(k!=null){ nn.kind="const"; nn.type=k; nn.vals=new Object[0]; } else q.add(o);} return new int[]{i}; }
  static void fill(Object o,Node n,Graph g,IdentityHashMap<Object,Integer> ids,ArrayDeque<Object> q){
    Class<?> c=o.getClass(); n.type=c.getName();
    if(o instanceof Class){ n.kind="class"; n.vals=new Object[]{((Class<?>)o).getName()}; return; }
    if(o instanceof Enum){ n.kind="enum"; n.type=((Enum<?>)o).getDeclaringClass().getName(); n.vals=new Object[]{((Enum<?>)o).name()}; return; }
    if(c==Object.class){ n.kind="obj"; n.names=new String[0]; n.vals=new Object[0]; return; }
    if(o instanceof Thread||o instanceof ClassLoader||o instanceof FileDescriptor||o instanceof Member||o instanceof java.lang.ref.Reference||n.type.contains("$$Lambda")) throw new Unsupported(n.type); 
    if(c.isArray()){ n.kind="arr"; int len=Array.getLength(o); if(c.getComponentType().isPrimitive()){ Object copy=Array.newInstance(c.getComponentType(),len); System.arraycopy(o,0,copy,0,len); n.vals=new Object[]{copy}; n.kind="parr"; return; }
      n.vals=new Object[len]; for(int i=0;i<len;i++) n.vals[i]=ref(Array.get(o,i),g,ids,q); return; }
    if(c==HashMap.class||c==LinkedHashMap.class){ n.kind="map"; Map<?,?> m=(Map<?,?>)o; n.vals=new Object[m.size()*2]; int i=0; for(Map.Entry<?,?> e:m.entrySet()){ n.vals[i++]=ref(e.getKey(),g,ids,q); n.vals[i++]=ref(e.getValue(),g,ids,q);} return; }
    n.kind="obj"; constants(c); Field[] fs=fields(c); n.names=new String[fs.length]; n.vals=new Object[fs.length];
    try{ for(int i=0;i<fs.length;i++){ n.names[i]=fs[i].getDeclaringClass().getName()+"#"+fs[i].getName(); n.vals[i]=ref(fs[i].get(o),g,ids,q);} }catch(IllegalAccessException e){ throw new Unsupported("access "+n.type); } }
  static Class<?> cls(String n) throws ClassNotFoundException { return Class.forName(n,true,ClassLoader.getSystemClassLoader()); }
  public static Object load(Graph g) throws Exception { int N=g.nodes.size(); Object[] o=new Object[N];
    for(int i=0;i<N;i++){ Node n=g.nodes.get(i); switch(n.kind){
      case "class": o[i]=prim((String)n.vals[0]); break;
      case "const": { Field f=cls(n.type.substring(0,n.type.indexOf('#'))).getDeclaredField(n.type.substring(n.type.indexOf('#')+1)); f.setAccessible(true); o[i]=f.get(null); break; }
      case "enum": for(Object k:cls(n.type).getEnumConstants()) if(((Enum<?>)k).name().equals(n.vals[0])) o[i]=k; break;
      case "parr": { Object s=n.vals[0]; int l=Array.getLength(s); o[i]=Array.newInstance(s.getClass().getComponentType(),l); System.arraycopy(s,0,o[i],0,l); break; }
      case "arr": o[i]=Array.newInstance(cls(n.type).getComponentType(),n.vals.length); break;
      case "map": o[i]=n.type.endsWith("LinkedHashMap")?new LinkedHashMap<>():new HashMap<>(); break;
      default: o[i]=n.type.equals("java.lang.Object")?new Object():U.allocateInstance(cls(n.type)); } }
    for(int i=0;i<N;i++){ Node n=g.nodes.get(i); if(n.kind.equals("arr")) for(int j=0;j<n.vals.length;j++) Array.set(o[i],j,get(n.vals[j],o));
      else if(n.kind.equals("obj")&&n.names.length>0){ Map<String,Object> v=new HashMap<>(); for(int j=0;j<n.names.length;j++) v.put(n.names[j],get(n.vals[j],o));
        for(Field f:fields(o[i].getClass())){ String k=f.getDeclaringClass().getName()+"#"+f.getName(); if(v.containsKey(k)) f.set(o[i],v.get(k)); } } }
    // maps last, so that keys already have their fields; reverse order puts inner maps first
    for(int i=N-1;i>=0;i--){ Node n=g.nodes.get(i); if(n.kind.equals("map")){ @SuppressWarnings("unchecked") Map<Object,Object> m=(Map<Object,Object>)o[i]; for(int j=0;j<n.vals.length;j+=2) m.put(get(n.vals[j],o),get(n.vals[j+1],o)); } }
    return get(g.root,o); }
  static Object get(Object r,Object[] o){ return r instanceof int[]?o[((int[])r)[0]]:r; }
  static Class<?> prim(String n) throws Exception { switch(n){case "int":return int.class;case "long":return long.class;case "boolean":return boolean.class;case "byte":return byte.class;case "char":return char.class;case "short":return short.class;case "float":return float.class;case "double":return double.class;case "void":return void.class;} return cls(n); }
  /** Canonical text; two graphs with equal text are structurally identical, aliasing included. */
  public static String text(Graph g){ StringBuilder b=new StringBuilder(); b.append(v(g.root)); int i=0; for(Node n:g.nodes){ b.append("\n").append(i++).append(':').append(n.type).append('{'); 
      for(int j=0;j<n.vals.length;j++){ if(n.names!=null) b.append(n.names[j].substring(n.names[j].indexOf('#')+1)).append('='); b.append(v(n.vals[j])).append(','); } b.append('}'); } return b.toString(); }
  static String v(Object x){ if(x==null) return "null"; if(x instanceof int[]&&((int[])x).length==1) return "@"+((int[])x)[0]; if(x instanceof String) return "\""+x+"\""; if(x instanceof char[]) return "c"+Arrays.toString((char[])x); if(x instanceof byte[]) return "b"+Arrays.toString((byte[])x);
    if(x.getClass().isArray()){ StringBuilder s=new StringBuilder("["); for(int i=0;i<Array.getLength(x);i++) s.append(Array.get(x,i)).append(' '); return s+"]"; } return x.getClass().getSimpleName().charAt(0)+":"+x; }
}
