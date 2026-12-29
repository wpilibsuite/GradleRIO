package org.wpilib.gradlerio.wpi;

import java.io.File;
import java.util.List;

import javax.inject.Inject;

import org.gradle.api.Project;
import org.gradle.api.file.Directory;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.plugins.JavaPlugin;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.Provider;
import org.gradle.internal.os.OperatingSystem;
import org.gradle.nativeplatform.plugins.NativeComponentPlugin;
import org.gradle.plugins.ide.eclipse.EclipsePlugin;
import org.gradle.plugins.ide.eclipse.model.ClasspathEntry;
import org.gradle.plugins.ide.eclipse.model.EclipseClasspath;
import org.gradle.plugins.ide.eclipse.model.EclipseModel;
import org.gradle.plugins.ide.eclipse.model.Library;
import org.gradle.plugins.ide.eclipse.model.SourceFolder;
import org.wpilib.gradlerio.wpi.cpp.WPINativeExtension;
import org.wpilib.gradlerio.wpi.java.WPIJavaExtension;
import org.wpilib.gradlerio.wpi.simulation.SimulationExtension;
import org.wpilib.nativeutils.vendordeps.VendorDepTask;
import org.wpilib.nativeutils.vendordeps.WPIVendorDepsExtension;
import org.wpilib.nativeutils.vendordeps.WPIVendorDepsPlugin;
import org.wpilib.toolchain.NativePlatforms;

public class WPIExtension {
    // WPILib (first.wpi.edu/FRC/roborio/maven) Utilities

    private final WPIMavenExtension maven;
    private final SimulationExtension sim;

    private Property<String> wpilibVersion;
    private Property<String> wpilibYear;

    private final NativePlatforms platforms;

    private final Project project;
    private final String cppToolsClassifier;

    private final WPIVendorDepsExtension vendor;

    public WPIVendorDepsExtension getVendor() {
        return vendor;
    }

    public SimulationExtension getSim() {
        return sim;
    }

    @Inject
    public WPIExtension(Project project) {
        this.project = project;
        ObjectFactory factory = project.getObjects();
        platforms = new NativePlatforms();

        wpilibVersion = factory.property(String.class);
        wpilibVersion.convention("2027.1-1");
        wpilibYear = factory.property(String.class);
        wpilibYear.convention(wpilibVersion.get().substring(0,4));

        wpilibHome = factory.directoryProperty().fileProvider(project.provider(WPIExtension::computeHomeRoot))
            .dir(wpilibYear);

        versions = factory.newInstance(WPIVersionsExtension.class);

        project.getPlugins().apply(WPIVendorDepsPlugin.class);
        project.getTasks().withType(VendorDepTask.class).configureEach(task ->
                task.notCompatibleWithConfigurationCache("The native-utils installer uses Project at execution time"));
        vendor = project.getExtensions().getByType(WPIVendorDepsExtension.class);
        vendor.getFixedVersion().set(versions.getWpilibVersion());
        vendor.getWpilibVersion().set(wpilibVersion);
        vendor.getWpilibHome().set(wpilibHome);

        // TODO in the future make this lazy
        vendor.loadAll();
        vendor.validateDependencies();

        sim = factory.newInstance(SimulationExtension.class, project, versions, NativePlatforms.desktop);

        project.getPlugins().withType(NativeComponentPlugin.class, p -> {
            cpp = factory.newInstance(WPINativeExtension.class, project, this, versions);
            vendor.getNativeVendor().initializeNativeDependencies();
        });

        project.getPlugins().withType(JavaPlugin.class, p -> {
            java = factory.newInstance(WPIJavaExtension.class, project, sim, versions);

            project.getPluginManager().apply(EclipsePlugin.class);
            EclipseModel eclipse = project.getExtensions().getByType(EclipseModel.class);
            EclipseClasspath eclipseClasspath = eclipse.getClasspath();
            eclipseClasspath.containers("org.eclipse.buildship.core.gradleclasspathcontainer");
            var logger = project.getLogger();
            eclipseClasspath.getFile().whenMerged(cp -> {
                if (cp instanceof org.gradle.plugins.ide.eclipse.model.Classpath ecp) {
                    List<ClasspathEntry> entries = ecp.getEntries();

                    // If the team program doesn't have a module-info file (which we expect for basically every team),
                    // the Eclipse compiler won't place any modular dependencies on the module path, which breaks
                    // intellisense when teams use modular imports (eg from example and template projects).
                    // So we force every modular dependency that's on the Eclipse classpath to be on the module path
                    entries.forEach(entry -> {
                        if (entry instanceof org.gradle.plugins.ide.eclipse.model.Library lib) {
                            if (WPIModulesPlugin.isModuleLike(new File(lib.getPath()), logger)) {
                                lib.getEntryAttributes().put("module", true);
                            }
                        }
                    });

                    // TODO make this grab the build folder dynamically
                    SourceFolder src = new SourceFolder("build/generated/sources/annotationProcessor/java/main", null);
                    entries.add(src);
                    // Annotation processors write resources such as META-INF/services to the class output,
                    // not the generated sources directory. Without them, ServiceLoader-based libraries
                    // (e.g. avaje-jsonb) fail when run from VS Code, such as with Simulate Robot Code.
                    SourceFolder res = new SourceFolder("build/classes/java/main", null);
                    res.setIncludes(List.of("META-INF/**"));
                    entries.add(res);
                }
            });

        });

        maven = factory.newInstance(WPIMavenExtension.class, project);

        if (project.hasProperty("forceCppToolsClassifier")) {
            this.cppToolsClassifier = (String) project.findProperty("forceCppToolsClassifier");
        } else {
            this.cppToolsClassifier = NativePlatforms.desktopOS() + NativePlatforms.desktopArchDirect();
        }
    }

