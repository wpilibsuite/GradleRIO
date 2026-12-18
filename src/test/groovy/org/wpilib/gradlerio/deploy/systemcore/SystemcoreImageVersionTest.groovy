package org.wpilib.gradlerio.deploy.systemcore

import org.gradle.testfixtures.ProjectBuilder
import org.wpilib.deployutils.deploy.CommandDeployResult
import org.wpilib.deployutils.deploy.context.DeployContext
import org.wpilib.deployutils.deploy.target.discovery.TargetVerificationException
import org.wpilib.gradlerio.GradleRIOPlugin
import spock.lang.Specification

class SystemcoreImageVersionTest extends Specification {
    private static final String READ_RELEASE = 'cat /etc/release.txt'

    def project = ProjectBuilder.builder().build()
    def context = Mock(DeployContext)
    Systemcore target

    def setup() {
        project.pluginManager.apply(GradleRIOPlugin)
        target = project.deploy.targets.create('systemcore', Systemcore)
    }

    def "WPILib #wpilibVersion accepts Systemcore image #release.trim()"() {
        given:
        project.wpi.wpilibVersion.set(wpilibVersion)

        when:
        def verified = target.verify(context)

        then:
        1 * context.execute(READ_RELEASE) >> new CommandDeployResult(READ_RELEASE, release, 0)
        verified

        where:
        wpilibVersion     | release
        '2027.1-1'        | 'limelightosr-2027.1.0-beta-release\n'
        '2027.1-2.1-rc'   | 'limelightosr-2027.1.42-release'
        '2027.2-1-beta'   | 'limelightosr-2027.2.3\r\n'
        '2027.2-1'        | '2027.2.0'
        '2028.10-3'       | 'limelightosr-2028.10.0'
    }

    def "WPILib #wpilibVersion rejects Systemcore image #release"() {
        given:
        project.wpi.wpilibVersion.set(wpilibVersion)
        context.execute(READ_RELEASE) >> new CommandDeployResult(READ_RELEASE, release, 0)

        when:
        target.verify(context)

        then:
        def ex = thrown(TargetVerificationException)
        ex.message.contains(wpilibVersion)
        ex.message.contains(release)

        where:
        wpilibVersion | release
        '2027.1-1'    | 'limelightosr-2027.2.0-beta-release'
        '2027.2-1'    | 'limelightosr-2027.1.0'
        '2027.1-1'    | 'limelightosr-2027.10.0'
        '2027.1-1'    | 'limelightosr-2028.1.0'
    }

    def "rejects an unreadable or malformed Systemcore release file"() {
        given:
        context.execute(READ_RELEASE) >> new CommandDeployResult(READ_RELEASE, release, exitCode)

        when:
        target.verify(context)

        then:
        def ex = thrown(TargetVerificationException)
        ex.message.contains('/etc/release.txt')

        where:
        release                   | exitCode
        'limelightosr-2027.1.0'   | 1
        ''                        | 0
        'limelightosr-unknown'    | 0
    }

    def "rejects a WPILib version without an image version"() {
        given:
        project.wpi.wpilibVersion.set('2027-1')

        when:
        target.verify(context)

        then:
        def ex = thrown(TargetVerificationException)
        ex.message.contains('2027-1')
        0 * context.execute(_)
    }

    def "dry runs and disabled checks skip the remote read"() {
        given:
        target.dry = dry
        target.checkImage = checkImage

        when:
        def verified = target.verify(context)

        then:
        verified
        0 * context.execute(_)

        where:
        dry   | checkImage
        false | false
        true  | true
    }
}
