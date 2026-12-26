package app.myclones.ui; import java.util.*;
public class ChoiceTest { static int bad=0;
 static void t(String want,boolean main,String... path){ Set<String> f=new HashSet<String>(Arrays.asList("c2","c3","c4")); if(main) f.add("m");
  String got=RouteChoice.decide(Arrays.asList(path),f,"m",main); boolean ok=want==null?got==null:want.equals(got); if(!ok)bad++; System.out.println((ok?"ok   ":"BAD  ")+Arrays.toString(path)+" main="+main+" -> "+(got==null?"ask":got)); }
 public static void main(String[] a){ t("c2",true,"c2"); t("c3",true,"c2","c3"); t("c2",true,"c3","m","c2"); t("m",true,"c2","m"); t("m",true); t("m",true,"mail"); t("m",true,"m","mail");
  t(null,true,"c3","mail"); t(null,true,"m","c3","mail"); t("c4",true,"mail","c4"); t(null,false); t("c2",false,"c2"); t(null,false,"mail"); System.out.println(bad==0?"ALL OK":"FAILED "+bad); } }
