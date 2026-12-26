import app.myclones.engine.*; import java.io.*; import java.nio.file.*; import java.util.*;
public class LinkCli { public static void main(String[] a) throws Exception {
  byte[] code=Files.readAllBytes(Paths.get("build/assets/link.dex")); File out=new File(a[0]); out.getParentFile().mkdirs();
  int n=LinkHelper.make(Arrays.asList(new File(a[1])),code,a[2],a[3],7,out,new CloneEngine.Env(){
   public boolean packageExists(String n){return false;} public String authorityOwner(String n){return null;} public String permissionOwner(String n){return null;} public String accountTypeOwner(String n){return null;}
   public String resolveString(int id){return System.getProperty("res."+Integer.toHexString(id));} public void progress(int p){} }, Signer.loadOrCreate(new File("test/key.bin")));
  System.out.println(a[2]+" -> "+LinkHelper.nameFor(a[2])+" filters="+n); } }
