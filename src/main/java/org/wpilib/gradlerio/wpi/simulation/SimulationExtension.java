package org.wpilib.gradlerio.wpi.simulation;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;

import javax.inject.Inject;

import org.gradle.api.NamedDomainObjectContainer;
import org.gradle.api.Project;
import org.gradle.api.artifacts.ArtifactView;
import org.gradle.api.artifacts.Configuration;
import org.gradle.api.file.FileCollection;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.util.PatternFilterable;
import org.gradle.api.tasks.util.PatternSet;
import org.gradle.nativeplatform.NativeBinarySpec;
import org.gradle.platform.base.VariantComponentSpec;
import org.wpilib.gradlerio.simulation.HalSimPair;
import org.wpilib.gradlerio.wpi.WPIPlugin;
import org.wpilib.gradlerio.wpi.WPIVersionsExtension;

public class SimulationExtension {

    private Map<String, String> environment = new HashMap<>();

    public Map<String, String> getEnvironment() {
        return environment;
    }

    void envVar(String name, String value) {
        environment.put(name, value);
    }

    private NamedDomainObjectContainer<HalSimExtension> halExtensions;

    private final Configuration debugConfiguration;
    private final Configuration releaseConfiguration;

    public Configuration getDebugConfiguration() {
        return debugConfiguration;
    }

    public Configuration getReleaseConfiguration() {
        return releaseConfiguration;
    }

    private final SimulationDependencySet debugDependencySet;
    private final SimulationDependencySet releaseDependencySet;

    public SimulationDependencySet getDebugDependencySet() {
        return debugDependencySet;
    }

    public SimulationDependencySet getReleaseDependencySet() {
        return releaseDependencySet;
    }

    private final FileCollection debugFileCollection;
    private final FileCollection releaseFileCollection;

    public FileCollection getDebugFileCollection() {
        return debugFileCollection;
    }

    public FileCollection getReleaseFileCollection() {
        return releaseFileCollection;
    }

    private final ArtifactView debugArtifactView;
    private final ArtifactView releaseArtifactView;

    final String desktopPlatform;
    private final WPIVersionsExtension versions;
    private final Project project;

    @Inject
    public SimulationExtension(Project project, ObjectFactory objects, WPIVersionsExtension versions, String desktopPlatform) {
        halExtensions = objects.domainObjectContainer(HalSimExtension.class, name -> {
            return objects.newInstance(HalSimExtension.class, name);
        });

        this.project = project;
        this.versions = versions;
        this.desktopPlatform = desktopPlatform;

        javaReleaseList = new ArrayList<>();
        javaDebugList = new ArrayList<>();

        debugConfiguration = project.getConfigurations().create("simulationDebug");
        releaseConfiguration = project.getConfigurations().create("simulationRelease");

        PatternFilterable filterable = new PatternSet();
        filterable.include("**/*.so*", "**/*.dylib", "**/*.pdb", "**/*.dll");
        filterable.exclude("**/*.so.debug", "**/*.so.*.debug");

        debugArtifactView = debugConfiguration.getIncoming().artifactView(viewConfiguration -> {
            viewConfiguration.attributes(attributeContainer -> {
                attributeContainer.attribute(WPIPlugin.NATIVE_ARTIFACT_FORMAT,
                WPIPlugin.NATIVE_ARTIFACT_DIRECTORY_TYPE);
            });
        });

        releaseArtifactView = releaseConfiguration.getIncoming().artifactView(viewConfiguration -> {
            viewConfiguration.attributes(attributeContainer -> {
                attributeContainer.attribute(WPIPlugin.NATIVE_ARTIFACT_FORMAT,
                WPIPlugin.NATIVE_ARTIFACT_DIRECTORY_TYPE);
            });
        });

        Callable<Set<File>> debugCallable = () -> debugArtifactView.getFiles().getAsFileTree().matching(filterable).getFiles();
        Callable<Set<File>> releaseCallable = () -> releaseArtifactView.getFiles().getAsFileTree().matching(filterable).getFiles();

        debugFileCollection = project.files(debugCallable);
        releaseFileCollection = project.files(releaseCallable);

        debugDependencySet = objects.newInstance(SimulationDependencySet.class, debugFileCollection);
        releaseDependencySet = objects.newInstance(SimulationDependencySet.class, releaseFileCollection);
    }

