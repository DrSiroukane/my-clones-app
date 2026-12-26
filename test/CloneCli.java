import app.myclones.engine.*;
import java.io.*; import java.util.*;
public class CloneCli {
  public static void main(String[] a) throws Exception {
    // out label simple(0/1) existingClonePkg|- takenCsv apk...
    final Set<String> taken=new HashSet<String>(Arrays.asList(a[4].split(",")));
    CloneEngine.Request r=new CloneEngine.Request(); r.outputDir=new File(a[0]); r.label=a[1]; r.simple=a[2].equals("1");
    r.clonePackage=a[3].equals("-")?null:a[3]; r.apks=new ArrayList<File>(); for(int i=5;i<a.length;i++) r.apks.add(new File(a[i]));
    long t=System.currentTimeMillis();
    CloneEngine.Result x=CloneEngine.clone(r,new CloneEngine.Env(){
      public boolean packageExists(String n){return taken.contains(n);} public String authorityOwner(String n){return taken.contains(n)?"x":null;}
      public String permissionOwner(String n){return null;} public String accountTypeOwner(String n){return null;}
      public String resolveString(int id){System.out.println("resolve 0x"+Integer.toHexString(id)); return System.getProperty("res."+Integer.toHexString(id));}
      public void progress(int p){} }, Signer.loadOrCreate(new File("test/key.bin")));
    System.out.println(x.originalPackage+" -> "+x.clonePackage+" notes="+x.notes+" ms="+(System.currentTimeMillis()-t));
  }
}
