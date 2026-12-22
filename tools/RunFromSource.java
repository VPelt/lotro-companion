import java.io.*;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.*;
import java.util.jar.JarFile;
import java.util.stream.*;
import javax.tools.ToolProvider;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Element;

/**
 * Builds the entire checked-out Companion source tree with a local JDK and
 * the libraries/data named in an installed distribution's launcher.xml.
 * The distribution's own application JAR is deliberately excluded.
 */
public class RunFromSource {
  private static final String MAIN = "delta.games.lotro.Main";
  private static final String MAIN_CLASS = "delta/games/lotro/Main.class";
  private static final String CONTROLLER = "delta/games/lotro/gui/clientImport/ClientImportDialogController.class";
  private static final String PAHO_CLASS = "org/eclipse/paho/client/mqttv3/MqttClient.class";
  private static final String PAHO_NAME = "org.eclipse.paho.client.mqttv3-1.2.5.jar";
  private static final String PAHO_URL = "https://repo.maven.apache.org/maven2/org/eclipse/paho/org.eclipse.paho.client.mqttv3/1.2.5/" + PAHO_NAME;

  public static void main(String[] args) throws Exception {
    if(args.length==0 || Arrays.asList(args).contains("--help")) {
      System.out.println("Usage: java tools/RunFromSource.java <installed-Companion-directory> [--build-only | --debug] [--paho <local-jar>]");
      System.out.println("Run from the root of your checkout with JDK 17+. Close the normal Companion before launching.");
      return;
    }
    boolean buildOnly=false;
    boolean debug=false;
    Path providedPaho=null;
    for(int i=1;i<args.length;i++) {
      if("--build-only".equals(args[i])) buildOnly=true;
      else if("--debug".equals(args[i])) debug=true;
      else if("--paho".equals(args[i]) && i+1<args.length) providedPaho=Paths.get(args[++i]).toRealPath();
      else throw new IllegalArgumentException("Unknown or incomplete option: "+args[i]);
    }
    if(buildOnly && debug) throw new IllegalArgumentException("--build-only and --debug cannot be combined.");
    Path repo=Paths.get("").toRealPath();
    Path src=repo.resolve("src/main/java");
    Path resources=repo.resolve("src/main/resources");
    Path install=Paths.get(args[0]).toRealPath();
    if(!Files.isRegularFile(src.resolve("delta/games/lotro/Main.java")) ||
        !Files.isRegularFile(src.resolve("delta/games/lotro/integration/mqtt/HomeAssistantMqttExport.java")))
      throw new IOException("Run from the checkout of the MQTT branch.");
    if(ToolProvider.getSystemJavaCompiler()==null) throw new IOException("Use a full JDK 17+, not a JRE.");
    if(!Files.isDirectory(resources)) throw new IOException("Checkout has no source resources.");
    if(!Files.isDirectory(install.resolve("data"))) throw new IOException("Companion game data directory not found.");
    List<Path> libs=readLauncher(install);

    Path build=repo.resolve("target/local-dev");
    Files.createDirectories(build);
    Path paho=providedPaho==null?downloadPaho(build):providedPaho;
    if(!hasEntry(paho,PAHO_CLASS)) throw new IOException("The Paho dependency is not the expected MQTT v3 client JAR.");
    libs.add(paho);
    String cp=join(libs);
    List<Path> sources;
    try(Stream<Path> paths=Files.walk(src)) {
      sources=paths.filter(p->Files.isRegularFile(p)&&p.toString().endsWith(".java"))
        .sorted().collect(Collectors.toList());
    }
    Path classes=Files.createTempDirectory(build,"classes-");
    List<String> options=new ArrayList<>(Arrays.asList("--release","8","-g","-proc:none","-encoding","UTF-8","-classpath",cp,"-d",classes.toString()));
    sources.forEach(p->options.add(p.toString()));
    System.out.println("Compiling "+sources.size()+" Java source files against "+libs.size()+" libraries/resources.");
    int code=ToolProvider.getSystemJavaCompiler().run(null,System.out,System.err,options.toArray(new String[0]));
    if(code!=0) throw new IOException("Source build failed. Check the installed dependency versions against pom.xml.");
    if(!Files.isRegularFile(classes.resolve(MAIN_CLASS)) || !Files.isRegularFile(classes.resolve(CONTROLLER)))
      throw new IOException("Build did not produce the Companion main class and import controller.");
    System.out.println("Source build successful: "+classes);
    if(buildOnly) return;
    List<Path> runtime=new ArrayList<>();
    runtime.add(classes);
    runtime.add(resources);
    runtime.addAll(libs);

    Path java=Paths.get(System.getProperty("java.home"),"bin",System.getProperty("os.name").startsWith("Windows")?"java.exe":"java");
    Path argfile=classes.resolveSibling(classes.getFileName()+".args");
    // Enable JDWP only for the child application JVM, and only on loopback.
    String debugOption=debug?"-agentlib:jdwp=transport=dt_socket,server=y,suspend=y,address=127.0.0.1:5005\n":"";
    Files.writeString(argfile,"-Xms256m\n-Xmx1024m\n-Duser.language=en\n"+debugOption+"-cp\n"+quote(join(runtime))+"\n"+MAIN+"\n",StandardCharsets.UTF_8,StandardOpenOption.CREATE_NEW);
    System.out.println("Starting freshly compiled Companion (not the installed application JAR).");
    System.out.println("Using existing data and preferences; do not run the stock Companion in parallel.");
    int exit=new ProcessBuilder(java.toString(),"@"+argfile).directory(install.toFile()).inheritIO().start().waitFor();
    if(exit!=0) System.exit(exit);
  }

