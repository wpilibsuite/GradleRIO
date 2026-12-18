package org.wpilib.gradlerio.wpi

import org.gradle.testfixtures.ProjectBuilder
import spock.lang.Specification

class WPIVendorVersionTest extends Specification {
    def "GradleRIO loads a vendordep with WPILib version #version"() {
        given:
        def project = ProjectBuilder.builder().build()
        def vendordeps = project.mkdir('vendordeps')
        new File(vendordeps, 'example.json').text = """{
            "name": "Example",
            "uuid": "example",
            "wpilibVersion": "${version}",
            "mavenUrls": [],
            "javaDependencies": [],
            "jniDependencies": [],
            "cppDependencies": []
        }"""

        when:
        project.pluginManager.apply(WPIPlugin)
        def wpi = project.extensions.getByType(WPIExtension)

        then:
        wpi.vendor.wpilibVersion.get() == wpi.wpilibVersion.get()
        wpi.vendor.dependencySet.getByName('example').dependency.wpilibVersion == version

        where:
        version << ['2027.1-1', '2027.1-1-alpha', '2027.1-1.0-beta', '2027.1-1.1-rc']
    }
}
