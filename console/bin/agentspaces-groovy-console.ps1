# Copyright 2026 Bad Monkey, Inc. Apache-2.0.
$ErrorActionPreference = 'Stop'
$consoleDir = Split-Path -Parent $PSScriptRoot
$projectDir = Split-Path -Parent $consoleDir
$classpathFile = Join-Path $consoleDir 'target/runtime-classpath.txt'
if (!(Test-Path $classpathFile)) { throw 'Build first: mvn -B -ntp package -DskipTests' }
$runtimeClasspath = (Get-Content -Raw $classpathFile).Trim()
$classpath = "$consoleDir/target/classes;$projectDir/groovy/target/classes;$runtimeClasspath"
& java -cp $classpath ai.badmonkey.agentspaces.groovy.console.FleetConsoleLauncher @args
exit $LASTEXITCODE
