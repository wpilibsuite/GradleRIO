package org.wpilib.gradlerio.simulation;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

import javax.inject.Inject;

import com.google.gson.GsonBuilder;

import org.codehaus.groovy.runtime.ResourceGroovyMethods;
import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.TaskAction;
import org.gradle.language.nativeplatform.HeaderExportingSourceSet;
import org.gradle.nativeplatform.NativeBinarySpec;
import org.gradle.nativeplatform.NativeDependencySet;
import org.gradle.nativeplatform.NativeExecutableBinarySpec;
import org.gradle.nativeplatform.tasks.InstallExecutable;
import org.gradle.nativeplatform.test.NativeTestSuiteBinarySpec;
import org.gradle.nativeplatform.toolchain.Clang;
import org.wpilib.gradlerio.wpi.WPIExtension;
import org.wpilib.gradlerio.wpi.simulation.SimulationExtension;
import org.wpilib.vscode.dependencies.SourceContainingNativeDependencySet;

public class NativeExternalSimulationTask extends DefaultTask {

    // Resolve model objects into plain values before Gradle stores the task.
    private final transient List<NativeBinarySpec> binaries = new ArrayList<>();
    private final Provider<List<BinaryInfo>> binaryInfo;
    private final Provider<Map<String, String>> environment;

    public record BinaryInfo(String name, String launchfile, boolean clang, File directory,
            List<HalSimPair> libraries, List<File> srcpaths, List<File> headerpaths, List<File> libsrcpaths) {}

    @Internal
    public List<NativeBinarySpec> getBinaries() {
        return binaries;
    }

    private InstallExecutable getInstallForBinary(NativeBinarySpec binary) {
        if (binary instanceof NativeExecutableBinarySpec) {
            return (InstallExecutable)((NativeExecutableBinarySpec)binary).getTasks().getInstall();
        } else if (binary instanceof NativeTestSuiteBinarySpec) {
            return (InstallExecutable)((NativeTestSuiteBinarySpec)binary).getTasks().getInstall();
        } else {
            throw new GradleException("Unknown binary type");
        }
    }

    @Inject
    public NativeExternalSimulationTask(ObjectFactory objects) {
        getOutputs().upToDateWhen(spec -> false);
        Callable<Object[]> cbl = () -> binaries.stream().map(this::getInstallForBinary).toArray();
        dependsOn(cbl);
        simulationFile = objects.fileProperty();
        String projectName = getProject().getName();
        SimulationExtension sim = getProject().getExtensions().getByType(WPIExtension.class).getSim();
        environment = getProject().provider(sim::getEnvironment);
        binaryInfo = getProject().provider(() -> binaries.stream()
                .map(binary -> describeBinary(binary, projectName, sim)).toList());
    }

    private final RegularFileProperty simulationFile;

    @OutputFile
    public RegularFileProperty getSimulationFile() {
        return simulationFile;
    }

    public static class SimInfo {
        public final String type = "native";
        public String name;
        public List<HalSimPair> extensions;
        public String launchfile;
        public boolean clang;
        public Map<String, String> environment;

        public Object[] srcpaths;
        public Object[] headerpaths;
        public Object[] libpaths;
        public Object[] libsrcpaths;
        public SimInfo(String name, List<HalSimPair> extensions, String launchfile, boolean clang,
                Map<String, String> environment, List<File> srcpaths, List<File> headerpaths, List<File> libpaths, List<File> libsrcpaths) {
            this.name = name;
            this.extensions = extensions;
            this.launchfile = launchfile;
            this.clang = clang;
            this.environment = environment;
            this.srcpaths = srcpaths.stream().map(x -> x.getAbsolutePath()).toArray();
            this.headerpaths = headerpaths.stream().map(x -> x.getAbsolutePath()).toArray();
            this.libpaths = libpaths.stream().map(x -> x.getAbsolutePath()).toArray();
            this.libsrcpaths = libsrcpaths.stream().map(x -> x.getAbsolutePath()).toArray();
        }
    }

    private BinaryInfo describeBinary(NativeBinarySpec binary, String projectName, SimulationExtension sim) {
        InstallExecutable install = getInstallForBinary(binary);

        String name = binary.getComponent().getName() + " (in project " + projectName + ")";

        String launchfile = install.getInstalledExecutable().get().getAsFile().getAbsolutePath();
        boolean clang = binary.getToolChain() instanceof Clang;

        List<File> srcpaths = new ArrayList<>();
        List<File> headerpaths = new ArrayList<>();
        List<File> libsrcpaths = new ArrayList<>();

        for (HeaderExportingSourceSet sourceSet : binary.getInputs().withType(HeaderExportingSourceSet.class)) {
            srcpaths.addAll(sourceSet.getSource().getSrcDirs());
            srcpaths.addAll(sourceSet.getExportedHeaders().getSrcDirs());
        }

        for (NativeDependencySet ds : binary.getLibs()) {
            headerpaths.addAll(ds.getIncludeRoots().getFiles());

            if (ds instanceof SourceContainingNativeDependencySet) {
                SourceContainingNativeDependencySet scnDs = (SourceContainingNativeDependencySet)ds;
                libsrcpaths.addAll(scnDs.getSourceRoots().getFiles());
            }
        }

        return new BinaryInfo(name, launchfile, clang, install.getInstallDirectory().get().getAsFile(),
                sim.getHalSimLibraries(binary.getBuildType().getName().contains("debug")), srcpaths, headerpaths, libsrcpaths);
    }

    @TaskAction
    public void execute() throws IOException {
        List<SimInfo> simInfo = new ArrayList<>();
        for (BinaryInfo binary : binaryInfo.get()) {
            List<File> libpaths = NativeSimulationTask.getLibraryPaths(binary.directory());
            List<HalSimPair> extensions = SimulationExtension.getHalSimLocations(libpaths, binary.libraries());
            simInfo.add(new SimInfo(binary.name(), extensions, binary.launchfile(), binary.clang(), environment.get(),
                    binary.srcpaths(), binary.headerpaths(), libpaths, binary.libsrcpaths()));
        }

        GsonBuilder builder = new GsonBuilder();
        builder.setPrettyPrinting();
        File outputFile = simulationFile.get().getAsFile();
        outputFile.getParentFile().mkdirs();
        ResourceGroovyMethods.setText(outputFile, builder.create().toJson(simInfo), "UTF-8");
    }
}
