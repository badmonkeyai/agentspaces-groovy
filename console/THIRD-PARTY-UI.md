# UI dependency notes

The console's UI uses permissive-licensed dependencies:

| Component | Version | License | Use |
| --- | --- | --- | --- |
| FlatLaf | 3.7.2 | Apache-2.0 | Swing look and feel and density |
| RSyntaxTextArea | 4.0.1 | BSD-3-Clause | Opt-in Groovy editor trial with lexical highlighting and folding |

Upstream sources and license text:

- https://github.com/JFormDesigner/FlatLaf
- https://github.com/bobbylight/RSyntaxTextArea

The package contains dependency JARs with upstream notices. No docking framework,
browser engine, JavaFX toolkit or GPL editor dependency was added for this work.
