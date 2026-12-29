package org.wpilib.gradlerio.wpi.cpp;

import javax.inject.Inject;

import org.gradle.api.Project;
import org.gradle.api.configuration.BuildFeatures;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.TaskProvider;
import org.gradle.internal.os.OperatingSystem;
import org.gradle.nativeplatform.NativeExecutableBinarySpec;
import org.gradle.nativeplatform.test.NativeTestSuiteBinarySpec;
import org.gradle.platform.base.VariantComponentSpec;
import org.wpilib.gradlerio.simulation.NativeExternalSimulationTask;
import org.wpilib.gradlerio.simulation.NativeSimulationTask;
import org.wpilib.gradlerio.wpi.WPIExtension;
import org.wpilib.gradlerio.wpi.WPIVersionsExtension;
import org.wpilib.nativeutils.NativeUtils;
import org.wpilib.nativeutils.NativeUtilsExtension;
import org.wpilib.nativeutils.vendordeps.WPINativeVendorDepsExtension;
import org.wpilib.toolchain.NativePlatforms;
import org.wpilib.toolchain.ToolchainExtension;
import org.wpilib.toolchain.ToolchainPlugin;
import org.wpilib.toolchain.systemcore.SystemcoreToolchainPlugin;

public class WPINativeExtension {
    private final WPINativeDepsExtension deps;
    private final WPINativeVendorDepsExtension vendor;

    public WPINativeDepsExtension getDeps() {
        return deps;
    }

    public WPINativeVendorDepsExtension getVendor() {
        return vendor;
    }

    private final TaskProvider<NativeExternalSimulationTask> releaseExternalSimulationTask;
    private final TaskProvider<NativeExternalSimulationTask> debugExternalSimulationTask;

    private final TaskProvider<NativeExternalSimulationTask> releaseExternalTestSimulationTask;
    private final TaskProvider<NativeExternalSimulationTask> debugExternalTestSimulationTask;

    public TaskProvider<NativeExternalSimulationTask> getExternalSimulationReleaseTask() {
        return releaseExternalSimulationTask;
    }

    public TaskProvider<NativeExternalSimulationTask> getExternalTestReleaseTask() {
        return releaseExternalTestSimulationTask;
    }

    public TaskProvider<NativeExternalSimulationTask> getExternalSimulationDebugTask() {
        return debugExternalSimulationTask;
    }

    public TaskProvider<NativeExternalSimulationTask> getExternalTestDebugTask() {
        return debugExternalTestSimulationTask;
    }

    public void enableExternalTasks(VariantComponentSpec component) {
        component.getBinaries().withType(NativeExecutableBinarySpec.class, this::enableExternalTasks);
        component.getBinaries().withType(NativeTestSuiteBinarySpec.class, this::enableExternalTasks);
    }

    public void enableExternalTasks(NativeExecutableBinarySpec binary) {
        if (binary.getTargetPlatform().getName().equals(NativePlatforms.desktop)) {
            if (binary.getBuildType().getName().contains("debug")) {
                debugExternalSimulationTask.configure(x -> x.getBinaries().add(binary));
                simulationTaskDebug.configure(x -> x.getBinaries().add(binary));
            } else {
                releaseExternalSimulationTask.configure(x -> x.getBinaries().add(binary));
                simulationTaskRelease.configure(x -> x.getBinaries().add(binary));
            }
        }
    }

    public void enableExternalTasks(NativeTestSuiteBinarySpec binary) {
        if (binary.getTargetPlatform().getName().equals(NativePlatforms.desktop)) {
            if (binary.getBuildType().getName().contains("debug")) {
                debugExternalTestSimulationTask.configure(x -> x.getBinaries().add(binary));
            } else {
                releaseExternalTestSimulationTask.configure(x -> x.getBinaries().add(binary));
            }
        }
    }

    private final TaskProvider<NativeSimulationTask> simulationTaskRelease;
    private final TaskProvider<NativeSimulationTask> simulationTaskDebug;

    private final Property<Boolean> debugSimulation;

    public Property<Boolean> getDebugSimulation() {
        return debugSimulation;
    }

