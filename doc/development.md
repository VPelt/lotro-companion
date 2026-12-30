# Local development from the fork

Build and debug the full checked-out Companion source without GitHub Actions
or a separately installed Companion. The upstream project depends on Delta
libraries and game/graphics data that are not in this checkout; these are
obtained once from the official distribution and stored inside the checkout.

## Requirements

- Git and a 64-bit JDK 17+ (JDK 21 recommended), with java on PATH.
- Official LOTRO Companion ZIP archive from [SourceForge](https://sourceforge.net/projects/lotrocompanion/files/), or an already extracted distribution containing `lib/` and `data/`. No installation or execution of the original application is required.
- The upstream source project's Maven version is 24.12. The distribution
  release number can use a different format. Compiler errors reveal incompatible
  versions of installed Delta libraries; a release label alone is not proof
  of source compatibility.

## Clone and prepare the local runtime

    git clone --branch master https://github.com/VPelt/lotro-companion.git
    cd lotro-companion
    java tools/RunFromSource.java --prepare "C:\Downloads\LotRO Companion.zip"

Replace the example ZIP path with your actual download. Alternatively pass
the directory of your existing unpacked Companion. Setup copies the
libraries, game data and optional launcher/logging configuration into
`runtime/distribution/`, validates its library layout, and never overwrites
an existing runtime. The original executable and updater are not needed.
You can also unpack an archive manually into `runtime/`; the source launcher
finds one distribution with `lib/` and `data/` up to two directory levels deep.

Runtime files, game data, character data and preferences are ignored by Git.
The source helper preserves the library/resource order declared in
`launcher.xml` when present. Some official ZIP releases contain stale entries
(e.g. removed pcap4j libraries). If referenced files are absent, it reports
all missing entries, retains the existing classpath entries and discovers the
actual JAR/ZIP dependencies in `lib/`. Without launcher.xml it also discovers
the actual dependencies. Discovery refuses ambiguous dependency versions.
Missing required dependencies can still cause compilation or runtime errors.
The original Companion application JAR is excluded; compiled patches are
rejected to avoid silently using old application code.

## Build and run

    java tools/RunFromSource.java --build-only
    java tools/RunFromSource.java

The helper compiles **all** Java sources under src/main/java against the local
runtime dependencies with Java 8 API compatibility enabled. The application
JVM exports only `java.desktop/sun.swing.table` to classpath libraries using
`--add-exports=java.desktop/sun.swing.table=ALL-UNNAMED`, because the upstream
Delta Swing table header renderer extends an internal JDK class. This is a
local runtime compatibility workaround for JDK 17+; no global Java settings
or broad module opens are changed. It starts
delta.games.lotro.Main from the new compiled class directory with
src/main/resources and the distribution's game data available.

On the first build it downloads the fixed Eclipse Paho 1.2.5 JAR from
Maven Central over HTTPS and checks the published SHA-1 checksum for
download integrity. Alternatively, download the official Paho 1.2.5 JAR
yourself and use `--paho "C:\Downloads\org.eclipse.paho.client.mqttv3-1.2.5.jar"`.
The cache and compiled classes are kept in the ignored target/local-dev
directory. No executable, library or game data is modified by compilation.
The application itself may write character data and preferences; the upstream
user-data configuration is unchanged. Back up important character data before
the first development run and do not run the stock application in parallel.
The working directory is the checkout-local runtime. No outside
installation is required; any external user-data location specifically
configured in existing preferences is not automatically migrated.

The maintained integration branch is `master`: existing checkouts should use
that branch in VS Code. No separate feature branch is needed for the standard
MQTT exporter or the Windows background service.

For Windows service packaging, run `java tools/RunFromSource.java --build-service`.
This builds the service package without installing or starting it. Follow the
[Windows service documentation](windows-background-service-design.md) for the
explicit installer and ordinary service acceptance.

The normal VS Code build and service packaging now compile the pinned native
extractor observer automatically. On the first build, Git downloads exactly
extractor 5.30 commit `9a5a462ae78451b631fda4365e53d12746c2fa67` into the
ignored local build cache; subsequent builds reuse it. Both checked-in patches
are applied only in disposable build directories and the original extractor
JAR is excluded from the compiled application and service classpaths.
No extra checkout, manual patch, GUI settings or dependency installation is needed.
The runtime still requires the matching official 24.12 / extractor 5.30 distribution.
Actual in-game objective/stock capture and evidence binding remain to be verified;
unknown evidence stays unknown and existing export files are unchanged.
See [observer status](native-observer-build-acceptance.md).

Read [home-assistant-mqtt.md](home-assistant-mqtt.md) to enable and test MQTT.
Synchronization is stopped by default. Once enabled, the saved state resumes on subsequent launches; use Stop sync on the main window to disable it persistently.

## Visual Studio Code (Windows)

Open the checkout folder (the folder containing `pom.xml` and
`tools/RunFromSource.java`) in VS Code. Install the Java extensions
(`redhat.java` and `vscjava.vscode-java-debug`) when prompted.
They are declared in `.vscode/extensions.json`; VS Code treats those as
workspace recommendations rather than enforcing installation.
Use **Terminal → Run Task → Companion: Install required VS Code extensions**
to install missing entries into the CLI's current profile and verify the
installation. Reload the window afterward. This setup task runs only when
explicitly selected. If using a different VS Code profile, install the
recommendations from that profile's Extensions view.

- **Terminal → Run Task → Companion: Prepare local runtime**: once, enter the path to the ZIP or the unpacked distribution directory (without surrounding quotes). Skip if you have already manually unpacked it into runtime/.
- **Ctrl+Shift+B**: the default *Companion: Build* task (compile only).
- **Terminal → Run Task → Companion: Build and run**: compile and launch the actual source version.
- **F5**, configuration *Companion: Debug from source*: build with debug symbols, start the actual application JVM suspended and attach the Java debugger. Set breakpoints in `src/main/java`. Only the child JVM listens, on `127.0.0.1:5005`; debugging is opt-in. If the port is occupied, close the previous debug instance or free the port first. Closing/disconnecting the debugger may leave the application running; close Companion or terminate its debug task before another run.

All build/run/debug tasks automatically use the checkout-local runtime and the
full JDK's java from PATH. They do not ask for a separate installation path.
For MQTT authentication across restarts, copy `.env.local.example` to
`.env.local` in the checkout root and enter the password after the equals
sign. The source launcher reads it for both Build and run and F5, and passes
it to the application as LOTRO_MQTT_PASSWORD. The file is Git-ignored and
contains a plain-text password: protect it with your Windows account permissions.
The password is literal (no shell expansion or quote removal). An existing
LOTRO_MQTT_PASSWORD environment variable takes precedence. Restart Companion
after changing the file. Other MQTT settings remain in the Companion UI.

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
artifacts cannot be resolved through Maven. It uses official distribution
dependencies instead of inventing or changing the upstream Maven graph.
No installed application classes are linked into the checkout build.

## Validation

The setup was checked with synthetic ZIP and directory runtimes, including
missing launcher.xml, duplicate dependency versions, refusing overwrite and
rejecting path traversal. A synthetic source build/run also passed using the
sandbox's current Java API; its stripped JDK does not support --release 8,
so the production compilation option was left unchanged and must be tested on
a full JDK. A full Companion build and native-client import still require the
real distribution's dependencies on Windows. Live MQTT publication must be
checked on the actual development machine.

