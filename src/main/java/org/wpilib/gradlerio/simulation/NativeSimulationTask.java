package org.wpilib.gradlerio.simulation;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;

import javax.inject.Inject;

import org.gradle.api.GradleException;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.AbstractExecTask;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.TaskAction;
import org.gradle.nativeplatform.NativeBinarySpec;
import org.gradle.nativeplatform.NativeExecutableBinarySpec;
import org.gradle.nativeplatform.tasks.InstallExecutable;
import org.wpilib.gradlerio.wpi.WPIExtension;
import org.wpilib.gradlerio.wpi.simulation.SimulationExtension;

public abstract class NativeSimulationTask extends AbstractExecTask<NativeSimulationTask> {
    // The software model is only needed to build the task graph and calculate the launch details.
    private final transient List<NativeBinarySpec> binaries = new ArrayList<>();
    private final Provider<List<LaunchInfo>> launches;

    public record LaunchInfo(File script, File directory, List<HalSimPair> libraries) {}

    @Internal
    public List<NativeBinarySpec> getBinaries() {
        return binaries;
    }

    private InstallExecutable getInstallForBinary(NativeBinarySpec binary) {
        if (binary instanceof NativeExecutableBinarySpec) {
            return (InstallExecutable)((NativeExecutableBinarySpec)binary).getTasks().getInstall();
        } else {
            throw new GradleException("Unknown binary type");
        }
    }

    @Inject
    public NativeSimulationTask() {
        super(NativeSimulationTask.class);
        getOutputs().upToDateWhen(spec -> false);
        dependsOn((Callable<Object[]>) () -> binaries.stream().map(this::getInstallForBinary).toArray());
        SimulationExtension sim = getProject().getExtensions().getByType(WPIExtension.class).getSim();
        launches = getProject().provider(() -> binaries.stream().map(binary -> {
            InstallExecutable install = getInstallForBinary(binary);
            return new LaunchInfo(install.getRunScriptFile().get().getAsFile(),
                    install.getInstallDirectory().get().getAsFile(),
                    sim.getHalSimLibraries(binary.getBuildType().getName().contains("debug")));
        }).toList());
    }

    static List<File> getLibraryPaths(File directory) {
        File[] subdirectories = directory.listFiles(File::isDirectory);
        if (subdirectories == null) {
            throw new GradleException("Cannot list native installation directory " + directory);
        }
        List<File> paths = new ArrayList<>(Arrays.asList(subdirectories));
        paths.add(directory);
        return paths;
    }

    @TaskAction
    @Override
    protected void exec() {
        List<LaunchInfo> launchInfo = launches.get();
        if (launchInfo.size() != 1) {
            throw new GradleException("Must have 1 and only 1 binary");
        }
        LaunchInfo launch = launchInfo.get(0);
        setExecutable(launch.script());
        List<HalSimPair> extensions = SimulationExtension.getHalSimLocations(getLibraryPaths(launch.directory()),
                launch.libraries());
        Optional<String> extensionString = extensions.stream().filter(x -> x.defaultEnabled).map(x -> x.libName).reduce((a, b) -> a + File.pathSeparator + b);
        if (extensionString.isPresent()) {
            environment("HALSIM_EXTENSIONS", extensionString.get());
        }

        super.exec();
    }

}
