package trial;
import java.io.Serializable;
public class Call implements Serializable { public int id,depth; public String target,test,site,skipped; public Snap.Graph pre; public String out,post; public boolean threw; public String locale,zone; }
