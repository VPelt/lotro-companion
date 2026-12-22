# Local development from the fork

This is the actual full source build, not a patch of an installed application
JAR. GitHub Actions are not required.

## Requirements

- Git and a 64-bit JDK 17+ (JDK 21 recommended), with java on PATH.
- The current LOTRO Companion distribution, unpacked and working.
  It provides third-party libraries, the native import dependencies, and
  game/graphics data that are not in this source repository.
- The upstream source project's Maven version is 24.12. The distribution
  release number can use a different format. Compiler errors reveal incompatible
  versions of installed Delta libraries; a release label alone is not proof
  of source compatibility.

## Clone, build and run

In PowerShell or Command Prompt:

    git clone --branch feature/home-assistant-mqtt https://github.com/VPelt/lotro-companion.git
    cd lotro-companion
    java tools/RunFromSource.java "C:\Games\LotRO Companion" --build-only

Use your actual Companion installation directory. The helper reads the
installation's launcher.xml, preserving its declared dependency order
and resource archives, but excludes the original Companion application JAR.
It compiles **all** Java sources under src/main/java against the installed
third-party libraries with Java 8 API compatibility enabled. It uses
src/main/resources and the distribution's game data when running.

On the first build it downloads the fixed Eclipse Paho 1.2.5 JAR from
Maven Central over HTTPS and checks the published SHA-1 checksum for
download integrity. Alternatively, download the official Paho 1.2.5 JAR
yourself and use `--paho "C:\Downloads\org.eclipse.paho.client.mqttv3-1.2.5.jar"`.
The cache and compiled classes are kept in the ignored target/local-dev
directory. No executable, library or game data is modified in the installed
distribution. Old compiled build directories can be removed from target
after closing the development instance.

After the build succeeds, close the ordinary Companion and run:

    java tools/RunFromSource.java "C:\Games\LotRO Companion"

This compiles the newest checkout and starts delta.games.lotro.Main from
the newly compiled class directory, bypassing the distribution's updater
and installed application JAR. The working directory is your existing
installation, so its game data is available. The upstream user-data
configuration is unchanged: both versions may use the same local character
data and preferences. Close one before opening the other. If desired,
back up character data before the first development run.

Read [home-assistant-mqtt.md](home-assistant-mqtt.md) to enable and test MQTT.
The export is disabled by default; starting from source does not send anything.

## Visual Studio Code (Windows)

Open the checkout folder (the folder containing `pom.xml` and `tools/RunFromSource.java`) in VS Code. Install the required Java extensions (`redhat.java` and `vscjava.vscode-java-debug`) when prompted. They are declared in `.vscode/extensions.json`; VS Code treats those as workspace recommendations rather than enforcing installation. On Windows, use **Terminal → Run Task → Companion: Install required VS Code extensions** to install missing entries from that file into the CLI's current profile and verify the installation. Reload the window afterward. This setup task runs only when explicitly selected; it does not install extensions on folder open. If using a different VS Code profile, install the recommendations from that profile's Extensions view. The tasks use the full JDK's `java` from PATH, not Maven.

- **Ctrl+Shift+B**: run the default *Companion: Build* task (compile only).
- **Terminal → Run Task → Companion: Build and run**: compile and launch the actual source version.
- **F5**, configuration *Companion: Debug from source*: build with debug symbols, start the actual application JVM suspended and attach the Java debugger. Set breakpoints in `src/main/java`. Only the child JVM listens, on `127.0.0.1:5005`; debugging is opt-in. If the port is occupied, close the previous debug instance or free the port first. Closing/disconnecting the debugger may leave the application running; close Companion or terminate its debug task before another run.

When prompted, enter the installation directory containing `launcher.xml` and `data` (the suggested Windows path is `C:\Gaming\LOTRO Companion`; correct it if your installation is elsewhere). Do not point to the source checkout unless it really is the installed distribution. No broker password belongs in VS Code configuration or Git. MQTT configuration remains in the Companion UI.

## Change code and rerun

Edit source in the checkout (for example with IntelliJ IDEA or VS Code),
then rerun the same command. The source launcher performs a full clean
compilation into a new target directory each time. The first compilation
can diagnose incompatible Delta dependency versions. The upstream release
has a separate bootstrapper; this helper does not use or change it. Native
client import may require the same Windows permissions as the ordinary
Companion. Do not start elevated unless the existing import requires it.

## Maven build

pom.xml includes the project's original parent and Delta artifacts with
the additional Paho client dependency. If the private/upstream Maven
artifacts are resolvable in your local repository, the normal build remains:

    mvn -Dmaven.test.skip=true package

The direct-source helper is the initial local developer workflow when those
artifacts cannot be resolved through Maven. It uses the official installation
for dependencies instead of inventing or changing the upstream Maven graph.
No installed application classes are linked into the checkout build.

## Validation

The source launcher was syntax-checked with Java 21. The full compilation
of Companion and the Windows native-client import still require the installed
dependency JARs and a complete JDK (not available in the development sandbox).
The standalone MQTT snapshot converter passed its local tests; live MQTT
publication must be checked on the actual Windows installation.
