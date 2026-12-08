# Third party components

The Windows package includes:

- A Java 17 runtime copied by jpackage from the build JDK.
- OpenJFX 17 (GPLv2 with Classpath Exception).
- The Xerial SQLite JDBC driver (Apache License 2.0), which embeds the public-domain SQLite library.
- Apache PDFBox and FontBox (Apache License 2.0).
- Apache Commons Logging (Apache License 2.0).
- Noto Sans (SIL Open Font License).

Runtime legal notices are in the bundled runtime, and dependency notices are retained in their JAR files. Noto's licence is in the application resources under `fonts/LICENSE.txt`.

The bundled runtime's licence depends on the JDK used for the build. Packages built with an OpenJDK distribution, such as Microsoft Build of OpenJDK or Eclipse Temurin, carry GPLv2 with Classpath Exception. Oracle JDK 17 updates released after September 2024 are under the Oracle Technology Network licence, which restricts redistribution. Build packages for distribution with an OpenJDK 17 distribution.

JUnit (EPL 2.0) is a test-only dependency and is not included in the runtime package. Maven and the JDK are build tools.

Primary documentation used:

- [OpenJFX getting started and nonmodular deployment](https://openjfx.io/openjfx-docs/)
- [SQLite: VACUUM INTO](https://www.sqlite.org/lang_vacuum.html), [write-ahead logging](https://www.sqlite.org/wal.html) and [use over a network](https://www.sqlite.org/useovernet.html)
- [Xerial SQLite JDBC](https://github.com/xerial/sqlite-jdbc)
- [PDFBox](https://pdfbox.apache.org/)
- [Noto fonts](https://github.com/notofonts/noto-fonts)
