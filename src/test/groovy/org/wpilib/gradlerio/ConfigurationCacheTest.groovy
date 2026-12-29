package org.wpilib.gradlerio

import groovy.json.JsonSlurper
import org.gradle.testkit.runner.GradleRunner
import org.wpilib.toolchain.NativePlatforms
import spock.lang.Specification
import spock.lang.TempDir

import java.util.jar.JarOutputStream
import java.util.jar.Manifest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ConfigurationCacheTest extends Specification {
    @TempDir File projectDir
    File buildFile

    def setup() {
        new File(projectDir, 'settings.gradle').text = "rootProject.name = 'robot'"
        buildFile = new File(projectDir, 'build.gradle')
        buildFile.text = '''
plugins {
    id 'application'
    id 'org.wpilib.GradleRIO'
}
application.mainClass = 'Main'
'''
        def source = new File(projectDir, 'src/main/java/Main.java')
        source.parentFile.mkdirs()
        source.text = '''
public class Main {
    public static void main(String[] args) {
        System.out.println("JNI=" + System.getProperty("java.library.path"));
        System.out.println("SIM=" + System.getenv("HALSIM_EXTENSIONS"));
        System.out.println("HOST=" + System.getenv("HALSIMWS_HOST"));
    }
}
'''
    }

    private def build(String... args) {
        GradleRunner.create()
            .withProjectDir(projectDir)
            .withPluginClasspath()
            .withArguments(['--offline', '--configuration-cache', '--configuration-cache-problems=fail', *args])
            .build()
    }

    def "Java simulation reuses the configuration cache with #variant JNI libraries"() {
        given:
        def classifier = NativePlatforms.desktop + (variant == 'debug' ? 'debug' : '')
        def archive = new File(projectDir, "repo/example/sim/1/sim-1-${classifier}.zip")
        archive.parentFile.mkdirs()
        new ZipOutputStream(archive.newOutputStream()).withCloseable { zip ->
            zip.putNextEntry(new ZipEntry('lib/libsim.so'))
            zip.write('simulation'.bytes)
        }
        buildFile << """
repositories {
    maven {
        name = 'TestRepo'
        url = uri('repo')
        metadataSources { artifact() }
    }
}
wpi.java.configureApplication(application)
wpi.java.configureTestTasks(test)
wpi.java.runSimWithDebugJni = ${variant == 'debug'}
wpi.sim.envVar('HALSIMWS_HOST', 'localhost')
def sim = wpi.sim.addDep('Simulator', 'example', 'sim')
sim.version = '1'
sim.defaultEnabled = true
run.debugOptions.port = 8123
"""
        def args = ['clean', 'test', 'run', 'simulateExternalJava', 'explainRepositories']
        def directory = new File(projectDir, "build/jni/${variant}")
        def library = new File(directory, 'libsim.so')

        when:
        def first = build(*args)
        def second = build(*args)
        def info = new JsonSlurper().parse(new File(projectDir, 'build/sim/java.json'))[0]

        then:
        first.output.contains('Configuration cache entry stored')
        second.output.contains('Configuration cache entry reused')
        second.output.contains('TestRepo -> ')
        second.output.contains("JNI=${directory}")
        second.output.contains("SIM=${library}")
        second.output.contains('HOST=localhost')
        library.text == 'simulation'
        info.libraryDir == directory.absolutePath
        info.extensions == [[name: 'Simulator', libName: library.absolutePath, defaultEnabled: true]]
        info.environment == [HALSIMWS_HOST: 'localhost']
        info.name == 'robot (in project robot)'
        info.mainClassName == 'Main'
        info.taskPath == ':run'
        info.debugPort == 8123

        where:
        variant << ['debug', 'release']
    }

    def "dry deployment reuses configuration and deploys the rebuilt Java classpath and JNI libraries"() {
        given:
        new ZipOutputStream(new File(projectDir, 'jni.zip').newOutputStream()).withCloseable { zip ->
            zip.putNextEntry(new ZipEntry('lib/libexample.so'))
            zip.write('native'.bytes)
        }
        buildFile << '''
deploy {
    targets {
        systemcore(getTargetTypeClass('Systemcore')) {
            addAddress('example.invalid')
            artifacts {
                app(getArtifactTypeClass('WPILibJavaArtifact')) {}
            }
        }
    }
}
deploy.targets.systemcore.artifacts.app.configureApplication(application)
dependencies { systemcoreRelease files('jni.zip') }
'''
        def args = ['clean', 'deploy', '-Pdeploy-dry']

        when:
        build(*args)
        def result = build(*args)

        then:
        result.output.contains('Configuration cache entry reused')
        result.output.contains('Using DrySessionController for target systemcore')
        result.output.contains('robot.jar')
        result.output.contains('libexample.so')
        new File(projectDir, 'build/debug/systemcore.json').isFile()
    }

    def "native compilation and simulation metadata reuse the configuration cache"() {
        given:
        buildFile.text = '''
plugins {
    id 'cpp'
    id 'org.wpilib.GradleRIO'
}
model {
    components {
        main(NativeExecutableSpec) {
            targetPlatform wpi.platforms.desktop
            wpi.cpp.enableExternalTasks(it)
        }
    }
}
'''
        def source = new File(projectDir, 'src/main/cpp/main.cpp')
        source.parentFile.mkdirs()
        source.text = 'int main() { return 0; }'
        def install = new File(projectDir, 'build/install/main/release')
        def args = ['clean', 'simulateExternalNativeRelease', '-Ptoolchain-optional-systemcore']

        when:
        build(*args)
        def result = build(*args)
        def info = new JsonSlurper().parse(new File(projectDir, 'build/sim/release_native.json'))[0]

        then:
        result.output.contains('Configuration cache entry reused')
        info.name == 'main (in project robot)'
        info.libpaths.contains(install.absolutePath)
        info.launchfile.startsWith(install.absolutePath)
    }

    def "changing IntelliJ sync mode restores modular dependencies to the compile classpath"() {
        given:
        def manifest = new Manifest()
        manifest.mainAttributes.putValue('Manifest-Version', '1.0')
        manifest.mainAttributes.putValue('Automatic-Module-Name', 'example.library')
        new JarOutputStream(new File(projectDir, 'library.jar').newOutputStream(), manifest).close()
        buildFile << '''
dependencies { implementation files('library.jar') }
compileJava.doFirst { task -> println "Compile classpath = ${task.classpath.files*.name}" }
'''

        expect:
        build('clean', 'compileJava').output.contains('Compile classpath = []')
        build('clean', 'compileJava', '-Didea.sync.active=true').output.contains('Compile classpath = [library.jar]')
        build('clean', 'compileJava', '-Didea.sync.active=true').output.contains('Configuration cache entry reused')
    }
}
