/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

/** Output belongs to the script instance even when its worker outlives evaluation. */
abstract class ConsoleScript extends Script {
    PrintWriter consoleOutput = new PrintWriter(System.out, true)
    @Override void print(Object value) { consoleOutput.print(value); consoleOutput.flush() }
    @Override void println(Object value) { consoleOutput.println(value); consoleOutput.flush() }
    @Override void println() { consoleOutput.println(); consoleOutput.flush() }
    @Override void printf(String format, Object value) { consoleOutput.printf(format, value); consoleOutput.flush() }
    @Override void printf(String format, Object[] values) { consoleOutput.printf(format, values); consoleOutput.flush() }
}