  private static List<Path> readLauncher(Path install) throws Exception {
    var factory=DocumentBuilderFactory.newInstance();
    factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING,true);
    factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl",true);
    factory.setFeature("http://xml.org/sax/features/external-general-entities",false);
    factory.setFeature("http://xml.org/sax/features/external-parameter-entities",false);
    factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD,"");
    factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA,"");
    factory.setExpandEntityReferences(false);
    factory.setXIncludeAware(false);
    Element root=factory.newDocumentBuilder().parse(install.resolve("launcher.xml").toFile()).getDocumentElement();
    if(!"launcherConfig".equals(root.getTagName()) || !MAIN.equals(root.getAttribute("mainClass")))
      throw new IOException("Unrecognized Companion launcher.xml; no build attempted.");
    Path lib=install.resolve(root.getAttribute("rootDir")).toRealPath();
    if(!lib.startsWith(install)) throw new IOException("Launcher library directory is outside the installation.");
    var nodes=root.getElementsByTagName("classpathEntry");
    List<Path> paths=new ArrayList<>();
    int excluded=0;
    for(int i=0;i<nodes.getLength();i++) {
      String name=((Element)nodes.item(i)).getAttribute("path");
      if(name.isBlank()) throw new IOException("Empty launcher classpath entry.");
      Path p=lib.resolve(name).toRealPath();
      if(!p.startsWith(install)) throw new IOException("Launcher classpath is outside the installation: "+name);
      if(Files.isDirectory(p)) {
        // Keep configuration/resources (locations.properties), not old compiled patches.
        try(Stream<Path> files=Files.walk(p)) {
          if(files.anyMatch(f->f.toString().endsWith(".class")||f.toString().endsWith(".jar")))
            throw new IOException("Compiled launcher patches found; review them before a source-only build: "+name);
        }
      } else {
        if(hasEntry(p,MAIN_CLASS) || hasEntry(p,CONTROLLER)) {
          if(!p.getFileName().toString().startsWith("delta-lotro-companion-"))
            throw new IOException("Unexpected application classes in library: "+name);
          System.out.println("Excluding installed application: "+name);
          excluded++;
          continue;
        }
        if(hasEntry(p,PAHO_CLASS)) throw new IOException("Existing Paho dependency in launcher; review its version.");
      }
      if(!paths.contains(p)) paths.add(p);
    }
    if(excluded!=1 || paths.isEmpty()) throw new IOException("Cannot identify exactly one installed Companion application JAR.");
    return paths;
  }

  private static Path downloadPaho(Path build) throws Exception {
    Path jar=build.resolve(PAHO_NAME), checksum=build.resolve(PAHO_NAME+".sha1");
    if(Files.isRegularFile(jar)&&Files.isRegularFile(checksum)&&
        Files.readString(checksum).trim().equals(sha1(Files.readAllBytes(jar)))&&hasEntry(jar,PAHO_CLASS)) return jar;
    System.out.println("Downloading pinned Paho 1.2.5 from Maven Central (first build only).");
    HttpClient client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();
    String expected=new String(fetch(client,PAHO_URL+".sha1",2048),StandardCharsets.US_ASCII).trim().split("\\s+")[0].toLowerCase(Locale.ROOT);
    byte[] bytes=fetch(client,PAHO_URL,8*1024*1024);
    if(!expected.matches("[0-9a-f]{40}")||!expected.equals(sha1(bytes)))
      throw new IOException("Paho download failed checksum verification.");
    Path tmp=Files.createTempFile(build,"paho-",".jar");
    Files.write(tmp,bytes);
    if(!hasEntry(tmp,PAHO_CLASS)) throw new IOException("Downloaded JAR has no MQTT client.");
    Files.move(tmp,jar,StandardCopyOption.REPLACE_EXISTING);
    Files.writeString(checksum,expected,StandardCharsets.US_ASCII);
    return jar;
  }

  private static byte[] fetch(HttpClient client,String url,int max) throws Exception {
    HttpRequest req=HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(40)).build();
    HttpResponse<InputStream> response=client.send(req,HttpResponse.BodyHandlers.ofInputStream());
    try(InputStream body=response.body()) {
      if(response.statusCode()!=200) throw new IOException("Maven Central HTTP "+response.statusCode()+". Supply official Paho with --paho.");
      byte[] data=body.readNBytes(max+1);
      if(data.length>max) throw new IOException("Maven Central response exceeds expected size.");
      return data;
    }
  }

  private static String sha1(byte[] bytes) throws Exception {
    return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(bytes));
  }
  private static boolean hasEntry(Path jar,String entry) throws IOException {
    try(JarFile file=new JarFile(jar.toFile())) { return file.getJarEntry(entry)!=null; }
  }
  private static String join(List<Path> paths) {
    return paths.stream().map(Path::toString).collect(Collectors.joining(File.pathSeparator));
  }
  private static String quote(String value) {
    return "\""+value.replace("\\","\\\\").replace("\"","\\\"")+"\"";
  }
}
