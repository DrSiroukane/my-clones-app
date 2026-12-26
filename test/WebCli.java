import app.myclones.engine.*; import java.io.*; import java.nio.file.*;
/** out label address: makes a web copy from the built template. */
public class WebCli { public static void main(String[] a) throws Exception {
  byte[] back=Files.readAllBytes(Paths.get("web/res/drawable-nodpi/icon_front.png")), front=Files.readAllBytes(Paths.get("web/res/drawable-nodpi/icon_back.png"));
  File out=new File(a[0]); out.getParentFile().mkdirs();
  WebCopy.make(new File("build/assets/web.apk"),out,WebCopy.PREFIX+"x19abc",a[1],a[2],back,front,Signer.loadOrCreate(new File("test/key.bin")));
  System.out.println("made, template version "+WebCopy.VERSION); } }