    private final Provider<Directory> wpilibHome;

    public Provider<Directory> getWpilibHome() {
        return wpilibHome;
    }

    private static File computeHomeRoot() {
        OperatingSystem currentOperatingSystem = OperatingSystem.current();
        return computeHomeRoot(currentOperatingSystem.isWindows(), currentOperatingSystem.isMacOsX(),
                currentOperatingSystem.isLinux(), System.getProperty("user.home"), System.getenv("PUBLIC"),
                System.getenv("XDG_DATA_HOME"));
    }

    static File computeHomeRoot(boolean isWindows, boolean isMacOsX, boolean isLinux, String userFolder,
            String publicFolder, String xdgDataHome) {
        if (isWindows) {
            String resolvedPublicFolder = publicFolder;
            if (resolvedPublicFolder == null) {
                resolvedPublicFolder = "C:\\Users\\Public";
            }
            return new File(resolvedPublicFolder, "wpilib");
        }

        if (isMacOsX) {
            return new File(userFolder, "wpilib");
        }

        if (isLinux && xdgDataHome != null && !xdgDataHome.isBlank()
            && (new File(xdgDataHome).isAbsolute() || xdgDataHome.startsWith("/"))) {
            return new File(xdgDataHome, "wpilib");
        }

        if (isLinux) {
            return new File(new File(userFolder, ".local/share"), "wpilib");
        }

        return new File(userFolder, ".wpilib");
    }

    private final WPIVersionsExtension versions;

    public WPIVersionsExtension getVersions() {
        return versions;
    }

    private WPINativeExtension cpp;

    public WPINativeExtension getCpp() {
        return cpp;
    }

    private WPIJavaExtension java;

    public WPIJavaExtension getJava() {
        return java;
    }

    public WPIMavenExtension getMaven() {
        return maven;
    }

    public Property<String> getWpilibVersion() {
        return wpilibVersion;
    }

    public Property<String> getWpilibYear() {
        return wpilibYear;
    }

    public NativePlatforms getPlatforms() {
        return platforms;
    }

    public Project getProject() {
        return project;
    }

    public String getCppToolsClassifier() {
        return cppToolsClassifier;
    }
}
