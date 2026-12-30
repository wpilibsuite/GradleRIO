package org.wpilib.gradlerio.simulation;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.Map;

import javax.inject.Inject;

import com.google.gson.GsonBuilder;

import org.codehaus.groovy.runtime.ResourceGroovyMethods;
import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.plugins.JavaApplication;
import org.gradle.api.plugins.internal.JavaPluginHelper;
import org.gradle.api.plugins.jvm.internal.JvmFeatureInternal;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputDirectory;
import org.gradle.api.tasks.JavaExec;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.TaskAction;
import org.wpilib.gradlerio.wpi.simulation.SimulationExtension;

public abstract class JavaExternalSimulationTask extends DefaultTask {
    private final String projectName;
    private String taskPath;

    @Inject
    public JavaExternalSimulationTask() {
        getOutputs().upToDateWhen(spec -> false);
        projectName = getProject().getName();
    }

    @InputDirectory
    public abstract DirectoryProperty getLibraryDirectory();

    @Input
    public abstract ListProperty<HalSimPair> getSimLibraries();

    @Input
    public abstract MapProperty<String, String> getEnvironment();

    @Input
    @Optional
    protected abstract Property<String> getApplicationName();

    @Input
    @Optional
    protected abstract Property<String> getMainClass();

    @Input
    @Optional
    protected abstract Property<Integer> getDebugPort();

    @OutputFile
    public abstract RegularFileProperty getSimulationFile();

    public static class SimInfo {
        public final String type = "java";
        public final String name;
        public final List<HalSimPair> extensions;
        public final Map<String, String> environment;
        public final String libraryDir;
        public final String mainClassName;
        public final String taskPath;
        public final int debugPort;

        public SimInfo(String name, List<HalSimPair> extensions, Map<String, String> environment, String libraryDir,
                String mainClassName, String taskPath, int debugPort) {
            this.name = name;
            this.extensions = extensions;
            this.environment = environment;
            this.libraryDir = libraryDir;
            this.mainClassName = mainClassName;
            this.taskPath = taskPath;
            this.debugPort = debugPort;
        }
    }

    public void setApplication(JavaApplication application) {
        getApplicationName().set(getProject().provider(application::getApplicationName));
        getMainClass().set(application.getMainClass());
        JvmFeatureInternal mainFeature = JavaPluginHelper.getJavaComponent(getProject()).getMainFeature();
        dependsOn(mainFeature.getRuntimeClasspathConfiguration());
        dependsOn(mainFeature.getJarTask());
        JavaExec runTask = (JavaExec) getProject().getTasks().named("run").get();
        this.taskPath = runTask.getPath();
        getDebugPort().set(runTask.getDebugOptions().getPort());
    }

    @TaskAction
    public void execute() throws IOException {
        if (taskPath == null) {
            throw new GradleException("Java application is not set for simulation task.");
        }

        File ldpath = getLibraryDirectory().get().getAsFile();
        List<HalSimPair> extensions = SimulationExtension.getHalSimLocations(List.of(ldpath), getSimLibraries().get());
        String name = getApplicationName().get() + " (in project " + projectName + ")";
        var simInfo = List.of(new SimInfo(name, extensions, getEnvironment().get(), ldpath.getAbsolutePath(),
                getMainClass().get(), taskPath, getDebugPort().get()));

        GsonBuilder builder = new GsonBuilder();
        builder.setPrettyPrinting();
        File outputFile = getSimulationFile().get().getAsFile();
        outputFile.getParentFile().mkdirs();
        ResourceGroovyMethods.setText(outputFile, builder.create().toJson(simInfo), "UTF-8");
    }
}