    public NamedDomainObjectContainer<HalSimExtension> getHalExtensions() {
        return halExtensions;
    }

    public void enable(VariantComponentSpec component) {
        component.getBinaries().withType(NativeBinarySpec.class).all(binary -> {
            enable(binary);
        });
    }

    public void enable(NativeBinarySpec binary) {
        if (!binary.getTargetPlatform().getName().equals(desktopPlatform)) {
            return;
        }
        if (binary.getBuildType().getName().equalsIgnoreCase("debug")) {
            binary.lib(getDebugDependencySet());
        } else {
            binary.lib(getReleaseDependencySet());
        }
    }

    private final List<Provider<String>> javaReleaseList;
    private final List<Provider<String>> javaDebugList;

    public List<Provider<String>> enableDebug() {
        return javaDebugList;
    }

    public List<Provider<String>> enableRelease() {
        return javaReleaseList;
    }

    public HalSimExtension addDep(String name, String groupId, String artifactId) {
        HalSimExtension ext = halExtensions.create(name);
        ext.getGroupId().set(groupId);
        ext.getArtifactId().set(artifactId);
        ext.getVersion().set(versions.getWpilibVersion());

        addRuntimeDependency(ext.getReleaseDependency(project, this), ext.getDebugDependency(project, this));
        return ext;
    }

    private void addRuntimeDependency(Provider<String> releaseDep, Provider<String> debugDep) {
        project.getDependencies().add(releaseConfiguration.getName(), releaseDep);
        project.getDependencies().add(debugConfiguration.getName(), debugDep);

        javaDebugList.add(debugDep);
        javaReleaseList.add(releaseDep);
    }

    public HalSimExtension addGui() {
        HalSimExtension gui = addDep("Sim GUI", "org.wpilib.halsim", "halsim_gui");
        // Stage SDL alongside the GUI without adding it to HALSIM_EXTENSIONS.
        Provider<String> sdl = versions.getLibSdlGpuVersion()
                .map(version -> "org.wpilib.thirdparty:libsdl-gpu:" + version + ":" + desktopPlatform + "shared");
        addRuntimeDependency(sdl.map(dep -> dep + "@zip"), sdl.map(dep -> dep + "debug@zip"));
        return gui;
    }

    public HalSimExtension addDriverstation() {
        return addDep("Use Real DriverStation", "org.wpilib.halsim", "halsim_ds_socket");
    }

    public HalSimExtension addWebsocketsServer() {
        return addDep("Sim Websockets Server", "org.wpilib.halsim", "halsim_ws_server");
    }

    public HalSimExtension addWebsocketsClient() {
        return addDep("Sim Websockets Client", "org.wpilib.halsim", "halsim_ws_client");
    }

    public HalSimExtension addXRPClient() {
        return addDep("Sim XRP Client", "org.wpilib.halsim", "halsim_xrp");
    }

    // Resolve artifact metadata independently of the install directory, which is populated by a later task.
    public List<HalSimPair> getHalSimLibraries(boolean debug) {
        FileCollection simFiles = debug ? debugFileCollection : releaseFileCollection;
        ArtifactView view = debug ? debugArtifactView : releaseArtifactView;
        List<HalSimPair> extensions = new ArrayList<>();
        for (HalSimExtension halExt : getHalExtensions()) {
            halExt.getFilenameForArtifact(view, simFiles).ifPresent(filename -> extensions.add(
                    new HalSimPair(halExt.getName(), filename, halExt.getDefaultEnabled().get())));
        }
        return extensions;
    }

    public List<HalSimPair> getHalSimLocations(List<File> basePaths, boolean debug) {
        return getHalSimLocations(basePaths, getHalSimLibraries(debug));
    }

    public static List<HalSimPair> getHalSimLocations(List<File> basePaths, List<HalSimPair> libraries) {
        List<HalSimPair> extensions = new ArrayList<>();
        for (HalSimPair library : libraries) {
            for (File base : basePaths) {
                File simFile = new File(base, library.libName);
                if (simFile.exists()) {
                    extensions.add(new HalSimPair(library.name, simFile.getAbsolutePath(), library.defaultEnabled));
                    break;
                }
            }
        }
        return extensions;
    }
}
