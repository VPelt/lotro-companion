# Local Companion runtime

Use **Terminal → Run Task → Companion: Prepare local runtime** once, and supply the official Companion ZIP or the path to an extracted directory. The task prepares `runtime/distribution/` without running the original application. Alternatively, unpack the ZIP directly here (the top-level folder or a single nested distribution is discovered automatically).

The runtime provides `lib/`, `data/`, and optional `launcher.xml` and `logback.xml`. These local files (including character data) are ignored by Git. Missing launcher entries are reported; if launcher.xml is absent or stale, the source launcher discovers the actual libraries in lib/ and rejects ambiguous versions. The source launcher never includes the original Companion application JAR in the build or runtime classpath. Build, run and F5 use this directory automatically.

Do not replace an existing runtime without backing up your local character data and preferences. See [local development](../doc/development.md).
