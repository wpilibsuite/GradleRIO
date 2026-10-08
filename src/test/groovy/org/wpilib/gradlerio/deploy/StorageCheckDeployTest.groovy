package org.wpilib.gradlerio.deploy

import org.gradle.testkit.runner.GradleRunner
import static org.gradle.testkit.runner.TaskOutcome.*
import spock.lang.TempDir
import spock.lang.Specification

class StorageCheckDeployTest extends Specification {
    @TempDir File testProjectDir

    def setup() {
        new File(testProjectDir, 'settings.gradle') << ''
        new File(testProjectDir, 'src/main/deploy').mkdirs()
        new File(testProjectDir, 'src/main/deploy/example.txt') << 'hello'
        // A custom host name keeps discovery on plain SSH locations, which honor dry runs
        new File(testProjectDir, 'build.gradle') << """
plugins {
    id 'java'
    id 'org.wpilib.GradleRIO'
}

deploy {
    targets {
        systemcore(getTargetTypeClass('Systemcore')) {
            useCustomSystemcoreHostName('dryhost')
            artifacts {
                staticFiles(getArtifactTypeClass('FileTreeArtifact')) {
                    files = project.fileTree('src/main/deploy')
                    directory = '/home/systemcore/deploy'
                }
            }
        }
    }
}
"""
    }

    def runDeploy(String... extraArgs) {
        GradleRunner.create()
            .withProjectDir(testProjectDir)
            .withArguments(['deploy', '-Pdeploy-dry', '--stacktrace'] + extraArgs.toList())
            .withPluginClasspath()
            .build()
    }

    def "Storage check runs in the first stage, before the program is stopped"() {
        when:
        def result = runDeploy()
        def paths = result.tasks*.path
        def checkIndex = paths.findIndexOf { it.contains('storageCheck') }
        def killIndex = paths.findIndexOf { it.contains('programKill') }

        then:
        checkIndex >= 0
        killIndex >= 0
        result.tasks[checkIndex].outcome == SUCCESS
        checkIndex < killIndex
        result.output.contains('Storage check skipped, could not read free space')
    }

    def "skipStorageCheck disables the check"() {
        when:
        def result = runDeploy('-PskipStorageCheck')

        then:
        result.task(':deploy').outcome == SUCCESS
        !result.output.contains('Storage check skipped, could not read free space')
    }
}
