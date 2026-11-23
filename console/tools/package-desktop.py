#!/usr/bin/env python3
"""Build an OS-native app image with bundled Java and a verified child-worker launch."""
import argparse
import hashlib
import os
from pathlib import Path
import platform
import plistlib
import shutil
import subprocess
import sys
import textwrap
import xml.etree.ElementTree as ET
import zipfile


def run(args, **kwargs):
    print('+', ' '.join(map(str, args)), flush=True)
    subprocess.run(list(map(str, args)), check=True, **kwargs)


def manifest_classpath(names):
    value = 'Class-Path: ' + ' '.join(names)
    lines = []
    while len(value.encode('utf-8')) > 70:
        cut = 70
        lines.append(value[:cut])
        value = ' ' + value[cut:]
    lines.append(value)
    return ('Manifest-Version: 1.0\r\nMain-Class: ai.badmonkey.agentspaces.groovy.console.FleetConsoleLauncher\r\n' + '\r\n'.join(lines) + '\r\n\r\n').encode()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--skip-build', action='store_true', help='Use an already verified Maven package')
    parser.add_argument('--installer', action='store_true', help='Also build a native dmg/msi/deb (requires platform installer tools)')
    parser.add_argument('--smoke-test', action='store_true', help='Run the bundled launcher and its child JVM without opening a window')
    args = parser.parse_args()
    console = Path(__file__).resolve().parents[1]
    root = console.parent
    if not args.skip_build:
        run(['mvn', '-B', '-ntp', '-pl', 'console', '-am', 'package', '-DskipTests'], cwd=root)
    ns = {'m': 'http://maven.apache.org/POM/4.0.0'}
    pom = ET.parse(console / 'pom.xml').getroot()
    version = pom.findtext('m:parent/m:version', namespaces=ns)
    jar = console / 'target' / f'agentspaces-groovy-console-{version}.jar'
    cp = console / 'target/runtime-classpath.txt'
    if not jar.exists() or not cp.exists():
        raise SystemExit('Run Maven package first; the console jar and runtime classpath are required.')
    system = platform.system()
    if system not in ('Darwin', 'Linux', 'Windows'):
        raise SystemExit('Supported packaging hosts: macOS, Linux, Windows')
    tools = {}
    for tool in ('jlink', 'jpackage'):
        tools[tool] = shutil.which(tool)
        if not tools[tool]:
            raise SystemExit(f'{tool} is required: use JDK 21 or newer to build desktop bundles.')
    stage = console / 'target' / 'desktop-stage'
    dest = console / 'target' / 'desktop'
    if stage.exists():
        shutil.rmtree(stage)
    stage.mkdir(parents=True)
    inputs = stage / 'input'
    inputs.mkdir()
    paths = [Path(p) for p in cp.read_text().strip().split(os.pathsep) if p]
    names = []
    for path in paths:
        if path.suffix != '.jar' or not path.exists():
            raise SystemExit(f'Runtime dependency must be a packaged jar: {path}. Run Maven package, not only compile.')
        target = inputs / path.name
        if target.exists() and target.read_bytes() != path.read_bytes():
            raise SystemExit('Conflicting runtime jar names: ' + path.name)
        shutil.copy2(path, target)
        if path.name not in names:
            names.append(path.name)
    # jpackage's main jar launches with its manifest classpath. The same classpath
    # works when the editor starts java from the bundled runtime for a child worker.
    with zipfile.ZipFile(jar) as source, zipfile.ZipFile(inputs / jar.name, 'w', zipfile.ZIP_DEFLATED) as target:
        for item in source.infolist():
            if item.filename != 'META-INF/MANIFEST.MF':
                target.writestr(item, source.read(item.filename))
        target.writestr('META-INF/MANIFEST.MF', manifest_classpath(names))
    runtime = stage / 'runtime'
    run([tools['jlink'], '--add-modules', 'java.se,jdk.httpserver,jdk.compiler,jdk.unsupported,jdk.crypto.ec,jdk.zipfs,jdk.localedata',
         '--strip-debug', '--no-header-files', '--no-man-pages', '--output', runtime])
    # Keep bin/java: jpackage's stripped default runtime can omit the command that
    # isolated notebook workers require.
    executable = runtime / 'bin' / ('java.exe' if system == 'Windows' else 'java')
    if not executable.exists():
        raise SystemExit('The bundled runtime must contain bin/java for notebook worker processes.')
    app_name = 'AgentSpacesGroovy'
    package_version = version.split('-')[0]
    # Apple rejects a zero major bundle version; retain the Maven version in the archive.
    if system == 'Darwin' and package_version.split('.')[0] == '0':
        package_version = '1.' + '.'.join(package_version.split('.')[1:])
    dest.mkdir(exist_ok=True)
    image = dest / (app_name + '.app' if system == 'Darwin' else app_name)
    if image.exists():
        shutil.rmtree(image)
    run([tools['jpackage'], '--type', 'app-image', '--name', app_name, '--app-version', package_version,
         '--vendor', 'Bad Monkey, Inc.', '--description', 'Groovy notebooks for peer-to-peer AgentSpaces applications',
         '--input', inputs, '--main-jar', jar.name,
         '--main-class', 'ai.badmonkey.agentspaces.groovy.console.FleetConsoleLauncher',
         '--runtime-image', runtime, '--dest', dest])
    if system == 'Darwin':
        info_path = image / 'Contents' / 'Info.plist'
        with info_path.open('rb') as source:
            info = plistlib.load(source)
        info['NSLocalNetworkUsageDescription'] = 'Connect to AgentSpaces peers, join notebook shares, and exchange chat and notebook sources on your local network.'
        with info_path.open('wb') as target:
            plistlib.dump(info, target)
        # jpackage creates a development signature; renew it after editing metadata.
        run(['/usr/bin/codesign', '--force', '--sign', '-', image])
    launcher = image / ('Contents/MacOS/' + app_name if system == 'Darwin' else app_name + '.exe' if system == 'Windows' else 'bin/' + app_name)
    if args.smoke_test:
        run([launcher, '--help'], timeout=30)
        run([launcher, '--check-editor'], timeout=30)
        run([launcher, '--check-worker'], timeout=45)
        run([launcher, '--check-share'], timeout=45)
    archive = dest / f'AgentSpacesGroovy-{version}-{system.lower()}-{platform.machine()}.zip'
    if archive.exists():
        archive.unlink()
    with zipfile.ZipFile(archive, 'w', zipfile.ZIP_DEFLATED) as zipped:
        for path in sorted(image.rglob('*')):
            if path.is_file():
                zipped.write(path, Path(image.name) / path.relative_to(image))
        zipped.write(root / 'LICENSE', 'LICENSE')
        zipped.write(root / 'NOTICE', 'NOTICE')
        zipped.write(console / 'THIRD-PARTY-ML.md', 'THIRD-PARTY-ML.md')
        zipped.write(console / 'THIRD-PARTY-UI.md', 'THIRD-PARTY-UI.md')
        for dependency in paths:
            if dependency.name.startswith(('tribuo-', 'libsvm-', 'olcut-', 'protobuf-java-', 'rsyntaxtextarea-', 'flatlaf-')):
                with zipfile.ZipFile(dependency) as vendor:
                    for member in vendor.namelist():
                        if member.upper().startswith('META-INF/') and member.upper().split('/')[-1].startswith(('LICENSE', 'NOTICE')):
                            zipped.writestr('third-party/' + dependency.stem + '/' + member.split('/')[-1], vendor.read(member))
        zipped.writestr('README.txt', textwrap.dedent('''\
            AgentSpaces Groovy Notebooks
            This bundle includes its Java runtime. Launch AgentSpacesGroovy and click Run notebook.
            Each notebook owns a separate worker JVM. Force stop worker preserves editor source.
            Configure peer edits YAML without starting code; save notebooks/configuration in your own directory.
            This is an unsigned development build. Native release signing belongs in the release environment.
            Source: https://github.com/badmonkeyai/agentspaces-groovy
            '''))
    (dest / (archive.name + '.sha256')).write_text(hashlib.sha256(archive.read_bytes()).hexdigest() + '  ' + archive.name + '\n')
    if args.installer:
        installer = {'Darwin': 'dmg', 'Windows': 'msi', 'Linux': 'deb'}[system]
        run([tools['jpackage'], '--type', installer, '--name', app_name, '--app-version', package_version,
             '--app-image', image, '--dest', dest])
    print('Desktop image:', image)
    print('Portable bundle:', archive)


if __name__ == '__main__':
    main()
