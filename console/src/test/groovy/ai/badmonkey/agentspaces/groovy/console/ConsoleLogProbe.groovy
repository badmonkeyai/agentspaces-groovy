/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console
class ConsoleLogProbe {
    static void main(String[] args){ConsoleLog.start('log-test');System.err.println('Synthetic space error');throw new IllegalStateException('Synthetic fatal connection failure')}
}
