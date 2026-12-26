package app.myclones.ui;
public class AddressTest { static int bad=0;
 static void t(String in,String want){ String g=WebAddress.clean(in); boolean ok=want==null?g==null:want.equals(g); if(!ok){bad++; System.out.println("BAD "+in+" -> "+g);} }
 public static void main(String[] a){ t("claude.ai","https://claude.ai/"); t(" https://claude.ai/new ","https://claude.ai/new"); t("http://example.com","https://example.com/"); t("HTTPS://Example.com/a?b=c","HTTPS://Example.com/a?b=c");
  t("example.com?x=1","https://example.com?x=1"); t("","" .isEmpty()?null:null); t("claude",null); t("file:///etc/x",null); t("javascript://a.b/x",null); t("intent://a.b",null); t("a b.com",null); t("https://user:pw@evil.com/",null); t("https://.com",null);
  if(!WebAddress.host("https://www.Example.com/x").equals("example.com")) bad++; if(!WebAddress.google("mail.google.com")||WebAddress.google("notgoogle.com")) bad++;
  System.out.println(bad==0?"ADDRESS OK":"FAILED "+bad);} }
