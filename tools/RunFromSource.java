import java.io.*;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.regex.*;
import java.util.zip.*;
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
 * the third-party libraries and game data in the checkout-local runtime/ directory.
 * The distribution's own application JAR is deliberately excluded.
 */
public class RunFromSource {
  private static final String MAIN = "delta.games.lotro.Main";
  private static final String MAIN_CLASS = "delta/games/lotro/Main.class";
  private static final String CONTROLLER = "delta/games/lotro/gui/clientImport/ClientImportDialogController.class";
  private static final String PAHO_CLASS = "org/eclipse/paho/client/mqttv3/MqttClient.class";
  private static final String PAHO_NAME = "org.eclipse.paho.client.mqttv3-1.2.5.jar";
  private static final String PAHO_URL = "https://repo.maven.apache.org/maven2/org/eclipse/paho/org.eclipse.paho.client.mqttv3/1.2.5/" + PAHO_NAME;
  // The checked-in patches are bound to this exact public upstream source revision.
  private static final String EXTRACTOR_REV = "9a5a462ae78451b631fda4365e53d12746c2fa67";
  private static final String EXTRACTOR_REPO = "https://github.com/LotroCompanion/lotro-data-extractor.git";
  private static final String EXTRACTOR_JAR = "delta-lotro-data-extractor-5.30.jar";
  private static final String EXTRACTOR_CLASS = "delta/games/lotro/extractors/items/BagsExtractor.class";
  private static final String IMPORT_RUNNER = "src/main/java/delta/games/lotro/gui/clientImport/ClientImportRunner.java";

