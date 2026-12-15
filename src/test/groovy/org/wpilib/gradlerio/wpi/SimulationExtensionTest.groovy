package org.wpilib.gradlerio.wpi

import org.gradle.testfixtures.ProjectBuilder
import spock.lang.Specification

class SimulationExtensionTest extends Specification {
    def project = ProjectBuilder.builder().build()
    WPIExtension wpi

    def setup() {
        project.pluginManager.apply(WPIPlugin)
        wpi = project.extensions.getByType(WPIExtension)
    }

    def "the GUI adds SDL as a #buildType runtime dependency only"() {
        when:
        def gui = wpi.sim.addGui()
        wpi.versions.libSdlGpuVersion.set('1.2.3')
        def config = project.configurations.getByName("simulation${buildType}")
        def sdl = config.dependencies.find { it.name == 'libsdl-gpu' }

        then:
        wpi.sim.halExtensions.toList() == [gui]
        sdl != null
        sdl.group == 'org.wpilib.thirdparty'
        sdl.version == '1.2.3'
        sdl.artifacts*.classifier == ["${wpi.platforms.desktop}${suffix}"]
        sdl.artifacts*.extension == ['zip']

        where:
        buildType | suffix
        'Debug'   | 'shareddebug'
        'Release' | 'shared'
    }

    def "simulation without the GUI does not require SDL"() {
        when:
        wpi.sim.addDriverstation()

        then:
        wpi.sim.debugConfiguration.dependencies*.name == ['halsim_ds_socket']
        wpi.sim.releaseConfiguration.dependencies*.name == ['halsim_ds_socket']
    }
}