    // ToolchainPlugin currently runs which/where directly during configuration. Supply the same
    // result through Gradle's tracked process API so changes to the compiler path invalidate the cache.
    private static void trackSystemcoreCompiler(Project project, ToolchainExtension toolchains) {
        var service = toolchains.getToolchainGraphService();
        var descriptor = toolchains.getToolchainDescriptors().getByName(SystemcoreToolchainPlugin.toolchainName);
        var compiler = descriptor.getDiscoverers().stream()
                .filter(source -> source.getName().equals("WPILibHome"))
                .flatMap(source -> source.getDiscovererList().stream())
                .map(discoverer -> discoverer.toolName("gcc"))
                .findFirst();
        if (compiler.isEmpty() || service.getWhichResult(compiler.get()) != null) {
            return;
        }
        var result = project.getProviders().exec(spec -> {
            spec.commandLine(OperatingSystem.current().isWindows() ? "where.exe" : "which", compiler.get());
            spec.setIgnoreExitValue(true);
        });
        service.addWhichResult(compiler.get(), result.getStandardOutput().getAsText().get().trim());
    }

    @Inject
    public WPINativeExtension(Project project, WPIExtension wpi, WPIVersionsExtension versions, BuildFeatures features) {
        project.getPluginManager().apply(ToolchainPlugin.class);
        project.getPluginManager().apply(SystemcoreToolchainPlugin.class);
        project.getPluginManager().apply(NativeUtils.class);
        project.getPluginManager().apply(WPINativeCompileRules.class);

        debugSimulation = project.getObjects().property(Boolean.class);
        debugSimulation.set(false);

        NativeUtilsExtension nte = project.getExtensions().getByType(NativeUtilsExtension.class);
        nte.withCrossSystemcore();
        nte.addWpiNativeUtils();

        deps = project.getObjects().newInstance(WPINativeDepsExtension.class, nte);

        vendor = nte.getWpi().getVendorDeps().getNativeVendor();

        ToolchainExtension te = project.getExtensions().getByType(ToolchainExtension.class);
        if (features.getConfigurationCache().getActive().get()) {
            trackSystemcoreCompiler(project, te);
        }
        te.getCrossCompilers().named(nte.getWpi().platforms.systemcore, c -> {
            c.getOptional().set(false);
        });

        nte.getWpi().addWarnings();
        // nte.setSinglePrintPerPlatform();

        nte.getWpi().configureDependencies(wpiDeps -> {
            wpiDeps.getWpiVersion().set(versions.getWpilibVersion());
            wpiDeps.getMrcLibVersion().set(versions.getMrcLibVersion());
        });

        simulationTaskRelease = project.getTasks().register("simulateNativeRelease", NativeSimulationTask.class);
        simulationTaskDebug = project.getTasks().register("simulateNativeDebug", NativeSimulationTask.class);

        project.getTasks().register("simulateNative", t -> {
            var simTask = project.getProviders().provider(() -> {
                if (getDebugSimulation().get()) {
                    return simulationTaskDebug;
                } else {
                    return simulationTaskRelease;
                }
            });
            t.dependsOn(simTask);
        });

        releaseExternalSimulationTask = project.getTasks().register("simulateExternalNativeRelease",
                NativeExternalSimulationTask.class, t -> {
                    t.getSimulationFile().set(project.getLayout().getBuildDirectory().file("sim/release_native.json"));
                });

        debugExternalSimulationTask = project.getTasks().register("simulateExternalNativeDebug",
                NativeExternalSimulationTask.class, t -> {
                    t.getSimulationFile().set(project.getLayout().getBuildDirectory().file("sim/debug_native.json"));
                });

        releaseExternalTestSimulationTask = project.getTasks().register("testExternalNativeRelease",
                NativeExternalSimulationTask.class, t -> {
                    t.getSimulationFile().set(project.getLayout().getBuildDirectory().file("test/release_native.json"));
                });

        debugExternalTestSimulationTask = project.getTasks().register("testExternalNativeDebug",
                NativeExternalSimulationTask.class, t -> {
                    t.getSimulationFile().set(project.getLayout().getBuildDirectory().file("test/debug_native.json"));
                });
    }
}