  public static void main(String[] args) throws Exception {
    if(Arrays.asList(args).contains("--help")) {
      System.out.println("Usage: java tools/RunFromSource.java [--build-only | --build-service | --debug] [--paho <local-jar>]");
      System.out.println("--build-service creates a stable direct-JVM Windows service package; it does not install or start it.");
      System.out.println("Prepare once: java tools/RunFromSource.java --prepare <official ZIP or extracted folder>");
      System.out.println("Default runtime: runtime/ (inside the source checkout). An explicit legacy directory is also accepted.");
      return;
    }
    Path repo=Paths.get("").toRealPath();
    if(args.length>0 && "--prepare".equals(args[0])) {
      if(args.length!=2) throw new IllegalArgumentException("--prepare requires one ZIP or directory path.");
      prepareRuntime(repo, Paths.get(args[1]).toRealPath());
      return;
    }
    boolean buildOnly=false;
    boolean buildService=false;
    boolean debug=false;
    Path providedPaho=null;
    int firstOption=args.length>0 && !args[0].startsWith("--")?1:0;
    for(int i=firstOption;i<args.length;i++) {
      if("--build-only".equals(args[i])) buildOnly=true;
      else if("--build-service".equals(args[i])) buildService=true;
      else if("--debug".equals(args[i])) debug=true;
      else if("--paho".equals(args[i]) && i+1<args.length) providedPaho=Paths.get(args[++i]).toRealPath();
      else throw new IllegalArgumentException("Unknown or incomplete option: "+args[i]);
    }
    if((buildOnly&&debug)||(buildService&&(buildOnly||debug)))
      throw new IllegalArgumentException("Build and debug modes cannot be combined.");
    if(buildService&&!System.getProperty("os.name").startsWith("Windows"))
      throw new IllegalArgumentException("--build-service requires Windows.");
    Path src=repo.resolve("src/main/java");
    Path resources=repo.resolve("src/main/resources");
    Path install=locateRuntime(firstOption==1?Paths.get(args[0]).toAbsolutePath():repo.resolve("runtime"));
    System.out.println("Using Companion runtime: "+install);
    if(!Files.isRegularFile(src.resolve("delta/games/lotro/Main.java")) ||
        !Files.isRegularFile(src.resolve("delta/games/lotro/integration/mqtt/HomeAssistantMqttExport.java")))
      throw new IOException("Run from the Companion source checkout (master).");
    if(ToolProvider.getSystemJavaCompiler()==null) throw new IOException("Use a full JDK 17+, not a JRE.");
    if(!Files.isDirectory(resources)) throw new IOException("Checkout has no source resources.");
    if(!Files.isDirectory(install.resolve("data"))) throw new IOException("Companion game data directory not found.");
    List<Path> libs=readLibraries(install);

    Path build=repo.resolve("target/local-dev");
    Files.createDirectories(build);
    Path paho=providedPaho==null?downloadPaho(build):providedPaho;
    if(!hasEntry(paho,PAHO_CLASS)) throw new IOException("The Paho dependency is not the expected MQTT v3 client JAR.");
    libs.add(paho);
    // Build the observer into the same ordinary application and service classes.
    // Never leave the original extractor JAR beside the compiled replacement.
    removeStockExtractor(libs);
    Path servicePackage=buildService?Files.createTempDirectory(build,"service-"):null;
    Path classes=buildService?Files.createDirectory(servicePackage.resolve("classes")):Files.createTempDirectory(build,"classes-");
    Path observerStage=Files.createTempDirectory(build,"observer-sources-");
    try {
      List<Path> sources=observerSources(repo,build,observerStage);
      List<String> options=new ArrayList<>(Arrays.asList("--release","8","-g","-proc:none","-encoding","UTF-8","-classpath",join(libs),"-d",classes.toString()));
      sources.forEach(p->options.add(p.toString()));
      System.out.println("Compiling "+sources.size()+" Java source files (including extractor observer) against "+libs.size()+" libraries/resources.");
      int code=ToolProvider.getSystemJavaCompiler().run(null,System.out,System.err,options.toArray(new String[0]));
      if(code!=0) throw new IOException("Source build failed. Check the installed dependency versions against pom.xml.");
      if(!Files.isRegularFile(classes.resolve("delta/games/lotro/extractors/evidence/NormalImportDecodedObserver.class")))
        throw new IOException("Build did not produce the native extraction observer.");
    } finally {
      deleteStage(observerStage);
    }
    if(!Files.isRegularFile(classes.resolve(MAIN_CLASS)) || !Files.isRegularFile(classes.resolve(CONTROLLER)))
      throw new IOException("Build did not produce the Companion main class and import controller.");
    System.out.println("Source build successful: "+classes);
    if(buildOnly) return;
    List<Path> runtime=new ArrayList<>();
    runtime.add(classes);
    if(buildService) {
      Path packagedResources=servicePackage.resolve("resources");
      // copyTree creates the destination root and its descendants itself.
      copyTree(resources,packagedResources);
      runtime.add(packagedResources);
    } else runtime.add(resources);
    runtime.addAll(libs);

    Path java=Paths.get(System.getProperty("java.home"),"bin",System.getProperty("os.name").startsWith("Windows")?"java.exe":"java");
    if(buildService) {
      prepareServicePackage(repo,install,servicePackage,classes,java,runtime);
      return;
    }
    Path argfile=classes.resolveSibling(classes.getFileName()+".args");
    // Enable JDWP only for the child application JVM, and only on loopback.
    String debugOption=debug?"-agentlib:jdwp=transport=dt_socket,server=y,suspend=y,address=127.0.0.1:5005\n":"";
    String logging=Files.isRegularFile(install.resolve("logback.xml"))?"-Dlogback.configurationFile=logback.xml\n":"";
    // delta-common-ui still extends an internal Swing table header renderer.
    // Grant only this export, on the application JVM (not the compiler or VS Code).
    String swingCompatibility="--add-exports=java.desktop/sun.swing.table=ALL-UNNAMED\n";
    Files.writeString(argfile,"-Xms256m\n-Xmx1024m\n-Duser.language=en\n"+swingCompatibility+logging+debugOption+"-cp\n"+quote(join(runtime))+"\n"+MAIN+"\n",StandardCharsets.UTF_8,StandardOpenOption.CREATE_NEW);
    System.out.println("Starting freshly compiled Companion (not the installed application JAR).");
    System.out.println("Using existing data and preferences; do not run the stock Companion in parallel.");
    ProcessBuilder application=new ProcessBuilder(java.toString(),"@"+argfile).directory(install.toFile()).inheritIO();
    loadLocalMqttPassword(repo.resolve(".env.local"),application.environment());
    int exit=application.start().waitFor();
    if(exit!=0) System.exit(exit);
  }


