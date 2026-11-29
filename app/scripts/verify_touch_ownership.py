"""运行实际纯 Kotlin 所有权与触点测试，绕过已知无法编译的完整 Android 测试源集。

Runs production Kotlin ownership/pointer tests outside the orphaned Android test source set.
"""
from pathlib import Path
import os
import subprocess
import tempfile


def main():
    repo = Path(__file__).resolve().parents[2]
    gradle_home = Path(os.environ.get('GRADLE_USER_HOME', str(Path.home() / '.gradle')))
    distributions = list((gradle_home / 'wrapper/dists').glob('gradle-*-bin/*/gradle-*/lib'))
    if not distributions:
        raise RuntimeError('Run the project Gradle wrapper once before isolated Kotlin tests')
    libraries = [p for p in distributions[-1].glob('*.jar') if p.name.startswith((
        'kotlin-stdlib-', 'kotlin-reflect-', 'kotlin-compiler-embeddable-',
        'kotlinx-coroutines-', 'annotations-', 'trove4j-',
    ))]
    cache = gradle_home / 'caches/modules-2/files-2.1'
    libraries.extend([
        next((cache / 'junit/junit/4.13.2').glob('*/*.jar')),
        next((cache / 'org.hamcrest/hamcrest-core/1.3').glob('*/*.jar')),
    ])
    classpath = os.pathsep.join(map(str, libraries))
    main_source = repo / 'app/app/src/main/kotlin/com/oas/ghio/bridge'
    tests = repo / 'app/app/src/test/kotlin/com/oas/ghio/bridge'
    with tempfile.TemporaryDirectory(prefix='oas-touch-tests-') as directory:
        output = Path(directory) / 'checks.jar'
        subprocess.run([
            'java', '-cp', classpath, 'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler',
            '-no-stdlib', '-no-reflect', '-classpath', classpath, '-d', str(output),
            str(main_source / 'TouchPointerSequence.kt'),
            str(main_source / 'TouchOwnershipPolicy.kt'),
            str(tests / 'TouchPointerSequenceTest.kt'),
            str(tests / 'TouchOwnershipPolicyTest.kt'),
        ], check=True)
        subprocess.run([
            'java', '-cp', str(output) + os.pathsep + classpath, 'org.junit.runner.JUnitCore',
            'com.oas.ghio.bridge.TouchPointerSequenceTest',
            'com.oas.ghio.bridge.TouchOwnershipPolicyTest',
        ], check=True)


if __name__ == '__main__':
    main()
