package org.wpilib.gradlerio.deploy;

import java.util.List;

import org.gradle.api.ExtensiblePolymorphicDomainObjectContainer;
import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.model.ObjectFactory;

import org.wpilib.deployutils.DeployUtils;
import org.wpilib.deployutils.deploy.DeployExtension;
import org.wpilib.deployutils.deploy.ListBaseTypeClassesTask;
import org.wpilib.deployutils.deploy.artifact.Artifact;
import org.wpilib.deployutils.deploy.artifact.ArtifactDeployTask;
import org.wpilib.deployutils.deploy.context.DeployContext;
import org.wpilib.deployutils.deploy.target.ListTypeClassesTask;
import org.wpilib.deployutils.deploy.target.discovery.TargetDiscoveryTask;
import org.wpilib.deployutils.deploy.target.location.DeployLocation;
import org.wpilib.gradlerio.deploy.systemcore.NiDsDeployLocation;
import org.wpilib.gradlerio.deploy.systemcore.FirstDsDeployLocation;
import org.wpilib.gradlerio.deploy.systemcore.WPILibJNILibraryArtifact;
import org.wpilib.gradlerio.deploy.systemcore.WPILibJavaArtifact;
import org.wpilib.gradlerio.deploy.systemcore.WPILibNativeArtifact;
import org.wpilib.gradlerio.deploy.systemcore.RobotCommandArtifact;
import org.wpilib.gradlerio.deploy.systemcore.RobotProgramKillArtifact;
import org.wpilib.gradlerio.deploy.systemcore.RobotProgramStartArtifact;
import org.wpilib.gradlerio.deploy.systemcore.Systemcore;
import org.wpilib.deployutils.deploy.NamedObjectFactory;

public class WPILibDeployPlugin implements Plugin<Project> {

    private Project project;

    public static final String LIB_DEPLOY_DIR = "/home/systemcore/wpilib/third-party/lib";

    private void configureSystemcoreTypes(Systemcore target) {
        ObjectFactory objects = target.getProject().getObjects();
        ExtensiblePolymorphicDomainObjectContainer<DeployLocation> locations = target.getLocations();
        ExtensiblePolymorphicDomainObjectContainer<Artifact> artifacts = target.getArtifacts();

        NamedObjectFactory.registerType(WPILibJavaArtifact.class, artifacts, target, objects);
        NamedObjectFactory.registerType(WPILibNativeArtifact.class, artifacts, target, objects);
        NamedObjectFactory.registerType(RobotProgramKillArtifact.class, artifacts, target, objects);
        NamedObjectFactory.registerType(RobotProgramStartArtifact.class, artifacts, target, objects);
        NamedObjectFactory.registerType(WPILibJNILibraryArtifact.class, artifacts, target, objects);
        NamedObjectFactory.registerType(RobotCommandArtifact.class, artifacts, target, objects);

        NamedObjectFactory.registerType(NiDsDeployLocation.class, locations, target, objects);
        NamedObjectFactory.registerType(FirstDsDeployLocation.class, locations, target, objects);
    }

    @Override
    public void apply(Project project) {
        this.project = project;

        project.getPluginManager().apply(DeployUtils.class);

        // DeployUtils still shares a live target and discovery session between these tasks.
        // Let deploy run uncached when a project enables the configuration cache globally.
        for (var type : List.of(TargetDiscoveryTask.class, ArtifactDeployTask.class, TargetDebugFileTask.class,
                ListTypeClassesTask.class, ListBaseTypeClassesTask.class)) {
            project.getTasks().withType(type).configureEach(task ->
                    task.notCompatibleWithConfigurationCache("DeployUtils requires the live deployment model"));
        }

        DeployExtension deployExtension = project.getExtensions().getByType(DeployExtension.class);

        WPILibExtension firstExtension = project.getExtensions().create("wpilib", WPILibExtension.class, project, deployExtension);

        // Register the Systemcore target
        deployExtension.getTargets().registerFactory(Systemcore.class, name -> {
            Systemcore target = project.getObjects().newInstance(Systemcore.class, name, project, deployExtension, firstExtension);
            configureSystemcoreTypes(target);
            return target;
        });
    }

    public Project getProject() {
        return project;
    }

    public static void ownDirectory(DeployContext ctx, String directory) {
        // For now until we have a better setup, do nothing.
        //ctx.execute("chmod -R 777 \"" + directory + "\" || true; chown -R systemcore \"" + directory + "\"");
    }

    public static DeployExtension deployExtension(Project project) {
        return project.getExtensions().getByType(DeployExtension.class);
    }

}
