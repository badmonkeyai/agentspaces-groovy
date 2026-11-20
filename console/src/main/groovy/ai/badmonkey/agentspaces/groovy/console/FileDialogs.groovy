/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console


import javax.swing.JFileChooser
import java.nio.file.Path

/** Never dispatch an untyped null to JFileChooser's overloaded constructors. */
class FileDialogs {
    static JFileChooser chooser(Path directory=null){
        directory==null ? new JFileChooser() : new JFileChooser(directory.toFile())
    }
}