  private static void removeStockExtractor(List<Path> libs) throws IOException {
    List<Path> candidates=new ArrayList<>();
    for(Path p:libs) {
      if(Files.isRegularFile(p)&&hasEntry(p,EXTRACTOR_CLASS)) candidates.add(p);
    }
    if(candidates.size()!=1||!EXTRACTOR_JAR.equals(candidates.get(0).getFileName().toString()))
      throw new IOException("Expected exactly one extractor dependency "+EXTRACTOR_JAR+" for the pinned observer build. Check the official 24.12 runtime.");
    libs.remove(candidates.get(0));
  }

  /** A bare, commit-pinned source cache; no moving branch or system installation. */
  private static Path extractorCache(Path build) throws Exception {
    Path cache=build.resolve("extractor-source-5.30.git");
    if(Files.isDirectory(cache)) {
      verifyExtractorCommit(cache);
      return cache;
    }
    Path staging=Files.createTempDirectory(build,"extractor-fetch-");
    try {
      System.out.println("Fetching pinned LOTRO extractor 5.30 source (first build only).");
      git(staging,"init","--bare","--quiet");
      git(staging,"fetch","--quiet","--depth=1","--no-tags",EXTRACTOR_REPO,EXTRACTOR_REV);
      verifyExtractorCommit(staging);
      // Publish only the verified complete cache. Another concurrent build may win.
      try { Files.move(staging,cache); }
      catch(FileAlreadyExistsException|DirectoryNotEmptyException race) { verifyExtractorCommit(cache); }
      return cache;
    } finally {
      if(Files.exists(staging)) deleteStage(staging);
    }
  }

  private static void verifyExtractorCommit(Path cache) throws Exception {
    if(!EXTRACTOR_REV.equals(git(cache,"rev-parse","--verify",EXTRACTOR_REV+"^{commit}").trim()))
      throw new IOException("Pinned extractor source commit is not available in the local build cache.");
  }

  private static String git(Path directory,String... arguments) throws Exception {
    List<String> command=new ArrayList<>();
    command.add("git");
    command.addAll(Arrays.asList(arguments));
    Path output=Files.createTempFile("companion-git-",".log");
    try {
      ProcessBuilder builder=new ProcessBuilder(command).directory(directory.toFile()).redirectErrorStream(true).redirectOutput(output.toFile());
      builder.environment().put("GIT_TERMINAL_PROMPT","0");
      Process process=builder.start();
      if(!process.waitFor(120,java.util.concurrent.TimeUnit.SECONDS)) {
        process.destroyForcibly();
        process.waitFor();
        throw new IOException("Git observer build step timed out; retry the normal build.");
      }
      if(Files.size(output)>65536) throw new IOException("Unexpected Git build output size.");
      String result=Files.readString(output,StandardCharsets.UTF_8);
      if(process.exitValue()!=0) throw new IOException("Git observer build step failed ("+process.exitValue()+"): "+result.trim());
      return result;
    } finally { Files.deleteIfExists(output); }
  }

