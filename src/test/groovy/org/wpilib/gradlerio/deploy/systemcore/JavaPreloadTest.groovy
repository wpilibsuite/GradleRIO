package org.wpilib.gradlerio.deploy.systemcore

import org.gradle.testkit.runner.GradleRunner
import spock.lang.Specification
import spock.lang.TempDir

import static org.gradle.testkit.runner.TaskOutcome.SUCCESS

class JavaPreloadTest extends Specification {
    @TempDir File projectDir

    private File write(String path, String contents) {
        def file = new File(projectDir, path)
        file.parentFile.mkdirs()
        file.text = contents
        file
    }

    private def build(String... args) {
        GradleRunner.create().withProjectDir(projectDir).withPluginClasspath()
            .withArguments(['--offline', '-Pdeploy-dry', *args]).build()
    }

    def "preloading follows the application classpath and is opt-in on each deployment"() {
        given:
        write('settings.gradle', "rootProject.name = 'robot'\ninclude 'library'")
        write('library/build.gradle', "plugins { id 'java' }")
        write('library/src/main/java/Used.java', 'package vendor; public class Used {} class Unused {}')
        write('src/main/java/Main.java', 'package first; class Main { vendor.Used field; }')
        write('build.gradle', '''
            plugins {
                id 'application'
                id 'org.wpilib.GradleRIO'
            }
            dependencies { implementation project(':library') }
            deploy {
                targets {
                    systemcore(getTargetTypeClass('Systemcore')) {
                        useCustomSystemcoreHostName('example.invalid')
                        artifacts {
                            wpilibJava(getArtifactTypeClass('WPILibJavaArtifact')) {}
                        }
                    }
                }
            }
            application.mainClass = 'first.Main'
            def robot = deploy.targets.systemcore.artifacts.wpilibJava
            robot.configureApplication(application)
            wpi.java.configureApplication(application)
            if (hasProperty('preload')) {
                wpi.java.preloadClasses = true
            }
            if (hasProperty('everything')) {
                generatePreloadList { includeAll = true }
            }
            def command = robot.robotCommandArtifact
            def generateArgs = command.argFileFunc
            def argsFile = file('robotCommand.args')
            command.argFileFunc = { ctx ->
                def args = generateArgs.apply(ctx)
                argsFile.text = args
                return args
            }
        ''')
        def preload = new File(projectDir, 'build/preload/classes.txt')
        def args = new File(projectDir, 'robotCommand.args')

        when:
        def initial = build('assemble')

        then:
        initial.task(':generatePreloadList') == null
        !preload.exists()

        when:
        def enabled = build('deploy', '-Ppreload')

        then:
        enabled.task(':generatePreloadList').outcome == SUCCESS
        enabled.output.contains('Using DrySessionController')
        enabled.output.contains('-> robotCommand.preload @ /home/systemcore')
        preload.readLines() == ['first.Main', 'vendor.Used']
        args.text.contains('-Dwpilib.preloadFile=/home/systemcore/robotCommand.preload')
        args.text.contains('/home/systemcore/wpilib/classpath/library.jar')
        args.text.contains('/home/systemcore/wpilib/classpath/robot.jar')
        args.text.trim().endsWith('first.Main')

        when:
        def all = build('assemble', '-Ppreload', '-Peverything')

        then:
        all.task(':generatePreloadList').outcome == SUCCESS
        preload.readLines() == ['first.Main', 'vendor.Unused', 'vendor.Used']

        when:
        def disabled = build('deploy')

        then:
        disabled.task(':generatePreloadList') == null
        !disabled.output.contains('robotCommand.preload')
        !args.text.contains('wpilib.preloadFile')
        args.text.trim().endsWith('first.Main')
    }
}
