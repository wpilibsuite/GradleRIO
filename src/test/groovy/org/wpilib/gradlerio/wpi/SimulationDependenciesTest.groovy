package org.wpilib.gradlerio.wpi

import org.gradle.testfixtures.ProjectBuilder
import spock.lang.Specification

class SimulationDependenciesTest extends Specification {
    def "GUI adds the selected SDL runtime to Java and native simulation"() {
        given:
        def project = ProjectBuilder.builder().build()
        project.pluginManager.apply(WPIPlugin)
        def wpi = project.extensions.getByType(WPIExtension)
        def sim = wpi.sim
        sim.addXRPClient()

        expect:
        sim.enableDebug()*.get().size() == 1
        sim.enableRelease()*.get().size() == 1

        when:
        sim.addGui()
        sim.addSdl()
        wpi.versions.libSdlGpuVersion.set("test-version")

        then:
        sim.halExtensions*.artifactId*.get() as Set == ["halsim_gui", "halsim_xrp"] as Set
        [debug: sim.debugConfiguration, release: sim.releaseConfiguration].every { type, config ->
            def dep = config.dependencies.find { it.name == "libsdl-gpu" }
            def desktop = sim.releaseConfiguration.dependencies.find { it.name == "halsim_gui" }.artifacts.first().classifier
            def classifier = desktop + (type == "debug" ? "shareddebug" : "shared")
            def javaDeps = type == "debug" ? sim.enableDebug() : sim.enableRelease()
            dep.group == "org.wpilib.thirdparty" && dep.version == "test-version" &&
                dep.artifacts.first().classifier == classifier &&
                javaDeps*.get().count("org.wpilib.thirdparty:libsdl-gpu:test-version:${classifier}@zip".toString()) == 1
        }
    }
}
