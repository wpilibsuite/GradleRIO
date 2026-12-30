package org.wpilib.gradlerio.deploy;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import javax.inject.Inject;

import org.gradle.api.provider.Provider;
import org.gradle.language.nativeplatform.HeaderExportingSourceSet;
import org.gradle.nativeplatform.NativeDependencySet;
import org.gradle.nativeplatform.NativeExecutableBinarySpec;

import org.wpilib.deployutils.deploy.artifact.NativeExecutableArtifact;
import org.wpilib.deployutils.deploy.context.DeployContext;
import org.wpilib.deployutils.deploy.sessions.IPSessionController;
import org.wpilib.toolchain.ToolchainDiscoverer;
import org.wpilib.toolchain.ToolchainExtension;
import org.wpilib.toolchain.systemcore.SystemcoreToolchainPlugin;
import org.wpilib.vscode.dependencies.SourceContainingNativeDependencySet;

public class DebuggableNativeArtifact extends NativeExecutableArtifact implements DebuggableArtifact {

    public record DebugPaths(String gdb, String sysroot, File installDir, List<File> sources,
            List<File> headers, List<File> librarySources) {}

    private final Provider<DebugPaths> debugPaths;
    private int debugPort = 8349;

    public int getDebugPort() {
        return debugPort;
    }

    @Inject
    public DebuggableNativeArtifact(String name, WPIRemoteTarget target) {
        super(name, target);
        debugPaths = target.getProject().provider(() -> {
            ToolchainDiscoverer toolchain = target.getProject().getExtensions().getByType(ToolchainExtension.class)
                    .getToolchainDescriptors().getByName(SystemcoreToolchainPlugin.toolchainName).discover();
            if (toolchain == null || !getBinary().isPresent()) {
                return null;
            }

            // TODO deduplicate this with NativeExternalSimulationTask
            List<File> srcpaths = new ArrayList<>();
            List<File> headerpaths = new ArrayList<>();
            List<File> libsrcpaths = new ArrayList<>();

            NativeExecutableBinarySpec bin = getBinary().get();
            for (HeaderExportingSourceSet sourceSet : bin.getInputs().withType(HeaderExportingSourceSet.class)) {
                srcpaths.addAll(sourceSet.getSource().getSrcDirs());
                srcpaths.addAll(sourceSet.getExportedHeaders().getSrcDirs());
            }

            for (NativeDependencySet ds : bin.getLibs()) {
                headerpaths.addAll(ds.getIncludeRoots().getFiles());

                if (ds instanceof SourceContainingNativeDependencySet) {
                    SourceContainingNativeDependencySet scnDs = (SourceContainingNativeDependencySet)ds;
                    libsrcpaths.addAll(scnDs.getSourceRoots().getFiles());
                }
            }

            return new DebugPaths(toolchain.gdbFile().get().getAbsolutePath(), toolchain.sysroot().get().getAbsolutePath(),
                    getInstallTaskProvider().get().getInstallDirectory().get().getAsFile(),
                    srcpaths, headerpaths, libsrcpaths);
        });
    }

    @Override
    public TargetDebugInfo getTargetDebugInfo() {
        DeployContext ctx = getTarget().getActiveContext();
        if (ctx.getController() instanceof IPSessionController session) {
            DebugPaths paths = debugPaths.get();
            List<File> libpaths = new ArrayList<>();
            File[] directories = paths.installDir().listFiles(File::isDirectory);
            if (directories != null) {
                libpaths.addAll(List.of(directories));
            }
            libpaths.add(paths.installDir());
            return new NativeTargetDebugInfo(getName(), debugPort, session.getHost(),
                    getDeployedFile().getAbsolutePath(), paths.gdb(), paths.sysroot(),
                    paths.sources(), paths.headers(), libpaths, paths.librarySources());
        }
        return null;
    }

}