  private static List<Path> observerSources(Path repo,Path build,Path staging) throws Exception {
    Path cache=extractorCache(build);
    Path archive=staging.resolve("extractor.zip");
    git(cache,"archive","--format=zip","--output="+archive,EXTRACTOR_REV,"src/main/java");
    Path extractor=Files.createDirectory(staging.resolve("extractor"));
    long bytes=0;
    int files=0;
    try(ZipInputStream zip=new ZipInputStream(Files.newInputStream(archive))) {
      for(ZipEntry entry;(entry=zip.getNextEntry())!=null;) {
        String name=entry.getName().replace('\\','/');
        Path output=extractor.resolve(name).normalize();
        if(name.contains(":")||!output.startsWith(extractor)||output.equals(extractor))
          throw new IOException("Unsafe extractor source archive path.");
        if(entry.isDirectory()) { Files.createDirectories(output); continue; }
        if(!name.startsWith("src/main/java/")||!name.endsWith(".java")||++files>200)
          throw new IOException("Unexpected file in pinned extractor source archive.");
        byte[] content=zip.readNBytes(512*1024+1);
        bytes+=content.length;
        if(content.length>512*1024||bytes>4*1024*1024) throw new IOException("Extractor source archive exceeds expected size.");
        Files.createDirectories(output.getParent());
        // git archive can use CRLF when the host Git has autocrlf enabled.
        // Match the LF patch inputs without altering the pinned cache.
        String source=StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(content)).toString();
        Files.writeString(output,source.replace("\r\n","\n"),StandardCharsets.UTF_8,StandardOpenOption.CREATE_NEW);
      }
    }
    Path caller=Files.createDirectory(staging.resolve("companion"));
    Path callerPath=caller.resolve(IMPORT_RUNNER);
    Files.createDirectories(callerPath.getParent());
    // Git for Windows can check tracked text out as CRLF. The pinned extractor
    // archive uses LF, so normalize the disposable caller and patches to LF.
    // The user's actual checkout stays untouched.
    Files.writeString(callerPath,lfText(repo.resolve(IMPORT_RUNNER)),StandardCharsets.UTF_8,StandardOpenOption.CREATE_NEW);
    // Work in disposable isolated Git roots; never patch the checked-out sources.
    applyObserverPatch(extractor,repo.resolve("doc/patches/lotro-data-extractor-5.30-normal-decoded-observer.patch"));
    applyObserverPatch(caller,repo.resolve("doc/patches/companion-normal-import-observer-5.30.patch"));
    List<Path> sources=javaSources(repo.resolve("src/main/java"));
    if(!sources.remove(repo.resolve(IMPORT_RUNNER))) throw new IOException("Ordinary import runner source is missing.");
    sources.add(callerPath);
    sources.addAll(javaSources(extractor.resolve("src/main/java")));
    return sources;
  }

  private static void applyObserverPatch(Path working,Path patch) throws Exception {
    if(!Files.isRegularFile(patch)) throw new IOException("Missing checked-in observer patch: "+patch.getFileName());
    Path normalized=Files.createTempFile(working,"observer-patch-",".patch");
    try {
      Files.writeString(normalized,lfText(patch),StandardCharsets.UTF_8);
      git(working,"init","--quiet");
      git(working,"-c","core.autocrlf=false","apply","--check",normalized.toString());
      git(working,"-c","core.autocrlf=false","apply",normalized.toString());
    } finally { Files.deleteIfExists(normalized); }
  }

  private static String lfText(Path path) throws IOException {
    return Files.readString(path,StandardCharsets.UTF_8).replace("\r\n","\n");
  }

  private static List<Path> javaSources(Path root) throws IOException {
    try(Stream<Path> paths=Files.walk(root)) {
      return paths.filter(p->Files.isRegularFile(p)&&p.toString().endsWith(".java"))
        .sorted().collect(Collectors.toList());
    }
  }

  private static void deleteStage(Path stage) throws IOException {
    try(Stream<Path> paths=Files.walk(stage)) {
      for(Path p:paths.sorted(Comparator.reverseOrder()).collect(Collectors.toList())) Files.deleteIfExists(p);
    }
  }

  /** Owner-built artifact; no SCM writes, service registration or credentials here. */
  private static void prepareServicePackage(Path repo,Path install,Path servicePackage,Path classes,
      Path java,List<Path> runtime) throws IOException {
    if(!Files.isRegularFile(classes.resolve("delta/games/lotro/integration/mqtt/WindowsServiceExport.class")))
      throw new IOException("Build did not produce the direct Windows service entry point.");
    Path home=Paths.get(System.getProperty("user.home")).toRealPath();
    String domain=System.getenv("USERDOMAIN"), username=System.getenv("USERNAME");
    if(domain==null||domain.trim().isEmpty()||username==null||username.trim().isEmpty())
      throw new IOException("Cannot identify the normal Windows account for service installation.");
    String account=domain+"\\"+username;
    List<String> options=new ArrayList<>(Arrays.asList("-Xms256m","-Xmx1024m","-Djava.awt.headless=true",
        "-Duser.language=en",quote("-Duser.dir="+install),quote("-Dlotro.service.runtime="+install),
        quote("-Duser.home="+home),quote("-Dlotro.service.expectedHome="+home),quote("-Dlotro.service.envFile="+repo.resolve(".env.local")),
        "--add-exports=java.desktop/sun.swing.table=ALL-UNNAMED"));
    if(Files.isRegularFile(install.resolve("logback.xml")))
      options.add(quote("-Dlogback.configurationFile="+install.resolve("logback.xml")));
    options.add("-cp");
    options.add(quote(join(runtime)));
    options.add("delta.games.lotro.integration.mqtt.WindowsServiceExport");
    Files.write(servicePackage.resolve("service.args"),options,StandardCharsets.UTF_8,StandardOpenOption.CREATE_NEW);
    Files.writeString(servicePackage.resolve("service-java.txt"),java.toRealPath().toString(),StandardCharsets.UTF_8,StandardOpenOption.CREATE_NEW);
    Files.writeString(servicePackage.resolve("service-account.txt"),account,StandardCharsets.UTF_8,StandardOpenOption.CREATE_NEW);
    Files.writeString(servicePackage.resolve("service-home.txt"),home.toString(),StandardCharsets.UTF_8,StandardOpenOption.CREATE_NEW);
    Files.writeString(servicePackage.resolve("service-runtime.txt"),install.toString(),StandardCharsets.UTF_8,StandardOpenOption.CREATE_NEW);
    // Only completed packages are selected by the VS Code install task.
    Files.writeString(servicePackage.resolveSibling("service-latest.txt"),
        servicePackage.toRealPath().toString()+System.lineSeparator(),StandardCharsets.UTF_8);
    System.out.println("Windows service package (not installed): "+servicePackage);
    System.out.println("Close Companion and use the explicit admin installation step in doc/windows-background-service-design.md.");
  }


  // This is a literal KEY=value file, not a shell script. Never log the value.
  private static void loadLocalMqttPassword(Path file, Map<String,String> environment) throws IOException {
    if(!Files.exists(file) || environment.containsKey("LOTRO_MQTT_PASSWORD")) return;
    if(!Files.isRegularFile(file)) throw new IOException("The local .env.local must be a regular file.");
    String value=null;
    for(String line:Files.readAllLines(file,StandardCharsets.UTF_8)) {
      String trimmed=line.trim();
      if(trimmed.isEmpty() || trimmed.startsWith("#")) continue;
      int equals=line.indexOf('=');
      if(equals<0 || !line.substring(0,equals).trim().equals("LOTRO_MQTT_PASSWORD"))
        throw new IOException("Invalid .env.local entry; use LOTRO_MQTT_PASSWORD= followed by the password.");
      if(value!=null) throw new IOException("Duplicate LOTRO_MQTT_PASSWORD in .env.local.");
      value=line.substring(equals+1);
    }
    if(value!=null && !value.isEmpty()) environment.put("LOTRO_MQTT_PASSWORD",value);
  }

  private static boolean isRuntime(Path p) {
    return Files.isDirectory(p.resolve("lib")) && Files.isDirectory(p.resolve("data"));
  }

  private static Path locateRuntime(Path base) throws IOException {
    if(isRuntime(base)) return base.toRealPath();
    List<Path> candidates=new ArrayList<>();
    if(Files.isDirectory(base)) {
      // Official ZIP may contain an outer "LotRO Companion" directory.
      try(Stream<Path> dirs=Files.find(base,2,(p,a)->a.isDirectory() && isRuntime(p))) {
        candidates=dirs.map(Path::toAbsolutePath).distinct().collect(Collectors.toList());
      }
    }
    if(candidates.size()==1) return candidates.get(0).toRealPath();
    if(candidates.size()>1) throw new IOException("Multiple Companion runtimes found under "+base+
        ". Keep only one active runtime or pass an explicit directory: "+candidates);
    throw new IOException("No Companion runtime (lib and data folders) found under "+base+
        ". Run the VS Code task 'Companion: Prepare local runtime' using the official ZIP or extracted folder.");
  }

  private static void prepareRuntime(Path repo, Path source) throws Exception {
    Path base=repo.resolve("runtime"), target=base.resolve("distribution");
    Files.createDirectories(base);
    if(Files.exists(target) || isRuntime(base))
      throw new IOException("A runtime already exists in "+base+". It may contain character data; setup will not overwrite it.");
    try(Stream<Path> dirs=Files.find(base,2,(p,a)->a.isDirectory()&&isRuntime(p))) {
      if(dirs.findAny().isPresent()) throw new IOException("An existing runtime was found in "+base+"; setup will not overwrite it.");
    }
    Path stage=Files.createTempDirectory(base,".prepare-");
    try {
      Path root;
      if(Files.isDirectory(source)) {
        Path original=locateRuntime(source);
        if(stage.startsWith(original)) throw new IOException("Runtime source must not contain the setup destination.");
        root=stage.resolve("distribution");
        Files.createDirectory(root);
        copyTree(original.resolve("lib"),root.resolve("lib"));
        copyTree(original.resolve("data"),root.resolve("data"));
        for(String name:Arrays.asList("launcher.xml","logback.xml"))
          if(Files.isRegularFile(original.resolve(name))) Files.copy(original.resolve(name),root.resolve(name));
      } else {
        if(!source.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".zip"))
          throw new IOException("Use the official Companion ZIP archive or an extracted directory (not an installer EXE).");
        Path extracted=stage.resolve("archive");
        Files.createDirectory(extracted);
        try(ZipInputStream zip=new ZipInputStream(Files.newInputStream(source))) {
          ZipEntry entry;
          while((entry=zip.getNextEntry())!=null) {
            String name=entry.getName().replace('\\','/');
            Path out=extracted.resolve(name).normalize();
            if(!out.startsWith(extracted) || out.equals(extracted) || name.contains(":"))
              throw new IOException("Unsafe ZIP entry: "+entry.getName());
            if(entry.isDirectory()) Files.createDirectories(out);
            else {
              Files.createDirectories(out.getParent());
              Files.copy(zip,out);
            }
            zip.closeEntry();
          }
        }
        Path original=locateRuntime(extracted);
        root=stage.resolve("distribution");
        Files.createDirectory(root);
        // Keep only the runtime inputs, not the stock executable/updater.
        for(String name:Arrays.asList("lib","data","launcher.xml","logback.xml"))
          if(Files.exists(original.resolve(name))) Files.move(original.resolve(name),root.resolve(name));
      }
      readLibraries(root);
      Files.move(root,target); // no overwrite; retain any existing data
      System.out.println("Local runtime prepared: "+target);
      System.out.println("Run Companion: Build, Build and run, or F5. No separate Companion installation is used.");
    } finally {
      try(Stream<Path> files=Files.walk(stage)) {
        for(Path p:files.sorted(Comparator.reverseOrder()).collect(Collectors.toList())) Files.deleteIfExists(p);
      }
    }
  }

  private static void copyTree(Path source, Path target) throws IOException {
    Files.walkFileTree(source,new SimpleFileVisitor<Path>() {
      @Override public FileVisitResult preVisitDirectory(Path dir,BasicFileAttributes attrs) throws IOException {
        Files.createDirectory(target.resolve(source.relativize(dir)));
        return FileVisitResult.CONTINUE;
      }
      @Override public FileVisitResult visitFile(Path file,BasicFileAttributes attrs) throws IOException {
        if(!attrs.isRegularFile()) throw new IOException("Non-regular runtime file: "+file);
        Files.copy(file,target.resolve(source.relativize(file)));
        return FileVisitResult.CONTINUE;
      }
    });
  }

  private static List<Path> readLibraries(Path install) throws Exception {
    if(Files.isRegularFile(install.resolve("launcher.xml"))) return readLauncher(install);
    System.out.println("No launcher.xml; discovering dependencies in "+install.resolve("lib"));
    return discoverLibraries(install,install.resolve("lib").toRealPath());
  }

  private static List<Path> discoverLibraries(Path install, Path lib) throws Exception {
    if(!lib.startsWith(install)) throw new IOException("Library directory outside the runtime.");
    List<Path> paths=new ArrayList<>();
    Path patches=lib.resolve("patches");
    if(Files.isDirectory(patches)) {
      Path real=patches.toRealPath();
      if(!real.startsWith(install)) throw new IOException("Patch directory outside the runtime.");
      checkResourceDirectory(real);
      paths.add(real);
    }
    Map<String,Path> artifacts=new HashMap<>();
    Pattern versioned=Pattern.compile("^(.+?)-[0-9][A-Za-z0-9._+-]*\\.jar$");
    List<Path> archives;
    try(Stream<Path> files=Files.list(lib)) {
      archives=files.filter(Files::isRegularFile).filter(p->{
        String name=p.getFileName().toString().toLowerCase(Locale.ROOT);
        return name.endsWith(".jar") || name.endsWith(".zip");
      }).sorted().collect(Collectors.toList());
    }
    int dependencyCount=0;
    for(Path archive:archives) {
      Path p=archive.toRealPath();
      if(!p.startsWith(install)) throw new IOException("Library outside the runtime: "+archive);
      String name=p.getFileName().toString();
      if(isApplication(p)) continue;
      if(hasEntry(p,PAHO_CLASS)) throw new IOException("Existing Paho dependency in runtime; review its version: "+name);
      Matcher match=versioned.matcher(name);
      if(match.matches()) {
        Path previous=artifacts.putIfAbsent(match.group(1),p);
        if(previous!=null && !previous.equals(p)) throw new IOException("Multiple versions of a runtime dependency: "+previous+" and "+p+
            ". Restore a matching launcher.xml or use a clean distribution.");
      }
      if(name.toLowerCase(Locale.ROOT).endsWith(".jar")) dependencyCount++;
      paths.add(p);
    }
    if(dependencyCount==0) throw new IOException("No dependency JARs found in "+lib);
    return paths;
  }

  private static void checkResourceDirectory(Path p) throws IOException {
    try(Stream<Path> files=Files.walk(p)) {
      if(files.anyMatch(f->f.toString().endsWith(".class")||f.toString().endsWith(".jar")))
        throw new IOException("Compiled launcher patches found; review them before a source-only build: "+p);
    }
  }

  private static boolean isApplication(Path p) throws IOException {
    String name=p.getFileName().toString();
    if(name.startsWith("delta-lotro-companion-") && name.endsWith(".jar")) {
      System.out.println("Excluding installed application: "+name);
      return true;
    }
    if(hasEntry(p,MAIN_CLASS) || hasEntry(p,CONTROLLER))
      throw new IOException("Unexpected application classes in library: "+p);
    return false;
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
    List<String> missing=new ArrayList<>();
    for(int i=0;i<nodes.getLength();i++) {
      String name=((Element)nodes.item(i)).getAttribute("path");
      if(name.isBlank()) throw new IOException("Empty launcher classpath entry.");
      Path candidate=lib.resolve(name).normalize();
      if(!candidate.startsWith(install)) throw new IOException("Launcher classpath is outside the runtime: "+name);
      if(Files.notExists(candidate)) {
        if(!"patches".equals(name)) missing.add(name);
        continue;
      }
      Path p=candidate.toRealPath();
      if(!p.startsWith(install)) throw new IOException("Launcher classpath is outside the installation: "+name);
      if(Files.isDirectory(p)) {
        checkResourceDirectory(p);
      } else {
        if(isApplication(p)) { excluded++; continue; }
        if(hasEntry(p,PAHO_CLASS)) throw new IOException("Existing Paho dependency in launcher; review its version.");
      }
      if(!paths.contains(p)) paths.add(p);
    }
    if(excluded>1) throw new IOException("Ambiguous application JARs in launcher.xml.");
    if(!missing.isEmpty()) {
      // Some official ZIP distributions retain legacy classpath entries for
      // dependencies removed by upstream (e.g. pcap4j). Use the actual archive
      // contents, while preserving the order of present launcher entries.
      System.err.println("WARNING: launcher.xml references files absent from the distribution: "+String.join(", ",missing));
      System.err.println("Discovering available libraries/resources in "+lib+"; stale entries will not be added.");
      List<Path> discovered=discoverLibraries(install,lib);
      for(Path p:discovered) if(!paths.contains(p)) paths.add(p);
      System.err.println("If a required dependency is genuinely absent, the full source build can still fail.");
    }
    if(paths.isEmpty()) throw new IOException("No runtime dependencies in launcher.xml.");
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
